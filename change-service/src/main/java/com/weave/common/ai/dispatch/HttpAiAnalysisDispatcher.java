package com.weave.common.ai.dispatch;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** POST {app.ai-server.base-url}/internal/v1/analyses (X-Internal-Token). AI 서버는 항목 분해(DECOMPOSITION)·범위 분석(SCOPE)·영향 산정(IMPACT)을 받는다 */
@Component
@EnableConfigurationProperties(AiServerProperties.class)
@ConditionalOnProperty(prefix = "app.sqs", name = "enabled", havingValue = "false", matchIfMissing = true)
public class HttpAiAnalysisDispatcher implements AiAnalysisDispatcher {

    static final String PATH = "/internal/v1/analyses";
    static final String TOKEN_HEADER = "X-Internal-Token";
    static final Set<String> SUPPORTED = Set.of("DECOMPOSITION", "SCOPE", "IMPACT", "DOC_REVIEW");

    private final AiServerProperties properties;
    private final String serviceToken;
    private final RestClient restClient;

    // 내부 API와 같은 서비스 토큰 (run 모듈 설정 클래스를 참조하지 않도록 값으로 받는다)
    public HttpAiAnalysisDispatcher(AiServerProperties properties,
                                    @Value("${app.internal.service-token:}") String serviceToken,
                                    RestClient.Builder builder) {
        this.properties = properties;
        this.serviceToken = serviceToken;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.timeout());
        factory.setReadTimeout(properties.timeout());
        this.restClient = builder.requestFactory(factory).build();
    }

    @Override
    public boolean supports(String analysisType) {
        return properties.enabled() && analysisType != null && SUPPORTED.contains(analysisType);
    }

    @Override
    public void dispatch(UUID aiAnalysisId, String analysisType, JsonNode input) {
        restClient.post()
                .uri(properties.baseUrl() + PATH)
                .header(TOKEN_HEADER, serviceToken)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("aiAnalysisId", aiAnalysisId, "analysisType", analysisType, "input", input))
                .retrieve()
                .toBodilessEntity();
    }
}
