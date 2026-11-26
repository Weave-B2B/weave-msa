package com.weave.scope.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * C-08 근거 제외 응답
 */
public record EvidenceExclusionResponse(
        UUID itemEvidenceId,
        UUID requestItemId,
        String exclusionReason,
        UUID excludedBy,
        OffsetDateTime excludedAt
) {
}
