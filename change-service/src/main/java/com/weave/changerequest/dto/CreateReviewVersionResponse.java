package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CreateReviewVersionResponse(
        UUID changeRequestId,
        UUID reviewVersionId,
        Integer reviewVersionNo,
        UUID baselineId,
        String reviewStatus,
        UUID sourceReviewVersionId,
        int copiedItemCount,
        OffsetDateTime createdAt
) {
}
