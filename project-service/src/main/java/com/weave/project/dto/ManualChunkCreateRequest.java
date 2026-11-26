package com.weave.project.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** A-23 수동 근거(청크) 추가 — 원문에서 직접 고른 구간 */
public record ManualChunkCreateRequest(
        @NotBlank @Size(max = 20000) String chunkText,
        @Positive Integer pageNumber,
        @Size(max = 255) String paragraphRef,
        @PositiveOrZero Integer startOffset,
        @PositiveOrZero Integer endOffset
) {
}
