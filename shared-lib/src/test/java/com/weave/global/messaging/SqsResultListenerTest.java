package com.weave.global.messaging;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;

class SqsResultListenerTest {

    private static final String QUEUE = "http://sqs/result";

    private SqsClient sqsClient;
    private SqsMessageHandler handler;
    private SqsResultListener listener;

    @BeforeEach
    void setUp() {
        sqsClient = mock(SqsClient.class);
        handler = mock(SqsMessageHandler.class);
        when(handler.queueUrl()).thenReturn(QUEUE);
        SqsProperties properties = new SqsProperties(true, "ap-northeast-2", null, null, null, null, null, null, null, 60, 3);
        listener = new SqsResultListener(sqsClient, properties, List.of(handler));
    }

    private static Message message(int receiveCount) {
        return Message.builder().body("{}").receiptHandle("r1")
                .attributes(Map.of(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT, String.valueOf(receiveCount)))
                .build();
    }

    @Test
    @DisplayName("반영하면 메시지를 지운다")
    void handled_deletes() {
        listener.process(handler, message(1));
        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    @DisplayName("반영에 실패하면 지우지 않고 잠시 뒤 다시 받는다")
    void failure_retriesLater() {
        doThrow(new IllegalStateException("db down")).when(handler).handle("{}");
        listener.process(handler, message(1));

        ArgumentCaptor<ChangeMessageVisibilityRequest> captor = ArgumentCaptor.forClass(ChangeMessageVisibilityRequest.class);
        verify(sqsClient).changeMessageVisibility(captor.capture());
        org.assertj.core.api.Assertions.assertThat(captor.getValue().visibilityTimeout())
                .isEqualTo(SqsResultListener.RETRY_VISIBILITY_SECONDS);
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
        verify(handler, never()).giveUp(any());
    }

    @Test
    @DisplayName("마지막 수신에서도 실패하면 실패로 남기고 지운다")
    void lastAttempt_givesUpAndDeletes() {
        doThrow(new IllegalStateException("db down")).when(handler).handle("{}");
        listener.process(handler, message(3));
        verify(handler).giveUp("{}");
        verify(sqsClient).deleteMessage(any(DeleteMessageRequest.class));
    }

    @Test
    @DisplayName("실패 처리도 못 하면 지우지 않아 DLQ로 넘어간다")
    void giveUpFailure_leavesForDlq() {
        doThrow(new IllegalStateException("db down")).when(handler).handle("{}");
        doThrow(new IllegalStateException("still down")).when(handler).giveUp("{}");
        listener.process(handler, message(3));
        verify(sqsClient, never()).deleteMessage(any(DeleteMessageRequest.class));
    }
}
