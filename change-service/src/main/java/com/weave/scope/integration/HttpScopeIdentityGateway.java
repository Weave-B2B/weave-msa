package com.weave.scope.integration;

import com.weave.global.internalapi.InternalApiClient;
import com.weave.scope.exception.ScopeErrorCode;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** 인증 서비스의 프로젝트 접근·감사 내부 API를 범위 판단에 제공한다. */
@Component
@ConditionalOnExpression("'${app.identity.base-url:}'.length() > 0")
public class HttpScopeIdentityGateway implements ScopeIdentityGateway {
    private final InternalApiClient client;

    public HttpScopeIdentityGateway(@Value("${app.identity.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.identity.timeout:3s}") Duration timeout) {
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout,
                ScopeErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    @Override
    public void assertProjectAccess(UUID actorMemberId, UUID projectId) {
        client.postNoContent("/internal/v1/auth/project-permissions/check",
                new Permission(actorMemberId, projectId, "ACCESS"));
    }

    @Override
    public void recordAudit(AuditRecord record) {
        client.postNoContent("/internal/v1/auth/audits", record);
    }

    private record Permission(UUID companyMemberId, UUID projectId, String permission) {
    }
}
