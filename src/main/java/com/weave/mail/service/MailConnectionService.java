package com.weave.mail.service;

import com.weave.global.exception.BusinessException;
import com.weave.mail.client.GmailApiClient;
import com.weave.mail.client.GmailApiClient.OAuthGrant;
import com.weave.mail.client.GmailApiClient.WatchResult;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.dto.AuthorizeUrlResponse;
import com.weave.mail.dto.MailConnectionView;
import com.weave.mail.entity.MailConnection;
import com.weave.mail.entity.MailConnectionStatus;
import com.weave.mail.exception.GmailApiException;
import com.weave.mail.exception.GmailTokenRevokedException;
import com.weave.mail.exception.MailErrorCode;
import com.weave.mail.repository.MailConnectionRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

    private final MailConnectionRepository connectionRepository;
    private final GmailApiClient gmailApiClient;
    private final GmailProperties properties;
    private final TokenCipher tokenCipher;
    private final OAuthStateCodec stateCodec;
    private final Clock clock;

    public AuthorizeUrlResponse authorizeUrl(UUID companyMemberId) {
        requireConfigured();
        requireMember(companyMemberId);
        return new AuthorizeUrlResponse(gmailApiClient.authorizationUrl(stateCodec.issue(companyMemberId)));
    }

    /** OAuth 콜백: state로 구성원을 확인하고 토큰을 저장한 뒤 watch를 등록한다 */
    @Transactional
    public MailConnectionView completeConnection(String code, String state) {
        requireConfigured();
        UUID memberId = stateCodec.verify(state);
        if (!StringUtils.hasText(code)) {
            throw new BusinessException(MailErrorCode.OAUTH_STATE_INVALID);
        }
        OAuthGrant grant = gmailApiClient.exchangeCode(code);
        if (!StringUtils.hasText(grant.refreshToken())) {
            throw new BusinessException(MailErrorCode.OAUTH_NO_REFRESH_TOKEN);
        }
        if (!StringUtils.hasText(grant.email()) || !grant.emailVerified()) {
            throw new BusinessException(MailErrorCode.OAUTH_STATE_INVALID, "확인된 Gmail 주소를 받지 못했습니다.");
        }
        String email = MailConnection.normalize(grant.email());
        String encrypted = tokenCipher.encrypt(grant.refreshToken());
        OffsetDateTime now = now();

        Optional<MailConnection> byEmail = connectionRepository.findByEmailAddress(email);
        if (byEmail.isPresent() && !byEmail.get().getCompanyMemberId().equals(memberId)) {
            throw new BusinessException(MailErrorCode.CONNECTION_OWNED_BY_OTHER);
        }
        MailConnection connection = connectionRepository.findByCompanyMemberId(memberId)
                .map(existing -> {
                    boolean sameEmail = existing.getEmailAddress().equals(email);
                    if (!sameEmail && existing.getConnectionStatus() != MailConnectionStatus.REVOKED) {
                        throw new BusinessException(MailErrorCode.CONNECTION_EXISTS);
                    }
                    existing.reconnect(email, encrypted, now);
                    return existing;
                })
                .orElseGet(() -> connectionRepository.save(MailConnection.connect(memberId, email, encrypted, now)));

        registerWatch(connection, grant.refreshToken());
        log.info("[Gmail] 연결 완료. mailConnectionId={}, memberId={}", connection.getMailConnectionId(), memberId);
        return MailConnectionView.from(connection, now);
    }

    @Transactional(readOnly = true)
    public Optional<MailConnectionView> getConnection(UUID companyMemberId) {
        requireMember(companyMemberId);
        return connectionRepository.findByCompanyMemberId(companyMemberId)
                .map(c -> MailConnectionView.from(c, now()));
    }

    /** 연결 해제: watch 중지·Google 권한 취소(실패해도 진행) 후 REVOKED. 발신자 규칙과 수집한 원문은 남긴다 */
    @Transactional
    public void disconnect(UUID companyMemberId) {
        requireMember(companyMemberId);
        MailConnection connection = connectionRepository.findByCompanyMemberId(companyMemberId)
                .orElseThrow(() -> new BusinessException(MailErrorCode.CONNECTION_NOT_FOUND));
        if (connection.getConnectionStatus() != MailConnectionStatus.REVOKED && properties.oauthConfigured()) {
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
            connection.revoke(now);
            log.warn("[Gmail] watch 등록 중 토큰 폐기 확인 → REVOKED. mailConnectionId={}", connection.getMailConnectionId());
        } catch (GmailApiException e) {
            log.warn("[Gmail] watch 등록 실패(다음 갱신에서 재시도). mailConnectionId={}, error={}",
                    connection.getMailConnectionId(), e.getMessage());
        }
    }

    /** 스케줄러용: 연결을 다시 읽어 watch 갱신 */
    @Transactional
    public void renewWatch(UUID mailConnectionId, String refreshToken) {
        connectionRepository.findById(mailConnectionId)
                .filter(MailConnection::isActive)
                .ifPresent(c -> registerWatch(c, refreshToken));
    }

    private void requireConfigured() {
        if (!properties.oauthConfigured()) {
            throw new BusinessException(MailErrorCode.GMAIL_NOT_CONFIGURED);
        }
    }

    private static void requireMember(UUID companyMemberId) {
        if (companyMemberId == null) {
            throw new BusinessException(com.weave.global.exception.GlobalErrorCode.UNAUTHORIZED);
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock);
    }
}
