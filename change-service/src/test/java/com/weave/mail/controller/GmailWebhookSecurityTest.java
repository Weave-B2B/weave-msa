package com.weave.mail.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.weave.global.config.SharedSecurityAutoConfiguration;
import com.weave.mail.client.PubSubTokenVerifier;
import com.weave.mail.config.GmailProperties;
import com.weave.mail.config.GmailWebhookSecurityConfig;
import com.weave.mail.service.MailConnectionService;
import com.weave.mail.service.MailSyncService;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.Executor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@ImportAutoConfiguration(SharedSecurityAutoConfiguration.class)
@Import({GmailWebhookController.class, GmailWebhookSecurityConfig.class})
class GmailWebhookSecurityTest {
    private static final String FOREIGN_BEARER = "Bearer google-oidc-token";

    @DynamicPropertySource
    static void jwtSigningKey(DynamicPropertyRegistry registry) {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        registry.add("app.security.jwt.secret-base64", () -> Base64.getEncoder().encodeToString(key));
    }

    @Autowired MockMvc mockMvc;
    @MockitoBean PubSubTokenVerifier tokenVerifier;
    @MockitoBean MailConnectionService connections;
    @MockitoBean MailSyncService syncService;
    @MockitoBean GmailProperties properties;
    @MockitoBean(name = "mailTaskExecutor") Executor mailTaskExecutor;

    @BeforeEach
    void setUp() { when(properties.enabled()).thenReturn(true); }

    @Test
    @DisplayName("외부 Bearer는 앱 JWT 검증을 거치지 않고 컨트롤러에서 403")
    void webhookWithForeignBearerReachesControllerAndFails() throws Exception {
        when(tokenVerifier.verify(FOREIGN_BEARER)).thenReturn(false);
        mockMvc.perform(post(GmailWebhookSecurityConfig.WEBHOOK_PATH).header(HttpHeaders.AUTHORIZATION, FOREIGN_BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        verify(tokenVerifier).verify(FOREIGN_BEARER);
    }

    @Test
    @DisplayName("웹훅 토큰 검증 성공은 204")
    void webhookWithValidPubSubTokenReturns204() throws Exception {
        when(tokenVerifier.verify(FOREIGN_BEARER)).thenReturn(true);
        mockMvc.perform(post(GmailWebhookSecurityConfig.WEBHOOK_PATH).header(HttpHeaders.AUTHORIZATION, FOREIGN_BEARER)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNoContent());
    }

    @Test
    @DisplayName("다른 경로는 같은 Bearer를 앱 JWT로 검증해 401")
    void protectedApiStillRequiresAppJwt() throws Exception {
        mockMvc.perform(get("/api/v1/users/me").header(HttpHeaders.AUTHORIZATION, FOREIGN_BEARER))
                .andExpect(status().isUnauthorized());
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class TestApplication {}
}
