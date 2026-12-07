package com.weave.mail.service;

import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.client.GmailApiClient.OAuthGrant;
import com.weave.mail.client.GmailApiClient.WatchResult;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.dispatch.MailReconnectedEvent;
import com.weave.mail.dto.AuthorizeUrlResponse;
import com.weave.mail.dto.MailConnectionView;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailConnectionStatus;
import com.weave.mail.exception.GmailApiException;
import com.weave.mail.exception.GmailTokenRevokedException;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.MailConnectionRepository;
import com.weave.mail.repository.MailSenderRuleRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Gmail 연결·해제·watch 등록 (#111).
 * 구성원 1명당 연결 1개. 연결한 구성원이 자동 수집으로 만드는 변경 요청의 작업 주체가 된다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MailConnectionService {
    public Optional<UUID> findActiveConnectionId(String email) {
        return connectionRepository.findByEmailAddress(MailConnection.normalize(email))
                .filter(MailConnection::isActive)
                .map(MailConnection::getMailConnectionId);
    }

    public UUID requireConnectionId(UUID companyMemberId) {
        return connectionRepository.findByCompanyMemberId(companyMemberId)
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND))
                .getMailConnectionId();
    }


    private final MailConnectionRepository connectionRepository;
    private final MailSenderRuleRepository senderRuleRepository;
    private final GmailApiClient gmailApiClient;
    private final GmailProperties properties;
    private final TokenCipher tokenCipher;
    private final OAuthStateCodec stateCodec;
    private final Clock clock;
    private final MailMembershipGuard membershipGuard;
    private final ApplicationEventPublisher eventPublisher;

    public AuthorizeUrlResponse authorizeUrl(UUID companyMemberId) {
        requireConfigured();
        requireMember(companyMemberId);
        Optional<MailConnection> existing = connectionRepository.findByCompanyMemberId(companyMemberId);
        // 활성 연결은 추가 권한 경로를 사용해 기존 수집 위치와 토큰을 보존한다.
        if (existing.filter(MailConnection::isActive).isPresent()) {
            return authorizeComposeUrl(companyMemberId);
        }
        // 재연결이면 기존 계정을 미리 골라 계정 선택 단계를 줄인다
        String loginHint = existing
                .map(MailConnection::getEmailAddress).orElse(null);
        return new AuthorizeUrlResponse(gmailApiClient.authorizationUrl(stateCodec.issue(companyMemberId), loginHint, true));
    }

    /** 기존 연결의 초안 작성 권한만 추가로 요청한다. */
    public AuthorizeUrlResponse authorizeComposeUrl(UUID companyMemberId) {
        requireConfigured();
        requireMember(companyMemberId);
        MailConnection connection = connectionRepository.findByCompanyMemberId(companyMemberId)
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND));
        if (!connection.isActive()) {
            throw new BusinessException(MailErrorCode.CONNECTION_REVOKED);
        }
        String state = stateCodec.issueCompose(companyMemberId, connection.getMailConnectionId());
        return new AuthorizeUrlResponse(gmailApiClient.authorizationUrl(state, connection.getEmailAddress(), true));
    }

    /** OAuth 콜백: state로 구성원과 요청 목적을 확인한다. */
    @Transactional
    public MailConnectionView completeConnection(String code, String state) {
        requireConfigured();
        OAuthStateCodec.VerifiedState request = stateCodec.verifyRequest(state);
        UUID memberId = request.memberId();
        membershipGuard.requireActive(memberId);
        if (!StringUtils.hasText(code)) {
            throw new BusinessException(MailErrorCode.OAUTH_STATE_INVALID);
        }
        if (request.composeUpgrade()) {
            return completeComposeUpgrade(code, request);
        }
        OAuthGrant grant = gmailApiClient.exchangeCode(code);
        if (!grant.scopes().isEmpty() && !grant.scopes().contains(GmailApiClient.READ_SCOPE)) {
            throw new BusinessException(MailErrorCode.OAUTH_READ_SCOPE_REQUIRED);
        }
        if (!StringUtils.hasText(grant.refreshToken())) {
            throw new BusinessException(MailErrorCode.OAUTH_NO_REFRESH_TOKEN);
        }
        if (!StringUtils.hasText(grant.email()) || !grant.emailVerified()) {
            throw new BusinessException(MailErrorCode.OAUTH_STATE_INVALID, "확인된 Gmail 주소를 받지 못했습니다.");
        }
        String email = MailConnection.normalize(grant.email());
        // 일부 권한만 허용하면 읽기 연결은 가능하지만 초안 가능 상태로 표시하지 않는다.
        boolean composeGranted = false;
        if (grant.hasComposeScopes()) {
            try {
                composeGranted = gmailApiClient.verifyComposeToken(grant.refreshToken(), email);
            } catch (GmailApiException | GmailTokenRevokedException e) {
                throw new BusinessException(MailErrorCode.OAUTH_SCOPE_UPGRADE_FAILED);
            }
            if (!composeGranted) throw new BusinessException(MailErrorCode.OAUTH_SCOPE_UPGRADE_FAILED);
        }
        String encrypted = tokenCipher.encrypt(grant.refreshToken());
        OffsetDateTime now = now();

        Optional<MailConnection> existing = connectionRepository.findForUpdateByCompanyMemberId(memberId);
        Optional<MailConnection> byEmail = connectionRepository.findByEmailAddress(email);
        if (byEmail.isPresent() && !byEmail.get().getCompanyMemberId().equals(memberId)) {
            MailConnection other = byEmail.get();
            if (other.getConnectionStatus() != MailConnectionStatus.REVOKED) {
                throw new BusinessException(MailErrorCode.CONNECTION_OWNED_BY_OTHER);
            }
            // 다른 구성원이 해제한 연결 → 그 연결(발신자 규칙 포함)을 지우고 새 구성원이 연결한다
            senderRuleRepository.deleteAll(
                    senderRuleRepository.findAllByMailConnection_MailConnectionIdOrderByCreatedAtAsc(other.getMailConnectionId()));
            connectionRepository.delete(other);
            connectionRepository.flush();
            log.info("[Gmail] 해제된 다른 구성원의 연결 삭제 후 재연결. 삭제 mailConnectionId={}", other.getMailConnectionId());
        }
        // 만료 등으로 끊겼던 같은 Gmail을 다시 연결하면 그 기간의 메일을 보완 수집한다 (재연결 전 값으로 계산).
        // 사용자가 직접 해제(REVOKED)했던 기간은 수집하지 않는다
        Integer backfillDays = existing.filter(c -> c.getEmailAddress().equals(email)
                        && c.getConnectionStatus() != MailConnectionStatus.REVOKED)
                .map(c -> backfillDays(c, now)).orElse(null);
        MailConnection connection = existing
                .map(c -> {
                    boolean sameEmail = c.getEmailAddress().equals(email);
                    if (!sameEmail && c.getConnectionStatus() != MailConnectionStatus.REVOKED) {
                        throw new BusinessException(MailErrorCode.CONNECTION_EXISTS);
                    }
                    c.reconnect(email, encrypted, now);
                    return c;
                })
                .orElseGet(() -> connectionRepository.save(MailConnection.connect(memberId, email, encrypted, now)));

        if (composeGranted) connection.upgradeComposePermission(encrypted, now);

        registerWatch(connection, grant.refreshToken());
        if (backfillDays != null && connection.isActive()) {
            eventPublisher.publishEvent(new MailReconnectedEvent(connection.getMailConnectionId(), backfillDays));
        }
        log.info("[Gmail] 연결 완료. mailConnectionId={}, memberId={}", connection.getMailConnectionId(), memberId);
        return MailConnectionView.from(connection, now, properties.refreshTokenTtlDays());
    }

    private MailConnectionView completeComposeUpgrade(String code, OAuthStateCodec.VerifiedState request) {
        MailConnection connection = connectionRepository.findForUpdateByCompanyMemberId(request.memberId())
                .filter(c -> c.isActive() && request.composeConnectionId().equals(c.getMailConnectionId()))
                .orElseThrow(() -> new BusinessException(MailErrorCode.OAUTH_SCOPE_UPGRADE_FAILED));
        OAuthGrant grant;
        try {
            grant = gmailApiClient.exchangeCode(code);
            if (!grant.emailVerified()
                    || !connection.getEmailAddress().equals(MailConnection.normalize(grant.email()))
                    || !grant.hasComposeScopes()
                    || !StringUtils.hasText(grant.refreshToken())
                    || !gmailApiClient.verifyComposeToken(grant.refreshToken(), connection.getEmailAddress())) {
                throw new BusinessException(MailErrorCode.OAUTH_SCOPE_UPGRADE_FAILED);
            }
        } catch (GmailApiException | GmailTokenRevokedException e) {
            throw new BusinessException(MailErrorCode.OAUTH_SCOPE_UPGRADE_FAILED);
        }
        // 검증 성공 전에는 기존 연결·토큰·수집 위치를 바꾸지 않는다.
        String oldToken = tokenCipher.decrypt(connection.getRefreshTokenEnc());
        String encrypted = grant.refreshToken().equals(oldToken)
                ? connection.getRefreshTokenEnc() : tokenCipher.encrypt(grant.refreshToken());
        OffsetDateTime now = now();
        connection.upgradeComposePermission(encrypted, now);
        return MailConnectionView.from(connection, now, properties.refreshTokenTtlDays());
    }

    @Transactional(readOnly = true)
    public Optional<MailConnectionView> getConnection(UUID companyMemberId) {
        requireMember(companyMemberId);
        return connectionRepository.findByCompanyMemberId(companyMemberId)
                .map(c -> MailConnectionView.from(c, now(), properties.refreshTokenTtlDays()));
    }

    /** 연결 해제: watch 중지·Google 권한 취소(실패해도 진행) 후 REVOKED. 발신자 규칙과 수집한 원문은 남긴다 */
    @Transactional
    public void disconnect(UUID companyMemberId) {
        requireMember(companyMemberId);
        MailConnection connection = connectionRepository.findForUpdateByCompanyMemberId(companyMemberId)
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND));
        // 만료된 토큰은 Google 호출이 의미 없으므로 상태만 바꾼다
        if (connection.getConnectionStatus() != MailConnectionStatus.REVOKED
                && connection.getConnectionStatus() != MailConnectionStatus.EXPIRED && properties.oauthConfigured()) {
            String refreshToken = tokenCipher.decrypt(connection.getRefreshTokenEnc());
            try {
                if (properties.watchConfigured()) {
                    gmailApiClient.stopWatch(refreshToken);
                }
                gmailApiClient.revoke(refreshToken);
            } catch (GmailApiException | GmailTokenRevokedException e) {
                log.warn("[Gmail] 해제 중 Google 호출 실패(연결 해제는 진행). mailConnectionId={}, error={}",
                        connection.getMailConnectionId(), e.getClass().getSimpleName());
            }
        }
        connection.revoke(now());
    }

    /**
     * watch 등록·갱신. 토픽이 없으면(로컬) 현재 historyId만 시작점으로 잡는다.
     * 실패하면 watchExpiresAt이 비어 있으므로 갱신 스케줄러가 다시 시도한다.
     */
    @Transactional
    public void registerWatch(MailConnection connection, String refreshToken) {
        if (!membershipGuard.allow(connection)) return;
        OffsetDateTime now = now();
        try {
            if (properties.watchConfigured()) {
                WatchResult watch = gmailApiClient.watch(refreshToken);
                connection.watchRegistered(watch.historyId(), watch.expiresAt().atOffset(ZoneOffset.UTC), now);
            } else if (connection.getLastHistoryId() == null) {
                connection.synced(gmailApiClient.currentHistoryId(refreshToken), now);
                log.info("[Gmail] Pub/Sub 토픽 미설정 — watch 없이 시작점만 기록. mailConnectionId={}",
                        connection.getMailConnectionId());
            }
        } catch (GmailTokenRevokedException e) {
            connection.expire(now);
            log.warn("[Gmail] watch 등록 중 토큰 만료·폐기 확인 → EXPIRED. mailConnectionId={}", connection.getMailConnectionId());
        } catch (GmailApiException e) {
            log.warn("[Gmail] watch 등록 실패(다음 갱신에서 재시도). mailConnectionId={}, error={}",
                    connection.getMailConnectionId(), e.getMessage());
        }
    }

    /** 스케줄러용: 연결을 다시 읽어 watch 갱신 */
    @Transactional
    public void renewWatch(UUID mailConnectionId) {
        connectionRepository.findForSync(mailConnectionId)
                .filter(MailConnection::isActive)
                .ifPresent(c -> { if (membershipGuard.allow(c)) registerWatch(c, tokenCipher.decrypt(c.getRefreshTokenEnc())); });
    }

    /**
     * 보완 수집 일수: 마지막 동기화(없으면 토큰 발급) 이후 일수 + 1, 최대 MAX_SINCE_DAYS.
     * 한 번도 수집하지 않은 연결이면 null(보완하지 않음).
     */
    static Integer backfillDays(MailConnection connection, OffsetDateTime now) {
        OffsetDateTime since = connection.getLastSyncedAt() != null
                ? connection.getLastSyncedAt() : connection.getTokenIssuedAt();
        if (since == null) {
            return null;
        }
        long days = Math.max(0, Duration.between(since, now).toDays()) + 1;
        return (int) Math.min(days, MailSyncService.MAX_SINCE_DAYS);
    }

    private void requireConfigured() {
        if (!properties.oauthConfigured()) {
            throw new BusinessException(MailErrorCode.GMAIL_NOT_CONFIGURED);
        }
    }

    private void requireMember(UUID companyMemberId) {
        if (companyMemberId == null) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.UNAUTHORIZED);
        }
        membershipGuard.requireActive(companyMemberId);
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
