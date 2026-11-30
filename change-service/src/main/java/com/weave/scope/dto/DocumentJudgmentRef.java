package com.weave.scope.dto;

import java.util.UUID;

/**
 * 문서 버전의 청크를 AI 근거로 쓴 기존 변경 요청 판정 (#127, 정책 6 PRIOR_JUDGMENT_IMPACT).
 * label은 그 AI 분석 결과에서 이 항목의 판정(IN_SCOPE·OUT_OF_SCOPE·APPROVED_CHANGE·UNCLEAR, 없으면 null).
 */
public record DocumentJudgmentRef(
        UUID changeRequestId,
        String crNumber,
        String changeRequestTitle,
        UUID reviewVersionId,
        UUID requestItemId,
        String itemContent,
        UUID aiAnalysisId,
        String label,
        UUID documentChunkId,
        String quote
) {
}
