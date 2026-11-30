package com.weave.common.ai.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.common.ai.integration.DocumentReviewProjectGateway;
import com.weave.global.internalapi.RemoteBusinessException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.*;

class DocumentReviewResultHandlerTest {
    private final DocumentReviewProjectGateway gateway = mock(DocumentReviewProjectGateway.class);
    private final DocumentReviewResultHandler handler = new DocumentReviewResultHandler(gateway);
    private final UUID analysisId = UUID.randomUUID();
    private final UUID reviewId = UUID.randomUUID();
    private final ObjectNode output = new ObjectMapper().createObjectNode();

    @Test void successReportsCompletion() {
        handler.onCompleted(analysisId, reviewId, output);
        verify(gateway).reportCompleted(reviewId, analysisId, output);
    }

    @Test void badRequestIsPropagated() {
        doThrow(new RemoteBusinessException(BAD_REQUEST, "GLOBAL_INVALID_INPUT", "bad", false))
                .when(gateway).reportCompleted(any(), any(), any());
        assertThatThrownBy(() -> handler.onCompleted(analysisId, reviewId, output))
                .isInstanceOf(RemoteBusinessException.class);
    }

    @Test void notFoundBecomesNonRetryableConflict() {
        doThrow(new RemoteBusinessException(NOT_FOUND, "GLOBAL_NOT_FOUND", "missing", false))
                .when(gateway).reportCompleted(any(), any(), any());
        assertThatThrownBy(() -> handler.onCompleted(analysisId, reviewId, output))
                .hasMessageContaining("문서 검토 대상이 존재하지 않습니다.");
    }

    @Test void serverErrorIsPropagated() {
        doThrow(new RemoteBusinessException(INTERNAL_SERVER_ERROR, "GLOBAL_INTERNAL_ERROR", "down", true))
                .when(gateway).reportCompleted(any(), any(), any());
        assertThatThrownBy(() -> handler.onCompleted(analysisId, reviewId, output))
                .isInstanceOf(RemoteBusinessException.class);
    }

    @Test void connectionFailureIsPropagated() {
        doThrow(new RemoteBusinessException(SERVICE_UNAVAILABLE, "GLOBAL_SERVICE_UNAVAILABLE", "down", true))
                .when(gateway).reportFailed(any(), anyString(), anyBoolean());
        assertThatThrownBy(() -> handler.onFailed(analysisId, "OUTPUT_INVALID", false))
                .isInstanceOf(RemoteBusinessException.class);
    }

    @Test void failedReport404IsIgnored() {
        doThrow(new RemoteBusinessException(NOT_FOUND, "GLOBAL_NOT_FOUND", "missing", false))
                .when(gateway).reportFailed(any(), anyString(), anyBoolean());
        handler.onFailed(analysisId, "OUTPUT_INVALID", false);
        verify(gateway).reportFailed(analysisId, "OUTPUT_INVALID", false);
    }
}
