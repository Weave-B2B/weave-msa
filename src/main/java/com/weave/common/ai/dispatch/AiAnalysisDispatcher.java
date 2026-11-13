package com.weave.common.ai.dispatch;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * AI 서버에 분석을 요청한다. 지금은 HTTP({@link HttpAiAnalysisDispatcher}), SQS가 생기면 구현만 바꾼다.
 * AI는 결과를 /internal/v1/ai-analyses/{id}/complete·fail로 돌려준다.
 */
public interface AiAnalysisDispatcher {

    /** 이 분석 유형을 AI 서버가 받는지 */
    boolean supports(String analysisType);

    /** 실패하면 예외. 요청은 AI가 접수만 하고 바로 돌아온다 (실행은 비동기) */
    void dispatch(UUID aiAnalysisId, String analysisType, JsonNode input);
}
