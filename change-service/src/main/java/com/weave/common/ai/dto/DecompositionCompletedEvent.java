package com.weave.common.ai.dto;

import java.util.UUID;

/**
 * Agent 1 항목 분해 결과가 검토 버전에 저장됨 (#111). 트랜잭션 커밋 후 처리한다.
 *
 * @param requestedBy       분해를 요청한 구성원 (자동 수집이면 Gmail을 연결한 구성원)
 * @param functionItemCount 저장 후 현재 유효한 범위 판정 대상 항목 수
 * @param replyItemCount    PM 회신이 필요한 항목 수 (진행 현황·일정 조율 등, #147)
 */
public record DecompositionCompletedEvent(
        UUID projectId,
        UUID changeRequestId,
        UUID reviewVersionId,
        UUID requestedBy,
        int functionItemCount,
        int replyItemCount
) {
    public DecompositionCompletedEvent(UUID projectId, UUID changeRequestId, UUID reviewVersionId, UUID requestedBy,
                                       int functionItemCount) {
        this(projectId, changeRequestId, reviewVersionId, requestedBy, functionItemCount, 0);
    }
}
