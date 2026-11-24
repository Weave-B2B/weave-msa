package com.weave.estimate.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weave.changerequest.dto.CurrentReviewItems;
import com.weave.changerequest.dto.ReviewContext;
import com.weave.changerequest.dto.ReviewItemsResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.estimate.integration.EstimateAuthorizationGateway;
import com.weave.global.exception.BusinessException;
import com.weave.estimate.integration.EstimateProjectGateway.RateCardSnapshot;
import com.weave.estimate.integration.EstimateProjectGateway;
import com.weave.scope.dto.ConfirmedJudgmentView;
import com.weave.scope.dto.ScopeStatus;
import com.weave.scope.facade.ScopeFacade;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ImpactAnalysisServiceTest {

    private final EstimateAuthorizationGateway authorizationGateway = mock(EstimateAuthorizationGateway.class);
    private final ChangeRequestFacade changeRequestFacade = mock(ChangeRequestFacade.class);
    private final AiAnalysisFacade aiAnalysisFacade = mock(AiAnalysisFacade.class);
    private final EstimateProjectGateway projectFacade = mock(EstimateProjectGateway.class);
    private final ScopeFacade scopeFacade = mock(ScopeFacade.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ImpactAnalysisService service = new ImpactAnalysisService(
            authorizationGateway, changeRequestFacade, aiAnalysisFacade, projectFacade, scopeFacade, objectMapper);

    private final UUID projectId = UUID.randomUUID();
    private final UUID crId = UUID.randomUUID();
    private final UUID reviewId = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final UUID itemA = UUID.randomUUID();
    private final UUID itemB = UUID.randomUUID();
    private final UUID rateCardId = UUID.randomUUID();

    @BeforeEach
    void setUp() throws Exception {
        when(changeRequestFacade.getCurrentReviewItems(crId)).thenReturn(new CurrentReviewItems(crId, projectId, reviewId, List.of(itemA, itemB)));
        when(changeRequestFacade.getReviewContext(reviewId)).thenReturn(new ReviewContext(reviewId, projectId, UUID.randomUUID(), null, crId, 1, false));
        when(changeRequestFacade.getReviewItems(reviewId)).thenReturn(new ReviewItemsResponse(reviewId, crId, projectId, null, List.of(), List.of(
                new ReviewItemsResponse.Item(itemA, UUID.randomUUID(), "리뷰 기능", "function", null, null, null, "AI"),
                new ReviewItemsResponse.Item(itemB, UUID.randomUUID(), "필터 수정", "function", null, null, null, "AI"))));
        JsonNode a2Input = objectMapper.readTree("{\"items\":[{\"item_id\":\"" + itemA + "\"},{\"item_id\":\"" + itemB + "\"}],\"constraints\":[],\"answers\":[]}");
        JsonNode a2Result = objectMapper.readTree("{\"context\":{\"case_id\":\"" + crId + "\"},\"meta\":{\"result_id\":\"A2-1\"},\"status\":\"READY_FOR_REVIEW\",\"assessments\":["
                + "{\"item_id\":\"" + itemA + "\",\"label\":\"out_of_scope\"},{\"item_id\":\"" + itemB + "\",\"label\":\"out_of_scope\"}]}");
        AiAnalysisView scope = new AiAnalysisView(UUID.randomUUID(), reviewId, "SCOPE", "COMPLETED", a2Input, a2Result, null, false, actor, OffsetDateTime.now(), OffsetDateTime.now());
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewId), "SCOPE")).thenReturn(Map.of(reviewId, new LatestAnalysisView(reviewId, "COMPLETED", scope)));
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewId), "IMPACT")).thenReturn(Map.of());
        when(projectFacade.findCurrentRateCard(projectId)).thenReturn(Optional.of(new RateCardSnapshot(rateCardId, null, List.of())));
        when(aiAnalysisFacade.requestImpactAnalysis(eq(reviewId), eq(actor), any())).thenReturn(new AiJobView(UUID.randomUUID(), "QUEUED"));
    }

    @Test
    @DisplayName("PM 판단을 AI 판정보다 우선하고, 범위 밖 항목만 산정 대상으로 넣는다")
    void buildsAgent3Input() {
        when(scopeFacade.getConfirmedJudgments(reviewId)).thenReturn(List.of(
                new ConfirmedJudgmentView(itemB, UUID.randomUUID(), UUID.randomUUID(), ScopeStatus.IN_SCOPE, "기존 계약 포함", null, OffsetDateTime.now())));

        service.request(projectId, crId, actor);

        ArgumentCaptor<JsonNode> captor = ArgumentCaptor.forClass(JsonNode.class);
        verify(aiAnalysisFacade).requestImpactAnalysis(eq(reviewId), eq(actor), captor.capture());
        JsonNode input = captor.getValue();
        assertThat(input.path("rate_card_id").asText()).isEqualTo(rateCardId.toString());
        assertThat(input.path("a2_result").path("meta").path("result_id").asText()).isEqualTo("A2-1");
        JsonNode reviews = input.path("pm_review").path("items");
        assertThat(reviews.get(0).path("pm_label").asText()).isEqualTo("out_of_scope");
        assertThat(reviews.get(0).path("estimate").asBoolean()).isTrue();
        assertThat(reviews.get(1).path("pm_label").asText()).isEqualTo("in_scope");
        assertThat(reviews.get(1).path("estimate").asBoolean()).isFalse();
        assertThat(reviews.get(1).path("reason").asText()).isEqualTo("기존 계약 포함");
    }

    @Test
    void deniedAnalysisDoesNotReachBusinessDataOrAi() {
        var denied = new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN);
        org.mockito.Mockito.doThrow(denied).when(authorizationGateway)
                .assertCanAnalyzeChangeRequest(actor, projectId);

        assertThatThrownBy(() -> service.request(projectId, crId, actor)).isSameAs(denied);
        org.mockito.Mockito.verifyNoInteractions(changeRequestFacade, projectFacade, aiAnalysisFacade, scopeFacade);
    }

    @Test
    void deniedReadDoesNotExposeAnalysisHistory() {
        var denied = new BusinessException(com.weave.global.exception.GlobalErrorCode.FORBIDDEN);
        org.mockito.Mockito.doThrow(denied).when(authorizationGateway)
                .assertCanReadChangeRequest(actor, projectId);

        assertThatThrownBy(() -> service.findStatus(projectId, crId, actor)).isSameAs(denied);
        org.mockito.Mockito.verifyNoInteractions(changeRequestFacade, projectFacade, aiAnalysisFacade, scopeFacade);
    }

    @Test
    @DisplayName("범위 분석 뒤 항목이 바뀌었으면 산정을 막는다")
    void rejectsStaleScopeAnalysis() {
        when(changeRequestFacade.getReviewItems(reviewId)).thenReturn(new ReviewItemsResponse(reviewId, crId, projectId, null, List.of(), List.of(
                new ReviewItemsResponse.Item(itemA, UUID.randomUUID(), "리뷰 기능", "function", null, null, null, "AI"),
                new ReviewItemsResponse.Item(UUID.randomUUID(), UUID.randomUUID(), "새 항목", "function", null, null, null, "HUMAN"))));

        assertThatThrownBy(() -> service.request(projectId, crId, actor)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("범위 분석을 다시");
        verify(aiAnalysisFacade, never()).requestImpactAnalysis(any(), any(), any());
    }

    @Test
    @DisplayName("현재 단가표가 없으면 산정을 막는다")
    void requiresRateCard() {
        when(projectFacade.findCurrentRateCard(projectId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.request(projectId, crId, actor)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("단가표");
    }

    @Test
    @DisplayName("범위 분석이 NEEDS_INPUT 상태이면 산정을 막는다")
    void rejectsWhenScopeNeedsInput() throws Exception {
        JsonNode a2Input = objectMapper.readTree("{\"items\":[{\"item_id\":\"" + itemA + "\"}],\"constraints\":[],\"answers\":[]}");
        JsonNode a2Result = objectMapper.readTree("{\"context\":{\"case_id\":\"" + crId + "\"},\"meta\":{\"result_id\":\"A2-1\"},\"status\":\"NEEDS_INPUT\",\"assessments\":[]}");
        AiAnalysisView scope = new AiAnalysisView(UUID.randomUUID(), reviewId, "SCOPE", "COMPLETED", a2Input, a2Result, null, false, actor, OffsetDateTime.now(), OffsetDateTime.now());
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewId), "SCOPE")).thenReturn(Map.of(reviewId, new LatestAnalysisView(reviewId, "COMPLETED", scope)));

        assertThatThrownBy(() -> service.request(projectId, crId, actor)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("NEEDS_INPUT");
        verify(aiAnalysisFacade, never()).requestImpactAnalysis(any(), any(), any());
    }

    @Test
    @DisplayName("범위 분석에 열린 blocking 질문이 있으면 산정을 막는다")
    void rejectsWhenScopeHasOpenBlockingQuestion() throws Exception {
        JsonNode a2Input = objectMapper.readTree("{\"items\":[{\"item_id\":\"" + itemA + "\"}],\"constraints\":[],\"answers\":[]}");
        JsonNode a2Result = objectMapper.readTree("{\"context\":{\"case_id\":\"" + crId + "\"},\"meta\":{\"result_id\":\"A2-1\"},\"status\":\"READY_FOR_REVIEW\",\"questions\":[{\"blocking\":true,\"status\":\"open\"}],\"assessments\":[]}");
        AiAnalysisView scope = new AiAnalysisView(UUID.randomUUID(), reviewId, "SCOPE", "COMPLETED", a2Input, a2Result, null, false, actor, OffsetDateTime.now(), OffsetDateTime.now());
        when(aiAnalysisFacade.getLatestAnalyses(List.of(reviewId), "SCOPE")).thenReturn(Map.of(reviewId, new LatestAnalysisView(reviewId, "COMPLETED", scope)));

        assertThatThrownBy(() -> service.request(projectId, crId, actor)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("blocking");
        verify(aiAnalysisFacade, never()).requestImpactAnalysis(any(), any(), any());
    }

    @Test
    void exposesCandidateApplicationStatusAndSupportsOlderResults() throws Exception {
        UUID analysisId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        when(aiAnalysisFacade.getAnalysisHistory(List.of(reviewId), "IMPACT")).thenReturn(List.of(
                new com.weave.common.ai.dto.AiAnalysisSummary(analysisId, reviewId, "IMPACT", "COMPLETED", actor, now, now)));
        for (String application : List.of("APPLIED", "PRESERVED_PM_EDIT", "PRESERVED_CONFIRMED")) {
            JsonNode output = objectMapper.readTree("{\"status\":\"IMPACT_DRAFT_READY\",\"estimate_application\":{\"status\":\"" + application + "\"}}");
            when(aiAnalysisFacade.getAnalysis(analysisId)).thenReturn(new AiAnalysisView(analysisId, reviewId,
                    "IMPACT", "COMPLETED", null, output, null, false, actor, now, now));
            assertThat(service.findStatus(projectId, crId, actor).estimateApplicationStatus().name()).isEqualTo(application);
        }
        when(aiAnalysisFacade.getAnalysis(analysisId)).thenReturn(new AiAnalysisView(analysisId, reviewId,
                "IMPACT", "COMPLETED", null, objectMapper.readTree("{\"status\":\"NOT_REQUIRED\"}"), null, false, actor, now, now));
        assertThat(service.findStatus(projectId, crId, actor).estimateApplicationStatus()).isNull();
    }
}
