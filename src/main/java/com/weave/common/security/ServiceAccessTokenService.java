package com.weave.common.security;

import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Issues short-lived Weave access JWTs. Each token is bound to a revocable server-side session. */
@Service
public class ServiceAccessTokenService {

    private static final String ISSUER = "weave-backend";
    private final String secretBase64;
    private final long ttlSeconds;

    public ServiceAccessTokenService(
            @Value("${app.security.jwt.secret-base64:}") String secretBase64,
            @Value("${app.security.jwt.access-token-ttl-seconds:3600}") long ttlSeconds) {
        this.secretBase64 = secretBase64;
        this.ttlSeconds = ttlSeconds;
    }

    public IssuedToken issue(UUID userId, String email, UUID sessionId) {
        SecretKey key = signingKey();
        if (ttlSeconds < 60 || ttlSeconds > 86_400) {
            throw new BusinessException(CommonErrorCode.JWT_CONFIGURATION_INVALID);
        }

        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(ttlSeconds);
        String token = Jwts.builder()
                .issuer(ISSUER)
                .subject(userId.toString())
                .id(UUID.randomUUID().toString())
                .claim("email", email)
                .claim("sid", sessionId.toString())
                .claim("token_type", "access")
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        return new IssuedToken(token, ttlSeconds);
    }

    public SecretKey signingKey() {
        if (!StringUtils.hasText(secretBase64)) {
            throw new BusinessException(CommonErrorCode.JWT_SIGNING_KEY_NOT_CONFIGURED);
        }
        try {
            byte[] keyBytes = Decoders.BASE64.decode(secretBase64);
            if (keyBytes.length < 32) {
                throw new BusinessException(CommonErrorCode.JWT_CONFIGURATION_INVALID);
            }
            return Keys.hmacShaKeyFor(keyBytes);
        } catch (IllegalArgumentException e) {
            throw new BusinessException(CommonErrorCode.JWT_CONFIGURATION_INVALID);
        }
    }

    public record IssuedToken(String value, long expiresInSeconds) { }
}
