package com.weave.changerequest.dto;

import java.util.List;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ReviewItemsResponse(
        UUID reviewVersionId,
        UUID changeRequestId,
        UUID projectId,
        UUID baselineId,
        List<Source> sources,
        List<Item> items,
        long itemRevision,
        long questionRevision
) {
    public ReviewItemsResponse(UUID reviewVersionId, UUID changeRequestId,
                               UUID projectId, UUID baselineId,
                               List<Source> sources, List<Item> items) {
        this(reviewVersionId, changeRequestId, projectId, baselineId, sources, items, 0, 0);
    }


    public ReviewItemsResponse(UUID reviewVersionId, UUID changeRequestId,
                               UUID projectId, UUID baselineId,
                               List<Source> sources, List<Item> items, long itemRevision) {
        this(reviewVersionId, changeRequestId, projectId, baselineId, sources, items, itemRevision, 0);
    }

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
            String itemOrigin,
            OffsetDateTime retiredAt,
            List<UUID> predecessorItemIds
    ) {
        public Item(UUID requestItemId, UUID stableItemKey, String content,
                    String itemType, UUID requestSourceId, Integer sourceStart,
                    Integer sourceEnd, String itemOrigin) {
            this(requestItemId, stableItemKey, content, itemType, requestSourceId,
                    sourceStart, sourceEnd, itemOrigin, null, List.of());
        }

        public boolean retired() {
            return retiredAt != null;
        }
    }
}