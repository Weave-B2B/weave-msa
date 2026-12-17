package com.weave.change.integration;

import com.weave.changerequest.exception.ChangeRequestErrorCode;
import com.weave.global.internalapi.InternalApiClient;
import com.weave.global.auth.HttpProjectMembershipLookup;
import java.time.Duration;
import java.util.UUID;
import java.util.List;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/** 인증 서비스의 프로젝트 권한·변경 권한·담당자·감사 내부 API를 변경 처리에 제공한다. */
@Component
@ConditionalOnExpression("'${app.identity.base-url:}'.length() > 0")
public class HttpChangeIdentityGateway implements ChangeIdentityGateway {
    private final InternalApiClient client;
    private final HttpProjectMembershipLookup memberships;

    public HttpChangeIdentityGateway(@Value("${app.identity.base-url}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.identity.timeout:3s}") Duration timeout) {
        this.client = new InternalApiClient(baseUrl, serviceToken, timeout,
                ChangeRequestErrorCode.EXTERNAL_NOT_CONNECTED);
        this.memberships = new HttpProjectMembershipLookup(client);
    }

    @Override public void assertProjectNotReadOnly(UUID actorMemberId, UUID projectId) { memberships.assertNotReadOnly(actorMemberId, projectId); }
    @Override
    public void assertProjectAccess(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "ACCESS");
    }
    @Override public void assertAiAnalysisReadAccess(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "AI_ANALYSIS_READ");
    }

    @Override
    public void assertCanApprove(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "APPROVE");
    }

    @Override
    public void assertCanReadCost(UUID actorMemberId, UUID projectId) {
        checkProjectPermission(actorMemberId, projectId, "COST_READ");
    }

    @Override
    public void assertChangeRequestPermission(UUID actorMemberId, UUID projectId,
            ChangeRequestAction action) {
        client.postNoContent("/internal/v1/auth/change-request-permissions/check",
                new ChangeRequestPermission(actorMemberId, projectId, action.name()));
    }

    @Override
    public void validateAssignee(UUID projectId, UUID assigneeMemberId) {
        client.postNoContent("/internal/v1/auth/assignees/validate",
                new Assignee(projectId, assigneeMemberId));
    }

    @Override
    public void recordAudit(AuditRecord record) {
        client.postNoContent("/internal/v1/auth/audits", record);
    }

    @Override
    public List<MemberSummary> getApprovers(UUID projectId) {
        return client.get("/internal/v1/auth/projects/{projectId}/approvers",
                new ParameterizedTypeReference<>() {}, projectId);
    }
    @Override public java.util.Set<UUID> getProjectIdsOf(UUID memberId) {
        return client.get("/internal/v1/auth/members/{memberId}/project-ids", new ParameterizedTypeReference<>() {}, memberId);
    }

    @Override public java.time.OffsetDateTime getMemberJoinedAt(UUID memberId) {
        java.util.Map<String, java.time.OffsetDateTime> body = client.get("/internal/v1/auth/members/{memberId}/joined-at",
                new ParameterizedTypeReference<>() {}, memberId);
        return body.get("joinedAt");
    }

    private void checkProjectPermission(UUID actorMemberId, UUID projectId, String permission) {
        client.postNoContent("/internal/v1/auth/project-permissions/check",
                new ProjectPermission(actorMemberId, projectId, permission));
    }

    private record ProjectPermission(UUID companyMemberId, UUID projectId, String permission) {
    }

    private record ChangeRequestPermission(UUID companyMemberId, UUID projectId, String action) {
    }

    private record Assignee(UUID projectId, UUID assigneeMemberId) {
    }
}
