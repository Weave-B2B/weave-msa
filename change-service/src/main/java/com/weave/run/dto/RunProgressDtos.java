package com.weave.run.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class RunProgressDtos {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AppendProgressRequest(
            @NotNull @Size(max = 200) List<@Valid ProgressEventInput> events
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProgressEventInput(
            @NotBlank @JsonProperty("event_id") String eventId,
            @NotBlank @JsonProperty("stage_id") String stageId,
            @NotBlank @JsonProperty("agent_id") String agentId,
            @JsonProperty("agent_execution_id") String agentExecutionId,
            Integer attempt,
            @JsonProperty("tool_call_id") String toolCallId,
            @NotBlank @JsonProperty("event_type") String eventType,
            @JsonProperty("icon_type") String iconType,
            @JsonProperty("tool_name") String toolName,
            @NotBlank String status,
            @NotBlank String message,
            @JsonProperty("args_summary") Map<String, Object> argsSummary,
            @JsonProperty("result_summary") Map<String, Object> resultSummary,
            @JsonProperty("duration_ms") Integer durationMs,
            @JsonProperty("occurred_at") String occurredAt
    ) {}

    public record ProgressEventView(
            long seq,
            String eventId,
            UUID runId,
            String stageId,
            String agentId,
            String agentExecutionId,
            int attempt,
            String toolCallId,
            String eventType,
            String iconType,
            String toolName,
            String status,
            String message,
            Map<String, Object> argsSummary,
            Map<String, Object> resultSummary,
            Integer durationMs,
            String occurredAt
    ) {}

    public record RunProgressResponse(
            UUID runId,
            long lastSeq,
            List<ProgressEventView> events
    ) {}

    public record AppendProgressReceipt(int accepted) {}
}
