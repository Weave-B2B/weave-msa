package com.weave.scope.service;

import com.weave.changerequest.facade.ChangeRequestFacade;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.scope.integration.ScopeProjectGateway;
import com.weave.scope.analysis.ScopeAnalysisInputBuilder;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 재분석 필요 플래그를 성공 여부만 보고 해제하지 않고, 현재 입력과 원본을 대조한다. */
@Service
@RequiredArgsConstructor
public class ScopeReanalysisCompletionService {
    private final ChangeRequestFacade requests;
    private final ScopeProjectGateway projects;
    private final org.springframework.beans.factory.ObjectProvider<AiAnalysisFacade> analyses;
    private final ScopeAnalysisInputBuilder inputs;

    @Transactional
    public boolean complete(UUID analysisId, UUID reviewId) {
        var facade = analyses.getObject();
        var history = facade.getAnalysisHistory(List.of(reviewId), "SCOPE");
        if (history.isEmpty() || !analysisId.equals(history.getFirst().aiAnalysisId())) return false;
        var analysis = facade.getAnalysis(analysisId);
        if (analysis.inputSnapshot() == null || !reviewId.equals(analysis.reviewVersionId())) return false;
        var detail = requests.lockCurrentReviewForAnalysis(reviewId);
        if (detail == null || !detail.baselineId().equals(projects.getCurrentBaselineId(detail.projectId()))) return false;
        var current = inputs.build(detail.projectId(), detail.changeRequestId(), detail.baselineId(),
                projects.getBaselineSummary(detail.baselineId()).baselineEffectiveDate(),
                requests.getReviewItems(reviewId), requests.getReviewQuestions(reviewId));
        if (!current.equals(analysis.inputSnapshot())) return false;
        var source = requests.getLatestSourceContext(detail.changeRequestId());
        return requests.completeReanalysis(reviewId, detail.itemRevision(), detail.questionRevision(), source.requestSourceId());
    }
}
