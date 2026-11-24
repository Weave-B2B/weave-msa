package com.weave.changerequest.service;

import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.dto.SaveReviewQuestionsRequest;
import com.weave.changerequest.entity.QuestionAnswer;
import com.weave.changerequest.entity.RequestItem;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.QuestionAnswerRepository;
import com.weave.changerequest.repository.RequestItemRepository;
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

/** CR-15: 현재 질문·답변 전체 저장. 이전 행은 보존한다. */
@Service
@RequiredArgsConstructor
public class ReviewQuestionService {

    private final ChangeRequestAuditService audit;
    private final ChangeRequestRepository changeRequestRepository;
    private final ReviewVersionRepository reviewVersionRepository;
    private final RequestItemRepository requestItemRepository;
    private final QuestionAnswerRepository questionAnswerRepository;
    private final ChangeIdentityGateway commonFacade;
    private final ReviewQueryService reviewQueryService;
    private final EntityManager entityManager;
    private final Validator validator;
    private final Clock clock;

    @Transactional
    public ReviewDetailResponse save(
            UUID projectId, UUID changeRequestId, UUID reviewVersionId,
            UUID actorMemberId, SaveReviewQuestionsRequest request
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

        // CR-09・CR-14・동결 기능과 동일한 잠금 순서.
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
        if (request.expectedQuestionRevision() != review.getQuestionRevision()) {
            throw new BusinessException(ChangeRequestErrorCode.QUESTIONS_OUTDATED);
        }

        var active = questionAnswerRepository.findAllForReview(reviewVersionId);
        var byId = active.stream().collect(Collectors.toMap(QuestionAnswer::getQuestionAnswerId, q -> q));
        var seen = new HashSet<UUID>();
        for (var input : request.questions()) {
            if (input.questionAnswerId() != null
                    && (!byId.containsKey(input.questionAnswerId()) || !seen.add(input.questionAnswerId()))) {
                throw invalid("현재 질문 목록에 없는 ID이거나 질문 ID가 중복되었습니다.");
            }
        }

        Map<UUID, RequestItem> items = request.questions().stream().noneMatch(q -> q.requestItemId() != null)
                ? Map.of() : requestItemRepository.findAllForReview(reviewVersionId).stream()
                        .collect(Collectors.toMap(RequestItem::getRequestItemId, i -> i));
        for (var input : request.questions()) {
            if (input.requestItemId() != null && !items.containsKey(input.requestItemId())) {
                throw invalid("질문은 같은 검토 버전의 현재 항목에만 연결할 수 있습니다.");
            }
        }

        var now = OffsetDateTime.now(clock);
        var unchangedIds = new HashSet<UUID>();
        var newQuestions = new ArrayList<QuestionAnswer>();
        for (var input : request.questions()) {
            var old = input.questionAnswerId() == null ? null : byId.get(input.questionAnswerId());
            String answer = input.answer() == null || input.answer().isBlank() ? null : input.answer();
            UUID oldItemId = old == null || old.getRequestItem() == null
                    ? null : old.getRequestItem().getRequestItemId();
            if (old != null && Objects.equals(old.getQuestion(), input.question())
                    && Objects.equals(old.getAnswer(), answer)
                    && Objects.equals(oldItemId, input.requestItemId())) {
                unchangedIds.add(old.getQuestionAnswerId());
                continue;
            }
            newQuestions.add(QuestionAnswer.createVersion(
                    review, input.requestItemId() == null ? null : items.get(input.requestItemId()),
                    old, input.question(), answer, now, actorMemberId
            ));
        }
        var retired = active.stream().filter(q -> !unchangedIds.contains(q.getQuestionAnswerId())).toList();
        boolean changed = !retired.isEmpty() || !newQuestions.isEmpty();
        var before = new LinkedHashMap<String, Object>();
        if (changed) {
            before.put("itemRevision", review.getItemRevision());
            before.put("questionRevision", review.getQuestionRevision());
            before.put("questions", audit.questionState(active));
            retired.forEach(q -> q.retire(now, actorMemberId, request.reason()));
            entityManager.flush();
            questionAnswerRepository.saveAll(newQuestions);
            review.advanceQuestionRevision();
            cr.markNeedsReanalysis();
            entityManager.flush();
        }
        var result = reviewQueryService.getDetail(projectId, changeRequestId, reviewVersionId);
        if (changed) {
            var after = audit.snapshot(Map.of(
                    "itemRevision", result.itemRevision(), "questionRevision", result.questionRevision(),
                    "questions", result.questions(), "changedPart", "QUESTIONS"
            ));
            audit.record(projectId, actorMemberId, "REVIEW_VERSION", reviewVersionId,
                    "UPDATE", before, after, request.reason(), now);
        }
        return result;
    }

    private BusinessException invalid(String message) {
        return new BusinessException(GlobalErrorCode.INVALID_INPUT, message);
    }
}
