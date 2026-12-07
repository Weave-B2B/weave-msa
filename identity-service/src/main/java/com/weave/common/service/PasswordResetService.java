package com.weave.common.service;

import com.weave.common.entity.AppUser;
import com.weave.common.entity.PasswordResetToken;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.PasswordResetTokenRepository;
import com.weave.global.exception.BusinessException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 비밀번호 재설정: 가입한 이메일로 일회용 링크(#/password-new?token=...)를 보내고, 링크의 토큰으로 새 비밀번호를 저장한다.
 * 요청 단계는 가입 여부와 상관없이 같은 응답을 주어 이메일 가입 여부를 드러내지 않는다.
 */
@Service
public class PasswordResetService {

    static final Duration TOKEN_TTL = Duration.ofMinutes(30);
    static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);

    private final PasswordResetTokenRepository tokenRepository;
    private final AppUserRepository appUserRepository;
    private final AuthSessionService authSessionService;
    private final AuthMailService mailService;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final String webBaseUrl;

    public PasswordResetService(PasswordResetTokenRepository tokenRepository,
                                AppUserRepository appUserRepository,
                                AuthSessionService authSessionService,
                                AuthMailService mailService,
                                PasswordEncoder passwordEncoder,
                                Clock clock,
                                @Value("${app.web.base-url:http://localhost:5173}") String webBaseUrl) {
        this.tokenRepository = tokenRepository;
        this.appUserRepository = appUserRepository;
        this.authSessionService = authSessionService;
        this.mailService = mailService;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.webBaseUrl = webBaseUrl.replaceAll("/+$", "");
    }

    /**
     * 이메일/비밀번호 계정이면 재설정 링크를 보낸다. 없는 이메일·Google 계정·1분 안의 재요청은 조용히 넘어간다.
     * 메일 발송이 실패하면 토큰도 남기지 않는다(트랜잭션 롤백).
     */
    @Transactional
    public void request(String email) {
        String normalized = EmailVerificationService.normalize(email);
        AppUser user = appUserRepository.findByEmailIgnoreCase(normalized)
                .filter(AppUser::hasPasswordCredential)
                .orElse(null);
        if (user == null) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        boolean recentlySent = tokenRepository.findFirstByUserIdOrderByCreatedAtDesc(user.getUserId())
                .map(latest -> latest.getCreatedAt().isAfter(now.minus(RESEND_COOLDOWN)))
                .orElse(false);
        if (recentlySent) {
            return;
        }
        String token = EmailVerificationService.newToken();
        tokenRepository.save(PasswordResetToken.issue(user.getUserId(), EmailVerificationService.sha256(token), now, now.plus(TOKEN_TTL)));
        mailService.sendPasswordResetLink(user.getEmail(), webBaseUrl + "/#/password-new?token=" + token, TOKEN_TTL.toMinutes());
    }

    /** 링크의 토큰을 확인하고 비밀번호를 바꾼다. 남은 재설정 링크는 모두 무효로 하고, 모든 기기의 로그인을 끝낸다. */
    @Transactional
    public void confirm(String token, String newPassword) {
        PasswordPolicy.validate(newPassword);
        OffsetDateTime now = OffsetDateTime.now(clock);
        PasswordResetToken resetToken = tokenRepository.findByTokenHash(EmailVerificationService.sha256(token))
                .filter(found -> found.isUsable(now))
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_PASSWORD_RESET_TOKEN_INVALID));
        AppUser user = appUserRepository.findForCredentialUpdate(resetToken.getUserId())
                .filter(AppUser::hasPasswordCredential)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_PASSWORD_RESET_TOKEN_INVALID));

        user.changePassword(passwordEncoder.encode(newPassword));
        appUserRepository.save(user);
        List<PasswordResetToken> pending = tokenRepository.findAllByUserIdAndUsedAtIsNull(user.getUserId());
        pending.forEach(item -> item.markUsed(now));
        tokenRepository.saveAll(pending);
        authSessionService.revokeAllForUser(user.getUserId());
    }
}
