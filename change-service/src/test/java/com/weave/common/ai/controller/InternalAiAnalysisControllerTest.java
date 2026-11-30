package com.weave.common.ai.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.ai.service.AiAnalysisService;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.run.config.InternalServiceTokenInterceptor;
import com.weave.scope.exception.ScopeErrorCode;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

class InternalAiAnalysisControllerTest {

    private static final String TOKEN = "test-token";

    private final UUID id = UUID.randomUUID();
    private final String base = "/internal/v1/ai-analyses/" + id;
    private AiAnalysisService service;
    private AiAnalysisFacade facade;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(AiAnalysisService.class);
        facade = mock(AiAnalysisFacade.class);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new InternalAiAnalysisController(service, facade))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setValidator(validator)
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()))
                .build();
    }

    @Test
    @DisplayName("서비스 토큰이 없으면 401이고 결과를 반영하지 않는다")
    void missingToken_401() throws Exception {
        mvc.perform(post(base + "/complete").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        verify(service, never()).complete(any(), any());
    }

    @Test
    @DisplayName("complete는 AI 출력 JSON을 그대로 넘기고 204")
    void complete_204() throws Exception {
        mvc.perform(post(base + "/complete").header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"READY_FOR_REVIEW\",\"assessments\":[]}"))
                .andExpect(status().isNoContent());
        ArgumentCaptor<JsonNode> output = ArgumentCaptor.forClass(JsonNode.class);
        verify(service).complete(eq(id), output.capture());
        org.assertj.core.api.Assertions.assertThat(output.getValue().path("status").asText()).isEqualTo("READY_FOR_REVIEW");
    }

    @Test
    @DisplayName("결과 검증 실패는 서비스 오류 코드를 그대로 돌려준다 (AI는 재시도하지 않음)")
    void complete_invalid() throws Exception {
        doThrow(new BusinessException(ScopeErrorCode.ANALYSIS_RESULT_INVALID)).when(service).complete(eq(id), any());
        mvc.perform(post(base + "/complete").header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().is4xxClientError())
                .andExpect(jsonPath("$.code").exists());
    }

    @Test
    @DisplayName("fail은 오류 코드·재시도 여부를 넘기고 204, 필드가 없으면 400")
    void fail() throws Exception {
        mvc.perform(post(base + "/fail").header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"errorCode\":\"MODEL_TIMEOUT\",\"retryable\":true}"))
                .andExpect(status().isNoContent());
        verify(service).fail(id, "MODEL_TIMEOUT", true);

        mvc.perform(post(base + "/fail").header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"errorCode\":\"\"}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).fail(eq(id), eq(""), anyBoolean());
        verify(service, never()).fail(any(), anyString(), eq(false));
    }
}
