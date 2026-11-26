package com.weave.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weave.global.exception.BusinessException;
import com.weave.mail.config.GmailProperties;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class TokenCipherTest {

    static GmailProperties props(String key) {
        return new GmailProperties(true, "cid", "secret", "http://localhost/cb", null, null, null, null, key, "INBOX", null);
    }

    static String key(int fill) {
        byte[] k = new byte[32];
        java.util.Arrays.fill(k, (byte) fill);
        return Base64.getEncoder().encodeToString(k);
    }

    @Test
    void 암호화한_토큰을_복호화하면_원문이_나오고_매번_다른_값으로_저장된다() {
        TokenCipher cipher = new TokenCipher(props(key(1)));

        String a = cipher.encrypt("1//refresh-token");
        String b = cipher.encrypt("1//refresh-token");

        assertThat(a).isNotEqualTo(b).doesNotContain("refresh-token");
        assertThat(cipher.decrypt(a)).isEqualTo("1//refresh-token");
    }

    @Test
    void 다른_키로는_복호화할_수_없다() {
        String stored = new TokenCipher(props(key(1))).encrypt("token");

        assertThatThrownBy(() -> new TokenCipher(props(key(2))).decrypt(stored))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 키가_없으면_미설정_오류() {
        assertThatThrownBy(() -> new TokenCipher(props(null)).encrypt("token"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void 키가_32바이트가_아니면_거절한다() {
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new TokenCipher(props(shortKey)).encrypt("token"))
                .isInstanceOf(IllegalStateException.class);
    }
}
