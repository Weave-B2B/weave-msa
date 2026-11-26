package com.weave.project.dto;

import java.util.UUID;

/** A-33 응답 */
public record RateCardCreateResponse(UUID rateCardVersionId, Integer rateCardVersionNo) {
}
