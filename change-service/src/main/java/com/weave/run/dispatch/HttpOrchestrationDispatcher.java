package com.weave.run.dispatch;

import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * POST {app.ai.base-url}/internal/v1/orchestrations (X-Internal-Token). AI가 접수(202)만 하고 백그라운드로 실행한다.
 * app.ai.orchestration-async=false면 이 요청을 보내지 않고 기존처럼 백엔드가 실행 끝을 기다린다(로컬 디버깅용).
 */
@Component
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "false", matchIfMissing = true)
public class HttpOrchestrationDispatcher implements OrchestrationDispatcher {

    static final String PATH = "/internal/v1/orchestrations";
    static final String TOKEN_HEADER = "X-Internal-Token";

    private final boolean async;
    private final String baseUrl;
    private final String serviceToken;
    private final RestClient restClient;

    public HttpOrchestrationDispatcher(@Value("${app.ai.orchestration-async:true}") boolean async,
                                       @Value("${app.ai.base-url:http://localhost:8000}") String baseUrl,
                                       @Value("${app.internal.service-token:}") String serviceToken,
                                       RestClient.Builder builder) {
        this.async = async;
        this.baseUrl = baseUrl;
        this.serviceToken = serviceToken;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        this.restClient = builder.requestFactory(factory).build();
    }

    @Override
    public boolean async() {
        return async;
    }

    @Override
    public void dispatch(UUID actorMemberId, UUID runId, int expectedStateRevision) {
        restClient.post()
                .uri(baseUrl + PATH)
                .header(TOKEN_HEADER, serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(OrchestrationMessage.body(actorMemberId, runId, expectedStateRevision))
                .retrieve()
                .toBodilessEntity();
    }
}
