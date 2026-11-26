package com.weave.identity.internal.dto;

import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

public record AuditRecordRequest(@NotNull UUID companyId, UUID projectId, @NotNull String targetType,
                                 @NotNull UUID targetId, @NotNull String action, @NotNull UUID changedBy,
                                 Map<String, Object> before, Map<String, Object> after, String reason,
                                 OffsetDateTime occurredAt) {
}
