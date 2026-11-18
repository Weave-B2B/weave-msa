package com.weave.common.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.weave.common.entity.AppUser;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.CompanyMemberRepository;
import com.weave.common.repository.ProjectMemberRepository;
import com.weave.common.security.GoogleIdTokenVerifierService;
import com.weave.global.exception.BusinessException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class PasswordAuthServiceTest {

    private final AppUserRepository users = mock(AppUserRepository.class);
    private final CompanyMemberRepository companyMembers = mock(CompanyMemberRepository.class);
    private final ProjectMemberRepository projectMembers = mock(ProjectMemberRepository.class);
    private final AuthSessionService sessions = mock(AuthSessionService.class);
    private final PasswordEncoder passwords = new BCryptPasswordEncoder();
    private final EmailVerificationService verifications = mock(EmailVerificationService.class);
    private AuthService service;

    @BeforeEach
    void setUp() {
        service = new AuthService(mock(GoogleIdTokenVerifierService.class), sessions, users, companyMembers,
                projectMembers, passwords, verifications);
        when(companyMembers.findAllByUser_UserId(any())).thenReturn(List.of());
        when(sessions.startSession(any(), anyString()))
                .thenReturn(new AuthSessionService.TokenBundle("access-token", 3600, "refresh-token", 1209600));
    }

    @Test
    void 이메일_가입은_인증_토큰을_소비하고_비밀번호를_해시한_뒤_즉시_세션을_발급한다() {
        when(users.findAllByEmailIgnoreCase("user@example.com")).thenReturn(List.of());
        when(users.save(any(AppUser.class))).thenAnswer(invocation -> {
            AppUser user = invocation.getArgument(0);
            ReflectionTestUtils.setField(user, "userId", UUID.randomUUID());
            return user;
        });
        when(companyMembers.findAllByUserIsNullAndMemberEmailIgnoreCase("user@example.com")).thenReturn(List.of());

        AuthService.LoginResult result = service.registerWithPassword("사용자", " USER@example.com ", "Passw0rd!123", "verified-token");

        assertThat(result.response().accessToken()).isEqualTo("access-token");
        verify(verifications).consume("verified-token", "user@example.com");
        org.mockito.ArgumentCaptor<AppUser> saved = org.mockito.ArgumentCaptor.forClass(AppUser.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getPasswordHash()).isNotEqualTo("Passw0rd!123");
        assertThat(passwords.matches("Passw0rd!123", saved.getValue().getPasswordHash())).isTrue();
    }

    @Test
    void 이메일_인증_토큰이_유효하지_않으면_가입하지_않는다() {
        when(users.findAllByEmailIgnoreCase("user@example.com")).thenReturn(List.of());
        org.mockito.Mockito.doThrow(new BusinessException(CommonErrorCode.AUTH_EMAIL_VERIFICATION_REQUIRED))
                .when(verifications).consume("bad-token", "user@example.com");

        assertThatThrownBy(() -> service.registerWithPassword("사용자", "user@example.com", "Passw0rd!123", "bad-token"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(CommonErrorCode.AUTH_EMAIL_VERIFICATION_REQUIRED);
        verify(users, org.mockito.Mockito.never()).save(any(AppUser.class));
    }

    @Test
    void 잘못된_비밀번호는_계정_존재_여부와_관계없이_동일하게_거부한다() {
        AppUser user = AppUser.newPasswordUser("사용자", "user@example.com", passwords.encode("Passw0rd!123"));
        when(users.findByEmailIgnoreCase("user@example.com")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.loginWithPassword("user@example.com", "wrong-password"))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(CommonErrorCode.AUTH_INVALID_CREDENTIALS);
    }
}
