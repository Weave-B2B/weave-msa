package com.weave.common.service;

import com.weave.common.entity.EmailVerification;
import com.weave.common.exception.CommonErrorCode;
import com.weave.common.repository.AppUserRepository;
import com.weave.common.repository.EmailVerificationRepository;
import com.weave.global.exception.BusinessException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 이메일 가입 인증: ① 6자리 인증번호 메일 발송 → ② 인증번호 확인 후 가입용 일회용 토큰 발급 → ③ 가입할 때 토큰 소비.
 * 인증번호와 토큰은 SHA-256 해시로만 저장한다.
 */
@Service
public class EmailVerificationService {

    static final Duration CODE_TTL = Duration.ofMinutes(10);
    static final Duration TOKEN_TTL = Duration.ofMinutes(30);
    static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    static final int HOURLY_SEND_LIMIT = 5;
    static final int MAX_CODE_ATTEMPTS = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final EmailVerificationRepository verificationRepository;
    private final AppUserRepository appUserRepository;
    private final AuthMailService mailService;
    private final Clock clock;

    public EmailVerificationService(EmailVerificationRepository verificationRepository,
                                    AppUserRepository appUserRepository,
                                    AuthMailService mailService,
                                    Clock clock) {
        this.verificationRepository = verificationRepository;
        this.appUserRepository = appUserRepository;
        this.mailService = mailService;
        this.clock = clock;
    }

    /** 인증번호를 새로 만들어 메일로 보낸다. 메일 발송이 실패하면 기록도 남기지 않는다(트랜잭션 롤백). */
    @Transactional
    public void sendCode(String name, String email) {
        String normalized = normalize(email);
        if (!appUserRepository.findAllByEmailIgnoreCase(normalized).isEmpty()) {
            throw new BusinessException(CommonErrorCode.AUTH_EMAIL_ALREADY_REGISTERED);
        }
        OffsetDateTime now = OffsetDateTime.now(clock);
        verificationRepository.findFirstByEmailOrderByCreatedAtDesc(normalized)
                .filter(latest -> latest.getCreatedAt().isAfter(now.minus(RESEND_COOLDOWN)))
                .ifPresent(latest -> { throw new BusinessException(CommonErrorCode.AUTH_EMAIL_VERIFICATION_COOLDOWN); });
        if (verificationRepository.countByEmailAndCreatedAtAfter(normalized, now.minusHours(1)) >= HOURLY_SEND_LIMIT) {
            throw new BusinessException(CommonErrorCode.AUTH_EMAIL_VERIFICATION_LIMIT_EXCEEDED);
        }
        String code = "%06d".formatted(RANDOM.nextInt(1_000_000));
        verificationRepository.save(EmailVerification.issue(normalized, codeHash(normalized, code), now, now.plus(CODE_TTL)));
        mailService.sendVerificationCode(normalized, name.trim(), code, CODE_TTL.toMinutes());
    }

    /**
     * 가장 최근 인증번호와 비교한다. 틀리면 시도 횟수를 늘리고(롤백하지 않음), 맞으면 가입용 토큰을 발급한다.
     * 재발송하면 이전 인증번호는 더 이상 확인하지 않는다.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public ConfirmedVerification confirm(String email, String code) {
        String normalized = normalize(email);
        OffsetDateTime now = OffsetDateTime.now(clock);
        EmailVerification latest = verificationRepository.findFirstByEmailOrderByCreatedAtDesc(normalized)
                .filter(verification -> verification.canTryCode(now, MAX_CODE_ATTEMPTS))
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_EMAIL_VERIFICATION_CODE_EXPIRED));
        if (!MessageDigest.isEqual(latest.getCodeHash().getBytes(StandardCharsets.UTF_8),
                codeHash(normalized, code.trim()).getBytes(StandardCharsets.UTF_8))) {
            latest.recordFailedAttempt();
            verificationRepository.save(latest);
            throw new BusinessException(CommonErrorCode.AUTH_EMAIL_VERIFICATION_CODE_INVALID);
        }
        String token = newToken();
        latest.markVerified(sha256(token), now, now.plus(TOKEN_TTL));
        verificationRepository.save(latest);
        return new ConfirmedVerification(token, TOKEN_TTL.toSeconds());
    }

    /** 가입할 때 호출: 같은 이메일로 인증을 마친, 아직 쓰지 않은 토큰이면 사용 처리한다. */
    @Transactional
    public void consume(String verificationToken, String email) {
        String normalized = normalize(email);
        OffsetDateTime now = OffsetDateTime.now(clock);
        EmailVerification verification = verificationRepository.findByVerificationTokenHash(sha256(verificationToken))
                .filter(found -> found.getEmail().equals(normalized) && found.isTokenUsable(now))
                .orElseThrow(() -> new BusinessException(CommonErrorCode.AUTH_EMAIL_VERIFICATION_REQUIRED));
        verification.consume(now);
        verificationRepository.save(verification);
    }

    public record ConfirmedVerification(String verificationToken, long expiresInSeconds) { }

    static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /** 인증번호는 경우의 수가 적어서 이메일과 묶어 해시한다 (같은 번호라도 사용자마다 해시가 다름) */
    static String codeHash(String email, String code) {
        return sha256(email + ":" + code);
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", ex);
        }
    }
}
