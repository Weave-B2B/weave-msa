package com.weave.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ServiceAccessTokenServiceTest {

    @Test
    void issuesAccessTokenWithExpectedClaims() {
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        ServiceAccessTokenService service =
                new ServiceAccessTokenService(secret, 3600);
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        ServiceAccessTokenService.IssuedToken issued =
                service.issue(userId, "user@example.com", sessionId);

        Claims claims = Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret)))
                .build()
                .parseSignedClaims(issued.value())
                .getPayload();

        assertEquals(userId.toString(), claims.getSubject());
        assertEquals("weave-backend", claims.getIssuer());
        assertEquals("user@example.com", claims.get("email", String.class));
        assertEquals(sessionId.toString(), claims.get("sid", String.class));
        assertEquals("access", claims.get("token_type", String.class));
        assertEquals(3600L, issued.expiresInSeconds());
    }

    @Test
    void rejectsMissingSigningKey() {
        ServiceAccessTokenService service =
                new ServiceAccessTokenService("", 3600);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> service.issue(
                        UUID.randomUUID(),
                        "user@example.com",
                        UUID.randomUUID()));

        assertEquals(
                CommonErrorCode.JWT_SIGNING_KEY_NOT_CONFIGURED,
                exception.getErrorCode());
    }
}
