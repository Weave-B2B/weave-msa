package com.weave.project.internal;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.project.controller.InternalDocumentReviewResultController;
import com.weave.project.dto.DocumentReviewDtos.InternalReviewSource;
import com.weave.project.service.DocumentReviewResultHandler;
import com.weave.project.service.DocumentReviewService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DocumentReviewInternalControllerTest {
    private final String token = UUID.randomUUID().toString();
    private final UUID reviewId = UUID.randomUUID();
    private MockMvc sourceMvc;
    private MockMvc resultMvc;
    private DocumentReviewService service;
    private DocumentReviewResultHandler handler;

    @BeforeEach void setUp() {
        service = mock(DocumentReviewService.class); handler = mock(DocumentReviewResultHandler.class);
        sourceMvc = MockMvcBuilders.standaloneSetup(new com.weave.project.controller.InternalDocumentReviewController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).addInterceptors(new ProjectInternalTokenInterceptor(token)).build();
        resultMvc = MockMvcBuilders.standaloneSetup(new InternalDocumentReviewResultController(handler))
                .setControllerAdvice(new GlobalExceptionHandler()).addInterceptors(new ProjectInternalTokenInterceptor(token)).build();
    }

    @Test @DisplayName("AI 원문 조회는 인증된 내부 요청에 응답한다")
    void returnsSourceForAuthorizedRequest() throws Exception {
        when(service.source(reviewId)).thenReturn(new InternalReviewSource(reviewId, UUID.randomUUID(), null, List.of(), List.of(), List.of()));
        sourceMvc.perform(get("/internal/v1/document-reviews/{id}/source", reviewId).header("X-Internal-Token", token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.documentReviewId").value(reviewId.toString()));
    }

    @Test @DisplayName("문서 검토 결과를 전달한다")
    void acceptsCompletedResult() throws Exception {
        resultMvc.perform(post("/internal/v1/document-reviews/{id}/ai-result", reviewId)
                        .header("X-Internal-Token", token).contentType("application/json")
                        .content("{\"aiAnalysisId\":\"00000000-0000-0000-0000-000000000001\",\"output\":{\"findings\":[]}}"))
                .andExpect(status().isNoContent());
        verify(handler).onCompleted(any(), eq(reviewId), any());
    }

    @Test @DisplayName("결과 형식 오류는 400으로 전달한다")
    void returnsBadRequestForInvalidResult() throws Exception {
        doThrow(new BusinessException(com.weave.global.exception.GlobalErrorCode.INVALID_INPUT, "findings 배열이 없습니다."))
                .when(handler).onCompleted(any(), eq(reviewId), any());
        resultMvc.perform(post("/internal/v1/document-reviews/{id}/ai-result", reviewId)
                        .header("X-Internal-Token", token).contentType("application/json")
                        .content("{\"aiAnalysisId\":\"00000000-0000-0000-0000-000000000001\",\"output\":{}}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"));
    }

    @Test @DisplayName("내부 문서 검토 API는 토큰이 없으면 401이다")
    void rejectsMissingToken() throws Exception {
        sourceMvc.perform(get("/internal/v1/document-reviews/{id}/source", reviewId)).andExpect(status().isUnauthorized());
        resultMvc.perform(post("/internal/v1/document-reviews/ai-failures").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
