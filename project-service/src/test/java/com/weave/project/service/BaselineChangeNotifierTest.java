package com.weave.project.service;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

import com.weave.project.dto.BaselineChangedEvent;
import com.weave.project.integration.ProjectChangeRequestGateway;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BaselineChangeNotifierTest {
    private final ProjectChangeRequestGateway gateway = mock(ProjectChangeRequestGateway.class);
    private final BaselineChangeNotifier notifier = new BaselineChangeNotifier(gateway);

    @Test
    @DisplayName("일반 기준선 변경은 모든 필드를 그대로 전달한다")
    void notifiesRegularBaselineChange() {
        BaselineChangedEvent event = event(false);
        notifier.onBaselineChanged(event);
        verify(gateway).notifyBaselineChanged(new ProjectChangeRequestGateway.BaselineChangeNotice(
                event.projectId(), event.previousBaselineId(), event.newBaselineId(), event.newBaselineVersionNo(),
                event.changedBy(), event.changedAt()));
    }

    @Test
    @DisplayName("합의 기준선 변경과 첫 기준선은 게이트웨이를 호출하지 않는다")
    void skipsAgreementAndFirstBaseline() {
        notifier.onBaselineChanged(event(true));
        notifier.onBaselineChanged(new BaselineChangedEvent(UUID.randomUUID(), null, UUID.randomUUID(), 1,
                UUID.randomUUID(), OffsetDateTime.now()));
        verifyNoInteractions(gateway);
    }

    @Test
    @DisplayName("게이트웨이 예외를 그대로 전파한다")
    void propagatesGatewayException() {
        RuntimeException error = new RuntimeException("gateway");
        doThrow(error).when(gateway).notifyBaselineChanged(any());
        assertSame(error, assertThrows(RuntimeException.class, () -> notifier.onBaselineChanged(event(false))));
    }

    private BaselineChangedEvent event(boolean fromAgreement) {
        return new BaselineChangedEvent(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), 2,
                UUID.randomUUID(), OffsetDateTime.now(), fromAgreement);
    }
}
