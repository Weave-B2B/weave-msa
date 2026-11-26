package com.weave.estimate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.ai.facade.AiResultHandler;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 영향 산정(IMPACT) 결과 반영 — Agent3Output을 견적 라인(estimate_line)으로 동기화한다.
 * G의 완료 처리와 같은 트랜잭션이다. PM 수정·확정 견적은 정상적인 적용 생략으로 처리해 후보를 보존한다.
 * 항목·단가표 등 실제 검증 실패는 완료와 함께 롤백한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImpactAnalysisResultHandler implements AiResultHandler {

    // G → 결과 처리기 → G 순환을 피하려고 지연 조회한다
    private final ObjectProvider<AiAnalysisFacade> aiAnalysisFacade;
    private final EstimateService estimateService;

    @Override
    public String analysisType() {
        return ImpactAnalysisService.IMPACT;
    }

    @Override
    public void onCompleted(UUID aiAnalysisId, UUID reviewVersionId, JsonNode output) {
        UUID requestedBy = aiAnalysisFacade.getObject().getAnalysis(aiAnalysisId).requestedBy();
        if (!(output instanceof ObjectNode result)) throw new IllegalArgumentException("Agent 3 결과는 JSON 객체여야 합니다.");
        var sync = estimateService.syncImpactAnalysisCandidate(reviewVersionId, output, requestedBy);
        // AiAnalysisService.complete stores this backend-owned metadata alongside the AI candidate.
        result.putObject("estimate_application").put("status", sync.applicationStatus().name());
        log.info("[영향 산정 결과] aiAnalysisId={}, application={}, lines={}",
                aiAnalysisId, sync.applicationStatus(), sync.lines().size());
    }

    @Override
    public void onFailed(UUID aiAnalysisId, String errorCode, boolean retryable) {
        log.info("[영향 산정 실패] aiAnalysisId={}, errorCode={}, retryable={}", aiAnalysisId, errorCode, retryable);
    }
}
