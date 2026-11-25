package com.weave.common.repository;

import com.weave.common.entity.PasswordResetToken;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, UUID> {
    Optional<PasswordResetToken> findByTokenHash(String tokenHash);

    Optional<PasswordResetToken> findFirstByUserIdOrderByCreatedAtDesc(UUID userId);

    /** 재설정을 마치면 같은 사용자의 남은 링크도 모두 쓸 수 없게 한다 */
    List<PasswordResetToken> findAllByUserIdAndUsedAtIsNull(UUID userId);
}
