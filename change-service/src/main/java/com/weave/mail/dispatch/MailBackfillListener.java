package com.weave.mail.dispatch;

import com.weave.mail.service.MailSyncService;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 재연결 후 보완 수집 (#115). OAuth 콜백(화면 이동)을 막지 않도록 커밋 뒤 따로 돌린다.
 * 이미 수집한 메일은 중복으로 건너뛰므로 기간이 겹쳐도 안전하다.
 */
@Slf4j
@Component
public class MailBackfillListener {

    private final MailSyncService syncService;
    private final Executor executor;

    public MailBackfillListener(MailSyncService syncService, @Qualifier("mailTaskExecutor") Executor executor) {
        this.syncService = syncService;
        this.executor = executor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReconnected(MailReconnectedEvent event) {
        executor.execute(() -> handle(event));
    }

    void handle(MailReconnectedEvent event) {
        try {
            var summary = syncService.resync(event.mailConnectionId(), event.sinceDays());
            log.info("[Gmail] 재연결 보완 수집 {}일: result={}, outcomes={}. mailConnectionId={}",
                    event.sinceDays(), summary.result(), summary.outcomes(), event.mailConnectionId());
        } catch (RuntimeException e) {
            log.warn("[Gmail] 재연결 보완 수집 실패(수동 sinceDays 동기화로 보완 가능). mailConnectionId={}, error={}",
                    event.mailConnectionId(), e.getClass().getSimpleName());
        }
    }
}
