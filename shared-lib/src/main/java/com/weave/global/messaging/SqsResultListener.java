package com.weave.global.messaging;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.ChangeMessageVisibilityRequest;
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest;

/**
 * 결과 큐(AI → 백엔드)를 받아 처리기({@link SqsMessageHandler})에 넘긴다 (app.sqs.enabled=true).
 * 큐마다 스레드 하나가 long polling으로 받는다. 결과 반영은 짧아서 큐 안에서는 순서대로 처리한다.
 * Standard 큐라 같은 메시지가 두 번 올 수 있다 — 처리기(완료된 분석 건너뛰기, 최신 요청만 반영)가 중복을 견딘다.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "true")
public class SqsResultListener implements SmartLifecycle {

    static final int WAIT_SECONDS = 20;
    static final int MAX_MESSAGES = 10;
    static final int RETRY_VISIBILITY_SECONDS = 10;
    static final long ERROR_BACKOFF_MILLIS = 5_000;

    private final SqsClient sqsClient;
    private final SqsProperties properties;
    private final List<SqsMessageHandler> handlers;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final List<Thread> threads = new ArrayList<>();

    public SqsResultListener(SqsClient sqsClient, SqsProperties properties, List<SqsMessageHandler> handlers) {
        this.sqsClient = sqsClient;
        this.properties = properties;
        this.handlers = handlers;
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        for (SqsMessageHandler handler : handlers) {
            if (!StringUtils.hasText(handler.queueUrl())) {
                log.warn("[SQS 결과 수신] 큐 URL이 없어 받지 않음: {}", handler.getClass().getSimpleName());
                continue;
            }
            Thread thread = new Thread(() -> poll(handler), "sqs-result-" + handler.getClass().getSimpleName());
            thread.setDaemon(true);
            thread.start();
            threads.add(thread);
            log.info("[SQS 결과 수신] 시작: {}", handler.queueUrl());
        }
    }

    @Override
    public void stop() {
        running.set(false);
        for (Thread thread : threads) {
            try {
                thread.join((WAIT_SECONDS + 5) * 1000L);       // 받는 중인 메시지는 처리하고 끝낸다
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        threads.clear();
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    private void poll(SqsMessageHandler handler) {
        while (running.get()) {
            List<Message> messages;
            try {
                messages = sqsClient.receiveMessage(ReceiveMessageRequest.builder()
                        .queueUrl(handler.queueUrl())
                        .maxNumberOfMessages(MAX_MESSAGES)
                        .waitTimeSeconds(WAIT_SECONDS)
                        .visibilityTimeout(properties.visibilitySeconds())
                        .messageSystemAttributeNames(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT)
                        .build()).messages();
            } catch (RuntimeException e) {
                log.warn("[SQS 결과 수신] 받기 실패 queue={}, error={}", handler.queueUrl(), e.getClass().getSimpleName());
                sleep(ERROR_BACKOFF_MILLIS);
                continue;
            }
            for (Message message : messages) {
                process(handler, message);
            }
        }
    }

    void process(SqsMessageHandler handler, Message message) {
        int receiveCount = receiveCount(message);
        try {
            handler.handle(message.body());
        } catch (RuntimeException e) {
            log.warn("[SQS 결과 수신] 반영 실패 queue={}, receive={}/{}, error={}", handler.queueUrl(), receiveCount,
                    properties.maxReceiveCount(), e.toString());
            if (receiveCount < properties.maxReceiveCount()) {
                changeVisibility(handler.queueUrl(), message, RETRY_VISIBILITY_SECONDS);   // 잠시 뒤 다시 받는다
                return;
            }
            try {
                handler.giveUp(message.body());
            } catch (RuntimeException giveUpError) {
                log.error("[SQS 결과 수신] 실패 처리도 못 함 — DLQ로 넘어감 queue={}, error={}", handler.queueUrl(),
                        giveUpError.toString());
                return;
            }
        }
        delete(handler.queueUrl(), message);
    }

    private static int receiveCount(Message message) {
        String value = message.attributes().get(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT);
        try {
            return value == null ? 1 : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private void delete(String queueUrl, Message message) {
        try {
            sqsClient.deleteMessage(DeleteMessageRequest.builder().queueUrl(queueUrl).receiptHandle(message.receiptHandle()).build());
        } catch (RuntimeException e) {
            log.warn("[SQS 결과 수신] 삭제 실패 — 다시 받지만 중복 반영은 처리기가 막는다 queue={}", queueUrl);
        }
    }

    private void changeVisibility(String queueUrl, Message message, int seconds) {
        try {
            sqsClient.changeMessageVisibility(ChangeMessageVisibilityRequest.builder()
                    .queueUrl(queueUrl).receiptHandle(message.receiptHandle()).visibilityTimeout(seconds).build());
        } catch (RuntimeException e) {
            log.warn("[SQS 결과 수신] visibility 변경 실패 queue={}", queueUrl);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
