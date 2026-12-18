package com.weave.run.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.run.config.InternalServiceTokenInterceptor;
import com.weave.run.dto.RunCoordinationDtos.AcquireExecutionRequest;
import com.weave.run.dto.RunCoordinationDtos.CoordinatedRunView;
import com.weave.run.dto.RunCoordinationDtos.ExecutionReceiptView;
import com.weave.run.dto.RunDtos.RunStateView;
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.entity.RunStatus;
import com.weave.run.service.RunCoordinationService;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalRunCoordinationControllerTest {

    private static final String TOKEN = "test-token";
    private final UUID runId = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private RunCoordinationService service;
    private com.weave.run.service.RunWorkerLeaseStore workerLeases;
    private MockMvc mvc;
    private ObjectMapper mapper;

    @BeforeEach
    void setUp() {
        service = mock(RunCoordinationService.class);
        workerLeases = mock(com.weave.run.service.RunWorkerLeaseStore.class);
        mapper = new ObjectMapper().findAndRegisterModules();
        mvc = MockMvcBuilders.standaloneSetup(new InternalRunCoordinationController(service, workerLeases))
                .setControllerAdvice(new RunExceptionHandler(), new GlobalExceptionHandler())
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .build();
    }

    @Test
    @DisplayName("토큰이 없으면 401 Unauthorized")
    void missingToken_401() throws Exception {
        mvc.perform(get("/internal/v1/runs/" + runId + "/coordination")
                        .header("X-Actor-Member-Id", actor.toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("actor 헤더가 없으면 400 Bad Request")
    void missingActor_400() throws Exception {
        mvc.perform(get("/internal/v1/runs/" + runId + "/coordination")
                        .header("X-Internal-Token", TOKEN))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /coordination 조회 성공")
    void getCoordinatedRun_ok() throws Exception {
        RunStateView state = new RunStateView(runId, 0L, RunStatus.QUEUED, Map.of(), null);
        CoordinatedRunView view = new CoordinatedRunView(state, mapper.createObjectNode(), Collections.emptyMap(), null);
        when(service.getCoordinatedRun(any(), any())).thenReturn(view);

        mvc.perform(get("/internal/v1/runs/" + runId + "/coordination")
                        .header("X-Internal-Token", TOKEN)
                        .header("X-Actor-Member-Id", actor.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state.run_id").value(runId.toString()))
                .andExpect(jsonPath("$.state.status").value("QUEUED"));
    }

    @Test
    void newReadersOptInWhileLegacyReadersReceiveTheOriginalShape() throws Exception {
        var state = mapper.createObjectNode();
        state.putObject("question_hold").put("reason", "hold").putArray("question_ids").add("q");
        var question = state.putArray("questions").addObject().put("question_id", "q");
        question.putArray("answer_history").addObject().put("answer", "API");
        when(service.getCoordinatedRun(any(), any())).thenReturn(new CoordinatedRunView(
                new RunStateView(runId, 2L, RunStatus.RUNNING, Map.of(), null), state, Map.of(), null));
        String path = "/internal/v1/runs/"+runId+"/coordination";
        mvc.perform(get(path).header("X-Internal-Token", TOKEN).header("X-Actor-Member-Id", actor.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.coordination.question_hold").doesNotExist())
                .andExpect(jsonPath("$.coordination.questions[0].answer_history").doesNotExist())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("X-Run-Coordination-Features", "answer-supplement-v1"));
        mvc.perform(get(path).header("X-Internal-Token", TOKEN).header("X-Actor-Member-Id", actor.toString())
                        .header("X-Run-Coordination-Features", "answer-supplement-v1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.coordination.question_hold.reason").value("hold"))
                .andExpect(jsonPath("$.coordination.questions[0].answer_history[0].answer").value("API"));
        assertThatOriginalStateStillHasMetadata(state);
    }

    private void assertThatOriginalStateStillHasMetadata(com.fasterxml.jackson.databind.JsonNode state) {
        org.assertj.core.api.Assertions.assertThat(state.has("question_hold")).isTrue();
        org.assertj.core.api.Assertions.assertThat(state.path("questions").get(0).has("answer_history")).isTrue();
    }

    @Test
    @DisplayName("POST /executions/acquire 성공 시 ExecutionReceipt 반환")
    void acquireExecution_ok() throws Exception {
        ExecutionReceiptView receipt = new ExecutionReceiptView(runId, "op-1", 1L, RunStatus.RUNNING,
                null, null, false, "token-123");
        when(service.acquireExecution(any(), any(), any())).thenReturn(receipt);

        String body = """
                {
                    "agent_type": "agent1",
                    "expected_state_revision": 0,
                    "operation_id": "op-1",
                    "lease_seconds": 600
                }
                """;

        mvc.perform(post("/internal/v1/runs/" + runId + "/executions/acquire")
                        .header("X-Internal-Token", TOKEN)
                        .header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.execution_token").value("token-123"))
                .andExpect(jsonPath("$.state_revision").value(1))
                .andExpect(jsonPath("$.status").value("RUNNING"));
    }

    @Test
    @DisplayName("POST /worker-lease: 다른 작업이 점유 중이면 acquired=false")
    void workerLease_heldByAnotherJob() throws Exception {
        java.util.UUID token = java.util.UUID.randomUUID();
        when(workerLeases.acquire(runId, token, "op-2", 120)).thenReturn(false);
        mvc.perform(post("/internal/v1/runs/" + runId + "/worker-lease")
                        .header("X-Internal-Token", TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"holder_token\": \"" + token + "\", \"operation_id\": \"op-2\", \"ttl_seconds\": 120}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acquired").value(false));
    }

    @Test
    @DisplayName("POST /llm-attempts 성공 시 StateChangeReceipt 반환")
    void reserveLlmAttempt_ok() throws Exception {
        StateChangeReceipt receipt = new StateChangeReceipt(runId, "op-llm-1", 2L, RunStatus.RUNNING,
                null, null, false);
        when(service.reserveLlmAttempt(any(), any(), any())).thenReturn(receipt);

        String body = """
                {
                    "expected_state_revision": 1,
                    "operation_id": "op-llm-1"
                }
                """;

        mvc.perform(post("/internal/v1/runs/" + runId + "/llm-attempts")
                        .header("X-Internal-Token", TOKEN)
                        .header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operation_id").value("op-llm-1"))
                .andExpect(jsonPath("$.state_revision").value(2));
    }
}
