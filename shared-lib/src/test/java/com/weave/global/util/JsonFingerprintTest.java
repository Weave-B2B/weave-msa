package com.weave.global.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class JsonFingerprintTest {
    @Test
    @DisplayName("숫자 표현과 객체 키 순서가 달라도 같은 해시를 만든다")
    void canonicalizesNumbersAndObjectKeyOrder() {
        assertThat(JsonFingerprint.hash(Map.of("b", 1.0, "a", 2)))
                .isEqualTo(JsonFingerprint.hash(Map.of("a", 2.0, "b", 1)));
    }
}
