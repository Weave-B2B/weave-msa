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
        UUID createdBy,
        /** 삭제할 수 없는 이유. null이면 삭제할 수 있다 (화면이 버튼을 미리 막는 데 쓴다) */
        String deleteBlockedReason,
        /** 휴지통에 넣은 시각 (휴지통 목록에서만) */
        OffsetDateTime deletedAt
) {
    public static BaselineSummaryResponse of(Baseline b, long documentCount) {
        return of(b, documentCount, null);
    }

    public static BaselineSummaryResponse of(Baseline b, long documentCount, String deleteBlockedReason) {
        return new BaselineSummaryResponse(b.getBaselineId(), b.getBaselineVersionNo(), b.getBaselineStatus(),
                b.getBaselineEffectiveDate(), b.getChangeReason(), documentCount, b.getCreatedAt(), b.getCreatedBy(),
                deleteBlockedReason, b.getDeletedAt());
    }
}
