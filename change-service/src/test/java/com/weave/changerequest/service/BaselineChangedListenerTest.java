package com.weave.changerequest.service;

import static org.mockito.Mockito.*;

import com.weave.change.integration.ChangeProjectGateway.BaselineChangedEvent;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class BaselineChangedListenerTest {
    @Test
    @DisplayName("기준선 변경 이벤트를 재분석 표시기로 위임한다")
    void delegatesBaselineChangedEvent() {
        ReanalysisMarker marker = mock(ReanalysisMarker.class);
        UUID projectId = UUID.randomUUID();
        UUID previousBaselineId = UUID.randomUUID();
        BaselineChangedListener listener = new BaselineChangedListener(marker);
        listener.onBaselineChanged(new BaselineChangedEvent(projectId, previousBaselineId, UUID.randomUUID(), 2,
                UUID.randomUUID(), OffsetDateTime.now()));
        verify(marker).markForBaselineChange(projectId, previousBaselineId);
    }
}
