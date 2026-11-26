package com.weave.common.ai.dispatch;

import com.fasterxml.jackson.databind.JsonNode;
import com.weave.global.messaging.SqsProperties;
import com.weave.global.messaging.SqsPublisher;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 분석 요청을 분석 요청 큐에 발행한다 (app.sqs.enabled=true). 메시지 본문은 HTTP 요청 본문과 같다:
 * {"aiAnalysisId", "analysisType", "input"}. AI 워커가 analysisType으로 Agent 1·2·3을 고른다.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "true")
public class SqsAiAnalysisDispatcher implements AiAnalysisDispatcher {

    private final SqsPublisher publisher;
    private final SqsProperties properties;

    @Override
    public boolean supports(String analysisType) {
        return analysisType != null && HttpAiAnalysisDispatcher.SUPPORTED.contains(analysisType);
    }

    @Override
    public void dispatch(UUID aiAnalysisId, String analysisType, JsonNode input) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("aiAnalysisId", aiAnalysisId);
        body.put("analysisType", analysisType);
        body.put("input", input);
        publisher.publish(properties.analysisRequestUrl(), body);
    }
}
