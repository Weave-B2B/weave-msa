package com.weave.project.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.internalapi.InternalApiClient;
import com.weave.project.exception.ProjectErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${app.change.base-url:}'.length() > 0")
public class HttpProjectDocumentReviewGateway implements ProjectDocumentReviewGateway {
    private final InternalApiClient client;
    public HttpProjectDocumentReviewGateway(@Value("${app.change.base-url}") String url,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.change.timeout:3s}") Duration timeout) {
        client = new InternalApiClient(url, token, timeout, ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
    }
    public AiJob requestDocumentReview(UUID reviewId, UUID requestedBy, JsonNode input) {
        return client.post("/internal/v1/ai-analyses/document-reviews", new Request(reviewId, requestedBy, input), AiJob.class);
    }
    public List<DocumentJudgmentRef> getAiJudgmentRefs(UUID projectId, List<UUID> versionIds) {
        return client.post("/internal/v1/judgments/document-refs/query", new Query(projectId, versionIds),
                new ParameterizedTypeReference<List<DocumentJudgmentRef>>() {});
    }
    private record Request(UUID documentReviewId, UUID requestedBy, JsonNode input) {}
    private record Query(UUID projectId, List<UUID> documentVersionIds) {}
}
