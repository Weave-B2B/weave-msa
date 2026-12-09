-- 질문-답변 직접 연결(reply_to_message_id) 및 턴당 단일 답변 보장
ALTER TABLE chat_message
    ADD COLUMN reply_to_message_id UUID REFERENCES chat_message(message_id) ON DELETE CASCADE;

ALTER TABLE chat_message
    ADD CONSTRAINT uk_chat_message_reply_to UNIQUE (thread_id, reply_to_message_id);
