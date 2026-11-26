package com.weave.global.auth;

import java.time.Duration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@AutoConfiguration(before = com.weave.global.config.SharedSecurityAutoConfiguration.class)
@EnableConfigurationProperties(IdentityProperties.class)
@ConditionalOnExpression("'${app.identity.base-url:}'.trim().length() > 0")
public class IdentityMemberLookupAutoConfiguration {
    @Bean
    @ConditionalOnMissingBean(MemberLookup.class)
    MemberLookup httpMemberLookup(RestClient.Builder builder, IdentityProperties properties,
                                  @Value("${app.internal.service-token:}") String token) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.timeout());
        factory.setReadTimeout(properties.timeout());
        return new HttpMemberLookup(builder.requestFactory(factory).build(), properties, token);
    }
}
