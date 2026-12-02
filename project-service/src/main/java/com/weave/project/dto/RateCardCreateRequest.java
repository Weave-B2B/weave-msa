package com.weave.project.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A-33 새 단가표 버전 등록 — 단가는 1MD 기준 */
public record RateCardCreateRequest(
        @NotNull LocalDate rateEffectiveDate,
        @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("24") BigDecimal hoursPerMd,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$", message = "대문자 3자리여야 합니다.") String rateCurrency,
        @NotEmpty List<@Valid @NotNull RoleRateRequest> roleRates
) {
    public record RoleRateRequest(
            @NotNull UUID jobRoleId,
            @NotNull @DecimalMin("0") BigDecimal internalRate,
            @NotNull @DecimalMin("0") BigDecimal sellingRate,
            RateGrade grade
    ) {
        public RoleRateRequest {
            if (grade == null) grade = RateGrade.UNSPECIFIED;
        }

        public RoleRateRequest(UUID jobRoleId, BigDecimal internalRate, BigDecimal sellingRate) {
            this(jobRoleId, internalRate, sellingRate, RateGrade.UNSPECIFIED);
        }
    }
}
