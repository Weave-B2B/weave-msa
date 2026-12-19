package com.weave.run.dto.orchestration;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.weave.common.ai.dto.agent1.Agent1Request;
import java.time.OffsetDateTime;
import com.weave.run.dto.RunProgressDtos.ProgressEventView;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;

public class OrchestrationDtos {

    /** AI Server POST /api/v2/runs 요청 본문 */
    public record CreateRunPayload(
            @JsonProperty("project_id") String projectId,
            @JsonProperty("change_request_id") String changeRequestId,
            @JsonProperty("agent1_input") Agent1Request agent1Input,
            @JsonProperty("rate_card_id") String rateCardId
    ) {}

    /** AI Server POST /api/v2/runs/{runId}/supervisor/step 또는 execute 요청 본문 */
    public record StepPayload(
            @JsonProperty("expected_state_revision") int expectedStateRevision
    ) {}

    /** AI Server GET /api/v2/runs/{runId}/supervisor 응답 본문 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SupervisorViewResponse(
            String status,
            String action,
            String reason,
            RunStateSnapshot state,
            List<JsonNode> questions,
            Map<String, Object> documents,
            @JsonProperty("review_bundle") JsonNode reviewBundle,
            List<JsonNode> assumptions,
            @JsonProperty("answer_replayed") Boolean answerReplayed,
            /** 답장 전까지 남은 할 일 (AI가 상태에서 계산, #147) */
            List<JsonNode> todos
    ) {
        public SupervisorViewResponse(String status, String action, String reason, RunStateSnapshot state,
                List<JsonNode> questions, Map<String, Object> documents, JsonNode reviewBundle, List<JsonNode> assumptions,
                Boolean answerReplayed) {
            this(status, action, reason, state, questions, documents, reviewBundle, assumptions, answerReplayed, List.of());
        }
        public SupervisorViewResponse(String status, String action, String reason, RunStateSnapshot state,
                List<JsonNode> questions, Map<String, Object> documents, JsonNode reviewBundle, List<JsonNode> assumptions) {
            this(status, action, reason, state, questions, documents, reviewBundle, assumptions, false);
        }
        public SupervisorViewResponse(
                String status,
                String action,
                String reason,
                RunStateSnapshot state,
                List<JsonNode> questions,
                Map<String, Object> documents,
                JsonNode reviewBundle
        ) {
            this(status, action, reason, state, questions, documents, reviewBundle, List.of(), false);
        }
        @JsonIgnoreProperties(ignoreUnknown = true)
        public record RunStateSnapshot(
                @JsonProperty("run_id") String runId,
                @JsonProperty("state_revision") int stateRevision,
                String status,
                Map<String, AgentState> agents
        ) {}

        @JsonIgnoreProperties(ignoreUnknown = true)
        public record AgentState(
                String status,
                @JsonProperty("current_result_id") String currentResultId,
                @JsonProperty("result_revision") Integer resultRevision,
                boolean stale
        ) {}
    }

    /** FE -> BE 오케스트레이션 시작 요청 */
    public record TriggerRequest(
            String rateCardId,
            boolean autoExecute
    ) {}

    /** FE -> BE 단계 실행 요청 */
    public record StepRequest(
            int expectedStateRevision
    ) {}

    /** FE -> BE 새 단가표·계산 컨텍스트 재산정 요청 */
    public record RecalculateRequest(
            String rateCardId,
            String reason,
            Boolean autoExecute,
            Boolean preserveRateCard,
            Long expectedStateRevision
    ) {
        public RecalculateRequest(String rateCardId, String reason, Boolean autoExecute) {
            this(rateCardId, reason, autoExecute, null, null);
        }
    }

    /** FE -> BE AI 재분석 또는 조건부 확인 질문의 별도 유상 공수·비용 산정 전환 요청 */
    public record ReanalyzeRequest(
            List<String> conditionalItemIds
    ) {}

    public record AnswerRequest(@NotNull @PositiveOrZero Integer expectedStateRevision,
            @NotBlank @Size(max=255) String operationId, @NotBlank String questionId,
            @NotBlank @Size(max=4000) String answer,
            @NotNull @Pattern(regexp="provided|unknown") String disposition, UUID runId, Boolean supplement) {
        public AnswerRequest(Integer revision, String operationId, String questionId, String answer, String disposition) {
            this(revision, operationId, questionId, answer, disposition, null, false);
        }
        public boolean supplementOr() { return Boolean.TRUE.equals(supplement); }
    }

    public record ReviewRequest(@NotNull @PositiveOrZero Integer expectedStateRevision,
            @NotBlank @Size(max=255) String operationId,
            @NotNull @Pattern(regexp="approve|hold|reject") String decision) {}

    public record ResumeRequest(@NotNull @PositiveOrZero Integer expectedStateRevision,
            @NotBlank @Size(max=255) String operationId) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SupervisorAnswerPayload(int expectedStateRevision, String operationId,
            String questionId, String answer, String disposition,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT)
            boolean supplement) {
        public SupervisorAnswerPayload(int revision, String operationId, String questionId, String answer, String disposition) {
            this(revision, operationId, questionId, answer, disposition, false);
        }
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SupervisorReviewPayload(int expectedStateRevision, String operationId,
            JsonNode bundle, String decision) {}

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record SupervisorResumePayload(int expectedStateRevision, String operationId) {}

    /** BE -> FE 통합 오케스트레이션 뷰 */
    public record OrchestrationView(
            UUID runId,
            String status,
            String action,
            String reason,
            int stateRevision,
            Map<String, Object> agentStates,
            List<JsonNode> questions,
            Map<String, Object> documents,
            List<Map<String, Object>> items,
            Map<String, Object> latestScopeAnalysis,
            Map<String, Object> estimateSummary,
            List<JsonNode> assumptions,
            String failureCode,
            OffsetDateTime runCreatedAt,
            UUID runRequestedBy,
            String runRequesterName,
            /** 답장 전까지 남은 할 일 (#147) */
            List<JsonNode> todos,
            Map<String, ProgressEventView> latestProgressByStage
    ) {
        public OrchestrationView(UUID runId, String status, String action, String reason, int stateRevision,
                Map<String, Object> agentStates, List<JsonNode> questions, Map<String, Object> documents,
                List<Map<String, Object>> items, Map<String, Object> latestScopeAnalysis,
                Map<String, Object> estimateSummary, List<JsonNode> assumptions, String failureCode) {
            this(runId, status, action, reason, stateRevision, agentStates, questions, documents, items,
                    latestScopeAnalysis, estimateSummary, assumptions, failureCode, null, null, null, List.of(), Map.of());
        }

        public OrchestrationView(
                UUID runId,
                String status,
                String action,
                String reason,
                int stateRevision,
                Map<String, Object> agentStates,
                List<JsonNode> questions,
                Map<String, Object> documents,
                List<Map<String, Object>> items,
                Map<String, Object> latestScopeAnalysis,
                Map<String, Object> estimateSummary
        ) {
            this(runId, status, action, reason, stateRevision, agentStates, questions, documents, items,
                    latestScopeAnalysis, estimateSummary, List.of(), null, null, null, null, List.of(), Map.of());
        }
    }
}
