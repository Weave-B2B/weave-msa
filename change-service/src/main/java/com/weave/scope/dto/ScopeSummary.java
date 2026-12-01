package com.weave.scope.dto;

import java.util.List;
import java.util.UUID;

/**
 * ScopeFacade.summarize 결과. CR 하나의 범위 요약 (C-11 응답 + 최근 범위 분석 상태)
 */
public record ScopeSummary(
        UUID changeRequestId,
        UUID reviewVersionId,
        int totalItems,
        ScopeSummaryResponse.PmSummary pm,
        // 완료된 분석이 없으면 null
        ScopeSummaryResponse.AiSummary ai,
        // 검토 버전의 가장 최근 범위 분석 상태 (ai_analysis.analysis_status). 분석한 적 없으면 null
        String analysisStatus,
        // 항목별 최근 담당자 판단·AI 라벨 (검토 버전 항목 순서, 수신함 카드 R-1~ 행). 판단·라벨이 없으면 그 값만 null
        List<ItemStatus> items
) {

    public record ItemStatus(UUID requestItemId, ScopeStatus pmStatus, AiScopeLabel aiLabel) {
    }
}
