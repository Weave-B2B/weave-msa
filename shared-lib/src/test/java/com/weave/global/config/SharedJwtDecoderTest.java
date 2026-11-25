package com.weave.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

/** 공통 JWT 검증기: 모놀리스가 발급한 HS256 access 토큰만 통과시키는지, 비밀키 설정이 잘못되면 시작에 실패하는지 확인한다. */
class SharedJwtDecoderTest {

    /** 테스트마다 새로 만드는 서명 키 (코드에 비밀값을 적지 않는다) */
    private static final byte[] SECRET = randomKey();
    private static final byte[] OTHER_SECRET = randomKey();

    private final SharedSecurityAutoConfiguration configuration = new SharedSecurityAutoConfiguration();
    private final JwtDecoder decoder = configuration.sharedJwtDecoder(encoded(SECRET));

    @Test
    @DisplayName("정상 access 토큰은 통과한다")
    void validAccessTokenPasses() throws Exception {
        String subject = UUID.randomUUID().toString();

        assertThat(decoder.decode(token(SECRET, claims().subject(subject))).getSubject()).isEqualTo(subject);
    }

    @Test
    @DisplayName("다른 비밀키로 서명한 토큰은 거부한다")
    void rejectsTokenSignedWithOtherSecret() throws Exception {
        String token = token(OTHER_SECRET, claims());

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("refresh 토큰은 거부한다")
    void rejectsRefreshToken() throws Exception {
        String token = token(SECRET, claims().claim("token_type", "refresh"));

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("발급자가 weave-backend가 아니면 거부한다")
    void rejectsOtherIssuer() throws Exception {
        String token = token(SECRET, claims().issuer("other"));

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("세션 ID(sid)가 없으면 거부한다")
    void rejectsTokenWithoutSid() throws Exception {
        String token = token(SECRET, claims().claim("sid", null));

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("만료된 토큰은 거부한다")
    void rejectsExpiredToken() throws Exception {
        String token = token(SECRET, claims().expirationTime(Date.from(Instant.now().minusSeconds(120))));

        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("비밀키가 없으면 시작에 실패한다")
    void failsStartupWithoutSecret() {
        assertThatThrownBy(() -> configuration.sharedJwtDecoder(""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_JWT_SECRET_BASE64");
    }

    @Test
    @DisplayName("비밀키가 32바이트보다 짧으면 시작에 실패한다")
    void failsStartupWithShortSecret() {
        assertThatThrownBy(() -> configuration.sharedJwtDecoder(encoded(new byte[31])))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32바이트");
    }

    @Test
    @DisplayName("비밀키가 Base64가 아니면 시작에 실패한다")
    void failsStartupWithNonBase64Secret() {
        assertThatThrownBy(() -> configuration.sharedJwtDecoder("not-base64!"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Base64");
    }

    /** 모놀리스가 발급하는 access 토큰과 같은 클레임 */
    private JWTClaimsSet.Builder claims() {
        return new JWTClaimsSet.Builder()
                .subject(UUID.randomUUID().toString())
                .issuer("weave-backend")
                .claim("sid", UUID.randomUUID().toString())
                .claim("token_type", "access")
                .expirationTime(Date.from(Instant.now().plusSeconds(300)));
    }

    private String token(byte[] secret, JWTClaimsSet.Builder claims) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims.build());
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }

    private static String encoded(byte[] secret) {
        return Base64.getEncoder().encodeToString(secret);
    }
}
