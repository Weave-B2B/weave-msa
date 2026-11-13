package com.weave.estimate.dto;

import java.util.UUID;

/** Trusted synchronous domain notification; all writes remain in the caller transaction. */
public record EstimateChanged(UUID reviewVersionId, UUID actorMemberId, String reason) {}
