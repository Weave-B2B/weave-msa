package com.weave.project.dto;

import java.util.List;
import java.util.UUID;

/** A-18 응답 (A-12·A-13의 baselineChange도 내부적으로 같은 결과를 만든다) */
public record BaselineCreateResponse(
        UUID baselineId,
        Integer baselineVersionNo,
        UUID previousBaselineId,
        int reanalysisTargetCount,
        List<Warning> warnings
) {
    public static final String PROCESSING_NOT_READY = "PROCESSING_NOT_READY";

    public record Warning(UUID documentVersionId, String reason) {
    }
}
