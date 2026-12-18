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
            List<UUID> predecessorItemIds,
            // 고객 의도. null이면 이전 기준으로 분석된 항목 (ItemIntents)
            String intent
    ) {
        public Item(UUID requestItemId, UUID stableItemKey, String content,
                    String itemType, UUID requestSourceId, Integer sourceStart,
                    Integer sourceEnd, String itemOrigin) {
            this(requestItemId, stableItemKey, content, itemType, requestSourceId,
                    sourceStart, sourceEnd, itemOrigin, null, List.of(), null);
        }

        public Item(UUID requestItemId, UUID stableItemKey, String content,
                    String itemType, UUID requestSourceId, Integer sourceStart,
                    Integer sourceEnd, String itemOrigin, OffsetDateTime retiredAt, List<UUID> predecessorItemIds) {
            this(requestItemId, stableItemKey, content, itemType, requestSourceId,
                    sourceStart, sourceEnd, itemOrigin, retiredAt, predecessorItemIds, null);
        }

        /** 범위 판정 대상인지 (intent 없는 question은 판단 기록 여부로 정하므로 false) */
        public boolean scopeTarget() {
            return ItemIntents.isScopeTarget(itemType, intent);
        }

        /** AI ② 입력 items로 보낼 항목인지 (범위 분석·산정 입력 일치 확인에 같은 기준을 쓴다) */
        public boolean analysisTarget() {
            return ItemIntents.isAnalysisTarget(itemType, intent);
        }

        /** 고객 답장에 PM 회신이 필요한 항목인지 (#147) */
        public boolean needsReply() {
            return ItemIntents.needsReply(itemType, intent);
        }

        public boolean retired() {
            return retiredAt != null;
        }
    }
}