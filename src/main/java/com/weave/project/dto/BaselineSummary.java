package com.weave.project.dto;

import java.time.LocalDate;
import java.util.UUID;

/** ProjectFacade.getBaselineSummary: 기준선 ID와 기준일 (C 분석 입력 baseline_as_of) */
public record BaselineSummary(
        UUID baselineId,
        LocalDate baselineEffectiveDate
) {
}
