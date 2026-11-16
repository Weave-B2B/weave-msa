package com.weave.common.ai.facade;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.common.ai.dto.AiAnalysisSummary;
import com.weave.common.ai.dto.AiAnalysisView;
import com.weave.common.ai.dto.AiJobView;
import com.weave.common.ai.dto.DecompositionInput;
import com.weave.common.ai.dto.LatestAnalysisView;
import com.weave.common.ai.dto.ScopeAnalysisInput;
import com.weave.common.ai.service.AiAnalysisService;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * AI 분석의 유일한 공개 진입점. B(요청 분해)·C(범위 분석)·D(공수 산정)는 이 클래스로만 분석을 요청하고 결과를 조회한다.
 * 예정 메서드: request(reviewVersionId, analysisType, input), getResult(aiAnalysisId) — 반환은 common.ai.dto
 */
@Component
@RequiredArgsConstructor
public class AiAnalysisFacade {

    private final AiAnalysisService aiAnalysisService;

    public AiJobView requestProposalDraft(UUID reviewVersionId, UUID requestedBy, String inputHash) {
        return aiAnalysisService.requestProposalDraft(reviewVersionId, requestedBy, inputHash);
    }

    public AiJobView requestDecomposition(UUID reviewVersionId, UUID requestedBy, DecompositionInput input) {
        return aiAnalysisService.request(reviewVersionId, requestedBy, "DECOMPOSITION", input == null ? null : input.payload());
    }

    public AiJobView requestScopeAnalysis(UUID reviewVersionId, UUID requestedBy, ScopeAnalysisInput input) {
        return aiAnalysisService.request(reviewVersionId, requestedBy, "SCOPE", input == null ? null : input.payload());
    }

    /** D 영향 산정(Agent 3). input = Agent3Input JSON */
    public AiJobView requestImpactAnalysis(UUID reviewVersionId, UUID requestedBy, JsonNode input) {
        return aiAnalysisService.request(reviewVersionId, requestedBy, "IMPACT", input);
    }

    public AiAnalysisView getAnalysis(UUID aiAnalysisId) { return aiAnalysisService.get(aiAnalysisId); }

    public Map<UUID, LatestAnalysisView> getLatestAnalyses(Collection<UUID> reviewVersionIds, String analysisType) {
        return aiAnalysisService.latest(reviewVersionIds, analysisType);
    }

    public List<AiAnalysisSummary> getAnalysisHistory(Collection<UUID> reviewVersionIds, String analysisType) {
        return aiAnalysisService.history(reviewVersionIds, analysisType);
    }

    public void complete(UUID aiAnalysisId, JsonNode output) { aiAnalysisService.complete(aiAnalysisId, output); }

    public void fail(UUID aiAnalysisId, String errorCode, boolean retryable) { aiAnalysisService.fail(aiAnalysisId, errorCode, retryable); }
}
