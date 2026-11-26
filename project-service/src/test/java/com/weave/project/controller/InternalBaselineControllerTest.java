package com.weave.project.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.project.dto.InternalBaselineChunksResponse;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.service.InternalBaselineQueryService;
import com.weave.project.internal.ProjectInternalTokenInterceptor;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class InternalBaselineControllerTest {

    private static final String TOKEN = "test-token";

    private final UUID baselineId = UUID.randomUUID();
    private final String url = "/internal/v1/baselines/" + baselineId + "/chunks";
    private InternalBaselineQueryService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(InternalBaselineQueryService.class);
        mvc = MockMvcBuilders.standaloneSetup(new InternalBaselineController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new ProjectInternalTokenInterceptor(TOKEN))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()))
                .build();
    }

    @Test
    @DisplayName("서비스 토큰이 없으면 401")
    void missingToken_401() throws Exception {
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("기준선 문서와 AI 청크 원문·위치를 돌려준다")
    void ok() throws Exception {
        UUID dv = UUID.randomUUID();
        UUID chunk = UUID.randomUUID();
        when(service.getChunks(baselineId)).thenReturn(new InternalBaselineChunksResponse(baselineId, UUID.randomUUID(),
                1, "ACTIVE", LocalDate.of(2026, 9, 1), baselineId,
                List.of(new InternalBaselineChunksResponse.Document(dv, UUID.randomUUID(), "SOW-001", "SOW", "과업지시서",
                        1, "APPROVED", LocalDate.of(2026, 9, 1), "BASELINE", "READY", "pdftotext-layout-v1")),
                List.of(new InternalBaselineChunksResponse.Chunk(chunk, dv, "SOW-01", "01. 범위", "회원가입 포함",
                        1, 1, 3, 4, 10, 30, "pdftotext-layout-v1"))));
        mvc.perform(get(url).header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentBaselineId").value(baselineId.toString()))
                .andExpect(jsonPath("$.documents[0].documentType").value("SOW"))
                .andExpect(jsonPath("$.chunks[0].documentChunkId").value(chunk.toString()))
                .andExpect(jsonPath("$.chunks[0].sectionId").value("SOW-01"))
                .andExpect(jsonPath("$.chunks[0].chunkText").value("회원가입 포함"));
    }

    @Test
    @DisplayName("없는 기준선이면 오류 코드를 그대로 돌려준다")
    void unknownBaseline() throws Exception {
        when(service.getChunks(baselineId)).thenThrow(new BusinessException(ProjectErrorCode.BASELINE_NOT_FOUND));
        mvc.perform(get(url).header("X-Internal-Token", TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_BASELINE_NOT_FOUND"));
    }
}
