package com.weave.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.TimeZone;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.FilteredClassLoader;

class SharedJsonTimeAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    JacksonAutoConfiguration.class,
                    SharedJsonTimeAutoConfiguration.class));
    private TimeZone originalTimeZone;

    @BeforeEach
    void rememberDefaultTimeZone() {
        originalTimeZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
    }

    @AfterEach
    void restoreDefaultTimeZone() {
        TimeZone.setDefault(originalTimeZone);
    }

    @Test
    @DisplayName("BigDecimal의 불필요한 소수점과 지수 표기를 제거한다")
    void serializesBigDecimalAsPlainNumber() {
        runner.run(context -> assertThat(context.getBean(ObjectMapper.class)
                .writeValueAsString(new BigDecimal("450000.00").stripTrailingZeros()))
                .isEqualTo("450000"));
    }

    @Test
    @DisplayName("OffsetDateTime과 Instant를 UTC Z 표기로 직렬화한다")
    void serializesJavaTimeAsUtc() throws Exception {
        runner.run(context -> {
            ObjectMapper mapper = context.getBean(ObjectMapper.class);
            assertThat(mapper.writeValueAsString(OffsetDateTime.of(
                    2026, 12, 3, 9, 0, 0, 0, ZoneOffset.ofHours(9))))
                    .isEqualTo("\"2026-12-03T00:00:00Z\"");
            assertThat(mapper.writeValueAsString(Instant.parse("2026-12-03T00:00:00Z")))
                    .isEqualTo("\"2026-12-03T00:00:00Z\"");
        });
    }

    @Test
    @DisplayName("Date 타입도 UTC 기준으로 직렬화한다")
    void serializesDateAsUtc() throws Exception {
        runner.run(context -> assertThat(context.getBean(ObjectMapper.class)
                .writeValueAsString(new Date(0)))
                .contains("1970-01-01T00:00:00.000+00:00"));
    }

    @Test
    @DisplayName("Hibernate 시간대 기본값을 UTC로 넣고 기존 값은 유지한다")
    void customizesHibernateTimeZoneWithoutOverwritingExistingValue() {
        runner.run(context -> {
            HibernatePropertiesCustomizer customizer = context.getBean(HibernatePropertiesCustomizer.class);
            Map<String, Object> defaults = new HashMap<>();
            customizer.customize(defaults);
            assertThat(defaults).containsEntry("hibernate.jdbc.time_zone", "UTC");

            Map<String, Object> existing = new HashMap<>();
            existing.put("hibernate.jdbc.time_zone", "Asia/Seoul");
            customizer.customize(existing);
            assertThat(existing).containsEntry("hibernate.jdbc.time_zone", "Asia/Seoul");
        });
    }

    @Test
    @DisplayName("Hibernate가 classpath에 없으면 customizer 빈을 만들지 않는다")
    void doesNotRegisterHibernateCustomizerWithoutHibernate() {
        runner.withClassLoader(new FilteredClassLoader("org.hibernate"))
                .run(context -> assertThat(context).doesNotHaveBean(HibernatePropertiesCustomizer.class));
    }

    @Test
    @DisplayName("Jackson 프로퍼티가 공통 기본값보다 우선한다")
    void servicePropertiesOverrideSharedDefaults() {
        runner.withPropertyValues(
                        "spring.jackson.time-zone=Asia/Tokyo",
                        "spring.jackson.generator.write-bigdecimal-as-plain=false")
                .run(context -> {
                    ObjectMapper mapper = context.getBean(ObjectMapper.class);
                    assertThat(mapper.writeValueAsString(new Date(0)))
                            .contains("1970-01-01T09:00:00.000+09:00");
                    assertThat(mapper.writeValueAsString(new BigDecimal("450000.00").stripTrailingZeros()))
                            .isEqualTo("4.5E+5");
                });
    }
}
