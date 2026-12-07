package com.weave.mail.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * mail_connection — 구성원별 Gmail 연결 (#111).
 * refresh token은 암호화한 값만 보관한다. 연결한 구성원이 자동 수집의 작업 주체(actor)가 된다.
 */
@Entity
@Table(name = "mail_connection")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MailConnection {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "mail_connection_id", nullable = false, updatable = false)
    private UUID mailConnectionId;

    // 연결한 회사 구성원 ID. 엔티티 관계로 매핑하지 않는다.
    @Column(name = "company_member_id", nullable = false, updatable = false)
    private UUID companyMemberId;

    @Column(name = "email_address", nullable = false, length = 320, unique = true)
    private String emailAddress;

    @Column(name = "refresh_token_enc", nullable = false, columnDefinition = "text")
    private String refreshTokenEnc;

    @Column(name = "compose_granted", nullable = false)
    private boolean composeGranted;

    // 마지막으로 반영한 Gmail historyId. 다음 동기화의 시작점
    @Column(name = "last_history_id")
    private Long lastHistoryId;

    // users.watch 만료 시각 (7일). 만료 전에 갱신한다
    @Column(name = "watch_expires_at")
    private OffsetDateTime watchExpiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "connection_status", nullable = false, length = 30)
    private MailConnectionStatus connectionStatus;

    // refresh token을 받은 시각 (연결·재연결). Testing 앱의 토큰 만료 예정 시각 계산에 쓴다
    @Column(name = "token_issued_at")
    private OffsetDateTime tokenIssuedAt;

    @Column(name = "last_synced_at")
    private OffsetDateTime lastSyncedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public static MailConnection connect(UUID companyMemberId, String emailAddress, String refreshTokenEnc,
                                         OffsetDateTime now) {
        MailConnection connection = new MailConnection();
        connection.companyMemberId = companyMemberId;
        connection.emailAddress = normalize(emailAddress);
        connection.refreshTokenEnc = refreshTokenEnc;
        connection.connectionStatus = MailConnectionStatus.ACTIVE;
        connection.tokenIssuedAt = now;
        connection.createdAt = now;
        connection.updatedAt = now;
        return connection;
    }

    /**
     * 재연결: 새 토큰으로 바꾸고 다시 수집한다. historyId는 watch 등록 시 새로 받는다.
     * 해제(REVOKED)된 연결이면 다른 Gmail 주소로 바꿔 연결할 수 있다 (발신자 규칙은 유지).
     */
    public void reconnect(String emailAddress, String refreshTokenEnc, OffsetDateTime now) {
        this.emailAddress = normalize(emailAddress);
        this.refreshTokenEnc = refreshTokenEnc;
        this.connectionStatus = MailConnectionStatus.ACTIVE;
        this.lastHistoryId = null;
        this.composeGranted = false;
        this.tokenIssuedAt = now;
        this.updatedAt = now;
    }

    /** 추가 동의에서는 수집 위치·watch·연결 상태를 초기화하지 않는다. */
    public void upgradeComposePermission(String refreshTokenEnc, OffsetDateTime now) {
        if (!java.util.Objects.equals(this.refreshTokenEnc, refreshTokenEnc)) {
            this.refreshTokenEnc = refreshTokenEnc;
            this.tokenIssuedAt = now;
        }
        this.composeGranted = true;
        this.updatedAt = now;
    }

    public boolean canCompose() {
        return isActive() && composeGranted;
    }

    public void watchRegistered(long historyId, OffsetDateTime expiresAt, OffsetDateTime now) {
        if (this.lastHistoryId == null) {
            this.lastHistoryId = historyId;
        }
        this.watchExpiresAt = expiresAt;
        this.updatedAt = now;
    }

    /** 동기화 결과 반영. historyId는 앞으로만 움직인다 */
    public void synced(long historyId, OffsetDateTime now) {
        if (this.lastHistoryId == null || historyId > this.lastHistoryId) {
            this.lastHistoryId = historyId;
        }
        this.lastSyncedAt = now;
        this.updatedAt = now;
    }

    public void revokeForInactiveMember(OffsetDateTime now) {
        revoke(now); refreshTokenEnc = ""; composeGranted = false;
    }

    public void revoke(OffsetDateTime now) {
        this.connectionStatus = MailConnectionStatus.REVOKED;
        this.watchExpiresAt = null;
        this.updatedAt = now;
    }

    /** Google에서 토큰이 만료·폐기됨. 사용자가 해제한 REVOKED와 구분해 재연결을 안내한다 */
    public void expire(OffsetDateTime now) {
        this.connectionStatus = MailConnectionStatus.EXPIRED;
        this.watchExpiresAt = null;
        this.updatedAt = now;
    }

    public void markError(OffsetDateTime now) {
        this.connectionStatus = MailConnectionStatus.ERROR;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return connectionStatus == MailConnectionStatus.ACTIVE;
    }

    public static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(java.util.Locale.ROOT);
    }
}
