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
import com.weave.common.entity.PasswordResetToken;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.PasswordResetTokenRepository;
import com.weave.global.exception.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class PasswordResetServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-17T09:00:00Z");
    private static final OffsetDateTime NOW_UTC = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);

    private final PasswordResetTokenRepository tokens = mock(PasswordResetTokenRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final AuthSessionService sessions = mock(AuthSessionService.class);
    private final AuthMailService mail = mock(AuthMailService.class);
    private final PasswordEncoder passwords = new BCryptPasswordEncoder();
    private PasswordResetService service;
    private AppUser user;

    @BeforeEach
    void setUp() {
        service = new PasswordResetService(tokens, users, sessions, mail, passwords, Clock.fixed(NOW, ZoneOffset.UTC),
                "https://weave.example.com/");
        user = AppUser.newPasswordUser("사용자", "user@example.com", passwords.encode("OldPassw0rd!1"));
        ReflectionTestUtils.setField(user, "userId", UUID.randomUUID());
        when(tokens.findFirstByUserIdOrderByCreatedAtDesc(any())).thenReturn(Optional.empty());
    }

    @Test
    void 가입한_이메일이면_재설정_링크를_보내고_토큰은_해시로_저장한다() {
        when(users.findByEmailIgnoreCase("user@example.com")).thenReturn(Optional.of(user));

        service.request(" User@Example.com ");

        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(mail).sendPasswordResetLink(eq("user@example.com"), link.capture(), eq(30L));
        assertThat(link.getValue()).startsWith("https://weave.example.com/#/password-new?token=");
        String token = link.getValue().substring(link.getValue().indexOf("token=") + 6);
        ArgumentCaptor<PasswordResetToken> saved = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokens).save(saved.capture());
        assertThat(saved.getValue().getTokenHash()).isEqualTo(EmailVerificationService.sha256(token));
    }

    @Test
    void 없는_이메일이나_Google_계정은_조용히_넘어간다() {
        when(users.findByEmailIgnoreCase("none@example.com")).thenReturn(Optional.empty());
        when(users.findByEmailIgnoreCase("google@example.com"))
                .thenReturn(Optional.of(AppUser.newGoogleUser("google:1", "구글", "google@example.com")));

        service.request("none@example.com");
        service.request("google@example.com");

        verify(mail, never()).sendPasswordResetLink(anyString(), anyString(), anyLong());
    }

    @Test
    void 링크로_비밀번호를_바꾸면_남은_링크와_모든_세션을_무효로_한다() {
        PasswordResetToken token = PasswordResetToken.issue(user.getUserId(), EmailVerificationService.sha256("raw"),
                NOW_UTC.minusMinutes(5), NOW_UTC.plusMinutes(25));
        when(tokens.findByTokenHash(EmailVerificationService.sha256("raw"))).thenReturn(Optional.of(token));
        when(users.findForCredentialUpdate(user.getUserId())).thenReturn(Optional.of(user));
        when(tokens.findAllByUserIdAndUsedAtIsNull(user.getUserId())).thenReturn(List.of(token));

        service.confirm("raw", "NewPassw0rd!2");

        assertThat(passwords.matches("NewPassw0rd!2", user.getPasswordHash())).isTrue();
        assertThat(token.isUsable(NOW_UTC)).isFalse();
        verify(sessions).revokeAllForUser(user.getUserId());
    }

    @Test
    void 만료되었거나_사용한_링크는_거부한다() {
        PasswordResetToken expired = PasswordResetToken.issue(user.getUserId(), EmailVerificationService.sha256("old"),
                NOW_UTC.minusMinutes(40), NOW_UTC.minusMinutes(10));
        when(tokens.findByTokenHash(EmailVerificationService.sha256("old"))).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> service.confirm("old", "NewPassw0rd!2"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(CommonErrorCode.AUTH_PASSWORD_RESET_TOKEN_INVALID);
        verify(sessions, never()).revokeAllForUser(any());
    }
}
