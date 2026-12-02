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

    /**
     * Agent 1 결과 → 검토 버전 요청 항목. '요청 분석 및 근거' 경로(DecompositionResultHandler)와 같은 변환을
     * 총괄 오케스트레이션의 Agent 1 결과에도 쓴다.
     */
    public static List<com.weave.changerequest.dto.SaveRequestItemsRequest.Item> toRequestItems(
            com.weave.common.ai.dto.agent1.Agent1Response response,
            com.weave.changerequest.dto.ChangeRequestSourceContext source) {
        return com.weave.common.ai.service.DecompositionResultHandler.toItems(response, source);
    }


    private final AiAnalysisService aiAnalysisService;

    public AiJobView requestProposalDraft(UUID reviewVersionId, UUID requestedBy, String inputHash) {
        return aiAnalysisService.requestProposalDraft(reviewVersionId, requestedBy, inputHash);
    }

    /**
     * B 요청 분해(Agent 1). dispatchToAi=true면 커밋 후 AI 서버로 보내고 결과는 complete/fail로 받는다 (비동기).
     * false면 호출한 쪽이 AI를 직접 부른다 (기존 동기 API).
     */
    public AiJobView requestDecomposition(UUID reviewVersionId, UUID requestedBy, DecompositionInput input, boolean dispatchToAi) {
        return aiAnalysisService.request(reviewVersionId, requestedBy, DECOMPOSITION, input == null ? null : input.payload(), dispatchToAi,
                input == null ? null : input.sourceRef());
    }

    public static final String DECOMPOSITION = "DECOMPOSITION";

    public AiJobView requestScopeAnalysis(UUID reviewVersionId, UUID requestedBy, ScopeAnalysisInput input) {
        return aiAnalysisService.request(reviewVersionId, requestedBy, "SCOPE", input == null ? null : input.payload());
    }

    /** D 영향 산정(Agent 3). input = Agent3Input JSON */
    public AiJobView requestImpactAnalysis(UUID reviewVersionId, UUID requestedBy, JsonNode input) {
        return aiAnalysisService.request(reviewVersionId, requestedBy, "IMPACT", input);
    }

    /** A 문서 검토(#127). subjectId = document_review_id (ai_analysis의 대상 ID 칸에 넣는다) */
    public AiJobView requestDocumentReview(UUID documentReviewId, UUID requestedBy, JsonNode input) {
        return aiAnalysisService.request(documentReviewId, requestedBy, "DOC_REVIEW", input);
    }

    public AiAnalysisView getAnalysis(UUID aiAnalysisId) { return aiAnalysisService.get(aiAnalysisId); }

    public AiJobView retry(UUID aiAnalysisId) { return aiAnalysisService.retry(aiAnalysisId); }

    public Map<UUID, LatestAnalysisView> getLatestAnalyses(Collection<UUID> reviewVersionIds, String analysisType) {
        return aiAnalysisService.latest(reviewVersionIds, analysisType);
    }

    public List<AiAnalysisSummary> getAnalysisHistory(Collection<UUID> reviewVersionIds, String analysisType) {
        return aiAnalysisService.history(reviewVersionIds, analysisType);
    }

    public void complete(UUID aiAnalysisId, JsonNode output) { aiAnalysisService.complete(aiAnalysisId, output); }

    public void fail(UUID aiAnalysisId, String errorCode, boolean retryable) { aiAnalysisService.fail(aiAnalysisId, errorCode, retryable); }
}
