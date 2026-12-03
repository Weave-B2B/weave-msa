package com.weave.mail.dto;

import com.weave.mail.entity.MailConnection;
import java.time.OffsetDateTime;
import java.util.UUID;

/** 연결 상태 조회 응답. 토큰 값은 내보내지 않는다 */
public record MailConnectionView(
        UUID mailConnectionId,
        String emailAddress,
        String connectionStatus,
        boolean watching,
        OffsetDateTime watchExpiresAt,
        OffsetDateTime lastSyncedAt,
        OffsetDateTime createdAt,
        // refresh token 만료 예정 시각. 유효 일수 설정이 없으면(정식 게시 앱) null
        OffsetDateTime tokenExpiresAt,
        boolean canCompose
) {
    public static MailConnectionView from(MailConnection c, OffsetDateTime now, Integer tokenTtlDays) {
        boolean watching = c.isActive() && c.getWatchExpiresAt() != null && c.getWatchExpiresAt().isAfter(now);
        OffsetDateTime tokenExpiresAt = tokenTtlDays == null || c.getTokenIssuedAt() == null
                ? null : c.getTokenIssuedAt().plusDays(tokenTtlDays);
        return new MailConnectionView(c.getMailConnectionId(), c.getEmailAddress(), c.getConnectionStatus().name(),
                watching, c.getWatchExpiresAt(), c.getLastSyncedAt(), c.getCreatedAt(), tokenExpiresAt,
                c.canCompose() && (tokenExpiresAt == null || tokenExpiresAt.isAfter(now)));
    }
}
