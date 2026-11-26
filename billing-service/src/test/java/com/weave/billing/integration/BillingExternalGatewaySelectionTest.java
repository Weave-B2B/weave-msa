package com.weave.billing.integration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.ConversionService;

class BillingExternalGatewaySelectionTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(TestConfig.class, NotConnectedBillingExternalGateway.class, HttpBillingExternalGateway.class);
    @Test @DisplayName("base URL이 없으면 연결되지 않은 게이트웨이를 선택한다")
    void selectsNotConnectedGatewayWithoutBaseUrl() { runner.run(context -> { org.assertj.core.api.Assertions.assertThat(context).hasNotFailed(); assertInstanceOf(NotConnectedBillingExternalGateway.class, context.getBean(BillingExternalGateway.class)); }); }
    @Test @DisplayName("base URL이 있으면 HTTP 게이트웨이를 선택한다")
    void selectsHttpGatewayWithBaseUrl() { runner.withPropertyValues("app.change.base-url=http://localhost:1", "app.internal.service-token=test").run(context -> { org.assertj.core.api.Assertions.assertThat(context).hasNotFailed(); assertInstanceOf(HttpBillingExternalGateway.class, context.getBean(BillingExternalGateway.class)); }); }
    @Test @DisplayName("change identity project 중 하나만 설정해도 HTTP 게이트웨이를 선택한다")
    void selectsHttpGatewayWhenAnyRemoteUrlIsConfigured() { for (String property : new String[]{"app.change.base-url", "app.identity.base-url", "app.project.base-url"}) runner.withPropertyValues(property + "=http://localhost:1").run(context -> { org.assertj.core.api.Assertions.assertThat(context).hasNotFailed(); assertInstanceOf(HttpBillingExternalGateway.class, context.getBean(BillingExternalGateway.class)); }); }
}

@Configuration
class TestConfig {
    @Bean
    ConversionService conversionService() { return ApplicationConversionService.getSharedInstance(); }
}
