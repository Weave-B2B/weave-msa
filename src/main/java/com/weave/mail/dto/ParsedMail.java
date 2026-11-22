package com.weave.mail.dto;

import java.time.OffsetDateTime;

/** Gmail 메시지에서 꺼낸 수집용 값. fromEmail은 소문자 */
public record ParsedMail(
        String messageId,
        String threadId,
        String fromEmail,
        String fromHeader,
        String toHeader,
        String subject,
        OffsetDateTime receivedAt,
        String bodyText
) {
}
