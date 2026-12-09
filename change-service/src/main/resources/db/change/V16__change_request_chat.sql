-- 변경 요청별 읽기 전용 AI 챗봇 스레드 및 메시지 저장
CREATE TABLE chat_thread (
    thread_id           UUID PRIMARY KEY,
    project_id          UUID NOT NULL,
    change_request_id   UUID NOT NULL REFERENCES change_request(change_request_id) ON DELETE CASCADE,
    created_by          UUID NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    updated_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_chat_thread_cr_member UNIQUE (change_request_id, created_by)
);

CREATE INDEX idx_chat_thread_project_cr
    ON chat_thread (project_id, change_request_id);

CREATE TABLE chat_message (
    message_id          UUID PRIMARY KEY,
    thread_id           UUID NOT NULL REFERENCES chat_thread(thread_id) ON DELETE CASCADE,
    review_version_id   UUID,
    baseline_id         UUID,
    role                VARCHAR(20) NOT NULL,
    content             TEXT NOT NULL,
    citations           JSONB NOT NULL DEFAULT '[]'::jsonb,
    metadata            JSONB NOT NULL DEFAULT '{}'::jsonb,
    status              VARCHAR(30) NOT NULL,
    client_message_id   VARCHAR(100),
    created_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_chat_message_client_id UNIQUE (thread_id, client_message_id)
);

CREATE INDEX idx_chat_message_thread_created
    ON chat_message (thread_id, created_at ASC);
