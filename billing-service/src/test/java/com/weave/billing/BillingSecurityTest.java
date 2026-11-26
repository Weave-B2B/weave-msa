package com.weave.billing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.weave.billing.controller.BillingController;
import com.weave.billing.service.BillingService;
import com.weave.global.auth.DevHeaderCurrentMemberProvider;
import com.weave.global.config.SharedSecurityAutoConfiguration;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(BillingController.class)
@ActiveProfiles("local")
@ImportAutoConfiguration(SharedSecurityAutoConfiguration.class)
@Import(DevHeaderCurrentMemberProvider.class)
class BillingSecurityTest {
    @Autowired MockMvc mvc;

    /** 테스트마다 새로 만드는 JWT 서명 키 (코드에 비밀값을 적지 않는다) */
    @DynamicPropertySource
    static void jwtSecret(DynamicPropertyRegistry registry) {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        registry.add("app.security.jwt.secret-base64", () -> Base64.getEncoder().encodeToString(key));
    }
    @MockitoBean BillingService service;

    @Test
    @DisplayName("local에서 개발용 헤더는 통과한다")
    void devHeadersPassOnLocal() throws Exception {
        mvc.perform(get("/api/v1/billing/agreement-items/{id}/execution-eligibility", UUID.randomUUID())
                        .header("X-Dev-Company-Id", UUID.randomUUID())
                        .header("X-Dev-Member-Id", UUID.randomUUID())
                        .header("X-Dev-Member-Role", "MEMBER"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("개발용 헤더가 없으면 401")
    void noHeadersIsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/billing/agreement-items/{id}/execution-eligibility", UUID.randomUUID()))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
    }

    @Test
    @DisplayName("잘못된 Bearer 토큰은 401")
    void invalidBearerIsUnauthorized() throws Exception {
        mvc.perform(get("/api/v1/billing/agreement-items/{id}/execution-eligibility", UUID.randomUUID())
                        .header("Authorization", "Bearer garbage"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
    }
}
