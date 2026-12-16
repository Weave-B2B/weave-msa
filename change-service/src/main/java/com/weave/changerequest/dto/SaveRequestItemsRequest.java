package com.weave.changerequest.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.UUID;

public record SaveRequestItemsRequest(
        @NotNull @Min(0) Long expectedItemRevision,
        @NotBlank String reason,
        @NotNull List<@NotNull @Valid Item> items
) {
    public record Item(
            UUID requestItemId,
            @NotBlank @Size(max = 30) String itemType,
            @NotBlank String content,
            UUID requestSourceId,
            @Min(0) Integer sourceStart,
            @Min(0) Integer sourceEnd,
            List<@NotNull UUID> predecessorItemIds,
            // function 항목 하위 분류(feature_add·feature_change·ui_content·non_functional). 그 외 유형은 null
            @Pattern(regexp = "feature_add|feature_change|ui_content|non_functional") String changeKind,
            // 고객 의도. 비우면 기존 항목은 의도를 유지하고, 새 항목·유형이 바뀐 항목은 유형 기본값(ItemIntents)
            @Pattern(regexp = ItemIntents.PATTERN) String intent
    ) {
        public Item(UUID requestItemId, String itemType, String content, UUID requestSourceId,
                    Integer sourceStart, Integer sourceEnd, List<UUID> predecessorItemIds, String changeKind) {
            this(requestItemId, itemType, content, requestSourceId, sourceStart, sourceEnd, predecessorItemIds,
                    changeKind, null);
        }
    }
}
