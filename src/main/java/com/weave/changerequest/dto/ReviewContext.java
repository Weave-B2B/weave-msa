package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ReviewContext(
        UUID reviewVersionId,
        UUID projectId,
        UUID baselineId,
        OffsetDateTime frozenAt
) {

    public ReviewContext(
            UUID reviewVersionId,
            UUID projectId,
            UUID baselineId
    ) {
        this(reviewVersionId, projectId, baselineId, null);
    }

    public boolean frozen() {
        return frozenAt != null;
    }
}