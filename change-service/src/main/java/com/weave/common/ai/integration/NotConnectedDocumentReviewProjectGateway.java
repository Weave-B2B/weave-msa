package com.weave.common.ai.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.exception.BusinessException;
import java.util.UUID;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

@Component
@Fallback
public class NotConnectedDocumentReviewProjectGateway implements DocumentReviewProjectGateway {
    private BusinessException unavailable() { return new BusinessException(GlobalErrorCode.SERVICE_UNAVAILABLE); }
    public void reportCompleted(UUID documentReviewId, UUID aiAnalysisId, JsonNode output) { throw unavailable(); }
    public void reportFailed(UUID aiAnalysisId, String errorCode, boolean retryable) { throw unavailable(); }
    public java.util.Optional<UUID> findProjectId(UUID documentReviewId) { throw unavailable(); }
}
