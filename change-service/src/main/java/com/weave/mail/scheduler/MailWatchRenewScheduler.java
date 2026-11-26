package com.weave.mail.scheduler;

import com.weave.mail.config.GmailProperties;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailConnectionStatus;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.MailConnectionService;
import com.weave.mail.service.MailSyncService;
import com.weave.mail.service.TokenCipher;
import java.time.Clock;
import java.time.OffsetDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * watch는 7일 뒤 만료되므로 매일 만료 2일 전 연결을 갱신한다.
 * push 유실 대비로 1시간마다 수집 중인 연결을 보정 동기화한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MailWatchRenewScheduler {

    private final GmailProperties properties;
    private final MailConnectionRepository connectionRepository;
    private final MailConnectionService connectionService;
    private final MailSyncService syncService;
    private final TokenCipher tokenCipher;
    private final Clock clock;

    @Scheduled(cron = "${app.gmail.watch-renew-cron:0 0 3 * * *}", zone = "Asia/Seoul")
    public void renewWatches() {
        if (!properties.oauthConfigured() || !properties.watchConfigured()) {
            return;
        }
        OffsetDateTime before = OffsetDateTime.now(clock).plusDays(2);
        for (MailConnection c : connectionRepository.findWatchRenewalTargets(MailConnectionStatus.ACTIVE, before)) {
            try {
                connectionService.renewWatch(c.getMailConnectionId(), tokenCipher.decrypt(c.getRefreshTokenEnc()));
            } catch (RuntimeException e) {
                log.warn("[Gmail] watch 갱신 실패. mailConnectionId={}, error={}",
                        c.getMailConnectionId(), e.getClass().getSimpleName());
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.gmail.recovery-sync-ms:3600000}", initialDelayString = "${app.gmail.recovery-sync-ms:3600000}")
    public void recoverySync() {
        if (!properties.oauthConfigured()) {
            return;
        }
        for (MailConnection c : connectionRepository.findAllByConnectionStatus(MailConnectionStatus.ACTIVE)) {
            syncService.sync(c.getMailConnectionId());
        }
    }
}
