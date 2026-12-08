package com.weave.mail.dto;

import java.util.List;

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
        String bodyText,
        List<Attachment> attachments,
        // 자동 발송·대량 메일 (Auto-Submitted·List-*·Precedence 헤더, noreply 발신자). 의도 분류 없이 제외한다 (#85)
        boolean automated
) {
    public ParsedMail {
        attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }

    public ParsedMail(String messageId, String threadId, String fromEmail, String fromHeader, String toHeader,
                      String subject, OffsetDateTime receivedAt, String bodyText, List<Attachment> attachments) {
        this(messageId, threadId, fromEmail, fromHeader, toHeader, subject, receivedAt, bodyText, attachments, false);
    }

    /**
     * 첨부파일. 큰 파일은 attachmentId로 따로 받고, 작은 파일은 data(base64url)로 바로 온다
     */
    public record Attachment(String filename, String mimeType, String attachmentId, String data, long size) {}
}
