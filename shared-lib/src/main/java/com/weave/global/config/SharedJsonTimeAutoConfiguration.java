package com.weave.global.config;

import com.fasterxml.jackson.core.JsonGenerator;
import java.util.TimeZone;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/**
 * 모놀리스 application.yml의 spring.jackson.time-zone,
 * spring.jackson.generator.write-bigdecimal-as-plain,
 * spring.jpa.properties.hibernate.jdbc.time_zone과 같은 공통 설정이다.
 * 서비스 설정이 있으면 Spring Boot 기본 customizer와 Hibernate 설정이 나중에 적용되어 덮어쓴다.
 */
@AutoConfiguration
public class SharedJsonTimeAutoConfiguration {

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    Jackson2ObjectMapperBuilderCustomizer sharedJsonCustomizer() {
        return builder -> builder
                .timeZone(TimeZone.getTimeZone("UTC"))
                .featuresToEnable(JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN);
    }

    @Bean
    @ConditionalOnClass(name = "org.hibernate.Session")
    HibernatePropertiesCustomizer sharedHibernatePropertiesCustomizer() {
        return properties -> properties.putIfAbsent("hibernate.jdbc.time_zone", "UTC");
    }
}
