package com.weave.billing.integration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

class BillingExternalGatewaySelectionTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Gateways.class);
    @Test @DisplayName("base URL이 없으면 연결되지 않은 게이트웨이를 선택한다")
    void selectsNotConnectedGatewayWithoutBaseUrl() { runner.run(context -> assertInstanceOf(NotConnectedBillingExternalGateway.class, context.getBean(BillingExternalGateway.class))); }
    @Test @DisplayName("base URL이 있으면 HTTP 게이트웨이를 선택한다")
    void selectsHttpGatewayWithBaseUrl() { runner.withPropertyValues("app.change.base-url=http://localhost:1", "app.internal.service-token=test").run(context -> assertInstanceOf(HttpBillingExternalGateway.class, context.getBean(BillingExternalGateway.class))); }
    @Configuration static class Gateways {
        @Bean BillingExternalGateway notConnectedBillingExternalGateway() { return new NotConnectedBillingExternalGateway(); }
        @Bean @Primary @ConditionalOnExpression("'${app.change.base-url:}'.length() > 0")
        BillingExternalGateway httpBillingExternalGateway(@Value("${app.change.base-url}") String baseUrl, @Value("${app.internal.service-token:}") String token) { return new HttpBillingExternalGateway(baseUrl, token, Duration.ofSeconds(3)); }
    }
}
