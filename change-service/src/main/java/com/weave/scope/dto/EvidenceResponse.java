package com.weave.scope.dto;

import com.weave.scope.entity.enums.ConflictType;
import com.weave.scope.entity.enums.EvidenceOrigin;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * C-07 근거 수동 추가 응답
 */
public record EvidenceResponse(
        UUID itemEvidenceId,
        UUID requestItemId,
        UUID documentChunkId,
        String quote,
        EvidenceOrigin evidenceOrigin,
        ConflictType conflictType,
        Boolean locationVerified,
        UUID createdBy,
        OffsetDateTime createdAt
) {
}
