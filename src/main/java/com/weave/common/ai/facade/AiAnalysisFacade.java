package com.weave.common.ai.facade;

import com.weave.common.ai.service.AiAnalysisService;
import com.weave.common.ai.dto.AiJobView;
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
}
