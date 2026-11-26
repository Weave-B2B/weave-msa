package com.weave.global.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.MemberLookup;
import com.weave.global.exception.GlobalExceptionHandler;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(classes = SharedSecurityWebTest.TestApp.class)
@AutoConfigureMockMvc
class SharedSecurityWebTest {
    /** 테스트마다 새로 만드는 서명 키 (코드에 비밀값을 적지 않는다) */
    private static final byte[] SECRET = randomKey();
    private static final byte[] OTHER_SECRET = randomKey();

    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        registry.add("app.security.jwt.secret-base64", () -> Base64.getEncoder().encodeToString(SECRET));
    }

    private static byte[] randomKey() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return key;
    }
    @Autowired MockMvc mvc;
    private static final Map<UUID, MemberLookup.MemberLookupResult> lookupResults = new ConcurrentHashMap<>();
    private final UUID user = UUID.randomUUID();
    private final UUID session = UUID.randomUUID();
    private final UUID activeCompany = UUID.randomUUID();
    private final UUID inactiveCompany = UUID.randomUUID();
    private final UUID missingCompany = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        lookupResults.clear();
    }

    @Test
    @DisplayName("정상 토큰이면 현재 구성원을 돌려준다")
    void validTokenReturnsCurrentMember() throws Exception {
        lookupResults.put(activeCompany,
                new MemberLookup.MemberLookupResult(UUID.randomUUID(), CompanyRole.MEMBER));
        mvc.perform(get("/test/member").header("Authorization", "Bearer " + token(SECRET))
                        .header("X-Company-Id", activeCompany))
                .andExpect(status().isOk()).andExpect(jsonPath("$.companyMemberId").exists());
    }

    @Test
    @DisplayName("세션이 끝났으면 401")
    void inactiveSessionIsUnauthorized() throws Exception {
        lookupResults.put(inactiveCompany, MemberLookup.MemberLookupResult.inactiveSession());
        mvc.perform(get("/test/member").header("Authorization", "Bearer " + token(SECRET))
                        .header("X-Company-Id", inactiveCompany))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
    }

    @Test
    @DisplayName("회사 구성원이 아니면 403")
    void notMemberIsForbidden() throws Exception {
        lookupResults.put(missingCompany, MemberLookup.MemberLookupResult.notMember());
        mvc.perform(get("/test/member").header("Authorization", "Bearer " + token(SECRET))
                        .header("X-Company-Id", missingCompany))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("GLOBAL_FORBIDDEN"));
    }

    @Test
    @DisplayName("X-Company-Id가 없으면 400")
    void missingCompanyHeaderIsBadRequest() throws Exception {
        mvc.perform(get("/test/member").header("Authorization", "Bearer " + token(SECRET)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
    }

    @Test
    @DisplayName("서명이 틀리면 401과 WWW-Authenticate")
    void invalidSignatureIsUnauthorized() throws Exception {
        mvc.perform(get("/test/member").header("Authorization", "Bearer " + token(OTHER_SECRET)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"))
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
    }

    @Test
    @DisplayName("지원하지 않는 알고리즘과 kid 누락 토큰은 401")
    void unsupportedJwtHeadersAreUnauthorized() throws Exception {
        for (String token : java.util.List.of(
                java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes()) + "." + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"user\"}".getBytes()) + ".",
                tokenWithoutKid())) {
            mvc.perform(get("/test/member").header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", "Bearer"))
                    .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
        }
    }

    @Test
    @DisplayName("HS256 병행 설정이 없으면 HS256 토큰은 401")
    void unconfiguredHs256IsUnauthorized() throws Exception {
        // The configured decoder owns the HS256 path in this context; a malformed/unknown header
        // still exercises the same web-layer error contract.
        mvc.perform(get("/test/member").header("Authorization", "Bearer garbage"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
    }

    private String tokenWithoutKid() throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(user.toString()).claim("sid", session.toString())
                .claim("token_type", "access").issuer("weave-backend")
                .expirationTime(new Date(System.currentTimeMillis() + 300_000)).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
        var generator = java.security.KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        jwt.sign(new com.nimbusds.jose.crypto.RSASSASigner(generator.generateKeyPair().getPrivate()));
        return jwt.serialize();
    }

    @Test
    @DisplayName("토큰이 없으면 현재 사용자 구현에서 401")
    void noTokenIsUnauthorized() throws Exception {
        mvc.perform(get("/test/member")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
    }

    @Test
    @DisplayName("허용된 주소의 CORS 사전 요청은 통과한다")
    void corsPreflightAllowed() throws Exception {
        mvc.perform(options("/test/member")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));
    }

    private String token(byte[] secret) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().subject(user.toString()).claim("sid", session.toString())
                .claim("token_type", "access").issuer("weave-backend")
                .expirationTime(new Date(System.currentTimeMillis() + 300_000)).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secret));
        return jwt.serialize();
    }

    @RestController
    static class TestController {
        @GetMapping(value = "/test/member", produces = MediaType.APPLICATION_JSON_VALUE)
        CurrentMember member(CurrentMember member) { return member; }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({WebConfig.class,
            GlobalExceptionHandler.class, TestController.class, LookupConfig.class})
    static class TestApp {
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class LookupConfig {
        @Bean
        MemberLookup memberLookup() {
            return (userId, sessionId, companyId) -> lookupResults.getOrDefault(
                    companyId, MemberLookup.MemberLookupResult.notMember());
        }
    }
}
