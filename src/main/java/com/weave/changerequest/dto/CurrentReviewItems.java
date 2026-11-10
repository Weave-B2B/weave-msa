package com.weave.changerequest.dto;

import java.util.List;
import java.util.UUID;

public record CurrentReviewItems(
        UUID changeRequestId,
        UUID projectId,
        UUID reviewVersionId,
        List<UUID> requestItemIds
) {
}