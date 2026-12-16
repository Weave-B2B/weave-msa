package com.weave.changerequest.service;

import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.entity.RequestItem;
import com.weave.changerequest.entity.QuestionAnswer;
import com.weave.changerequest.repository.QuestionAnswerRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * CR-10: 검토 상세 조회.
 *
 * HTTP 조회는 G의 프로젝트 접근 검사를 수행한다.
 * C의 근거·판단과 D의 산정 결과는 이번 응답에 포함하지 않는다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReviewQueryService {

    private final ChangeIdentityGateway commonFacade;

    private final ReviewVersionRepository reviewVersionRepository;
    private final RequestItemRepository requestItemRepository;
    private final QuestionAnswerRepository questionAnswerRepository;

    public ReviewDetailResponse getDetail(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null || reviewVersionId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.READ);
        return getDetail(projectId, changeRequestId, reviewVersionId);
    }

    /** B 내부 조회용. HTTP 경로는 요청자 인자가 있는 메서드를 사용한다. */
    public ReviewDetailResponse getDetail(
            UUID projectId,
            UUID changeRequestId,
            UUID reviewVersionId
    ) {
        if (projectId == null
                || changeRequestId == null
                || reviewVersionId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        var review = reviewVersionRepository.findForDetail(
                        projectId,
                        changeRequestId,
                        reviewVersionId
                )
                .orElseThrow(() ->
                        new BusinessException(GlobalErrorCode.NOT_FOUND));

        var history = requestItemRepository.findHistoryForReview(reviewVersionId);
        var items = history.stream().filter(item -> !item.retired())
                .map(this::toItemResponse).toList();
        var retiredItems = history.stream().filter(RequestItem::retired)
                .map(this::toItemResponse).toList();

        var questionHistory = questionAnswerRepository.findHistoryForReview(reviewVersionId);
        var questions = questionHistory.stream().filter(QuestionAnswer::current)
                .map(this::toQuestionResponse).toList();
        var retiredQuestions = questionHistory.stream().filter(q -> !q.current())
                .map(this::toQuestionResponse).toList();

        return new ReviewDetailResponse(
                review.getReviewVersionId(),
                changeRequestId,
                review.getProjectId(),
                review.getBaselineId(),
                review.getReviewVersionNo(),
                review.getReviewStatus(),
                review.getFrozenAt(),
                review.getCreatedAt(),
                review.getCreatedBy(),
                items,
                questions,
                review.getItemRevision(),
                retiredItems,
                review.getQuestionRevision(),
                retiredQuestions
        );
    }

    private ReviewDetailResponse.ItemResponse toItemResponse(RequestItem item) {
        return new ReviewDetailResponse.ItemResponse(
                item.getRequestItemId(), item.getStableItemKey(),
                item.getRequestSource() == null ? null
                        : item.getRequestSource().getRequestSourceId(),
                item.getItemType(), item.getContent(), item.getSourceStart(), item.getSourceEnd(),
                item.getItemOrigin(), item.getItemEditReason(), item.getCreatedAt(), item.getCreatedBy(),
                item.getRetiredAt(), item.getRetiredBy(), item.getRetirementReason(),
                item.getPredecessorItemIds(), item.getChangeKind(), item.getIntent()
        );
    }

    private ReviewDetailResponse.QuestionResponse toQuestionResponse(QuestionAnswer q) {
        return new ReviewDetailResponse.QuestionResponse(
                q.getQuestionAnswerId(), q.getRequestItem() == null ? null
                        : q.getRequestItem().getRequestItemId(),
                q.getQuestion(), q.getAnswer(), q.getQuestionStatus(), q.getAnsweredAt(),
                q.getCreatedAt(), q.getStableQuestionKey(), q.getPreviousVersion() == null ? null
                        : q.getPreviousVersion().getQuestionAnswerId(),
                q.getCreatedBy(), q.getAnsweredBy(), !q.current(), q.getRetiredAt(),
                q.getRetiredBy(), q.getRetirementReason()
        );
    }
}
