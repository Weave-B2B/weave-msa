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
        List<Attachment> attachments
) {
    public ParsedMail {
        attachments = attachments == null ? List.of() : List.copyOf(attachments);
    }

    /**
     * 첨부파일. 큰 파일은 attachmentId로 따로 받고, 작은 파일은 data(base64url)로 바로 온다
     */
    public record Attachment(String filename, String mimeType, String attachmentId, String data, long size) {}
}
