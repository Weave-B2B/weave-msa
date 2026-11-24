package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ReviewVersionView(
        UUID reviewVersionId,
        Integer reviewVersionNo,
        OffsetDateTime frozenAt
) {
}