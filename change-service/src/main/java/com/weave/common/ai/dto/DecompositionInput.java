package com.weave.common.ai.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.changerequest.dto.SourceAnalysisReference;

/** Source reference is snapshot-only; payload is the unchanged AI wire contract. */
public record DecompositionInput(JsonNode payload, SourceAnalysisReference sourceRef) {
    public DecompositionInput(JsonNode payload) { this(payload, null); }
}
