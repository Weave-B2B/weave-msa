package com.weave.mail.client;

import com.weave.mail.dto.MailIntent;
import com.weave.mail.service.CompanyMailPolicy.Decision;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * ai-agent 수집 메일 의도 분류 (POST {app.ai-server.base-url}/internal/v1/mail-intents/company-policy, X-Internal-Token).
 * 실패해도 예외를 던지지 않고 검토 필요 결과를 돌려준다 — 분류 때문에 수집이 막히지 않게.
 */
@Slf4j
@Component
public class MailIntentClient {

    static final String PATH = "/internal/v1/mail-intents/company-policy";
    static final String TOKEN_HEADER = "X-Internal-Token";

    private final String baseUrl;
    private final String serviceToken;
    private final RestClient restClient;

    @org.springframework.beans.factory.annotation.Autowired
    public MailIntentClient(@Value("${app.ai-server.base-url:}") String baseUrl,
                            @Value("${app.internal.service-token:}") String serviceToken,
                            @Value("${app.ai-server.mail-intent-timeout:20s}") Duration timeout,
                            RestClient.Builder builder) {
        this(baseUrl, serviceToken, configure(builder, timeout));
    }

    private static RestClient.Builder configure(RestClient.Builder builder, Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(timeout);
        return builder.requestFactory(factory);
    }

    MailIntentClient(String baseUrl, String serviceToken, RestClient.Builder builder) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.serviceToken = serviceToken;
        this.restClient = builder.build();
    }

    public MailIntent classify(String subject, String body, UUID projectId, Decision policy) {
        if (baseUrl.isEmpty()) {
            return MailIntent.failed("분류 서버 미설정");
        }
        Map<String, Object> request = new HashMap<>();
        request.put("projectId", projectId);
        request.put("companyId", policy.companyId());
        request.put("policyMode", policy.mode().name());
        request.put("subject", subject == null ? "" : subject);
        request.put("body", body);
        try {
            MailIntent result = restClient.post()
                    .uri(baseUrl + PATH)
                    .header(TOKEN_HEADER, serviceToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(MailIntent.class);
            if (result == null || result.intent() == null) return MailIntent.failed("분류 응답 없음");
            if (!result.reviewRequired() && !"MASKED".equals(result.maskingStatus())
                    && !"CHECKED".equals(result.maskingStatus())) return MailIntent.failed("보호 상태 확인 필요");
            return result;
        } catch (RestClientException e) {
            log.warn("[Gmail] 메일 의도 분류 실패: {}", e.getClass().getSimpleName());
            return MailIntent.failed("분류 실패");
        }
    }
}
