package com.weave.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 이메일 가입 인증. 6자리 인증번호를 메일로 보내고, 맞게 입력하면 가입용 일회용 토큰을 발급한다.
 * 인증번호와 토큰은 SHA-256 해시만 저장한다.
 */
@Entity
@Table(name = "email_verification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EmailVerification {

    @Id
    @Column(name = "email_verification_id", nullable = false, updatable = false)
    private UUID emailVerificationId;

    @Column(name = "email", nullable = false, length = 320, updatable = false)
    private String email;

    @Column(name = "code_hash", nullable = false, length = 64, updatable = false)
    private String codeHash;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "code_expires_at", nullable = false, updatable = false)
    private OffsetDateTime codeExpiresAt;

    @Column(name = "verified_at")
    private OffsetDateTime verifiedAt;

    @Column(name = "verification_token_hash", length = 64, unique = true)
    private String verificationTokenHash;

    @Column(name = "token_expires_at")
    private OffsetDateTime tokenExpiresAt;

    @Column(name = "consumed_at")
    private OffsetDateTime consumedAt;

    public static EmailVerification issue(String email, String codeHash, OffsetDateTime now, OffsetDateTime codeExpiresAt) {
        EmailVerification verification = new EmailVerification();
        verification.emailVerificationId = UUID.randomUUID();
        verification.email = email;
        verification.codeHash = codeHash;
        verification.attemptCount = 0;
        verification.createdAt = now;
        verification.codeExpiresAt = codeExpiresAt;
        return verification;
    }

    /** 아직 인증 전이고, 유효 시간과 시도 횟수가 남아 있으면 인증번호를 확인할 수 있다 */
    public boolean canTryCode(OffsetDateTime now, int maxAttempts) {
        return verifiedAt == null && attemptCount < maxAttempts && codeExpiresAt.isAfter(now);
    }

    public void recordFailedAttempt() {
        attemptCount++;
    }

    public void markVerified(String tokenHash, OffsetDateTime now, OffsetDateTime tokenExpiresAt) {
        this.verifiedAt = now;
        this.verificationTokenHash = tokenHash;
        this.tokenExpiresAt = tokenExpiresAt;
    }

    /** 가입에 쓸 수 있는 토큰인지: 인증 완료, 아직 사용 전, 유효 시간 안 */
    public boolean isTokenUsable(OffsetDateTime now) {
        return verifiedAt != null && consumedAt == null && tokenExpiresAt != null && tokenExpiresAt.isAfter(now);
    }

    public void consume(OffsetDateTime now) {
        this.consumedAt = now;
    }
}
