package com.weave.project.integration;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** 프로젝트 마진 계산이 change-service에 요구하는 최소 창구. */
public interface ProjectMarginGateway {
    List<FinalizedAgreementAmount> listFinalizedAmounts(UUID projectId);
    boolean hasFinalizedItems(List<UUID> stableItemKeys);
    CurrentReviewItems getCurrentReviewItems(UUID requestId);
    boolean isCurrentEstimateReview(UUID requestId, UUID reviewVersionId);
    ReviewDetail getReviewDetail(UUID projectId, UUID requestId, UUID reviewVersionId);
    EstimateSummary getEstimateSummary(UUID reviewVersionId, UUID memberId);
    boolean isCalculationCurrent(UUID reviewVersionId, JsonNode pricing);
    boolean hasInvalidatedImpact(UUID requestId);

    record FinalizedAgreementAmount(UUID agreementId, BigDecimal amount, String currency, OffsetDateTime finalizedAt) {}
    record CurrentReviewItems(UUID requestId, UUID projectId, UUID reviewVersionId, List<UUID> itemIds) {}
    record ReviewDetail(List<Item> items) { public record Item(UUID requestItemId, UUID stableItemKey, String changeKind) {} }
    record EstimateSummary(String currency, BigDecimal supplyAmount, JsonNode pricing, List<EstimateLine> lines) {}
    record EstimateLine(UUID requestItemId, List<UUID> itemIds) {}
}
