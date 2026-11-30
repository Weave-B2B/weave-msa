package com.weave.changerequest.dto;

import com.weave.scope.dto.ScopeSummary;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ChangeRequestListResponse(
        List<ItemResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext
) {

    public record ItemResponse(
            UUID changeRequestId,
            UUID projectId,
            UUID assigneeMemberId,
            String crNumber,
            String title,
            // 첫 메일의 Agent 1 제목(공백 포함 20자, #115). 분석 전이거나 미지원이면 null
            String aiTitle,
            String priority,
            String progressStatus,
            Boolean needsReanalysis,
            OffsetDateTime createdAt,
            UUID reviewVersionId,
            ScopeSummary scopeSummary,
            // 첫 원문 출처(#124). 원문이 없으면 모두 null
            String requester,
            String channel,
            OffsetDateTime receivedAt,
            // 첫 원문의 Agent 1 요약. 분석 전이면 null
            String summary,
            // 원문 출처 목록(수집 순, 최대 3건). 수신함 카드 하단 행
            List<SourceResponse> sources
    ) {
    }

    public record SourceResponse(String channel, OffsetDateTime receivedAt) {
    }
}
