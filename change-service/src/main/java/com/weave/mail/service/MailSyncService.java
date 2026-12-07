package com.weave.mail.service;

import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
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
import java.util.ArrayList;
import java.util.Collections;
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
    /** 기간 재수집 허용 범위 (일) */
    public static final int MAX_SINCE_DAYS = 30;

    private final MailConnectionRepository connectionRepository;
    private final GmailApiClient gmailApiClient;
    private final MailIngestService ingestService;
    private final TokenCipher tokenCipher;
    private final Clock clock;
    private final MailMembershipGuard membershipGuard;

    public record SyncSummary(UUID mailConnectionId, String result, Map<Outcome, Integer> outcomes) {
    }

    @Transactional
    public SyncSummary sync(UUID mailConnectionId) {
        MailConnection connection = connectionRepository.findForSync(mailConnectionId).orElse(null);
        Map<Outcome, Integer> outcomes = new EnumMap<>(Outcome.class);
        if (connection == null || !connection.isActive()) {
            return new SyncSummary(mailConnectionId, "SKIPPED_INACTIVE", outcomes);
        }
        if (!membershipGuard.allow(connection)) return new SyncSummary(mailConnectionId, "SKIPPED_INACTIVE_MEMBER", outcomes);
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
                outcomes.merge(ingestOne(connection, refreshToken, id), 1, Integer::sum);
            }
            connection.synced(latest, now());
            return new SyncSummary(mailConnectionId, "OK", outcomes);
        } catch (GmailTokenRevokedException e) {
            connection.expire(now());
            log.warn("[Gmail] 토큰 만료·폐기 → EXPIRED. mailConnectionId={}", mailConnectionId);
            return new SyncSummary(mailConnectionId, "EXPIRED", outcomes);
        } catch (RuntimeException e) {               // GmailApiException 포함
            // historyId를 올리지 않는다. 다음 push 또는 보정 동기화에서 다시 시도
            log.warn("[Gmail] 동기화 중단(다음에 재시도). mailConnectionId={}, error={}",
                    mailConnectionId, describe(e));
            return new SyncSummary(mailConnectionId, "RETRY_LATER", outcomes);
        }
    }

    /**
     * 최근 N일 메일을 다시 훑는다 (발신자 규칙을 나중에 등록한 경우 등). historyId는 바꾸지 않는다.
     * 이미 수집한 메일은 중복으로 건너뛰고, 규칙에 없는 발신자는 다시 걸러진다. 최대 200건.
     */
    @Transactional
    public SyncSummary resync(UUID mailConnectionId, int sinceDays) {
        if (sinceDays < 1 || sinceDays > MAX_SINCE_DAYS) {
            throw new BusinessException(GlobalErrorCode.INVALID_INPUT,
                    "sinceDays는 1~" + MAX_SINCE_DAYS + " 사이여야 합니다.");
        }
        MailConnection connection = connectionRepository.findForSync(mailConnectionId).orElse(null);
        Map<Outcome, Integer> outcomes = new EnumMap<>(Outcome.class);
        if (connection == null || !connection.isActive()) {
            return new SyncSummary(mailConnectionId, "SKIPPED_INACTIVE", outcomes);
        }
        if (!membershipGuard.allow(connection)) return new SyncSummary(mailConnectionId, "SKIPPED_INACTIVE_MEMBER", outcomes);
        String refreshToken = tokenCipher.decrypt(connection.getRefreshTokenEnc());
        try {
            // Gmail 검색은 최신 메일부터 준다. 같은 스레드의 원래 메일이 회신보다 먼저 수집되도록 오래된 것부터 처리한다
            List<String> ids = new ArrayList<>(
                    gmailApiClient.searchMessageIds(refreshToken, "newer_than:" + sinceDays + "d", RECOVERY_MAX));
            Collections.reverse(ids);
            for (String id : ids) {
                outcomes.merge(ingestOne(connection, refreshToken, id), 1, Integer::sum);
            }
            return new SyncSummary(mailConnectionId, "OK", outcomes);
        } catch (GmailTokenRevokedException e) {
            connection.expire(now());
            return new SyncSummary(mailConnectionId, "EXPIRED", outcomes);
        } catch (RuntimeException e) {
            log.warn("[Gmail] 기간 재수집 중단. mailConnectionId={}, error={}", mailConnectionId, describe(e));
            return new SyncSummary(mailConnectionId, "RETRY_LATER", outcomes);
        }
    }

    /**
     * 메시지 1건. 재시도해도 같은 결과인 업무 오류(권한·검증 등)는 FAILED로 건너뛰어 뒤 메일이 막히지 않게 한다.
     * 재시도 가능한 오류(Gmail 통신 등)는 그대로 던져 동기화를 멈추고 historyId를 유지한다.
     */
    private Outcome ingestOne(MailConnection connection, String refreshToken, String messageId) {
        try {
            return ingestService.ingest(connection, refreshToken, messageId);
        } catch (BusinessException e) {
            if (e.getErrorCode().isRetryable()) {
                throw e;
            }
            log.warn("[Gmail] 메시지 건너뜀(업무 오류). mailConnectionId={}, error={}",
                    connection.getMailConnectionId(), describe(e));
            return Outcome.FAILED;
        }
    }

    /** 로그용 오류 요약: 업무 오류는 코드·메시지(메일 본문 없음), 그 외는 예외 이름 */
    static String describe(RuntimeException e) {
        if (e instanceof BusinessException be) {
            return be.getErrorCode().getCode() + " " + be.getMessage();
        }
        return e.getClass().getSimpleName();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
