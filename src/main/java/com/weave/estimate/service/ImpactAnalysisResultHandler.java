package com.weave.estimate.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.common.ai.facade.AiAnalysisFacade;
import com.weave.common.ai.facade.AiResultHandler;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * 영향 산정(IMPACT) 결과 반영 — Agent3Output을 견적 라인(estimate_line)으로 동기화한다.
 * G의 완료 처리와 같은 트랜잭션이다. 동기화가 실패하면(항목·단가표 불일치 등) 예외로 완료가 롤백되고,
 * AI 서버는 거부된 결과를 실패(OUTPUT_INVALID)로 다시 알린다.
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
        int lines = estimateService.syncEstimateLinesFromAgent3(reviewVersionId, output, requestedBy).size();
        log.info("[영향 산정 결과] 견적 라인 {}개 동기화. aiAnalysisId={}, status={}", lines, aiAnalysisId, output.path("status").asText());
    }

    @Override
    public void onFailed(UUID aiAnalysisId, String errorCode, boolean retryable) {
        log.info("[영향 산정 실패] aiAnalysisId={}, errorCode={}, retryable={}", aiAnalysisId, errorCode, retryable);
    }
}
