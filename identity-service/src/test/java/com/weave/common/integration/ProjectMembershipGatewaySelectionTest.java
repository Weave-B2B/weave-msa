package com.weave.common.integration;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.ConversionService;

class ProjectMembershipGatewaySelectionTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(TestConfig.class, NotConnectedProjectMembershipGateway.class, HttpProjectMembershipGateway.class);
    @Test @DisplayName("project 주소가 없으면 연결되지 않은 게이트웨이를 선택한다") void selectsFallback() { runner.run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertInstanceOf(NotConnectedProjectMembershipGateway.class, c.getBean(ProjectMembershipGateway.class)); }); }
    @Test @DisplayName("project 주소가 있으면 HTTP 게이트웨이를 선택한다") void selectsHttp() { runner.withPropertyValues("app.project.base-url=http://localhost:1").run(c -> { org.assertj.core.api.Assertions.assertThat(c).hasNotFailed(); assertInstanceOf(HttpProjectMembershipGateway.class, c.getBean(ProjectMembershipGateway.class)); }); }
}

@Configuration
class TestConfig {
    @Bean
    ConversionService conversionService() { return ApplicationConversionService.getSharedInstance(); }
}
