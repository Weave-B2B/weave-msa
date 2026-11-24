package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record RequestItemContext(
        UUID requestItemId,
        UUID changeRequestId,
        UUID projectId,
        UUID reviewVersionId,
        UUID baselineId,
        OffsetDateTime frozenAt,
        UUID stableItemKey,
        OffsetDateTime retiredAt
) {

    public RequestItemContext(
            UUID requestItemId, UUID changeRequestId, UUID projectId,
            UUID reviewVersionId, UUID baselineId, OffsetDateTime frozenAt
    ) {
        this(requestItemId, changeRequestId, projectId, reviewVersionId,
                baselineId, frozenAt, null, null);
    }

    public boolean retired() {
        return retiredAt != null;
    }

    public boolean frozen() {
        return frozenAt != null;
    }
}