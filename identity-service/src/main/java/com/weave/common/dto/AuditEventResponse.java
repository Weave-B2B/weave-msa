package com.weave.common.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/** detailsJson은 JSON object를 문자열로 담는다. 응답에서는 세부 변경 내용을 그대로 보존한다. */
public record AuditEventResponse(
        UUID auditEventId,
        UUID actorUserId,
        UUID actorCompanyMemberId,
        UUID companyId,
        UUID projectId,
        String action,
        String targetType,
        UUID targetId,
        String detailsJson,
        OffsetDateTime occurredAt
) { }
