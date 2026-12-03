package com.weave.project.integration;

import com.weave.global.internalapi.InternalApiClient;
import com.weave.global.auth.HttpProjectMembershipLookup;
import com.weave.project.exception.ProjectErrorCode;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression("'${app.identity.base-url:}'.length() > 0")
public class HttpProjectIdentityGateway implements ProjectIdentityGateway {
    private final InternalApiClient client;
    private final HttpProjectMembershipLookup memberships;
    public HttpProjectIdentityGateway(@Value("${app.identity.base-url}") String url,
            @Value("${app.internal.service-token:}") String token,
            @Value("${app.identity.timeout:3s}") Duration timeout) {
        client = new InternalApiClient(url, token, timeout, ProjectErrorCode.EXTERNAL_NOT_CONNECTED);
        memberships = new HttpProjectMembershipLookup(client);
    }
    public void assertProjectAccess(UUID member, UUID project) {
        client.postNoContent("/internal/v1/auth/project-permissions/check", Map.of("companyMemberId", member, "projectId", project, "permission", "ACCESS"));
    }
    public UUID addProjectMember(UUID company, UUID project, UUID member, ProjectRole role, UUID addedBy) {
        return client.post("/internal/v1/auth/project-members", Map.of("companyId", company, "projectId", project, "companyMemberId", member, "role", role, "addedBy", addedBy), MemberResponse.class).projectMemberId();
    }
    public Optional<ProjectRole> getProjectRole(UUID project, UUID member) {
        return client.getOptional("/internal/v1/auth/project-members/role?projectId={projectId}&companyMemberId={companyMemberId}", RoleResponse.class, project, member).map(v -> ProjectRole.valueOf(v.role()));
    }
    @Override
    public Optional<ProjectRole> getCurrentProjectRole(UUID project, UUID member) {
        return memberships.findRole(member, project).map(ProjectRole::valueOf);
    }
    public Set<UUID> getProjectIdsOf(UUID member) {
        return client.get("/internal/v1/auth/members/{companyMemberId}/project-ids", UUID[].class, member) instanceof UUID[] ids ? Set.of(ids) : Set.of();
    }
    public Map<UUID, List<MemberSummary>> getProjectManagers(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        var response = client.post("/internal/v1/auth/project-managers/query", Map.of("projectIds", ids), new org.springframework.core.ParameterizedTypeReference<Map<UUID,List<MemberSummary>>>() {});
        return response;
    }
    public Map<UUID, MemberSummary> getMemberSummaries(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        return client.post("/internal/v1/auth/members/summaries/query", Map.of("companyMemberIds", ids),
                new org.springframework.core.ParameterizedTypeReference<Map<UUID, MemberSummary>>() {});
    }
    public void recordAudit(AuditRecord record) { client.postNoContent("/internal/v1/auth/audits", record); }
    public void assertChangeRequestPermission(UUID member, UUID project, String action) {
        client.postNoContent("/internal/v1/auth/change-request-permissions/check", Map.of("companyMemberId", member, "projectId", project, "action", action));
    }
    record MemberResponse(UUID projectMemberId) {}
    record RoleResponse(String role) {}
}
