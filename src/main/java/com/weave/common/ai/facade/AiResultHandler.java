package com.weave.common.ai.facade;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/** Business modules implement this without making common depend on their packages. */
public interface AiResultHandler {
    String analysisType();
    void onCompleted(UUID aiAnalysisId, UUID reviewVersionId, JsonNode output);
    void onFailed(UUID aiAnalysisId, String errorCode, boolean retryable);
}
