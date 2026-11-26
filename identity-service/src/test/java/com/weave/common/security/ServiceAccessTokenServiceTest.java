package com.weave.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.weave.common.exception.CommonErrorCode;
import com.weave.global.exception.BusinessException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.UUID;
import com.weave.identity.jwt.JwtSigningKeys;
import org.junit.jupiter.api.DisplayName;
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

    @Test
    @DisplayName("RSA 개인키가 설정되면 RS256과 kid로 발급한다")
    void issuesRs256TokenWithKeyId() throws Exception {
        var pair = KeyPairGenerator.getInstance("RSA");
        pair.initialize(2048);
        var keys = pair.generateKeyPair();
        String pem = "-----BEGIN " + "PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(keys.getPrivate().getEncoded())
                + "\n-----END " + "PRIVATE KEY-----";
        var service = new ServiceAccessTokenService("", 3600, new JwtSigningKeys(pem, "test-current", ""));
        String token = service.issue(UUID.randomUUID(), "user@example.com", UUID.randomUUID()).value();
        var jwt = Jwts.parser().verifyWith((RSAPublicKey) keys.getPublic()).build().parseSignedClaims(token);
        assertEquals("RS256", jwt.getHeader().getAlgorithm());
        assertEquals("test-current", jwt.getHeader().getKeyId());
        assertEquals("access", jwt.getPayload().get("token_type", String.class));
    }
}
