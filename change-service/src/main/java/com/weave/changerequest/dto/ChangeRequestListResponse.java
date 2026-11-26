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
            String priority,
            String progressStatus,
            Boolean needsReanalysis,
            OffsetDateTime createdAt,
            UUID reviewVersionId,
            ScopeSummary scopeSummary
    ) {
    }
}
