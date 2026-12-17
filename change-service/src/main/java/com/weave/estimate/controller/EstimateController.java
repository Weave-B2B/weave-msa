package com.weave.estimate.controller;

import com.weave.estimate.dto.EstimateDtos.EstimateLineResponse;
import com.weave.estimate.dto.EstimateDtos.EstimateLineUpdateRequest;
import com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse;
import com.weave.estimate.dto.EstimateDtos.InternalApprovalResponse;
import com.weave.estimate.service.EstimateService;
import com.weave.global.auth.CurrentMember;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * D. 영향 파악 및 내부 의사결정 — REST API 진입점 (API 명세서 D-xx)
 */
@RestController
@RequestMapping("/api/v1/estimates")
@RequiredArgsConstructor
public class EstimateController {

    private final EstimateService estimateService;

    /**
     * 특정 검토 버전의 영향 산정 요약 및 작업 라인 목록 조회
     */
    @GetMapping("/reviews/{reviewVersionId}")
    public ResponseEntity<EstimateSummaryResponse> getEstimateSummary(
            CurrentMember member,
            @PathVariable UUID reviewVersionId
    ) {
        return ResponseEntity.ok(
                estimateService.getEstimateSummary(reviewVersionId, member.companyMemberId())
        );
    }

    @PostMapping("/reviews/{reviewVersionId}/lines")
    public ResponseEntity<EstimateLineResponse> addLine(CurrentMember member, @PathVariable UUID reviewVersionId,
            @Valid @RequestBody com.weave.estimate.dto.EstimateDtos.LineAddRequest request) {
        return ResponseEntity.ok(estimateService.addLine(reviewVersionId, request, member.companyMemberId()));
    }
    @GetMapping("/reviews/{reviewVersionId}/reviewers")
    public java.util.List<com.weave.estimate.integration.EstimateAuthorizationGateway.MemberSummary> reviewers(CurrentMember member, @PathVariable UUID reviewVersionId) {
        return estimateService.reviewers(reviewVersionId, member.companyMemberId());
    }
    @PostMapping("/proposals/{proposalVersionId}/review-requests")
    public ResponseEntity<InternalApprovalResponse> requestReview(CurrentMember member, @PathVariable UUID proposalVersionId,
            @Valid @RequestBody com.weave.estimate.dto.EstimateDtos.ReviewRequest request) {
        return ResponseEntity.ok(estimateService.requestReview(proposalVersionId, request, member.companyMemberId()));
    }
    @PostMapping("/reviews/{reviewVersionId}/pricing/confirm")
    public ResponseEntity<EstimateSummaryResponse> confirmPricing(CurrentMember member, @PathVariable UUID reviewVersionId,
            @Valid @RequestBody com.weave.estimate.dto.CalculationDtos.PricingConfirm request) {
        return ResponseEntity.ok(estimateService.confirmPricing(reviewVersionId, request, member.companyMemberId()));
    }

    @PatchMapping("/reviews/{reviewVersionId}/pricing")
    public ResponseEntity<EstimateSummaryResponse> updatePricing(CurrentMember member, @PathVariable UUID reviewVersionId,
            @Valid @RequestBody com.weave.estimate.dto.CalculationDtos.PricingEdit request) {
        return ResponseEntity.ok(estimateService.updatePricing(reviewVersionId, request, member.companyMemberId()));
    }

    /**
     * PM 산정 라인 수동 수정 (D-03)
     */
    @PatchMapping("/lines/{estimateLineId}")
    public ResponseEntity<EstimateLineResponse> updateEstimateLine(
            CurrentMember member,
            @PathVariable UUID estimateLineId,
            @Valid @RequestBody EstimateLineUpdateRequest request
    ) {
        return ResponseEntity.ok(
                estimateService.updateEstimateLine(estimateLineId, request, member.companyMemberId())
        );
    }

    /**
     * 특정 협의안 버전의 내부 결재 승인 상태 조회
     */
    @GetMapping("/proposals/{proposalVersionId}/approval")
    public ResponseEntity<InternalApprovalResponse> getInternalApproval(
            CurrentMember member,
            @PathVariable UUID proposalVersionId
    ) {
        return ResponseEntity.ok(
                estimateService.getInternalApproval(proposalVersionId, member != null ? member.companyMemberId() : null)
        );
    }
    @PostMapping("/proposals/{proposalVersionId}/approval")
    public ResponseEntity<InternalApprovalResponse> approveProposal(CurrentMember member,
            @PathVariable UUID proposalVersionId,
            @Valid @RequestBody com.weave.estimate.dto.EstimateDtos.ApprovalRequest request) {
        return ResponseEntity.ok(estimateService.approveProposal(proposalVersionId, request, member.companyMemberId()));
    }

}
