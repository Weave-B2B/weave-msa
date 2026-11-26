package com.weave.project.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

/** A-12·A-13에서 등록하면서 새 기준선도 만들 때 */
public record BaselineChangeRequest(
        @NotNull LocalDate baselineEffectiveDate,
        @NotBlank String changeReason
) {
}
