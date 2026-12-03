package com.weave.changeservice;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

/** 배포 환경변수 CORS_ALLOWED_ORIGINS가 공통 보안 설정(app.cors.allowed-origins)에 연결되는지 확인한다. */
class CorsPropertyBindingTest {

    @Test
    void corsAllowedOriginsEnvironmentVariableBindsToSharedSecurityProperty() throws Exception {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("deploy-env",
                Map.of("CORS_ALLOWED_ORIGINS", "https://weave.example")));
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(source -> environment.getPropertySources().addLast(source));

        assertThat(environment.getProperty("app.cors.allowed-origins")).isEqualTo("https://weave.example");
    }

    @Test
    void corsAllowedOriginsDefaultsToLocalFrontendWithoutEnvironmentVariable() throws Exception {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(source -> environment.getPropertySources().addLast(source));

        assertThat(environment.getProperty("app.cors.allowed-origins"))
                .isEqualTo("http://localhost:5173,http://localhost:3000");
    }
}
