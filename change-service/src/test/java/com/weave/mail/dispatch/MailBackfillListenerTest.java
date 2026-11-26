package com.weave.mail.dispatch;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.mail.service.MailSyncService;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class MailBackfillListenerTest {

    @Test
    void 재연결_이벤트를_받으면_끊긴_기간을_다시_수집한다() {
        MailSyncService sync = mock(MailSyncService.class);
        UUID id = UUID.randomUUID();
        when(sync.resync(id, 4)).thenReturn(new MailSyncService.SyncSummary(id, "OK", Map.of()));
        MailBackfillListener listener = new MailBackfillListener(sync, Runnable::run);

        listener.onReconnected(new MailReconnectedEvent(id, 4));

        verify(sync).resync(id, 4);
    }
}
