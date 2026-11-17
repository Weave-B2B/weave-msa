package com.weave.estimate.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/** D 영향 산정(Agent 3) 요청·상태. 산정 결과(견적 라인)는 EST-READ로 조회한다 */
public class ImpactAnalysisDtos {

    public enum EstimateApplicationStatus {
        APPLIED, PRESERVED_PM_EDIT, PRESERVED_CONFIRMED
    }

    public record ImpactAnalysisRequestResponse(UUID aiAnalysisId, UUID reviewVersionId, String status) {
    }

    public record ImpactAnalysisStatusResponse(
            UUID changeRequestId,
            // CR의 현재 검토 버전. 검토 시작 전이면 null
            UUID reviewVersionId,
            // 가장 최근 영향 산정 (없으면 null)
            UUID aiAnalysisId,
            // QUEUED / COMPLETED / FAILED. 산정한 적 없으면 null
            String analysisStatus,
            // AI 결과 상태 (IMPACT_DRAFT_READY / NOT_REQUIRED / NEEDS_INPUT). 완료 전이면 null
            String resultStatus,
            String errorCode,
            boolean retryable,
            OffsetDateTime requestedAt,
            OffsetDateTime completedAt,
            EstimateApplicationStatus estimateApplicationStatus
    ) {
    }
}
