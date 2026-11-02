package com.weave.scope.dto;

import java.util.UUID;

/**
 * C-01 범위 분석 실행 응답 (202). 결과는 C-04로 조회한다
 */
public record ScopeAnalysisRequestResponse(
        UUID aiAnalysisId,
        // 분석한 검토 버전 (CR의 현재 검토 버전)
        UUID reviewVersionId,
        // 요청 직후 상태 (ai_analysis.analysis_status, 지금 G 코드는 QUEUED)
        String analysisStatus
) {
}
