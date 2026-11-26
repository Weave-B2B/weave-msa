package com.weave.project.integration;

import com.weave.global.exception.BusinessException;
import com.weave.project.exception.ProjectErrorCode;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
@Primary
@ConditionalOnExpression("'${app.billing.base-url:}'.length() > 0")
public class HttpProjectBillingGateway implements ProjectBillingGateway {
    private final RestClient client;
    private final String baseUrl;

    public HttpProjectBillingGateway(@Value("${app.billing.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.billing.timeout:3s}") Duration timeout) {
        this.baseUrl = baseUrl;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        this.client = RestClient.builder().requestFactory(factory)
                .defaultHeader("X-Internal-Token", token).build();
    }

    @Override
    public Map<UUID, List<UnbilledSummary>> getProjectUnbilledSummaries(List<UUID> projectIds) {
        if (projectIds.isEmpty()) return Map.of();
        try {
            Map<UUID, List<UnbilledSummary>> response = client.post().uri(URI.create(baseUrl + "/internal/v1/billing/projects/unbilled-summaries"))
                    .body(new Request(projectIds)).retrieve()
                    .onStatus(HttpStatusCode::isError, (request, result) -> {
                        throw new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
                    }).body(new org.springframework.core.ParameterizedTypeReference<Map<UUID, List<UnbilledSummary>>>() {});
            if (response == null) {
                throw new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
            }
            return response;
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            throw new BusinessException(ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
        }
    }

    public record Request(List<UUID> projectIds) {}
}
