package com.weave.estimate.integration;

import com.weave.estimate.exception.EstimateErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import java.time.Duration;
import java.util.UUID;
import java.util.List;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** 인증 서비스의 견적 권한 내부 API를 견적 처리에 제공한다. */
@Component
@ConditionalOnExpression("'${app.identity.base-url:}'.length() > 0")
public class HttpEstimateAuthorizationGateway implements EstimateAuthorizationGateway {
    private final InternalApiClient client;

    public HttpEstimateAuthorizationGateway(@Value("${app.identity.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.identity.timeout:3s}") Duration timeout) {
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout,
                EstimateErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    @Override
    public void assertCanReadChangeRequest(UUID actorMemberId, UUID projectId) {
        checkChangePermission(actorMemberId, projectId, "READ");
    }

    @Override
    public void assertCanAnalyzeChangeRequest(UUID actorMemberId, UUID projectId) {
        checkChangePermission(actorMemberId, projectId, "ANALYZE");
    }

    @Override
    public void assertProjectAccess(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "ACCESS");
    }

    @Override
    public void assertCanApprove(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "APPROVE");
    }

    @Override public List<MemberSummary> getApprovers(UUID projectId) {
        return client.get("/internal/v1/auth/projects/{projectId}/approvers", new ParameterizedTypeReference<>() {}, projectId);
    }

    private void checkChangePermission(UUID actorMemberId, UUID projectId, String action) {
        client.postNoContent("/internal/v1/auth/change-request-permissions/check",
                new Action(actorMemberId, projectId, action));
    }

    private void checkProjectPermission(UUID actorMemberId, UUID projectId, String permission) {
        client.postNoContent("/internal/v1/auth/project-permissions/check",
                new Permission(actorMemberId, projectId, permission));
    }

    private record Action(UUID companyMemberId, UUID projectId, String action) {
    }

    private record Permission(UUID companyMemberId, UUID projectId, String permission) {
    }
}
