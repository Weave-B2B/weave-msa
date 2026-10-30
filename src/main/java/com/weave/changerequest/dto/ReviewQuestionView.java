package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ReviewQuestionView(
        UUID questionAnswerId,
        UUID requestItemId,
        String question,
        String answer,
        OffsetDateTime answeredAt,
        String questionStatus
) {
}