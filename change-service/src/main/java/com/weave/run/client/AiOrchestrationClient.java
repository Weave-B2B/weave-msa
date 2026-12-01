package com.weave.run.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.ErrorCode;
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
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * AI Server(FastAPI)의 공통 Run 오케스트레이션 API(/api/v2/runs/**)를 호출하는 HTTP 클라이언트.
 */
@Component
public class AiOrchestrationClient {

    private static final Logger log = LoggerFactory.getLogger(AiOrchestrationClient.class);
    private static final String ACTOR_HEADER = "X-Actor-Member-Id";

    private final RestClient restClient;
    private final String baseUrl;
    private final ObjectMapper objectMapper = new ObjectMapper();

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
        } catch (RestClientResponseException e) {
            throw translateResponseException("AI Run 생성 실패", e);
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
        } catch (RestClientResponseException e) {
            throw translateResponseException("AI Supervisor 실행 실패", e);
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
        } catch (RestClientResponseException e) {
            throw translateResponseException("AI Supervisor 단계 실행 실패", e);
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
        } catch (RestClientResponseException e) {
            throw translateResponseException("AI Supervisor 조회 실패", e);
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
        } catch (RestClientResponseException e) {
            throw translateResponseException("AI 검토 요청 실패(" + action + ")", e);
        } catch (RestClientException e) {
            throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI 서버에 연결하지 못했습니다: " + action);
        }
    }

    private BusinessException translateResponseException(String context, RestClientResponseException e) {
        HttpStatus status = HttpStatus.resolve(e.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String code = defaultErrorCode(status);
        String message = context + ": HTTP " + status.value();
        boolean retryable = status.is5xxServerError();

        String body = e.getResponseBodyAsString();
        if (body != null && !body.isBlank()) {
            try {
                JsonNode node = objectMapper.readTree(body);
                String parsedCode = node.path("code").asText("");
                if (parsedCode.isBlank()) {
                    parsedCode = node.path("error_code").asText("");
                }
                if (!parsedCode.isBlank()) {
                    code = parsedCode;
                }
                String parsedMessage = node.path("message").asText("");
                if (parsedMessage.isBlank()) {
                    parsedMessage = node.path("detail").asText("");
                }
                if (!parsedMessage.isBlank()) {
                    message = parsedMessage;
                }
                if (node.has("retryable") && node.get("retryable").isBoolean()) {
                    retryable = node.get("retryable").asBoolean();
                }
            } catch (Exception ignored) {
                // JSON 본문이 아닌 경우 HTTP 상태 기반 기본값을 사용한다.
            }
        }

        log.warn("{} - status={}, code={}, retryable={}, message={}", context, status.value(), code, retryable, message);
        HttpStatus resolvedStatus = status;
        String resolvedCode = code;
        String resolvedMessage = message;
        boolean resolvedRetryable = retryable;
        ErrorCode upstreamError = new ErrorCode() {
            @Override
            public HttpStatus getStatus() {
                return resolvedStatus;
            }

            @Override
            public String getCode() {
                return resolvedCode;
            }

            @Override
            public String getMessage() {
                return resolvedMessage;
            }

            @Override
            public boolean isRetryable() {
                return resolvedRetryable;
            }
        };
        return new BusinessException(upstreamError, resolvedMessage);
    }

    private static String defaultErrorCode(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST, UNPROCESSABLE_ENTITY -> GlobalErrorCode.INVALID_INPUT.getCode();
            case UNAUTHORIZED -> GlobalErrorCode.UNAUTHORIZED.getCode();
            case FORBIDDEN -> GlobalErrorCode.FORBIDDEN.getCode();
            case NOT_FOUND -> GlobalErrorCode.NOT_FOUND.getCode();
            case CONFLICT -> GlobalErrorCode.CONFLICT.getCode();
            default -> GlobalErrorCode.INTERNAL_ERROR.getCode();
        };
    }
}
