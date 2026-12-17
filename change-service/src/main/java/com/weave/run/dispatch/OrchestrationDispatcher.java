package com.weave.run.dispatch;

import java.util.UUID;

/**
 * 오케스트레이션 이어 실행을 AI에 맡긴다. 시작·답변·재개 뒤 백엔드가 실행 끝을 기다리지 않게 한다.
 * app.sqs.enabled에 따라 SQS({@link SqsOrchestrationDispatcher}) 또는 HTTP({@link HttpOrchestrationDispatcher}).
 * AI는 run을 다음 질문·보류·최종 검토 대기까지 실행하고 상태를 단계마다 백엔드에 저장한다(결과 메시지는 없다).
 */
public interface OrchestrationDispatcher {

    /** true면 실행을 AI에 맡기고 바로 돌아온다. false면 기존처럼 백엔드가 실행 끝을 기다린다 */
    boolean async();

    /** true면 SQS 같은 영속 큐로 전달된다. false면 HTTP 202 같은 비영속 경로라 짧은 복구 주기를 유지한다. */
    default boolean durable() {
        return false;
    }

    /** expectedStateRevision 상태부터 이어 실행을 요청한다. 실패하면 예외 */
    void dispatch(UUID actorMemberId, UUID runId, int expectedStateRevision);
}
