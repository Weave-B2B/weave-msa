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
import com.weave.run.dto.RunDtos.StateChangeReceipt;
import com.weave.run.entity.RunStatus;
import com.weave.run.exception.RunErrorCode;
import com.weave.run.exception.RunStateException;
import com.weave.run.service.RunStateService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalRunControllerTest {

    private static final String TOKEN = "test-token";
    private static final String START_BODY =
            "{\"agent_type\":\"agent1\",\"expected_state_revision\":0,\"operation_id\":\"op-1\"}";

    private final UUID runId = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private RunStateService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(RunStateService.class);
        mvc = MockMvcBuilders.standaloneSetup(new InternalRunController(service))
                .setControllerAdvice(new RunExceptionHandler(), new GlobalExceptionHandler())
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()))
                .build();
    }

    @Test
    @DisplayName("서비스 토큰이 없으면 401")
    void missingToken_401() throws Exception {
        mvc.perform(get("/internal/v1/runs/" + runId).header("X-Actor-Member-Id", actor.toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("서비스 토큰이 틀리면 401")
    void wrongToken_401() throws Exception {
        mvc.perform(get("/internal/v1/runs/" + runId)
                        .header("X-Internal-Token", "nope").header("X-Actor-Member-Id", actor.toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("X-Actor-Member-Id가 없으면 400")
    void missingActor_400() throws Exception {
        mvc.perform(get("/internal/v1/runs/" + runId).header("X-Internal-Token", TOKEN))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("start 성공 시 snake_case receipt를 반환한다")
    void start_ok() throws Exception {
        when(service.start(any(), any(), any())).thenReturn(
                new StateChangeReceipt(runId, "op-1", 1, RunStatus.RUNNING, null, null, false));
        mvc.perform(post("/internal/v1/runs/" + runId + "/agents/start")
                        .header("X-Internal-Token", TOKEN).header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(START_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state_revision").value(1))
                .andExpect(jsonPath("$.operation_id").value("op-1"))
                .andExpect(jsonPath("$.replayed").value(false));
    }

    @Test
    @DisplayName("revision 충돌은 409와 expected/actual revision을 반환한다")
    void revisionConflict_409() throws Exception {
        when(service.start(any(), any(), any())).thenThrow(new RunStateException(
                RunErrorCode.STATE_REVISION_CONFLICT, "충돌", 0L, 3L));
        mvc.perform(post("/internal/v1/runs/" + runId + "/agents/start")
                        .header("X-Internal-Token", TOKEN).header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(START_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RUN_STATE_REVISION_CONFLICT"))
                .andExpect(jsonPath("$.expected_state_revision").value(0))
                .andExpect(jsonPath("$.actual_state_revision").value(3));
    }

    @Test
    @DisplayName("Run이 없으면 404 RUN_NOT_FOUND")
    void runNotFound_404() throws Exception {
        when(service.get(any(), any())).thenThrow(new RunStateException(RunErrorCode.NOT_FOUND, "없음"));
        mvc.perform(get("/internal/v1/runs/" + runId)
                        .header("X-Internal-Token", TOKEN).header("X-Actor-Member-Id", actor.toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RUN_NOT_FOUND"));
    }

    @Test
    @DisplayName("지원하지 않는 agent_type은 400")
    void unknownAgentType_400() throws Exception {
        mvc.perform(post("/internal/v1/runs/" + runId + "/agents/start")
                        .header("X-Internal-Token", TOKEN).header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agent_type\":\"agent9\",\"expected_state_revision\":0,\"operation_id\":\"op-1\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("review-requests는 kind를 검증한다(잘못된 값은 400)")
    void reviewRequest_invalidKind_400() throws Exception {
        mvc.perform(post("/internal/v1/runs/" + runId + "/review-requests")
                        .header("X-Internal-Token", TOKEN).header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agent_type\":\"agent1\",\"expected_state_revision\":1,"
                                + "\"operation_id\":\"op\",\"reason\":\"r\",\"kind\":\"X\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("edits는 snake_case 본문을 받아 receipt를 반환한다")
    void edits_ok() throws Exception {
        when(service.recordEdit(any(), any(), any())).thenReturn(
                new StateChangeReceipt(runId, "op", 3, RunStatus.RUNNING, "r2", 2, false));
        mvc.perform(post("/internal/v1/runs/" + runId + "/edits")
                        .header("X-Internal-Token", TOKEN).header("X-Actor-Member-Id", actor.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agent_type\":\"agent1\",\"expected_state_revision\":2,\"operation_id\":\"op\","
                                + "\"target_result_id\":\"r1\",\"new_result_id\":\"r2\",\"edited_by\":\"" + actor
                                + "\",\"edited_payload\":{\"k\":1}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result_revision").value(2));
    }
}
