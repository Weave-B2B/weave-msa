package com.weave.project.integration;

import java.time.OffsetDateTime;
import java.util.*;

public interface ProjectIdentityGateway {
    void assertProjectAccess(UUID companyMemberId, UUID projectId);
    UUID addProjectMember(UUID companyId, UUID projectId, UUID companyMemberId, ProjectRole role, UUID addedBy);
    Optional<ProjectRole> getProjectRole(UUID projectId, UUID companyMemberId);
    default Optional<ProjectRole> getCurrentProjectRole(UUID projectId, UUID companyMemberId) {
        return getProjectRole(projectId, companyMemberId);
    }
    Set<UUID> getProjectIdsOf(UUID companyMemberId);
    Map<UUID, List<MemberSummary>> getProjectManagers(Collection<UUID> projectIds);
    Map<UUID, MemberSummary> getMemberSummaries(Collection<UUID> companyMemberIds);
    void recordAudit(AuditRecord record);
    void assertChangeRequestPermission(UUID companyMemberId, UUID projectId, String action);
    record MemberSummary(UUID companyMemberId, String memberName, String memberEmail) {}
    enum ProjectRole { PM, PROJECT_MANAGER, APPROVER, MEMBER, DEVELOPER, VIEWER }
    record AuditRecord(UUID companyId, UUID projectId, String targetType, UUID targetId, String action,
                       UUID changedBy, Map<String,Object> before, Map<String,Object> after, String reason,
                       OffsetDateTime occurredAt) {}
}
