package com.weave.scope.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * C-11 CR 범위 요약 조회 응답. AI 제안과 PM 확정을 따로 집계한다
 */
public record ScopeSummaryResponse(
        UUID changeRequestId,
        // 집계 기준 검토 버전 (CR의 현재 검토 버전). 검토 시작 전이면 null
        UUID reviewVersionId,
        int totalItems,
        PmSummary pm,
        // 완료된 분석이 없으면 null
        AiSummary ai
) {

    // 항목마다 가장 최근 판단만 센다
    public record PmSummary(
            int judgedItems,
            int inScope,
            int outOfScope,
            int unclear,
            int unjudged
    ) {
    }

    public record AiSummary(
            UUID aiAnalysisId,
            OffsetDateTime analyzedAt,
            int inScope,
            int outOfScope,
            int unclear,
            int approvedChange,
            int notAnalyzed,
            // PM 현재 판단과 AI 라벨이 다른 항목 수 (둘 다 있는 항목만)
            int mismatched
    ) {
    }
}
