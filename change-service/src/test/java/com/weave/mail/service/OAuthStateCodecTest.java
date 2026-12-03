package com.weave.mail.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.weave.global.exception.BusinessException;
import com.weave.mail.exception.MailErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OAuthStateCodecTest {

    private static final Instant T0 = Instant.parse("2026-11-23T00:00:00Z");
    private final TokenCipher cipher = new TokenCipher(TokenCipherTest.props(TokenCipherTest.key(7)));

    private OAuthStateCodec codecAt(Instant now) {
        return new OAuthStateCodec(cipher, Clock.fixed(now, ZoneOffset.UTC));
    }

    @Test
    void 발급한_state를_검증하면_구성원_ID가_나온다() {
        UUID member = UUID.randomUUID();
        String state = codecAt(T0).issue(member);

        assertThat(codecAt(T0.plusSeconds(60)).verify(state)).isEqualTo(member);
    }

    @Test
    void 추가_동의_state는_연결_ID까지_서명한다() {
        UUID member = UUID.randomUUID();
        UUID connection = UUID.randomUUID();
        String state = codecAt(T0).issueCompose(member, connection);
        var verified = codecAt(T0.plusSeconds(60)).verifyRequest(state);

        assertThat(verified.memberId()).isEqualTo(member);
        assertThat(verified.composeConnectionId()).isEqualTo(connection);
        assertThat(verified.composeUpgrade()).isTrue();
        assertThat(codecAt(T0).verifyRequest(codecAt(T0).issue(member)).composeUpgrade()).isFalse();
        String other = codecAt(T0).issueCompose(member, UUID.randomUUID());
        assertInvalid(() -> codecAt(T0).verifyRequest(other.substring(0, other.indexOf('.')) + state.substring(state.indexOf('.'))));
    }

    @Test
    void 만료된_state는_거절한다() {
        String state = codecAt(T0).issue(UUID.randomUUID());

        assertInvalid(() -> codecAt(T0.plus(OAuthStateCodec.TTL).plusSeconds(1)).verify(state));
    }

    @Test
    void 내용을_바꾼_state는_거절한다() {
        String state = codecAt(T0).issue(UUID.randomUUID());
        String other = codecAt(T0).issue(UUID.randomUUID());
        String forged = other.substring(0, other.indexOf('.')) + state.substring(state.indexOf('.'));

        assertInvalid(() -> codecAt(T0).verify(forged));
    }

    @Test
    void 형식이_틀린_state는_거절한다() {
        assertInvalid(() -> codecAt(T0).verify(null));
        assertInvalid(() -> codecAt(T0).verify("no-dot"));
        assertInvalid(() -> codecAt(T0).verify("%%%.###"));
    }

    private static void assertInvalid(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(MailErrorCode.OAUTH_STATE_INVALID));
    }
}
