package com.weave.common.security;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.weave.common.entity.AuthSession;
import com.weave.common.repository.AuthSessionRepository;
import com.weave.identity.jwt.JwtSigningKeys;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

class IdentityJwtDecoderTest {
    @Test
    @DisplayName("현재·이전 RS256 키와 병행 HS256을 검증한다")
    void validatesCurrentPreviousAndHsTokens() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var current = generator.generateKeyPair();
        var previous = generator.generateKeyPair();
        UUID user = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        AuthSessionRepository repository = mockRepository(user, session, true);
        JwtSigningKeys keys = new JwtSigningKeys(pem(current.getPrivate().getEncoded()), "current",
                "previous=" + Base64.getEncoder().encodeToString(previous.getPublic().getEncoded()));
        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        JwtDecoder decoder = decoder(keys, repository, Base64.getEncoder().encodeToString(secret));

        decoder.decode(rsToken(current, "current", user, session));
        decoder.decode(rsToken(previous, "previous", user, session));
        decoder.decode(hsToken(secret, user, session));
        assertThatThrownBy(() -> decoder.decode(rsToken(KeyPairGenerator.getInstance("RSA").generateKeyPair(), "current", user, session)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("kid 누락·미지 키·alg none·잘못된 issuer와 취소 세션은 거부한다")
    void rejectsInvalidTokensAndRevokedSession() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var pair = generator.generateKeyPair();
        UUID user = UUID.randomUUID();
        UUID session = UUID.randomUUID();
        AuthSessionRepository repository = mockRepository(user, session, false);
        JwtDecoder decoder = decoder(new JwtSigningKeys(pem(pair.getPrivate().getEncoded()), "current", ""), repository, "");
        assertThatThrownBy(() -> decoder.decode(rsToken(pair, null, user, session))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(rsToken(pair, "unknown", user, session))).isInstanceOf(JwtException.class);
        String noneToken = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"alg\":\"none\"}".getBytes()) + "."
                + Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"user\"}".getBytes()) + ".";
        assertThatThrownBy(() -> decoder.decode(noneToken)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(rsToken(pair, "current", user, session, "other"))).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(rsToken(pair, "current", user, session))).isInstanceOf(JwtException.class);
    }

    private JwtDecoder decoder(JwtSigningKeys keys, AuthSessionRepository repository, String secret) {
        ObjectProvider<JwtSigningKeys> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable(any(java.util.function.Supplier.class))).thenReturn(keys);
        ObjectProvider<AuthSessionRepository> repositoryProvider = mock(ObjectProvider.class);
        when(repositoryProvider.getIfAvailable()).thenReturn(repository);
        return new JwtSecurityConfiguration().jwtDecoder(secret, "", "", "", provider, repositoryProvider);
    }

    private AuthSessionRepository mockRepository(UUID user, UUID sid, boolean active) {
        AuthSessionRepository repository = mock(AuthSessionRepository.class);
        AuthSession session = AuthSession.create(sid, user, "hash", "user@example.com",
                OffsetDateTime.now(ZoneOffset.UTC).minusMinutes(1),
                OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(10));
        if (!active) session.revoke();
        when(repository.findById(sid)).thenReturn(Optional.of(session));
        return repository;
    }

    private String rsToken(KeyPair pair, String kid, UUID user, UUID sid) throws Exception {
        return rsToken(pair, kid, user, sid, "weave-backend");
    }
    private String rsToken(KeyPair pair, String kid, UUID user, UUID sid, String issuer) throws Exception {
        var builder = new JWSHeader.Builder(JWSAlgorithm.RS256);
        if (kid != null) {
            builder.keyID(kid);
        }
        SignedJWT jwt = new SignedJWT(builder.build(), claims(user, sid, issuer));
        jwt.sign(new RSASSASigner(pair.getPrivate()));
        return jwt.serialize();
    }
    private String hsToken(byte[] secret, UUID user, UUID sid) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims(user, sid, "weave-backend"));
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }
    private JWTClaimsSet claims(UUID user, UUID sid, String issuer) {
        return new JWTClaimsSet.Builder().issuer(issuer).subject(user.toString())
                .claim("sid", sid.toString()).claim("token_type", "access")
                .expirationTime(Date.from(Instant.now().plusSeconds(300))).build();
    }

    private static String pem(byte[] der) {
        return "-----BEGIN " + "PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der)
                + "\n-----END " + "PRIVATE KEY-----";
    }
}
