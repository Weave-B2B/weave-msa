package com.weave.estimate.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class EstimateDtos {
    private EstimateDtos() {}

    /** 단일 작업 라인 응답 */
    public record EstimateLineResponse(
            UUID estimateLineId,
            UUID requestItemId,
            UUID jobRoleId,
            String jobRoleCode,
            String task,
            BigDecimal estimatedMd,
            BigDecimal internalRateSnapshot,
            BigDecimal sellingRateSnapshot,
            BigDecimal internalAmount,
            BigDecimal sellingAmount,
            String assumptions,
            String sharedWorkKey,
            String estimateStatus,
            String estimateEditReason,
            OffsetDateTime createdAt,
            UUID createdBy,
            OffsetDateTime confirmedAt,
            UUID confirmedBy,
            List<UUID> itemIds,
            EstimateEffortRule effortRule,
            Boolean billable,
            UUID roleRateId
    ) {
        public EstimateLineResponse(UUID id, UUID item, UUID role, String code, String task, BigDecimal md,
                BigDecimal costRate, BigDecimal sellRate, BigDecimal cost, BigDecimal price, String assumptions,
                String shared, String status, String reason, OffsetDateTime created, UUID actor, OffsetDateTime confirmed,
                UUID confirmedBy, List<UUID> items, EstimateEffortRule rule, Boolean billable) {
            this(id,item,role,code,task,md,costRate,sellRate,cost,price,assumptions,shared,status,reason,created,actor,confirmed,confirmedBy,items,rule,billable,null);
        }

        public EstimateLineResponse(UUID id, UUID item, UUID role, String code, String task, BigDecimal md,
                BigDecimal costRate, BigDecimal sellRate, BigDecimal cost, BigDecimal price, String assumptions,
                String shared, String status, String reason, OffsetDateTime created, UUID actor, OffsetDateTime confirmed,
                UUID confirmedBy, List<UUID> items, EstimateEffortRule rule) {
            this(id,item,role,code,task,md,costRate,sellRate,cost,price,assumptions,shared,status,reason,created,actor,confirmed,confirmedBy,items,rule,true);
        }
        public EstimateLineResponse(
                UUID estimateLineId, UUID requestItemId, UUID jobRoleId, String jobRoleCode,
                String task, BigDecimal estimatedMd, BigDecimal internalRateSnapshot, BigDecimal sellingRateSnapshot,
                BigDecimal internalAmount, BigDecimal sellingAmount, String assumptions, String sharedWorkKey,
                String estimateStatus, String estimateEditReason, OffsetDateTime createdAt, UUID createdBy,
                OffsetDateTime confirmedAt, UUID confirmedBy, List<UUID> itemIds
        ) {
            this(estimateLineId, requestItemId, jobRoleId, jobRoleCode, task, estimatedMd,
                    internalRateSnapshot, sellingRateSnapshot, internalAmount, sellingAmount, assumptions,
                    sharedWorkKey, estimateStatus, estimateEditReason, createdAt, createdBy, confirmedAt,
                    confirmedBy, itemIds, null);
        }

        public EstimateLineResponse(
                UUID estimateLineId, UUID requestItemId, UUID jobRoleId, String jobRoleCode,
                String task, BigDecimal estimatedMd, BigDecimal internalRateSnapshot,
                BigDecimal sellingRateSnapshot, BigDecimal internalAmount, BigDecimal sellingAmount,
                String assumptions, String sharedWorkKey, String estimateStatus, String estimateEditReason,
                OffsetDateTime createdAt, UUID createdBy, OffsetDateTime confirmedAt, UUID confirmedBy
        ) {
            this(estimateLineId, requestItemId, jobRoleId, jobRoleCode, task, estimatedMd,
                    internalRateSnapshot, sellingRateSnapshot, internalAmount, sellingAmount, assumptions,
                    sharedWorkKey, estimateStatus, estimateEditReason, createdAt, createdBy, confirmedAt,
                    confirmedBy, List.of(requestItemId));
        }

        public EstimateLineResponse(
                UUID estimateLineId,
                UUID requestItemId,
                UUID jobRoleId,
                String jobRoleCode,
                String task,
                BigDecimal estimatedMd,
                BigDecimal internalRateSnapshot,
                BigDecimal sellingRateSnapshot,
                BigDecimal internalAmount,
                BigDecimal sellingAmount,
                String assumptions,
                String estimateStatus,
                String estimateEditReason,
                OffsetDateTime createdAt,
                UUID createdBy,
                OffsetDateTime confirmedAt,
                UUID confirmedBy
        ) {
            this(estimateLineId, requestItemId, jobRoleId, jobRoleCode, task,
                    estimatedMd, internalRateSnapshot, sellingRateSnapshot, internalAmount, sellingAmount,
                    assumptions, null, estimateStatus, estimateEditReason, createdAt, createdBy, confirmedAt, confirmedBy);
        }

        public EstimateLineResponse(
                UUID estimateLineId,
                UUID requestItemId,
                String jobRoleCode,
                String task,
                BigDecimal estimatedMd,
                BigDecimal internalAmount,
                BigDecimal sellingAmount,
                String assumptions,
                String estimateStatus,
                UUID createdBy,
                OffsetDateTime createdAt
        ) {
            this(estimateLineId, requestItemId, UUID.randomUUID(), jobRoleCode, task,
                    estimatedMd, BigDecimal.ZERO, BigDecimal.ZERO, internalAmount, sellingAmount,
                    assumptions, null, estimateStatus, null, createdAt, createdBy, null, null);
        }
    }

    /** PM 작업 라인 수정 요청 */
    public record EstimateLineUpdateRequest(
            @NotBlank String task,
            @NotNull UUID jobRoleId,
            UUID roleRateId,
            @NotNull @DecimalMin("0.0") BigDecimal estimatedMd,
            String assumptions,
            @NotBlank String estimateEditReason,
            Boolean billable
    ) {
        public EstimateLineUpdateRequest(String task, UUID role, UUID rate, BigDecimal md, String assumptions, String reason) {
            this(task,role,rate,md,assumptions,reason,null);
        }
    }

    public record LineAddRequest(@NotNull UUID requestItemId, String expectedInputHash,
            @NotBlank String task, @NotNull UUID jobRoleId, @NotNull @DecimalMin("0.0") BigDecimal estimatedMd,
            Boolean billable, String assumptions, @NotBlank String reason, UUID roleRateId) {
        public LineAddRequest(UUID requestItemId, String expectedInputHash, String task, UUID jobRoleId,
                BigDecimal estimatedMd, Boolean billable, String assumptions, String reason) {
            this(requestItemId, expectedInputHash, task, jobRoleId, estimatedMd, billable, assumptions, reason, null);
        }
    }
    public record ReviewRequest(@NotNull UUID reviewerMemberId, @NotBlank String expectedContentHash, @NotBlank String memo) {}

    public record AppliedRateCard(UUID versionId, Integer versionNo) {}

    public record EstimationBasis(
            List<AppliedRateCard> rateCards,
            boolean rateCardsComplete,
            Integer baselineVersionNo,
            Integer reviewVersionNo,
            OffsetDateTime appliedAt
    ) {}

    /** 영향 산정 요약 응답 (차주 계산서 v1 확장 필드 포함) */
    public record EstimateSummaryResponse(
            BigDecimal totalMd,
            Map<String, BigDecimal> mdByRole,
            BigDecimal totalCost,
            BigDecimal totalPrice,
            BigDecimal margin,
            String currency,
            List<EstimateLineResponse> lines,

            // 차주 계산식 v1 대비 확장 필드 (선택/null 허용)
            BigDecimal subtotal,
            BigDecimal discount,
            BigDecimal contingency,
            BigDecimal supplyAmount,
            BigDecimal vat,
            BigDecimal grandTotal,
            Integer scheduleDays,
            String estimatedCompletionDate,
            com.fasterxml.jackson.databind.JsonNode pricing,
            EstimationBasis estimationBasis,
            String calculationUnavailableReason
    ) {
        public EstimateSummaryResponse(BigDecimal totalMd, Map<String, BigDecimal> mdByRole,
                BigDecimal totalCost, BigDecimal totalPrice, BigDecimal margin, String currency,
                List<EstimateLineResponse> lines, BigDecimal subtotal, BigDecimal discount, BigDecimal contingency,
                BigDecimal supplyAmount, BigDecimal vat, BigDecimal grandTotal, Integer scheduleDays,
                String estimatedCompletionDate, com.fasterxml.jackson.databind.JsonNode pricing, EstimationBasis estimationBasis) {
            this(totalMd, mdByRole, totalCost, totalPrice, margin, currency, lines, subtotal, discount, contingency,
                    supplyAmount, vat, grandTotal, scheduleDays, estimatedCompletionDate, pricing, estimationBasis, null);
        }
        public EstimateSummaryResponse(BigDecimal totalMd, Map<String, BigDecimal> mdByRole,
                BigDecimal totalCost, BigDecimal totalPrice, BigDecimal margin, String currency,
                List<EstimateLineResponse> lines, BigDecimal subtotal, BigDecimal discount, BigDecimal contingency,
                BigDecimal supplyAmount, BigDecimal vat, BigDecimal grandTotal, Integer scheduleDays,
                String estimatedCompletionDate, com.fasterxml.jackson.databind.JsonNode pricing) {
            this(totalMd, mdByRole, totalCost, totalPrice, margin, currency, lines, subtotal, discount,
                    contingency, supplyAmount, vat, grandTotal, scheduleDays, estimatedCompletionDate, pricing, null);
        }

        public EstimateSummaryResponse(BigDecimal totalMd, Map<String,BigDecimal> mdByRole,
                BigDecimal totalCost, BigDecimal totalPrice, BigDecimal margin, String currency,
                List<EstimateLineResponse> lines, BigDecimal subtotal, BigDecimal discount, BigDecimal contingency,
                BigDecimal supplyAmount, BigDecimal vat, BigDecimal grandTotal, Integer scheduleDays,
                String estimatedCompletionDate) {
            this(totalMd,mdByRole,totalCost,totalPrice,margin,currency,lines,subtotal,discount,contingency,
                supplyAmount,vat,grandTotal,scheduleDays,estimatedCompletionDate,null);
        }
        public EstimateSummaryResponse(
                BigDecimal totalMd,
                Map<String, BigDecimal> mdByRole,
                BigDecimal totalCost,
                BigDecimal totalPrice,
                BigDecimal margin,
                String currency,
                List<EstimateLineResponse> lines
        ) {
            this(totalMd, mdByRole, totalCost, totalPrice, margin, currency, lines,
                    null, null, null, null, null, null, null, null);
        }
    }

    /** Approve exactly the currently displayed, undelivered E draft. */
    public record ApprovalRequest(
            @NotBlank @jakarta.validation.constraints.Pattern(regexp = "[a-f0-9]{64}") String expectedContentHash,
            @NotBlank String reason
    ) {}

    /** 내부 결재 승인 응답 */
    public record InternalApprovalResponse(
            UUID internalApprovalId,
            UUID proposalVersionId,
            UUID companyMemberId,
            UUID requesterMemberId,
            String internalApprovalStatus,
            String approvalReason,
            String approvedContentHash,
            OffsetDateTime requestedAt,
            OffsetDateTime approvalDecidedAt
    ) {}

    /** 작업 라인 생성 커맨드 (내부 서비스용) */
    public record EstimateLineCreateCommand(
            UUID requestItemId,
            UUID jobRoleId,
            UUID roleRateId,
            String task,
            BigDecimal estimatedMd,
            BigDecimal internalRateSnapshot,
            BigDecimal sellingRateSnapshot,
            String assumptions,
            UUID createdBy
    ) {}
}
