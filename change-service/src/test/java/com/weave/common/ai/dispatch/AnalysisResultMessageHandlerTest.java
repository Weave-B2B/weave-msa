package com.weave.common.ai.dispatch;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.ai.service.AiAnalysisService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.messaging.SqsProperties;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AnalysisResultMessageHandlerTest {

    private final UUID id = UUID.randomUUID();
    private AiAnalysisService service;
    private AnalysisResultMessageHandler handler;

    @BeforeEach
    void setUp() {
        service = mock(AiAnalysisService.class);
        SqsProperties properties = new SqsProperties(true, "ap-northeast-2", null, null, null, null, null, null, "q", 60, 3);
        handler = new AnalysisResultMessageHandler(service, properties, new ObjectMapper());
    }

    private String completed() {
        return "{\"aiAnalysisId\":\"%s\",\"outcome\":\"COMPLETED\",\"output\":{\"status\":\"READY\"}}".formatted(id);
    }

    @Test
    @DisplayName("COMPLETED는 complete, FAILED는 fail로 반영한다")
    void appliesOutcome() {
        handler.handle(completed());
        verify(service).complete(eq(id), any(JsonNode.class));

        handler.handle("{\"aiAnalysisId\":\"%s\",\"outcome\":\"FAILED\",\"errorCode\":\"MODEL_TIMEOUT\",\"retryable\":true}".formatted(id));
        verify(service).fail(id, "MODEL_TIMEOUT", true);
    }

    @Test
    @DisplayName("결과가 거부되면(4xx) OUTPUT_INVALID로 실패 처리한다")
    void rejectedResult_marksOutputInvalid() {
        doThrow(new BusinessException(GlobalErrorCode.INVALID_INPUT)).when(service).complete(eq(id), any());
        handler.handle(completed());
        verify(service).fail(id, AnalysisResultMessageHandler.OUTPUT_INVALID, false);
    }

    @Test
    @DisplayName("없는 분석이면 버린다 (다시 받아도 같다)")
    void unknownAnalysis_dropped() {
        doThrow(new BusinessException(GlobalErrorCode.NOT_FOUND)).when(service).complete(eq(id), any());
        handler.handle(completed());
        verify(service, never()).fail(any(), anyString(), anyBoolean());
    }

    @Test
    @DisplayName("일시 오류는 던져서 다시 받는다")
    void transientError_rethrown() {
        doThrow(new IllegalStateException("db down")).when(service).complete(eq(id), any());
        assertThatThrownBy(() -> handler.handle(completed())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("형식 오류 메시지는 버리고, 끝내 반영하지 못하면 재시도 가능한 실패로 남긴다")
    void malformedAndGiveUp() {
        handler.handle("not json");
        handler.handle("{\"outcome\":\"COMPLETED\"}");
        verify(service, never()).complete(any(), any());

        handler.giveUp(completed());
        verify(service).fail(id, AnalysisResultMessageHandler.RESULT_APPLY_FAILED, true);
    }
}
