package com.weave.common.ai.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * 검토 버전의 최근 항목 분해(Agent 1) 상태.
 * status: QUEUED(진행 중) / COMPLETED(항목 저장됨) / FAILED. 분해한 적이 없으면 null.
 * 완료되면 항목은 검토 버전 상세 조회로 읽는다.
 */
public record DecompositionStatusResponse(
        UUID reviewVersionId,
        UUID aiAnalysisId,
        String status,
        String errorCode,
        boolean retryable,
        OffsetDateTime requestedAt,
        OffsetDateTime completedAt
) {
}
