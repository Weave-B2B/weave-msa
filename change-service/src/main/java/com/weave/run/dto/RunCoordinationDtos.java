package com.weave.run.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * AI Server 조율 계약(Run Coordination) 관련 DTO.
 * snake_case 매핑.
 */
public final class RunCoordinationDtos {

    private RunCoordinationDtos() {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ExecutionLeaseView(
            @NotBlank String token,
            @NotNull OffsetDateTime expiresAt,
            List<String> upstreamResultIds
    ) {
        public ExecutionLeaseView {
            upstreamResultIds = upstreamResultIds == null ? List.of() : List.copyOf(upstreamResultIds);
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ReviewBundleView(
            @NotNull Map<String, String> resultIds,
            @NotBlank String documentFingerprint
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CoordinatedRunView(
            @NotNull RunStateView state,
            @NotNull JsonNode coordination,
            @NotNull Map<String, ExecutionLeaseView> executions,
            ReviewBundleView reviewBundle
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ExecutionReceiptView(
            @NotNull UUID runId,
            @NotBlank String operationId,
            long stateRevision,
            @NotNull RunStatus status,
            String resultId,
            Integer resultRevision,
            boolean replayed,
            @NotBlank String executionToken
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AcquireExecutionRequest(
            @NotNull AgentType agentType,
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            Integer leaseSeconds,
            Boolean recoverExpired
    ) {
        public int leaseSecondsOr() {
            return leaseSeconds == null ? 600 : leaseSeconds;
        }

        public boolean recoverExpiredOr() {
            return Boolean.TRUE.equals(recoverExpired);
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record FencedCommitRequest(
            @NotNull AgentType agentType,
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            @NotBlank String resultId,
            @NotBlank String executionToken,
            ResultExecutionStatus executionStatus,
            List<String> upstreamResultIds,
            @NotNull ObjectNode resultPayload,
            RunStatus requestedRunStatus
    ) {
        public FencedCommitRequest {
            executionStatus = executionStatus == null ? ResultExecutionStatus.COMPLETED : executionStatus;
            upstreamResultIds = upstreamResultIds == null ? List.of() : List.copyOf(upstreamResultIds);
            requestedRunStatus = requestedRunStatus == null ? RunStatus.RUNNING : requestedRunStatus;
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record FinishUnchangedRequest(
            @NotNull AgentType agentType,
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            @NotBlank String executionToken,
            @NotBlank String targetResultId,
            @NotNull ObjectNode observedPayload
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SaveCoordinationRequest(
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            @NotNull JsonNode state
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AnswerQuestionRequest(
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            @NotBlank String questionId,
            @NotBlank String answer,
            String answeredBy,
            String disposition,
            Boolean supplement
    ) {
        public AnswerQuestionRequest(Long revision, String operationId, String questionId, String answer, String answeredBy, String disposition) {
            this(revision, operationId, questionId, answer, answeredBy, disposition, false);
        }

        public boolean supplementOr() { return Boolean.TRUE.equals(supplement); }

        public String dispositionOr() {
            return disposition == null ? "provided" : disposition;
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RequestFinalReviewRequest(
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            @NotNull ReviewBundleView bundle
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record FinalReviewDecisionRequest(
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            @NotNull ReviewBundleView bundle,
            String reviewedBy,
            @NotBlank String decision
    ) {
    }

    /** Run 단위 작업 점유 요청 (획득·연장·해제 공통). ttl은 획득·연장에만 쓴다 */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record WorkerLeaseRequest(
            @NotNull UUID holderToken,
            @Size(max = 200) String operationId,
            @Min(1) @Max(600) Integer ttlSeconds
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record WorkerLeaseView(boolean acquired) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ReserveLlmAttemptRequest(
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId
    ) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ResumeRunRequest(
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            String resumedBy
    ) {
    }
}
