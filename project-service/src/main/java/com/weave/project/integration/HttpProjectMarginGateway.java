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

/** change-service의 마진 계산용 조회 계약을 한 창구로 묶는다. 네 필드가 같은 빈을 받는 것은 호출 서비스가 하나이기 때문이다. */
@Component
@ConditionalOnExpression("'${app.change.base-url:}'.length() > 0")
public class HttpProjectMarginGateway implements ProjectMarginGateway {
    private final InternalApiClient client;

    public HttpProjectMarginGateway(@Value("${app.change.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.change.timeout:3s}") Duration timeout) {
        client = new InternalApiClient(baseUrl, token, timeout, ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    public List<FinalizedAgreementAmount> listFinalizedAmounts(UUID projectId) {
        return client.get("/internal/v1/agreements/finalized-amounts?projectId={projectId}", new ParameterizedTypeReference<List<FinalizedAgreementAmount>>() {}, projectId);
    }
    public boolean hasFinalizedItems(List<UUID> keys) {
        return client.post("/internal/v1/agreements/finalized-items/exists", new Ids(keys), Exists.class).exists();
    }
    public CurrentReviewItems getCurrentReviewItems(UUID requestId) {
        return client.get("/internal/v1/change-requests/{requestId}/current-review-items", CurrentReviewItems.class, requestId);
    }
    public boolean isCurrentEstimateReview(UUID requestId, UUID reviewVersionId) {
        return client.get("/internal/v1/estimates/review-versions/{reviewVersionId}/current?requestId={requestId}", Exists.class, reviewVersionId, requestId).exists();
    }
    public ReviewDetail getReviewDetail(UUID projectId, UUID requestId, UUID reviewVersionId) {
        return client.get("/internal/v1/change-requests/{requestId}/review-versions/{reviewVersionId}?projectId={projectId}", ReviewDetail.class, requestId, reviewVersionId, projectId);
    }
    public EstimateSummary getEstimateSummary(UUID reviewVersionId, UUID memberId) {
        return client.getWithHeader("/internal/v1/estimates/review-versions/{reviewVersionId}/summary", EstimateSummary.class, "X-Actor-Member-Id", memberId, reviewVersionId);
    }
    public boolean isCalculationCurrent(UUID reviewVersionId, JsonNode pricing) {
        return client.post("/internal/v1/estimates/review-versions/{reviewVersionId}/calculation-current", pricing, Exists.class, reviewVersionId).exists();
    }
    public boolean hasInvalidatedImpact(UUID requestId) {
        return client.get("/internal/v1/change-requests/{requestId}/impact-invalidated", Exists.class, requestId).exists();
    }

    private record Ids(List<UUID> ids) {}
    private record Exists(boolean exists) {}
}
