package com.weave.common.ai.dispatch;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * AI 서버에 분석을 요청한다. app.sqs.enabled에 따라 HTTP({@link HttpAiAnalysisDispatcher}) 또는 SQS({@link SqsAiAnalysisDispatcher}).
 * AI는 결과를 HTTP면 /internal/v1/ai-analyses/{id}/complete·fail로, SQS면 분석 결과 큐로 돌려준다.
 */
public interface AiAnalysisDispatcher {

    /** 이 분석 유형을 AI 서버가 받는지 */
    boolean supports(String analysisType);

    /** 실패하면 예외. 요청은 AI가 접수만 하고 바로 돌아온다 (실행은 비동기) */
    void dispatch(UUID aiAnalysisId, String analysisType, JsonNode input);
}
