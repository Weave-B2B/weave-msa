package com.weave.billing.internal;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.billing.dto.ProjectUnbilledSummary;
import com.weave.billing.facade.BillingFacade;
import com.weave.global.exception.GlobalExceptionHandler;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Nested;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class BillingInternalControllerTest {
    private final BillingFacade facade = mock(BillingFacade.class);
    private final UUID projectId = UUID.randomUUID();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new BillingInternalController(facade))
                .addInterceptors(new BillingInternalTokenInterceptor("token"))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    @DisplayName("정상 요청은 통화별 미청구 요약을 반환한다")
    void returnsUnbilledSummaries() throws Exception {
        when(facade.getProjectUnbilledSummaries(List.of(projectId)))
                .thenReturn(Map.of(projectId, List.of(new ProjectUnbilledSummary("KRW", new BigDecimal("1500000.00"), 2))));
        mvc.perform(post("/internal/v1/billing/projects/unbilled-summaries").header("X-Internal-Token", "token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(new ObjectMapper().writeValueAsString(Map.of("projectIds", List.of(projectId)))))
                .andExpect(status().isOk()).andExpect(jsonPath("$['" + projectId + "'][0].amount").value(1500000.00))
                .andExpect(jsonPath("$['" + projectId + "'][0].billableCount").value(2));
    }

    @Test
    @DisplayName("빈 프로젝트 목록은 빈 객체를 반환한다")
    void returnsEmptyObjectForEmptyProjectIds() throws Exception {
        when(facade.getProjectUnbilledSummaries(List.of())).thenReturn(Map.of());
        mvc.perform(post("/internal/v1/billing/projects/unbilled-summaries").header("X-Internal-Token", "token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"projectIds\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    @DisplayName("프로젝트 목록이 없으면 입력 오류를 반환한다")
    void rejectsMissingProjectIds() throws Exception {
        mvc.perform(post("/internal/v1/billing/projects/unbilled-summaries").header("X-Internal-Token", "token")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
    }

    @Test
    @DisplayName("토큰이 없거나 틀리면 인증 오류를 반환한다")
    void rejectsMissingOrWrongToken() throws Exception {
        mvc.perform(post("/internal/v1/billing/projects/unbilled-summaries").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
        mvc.perform(post("/internal/v1/billing/projects/unbilled-summaries").header("X-Internal-Token", "wrong")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
    }

    @Test
    @DisplayName("서버 토큰이 비어 있으면 빈 헤더도 거부한다")
    void rejectsEmptyConfiguredToken() throws Exception {
        MockMvc emptyTokenMvc = MockMvcBuilders.standaloneSetup(new BillingInternalController(facade))
                .addInterceptors(new BillingInternalTokenInterceptor(""))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        emptyTokenMvc.perform(post("/internal/v1/billing/projects/unbilled-summaries")
                        .header("X-Internal-Token", "").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
    }
}
