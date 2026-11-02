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
            List<@NotNull UUID> predecessorItemIds
    ) {
    }
}
