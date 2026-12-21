package com.weave.changerequest.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class RequestItemOrderTest {
    @Test
    void 같은_묶음의_항목은_입력_순서대로_시각이_늘어난다() {
        var base = OffsetDateTime.of(2026, 12, 21, 3, 22, 30, 123_786_000, ZoneOffset.UTC);
        assertThat(RequestItemOrder.at(base, 0)).isEqualTo(base);
        assertThat(RequestItemOrder.at(base, 1)).isAfter(RequestItemOrder.at(base, 0));
        assertThat(RequestItemOrder.at(base, 2)).isEqualTo(base.plusNanos(2_000));
    }
}
