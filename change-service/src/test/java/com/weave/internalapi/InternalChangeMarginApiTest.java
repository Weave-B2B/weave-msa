package com.weave.internalapi;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.agreement.controller.InternalAgreementController;
import com.weave.agreement.facade.AgreementFacade;
import com.weave.changerequest.controller.InternalChangeRequestController;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.changerequest.service.ReanalysisMarker;
import com.weave.common.ai.controller.InternalAiAnalysisController;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.ai.service.AiAnalysisService;
import com.weave.estimate.controller.InternalEstimateMarginController;
import com.weave.estimate.facade.EstimateFacade;
import com.weave.global.exception.GlobalExceptionHandler;
import com.weave.run.config.InternalServiceTokenInterceptor;
import com.weave.run.facade.OrchestrationFacade;
import com.weave.scope.controller.InternalDocumentJudgmentController;
import com.weave.scope.dto.DocumentJudgmentRef;
import com.weave.scope.facade.ScopeFacade;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class InternalChangeMarginApiTest {
    private static final String TOKEN = "test-token";
    private final UUID project = UUID.randomUUID(), request = UUID.randomUUID(), review = UUID.randomUUID();
    private final AgreementFacade agreements = mock(AgreementFacade.class);
    private final ChangeRequestFacade requests = mock(ChangeRequestFacade.class);
    private final EstimateFacade estimates = mock(EstimateFacade.class);
    private final AiAnalysisService aiService = mock(AiAnalysisService.class);
    private final AiAnalysisFacade ai = mock(AiAnalysisFacade.class);
    private final OrchestrationFacade orchestration = mock(OrchestrationFacade.class);
    private final ScopeFacade scope = mock(ScopeFacade.class);
    private MockMvc mvc;

    @BeforeEach void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(
                new InternalAgreementController(agreements),
                new InternalChangeRequestController(requests, mock(ReanalysisMarker.class), orchestration),
                new InternalEstimateMarginController(estimates),
                new InternalAiAnalysisController(aiService, ai),
                new InternalDocumentJudgmentController(scope))
                .addInterceptors(new InternalServiceTokenInterceptor(TOKEN))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test @DisplayName("확정 합의 금액을 반환하고 내부 토큰을 요구한다") void finalizedAmounts_returnsFields_andRequiresToken() throws Exception {
        when(agreements.listFinalizedAmounts(project)).thenReturn(List.of(new AgreementFacade.FinalizedAgreementAmount(
                UUID.randomUUID(), BigDecimal.TEN, "KRW", OffsetDateTime.now())));
        mvc.perform(get("/internal/v1/agreements/finalized-amounts").param("projectId", project.toString()).header("X-Internal-Token", TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].agreementId").exists()).andExpect(jsonPath("$[0].amount").value(10));
        noToken(get("/internal/v1/agreements/finalized-amounts").param("projectId", project.toString()));
    }

    @Test @DisplayName("확정 합의 항목 존재 여부를 반환하고 내부 토큰을 요구한다") void finalizedItems_returnsExists_andRequiresToken() throws Exception {
        when(agreements.hasFinalizedItems(any())).thenReturn(true);
        authorized(post("/internal/v1/agreements/finalized-items/exists").content("{\"ids\":[]}"))
                .andExpect(jsonPath("$.exists").value(true));
        noToken(post("/internal/v1/agreements/finalized-items/exists").content("{\"ids\":[]}"));
    }

    @Test @DisplayName("현재 검토 항목을 반환하고 내부 토큰을 요구한다") void currentReviewItems_returnsExpectedFields_andRequiresToken() throws Exception {
        when(requests.getCurrentReviewItems(request)).thenReturn(new com.weave.changerequest.dto.CurrentReviewItems(request, project, review, List.of()));
        authorized(get("/internal/v1/change-requests/{id}/current-review-items", request))
                .andExpect(jsonPath("$.changeRequestId").value(request.toString())).andExpect(jsonPath("$.reviewVersionId").value(review.toString()));
        noToken(get("/internal/v1/change-requests/{id}/current-review-items", request));
    }

    @Test @DisplayName("검토 상세 조회가 내부 토큰을 요구한다") void reviewDetail_requiresToken_andReturns200() throws Exception {
        when(requests.getReviewDetail(eq(project), eq(request), eq(review))).thenReturn(mock(com.weave.changerequest.dto.ReviewDetailResponse.class));
        authorized(get("/internal/v1/change-requests/{r}/review-versions/{v}", request, review).param("projectId", project.toString()));
        noToken(get("/internal/v1/change-requests/{r}/review-versions/{v}", request, review).param("projectId", project.toString()));
    }

    @Test @DisplayName("현재 견적 검토 여부를 반환하고 내부 토큰을 요구한다") void currentEstimateReview_returnsExists_andRequiresToken() throws Exception {
        when(estimates.isCurrentEstimateReview(request, review)).thenReturn(true);
        authorized(get("/internal/v1/estimates/review-versions/{v}/current", review).param("requestId", request.toString()))
                .andExpect(jsonPath("$.exists").value(true));
        noToken(get("/internal/v1/estimates/review-versions/{v}/current", review).param("requestId", request.toString()));
    }

    @Test @DisplayName("견적 요약에 행위자 헤더를 전달하고 내부 토큰을 요구한다") void estimateSummary_passesActorHeader_andRequiresToken() throws Exception {
        UUID actor = UUID.randomUUID();
        when(estimates.getEstimateSummary(review, actor)).thenReturn(mock(com.weave.estimate.dto.EstimateDtos.EstimateSummaryResponse.class));
        authorized(get("/internal/v1/estimates/review-versions/{v}/summary", review).header("X-Actor-Member-Id", actor))
                .andExpect(status().isOk());
        verify(estimates).getEstimateSummary(review, actor);
        noToken(get("/internal/v1/estimates/review-versions/{v}/summary", review).header("X-Actor-Member-Id", actor));
    }

    @Test @DisplayName("계산 최신성 여부를 반환하고 내부 토큰을 요구한다") void calculationCurrent_returnsExists_andRequiresToken() throws Exception {
        when(estimates.isCalculationCurrent(eq(review), any())).thenReturn(true);
        authorized(post("/internal/v1/estimates/review-versions/{v}/calculation-current", review).content("{}"))
                .andExpect(jsonPath("$.exists").value(true));
        noToken(post("/internal/v1/estimates/review-versions/{v}/calculation-current", review).content("{}"));
    }

    @Test @DisplayName("영향 분석 무효화 여부를 반환하고 내부 토큰을 요구한다") void impactInvalidated_returnsExists_andRequiresToken() throws Exception {
        when(orchestration.hasInvalidatedImpact(request)).thenReturn(true);
        authorized(get("/internal/v1/change-requests/{id}/impact-invalidated", request))
                .andExpect(jsonPath("$.exists").value(true));
        noToken(get("/internal/v1/change-requests/{id}/impact-invalidated", request));
    }

    @Test @DisplayName("문서 검토 분석 요청을 생성하고 내부 토큰을 요구한다") void documentReviewRequest_returnsAiJob_andRequiresToken() throws Exception {
        UUID analysis = UUID.randomUUID();
        when(ai.requestDocumentReview(any(), any(), any())).thenReturn(new AiJobView(analysis, "QUEUED"));
        authorized(post("/internal/v1/ai-analyses/document-reviews").content("{\"documentReviewId\":\"" + review + "\",\"requestedBy\":\"" + project + "\",\"input\":{}}"))
                .andExpect(jsonPath("$.aiAnalysisId").value(analysis.toString())).andExpect(jsonPath("$.status").value("QUEUED"));
        noToken(post("/internal/v1/ai-analyses/document-reviews").content("{}"));
    }

    @Test @DisplayName("문서 판정 참조 목록을 반환하고 내부 토큰을 요구한다") void documentRefs_returnsList_andRequiresToken() throws Exception {
        when(scope.getAiJudgmentRefs(any(), any())).thenReturn(List.of(mock(DocumentJudgmentRef.class)));
        authorized(post("/internal/v1/judgments/document-refs/query").content("{\"projectId\":\"" + project + "\",\"documentChunkIds\":[]}"))
                .andExpect(status().isOk());
        noToken(post("/internal/v1/judgments/document-refs/query").content("{}"));
    }

    private org.springframework.test.web.servlet.ResultActions authorized(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("X-Internal-Token", TOKEN).contentType(MediaType.APPLICATION_JSON));
    }
    private void noToken(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        mvc.perform(request.contentType(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
    }
}
