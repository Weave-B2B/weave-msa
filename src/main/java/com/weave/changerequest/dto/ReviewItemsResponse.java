package com.weave.changerequest.dto;

import java.util.List;
import java.util.UUID;

public record ReviewItemsResponse(
        UUID reviewVersionId,
        UUID changeRequestId,
        UUID projectId,
        UUID baselineId,
        List<Source> sources,
        List<Item> items
) {

    public record Source(
            UUID requestSourceId,
            String originalText
    ) {
    }

    public record Item(
            UUID requestItemId,
            UUID stableItemKey,
            String content,
            String itemType,
            UUID requestSourceId,
            Integer sourceStart,
            Integer sourceEnd,
            String itemOrigin
    ) {
    }
}