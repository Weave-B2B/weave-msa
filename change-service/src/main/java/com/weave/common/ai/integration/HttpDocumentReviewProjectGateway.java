package com.weave.common.ai.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${app.project.base-url:}'.length() > 0")
public class HttpDocumentReviewProjectGateway implements DocumentReviewProjectGateway {
    private final InternalApiClient client;
    public HttpDocumentReviewProjectGateway(@Value("${app.project.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.project.timeout:3s}") Duration timeout) {
        client = new InternalApiClient(baseUrl, token, timeout, GlobalErrorCode.SERVICE_UNAVAILABLE);
    }
    @Override public java.util.Optional<UUID> findProjectId(UUID documentReviewId) {
        return client.getOptional("/internal/v1/document-reviews/{id}/project", Project.class, documentReviewId)
                .map(Project::projectId);
    }
    public void reportCompleted(UUID documentReviewId, UUID aiAnalysisId, JsonNode output) {
        client.postNoContent("/internal/v1/document-reviews/{documentReviewId}/ai-result",
                new Completed(aiAnalysisId, output), documentReviewId);
    }
    public void reportFailed(UUID aiAnalysisId, String errorCode, boolean retryable) {
        client.postNoContent("/internal/v1/document-reviews/ai-failures", new Failed(aiAnalysisId, errorCode, retryable));
    }
    private record Completed(UUID aiAnalysisId, JsonNode output) {}
    private record Failed(UUID aiAnalysisId, String errorCode, boolean retryable) {}
    private record Project(UUID projectId) {}
}
