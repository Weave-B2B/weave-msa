package com.weave.common.ai.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.service.AiAnalysisService;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import com.weave.global.exception.GlobalExceptionHandler;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AiAnalysisControllerTest {

    private final UUID id = UUID.randomUUID();
    private final String base = "/api/v1/ai-analyses/" + id;
    private AiAnalysisService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(AiAnalysisService.class);
        mvc = MockMvcBuilders.standaloneSetup(new AiAnalysisController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()))
                .build();
    }

    @Test
    @DisplayName("G-17 분석 상태·결과를 그대로 돌려준다")
    void get_ok() throws Exception {
        when(service.get(id)).thenReturn(new AiAnalysisView(id, UUID.randomUUID(), "SCOPE", "COMPLETED",
                new ObjectMapper().readTree("{\"status\":\"READY_FOR_REVIEW\"}"),
                new ObjectMapper().readTree("{\"assessments\":[]}"), null, false,
                UUID.randomUUID(), OffsetDateTime.now(), OffsetDateTime.now()));

        mvc.perform(get(base))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiAnalysisId").value(id.toString()))
                .andExpect(jsonPath("$.analysisType").value("SCOPE"))
                .andExpect(jsonPath("$.analysisStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.errorCode").doesNotExist());
        verify(service).get(id);
    }

    @Test
    @DisplayName("없는 분석 ID는 공통 404 오류로 응답한다")
    void get_notFound() throws Exception {
        when(service.get(id)).thenThrow(new BusinessException(GlobalErrorCode.NOT_FOUND, "AI 분석을 찾을 수 없습니다."));

        mvc.perform(get(base))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").exists());
    }
}
