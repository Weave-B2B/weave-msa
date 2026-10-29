package com.weave.scope.dto;

import com.weave.scope.entity.enums.ConflictType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * C-07 근거 수동 추가 요청
 */
public record CreateEvidenceRequest(
        @NotNull
        UUID documentChunkId,

        @NotBlank
        String quote,

        // 없으면 충돌 없음
        ConflictType conflictType
) {
}
