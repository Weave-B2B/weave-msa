package com.weave.project.integration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.ConversionService;

class ProjectGatewaySelectionTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(
            NotConnectedProjectIdentityGateway.class, HttpProjectIdentityGateway.class,
            NotConnectedProjectChangeRequestGateway.class, HttpProjectChangeRequestGateway.class, ProjectGatewayTestConfig.class);
    @Test @DisplayName("identity 주소가 없으면 연결되지 않은 게이트웨이를 선택한다")
    void selectsIdentityFallback() { runner.run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertInstanceOf(NotConnectedProjectIdentityGateway.class, c.getBean(ProjectIdentityGateway.class)); }); }
    @Test @DisplayName("identity 주소가 있으면 HTTP 게이트웨이를 선택한다")
    void selectsIdentityHttp() { runner.withPropertyValues("app.identity.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertInstanceOf(HttpProjectIdentityGateway.class, c.getBean(ProjectIdentityGateway.class)); }); }
    @Test @DisplayName("change 주소가 없으면 연결되지 않은 게이트웨이를 선택한다")
    void selectsChangeFallback() { runner.run(c -> assertInstanceOf(NotConnectedProjectChangeRequestGateway.class, c.getBean(ProjectChangeRequestGateway.class))); }
    @Test @DisplayName("change 주소가 있으면 HTTP 게이트웨이를 선택한다")
    void selectsChangeHttp() { runner.withPropertyValues("app.change.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertInstanceOf(HttpProjectChangeRequestGateway.class, c.getBean(ProjectChangeRequestGateway.class)); }); }
}

@Configuration
class ProjectGatewayTestConfig {
    @Bean
    ConversionService conversionService() { return ApplicationConversionService.getSharedInstance(); }
}
