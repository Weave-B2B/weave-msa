package com.weave.mail.service;

import com.weave.changerequest.entity.RequestSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import static org.assertj.core.api.Assertions.*;

class MailMaskingSnapshotTest {
    @Test
    void storeOnceAndDiscardUnexpectedPayloads() {
        for (var status : new String[]{"HELD", "UNKNOWN", "OFF", "CHECKED", "INVALID"}) {
            var source = BeanUtils.instantiateClass(RequestSource.class);
            source.recordMailMasking(status, "must not be stored");
            assertThat(source.getMailMaskedBody()).isNull();
        }
        var source = BeanUtils.instantiateClass(RequestSource.class);
        source.recordMailMasking("MASKED", "[PERSON]");
        assertThat(source.getMailMaskedBody()).isEqualTo("[PERSON]");
        assertThatThrownBy(() -> source.recordMailMasking("MASKED", "replacement"))
                .isInstanceOf(IllegalStateException.class);
    }
}
