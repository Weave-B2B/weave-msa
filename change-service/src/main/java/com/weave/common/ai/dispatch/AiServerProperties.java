package com.weave.common.ai.dispatch;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * app.ai-server.* — 백엔드가 AI 서버를 부를 때 쓴다. 인증은 내부 API와 같은 서비스 토큰(app.internal.service-token).
 *
 * @param baseUrl AI 서버 주소. 비우면 분석 요청을 보내지 않는다 (QUEUED로 남음, AI 없이 띄운 로컬용)
 * @param timeout 접수 요청 시간 제한 (AI는 접수만 하고 바로 202로 답한다)
 */
@ConfigurationProperties(prefix = "app.ai-server")
public record AiServerProperties(String baseUrl, Duration timeout) {

    public AiServerProperties {
        baseUrl = baseUrl == null ? "" : baseUrl.trim();
        timeout = timeout == null ? Duration.ofSeconds(5) : timeout;
    }

    public boolean enabled() {
        return !baseUrl.isEmpty();
    }
}
