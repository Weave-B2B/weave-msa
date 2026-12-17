package com.weave.run.dispatch;

import com.weave.global.messaging.SqsProperties;
import com.weave.global.messaging.SqsPublisher;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 이어 실행 요청을 분석 요청 큐에 발행한다 (app.sqs.enabled=true). Agent 1·2·3 분석 요청과 같은 큐를 쓰며
 * AI 워커가 analysisType=ORCHESTRATION으로 구분한다. 워커가 처리 중 Visibility를 연장하므로 실행이 길어도 된다.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "true")
public class SqsOrchestrationDispatcher implements OrchestrationDispatcher {

    private final SqsPublisher publisher;
    private final SqsProperties properties;

    @Override
    public boolean async() {
        return true;
    }

    @Override
    public boolean durable() {
        return true;
    }

    @Override
    public void dispatch(UUID actorMemberId, UUID runId, int expectedStateRevision) {
        publisher.publish(properties.analysisRequestUrl(),
                OrchestrationMessage.body(actorMemberId, runId, expectedStateRevision));
    }
}
