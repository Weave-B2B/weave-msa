package com.weave.run.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.run.entity.AgentStatus;
import com.weave.run.entity.AgentType;
import com.weave.run.entity.ResultExecutionStatus;
import com.weave.run.entity.RunStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** AI Server RunStateClient 계약과 같은 JSON(snake_case). 필드 정의는 docs/orchestration/backend-api-contract.md 참고. */
public final class RunDtos {

    private RunDtos() {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CreateRunRequest(@NotNull UUID projectId, @NotNull UUID changeRequestId,
                                   JsonNode agent1Input, String rateCardId) {

        public CreateRunRequest(UUID projectId, UUID changeRequestId) {
            this(projectId, changeRequestId, null, null);
        }
    }

    /** payload는 AI의 PMReview JSON을 그대로 담는다. Backend는 내용을 해석하지 않는다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SubmitInputRequest(@NotNull @PositiveOrZero Long expectedStateRevision,
                                     @NotBlank String operationId,
                                     @NotBlank String kind,
                                     @NotNull UUID submittedBy,
                                     @NotNull JsonNode payload) {

        public SubmitInputRequest {
            if (kind != null && !kind.equals("PM_REVIEW")) {
                throw new IllegalArgumentException("지원하지 않는 kind: " + kind);
            }
            if (payload != null && !payload.isObject()) {
                throw new IllegalArgumentException("payload는 JSON 객체여야 합니다");
            }
        }
    }

    /** 계산 컨텍스트(단가표 UUID·엑셀 원본 버전/해시) 갱신 요청. 최초 REQUEST_INPUT은 보존한다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record UpdateCalculationContextRequest(
            @NotNull @PositiveOrZero Long expectedStateRevision,
            @NotBlank String operationId,
            @NotBlank String rateCardId,
            UUID workbookDocumentVersionId,
            String workbookSha256,
            String reason,
            @NotNull UUID updatedBy
    ) {
    }

    /** AI RunInputs(agent1_input, rate_card_id, pm_review, calculation_context)와 같은 모양. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RunInputsView(UUID runId, JsonNode agent1Input, String rateCardId, JsonNode pmReview,
                                Integer pmReviewRevision, JsonNode calculationContext,
                                Integer calculationContextRevision) {

        public RunInputsView(UUID runId, JsonNode agent1Input, String rateCardId, JsonNode pmReview,
                             Integer pmReviewRevision) {
            this(runId, agent1Input, rateCardId, pmReview, pmReviewRevision, null, null);
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record AgentStateView(AgentStatus status, String currentResultId, Integer resultRevision,
                                 List<String> upstreamResultIds, boolean stale) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PendingReviewView(AgentType agentType, String targetResultId, String reason, String kind) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RunStateView(UUID runId, long stateRevision, RunStatus status,
                               Map<String, AgentStateView> agents, PendingReviewView pendingReview) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record StartAgentRequest(@NotNull AgentType agentType,
                                    @NotNull @PositiveOrZero Long expectedStateRevision,
                                    @NotBlank String operationId) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CommitResultRequest(@NotNull AgentType agentType,
                                      @NotNull @PositiveOrZero Long expectedStateRevision,
                                      @NotBlank String operationId,
                                      @NotBlank String resultId,
                                      ResultExecutionStatus executionStatus,
                                      List<String> upstreamResultIds,
                                      @NotNull ObjectNode resultPayload,
                                      RunStatus requestedRunStatus) {

        public CommitResultRequest {
            executionStatus = executionStatus == null ? ResultExecutionStatus.COMPLETED : executionStatus;
            upstreamResultIds = upstreamResultIds == null ? List.of() : List.copyOf(upstreamResultIds);
            requestedRunStatus = requestedRunStatus == null ? RunStatus.RUNNING : requestedRunStatus;
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RecordEditRequest(@NotNull AgentType agentType,
                                    @NotNull @PositiveOrZero Long expectedStateRevision,
                                    @NotBlank String operationId,
                                    @NotBlank String targetResultId,
                                    @NotBlank String newResultId,
                                    @NotNull UUID editedBy,
                                    @NotNull ObjectNode editedPayload,
                                    String reason) {
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RequestReviewRequest(@NotNull AgentType agentType,
                                       @NotNull @PositiveOrZero Long expectedStateRevision,
                                       @NotBlank String operationId,
                                       String targetResultId,
                                       @NotBlank String reason,
                                       String kind) {

        public RequestReviewRequest {
            kind = kind == null ? "PM_REVIEW" : kind;
            if (!kind.equals("PM_REVIEW") && !kind.equals("INPUT")) {
                throw new IllegalArgumentException("지원하지 않는 kind: " + kind);
            }
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ResolveReviewRequest(@NotNull @PositiveOrZero Long expectedStateRevision,
                                       @NotBlank String operationId,
                                       @NotNull UUID resolvedBy,
                                       @NotBlank String decision,
                                       String comment,
                                       String requestedRunStatus) {

        public ResolveReviewRequest(Long expectedStateRevision, String operationId, UUID resolvedBy,
                                    String decision, String comment) {
            this(expectedStateRevision, operationId, resolvedBy, decision, comment, null);
        }

        public ResolveReviewRequest {
            if (requestedRunStatus == null) {
                requestedRunStatus = "RUNNING";
            }
            if (!requestedRunStatus.equals("RUNNING") && !requestedRunStatus.equals("COMPLETED")) {
                throw new IllegalArgumentException("지원하지 않는 requested_run_status: " + requestedRunStatus);
            }
            if (requestedRunStatus.equals("COMPLETED") && "REJECTED".equals(decision)) {
                throw new IllegalArgumentException("REJECTED 결정으로 Run을 COMPLETED로 해제할 수 없습니다");
            }
            if (decision != null && !decision.equals("APPROVED") && !decision.equals("REJECTED")) {
                throw new IllegalArgumentException("지원하지 않는 decision: " + decision);
            }
        }
    }

    /** Backend가 확정한 변경 결과. replayed=true면 같은 operation_id의 재전송이라 최초 응답을 돌려준 것이다. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record StateChangeReceipt(UUID runId, String operationId, long stateRevision, RunStatus status,
                                     String resultId, Integer resultRevision, boolean replayed) {

        public StateChangeReceipt asReplay() {
            return new StateChangeReceipt(runId, operationId, stateRevision, status, resultId, resultRevision, true);
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record CommittedResultView(UUID runId, AgentType agentType, String resultId, int resultRevision,
                                      ResultExecutionStatus executionStatus, List<String> upstreamResultIds,
                                      ObjectNode resultPayload, OffsetDateTime createdAt, boolean isCurrent) {
    }

    /** 기존 ErrorResponse(code, message, retryable)에 revision 충돌 시 현재 revision을 더한 형식. */
    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record RunErrorResponse(String code, String message, boolean retryable,
                                   Long expectedStateRevision, Long actualStateRevision) {
    }
}
