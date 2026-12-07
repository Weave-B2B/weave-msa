package com.weave.common.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.weave.common.repository.AuthSessionRepository;
import jakarta.servlet.Filter;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import org.mockito.Mockito;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * 만료·위조된 access token이 Authorization 헤더에 남아 있어도 공개 인증 API(재발급·로그아웃 등)는
 * 보안 필터에서 막히지 않아야 한다. 프론트엔드는 모든 요청에 헤더를 붙이므로, 막히면 access token이
 * 만료된 뒤 재발급이 401로 실패해 로그아웃된다.
 *
 * 실제 보안 설정(JwtSecurityConfiguration)을 그대로 띄우고, 서명은 맞지만 1시간 전에 만료된
 * access token을 보낸다.
 */
@SpringJUnitWebConfig(PublicAuthBearerTokenTest.TestConfig.class)
@TestPropertySource(properties = "app.security.jwt.secret-base64=" + PublicAuthBearerTokenTest.SECRET_BASE64)
class PublicAuthBearerTokenTest {
    static final String SECRET_BASE64 = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="; // 테스트 전용 32바이트
    private static final String INVALID_BEARER = "Bearer " + expiredAccessToken();

    @Autowired WebApplicationContext context;
    @Autowired Filter springSecurityFilterChain;
    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(springSecurityFilterChain).build();
    }

    @Test
    @DisplayName("유효하지 않은 Bearer 토큰이 붙어 있어도 토큰 재발급 요청은 컨트롤러까지 간다")
    void refreshIgnoresInvalidBearerToken() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh").header("Authorization", INVALID_BEARER))
                .andExpect(status().isOk())
                .andExpect(content().string("refresh"));
    }

    @Test
    @DisplayName("유효하지 않은 Bearer 토큰이 붙어 있어도 로그아웃·로그인 요청은 컨트롤러까지 간다")
    void otherPublicAuthEndpointsIgnoreInvalidBearerToken() throws Exception {
        mvc.perform(post("/api/v1/auth/logout").header("Authorization", INVALID_BEARER))
                .andExpect(status().isOk())
                .andExpect(content().string("logout"));
        mvc.perform(post("/api/v1/auth/login").header("Authorization", INVALID_BEARER))
                .andExpect(status().isOk())
                .andExpect(content().string("login"));
    }

    @Test
    @DisplayName("인증이 필요한 API는 유효하지 않은 Bearer 토큰을 계속 401로 거부한다")
    void protectedEndpointStillRejectsInvalidBearerToken() throws Exception {
        mvc.perform(get("/api/v1/users/me").header("Authorization", INVALID_BEARER))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void googleLinkRequiresAuthenticationAndDoesNotIgnoreInvalidBearer() throws Exception {
        mvc.perform(post("/api/v1/auth/google/link")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/auth/google/link")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/google/link").header("Authorization", INVALID_BEARER))
                .andExpect(status().isUnauthorized());
    }

    private static String expiredAccessToken() {
        try {
            Instant issuedAt = Instant.now().minusSeconds(7200);
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .issuer("weave-backend")
                    .subject(UUID.randomUUID().toString())
                    .claim("sid", UUID.randomUUID().toString())
                    .claim("token_type", "access")
                    .issueTime(Date.from(issuedAt))
                    .expirationTime(Date.from(issuedAt.plusSeconds(3600)))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(Base64.getDecoder().decode(SECRET_BASE64)));
            return jwt.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(JwtSecurityConfiguration.class)
    static class TestConfig {
        @Bean
        AuthSessionRepository authSessionRepository() {
            return Mockito.mock(AuthSessionRepository.class);
        }

        @Bean
        StubController stubController() {
            return new StubController();
        }
    }

    @RestController
    static class StubController {
        @PostMapping("/api/v1/auth/refresh")
        String refresh() {
            return "refresh";
        }

        @PostMapping("/api/v1/auth/logout")
        String logout() {
            return "logout";
        }

        @PostMapping("/api/v1/auth/login")
        String login() {
            return "login";
        }

        @GetMapping("/api/v1/users/me")
        String me() {
            return "me";
        }
    }
}
