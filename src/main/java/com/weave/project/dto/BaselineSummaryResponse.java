package com.weave.project.dto;

import com.weave.project.entity.Baseline;
import com.weave.project.entity.enums.BaselineStatus;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

/** A-16 기준선 이력 항목 */
public record BaselineSummaryResponse(
        UUID baselineId,
        Integer baselineVersionNo,
        BaselineStatus baselineStatus,
        LocalDate baselineEffectiveDate,
        String changeReason,
        long documentCount,
        OffsetDateTime createdAt,
        UUID createdBy
) {
    public static BaselineSummaryResponse of(Baseline b, long documentCount) {
        return new BaselineSummaryResponse(b.getBaselineId(), b.getBaselineVersionNo(), b.getBaselineStatus(),
                b.getBaselineEffectiveDate(), b.getChangeReason(), documentCount, b.getCreatedAt(), b.getCreatedBy());
    }
}
