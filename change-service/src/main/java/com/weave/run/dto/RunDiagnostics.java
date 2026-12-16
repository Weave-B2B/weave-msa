package com.weave.run.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Admin-only, structural error data. Never expose an entire result payload. */
public record RunDiagnostics(UUID runId, List<Failure> failures) {
    public record Failure(String resultId, String stage, int resultRevision,
                          OffsetDateTime occurredAt, String code, Detail diagnostic) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Detail(int schemaVersion, String diagnosticId, String occurredAt,
                         String provider, String model, String exceptionType, String rootCauseType,
                         String message, Integer httpStatus, List<String> exceptionChain,
                         List<ValidationIssue> validationErrors, List<Frame> frames, String messagePolicy) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Frame(String file, String function, int line) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ValidationIssue(String type, List<Object> location) {}
}
