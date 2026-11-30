package com.weave.scope.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.changerequest.dto.ChangeRequestSourceContext;
import com.weave.changerequest.dto.ReviewDetailResponse;
import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.dto.AiAnalysisSummary;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.analysis.ScopeAnalysisInputBuilder;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScopeReanalysisCompletionServiceTest {
    @Mock ChangeRequestFacade requests;
    @Mock ScopeProjectGateway projects;
    @Mock AiAnalysisFacade facade;
    @Mock ObjectProvider<AiAnalysisFacade> analyses;
    @Mock ScopeAnalysisInputBuilder inputs;
    @InjectMocks ScopeReanalysisCompletionService service;
    final UUID analysisId=UUID.randomUUID(), reviewId=UUID.randomUUID(), projectId=UUID.randomUUID(), requestId=UUID.randomUUID(), baselineId=UUID.randomUUID(), sourceId=UUID.randomUUID();
    final ObjectNode snapshot = new ObjectMapper().createObjectNode().put("message", "일정 CSV 요청");
    ReviewDetailResponse detail;

    @BeforeEach
    void setUp() {
        when(analyses.getObject()).thenReturn(facade);
        var history = mock(AiAnalysisSummary.class);
        when(history.aiAnalysisId()).thenReturn(analysisId);
        when(facade.getAnalysisHistory(List.of(reviewId), "SCOPE")).thenReturn(List.of(history));
        var analysis=mock(AiAnalysisView.class);
        when(analysis.reviewVersionId()).thenReturn(reviewId);
        when(analysis.inputSnapshot()).thenReturn(snapshot);
        when(facade.getAnalysis(analysisId)).thenReturn(analysis);
        detail=mock(ReviewDetailResponse.class);
        when(detail.projectId()).thenReturn(projectId);
        when(detail.changeRequestId()).thenReturn(requestId);
        when(detail.baselineId()).thenReturn(baselineId);
        when(detail.itemRevision()).thenReturn(3L);
        when(detail.questionRevision()).thenReturn(2L);
        when(requests.lockCurrentReviewForAnalysis(reviewId)).thenReturn(detail);
        when(projects.getCurrentBaselineId(projectId)).thenReturn(baselineId);
        when(projects.getBaselineSummary(baselineId)).thenReturn(new ScopeProjectGateway.BaselineSummary(baselineId, LocalDate.of(2026,11,23)));
        when(inputs.build(eq(projectId),eq(requestId),eq(baselineId),any(),any(),any())).thenReturn(snapshot.deepCopy());
        when(requests.getLatestSourceContext(requestId)).thenReturn(new ChangeRequestSourceContext(requestId, projectId, "요청", sourceId, "일정 CSV 요청", null));
        when(requests.completeReanalysis(reviewId,3,2,sourceId)).thenReturn(true);
    }

    @Test
    void completesOnlyLatestAnalysisWithIdenticalCurrentInput() {
        assertThat(service.complete(analysisId,reviewId)).isTrue();
        verify(requests).completeReanalysis(reviewId,3,2,sourceId);
    }

    @Test
    void doesNotClearWhenSourceItemsOrAnswersHaveChanged() {
        when(inputs.build(any(),any(),any(),any(),any(),any())).thenReturn(snapshot.deepCopy().put("message", "새 요청 또는 답변"));
        assertThat(service.complete(analysisId,reviewId)).isFalse();
        verify(requests,never()).completeReanalysis(any(),anyLong(),anyLong(),any());
    }

    @Test
    void doesNotClearForOlderResultWhileNewerAnalysisExists() {
        var latest=mock(AiAnalysisSummary.class);
        when(latest.aiAnalysisId()).thenReturn(UUID.randomUUID());
        when(facade.getAnalysisHistory(List.of(reviewId),"SCOPE")).thenReturn(List.of(latest));
        assertThat(service.complete(analysisId,reviewId)).isFalse();
        verifyNoInteractions(requests);
    }

    @Test
    void doesNotClearAfterContractBaselineChanged() {
        when(projects.getCurrentBaselineId(projectId)).thenReturn(UUID.randomUUID());
        assertThat(service.complete(analysisId,reviewId)).isFalse();
        verify(requests,never()).completeReanalysis(any(),anyLong(),anyLong(),any());
    }

    @Test
    void doesNotClearPreviousOrFrozenReview() {
        when(requests.lockCurrentReviewForAnalysis(reviewId)).thenReturn(null);
        assertThat(service.complete(analysisId,reviewId)).isFalse();
        verify(requests,never()).completeReanalysis(any(),anyLong(),anyLong(),any());
    }
}
