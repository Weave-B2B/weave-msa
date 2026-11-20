package com.weave.global.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

/** 요청 큐에 JSON 메시지를 발행한다. 실패하면 예외를 던진다 (호출한 쪽이 DISPATCH_FAILED로 남긴다) */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "true")
public class SqsPublisher {

    private final SqsClient sqsClient;
    private final ObjectMapper objectMapper;

    public void publish(String queueUrl, Object body) {
        if (!StringUtils.hasText(queueUrl)) {
            throw new IllegalStateException("요청 큐 URL이 설정되지 않았습니다.");
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("요청 메시지를 만들 수 없습니다.", e);
        }
        sqsClient.sendMessage(SendMessageRequest.builder().queueUrl(queueUrl).messageBody(json).build());
    }
}
