package com.weave.mail.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;

/**
 * 모놀리스 #122는 JwtSecurityConfiguration에서 처리했지만, MSA에서는 웹훅을 받는 change-service가
 * shared 보안 체인에 이 resolver를 넘겨 Gmail Pub/Sub Google OIDC 토큰을 앱 JWT 필터에서 제외한다.
 */
@Configuration
public class GmailWebhookSecurityConfig {
    public static final String WEBHOOK_PATH = "/api/v1/mail/gmail/webhook";

    @Bean
    BearerTokenResolver gmailWebhookBearerTokenResolver() {
        DefaultBearerTokenResolver delegate = new DefaultBearerTokenResolver();
        return request -> WEBHOOK_PATH.equals(request.getRequestURI()) ? null : delegate.resolve(request);
    }
}
