package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CreateChangeRequestResponse(
        UUID changeRequestId,
        String crNumber,
        UUID requestSourceId,
        String progressStatus,
        OffsetDateTime createdAt
) {
}