package com.weave.project.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.project.dto.DocumentIngestRequestedEvent;
import com.weave.project.dto.IngestResultRequest;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.client.ResourceAccessException;

class DocumentIngestEventListenerTest {

    private final DocumentIngestDispatcher dispatcher = mock(DocumentIngestDispatcher.class);
    private final DocumentProcessingService processingService = mock(DocumentProcessingService.class);
    private final DocumentIngestEventListener listener = new DocumentIngestEventListener(dispatcher, processingService);
    private final DocumentIngestRequestedEvent event = new DocumentIngestRequestedEvent(UUID.randomUUID(), UUID.randomUUID(),
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "projects/p/d.pdf", "application/pdf");

    @Test
    @DisplayName("AI 서버 주소가 있으면 색인 요청을 보낸다")
    void dispatches() {
        when(dispatcher.enabled()).thenReturn(true);
        listener.onIngestRequested(event);
        verify(dispatcher).dispatch(event);
        verify(processingService, never()).applyIngestResult(any(), any());
    }

    @Test
    @DisplayName("AI 서버 주소가 없으면 보내지 않고 상태도 바꾸지 않는다")
    void skipsWhenDisabled() {
        when(dispatcher.enabled()).thenReturn(false);
        listener.onIngestRequested(event);
        verify(dispatcher, never()).dispatch(any());
        verify(processingService, never()).applyIngestResult(any(), any());
    }

    @Test
    @DisplayName("전송에 실패하면 같은 요청 ID로 재시도 가능한 FAILED를 남긴다")
    void marksFailedWhenDispatchFails() {
        when(dispatcher.enabled()).thenReturn(true);
        doThrow(new ResourceAccessException("down")).when(dispatcher).dispatch(event);

        listener.onIngestRequested(event);

        ArgumentCaptor<IngestResultRequest> captor = ArgumentCaptor.forClass(IngestResultRequest.class);
        verify(processingService).applyIngestResult(eq(event.documentVersionId()), captor.capture());
        IngestResultRequest result = captor.getValue();
        assertThat(result.status()).isEqualTo(IngestResultRequest.Status.FAILED);
        assertThat(result.requestId()).isEqualTo(event.requestId());
        assertThat(result.errorCode()).isEqualTo(DocumentIngestEventListener.DISPATCH_FAILED);
        assertThat(result.retryable()).isTrue();
    }
}
