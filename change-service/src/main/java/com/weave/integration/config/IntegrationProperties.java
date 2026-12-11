package com.weave.integration.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.StringUtils;

/**
 * 외부 서비스 OAuth 연동 설정 (app.integrations).
 */
@ConfigurationProperties(prefix = "app.integrations")
public record IntegrationProperties(
        String tokenKeyBase64,
        JiraProperties jira,
        GithubProperties github
) {

    @ConstructorBinding
    public IntegrationProperties {
    }

    public IntegrationProperties(String tokenKeyBase64, JiraProperties jira) {
        this(tokenKeyBase64, jira, null);
    }

    public record JiraProperties(
            @DefaultValue("false") boolean enabled,
            String clientId,
            String clientSecret,
            String redirectUri,
            String frontendRedirectUrl,
            @DefaultValue("read:jira-work read:jira-user offline_access") String scopes,
            @DefaultValue("10s") Duration timeout
    ) {

        public boolean oauthConfigured(String tokenKeyBase64) {
            return enabled
                    && StringUtils.hasText(clientId)
                    && StringUtils.hasText(clientSecret)
                    && StringUtils.hasText(redirectUri)
                    && StringUtils.hasText(tokenKeyBase64);
        }
    }

    public record GithubProperties(
            @DefaultValue("false") boolean enabled,
            String appSlug,
            String clientId,
            String clientSecret,
            String redirectUri,
            String frontendRedirectUrl,
            @DefaultValue("10s") Duration timeout
    ) {

        public boolean oauthConfigured(String tokenKeyBase64) {
            return enabled
                    && StringUtils.hasText(clientId)
                    && StringUtils.hasText(clientSecret)
                    && StringUtils.hasText(redirectUri)
                    && StringUtils.hasText(tokenKeyBase64);
        }

        public String installUrl() {
            if (!StringUtils.hasText(appSlug)) {
                return null;
            }
            return "https://github.com/apps/" + appSlug.trim() + "/installations/new";
        }
    }
}
