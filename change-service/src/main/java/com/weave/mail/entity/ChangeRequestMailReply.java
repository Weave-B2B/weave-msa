package com.weave.mail.entity;

import jakarta.persistence.*;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(
        name = "change_request_mail_reply",
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_change_request_mail_reply_idempotency",
                        columnNames = {"change_request_id", "idempotency_key"}
                )
        }
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeRequestMailReply {

    public enum Status {
        SENDING,
        SENT,
        FAILED
    }

    @Id
    @Column(name = "mail_reply_id", nullable = false, updatable = false)
    private UUID mailReplyId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "change_request_id", nullable = false, updatable = false)
    private UUID changeRequestId;

    @Column(name = "sender_member_id", nullable = false, updatable = false)
    private UUID senderMemberId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 100)
    private String idempotencyKey;

    @Column(name = "from_email", length = 320)
    private String fromEmail;

    @Column(name = "recipient_email", nullable = false, length = 320)
    private String recipientEmail;

    @Column(name = "subject", nullable = false, length = 300)
    private String subject;

    @Column(name = "body", columnDefinition = "text")
    private String body;

    @Column(name = "gmail_message_id", length = 255)
    private String gmailMessageId;

    @Column(name = "gmail_thread_id", length = 255)
    private String gmailThreadId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private Status status;

    @Column(name = "error_code", length = 100)
    private String errorCode;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "sent_at")
    private OffsetDateTime sentAt;

    public static ChangeRequestMailReply startSending(
            UUID projectId,
            UUID changeRequestId,
            UUID senderMemberId,
            String idempotencyKey,
            String recipientEmail,
            String subject,
            OffsetDateTime now
    ) {
        ChangeRequestMailReply entity = new ChangeRequestMailReply();
        entity.mailReplyId = UUID.randomUUID();
        entity.projectId = projectId;
        entity.changeRequestId = changeRequestId;
        entity.senderMemberId = senderMemberId;
        entity.idempotencyKey = idempotencyKey;
        entity.recipientEmail = recipientEmail;
        entity.subject = subject;
        entity.status = Status.SENDING;
        entity.createdAt = now;
        return entity;
    }

    public void markRetrySending(String recipientEmail, String subject) {
        this.recipientEmail = recipientEmail;
        this.subject = subject;
        this.status = Status.SENDING;
        this.errorCode = null;
    }

    /** 발송한 본문 (발송 성공 뒤 기록). 완료 후 고객 회신으로 만든 새 요청의 분석 맥락에 쓴다 */
    public void recordBody(String body) {
        this.body = body;
    }

    public void markSent(String fromEmail, String gmailMessageId, String gmailThreadId, OffsetDateTime sentAt) {
        this.fromEmail = fromEmail;
        this.gmailMessageId = gmailMessageId;
        this.gmailThreadId = gmailThreadId;
        this.status = Status.SENT;
        this.errorCode = null;
        this.sentAt = sentAt;
    }

    public void markFailed(String errorCode) {
        this.status = Status.FAILED;
        this.errorCode = errorCode;
    }
}
