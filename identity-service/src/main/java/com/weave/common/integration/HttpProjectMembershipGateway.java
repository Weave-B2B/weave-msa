package com.weave.common.integration;

import com.weave.common.exception.CommonErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${app.project.base-url:}'.length() > 0")
public class HttpProjectMembershipGateway implements ProjectMembershipGateway {
    private final InternalApiClient client;
    public HttpProjectMembershipGateway(@Value("${app.project.base-url}") String url,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.project.timeout:3s}") Duration timeout) {
        client = new InternalApiClient(url, token, timeout, CommonErrorCode.EXTERNAL_NOT_CONNECTED);
    }
    public Optional<UUID> findCompanyId(UUID projectId) {
        return client.getOptional("/internal/v1/projects/{projectId}/membership", Membership.class, projectId).map(Membership::companyId);
    }
    record Membership(UUID projectId, UUID companyId) {}
}
