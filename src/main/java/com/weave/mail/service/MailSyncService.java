package com.weave.mail.service;

import com.weave.mail.client.GmailApiClient;
import com.weave.mail.client.GmailApiClient.HistoryResult;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.exception.GmailHistoryExpiredException;
import com.weave.mail.exception.GmailTokenRevokedException;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.service.MailIngestService.Outcome;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * historyId 기준 증분 동기화. 연결 행을 잠가 같은 계정의 동기화는 하나씩 돈다.
 * 한 건이라도 실패하면 historyId를 올리지 않는다 → 다음 동기화에서 다시 보고, 이미 수집한 건은 중복으로 건너뛴다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailSyncService {

    /** historyId가 만료됐을 때 다시 훑을 범위 */
    static final String RECOVERY_QUERY = "newer_than:7d";
    static final long RECOVERY_MAX = 200;

    private final MailConnectionRepository connectionRepository;
    private final GmailApiClient gmailApiClient;
    private final MailIngestService ingestService;
    private final TokenCipher tokenCipher;
    private final Clock clock;

    public record SyncSummary(UUID mailConnectionId, String result, Map<Outcome, Integer> outcomes) {
    }

    @Transactional
    public SyncSummary sync(UUID mailConnectionId) {
        MailConnection connection = connectionRepository.findForSync(mailConnectionId).orElse(null);
        Map<Outcome, Integer> outcomes = new EnumMap<>(Outcome.class);
        if (connection == null || !connection.isActive()) {
            return new SyncSummary(mailConnectionId, "SKIPPED_INACTIVE", outcomes);
        }
        String refreshToken = tokenCipher.decrypt(connection.getRefreshTokenEnc());
        try {
            if (connection.getLastHistoryId() == null) {
                connection.synced(gmailApiClient.currentHistoryId(refreshToken), now());
                return new SyncSummary(mailConnectionId, "STARTED", outcomes);
            }
            long latest;
            List<String> ids;
            try {
                HistoryResult history = gmailApiClient.listAddedMessages(refreshToken, connection.getLastHistoryId());
                ids = history.messageIds();
                latest = history.latestHistoryId();
            } catch (GmailHistoryExpiredException e) {
                log.warn("[Gmail] historyId 만료 → 최근 메일로 보정. mailConnectionId={}", mailConnectionId);
                latest = gmailApiClient.currentHistoryId(refreshToken);
                ids = gmailApiClient.searchMessageIds(refreshToken, RECOVERY_QUERY, RECOVERY_MAX);
            }
            for (String id : ids) {
                outcomes.merge(ingestService.ingest(connection, refreshToken, id), 1, Integer::sum);
            }
            connection.synced(latest, now());
            return new SyncSummary(mailConnectionId, "OK", outcomes);
        } catch (GmailTokenRevokedException e) {
            connection.revoke(now());
            log.warn("[Gmail] 토큰 폐기 → REVOKED. mailConnectionId={}", mailConnectionId);
            return new SyncSummary(mailConnectionId, "REVOKED", outcomes);
        } catch (RuntimeException e) {               // GmailApiException 포함
            // historyId를 올리지 않는다. 다음 push 또는 보정 동기화에서 다시 시도
            log.warn("[Gmail] 동기화 중단(다음에 재시도). mailConnectionId={}, error={}",
                    mailConnectionId, e.getClass().getSimpleName());
            return new SyncSummary(mailConnectionId, "RETRY_LATER", outcomes);
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
