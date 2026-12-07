package com.weave.common.repository;

import com.weave.common.entity.AuthSession;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuthSessionRepository extends JpaRepository<AuthSession, UUID> {
    List<AuthSession> findAllByUserId(UUID userId);
    Optional<AuthSession> findByRefreshTokenHash(String refreshTokenHash);

    /** 비밀번호를 바꾸면 그 사용자의 모든 로그인 세션을 끝낸다 */
    List<AuthSession> findAllByUserIdAndRevokedAtIsNull(UUID userId);
}
