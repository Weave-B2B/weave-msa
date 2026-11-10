package com.weave.project.dto;

import com.weave.project.entity.RateCardVersion;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A-31 단가표 버전 목록 항목 */
public record RateCardSummaryResponse(
        UUID rateCardVersionId,
        Integer rateCardVersionNo,
        LocalDate rateEffectiveDate,
        String rateCurrency,
        long roleCount,
        boolean isCurrent,
        OffsetDateTime createdAt
) {
    public static RateCardSummaryResponse of(RateCardVersion v, long roleCount, boolean isCurrent) {
        return new RateCardSummaryResponse(v.getRateCardVersionId(), v.getRateCardVersionNo(),
                v.getRateEffectiveDate(), v.getRateCurrency(), roleCount, isCurrent, v.getCreatedAt());
    }
}
