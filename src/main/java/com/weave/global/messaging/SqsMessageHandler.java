package com.weave.global.messaging;

/**
 * 결과 큐 메시지 처리기. {@link SqsResultListener}가 큐를 받아 부른다.
 *
 * handle이 정상으로 끝나면 메시지를 지운다 (반영했거나, 다시 받아도 반영할 수 없어 버린 경우).
 * 예외를 던지면 지우지 않아 잠시 뒤 다시 받는다 (DB 일시 장애 등).
 * 마지막 수신에서도 실패하면 giveUp을 부른다. giveUp이 끝나면 지우고, 실패하면 DLQ로 넘어간다.
 */
public interface SqsMessageHandler {

    /** 받을 결과 큐 URL. 비어 있으면 받지 않는다 */
    String queueUrl();

    void handle(String body);

    /** 끝내 반영하지 못한 결과를 실패로 남긴다 ("처리 중"으로 멈춰 있지 않게) */
    void giveUp(String body);
}
