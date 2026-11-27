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
            ScopeSummary scopeSummary
    ) {
    }
}
