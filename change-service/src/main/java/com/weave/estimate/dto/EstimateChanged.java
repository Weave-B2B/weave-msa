package com.weave.estimate.dto;

import java.util.UUID;

/** Trusted synchronous domain notification; all writes remain in the caller transaction. */
public record EstimateChanged(UUID reviewVersionId, UUID actorMemberId, String reason, String expectedInputHash,
                              boolean pricingOnly) {
    public EstimateChanged(UUID review, UUID actor, String reason) {
        this(review, actor, reason, null, false);
    }

    public EstimateChanged(UUID review, UUID actor, String reason, String expectedInputHash) {
        this(review, actor, reason, expectedInputHash, false);
    }
}
