package com.weave.scope.integration;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** 접근 권한·감사 기록 계약. 감사 기록은 기존 업무 트랜잭션에 함께 참여한다. */
public interface ScopeIdentityGateway {
    void assertProjectAccess(UUID actorMemberId, UUID projectId);

    void recordAudit(AuditRecord record);

    record AuditRecord(UUID companyId, UUID projectId, String targetType, UUID targetId,
                       String action, UUID changedBy, Map<String, Object> before,
                       Map<String, Object> after, String reason, OffsetDateTime occurredAt) {}
}
