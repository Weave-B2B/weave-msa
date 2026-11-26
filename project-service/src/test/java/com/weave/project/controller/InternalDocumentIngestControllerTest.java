package com.weave.project.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.project.dto.IngestResultRequest;
import com.weave.project.dto.ProcessingStatusResponse;
import com.weave.project.entity.enums.ProcessingStatus;
import com.weave.project.exception.ProjectErrorCode;
import com.weave.project.service.DocumentProcessingService;
import com.weave.project.internal.ProjectInternalTokenInterceptor;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

class InternalDocumentIngestControllerTest {

    private static final String TOKEN = "test-token";

    private final UUID versionId = UUID.randomUUID();
    private final String url = "/internal/v1/document-versions/" + versionId + "/ingest-result";
    private DocumentProcessingService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(DocumentProcessingService.class);
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new InternalDocumentIngestController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .addInterceptors(new ProjectInternalTokenInterceptor(TOKEN))
                .setValidator(validator)
                // Spring Boot 기본값처럼 모르는 필드는 무시한다 (AI가 싣는 manifest·embeddingProfileId 등)
                .setMessageConverters(new MappingJackson2HttpMessageConverter(new ObjectMapper().findAndRegisterModules()
                        .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)))
                .build();
    }

    @Test
    @DisplayName("서비스 토큰이 없으면 401이고 결과를 반영하지 않는다")
    void missingToken_401() throws Exception {
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"READY\"}"))
                .andExpect(status().isUnauthorized());
        verify(service, never()).applyIngestResult(any(), any());
    }

    @Test
    @DisplayName("READY 결과를 반영하고 처리 상태를 돌려준다 (모르는 AI 추가 필드는 무시)")
    void ready_ok() throws Exception {
        when(service.applyIngestResult(eq(versionId), any())).thenReturn(new ProcessingStatusResponse(
                versionId, ProcessingStatus.READY, null, null, null, null, "pdftotext-layout-v1", 12, null, null));
        String body = "{\"status\":\"READY\",\"requestId\":\"" + UUID.randomUUID() + "\","
                + "\"extractionVersion\":\"pdftotext-layout-v1\",\"sectionCount\":12,"
                + "\"embeddingProfileId\":\"titan-v2-1024\",\"manifest\":{\"bucket\":\"b\",\"key\":\"k\",\"sha256\":\"" + "a".repeat(64) + "\"}}";
        mvc.perform(post(url).header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.processingStatus").value("READY"))
                .andExpect(jsonPath("$.sectionCount").value(12));
        verify(service).applyIngestResult(eq(versionId), any(IngestResultRequest.class));
    }

    @Test
    @DisplayName("manifest sha256 형식이 틀리면 400")
    void badManifestSha_400() throws Exception {
        String body = "{\"status\":\"READY\",\"manifest\":{\"bucket\":\"b\",\"key\":\"k\",\"sha256\":\"s\"}}";
        mvc.perform(post(url).header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());
        verify(service, never()).applyIngestResult(any(), any());
    }

    @Test
    @DisplayName("status가 없으면 400")
    void missingStatus_400() throws Exception {
        mvc.perform(post(url).header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        verify(service, never()).applyIngestResult(any(), any());
    }

    @Test
    @DisplayName("없는 문서 버전이면 서비스 오류 코드를 그대로 돌려준다")
    void unknownVersion() throws Exception {
        when(service.applyIngestResult(eq(versionId), any()))
                .thenThrow(new BusinessException(ProjectErrorCode.DOCUMENT_VERSION_NOT_FOUND));
        mvc.perform(post(url).header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"READY\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_DOCUMENT_VERSION_NOT_FOUND"));
    }
}
