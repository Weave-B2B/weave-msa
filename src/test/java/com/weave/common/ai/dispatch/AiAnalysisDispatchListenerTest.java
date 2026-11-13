package com.weave.common.ai.dispatch;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.common.ai.service.AiAnalysisService;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AiAnalysisDispatchListenerTest {

    private final AiAnalysisDispatcher dispatcher = mock(AiAnalysisDispatcher.class);
    private final AiAnalysisService service = mock(AiAnalysisService.class);
    private final AiAnalysisDispatchListener listener = new AiAnalysisDispatchListener(dispatcher, service);
    private final UUID id = UUID.randomUUID();
    private final ObjectNode input = new ObjectMapper().createObjectNode().put("message_text", "x");

    @Test
    @DisplayName("지원하는 유형이면 AI 서버로 보낸다")
    void dispatches() {
        when(dispatcher.supports("SCOPE")).thenReturn(true);
        listener.onRequested(new AiAnalysisRequestedEvent(id, "SCOPE", input));
        verify(dispatcher).dispatch(id, "SCOPE", input);
        verify(service, never()).fail(any(), anyString(), anyBoolean());
    }

    @Test
    @DisplayName("AI 서버 미설정·미지원 유형이면 보내지 않고 QUEUED로 둔다")
    void skipsUnsupported() {
        listener.onRequested(new AiAnalysisRequestedEvent(id, "DECOMPOSITION", input));
        verify(dispatcher, never()).dispatch(any(), any(), any());
        verify(service, never()).fail(any(), anyString(), anyBoolean());
    }

    @Test
    @DisplayName("보내지 못하면 DISPATCH_FAILED(재시도 가능)로 실패 처리한다")
    void marksFailedWhenDispatchFails() {
        when(dispatcher.supports("SCOPE")).thenReturn(true);
        doThrow(new RuntimeException("connection refused")).when(dispatcher).dispatch(any(), any(), any());
        listener.onRequested(new AiAnalysisRequestedEvent(id, "SCOPE", input));
        verify(service).fail(id, "DISPATCH_FAILED", true);
    }
}
