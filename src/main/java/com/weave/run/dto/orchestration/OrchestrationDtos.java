package com.weave.run.dto.orchestration;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.weave.common.ai.dto.agent1.Agent1Request;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
            @JsonProperty("review_bundle") JsonNode reviewBundle
    ) {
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
            Map<String, Object> estimateSummary
    ) {}
}
