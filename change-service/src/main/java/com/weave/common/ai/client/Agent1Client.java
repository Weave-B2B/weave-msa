package com.weave.common.ai.client;

import com.weave.common.ai.dto.agent1.Agent1Request;
import com.weave.common.ai.dto.agent1.Agent1Response;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.GlobalErrorCode;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * AI Server(FastAPI)의 Agent 1 단독 엔드포인트(/agent1/items)를 호출하는 HTTP 클라이언트.
 */
@Component
public class Agent1Client {

    private static final Logger log = LoggerFactory.getLogger(Agent1Client.class);

    private final RestClient restClient;
    private final String baseUrl;

    @Autowired
    public Agent1Client(
            @Value("${app.ai.base-url:http://localhost:8000}") String baseUrl,
            @Value("${app.ai.timeout-seconds:30}") int timeoutSeconds,
            RestClient.Builder builder
    ) {
        this(baseUrl, builder
                .baseUrl(baseUrl)
                .requestFactory(timeoutFactory(timeoutSeconds))
                .build());
    }

    /** 테스트용: 미리 구성된 RestClient(MockRestServiceServer 연결 등)를 주입한다. */
    Agent1Client(String baseUrl, RestClient restClient) {
        this.baseUrl = baseUrl;
        this.restClient = restClient;
    }

    private static SimpleClientHttpRequestFactory timeoutFactory(int timeoutSeconds) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(timeoutSeconds));
        return factory;
    }

    public Agent1Response itemize(Agent1Request request) {
        log.info("Agent1 호출 시작: caseId={}, messageLength={}",
                request.context() != null ? request.context().caseId() : "unknown",
                request.messageText() != null ? request.messageText().length() : 0);
        try {
            Agent1Response response = restClient.post()
                    .uri("/agent1/items")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(Agent1Response.class);

            if (response == null) {
                throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI Agent 1 응답이 비어있습니다.");
            }
            log.info("Agent1 호출 성공: itemsCount={}, questionsCount={}",
                    response.items() != null ? response.items().size() : 0,
                    response.questions() != null ? response.questions().size() : 0);
            return response;
        } catch (RestClientException e) {
            log.error("AI Agent 1 호출 실패: baseUrl={}, error={}", baseUrl, e.getMessage(), e);
            throw new BusinessException(GlobalErrorCode.INTERNAL_ERROR, "AI Agent 1 호출에 실패했습니다: " + e.getMessage());
        }
    }
}
