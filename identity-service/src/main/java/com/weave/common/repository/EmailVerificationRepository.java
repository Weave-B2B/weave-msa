package com.weave.common.repository;

import com.weave.common.entity.EmailVerification;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {
    java.util.List<EmailVerification> findAllByEmailIgnoreCase(String email);
    /** 가장 최근에 보낸 인증번호 (재발송하면 이전 번호는 쓰지 않는다) */
    Optional<EmailVerification> findFirstByEmailOrderByCreatedAtDesc(String email);

    /** 시간당 발송 횟수 제한 */
    long countByEmailAndCreatedAtAfter(String email, OffsetDateTime since);

    Optional<EmailVerification> findByVerificationTokenHash(String verificationTokenHash);
}
