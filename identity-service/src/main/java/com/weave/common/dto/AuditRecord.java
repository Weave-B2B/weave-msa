package com.weave.common.dto;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

/** Shared audit contract for business modules. */
public record AuditRecord(UUID companyId, UUID projectId, String targetType, UUID targetId,
                          String action, UUID changedBy, Map<String, Object> before,
                          Map<String, Object> after, String reason, OffsetDateTime occurredAt) {
}
