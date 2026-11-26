package com.weave.scope.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * C-08 근거 제외 요청
 */
public record ExcludeEvidenceRequest(
        @NotBlank
        String exclusionReason
) {
}
