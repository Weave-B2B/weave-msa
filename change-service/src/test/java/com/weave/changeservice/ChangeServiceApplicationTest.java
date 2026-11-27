package com.weave.changeservice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(classes = ChangeServiceApplication.class)
@EnabledIfEnvironmentVariable(named = "WEAVE_DB_TEST", matches = "true")
class ChangeServiceApplicationTest {
    @Test
    @DisplayName("change 스키마 Flyway와 Hibernate 검증으로 앱이 기동한다")
    void contextStartsWithChangeSchema() {
        assertThat(true).isTrue();
    }
}
