package com.weave.changerequest.dto;

import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import java.util.UUID;

/** Backend-only snapshot metadata. Never forwarded as an Agent1Input field. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record SourceAnalysisReference(UUID requestSourceId, String contentHash) { }
