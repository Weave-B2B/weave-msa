package com.weave.common.ai.dto;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Full analysis state, including the immutable input snapshot used for the model run. */
public record AiAnalysisView(UUID aiAnalysisId, UUID reviewVersionId, String analysisType, String analysisStatus,
                             JsonNode inputSnapshot, JsonNode result, String errorCode, boolean retryable,
                             UUID requestedBy, OffsetDateTime requestedAt, OffsetDateTime completedAt) {
}
