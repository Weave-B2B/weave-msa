package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record AddRequestSourceResponse(
        UUID changeRequestId,
        UUID requestSourceId,
        List<UUID> fileObjectIds,
        OffsetDateTime createdAt
) {
}