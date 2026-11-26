package com.weave.project.integration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.ConversionService;

class ProjectBillingGatewaySelectionTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(ProjectBillingTestConfig.class, NotConnectedProjectBillingGateway.class, HttpProjectBillingGateway.class);

    @Test
    @DisplayName("billing base URL이 없으면 연결되지 않은 게이트웨이를 선택한다")
    void selectsNotConnectedGatewayWithoutBaseUrl() {
        runner.run(context -> assertInstanceOf(NotConnectedProjectBillingGateway.class,
                context.getBean(ProjectBillingGateway.class)));
    }

    @Test
    @DisplayName("billing base URL이 있으면 HTTP 게이트웨이를 선택한다")
    void selectsHttpGatewayWithBaseUrl() {
        runner.withPropertyValues("app.billing.base-url=http://localhost:1")
                .run(context -> assertInstanceOf(HttpProjectBillingGateway.class,
                        context.getBean(ProjectBillingGateway.class)));
    }

}

@Configuration
class ProjectBillingTestConfig {
    @Bean
    ConversionService conversionService() { return ApplicationConversionService.getSharedInstance(); }
}
