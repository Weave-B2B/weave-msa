package com.weave.run.service;

import static org.mockito.Mockito.*;

import com.weave.changerequest.dto.ChangeRequestCreatedEvent;
import com.weave.run.facade.OrchestrationFacade;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** 직접 등록한 변경 요청의 AI 초안 자동 시작 */
class ManualRequestAutoStartListenerTest {
    final OrchestrationFacade facade = mock(OrchestrationFacade.class);
    final ChangeRequestCreatedEvent event = new ChangeRequestCreatedEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

    @Test
    void startsDraftAnalysisForNewRequest() {
        new ManualRequestAutoStartListener(facade, Runnable::run, true).onCreated(event);
        verify(facade).start(event.projectId(), event.changeRequestId(), event.actorMemberId());
    }

    @Test
    void skipsWhenDisabledOrAlreadyStartedAndSwallowsStartFailures() {
        new ManualRequestAutoStartListener(facade, Runnable::run, false).onCreated(event);
        when(facade.hasRun(event.changeRequestId())).thenReturn(true);
        new ManualRequestAutoStartListener(facade, Runnable::run, true).onCreated(event);
        verify(facade, never()).start(any(), any(), any());

        when(facade.hasRun(event.changeRequestId())).thenReturn(false);
        when(facade.start(any(), any(), any())).thenThrow(new IllegalStateException("기준선 없음"));
        new ManualRequestAutoStartListener(facade, Runnable::run, true).onCreated(event);  // 등록은 실패시키지 않는다
    }
}
