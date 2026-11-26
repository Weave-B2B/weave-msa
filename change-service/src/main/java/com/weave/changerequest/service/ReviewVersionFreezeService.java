package com.weave.changerequest.service;

import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * D가 승인 요청을 저장하는 트랜잭션 안에서 호출한다.
 * 호출하는 파트가 사용자 인증·승인 요청 권한·판단/산정 완료 조건을 먼저 확인한다.
 */
@Service
@RequiredArgsConstructor
public class ReviewVersionFreezeService {

    private final ChangeRequestRepository changeRequestRepository;
    private final ReviewVersionRepository reviewVersionRepository;
    private final EntityManager entityManager;
    private final Clock clock;
    private final ChangeIdentityGateway commonFacade;
    private final ChangeRequestAuditService audit;

    /** 기존 호출 호환용. 신규 승인 흐름은 개정 번호를 받는 호출을 사용한다. */
    @Transactional
    public ReviewContext freeze(UUID projectId, UUID changeRequestId, UUID reviewVersionId) {
        return freezeInternal(projectId, changeRequestId, reviewVersionId, null, null, null);
    }

    @Transactional
    public ReviewContext freeze(UUID projectId, UUID changeRequestId,
                                UUID reviewVersionId, long expectedItemRevision) {
        if (expectedItemRevision < 0) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        return freezeInternal(projectId, changeRequestId, reviewVersionId, expectedItemRevision, null, null);
    }

    @Transactional
    public ReviewContext freeze(UUID projectId, UUID changeRequestId, UUID reviewVersionId,
                                long expectedItemRevision, long expectedQuestionRevision) {
        if (expectedItemRevision < 0 || expectedQuestionRevision < 0) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        return freezeInternal(projectId, changeRequestId, reviewVersionId,
                expectedItemRevision, expectedQuestionRevision, null);
    }

    /** 요청자가 있는 신규 호출: G 편집 권한과 B 동결 감사 기록을 함께 수행한다. */
    @Transactional
    public ReviewContext freeze(UUID projectId, UUID changeRequestId, UUID reviewVersionId,
                                long expectedItemRevision, long expectedQuestionRevision, UUID actorMemberId) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (expectedItemRevision < 0 || expectedQuestionRevision < 0) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }
        return freezeInternal(projectId, changeRequestId, reviewVersionId,
                expectedItemRevision, expectedQuestionRevision, actorMemberId);
    }

    private ReviewContext freezeInternal(
            UUID projectId, UUID changeRequestId, UUID reviewVersionId,
            Long expectedItemRevision, Long expectedQuestionRevision, UUID actorMemberId
    ) {
        if (projectId == null || changeRequestId == null || reviewVersionId == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        if (actorMemberId != null) {
            commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);
        }

        // CR-09와 같은 잠금 순서: CR 행 → 검토 버전 행.
        var cr = changeRequestRepository.findForReviewCreation(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        entityManager.flush();
        entityManager.refresh(cr, LockModeType.PESSIMISTIC_WRITE);

        var review = reviewVersionRepository.findForDetail(
                projectId, changeRequestId, reviewVersionId
        ).orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));

        // 동일 트랜잭션에서 앞서 조회했던 검토 버전도 최신 동결 값을 확인한다.
        entityManager.refresh(review, LockModeType.PESSIMISTIC_WRITE);

        if (cr.getReviewVersion() == null
                || !reviewVersionId.equals(cr.getReviewVersion().getReviewVersionId())) {
            throw new BusinessException(ChangeRequestErrorCode.REVIEW_VERSION_OUTDATED);
        }
        if (expectedItemRevision != null && expectedItemRevision != review.getItemRevision()) {
            throw new BusinessException(ChangeRequestErrorCode.ITEMS_OUTDATED);
        }
        if (expectedQuestionRevision != null && expectedQuestionRevision != review.getQuestionRevision()) {
            throw new BusinessException(ChangeRequestErrorCode.QUESTIONS_OUTDATED);
        }
        if (review.getFrozenAt() == null && !"DRAFT".equals(review.getReviewStatus())) {
            throw new BusinessException(GlobalErrorCode.CONFLICT,
                    "초안 검토 버전만 동결할 수 있습니다.");
        }

        boolean newlyFrozen = review.getFrozenAt() == null;
        var before = new java.util.LinkedHashMap<String, Object>();
        before.put("reviewStatus", review.getReviewStatus());
        before.put("frozenAt", review.getFrozenAt());
        review.freeze(OffsetDateTime.now(clock));
        if (actorMemberId != null && newlyFrozen) {
            var after = audit.snapshot(java.util.Map.of(
                    "reviewStatus", review.getReviewStatus(), "frozenAt", review.getFrozenAt(),
                    "itemRevision", review.getItemRevision(), "questionRevision", review.getQuestionRevision()
            ));
            audit.record(projectId, actorMemberId, "REVIEW_VERSION", reviewVersionId,
                    "STATUS_CHANGE", before, after, null, review.getFrozenAt());
        }
        return new ReviewContext(
                reviewVersionId, projectId, review.getBaselineId(), review.getFrozenAt(),
                changeRequestId, review.getReviewVersionNo(),
                !reviewVersionRepository.existsNewerFrozenVersion(
                        changeRequestId, review.getReviewVersionNo()
                )
        );
    }
}
