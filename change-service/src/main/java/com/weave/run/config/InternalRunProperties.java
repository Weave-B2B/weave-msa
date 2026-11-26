package com.weave.run.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** serviceToken이 비어 있으면 내부 API는 모든 요청을 거부한다(fail closed). */
@ConfigurationProperties(prefix = "app.internal")
public record InternalRunProperties(String serviceToken, Integer maxPayloadBytes) {

    public InternalRunProperties {
        serviceToken = serviceToken == null ? "" : serviceToken;
        maxPayloadBytes = maxPayloadBytes == null ? 1_048_576 : maxPayloadBytes;
    }
}
