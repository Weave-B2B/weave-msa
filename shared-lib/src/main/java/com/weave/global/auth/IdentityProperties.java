package com.weave.global.auth;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.identity")
public record IdentityProperties(String baseUrl, Duration timeout) {
    public IdentityProperties {
        if (timeout == null) timeout = Duration.ofSeconds(3);
    }
}
