package com.weave.run.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.run.dto.orchestration.OrchestrationDtos.CreateRunPayload;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorViewResponse;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class AiOrchestrationClientTest {

    private AiOrchestrationClient client;
    private MockRestServiceServer mockServer;

    private final UUID actor = UUID.randomUUID();

    @Test
    void pmAnswerAndFinalReviewUseSnakeCaseWithTheActorIdentity() {
        var response = """
                {"status":"ready","state":{"run_id":"run-1","state_revision":4,"status":"RUNNING","agents":{}},"questions":[],"documents":{}}
                """;
        mockServer.expect(requestTo("http://localhost:8000/api/v2/runs/run-1/supervisor/answers"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath("$.supplement").doesNotExist())
                .andExpect(header("X-Actor-Member-Id",actor.toString()))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.content().json("""
                        {"expected_state_revision":3,"operation_id":"op1","question_id":"q1","answer":"예","disposition":"provided"}
                        """))
                .andRespond(withSuccess(response,MediaType.APPLICATION_JSON));
        client.answerSupervisor(actor,"run-1",new com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorAnswerPayload(3,"op1","q1","예","provided"));
        mockServer.verify();
    }

    @Test
    void supplementIsSentOnlyWhenExplicitlyRequested() {
        mockServer.expect(requestTo("http://localhost:8000/api/v2/runs/run-1/supervisor/answers"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath("$.supplement").value(true))
                .andRespond(withSuccess("{\"status\":\"ready\",\"questions\":[],\"documents\":{}}", MediaType.APPLICATION_JSON));
        client.answerSupervisor(actor, "run-1",
                new com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorAnswerPayload(3, "op-supplement", "q1", "API", "provided", true));
        mockServer.verify();
    }

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        mockServer = MockRestServiceServer.bindTo(builder).build();
        client = new AiOrchestrationClient("http://localhost:8000", builder.baseUrl("http://localhost:8000").build());
    }

    @Test
    @DisplayName("AI Run 생성 성공 시 RunStateSnapshot을 반환한다")
    void createRun_success() {
        String responseJson = """
                {
                    "run_id": "run-100",
                    "state_revision": 0,
                    "status": "QUEUED",
                    "agents": {}
                }
                """;

        mockServer.expect(requestTo("http://localhost:8000/api/v2/runs"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Actor-Member-Id", actor.toString()))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        CreateRunPayload payload = new CreateRunPayload(
                "p-1", "cr-1",
                Agent1Request.of("cr-1", "p-1", "제목", 1, "원문", "2026-11-13T17:00:00Z", List.of()),
                "rate-1"
        );

        JsonNode response = client.createRun(actor, payload);

        mockServer.verify();
        assertThat(response.path("run_id").asText()).isEqualTo("run-100");
    }

    @Test
    @DisplayName("Supervisor 전체 실행 성공 시 SupervisorViewResponse를 반환한다")
    void executeSupervisor_success() {
        String responseJson = """
                {
                    "status": "waiting_final_review",
                    "action": null,
                    "reason": null,
                    "state": {
                        "run_id": "run-100",
                        "state_revision": 5,
                        "status": "WAITING_PM_REVIEW",
                        "agents": {
                            "agent1": {"status": "COMPLETED", "current_result_id": "res-a1", "result_revision": 1, "stale": false},
                            "agent2": {"status": "COMPLETED", "current_result_id": "res-a2", "result_revision": 1, "stale": false},
                            "agent3": {"status": "COMPLETED", "current_result_id": "res-a3", "result_revision": 1, "stale": false}
                        }
                    },
                    "questions": [],
                    "documents": {"proposal": "협의안 초안"},
                    "review_bundle": null,
                    "todos": [{"todo_id": "draft_reply", "kind": "draft_reply", "title": "답장 초안 작성",
                               "item_ids": [], "owner": "ai", "status": "done"}]
                }
                """;

        mockServer.expect(requestTo("http://localhost:8000/api/v2/runs/run-100/supervisor/execute"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Actor-Member-Id", actor.toString()))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        SupervisorViewResponse response = client.executeSupervisor(actor, "run-100", 0);

        mockServer.verify();
        assertThat(response.status()).isEqualTo("waiting_final_review");
        assertThat(response.state().agents()).containsKey("agent1");
        assertThat(response.state().agents()).containsKey("agent2");
        assertThat(response.state().agents()).containsKey("agent3");
        assertThat(response.todos()).singleElement()
                .satisfies(todo -> assertThat(todo.path("status").asText()).isEqualTo("done"));
    }

    @Test
    @DisplayName("AI 서버 409 오류 응답의 code와 retryable=false를 500으로 덮지 않고 보존한다")
    void executeSupervisor_preservesUpstreamErrorStatusCodeAndRetryable() {
        String errorJson = """
                {
                    "code": "INVALID_STATE_TRANSITION",
                    "message": "baseline_id 필수",
                    "retryable": false
                }
                """;

        mockServer.expect(requestTo("http://localhost:8000/api/v2/runs/run-100/supervisor/execute"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators
                        .withStatus(org.springframework.http.HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(errorJson));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> client.executeSupervisor(actor, "run-100", 0))
                .isInstanceOf(com.weave.global.exception.BusinessException.class)
                .satisfies(ex -> {
                    var be = (com.weave.global.exception.BusinessException) ex;
                    assertThat(be.getErrorCode().getStatus()).isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
                    assertThat(be.getErrorCode().getCode()).isEqualTo("INVALID_STATE_TRANSITION");
                    assertThat(be.getErrorCode().isRetryable()).isFalse();
                    assertThat(be.getMessage()).isEqualTo("baseline_id 필수");
                });

        mockServer.verify();
    }
}
