package com.weave.project.service;

import com.weave.project.dto.DocumentIngestRequestedEvent;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 색인 요청(A-MQ-01)을 AI 서버로 보낸다 — POST {app.ai-server.base-url}/internal/v1/document-ingests (X-Internal-Token).
 * AI 서버는 202로 받고 백그라운드에서 색인한 뒤 결과(A-MQ-02)를 /internal/v1/document-versions/{id}/ingest-result로 보낸다.
 * app.sqs.enabled=true면 이 클래스 대신 {@link SqsDocumentIngestDispatcher}가 색인 요청 큐에 발행한다.
 */
@Component
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "false", matchIfMissing = true)
public class HttpDocumentIngestDispatcher implements DocumentIngestDispatcher {

    static final String PATH = "/internal/v1/document-ingests";
    static final String TOKEN_HEADER = "X-Internal-Token";

    private final String baseUrl;
    private final String serviceToken;
    private final RestClient restClient;

    public HttpDocumentIngestDispatcher(@Value("${app.ai-server.base-url:}") String baseUrl,
                                    @Value("${app.ai-server.timeout:5s}") Duration timeout,
                                    @Value("${app.internal.service-token:}") String serviceToken,
                                    RestClient.Builder builder) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.serviceToken = serviceToken;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        this.restClient = builder.requestFactory(factory).build();
    }

    /** AI 서버 주소가 없으면 보내지 않는다 (요청은 처리 중으로 남는다) */
    @Override
    public boolean enabled() {
        return !baseUrl.isEmpty();
    }

    @Override
    public void dispatch(DocumentIngestRequestedEvent event) {
        Map<String, Object> body = DocumentIngestDispatcher.body(event);
        restClient.post()
                .uri(baseUrl + PATH)
                .header(TOKEN_HEADER, serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .toBodilessEntity();
    }
}
