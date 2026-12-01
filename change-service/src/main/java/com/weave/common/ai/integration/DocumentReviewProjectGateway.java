package com.weave.common.ai.integration;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

public interface DocumentReviewProjectGateway {
    java.util.Optional<UUID> findProjectId(UUID documentReviewId);
    void reportCompleted(UUID documentReviewId, UUID aiAnalysisId, JsonNode output);
    void reportFailed(UUID aiAnalysisId, String errorCode, boolean retryable);
}
