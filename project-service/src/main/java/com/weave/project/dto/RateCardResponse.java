package com.weave.project.dto;

import com.weave.project.entity.RateCardVersion;
import com.weave.project.entity.RoleRate;
import com.weave.project.entity.enums.JobRoleCode;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/** A-30 currentRateCard / A-32 단가표 상세 */
public record RateCardResponse(
        UUID rateCardVersionId,
        Integer rateCardVersionNo,
        LocalDate rateEffectiveDate,
        BigDecimal hoursPerMd,
        String rateCurrency,
        List<RoleRateResponse> roleRates,
        OffsetDateTime createdAt,
        UUID createdBy
) {
    /** roleRates는 PM, UX, FE, BE, QA 순서 */
    public static RateCardResponse of(RateCardVersion v, List<RoleRate> roleRates) {
        List<RoleRateResponse> rates = roleRates.stream()
                .sorted(Comparator.comparing((RoleRate r) -> r.getJobRole().getJobRoleCode())
                        .thenComparing(RoleRate::getGrade))
                .map(RoleRateResponse::from)
                .toList();
        return new RateCardResponse(v.getRateCardVersionId(), v.getRateCardVersionNo(), v.getRateEffectiveDate(),
                plain(v.getHoursPerMd()), v.getRateCurrency(), rates, v.getCreatedAt(), v.getCreatedBy());
    }

    public record RoleRateResponse(
            UUID roleRateId,
            UUID jobRoleId,
            JobRoleCode jobRoleCode,
            String jobRoleName,
            BigDecimal internalRate,
            BigDecimal sellingRate,
            RateGrade grade
    ) {
        public RoleRateResponse(UUID rateId, UUID roleId, JobRoleCode code, String name, BigDecimal internal, BigDecimal selling) {
            this(rateId, roleId, code, name, internal, selling, RateGrade.UNSPECIFIED);
        }
        static RoleRateResponse from(RoleRate r) {
            return new RoleRateResponse(r.getRoleRateId(), r.getJobRole().getJobRoleId(),
                    r.getJobRole().getJobRoleCode(), r.getJobRole().getJobRoleName(),
                    plain(r.getInternalRate()), plain(r.getSellingRate()), r.getGrade());
        }
    }

    /** 8.00 → 8, 500000.00 → 500000 */
    static BigDecimal plain(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }
}
