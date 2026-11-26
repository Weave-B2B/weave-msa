package com.weave.scope.dto;

import java.util.List;
import java.util.UUID;

/**
 * ScopeFacade.summarize 입력. CR 하나당 1개 (B가 목록 화면에서 이미 조회한 값을 넘긴다)
 */
public record ScopeSummaryQuery(
        UUID changeRequestId,
        // CR의 현재 검토 버전. 검토 미시작이면 null
        UUID reviewVersionId,
        // 그 검토 버전의 요청 항목 ID 목록. 검토 미시작이면 빈 목록
        List<UUID> requestItemIds
) {
}
