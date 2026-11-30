package com.weave.project.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.BusinessException;
import com.weave.project.exception.ProjectErrorCode;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedProjectMarginGateway implements ProjectMarginGateway {
    private BusinessException unavailable() { return new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED); }
    public List<FinalizedAgreementAmount> listFinalizedAmounts(UUID id) { throw unavailable(); }
    public boolean hasFinalizedItems(List<UUID> ids) { throw unavailable(); }
    public CurrentReviewItems getCurrentReviewItems(UUID id) { throw unavailable(); }
    public boolean isCurrentEstimateReview(UUID a, UUID b) { throw unavailable(); }
    public ReviewDetail getReviewDetail(UUID a, UUID b, UUID c) { throw unavailable(); }
    public EstimateSummary getEstimateSummary(UUID a, UUID b) { throw unavailable(); }
    public boolean isCalculationCurrent(UUID a, JsonNode b) { throw unavailable(); }
    public boolean hasInvalidatedImpact(UUID id) { throw unavailable(); }
}
