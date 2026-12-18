package com.weave.run.integration;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.weave.global.internalapi.InternalApiClient;
import com.weave.run.exception.RunErrorCode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/** 인증 서비스의 실행 권한 내부 API를 실행 처리에 제공한다. */
@Component
@ConditionalOnExpression("'${app.identity.base-url:}'.length() > 0")
public class HttpRunAuthorizationGateway implements RunAuthorizationGateway {
    private final InternalApiClient client;

    public HttpRunAuthorizationGateway(@Value("${app.identity.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.identity.timeout:3s}") Duration timeout) {
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout, RunErrorCode.EXTERNAL_NOT_CONNECTED);
    }

    @Override
    public void assertProjectAccess(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "ACCESS");
    }

    @Override
    public void assertCanShareProjectIntegration(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "SHARE_PROJECT_INTEGRATION");
    }

    @Override
    public void assertCanApprove(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "APPROVE");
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
    public String findMemberName(UUID companyMemberId) {
        Map<UUID, MemberName> members = client.post("/internal/v1/auth/members/summaries/query",
                Map.of("companyMemberIds", List.of(companyMemberId)), new ParameterizedTypeReference<>() {});
        MemberName member = members.get(companyMemberId);
        return member == null ? null : member.memberName();
    }

    private void checkProjectPermission(UUID actorMemberId, UUID projectId, String permission) {
        client.postNoContent("/internal/v1/auth/project-permissions/check",
                new Permission(actorMemberId, projectId, permission));
    }

    private void checkChangePermission(UUID actorMemberId, UUID projectId, String action) {
        client.postNoContent("/internal/v1/auth/change-request-permissions/check",
                new Action(actorMemberId, projectId, action));
    }

    private record Permission(UUID companyMemberId, UUID projectId, String permission) {
    }

    private record Action(UUID companyMemberId, UUID projectId, String action) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record MemberName(String memberName) {}
}
