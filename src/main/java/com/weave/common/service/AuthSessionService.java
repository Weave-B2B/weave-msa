package com.weave.common.service;

import com.weave.common.entity.AuthSession;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AuthSessionRepository;
import com.weave.common.security.ServiceAccessTokenService;
import com.weave.global.exception.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** Manages rotating, opaque refresh tokens. Raw refresh tokens are never stored in the database. */
@Service
public class AuthSessionService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final AuthSessionRepository sessionRepository;
    private final ServiceAccessTokenService accessTokenService;
    private final long refreshTtlSeconds;

    public AuthSessionService(AuthSessionRepository sessionRepository,
                              ServiceAccessTokenService accessTokenService,
                              @Value("${app.security.jwt.refresh-token-ttl-seconds:1209600}") long refreshTtlSeconds) {
        this.sessionRepository = sessionRepository;
        this.accessTokenService = accessTokenService;
        this.refreshTtlSeconds = refreshTtlSeconds;
    }

    @Transactional
    public TokenBundle startSession(UUID userId, String email) {
        validateRefreshTtl();
        UUID sessionId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        String rawRefreshToken = newRawRefreshToken();
        AuthSession session = AuthSession.create(sessionId, userId, hash(rawRefreshToken), email, now,
                now.plusSeconds(refreshTtlSeconds));
        sessionRepository.save(session);
        ServiceAccessTokenService.IssuedToken access = accessTokenService.issue(userId, email, sessionId);
        return new TokenBundle(access.value(), access.expiresInSeconds(), rawRefreshToken, refreshTtlSeconds);
    }

    @Transactional
    public RefreshResult rotate(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            throw new BusinessException(CommonErrorCode.AUTH_REFRESH_TOKEN_INVALID);
        }
        validateRefreshTtl();
        String oldHash = hash(refreshToken);
        AuthSession session = sessionRepository.findByRefreshTokenHash(oldHash)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_REFRESH_TOKEN_INVALID));
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (!session.isActiveAt(now)) {
            throw new BusinessException(CommonErrorCode.AUTH_REFRESH_TOKEN_INVALID);
        }
        String newRawToken = newRawRefreshToken();
        session.rotateRefreshToken(hash(newRawToken), now.plusSeconds(refreshTtlSeconds));
        AuthSession saved = sessionRepository.save(session);
        ServiceAccessTokenService.IssuedToken access = accessTokenService.issue(saved.getUserId(), saved.getUserEmail(), saved.getSessionId());
        return new RefreshResult(access.value(), access.expiresInSeconds(), newRawToken, refreshTtlSeconds);
    }

    @Transactional
    public void revoke(String refreshToken) {
        if (!StringUtils.hasText(refreshToken)) {
            return;
        }
        sessionRepository.findByRefreshTokenHash(hash(refreshToken)).ifPresent(session -> {
            session.revoke();
            sessionRepository.save(session);
        });
    }

    /** 비밀번호 재설정 등: 사용자의 모든 로그인 세션을 끝낸다 (다른 기기 포함) */
    @Transactional
    public void revokeAllForUser(UUID userId) {
        List<AuthSession> active = sessionRepository.findAllByUserIdAndRevokedAtIsNull(userId);
        active.forEach(AuthSession::revoke);
        sessionRepository.saveAll(active);
    }

    @Transactional(readOnly = true)
    public boolean isActiveSession(String sessionId, String userId) {
        try {
            UUID sid = UUID.fromString(sessionId);
            UUID uid = UUID.fromString(userId);
            return sessionRepository.findById(sid)
                    .map(session -> session.getUserId().equals(uid)
                            && session.isActiveAt(OffsetDateTime.now(ZoneOffset.UTC)))
                    .orElse(false);
        } catch (IllegalArgumentException | NullPointerException ex) {
            return false;
        }
    }

    private void validateRefreshTtl() {
        if (refreshTtlSeconds < 300 || refreshTtlSeconds > 2_592_000) {
            throw new BusinessException(CommonErrorCode.JWT_CONFIGURATION_INVALID,
                    "Refresh token 수명은 300~2592000초(30일) 범위여야 합니다.");
        }
    }

    private static String newRawRefreshToken() {
        byte[] bytes = new byte[48];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", ex);
        }
    }

    public record TokenBundle(String accessToken, long accessTokenExpiresInSeconds,
                              String refreshToken, long refreshTokenExpiresInSeconds) { }
    public record RefreshResult(String accessToken, long accessTokenExpiresInSeconds,
                                String refreshToken, long refreshTokenExpiresInSeconds) { }
}
