package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.messaging.SqsProperties;
import com.weave.project.dto.IngestResultRequest;
import com.weave.project.entity.enums.ProcessingFailedStage;
import jakarta.validation.Validation;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class IngestResultMessageHandlerTest {

    private final UUID documentVersionId = UUID.randomUUID();
    private final UUID requestId = UUID.randomUUID();
    private DocumentProcessingService service;
    private IngestResultMessageHandler handler;

    @BeforeEach
    void setUp() {
        service = mock(DocumentProcessingService.class);
        SqsProperties properties = new SqsProperties(true, "ap-northeast-2", null, null, null, null, "q", null, null, 60, 3);
        handler = new IngestResultMessageHandler(service, properties, new ObjectMapper(),
                Validation.buildDefaultValidatorFactory().getValidator());
    }

    /** AI가 보내는 A-MQ-02 (AI 추가 필드 포함) */
    private String failedResult() {
        return """
                {"status":"FAILED","requestId":"%s","documentVersionId":"%s","failedStage":"CHUNK","errorCode":"NO_SECTIONS",
                 "retryable":false,"extractionVersion":"pdftotext-layout-v1","embeddingProfileId":"p"}
                """.formatted(requestId, documentVersionId);
    }

    @Test
    @DisplayName("색인 결과를 문서 버전에 반영한다 (모르는 필드는 무시)")
    void applies() {
        handler.handle(failedResult());
        ArgumentCaptor<IngestResultRequest> captor = ArgumentCaptor.forClass(IngestResultRequest.class);
        verify(service).applyIngestResult(eq(documentVersionId), captor.capture());
        assertThat(captor.getValue().status()).isEqualTo(IngestResultRequest.Status.FAILED);
        assertThat(captor.getValue().failedStage()).isEqualTo(ProcessingFailedStage.CHUNK);
        assertThat(captor.getValue().requestId()).isEqualTo(requestId);
    }

    @Test
    @DisplayName("반영이 거부되면(4xx) 버리고, 일시 오류는 던져서 다시 받는다")
    void rejectedOrTransient() {
        doThrow(new BusinessException(GlobalErrorCode.INVALID_INPUT)).when(service).applyIngestResult(any(), any());
        handler.handle(failedResult());

        doThrow(new IllegalStateException("db down")).when(service).applyIngestResult(any(), any());
        assertThatThrownBy(() -> handler.handle(failedResult())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("문서 버전이 없거나 형식이 틀린 메시지는 버린다")
    void malformed_dropped() {
        handler.handle("{\"status\":\"READY\"}");
        handler.handle("not json");
        verify(service, never()).applyIngestResult(any(), any());
    }

    @Test
    @DisplayName("끝내 반영하지 못하면 같은 요청을 재시도 가능한 실패로 남긴다")
    void giveUp_marksFailed() {
        handler.giveUp(failedResult());
        ArgumentCaptor<IngestResultRequest> captor = ArgumentCaptor.forClass(IngestResultRequest.class);
        verify(service).applyIngestResult(eq(documentVersionId), captor.capture());
        assertThat(captor.getValue().errorCode()).isEqualTo(IngestResultMessageHandler.RESULT_APPLY_FAILED);
        assertThat(captor.getValue().retryable()).isTrue();
        assertThat(captor.getValue().requestId()).isEqualTo(requestId);
    }
}
