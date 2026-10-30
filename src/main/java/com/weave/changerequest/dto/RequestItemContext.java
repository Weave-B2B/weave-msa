package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record RequestItemContext(
        UUID requestItemId,
        UUID changeRequestId,
        UUID projectId,
        UUID reviewVersionId,
        UUID baselineId,
        OffsetDateTime frozenAt
) {

    public boolean frozen() {
        return frozenAt != null;
    }
}