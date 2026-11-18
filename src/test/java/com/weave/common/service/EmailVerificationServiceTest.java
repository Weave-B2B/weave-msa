package com.weave.common.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.common.entity.AppUser;
import com.weave.common.entity.EmailVerification;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.EmailVerificationRepository;
import com.weave.global.exception.BusinessException;
import com.weave.global.exception.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class EmailVerificationServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-17T09:00:00Z");
    private static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);

    private final EmailVerificationRepository verifications = mock(EmailVerificationRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final AuthMailService mail = mock(AuthMailService.class);
    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        service = new EmailVerificationService(verifications, users, mail, Clock.fixed(NOW, ZoneOffset.UTC));
        when(users.findAllByEmailIgnoreCase(anyString())).thenReturn(List.of());
        when(verifications.findFirstByEmailOrderByCreatedAtDesc(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void 인증번호는_6자리로_메일에_보내고_DB에는_해시만_저장한다() {
        service.sendCode("사용자", " USER@Example.com ");

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mail).sendVerificationCode(eq("user@example.com"), eq("사용자"), code.capture(), eq(10L));
        assertThat(code.getValue()).matches("\\d{6}");
        ArgumentCaptor<EmailVerification> saved = ArgumentCaptor.forClass(EmailVerification.class);
        verify(verifications).save(saved.capture());
        assertThat(saved.getValue().getCodeHash())
                .isNotEqualTo(code.getValue())
                .isEqualTo(EmailVerificationService.codeHash("user@example.com", code.getValue()));
        assertThat(saved.getValue().getCodeExpiresAt()).isEqualTo(NOW_UTC.plusMinutes(10));
    }

    @Test
    void 이미_가입된_이메일이면_메일을_보내지_않는다() {
        when(users.findAllByEmailIgnoreCase("user@example.com"))
                .thenReturn(List.of(AppUser.newPasswordUser("사용자", "user@example.com", "hash")));

        assertError(() -> service.sendCode("사용자", "user@example.com"), CommonErrorCode.AUTH_EMAIL_ALREADY_REGISTERED);
        verify(mail, never()).sendVerificationCode(anyString(), anyString(), anyString(), anyLong());
    }

    @Test
    void 일분_안에_다시_요청하면_거부한다() {
        when(verifications.findFirstByEmailOrderByCreatedAtDesc("user@example.com"))
                .thenReturn(Optional.of(issued("123456", NOW_UTC.minusSeconds(30))));

        assertError(() -> service.sendCode("사용자", "user@example.com"), CommonErrorCode.AUTH_EMAIL_VERIFICATION_COOLDOWN);
    }

    @Test
    void 한시간에_5번을_넘기면_거부한다() {
        when(verifications.countByEmailAndCreatedAtAfter(eq("user@example.com"), any())).thenReturn(5L);

        assertError(() -> service.sendCode("사용자", "user@example.com"), CommonErrorCode.AUTH_EMAIL_VERIFICATION_LIMIT_EXCEEDED);
    }

    @Test
    void 인증번호가_맞으면_가입용_토큰을_발급하고_해시로_저장한다() {
        EmailVerification latest = issued("123456", NOW_UTC.minusMinutes(1));
        when(verifications.findFirstByEmailOrderByCreatedAtDesc("user@example.com")).thenReturn(Optional.of(latest));

        EmailVerificationService.ConfirmedVerification confirmed = service.confirm("user@example.com", "123456");

        assertThat(confirmed.verificationToken()).isNotBlank();
        assertThat(confirmed.expiresInSeconds()).isEqualTo(1800);
        assertThat(latest.getVerificationTokenHash()).isEqualTo(EmailVerificationService.sha256(confirmed.verificationToken()));
        assertThat(latest.isTokenUsable(NOW_UTC)).isTrue();
    }

    @Test
    void 인증번호가_틀리면_시도_횟수를_늘리고_5번_틀리면_만료된다() {
        EmailVerification latest = issued("123456", NOW_UTC.minusMinutes(1));
        when(verifications.findFirstByEmailOrderByCreatedAtDesc("user@example.com")).thenReturn(Optional.of(latest));

        for (int i = 0; i < 5; i++) {
            assertError(() -> service.confirm("user@example.com", "000000"), CommonErrorCode.AUTH_EMAIL_VERIFICATION_CODE_INVALID);
        }
        assertThat(latest.getAttemptCount()).isEqualTo(5);
        // 횟수를 넘긴 뒤에는 맞는 번호여도 받지 않는다
        assertError(() -> service.confirm("user@example.com", "123456"), CommonErrorCode.AUTH_EMAIL_VERIFICATION_CODE_EXPIRED);
    }

    @Test
    void 십분이_지난_인증번호는_만료된다() {
        when(verifications.findFirstByEmailOrderByCreatedAtDesc("user@example.com"))
                .thenReturn(Optional.of(issued("123456", NOW_UTC.minusMinutes(11))));

        assertError(() -> service.confirm("user@example.com", "123456"), CommonErrorCode.AUTH_EMAIL_VERIFICATION_CODE_EXPIRED);
    }

    @Test
    void 가입_토큰은_같은_이메일로_한_번만_쓸_수_있다() {
        EmailVerification verified = issued("123456", NOW_UTC.minusMinutes(1));
        verified.markVerified(EmailVerificationService.sha256("token"), NOW_UTC, NOW_UTC.plusMinutes(30));
        when(verifications.findByVerificationTokenHash(EmailVerificationService.sha256("token"))).thenReturn(Optional.of(verified));

        assertError(() -> service.consume("token", "other@example.com"), CommonErrorCode.AUTH_EMAIL_VERIFICATION_REQUIRED);
        service.consume("token", "USER@example.com");
        assertError(() -> service.consume("token", "user@example.com"), CommonErrorCode.AUTH_EMAIL_VERIFICATION_REQUIRED);
    }

    private static EmailVerification issued(String code, OffsetDateTime createdAt) {
        return EmailVerification.issue("user@example.com", EmailVerificationService.codeHash("user@example.com", code),
                createdAt, createdAt.plusMinutes(10));
    }

    private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode expected) {
        assertThatThrownBy(call)
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(expected);
    }
}
