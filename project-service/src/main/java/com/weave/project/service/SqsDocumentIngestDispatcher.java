package com.weave.project.service;

import com.weave.global.messaging.SqsProperties;
import com.weave.global.messaging.SqsPublisher;
import com.weave.project.dto.DocumentIngestRequestedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 색인 요청(A-MQ-01)을 색인 요청 큐에 발행한다 (app.sqs.enabled=true). AI 워커가 받아 색인한다 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "true")
public class SqsDocumentIngestDispatcher implements DocumentIngestDispatcher {

    private final SqsPublisher publisher;
    private final SqsProperties properties;

    @Override
    public boolean enabled() {
        return StringUtils.hasText(properties.indexRequestUrl());
    }

    @Override
    public void dispatch(DocumentIngestRequestedEvent event) {
        publisher.publish(properties.indexRequestUrl(), DocumentIngestDispatcher.body(event));
    }
}
