package com.weave.common.ai.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.service.AiAnalysisQueryService;
import com.weave.global.auth.CompanyRole;
import com.weave.global.auth.CurrentMember;
import com.weave.common.ai.exception.AiAnalysisErrorCode;
import com.weave.global.exception.GlobalExceptionHandler;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;

/** G-17: 인증 사용자의 프로젝트 권한이 있을 때만 분석을 노출한다. */
class AiAnalysisControllerTest {

    private final UUID id = UUID.randomUUID();
    private final String base = "/api/v1/ai-analyses/" + id;
    private final UUID companyMemberId = UUID.randomUUID();
    private boolean authenticated;
    private AiAnalysisQueryService queryService;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        authenticated = true;
        queryService = mock(AiAnalysisQueryService.class);
        mvc = MockMvcBuilders.standaloneSetup(new AiAnalysisController(queryService))
                .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                    public boolean supportsParameter(org.springframework.core.MethodParameter parameter) { return parameter.getParameterType() == CurrentMember.class; }
                    public Object resolveArgument(org.springframework.core.MethodParameter parameter, org.springframework.web.method.support.ModelAndViewContainer container,
                            org.springframework.web.context.request.NativeWebRequest webRequest, org.springframework.web.bind.support.WebDataBinderFactory binderFactory) {
                        if (!authenticated) throw new com.weave.global.exception.BusinessException(com.weave.global.exception.GlobalErrorCode.UNAUTHORIZED);
                        return new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), companyMemberId, CompanyRole.MEMBER);
                    }
                })
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(
                        new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()))
                .build();
    }

    @Test
    @DisplayName("인증 사용자가 없으면 401이고 분석을 조회하지 않는다")
    void get_unauthenticated() throws Exception {
        authenticated = false;
        mvc.perform(get(base))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));
        verify(queryService, never()).getAnalysisForCompanyMember(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("G-17 권한이 확인된 분석 상태·결과를 돌려준다")
    void get_ok() throws Exception {
        when(queryService.getAnalysisForCompanyMember(id, companyMemberId))
                .thenReturn(new AiAnalysisView(id, UUID.randomUUID(), "SCOPE", "COMPLETED",
                        new ObjectMapper().readTree("{\"status\":\"READY_FOR_REVIEW\"}"),
                        new ObjectMapper().readTree("{\"assessments\":[]}"), null, false,
                        UUID.randomUUID(), OffsetDateTime.now(), OffsetDateTime.now()));

        mvc.perform(get(base))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiAnalysisId").value(id.toString()))
                .andExpect(jsonPath("$.analysisType").value("SCOPE"))
                .andExpect(jsonPath("$.analysisStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.errorCode").doesNotExist());
        verify(queryService).getAnalysisForCompanyMember(id, companyMemberId);
    }

    @Test
    @DisplayName("없거나 권한 없는 분석은 공통 404 오류로 응답한다")
    void get_notFound() throws Exception {
        when(queryService.getAnalysisForCompanyMember(id, companyMemberId))
                .thenThrow(new com.weave.global.exception.BusinessException(com.weave.global.exception.GlobalErrorCode.NOT_FOUND, "AI 분석을 찾을 수 없습니다."));

        mvc.perform(get(base))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GLOBAL_NOT_FOUND"));
    }

    @Test
    @DisplayName("G-12 재시도는 QUEUED 작업을 돌려준다")
    void retry_ok() throws Exception {
        when(queryService.retryAnalysis(id, companyMemberId)).thenReturn(new AiJobView(id, "QUEUED"));

        mvc.perform(post(base + "/retry"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiAnalysisId").value(id.toString()))
                .andExpect(jsonPath("$.status").value("QUEUED"));
        verify(queryService).retryAnalysis(id, companyMemberId);
    }

    @Test
    @DisplayName("G-12 재시도 불가는 409 COMMON_AI_ANALYSIS_NOT_RETRYABLE")
    void retry_conflict() throws Exception {
        when(queryService.retryAnalysis(id, companyMemberId))
                .thenThrow(new com.weave.global.exception.BusinessException(AiAnalysisErrorCode.AI_ANALYSIS_NOT_RETRYABLE));

        mvc.perform(post(base + "/retry"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMMON_AI_ANALYSIS_NOT_RETRYABLE"));
    }
}
