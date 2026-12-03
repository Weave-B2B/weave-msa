package com.weave.change.integration;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** 변경 처리의 인증·조직 계약. 구현은 조립 앱 또는 원격 연결 계층이 제공한다. */
public interface ChangeIdentityGateway {
    void assertProjectAccess(UUID actorMemberId, UUID projectId);
    void assertProjectNotReadOnly(UUID actorMemberId, UUID projectId);
    void assertAiAnalysisReadAccess(UUID actorMemberId, UUID projectId);
    void assertCanApprove(UUID actorMemberId, UUID projectId);
    void assertChangeRequestPermission(UUID actorMemberId, UUID projectId, ChangeRequestAction action);
    void validateAssignee(UUID projectId, UUID assigneeMemberId);
    void recordAudit(AuditRecord record);
    java.util.List<MemberSummary> getApprovers(UUID projectId);
    java.util.Set<UUID> getProjectIdsOf(UUID memberId);

    enum ChangeRequestAction { READ, CREATE, UPDATE, ASSIGN, ANALYZE }

    record AuditRecord(UUID companyId, UUID projectId, String targetType, UUID targetId,
                       String action, UUID changedBy, Map<String, Object> before,
                       Map<String, Object> after, String reason, OffsetDateTime occurredAt) {}
    record MemberSummary(UUID companyMemberId, String memberName, String memberEmail) {}
}
