package com.weave.chat.integration;

import com.weave.chat.dto.ChatDtos.ChatAiRequest;
import com.weave.chat.dto.ChatDtos.ChatAiResponse;
import com.weave.chat.exception.ChatErrorCode;
import com.weave.global.exception.BusinessException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.time.Duration;

@Slf4j
@Component
public class HttpChatAiClient implements ChatAiClient {

    static final String PATH = "/internal/v1/chat/answer";
    static final String TOKEN_HEADER = "X-Internal-Token";

    private final String baseUrl;
    private final String serviceToken;
    private final RestClient restClient;

    public HttpChatAiClient(
            @Value("${app.ai.base-url:http://localhost:8000}") String baseUrl,
            @Value("${app.internal.service-token:}") String serviceToken,
            @Value("${app.chat.timeout-seconds:60}") long timeoutSeconds,
            RestClient.Builder builder
    ) {
        this.baseUrl = baseUrl;
        this.serviceToken = serviceToken;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(Math.max(10, timeoutSeconds)));
        this.restClient = builder.requestFactory(factory).build();
    }

    @Override
    public ChatAiResponse answer(ChatAiRequest request) {
        try {
            ChatAiResponse response = restClient.post()
                    .uri(baseUrl + PATH)
                    .header(TOKEN_HEADER, serviceToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(ChatAiResponse.class);
            if (response == null) {
                throw new BusinessException(ChatErrorCode.AI_UNAVAILABLE);
            }
            return response;
        } catch (ResourceAccessException ex) {
            if (ex.getCause() instanceof SocketTimeoutException) {
                log.warn("AI chat request timed out for changeRequestId={}", request.changeRequestId());
                throw new BusinessException(ChatErrorCode.AI_TIMEOUT);
            }
            log.warn("AI chat request failed for changeRequestId={}: {}", request.changeRequestId(), ex.getMessage());
            throw new BusinessException(ChatErrorCode.AI_UNAVAILABLE);
        } catch (RestClientException ex) {
            log.warn("AI chat HTTP error for changeRequestId={}: {}", request.changeRequestId(), ex.getMessage());
            throw new BusinessException(ChatErrorCode.AI_UNAVAILABLE);
        }
    }
}
