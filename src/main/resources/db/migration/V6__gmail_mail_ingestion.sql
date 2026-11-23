-- Gmail 자동 수집(#111): 지정 발신자에게서 받은 메일을 변경 요청 원문으로 저장하고 Agent 1을 자동 실행한다.
--
-- 메일 본문은 기존 원문 테이블 request_source(request_channel = 'GMAIL_AUTO')에 저장한다.
-- 원문 테이블에는 중복 수집 방지와 같은 스레드(회신) 연결에 쓰는 Gmail ID 두 개만 추가한다.
-- 수동 등록 원문은 두 컬럼이 NULL이다. PostgreSQL UNIQUE는 NULL을 여러 개 허용한다.
--
-- V5(#59 계산 스냅샷)는 별도 PR이다. 이 파일은 V5의 객체에 의존하지 않는다.

-- 1) 원문의 Gmail 메시지·스레드 ID
ALTER TABLE public.request_source ADD COLUMN external_message_id varchar(255);
ALTER TABLE public.request_source ADD COLUMN external_thread_id  varchar(255);
ALTER TABLE public.request_source
    ADD CONSTRAINT uk_request_source_external_message UNIQUE (external_message_id);
-- 회신이 오면 같은 스레드의 기존 변경 요청을 찾는다
CREATE INDEX idx_request_source_external_thread ON public.request_source USING btree (external_thread_id);
-- Agent 1이 만든 원문 요약(1~3문장). 원문은 그대로 두고 요약만 따로 저장한다. 회신 분석의 이전 메일 맥락으로 쓴다
ALTER TABLE public.request_source ADD COLUMN summary text;

-- 2) 구성원별 Gmail 연결. refresh token은 애플리케이션에서 암호화한 값만 저장한다
CREATE TABLE public.mail_connection (
    mail_connection_id uuid NOT NULL,
    company_member_id  uuid NOT NULL,
    email_address      character varying(320) NOT NULL,
    refresh_token_enc  text NOT NULL,
    last_history_id    bigint,
    watch_expires_at   timestamp(6) with time zone,
    connection_status  character varying(30) NOT NULL,
    last_synced_at     timestamp(6) with time zone,
    created_at         timestamp(6) with time zone NOT NULL,
    updated_at         timestamp(6) with time zone NOT NULL,
    CONSTRAINT mail_connection_pkey PRIMARY KEY (mail_connection_id),
    CONSTRAINT uk_mail_connection_email UNIQUE (email_address),
    CONSTRAINT fk_mail_connection_member FOREIGN KEY (company_member_id)
        REFERENCES public.company_member(company_member_id)
);
CREATE INDEX idx_mail_connection_member ON public.mail_connection USING btree (company_member_id);

-- 3) 수집 대상 발신자 → 프로젝트. 발신자 주소는 소문자로 정규화해 저장한다
CREATE TABLE public.mail_sender_rule (
    mail_sender_rule_id uuid NOT NULL,
    mail_connection_id  uuid NOT NULL,
    project_id          uuid NOT NULL,
    sender_email        character varying(320) NOT NULL,
    enabled             boolean NOT NULL,
    created_at          timestamp(6) with time zone NOT NULL,
    created_by          uuid NOT NULL,
    CONSTRAINT mail_sender_rule_pkey PRIMARY KEY (mail_sender_rule_id),
    CONSTRAINT uk_mail_sender_rule UNIQUE (mail_connection_id, sender_email),
    CONSTRAINT fk_mail_sender_rule_connection FOREIGN KEY (mail_connection_id)
        REFERENCES public.mail_connection(mail_connection_id),
    CONSTRAINT fk_mail_sender_rule_project FOREIGN KEY (project_id)
        REFERENCES public.project(project_id)
);
