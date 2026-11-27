package com.weave.project.integration;

import com.weave.global.internalapi.InternalApiClient;
import com.weave.project.exception.ProjectErrorCode;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${app.billing.base-url:}'.length() > 0")
public class HttpProjectBillingGateway implements ProjectBillingGateway {
    private final InternalApiClient client;

    public HttpProjectBillingGateway(@Value("${app.billing.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.billing.timeout:3s}") Duration timeout) {
        this.client = new InternalApiClient(baseUrl, token, timeout, ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    @Override
    public Map<UUID, List<UnbilledSummary>> getProjectUnbilledSummaries(List<UUID> projectIds) {
        if (projectIds.isEmpty()) return Map.of();
        return client.post("/internal/v1/billing/projects/unbilled-summaries", new Request(projectIds),
                new ParameterizedTypeReference<Map<UUID, List<UnbilledSummary>>>() {
                });
    }

    public record Request(List<UUID> projectIds) {}
}
