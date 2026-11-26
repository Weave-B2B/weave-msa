package com.weave.common.ai.dispatch;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.ai.service.AiAnalysisService;
import com.weave.global.exception.BusinessException;
import com.weave.global.messaging.SqsMessageHandler;
import com.weave.global.messaging.SqsProperties;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 분석 결과 큐 메시지 → 분석 완료·실패 반영 (HTTP의 /internal/v1/ai-analyses/{id}/complete·fail과 같은 처리).
 * 메시지: {"aiAnalysisId", "outcome": "COMPLETED", "output"} 또는 {"aiAnalysisId", "outcome": "FAILED", "errorCode", "retryable"}
 *
 * - 결과 처리기가 결과를 거부하면(검증 실패 등 4xx) OUTPUT_INVALID(재시도 불가)로 실패 처리한다.
 *   HTTP에서는 AI가 거부 응답을 받고 실패를 다시 보냈는데, 큐에서는 백엔드가 직접 남긴다.
 * - 없는 분석·형식 오류 메시지는 다시 받아도 같으므로 버린다.
 * - DB 장애 등 그 밖의 오류는 예외를 던져 다시 받는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "true")
public class AnalysisResultMessageHandler implements SqsMessageHandler {

    static final String COMPLETED = "COMPLETED";
    static final String FAILED = "FAILED";
    static final String OUTPUT_INVALID = "OUTPUT_INVALID";
    static final String RESULT_APPLY_FAILED = "RESULT_APPLY_FAILED";

    private final AiAnalysisService aiAnalysisService;
    private final SqsProperties properties;
    private final ObjectMapper objectMapper;

    @Override
    public String queueUrl() {
        return properties.analysisResultUrl();
    }

    @Override
    public void handle(String body) {
        JsonNode message = read(body);
        UUID aiAnalysisId = analysisId(message);
        if (message == null || aiAnalysisId == null) {
            log.error("[분석 결과] 형식 오류 메시지라 버림");
            return;
        }
        String outcome = message.path("outcome").asText();
        try {
            if (COMPLETED.equals(outcome)) {
                completeOrReject(aiAnalysisId, message.get("output"));
            } else if (FAILED.equals(outcome)) {
                aiAnalysisService.fail(aiAnalysisId, message.path("errorCode").asText("INTERNAL_ERROR"),
                        message.path("retryable").asBoolean(false));
            } else {
                log.error("[분석 결과] 알 수 없는 outcome={} aiAnalysisId={} — 버림", outcome, aiAnalysisId);
            }
        } catch (BusinessException e) {
            if (e.getErrorCode().getStatus().is5xxServerError()) {
                throw e;
            }
            log.warn("[분석 결과] 반영할 수 없어 버림 aiAnalysisId={}, code={}", aiAnalysisId, e.getErrorCode().getCode());
        }
    }

    private void completeOrReject(UUID aiAnalysisId, JsonNode output) {
        try {
            aiAnalysisService.complete(aiAnalysisId, output);
        } catch (BusinessException e) {
            if (e.getErrorCode().getStatus().is5xxServerError() || e.getErrorCode().getStatus().value() == 404) {
                throw e;
            }
            log.warn("[분석 결과] 결과가 거부되어 실패로 남김 aiAnalysisId={}, reason={}", aiAnalysisId, e.getMessage());
            aiAnalysisService.fail(aiAnalysisId, OUTPUT_INVALID, false);
        }
    }

    @Override
    public void giveUp(String body) {
        UUID aiAnalysisId = analysisId(read(body));
        if (aiAnalysisId != null) {
            aiAnalysisService.fail(aiAnalysisId, RESULT_APPLY_FAILED, true);
        }
    }

    private JsonNode read(String body) {
        try {
            return objectMapper.readTree(body);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static UUID analysisId(JsonNode message) {
        if (message == null) {
            return null;
        }
        try {
            return UUID.fromString(message.path("aiAnalysisId").asText());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
