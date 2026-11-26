package com.weave.scope.controller;

import com.weave.global.auth.CompanyRole;
import com.weave.changeservice.ChangeServiceApplication;
import com.weave.global.auth.CurrentMember;
import com.weave.global.auth.CurrentMemberProvider;
import com.weave.scope.dto.AiScopeLabel;
import com.weave.scope.dto.ScopeAnalysisComparisonResponse;
import com.weave.scope.dto.ScopeAnalysisHistoryResponse;
import com.weave.scope.dto.ScopeAnalysisRequestResponse;
import com.weave.scope.dto.ScopeAnalysisResponse;
import com.weave.scope.service.ScopeAnalysisService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.oauth2.resource.servlet.OAuth2ResourceServerAutoConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(value = ScopeAnalysisController.class, excludeAutoConfiguration = {
        SecurityAutoConfiguration.class, OAuth2ResourceServerAutoConfiguration.class})
@ContextConfiguration(classes = ChangeServiceApplication.class)
class ScopeAnalysisControllerTest {

    private static final UUID PROJECT_ID = UUID.randomUUID();
    private static final UUID CHANGE_REQUEST_ID = UUID.randomUUID();
    private static final UUID ACTOR_ID = UUID.randomUUID();
    private static final String URL = "/api/v1/projects/{projectId}/change-requests/{changeRequestId}/scope-analysis";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ScopeAnalysisService scopeAnalysisService;

    // 요청자 (G CurrentMember). 401 테스트는 Optional.empty()로 바꾼다
    @MockitoBean
    private CurrentMemberProvider currentMemberProvider;

    @BeforeEach
    void setUpCurrentMember() {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.of(
                new CurrentMember(UUID.randomUUID(), UUID.randomUUID(), ACTOR_ID, CompanyRole.PM)));
    }

    @Test
    @DisplayName("분석 결과를 조회하면 200과 항목별 라벨·근거를 돌려준다")
    void findResultReturns200() throws Exception {
        UUID reviewVersionId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        when(scopeAnalysisService.findResult(PROJECT_ID, CHANGE_REQUEST_ID, null, ACTOR_ID)).thenReturn(new ScopeAnalysisResponse(
                CHANGE_REQUEST_ID, reviewVersionId, "COMPLETED",
                new ScopeAnalysisResponse.Analysis(analysisId, reviewVersionId, "COMPLETED", "READY_FOR_REVIEW", ACTOR_ID, now, now),
                List.of(new ScopeAnalysisResponse.Item(itemId, AiScopeLabel.OUT_OF_SCOPE, "이유", "strong", List.of(), List.of(), null,
                        List.of(new ScopeAnalysisResponse.Evidence(UUID.randomUUID(), "인용문", true, false, null))))));

        mockMvc.perform(get(URL, PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latestStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.analysis.aiAnalysisId").value(analysisId.toString()))
                .andExpect(jsonPath("$.analysis.resultStatus").value("READY_FOR_REVIEW"))
                .andExpect(jsonPath("$.items[0].requestItemId").value(itemId.toString()))
                .andExpect(jsonPath("$.items[0].label").value("OUT_OF_SCOPE"))
                .andExpect(jsonPath("$.items[0].evidences[0].quote").value("인용문"))
                .andExpect(jsonPath("$.items[0].evidences[0].excluded").value(false));
    }

    @Test
    @DisplayName("분석 ID를 지정하면 서비스에 그대로 넘긴다")
    void findResultWithAnalysisId() throws Exception {
        UUID analysisId = UUID.randomUUID();
        when(scopeAnalysisService.findResult(PROJECT_ID, CHANGE_REQUEST_ID, analysisId, ACTOR_ID))
                .thenReturn(new ScopeAnalysisResponse(CHANGE_REQUEST_ID, null, null, null, List.of()));

        mockMvc.perform(get(URL, PROJECT_ID, CHANGE_REQUEST_ID)
                        .param("aiAnalysisId", analysisId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysis").doesNotExist())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    @DisplayName("분석을 실행하면 202와 분석 ID를 돌려준다")
    void requestAnalysisReturns202() throws Exception {
        UUID analysisId = UUID.randomUUID();
        UUID reviewVersionId = UUID.randomUUID();
        when(scopeAnalysisService.requestAnalysis(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID))
                .thenReturn(new ScopeAnalysisRequestResponse(analysisId, reviewVersionId, "QUEUED"));

        mockMvc.perform(post(URL, PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.aiAnalysisId").value(analysisId.toString()))
                .andExpect(jsonPath("$.reviewVersionId").value(reviewVersionId.toString()))
                .andExpect(jsonPath("$.analysisStatus").value("QUEUED"));
    }

    @Test
    @DisplayName("행위자 없이 분석을 실행하면 401")
    void requestAnalysisWithoutActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(post(URL, PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isUnauthorized());

        verify(scopeAnalysisService, never()).requestAnalysis(any(), any(), any());
    }

    @Test
    @DisplayName("이력을 조회하면 200과 분석 목록을 돌려준다")
    void findHistoryReturns200() throws Exception {
        UUID analysisId = UUID.randomUUID();
        when(scopeAnalysisService.findHistory(PROJECT_ID, CHANGE_REQUEST_ID, ACTOR_ID)).thenReturn(new ScopeAnalysisHistoryResponse(
                CHANGE_REQUEST_ID, List.of(new ScopeAnalysisHistoryResponse.Analysis(analysisId, UUID.randomUUID(), 1, "COMPLETED",
                        ACTOR_ID, OffsetDateTime.now(ZoneOffset.UTC), OffsetDateTime.now(ZoneOffset.UTC)))));

        mockMvc.perform(get(URL + "/history", PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analyses[0].aiAnalysisId").value(analysisId.toString()))
                .andExpect(jsonPath("$.analyses[0].reviewVersionNo").value(1))
                .andExpect(jsonPath("$.analyses[0].analysisStatus").value("COMPLETED"));
    }

    @Test
    @DisplayName("행위자 없이 이력을 조회하면 401")
    void findHistoryWithoutActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(get(URL + "/history", PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isUnauthorized());

        verify(scopeAnalysisService, never()).findHistory(any(), any(), any());
    }

    @Test
    @DisplayName("비교를 조회하면 200과 항목별 변화를 돌려준다")
    void compareReturns200() throws Exception {
        UUID baseId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        when(scopeAnalysisService.compare(PROJECT_ID, CHANGE_REQUEST_ID, baseId, targetId, ACTOR_ID)).thenReturn(
                new ScopeAnalysisComparisonResponse(CHANGE_REQUEST_ID, null, null, List.of(new ScopeAnalysisComparisonResponse.Item(
                        key, ScopeAnalysisComparisonResponse.Change.ADDED, null,
                        new ScopeAnalysisComparisonResponse.Side(UUID.randomUUID(), AiScopeLabel.IN_SCOPE), List.of(), List.of()))));

        mockMvc.perform(get(URL + "/comparison", PROJECT_ID, CHANGE_REQUEST_ID)
                        .param("baseAnalysisId", baseId.toString())
                        .param("targetAnalysisId", targetId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].stableItemKey").value(key.toString()))
                .andExpect(jsonPath("$.items[0].change").value("ADDED"))
                .andExpect(jsonPath("$.items[0].target.label").value("IN_SCOPE"));
    }

    @Test
    @DisplayName("행위자 없이 비교를 조회하면 401")
    void compareWithoutActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(get(URL + "/comparison", PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isUnauthorized());

        verify(scopeAnalysisService, never()).compare(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("행위자 없이 조회하면 401")
    void findResultWithoutActorReturns401() throws Exception {
        when(currentMemberProvider.resolve(any())).thenReturn(Optional.empty());

        mockMvc.perform(get(URL, PROJECT_ID, CHANGE_REQUEST_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GLOBAL_UNAUTHORIZED"));

        verify(scopeAnalysisService, never()).findResult(any(), any(), any(), any());
    }

    @Test
    @DisplayName("분석 ID가 UUID 형식이 아니면 400")
    void invalidAnalysisIdReturns400() throws Exception {
        mockMvc.perform(get(URL, PROJECT_ID, CHANGE_REQUEST_ID)
                        .param("aiAnalysisId", "not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("GLOBAL_INVALID_INPUT"))
                .andExpect(jsonPath("$.message").value(startsWith("aiAnalysisId:")));

        verify(scopeAnalysisService, never()).findResult(any(), any(), any(), any());
    }
}
