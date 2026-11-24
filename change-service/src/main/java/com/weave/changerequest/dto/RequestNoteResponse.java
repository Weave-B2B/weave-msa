package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record RequestNoteResponse(
        UUID requestNoteId,
        UUID companyMemberId,
        String body,
        OffsetDateTime createdAt
) {
}