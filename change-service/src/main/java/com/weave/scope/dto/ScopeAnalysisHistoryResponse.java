package com.weave.scope.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * C-02 범위 분석 이력 조회 응답. CR의 모든 검토 버전에 걸친 범위 분석 (최신순)
 */
public record ScopeAnalysisHistoryResponse(
        UUID changeRequestId,
        List<Analysis> analyses
) {

    public record Analysis(
            UUID aiAnalysisId,
            UUID reviewVersionId,
            // 검토 버전 번호 (B review_version.review_version_no)
            Integer reviewVersionNo,
            // ai_analysis.analysis_status (QUEUED / COMPLETED / FAILED 등)
            String analysisStatus,
            UUID requestedBy,
            OffsetDateTime requestedAt,
            // 완료 전·실패면 null
            OffsetDateTime completedAt
    ) {
    }
}
