package com.weave.changerequest.service;

import com.weave.changerequest.dto.CreateReviewVersionRequest;
import com.weave.changerequest.dto.CreateReviewVersionResponse;
import com.weave.changerequest.entity.ReviewVersion;
import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.changerequest.repository.ChangeRequestRepository;
import com.weave.changerequest.repository.RequestItemRepository;
import com.weave.changerequest.repository.ReviewVersionRepository;
import com.weave.change.integration.ChangeIdentityGateway;
import com.weave.change.integration.ChangeIdentityGateway.ChangeRequestAction;
import com.weave.change.integration.ChangeProjectGateway;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/** CR-09: 최초 검토 버전 생성 / 현재 동결 버전의 항목 복사. */
@Service
@RequiredArgsConstructor
public class ReviewVersionService {

    private final ChangeRequestAuditService audit;

    private final ChangeRequestRepository changeRequestRepository;
    private final ReviewVersionRepository reviewVersionRepository;
    private final RequestItemRepository requestItemRepository;
    private final ChangeProjectGateway projectFacade;
    private final ChangeIdentityGateway commonFacade;
    private final Clock clock;

    @Transactional
    public CreateReviewVersionResponse create(
            UUID projectId,
            UUID changeRequestId,
            UUID actorMemberId,
            CreateReviewVersionRequest request
    ) {
        if (actorMemberId == null) {
            throw new BusinessException(GlobalErrorCode.UNAUTHORIZED);
        }
        if (projectId == null || changeRequestId == null || request == null) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT);
        }

        commonFacade.assertChangeRequestPermission(actorMemberId, projectId, ChangeRequestAction.UPDATE);

        // 같은 CR의 버전 생성 요청을 직렬화해 중복 생성을 막는다.
        var cr = changeRequestRepository.findForReviewCreation(projectId, changeRequestId)
                .orElseThrow(() -> new BusinessException(GlobalErrorCode.NOT_FOUND));
        var source = cr.getReviewVersion();
        UUID currentId = source == null ? null : source.getReviewVersionId();

        if (!Objects.equals(currentId, request.sourceReviewVersionId())) {
            throw new BusinessException(ChangeRequestErrorCode.REVIEW_VERSION_OUTDATED);
        }
        if (source != null) {
            if (!cr.getChangeRequestId().equals(source.getChangeRequest().getChangeRequestId())
                    || !projectId.equals(source.getProjectId())) {
                throw new BusinessException(GlobalErrorCode.CONFLICT,
                        "현재 검토 버전의 소속 정보가 올바르지 않습니다.");
            }
            if (source.getFrozenAt() == null) {
                throw new BusinessException(ChangeRequestErrorCode.REVIEW_VERSION_NOT_FROZEN);
            }
        }

        int maxVersionNo = reviewVersionRepository.findMaxVersionNo(changeRequestId);
        if ((source == null && maxVersionNo != 0)
                || (source != null && source.getReviewVersionNo() != maxVersionNo)) {
            throw new BusinessException(GlobalErrorCode.CONFLICT,
                    "현재 검토 버전과 버전 이력이 일치하지 않습니다.");
        }

        UUID baselineId = projectFacade.getCurrentBaselineId(projectId);
        var now = OffsetDateTime.now(clock);
        var review = reviewVersionRepository.save(ReviewVersion.createDraft(
                cr, baselineId, Math.addExact(maxVersionNo, 1), now, actorMemberId
        ));

        int copiedItemCount = 0;
        if (source != null) {
            var sourceItems = requestItemRepository.findAllForReview(currentId);
            var position = new java.util.concurrent.atomic.AtomicInteger();
            var copiedItems = sourceItems.stream().map(item -> {
                if (item.getRequestSource() != null
                        && !changeRequestId.equals(item.getRequestSource()
                                .getChangeRequest().getChangeRequestId())) {
                    throw new BusinessException(GlobalErrorCode.CONFLICT,
                            "항목의 원문이 다른 변경 요청에 연결되어 있습니다.");
                }
                return item.copyTo(review, com.weave.changerequest.entity.RequestItemOrder.at(now, position.getAndIncrement()), actorMemberId);
            }).toList();
            requestItemRepository.saveAll(copiedItems);
            copiedItemCount = copiedItems.size();
        }

        cr.changeCurrentReviewVersion(review);

        var after = new java.util.LinkedHashMap<String, Object>();
        after.put("changeRequestId", changeRequestId);
        after.put("reviewVersionId", review.getReviewVersionId());
        after.put("reviewVersionNo", review.getReviewVersionNo());
        after.put("baselineId", baselineId);
        after.put("sourceReviewVersionId", currentId);
        after.put("copiedItemCount", copiedItemCount);
        audit.record(projectId, actorMemberId, "REVIEW_VERSION", review.getReviewVersionId(),
                "CREATE", java.util.Map.of(), after, null, now);

        return new CreateReviewVersionResponse(
                changeRequestId, review.getReviewVersionId(), review.getReviewVersionNo(),
                baselineId, review.getReviewStatus(), currentId, copiedItemCount, now
        );
    }
}
