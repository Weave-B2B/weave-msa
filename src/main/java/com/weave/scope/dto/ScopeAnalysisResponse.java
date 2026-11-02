package com.weave.scope.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * C-04 항목별 범위 분석 결과 조회 응답
 */
public record ScopeAnalysisResponse(
        UUID changeRequestId,
        // CR의 현재 검토 버전. 검토 시작 전이면 null
        UUID reviewVersionId,
        // 현재 검토 버전의 가장 최근 범위 분석 상태 (완료 여부 무관). 분석한 적 없으면 null
        String latestStatus,
        // 보여 주는 분석. 기본은 현재 검토 버전의 가장 최근 완료 분석. 없으면 null
        Analysis analysis,
        // 완료된 분석의 항목별 결과 (AI 결과 순서). 완료 결과가 없으면 빈 목록
        List<Item> items
) {

    public record Analysis(
            UUID aiAnalysisId,
            UUID reviewVersionId,
            // ai_analysis.analysis_status (QUEUED / COMPLETED / FAILED 등)
            String analysisStatus,
            // AI 결과 상태 (READY_FOR_REVIEW / NEEDS_INPUT). 완료 전이면 null
            String resultStatus,
            UUID requestedBy,
            OffsetDateTime requestedAt,
            OffsetDateTime completedAt
    ) {
    }

    public record Item(
            UUID requestItemId,
            AiScopeLabel label,
            String rationale,
            // strong / medium / none / interpretation_needed. 없으면 null
            String evidenceLevel,
            List<String> missingInfo,
            List<String> uncertainties,
            // APPROVED_CHANGE일 때 변경합의서 참조
            String approvedChangeRef,
            // 이 분석으로 저장된 AI 근거 (item_evidence). 제외된 근거 포함
            List<Evidence> evidences
    ) {
    }

    public record Evidence(
            UUID itemEvidenceId,
            String quote,
            Boolean locationVerified,
            boolean excluded,
            // 인용 위치 (A 문서 청크). 청크를 찾지 못하면 null
            EvidenceDetailResponse.Source source
    ) {
    }
}
