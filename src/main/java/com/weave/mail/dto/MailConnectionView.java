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
        OffsetDateTime createdAt
) {
    public static MailConnectionView from(MailConnection c, OffsetDateTime now) {
        boolean watching = c.isActive() && c.getWatchExpiresAt() != null && c.getWatchExpiresAt().isAfter(now);
        return new MailConnectionView(c.getMailConnectionId(), c.getEmailAddress(), c.getConnectionStatus().name(),
                watching, c.getWatchExpiresAt(), c.getLastSyncedAt(), c.getCreatedAt());
    }
}
