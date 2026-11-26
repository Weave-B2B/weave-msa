package com.weave.run.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.run.dto.orchestration.OrchestrationDtos.CreateRunPayload;
import com.weave.run.dto.orchestration.OrchestrationDtos.StepPayload;
import com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorViewResponse;
import java.time.Duration;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * AI Server(FastAPI)의 공통 Run 오케스트레이션 API(/api/v2/runs/**)를 호출하는 HTTP 클라이언트.
 */
@Component
public class AiOrchestrationClient {

    private static final Logger log = LoggerFactory.getLogger(AiOrchestrationClient.class);
    private static final String ACTOR_HEADER = "X-Actor-Member-Id";

    private final RestClient restClient;
    private final String baseUrl;

    @Autowired
    public AiOrchestrationClient(
            @Value("${app.ai.base-url:http://localhost:8000}") String baseUrl,
            @Value("${app.ai.timeout-seconds:60}") int timeoutSeconds,
            RestClient.Builder builder
    ) {
        this(baseUrl, builder
                .baseUrl(baseUrl)
                .requestFactory(timeoutFactory(timeoutSeconds))
                .build());
    }

    /** 테스트용: 미리 구성된 RestClient(MockRestServiceServer 연결 등)를 주입한다. */
    AiOrchestrationClient(String baseUrl, RestClient restClient) {
        this.baseUrl = baseUrl;
        this.restClient = restClient;
    }

    private static SimpleClientHttpRequestFactory timeoutFactory(int timeoutSeconds) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        return factory;
    }

    /** Run 생성 (POST /api/v2/runs) */
    public JsonNode createRun(UUID actorMemberId, CreateRunPayload payload) {
        log.info("AI Run 생성 요청: projectId={}, changeRequestId={}, actor={}",
                payload.projectId(), payload.changeRequestId(), actorMemberId);
        try {
            return restClient.post()
                    .uri("/api/v2/runs")
                    .header(ACTOR_HEADER, actorMemberId.toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException e) {
            log.error("AI Run 생성 실패: {}", e.getMessage(), e);
            throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI Run 생성 실패: " + e.getMessage());
        }
    }

    /** Supervisor 자동 전체 실행 (POST /api/v2/runs/{runId}/supervisor/execute) */
    public SupervisorViewResponse executeSupervisor(UUID actorMemberId, String runId, int expectedStateRevision) {
        log.info("AI Supervisor 전체 실행 요청: runId={}, revision={}, actor={}", runId, expectedStateRevision, actorMemberId);
        try {
            return restClient.post()
                    .uri("/api/v2/runs/{runId}/supervisor/execute", runId)
                    .header(ACTOR_HEADER, actorMemberId.toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(new StepPayload(expectedStateRevision))
                    .retrieve()
                    .body(SupervisorViewResponse.class);
        } catch (RestClientException e) {
            log.error("AI Supervisor 실행 실패: runId={}, error={}", runId, e.getMessage(), e);
            throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI Supervisor 실행 실패: " + e.getMessage());
        }
    }

    /** Supervisor 1단계 실행 (POST /api/v2/runs/{runId}/supervisor/step) */
    public SupervisorViewResponse stepSupervisor(UUID actorMemberId, String runId, int expectedStateRevision) {
        log.info("AI Supervisor 단계 실행 요청: runId={}, revision={}, actor={}", runId, expectedStateRevision, actorMemberId);
        try {
            return restClient.post()
                    .uri("/api/v2/runs/{runId}/supervisor/step", runId)
                    .header(ACTOR_HEADER, actorMemberId.toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(new StepPayload(expectedStateRevision))
                    .retrieve()
                    .body(SupervisorViewResponse.class);
        } catch (RestClientException e) {
            log.error("AI Supervisor 단계 실행 실패: runId={}, error={}", runId, e.getMessage(), e);
            throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI Supervisor 단계 실행 실패: " + e.getMessage());
        }
    }

    /** Supervisor 상태 조회 (GET /api/v2/runs/{runId}/supervisor) */
    public SupervisorViewResponse getSupervisorView(UUID actorMemberId, String runId) {
        try {
            return restClient.get()
                    .uri("/api/v2/runs/{runId}/supervisor", runId)
                    .header(ACTOR_HEADER, actorMemberId.toString())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(SupervisorViewResponse.class);
        } catch (RestClientException e) {
            log.error("AI Supervisor 조회 실패: runId={}, error={}", runId, e.getMessage(), e);
            throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI Supervisor 조회 실패: " + e.getMessage());
        }
    }
    public SupervisorViewResponse answerSupervisor(UUID actorMemberId, String runId,
            com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorAnswerPayload payload) {
        return postSupervisor(actorMemberId, runId, "answers", payload);
    }

    public SupervisorViewResponse reviewSupervisor(UUID actorMemberId, String runId,
            com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorReviewPayload payload) {
        return postSupervisor(actorMemberId, runId, "final-review", payload);
    }

    public SupervisorViewResponse resumeSupervisor(UUID actorMemberId, String runId,
            com.weave.run.dto.orchestration.OrchestrationDtos.SupervisorResumePayload payload) {
        return postSupervisor(actorMemberId, runId, "resume", payload);
    }

    private SupervisorViewResponse postSupervisor(UUID actorMemberId, String runId, String action, Object payload) {
        try {
            return restClient.post().uri("/api/v2/runs/{runId}/supervisor/{action}", runId, action)
                    .header(ACTOR_HEADER, actorMemberId.toString())
                    .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON)
                    .body(payload).retrieve().body(SupervisorViewResponse.class);
        } catch (org.springframework.web.client.RestClientResponseException e) {
            if (e.getStatusCode().value() == 409) {
                throw new BusinessException(GlobalErrorCode.CONFLICT, "실행 상태가 변경되었습니다. 최신 상태를 확인해주세요.");
            }
            if (e.getStatusCode().value() == 403) {
                throw new BusinessException(GlobalErrorCode.FORBIDDEN);
            }
            throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI 검토 요청 실패: " + action);
        } catch (RestClientException e) {
            throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI 서버에 연결하지 못했습니다: " + action);
        }
    }
}
