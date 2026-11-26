package com.weave.changerequest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ReviewQuestionView(
        UUID questionAnswerId,
        UUID requestItemId,
        String question,
        String answer,
        OffsetDateTime answeredAt,
        String questionStatus,
        UUID stableQuestionKey,
        UUID previousQuestionAnswerId,
        OffsetDateTime createdAt,
        UUID createdBy,
        UUID answeredBy,
        boolean retired,
        OffsetDateTime retiredAt,
        UUID retiredBy,
        String retirementReason
) {
    public ReviewQuestionView(UUID questionAnswerId, UUID requestItemId,
                              String question, String answer, OffsetDateTime answeredAt,
                              String questionStatus) {
        this(questionAnswerId, requestItemId, question, answer, answeredAt,
                questionStatus, null, null, null, null, null, false, null, null, null);
    }
}
