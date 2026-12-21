package com.weave.changerequest.service;

import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.dto.SaveRequestItemsRequest;
import com.weave.changerequest.dto.ItemIntents;
import com.weave.changerequest.entity.RequestItem;
import com.weave.changerequest.entity.RequestItemOrder;
import com.weave.changerequest.entity.QuestionAnswer;
import com.weave.changerequest.entity.RequestSource;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.QuestionAnswerRepository;
import com.weave.changerequest.repository.RequestSourceRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** CR-14: 현재 항목 전체 저장. 이전 내용·판단·근거는 물리 삭제하지 않는다. */
@Service
@RequiredArgsConstructor
public class RequestItemService {

    private final ChangeRequestAuditService audit;
    private final ChangeRequestRepository changeRequestRepository;
    private final ReviewVersionRepository reviewVersionRepository;
    private final RequestItemRepository requestItemRepository;
    private final QuestionAnswerRepository questionAnswerRepository;
    private final RequestSourceRepository requestSourceRepository;
    private final ChangeIdentityGateway commonFacade;
    private final ReviewQueryService reviewQueryService;
    private final EntityManager entityManager;
    private final Validator validator;
    private final Clock clock;

    @Transactional
    public ReviewDetailResponse save(
            UUID projectId, UUID changeRequestId, UUID reviewVersionId,
            UUID actorMemberId, SaveRequestItemsRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null || reviewVersionId == null || request == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        var violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw invalid(violations.iterator().next().getMessage());
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);

        // CR-09·동결과 동일한 잠금 순서를 사용한다.
        var cr = changeRequestRepository.findForReviewCreation(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        entityManager.flush();
        entityManager.refresh(cr, LockModeType.PESSIMISTIC_WRITE);
        var review = reviewVersionRepository.findForDetail(projectId, changeRequestId, reviewVersionId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        entityManager.refresh(review, LockModeType.PESSIMISTIC_WRITE);

        if (review.getFrozenAt() != null) {
            throw new BusinessException(ChangeRequestErrorCode.REVIEW_VERSION_FROZEN);
        }
        if (cr.getReviewVersion() == null
                || !reviewVersionId.equals(cr.getReviewVersion().getReviewVersionId())) {
            throw new BusinessException(ChangeRequestErrorCode.REVIEW_VERSION_OUTDATED);
        }
        if (!"DRAFT".equals(review.getReviewStatus())) {
            throw new BusinessException(GlobalErrorCode.CONFLICT, "초안 검토 버전만 수정할 수 있습니다.");
        }
        if (request.expectedItemRevision() != review.getItemRevision()) {
            throw new BusinessException(ChangeRequestErrorCode.ITEMS_OUTDATED);
        }

        var active = requestItemRepository.findAllForReview(reviewVersionId);
        var byId = active.stream().collect(Collectors.toMap(RequestItem::getRequestItemId, i -> i));
        var retainedIds = new HashSet<UUID>();
        for (var input : request.items()) {
            if (input.requestItemId() != null) {
                if (!byId.containsKey(input.requestItemId()) || !retainedIds.add(input.requestItemId())) {
                    throw invalid("현재 목록에 없는 항목이거나 항목 ID가 중복되었습니다.");
                }
                if (input.predecessorItemIds() != null && !input.predecessorItemIds().isEmpty()) {
                    throw invalid("기존 항목 수정에는 이전 항목 목록을 따로 지정할 수 없습니다.");
                }
            }
        }

        var sourceIds = request.items().stream().map(SaveRequestItemsRequest.Item::requestSourceId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, RequestSource> sources = sourceIds.isEmpty() ? Map.of()
                : requestSourceRepository.findAllById(sourceIds).stream()
                        .collect(Collectors.toMap(RequestSource::getRequestSourceId, s -> s));
        for (var input : request.items()) {
            validateSource(input, sources, changeRequestId);
            var parents = input.predecessorItemIds() == null ? List.<UUID>of() : input.predecessorItemIds();
            if (new HashSet<>(parents).size() != parents.size()) {
                throw invalid("이전 항목 ID가 중복되었습니다.");
            }
            if (parents.stream().anyMatch(id -> !byId.containsKey(id) || retainedIds.contains(id))) {
                throw invalid("병합·분할 원본은 현재 목록에 있고, 저장 후 목록에서는 제외되어야 합니다.");
            }
        }

        var now = OffsetDateTime.now(clock);
        var unchangedIds = new HashSet<UUID>();
        var newItems = new ArrayList<RequestItem>();
        for (var input : request.items()) {
            var old = input.requestItemId() == null ? null : byId.get(input.requestItemId());
            String intent = resolveIntent(old, input);
            if (old != null && unchanged(old, input, intent)) {
                unchangedIds.add(old.getRequestItemId());
                continue;
            }
            var parents = old != null ? List.of(old.getRequestItemId())
                    : input.predecessorItemIds() == null ? List.<UUID>of() : input.predecessorItemIds();
            newItems.add(RequestItem.createManual(
                    review, input.requestSourceId() == null ? null : sources.get(input.requestSourceId()),
                    old == null ? UUID.randomUUID() : old.getStableItemKey(),
                    input.itemType(), input.changeKind(), intent, input.content(), input.sourceStart(), input.sourceEnd(),
                    request.reason(), parents, RequestItemOrder.at(now, newItems.size()), actorMemberId
            ));
        }

        var retired = active.stream().filter(i -> !unchangedIds.contains(i.getRequestItemId())).toList();
        boolean changed = !retired.isEmpty() || !newItems.isEmpty();
        var before = new LinkedHashMap<String, Object>();
        if (changed) {
            before.put("itemRevision", review.getItemRevision());
            before.put("questionRevision", review.getQuestionRevision());
            before.put("items", audit.itemState(active));
            var retiredIds = retired.stream().map(RequestItem::getRequestItemId).collect(Collectors.toSet());
            var linkedQuestions = retiredIds.isEmpty() ? List.<QuestionAnswer>of()
                    : questionAnswerRepository.findAllForReview(reviewVersionId).stream()
                            .filter(q -> q.getRequestItem() != null
                                    && retiredIds.contains(q.getRequestItem().getRequestItemId()))
                            .toList();
            before.put("linkedQuestions", audit.questionState(linkedQuestions));
            linkedQuestions.forEach(q -> q.retire(now, actorMemberId, "연결 항목 변경: " + request.reason()));
            if (!linkedQuestions.isEmpty()) {
                review.advanceQuestionRevision();
            }
            retired.forEach(i -> i.retire(now, actorMemberId, request.reason()));
            // 새 행을 넣기 전에 유효 키를 비워 같은 stable_item_key의 교체를 허용한다.
            entityManager.flush();
            requestItemRepository.saveAll(newItems);
            review.advanceItemRevision();
            cr.markNeedsReanalysis();
            entityManager.flush();
        }
        var result = reviewQueryService.getDetail(projectId, changeRequestId, reviewVersionId);
        if (changed) {
            var after = audit.snapshot(Map.of(
                    "itemRevision", result.itemRevision(), "questionRevision", result.questionRevision(),
                    "items", result.items(), "questions", result.questions(), "changedPart", "ITEMS"
            ));
            audit.record(projectId, actorMemberId, "REVIEW_VERSION", reviewVersionId,
                    "UPDATE", before, after, request.reason(), now);
        }
        return result;
    }

    /**
     * 저장할 intent (#127). 요청에 있으면 그 값, 없으면 유형이 같은 기존 항목의 값을 유지한다.
     * 새 항목·유형을 바꾼 항목은 유형 기본값(function=change_request, 일정·조건·의존=inform)을 쓴다.
     */
    static String resolveIntent(RequestItem old, SaveRequestItemsRequest.Item input) {
        if (input.intent() != null && !input.intent().isBlank()) {
            return input.intent();
        }
        if (old != null && Objects.equals(old.getItemType(), input.itemType())) {
            return old.getIntent();
        }
        return ItemIntents.defaultIntent(input.itemType());
    }

    private boolean unchanged(RequestItem old, SaveRequestItemsRequest.Item input, String intent) {
        UUID oldSourceId = old.getRequestSource() == null ? null : old.getRequestSource().getRequestSourceId();
        return Objects.equals(old.getItemType(), input.itemType())
                && Objects.equals(old.getChangeKind(), input.changeKind())
                && Objects.equals(old.getIntent(), intent)
                && Objects.equals(old.getContent(), input.content())
                && Objects.equals(oldSourceId, input.requestSourceId())
                && Objects.equals(old.getSourceStart(), input.sourceStart())
                && Objects.equals(old.getSourceEnd(), input.sourceEnd());
    }

    private void validateSource(SaveRequestItemsRequest.Item input,
                                Map<UUID, RequestSource> sources, UUID changeRequestId) {
        if (input.requestSourceId() == null) {
            if (input.sourceStart() != null || input.sourceEnd() != null) {
                throw invalid("원문 없이 원문 위치를 지정할 수 없습니다.");
            }
            return;
        }
        var source = sources.get(input.requestSourceId());
        if (source == null || !changeRequestId.equals(source.getChangeRequest().getChangeRequestId())) {
            throw invalid("요청 항목의 원문이 해당 변경 요청에 속하지 않습니다.");
        }
        if ((input.sourceStart() == null) != (input.sourceEnd() == null)) {
            throw invalid("원문 시작·끝 위치는 함께 지정해야 합니다.");
        }
        if (input.sourceStart() != null) {
            int length = source.getRequestOriginalText().codePointCount(0, source.getRequestOriginalText().length());
            if (input.sourceStart() >= input.sourceEnd() || input.sourceEnd() > length) {
                throw invalid("원문 위치가 올바르지 않습니다.");
            }
        }
    }

    private BusinessException invalid(String message) {
        return new BusinessException(GlobalErrorCode.INVALID_INPUT, message);
    }
}
