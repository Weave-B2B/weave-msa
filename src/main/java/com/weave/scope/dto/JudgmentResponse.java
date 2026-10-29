package com.weave.scope.dto;

import com.weave.scope.entity.enums.ScopeStatus;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * C-09 범위 판단 확정 응답
 */
public record JudgmentResponse(
        UUID pmJudgmentId,
        UUID requestItemId,
        ScopeStatus scopeStatus,
        String judgmentReason,
        UUID judgedBy,
        OffsetDateTime judgedAt,
        List<UUID> evidenceIds
) {
}
