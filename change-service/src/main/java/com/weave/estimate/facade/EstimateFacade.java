package com.weave.estimate.facade;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.estimate.dto.EstimateDtos.EstimateLineResponse;
import com.weave.estimate.dto.EstimateDtos.InternalApprovalResponse;
import com.weave.estimate.dto.InternalApprovalView;
import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.estimate.repository.InternalApprovalRepository;
import com.weave.estimate.service.EstimateService;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.global.exception.BusinessException;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * D파트가 다른 파트에 공개하는 유일한 진입점.
 * 다른 파트는 estimate의 entity/repository/service를 직접 쓰지 말고 이 클래스만 호출한다.
 * 반환 타입은 entity가 아니라 com.weave.estimate.dto 의 DTO(또는 ID)로 한다.
 */
@Component
@RequiredArgsConstructor
public class EstimateFacade {

    private final InternalApprovalRepository internalApprovalRepository;
    private final EstimateService estimateService;
    private final ChangeRequestFacade changeRequestFacade;

    public boolean isCurrentEstimateReview(UUID changeRequestId, UUID reviewVersionId) {
        return changeRequestFacade.isCurrentEstimateReview(changeRequestId, reviewVersionId);
    }

    public List<EstimateLineResponse> syncEstimateLines(
            UUID reviewVersionId,
            JsonNode agent3Output,
            UUID actorMemberId
    ) {
        return estimateService.syncEstimateLinesFromAgent3(reviewVersionId, agent3Output, actorMemberId);
    }

    /** 목록 카드용 검토 버전별 산정 요약 (검토 버전 ID → 요약). 원가 열람 권한은 호출하는 쪽이 판단한다 */
    public java.util.Map<UUID, com.weave.estimate.dto.EstimateBrief> briefs(java.util.Map<UUID, List<UUID>> itemIdsByReview) {
        return estimateService.briefs(itemIdsByReview);
    }

    public com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse getEstimateSummary(
            UUID reviewVersionId,
            UUID actorMemberId
    ) {
        return estimateService.getEstimateSummary(reviewVersionId, actorMemberId);
    }

    public void assertMatchesAgent3(UUID reviewVersionId, JsonNode output, UUID actorMemberId) {
        estimateService.assertMatchesAgent3(reviewVersionId, output, actorMemberId);
    }

    public void captureCalculation(UUID reviewId, JsonNode output, UUID actor) {
        estimateService.captureCalculation(reviewId, output, actor);
    }

    public void assertCalculationApprovable(UUID reviewVersionId) {
        estimateService.assertCalculationApprovable(reviewVersionId);
    }

    /** 승인 확정 여부와 별개로, 현재 정책·단가표에 유효한 공식 계산인지 확인한다. */
    public boolean isCalculationCurrent(UUID reviewVersionId, JsonNode pricing) {
        return estimateService.isCalculationCurrent(reviewVersionId, pricing);
    }

    public boolean hasSameLaborBase(JsonNode left, JsonNode right) {
        return com.weave.estimate.service.EstimateCalculationService.sameLaborBase(left, right);
    }

    /** 저장된 산정 라인으로 만든 계산식 v1 스냅샷(금액·소요 영업일). 라인이 없으면 null. */
    public com.weave.estimate.dto.CalculationDtos.CalculationResponse calculateForReview(
            UUID reviewVersionId, UUID actorMemberId,
            com.weave.estimate.dto.CalculationDtos.PreviousInput previous) {
        return estimateService.calculateForReview(reviewVersionId, actorMemberId, previous);
    }

    public com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationResult calculateSchedule(
            com.weave.estimate.dto.ScheduleDtos.ScheduleCalculationRequest request) {
        return estimateService.calculateSchedule(request);
    }

    public InternalApprovalResponse createInternalApproval(
            UUID proposalVersionId,
            UUID pmMemberId,
            UUID requesterMemberId,
            String approvalReason,
            String approvedContentHash
    ) {
        return estimateService.createInternalApproval(
                proposalVersionId, pmMemberId, requesterMemberId, approvalReason, approvedContentHash);
    }

    public void confirmEstimateLines(UUID reviewVersionId, UUID actorMemberId) {
        estimateService.confirmEstimateLines(reviewVersionId, actorMemberId);
    }

    public void invalidateProposalApproval(UUID proposalId) {
        estimateService.invalidateProposalApproval(proposalId);
    }

    public boolean hasApprovedContent(UUID proposalId, String hash) {
        return hash != null && internalApprovalRepository.findByProposalVersionIdIn(List.of(proposalId)).stream()
                .anyMatch(a -> "APPROVED".equals(a.getInternalApprovalStatus())
                        && hash.equals(a.getApprovedContentHash()));
    }

    public InternalApprovalResponse getInternalApproval(UUID proposalVersionId, UUID actorMemberId) {
        return estimateService.getInternalApproval(proposalVersionId, actorMemberId);
    }

    public InternalApprovalView requireApproved(UUID internalApprovalId, UUID proposalVersionId, String expectedContentHash) {
        var approval = internalApprovalRepository.findById(internalApprovalId)
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.INTERNAL_APPROVAL_NOT_FOUND));
        if (!approval.getProposalVersionId().equals(proposalVersionId)) {
            throw new BusinessException(EstimateErrorCode.PROPOSAL_NOT_MATCHED);
        }
        if (!"APPROVED".equals(approval.getInternalApprovalStatus())) {
            throw new BusinessException(EstimateErrorCode.NOT_APPROVED);
        }
        if (expectedContentHash != null && approval.getApprovedContentHash() != null
                && !approval.getApprovedContentHash().equals(expectedContentHash)) {
            throw new BusinessException(EstimateErrorCode.APPROVAL_CONTENT_MISMATCH);
        }
        return toView(approval);
    }

    public InternalApprovalView requireApproved(UUID internalApprovalId, UUID proposalVersionId) {
        return requireApproved(internalApprovalId, proposalVersionId, null);
    }

    public InternalApprovalView get(UUID internalApprovalId) {
        return internalApprovalRepository.findById(internalApprovalId).map(this::toView)
                .orElseThrow(() -> new BusinessException(EstimateErrorCode.INTERNAL_APPROVAL_NOT_FOUND));
    }

    public List<InternalApprovalView> findByProposalVersionIds(Collection<UUID> proposalVersionIds) {
        return internalApprovalRepository.findByProposalVersionIdIn(proposalVersionIds).stream()
                .map(this::toView).toList();
    }

    private InternalApprovalView toView(com.weave.estimate.entity.InternalApproval approval) {
        return new InternalApprovalView(approval.getInternalApprovalId(), approval.getProposalVersionId(),
                approval.getInternalApprovalStatus());
    }
}
