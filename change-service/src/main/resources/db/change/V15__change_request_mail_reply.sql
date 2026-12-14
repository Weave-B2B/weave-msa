-- 변경 요청별 고객 회신 메일 발송 이력 및 중복 발송 방지(idempotency_key)
CREATE TABLE change_request_mail_reply (
    mail_reply_id       UUID PRIMARY KEY,
    project_id          UUID NOT NULL,
    change_request_id   UUID NOT NULL REFERENCES change_request(change_request_id),
    sender_member_id    UUID NOT NULL,
    idempotency_key     VARCHAR(100) NOT NULL,
    from_email          VARCHAR(320),
    recipient_email     VARCHAR(320) NOT NULL,
    subject             VARCHAR(300) NOT NULL,
    gmail_message_id    VARCHAR(255),
    gmail_thread_id     VARCHAR(255),
    status              VARCHAR(30) NOT NULL,
    error_code          VARCHAR(100),
    created_at          TIMESTAMPTZ NOT NULL,
    sent_at             TIMESTAMPTZ,
    CONSTRAINT uk_change_request_mail_reply_idempotency UNIQUE (change_request_id, idempotency_key)
);

CREATE INDEX idx_change_request_mail_reply_cr
    ON change_request_mail_reply (change_request_id, created_at DESC);
