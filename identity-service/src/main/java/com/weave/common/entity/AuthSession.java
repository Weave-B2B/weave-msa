package com.weave.common.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Server-side refresh session. Only a SHA-256 hash of the opaque refresh token is stored. */
@Entity
@Table(name = "auth_session")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuthSession {

    @Id
    @Column(name = "session_id", nullable = false, updatable = false)
    private UUID sessionId;

    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    @Column(name = "user_email", length = 320)
    private String userEmail;

    @Column(name = "refresh_token_hash", nullable = false, unique = true, length = 64)
    private String refreshTokenHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    @Column(name = "revoked_at")
    private OffsetDateTime revokedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    public static AuthSession create(UUID sessionId, UUID userId, String refreshTokenHash,
                                     String userEmail, OffsetDateTime createdAt, OffsetDateTime expiresAt) {
        AuthSession session = new AuthSession();
        session.sessionId = sessionId;
        session.userId = userId;
        session.userEmail = userEmail;
        session.refreshTokenHash = refreshTokenHash;
        session.createdAt = createdAt;
        session.expiresAt = expiresAt;
        return session;
    }

    public void rotateRefreshToken(String newHash, OffsetDateTime newExpiry) {
        if (revokedAt != null) {
            throw new IllegalStateException("로그아웃된 세션은 갱신할 수 없습니다.");
        }
        this.refreshTokenHash = newHash;
        this.expiresAt = newExpiry;
    }

    public void anonymizeUserEmail() { userEmail = null; }

    public void revoke() {
        if (revokedAt == null) {
            this.revokedAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
    }

    public boolean isActiveAt(OffsetDateTime now) {
        return revokedAt == null && expiresAt != null && expiresAt.isAfter(now);
    }
}
