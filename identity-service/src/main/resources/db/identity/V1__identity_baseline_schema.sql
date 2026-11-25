
CREATE TABLE IF NOT EXISTS app_user (
    user_id uuid NOT NULL,
    auth_subject character varying(255) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    email character varying(320),
    user_name character varying(100),
    password_hash character varying(100)
);

--

CREATE TABLE IF NOT EXISTS audit_event (
    audit_event_id uuid NOT NULL,
    action character varying(100) NOT NULL,
    actor_company_member_id uuid,
    actor_user_id uuid,
    company_id uuid NOT NULL,
    details jsonb NOT NULL,
    occurred_at timestamp(6) with time zone NOT NULL,
    project_id uuid,
    target_id uuid NOT NULL,
    target_type character varying(50) NOT NULL
);

--

CREATE TABLE IF NOT EXISTS auth_session (
    session_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL,
    refresh_token_hash character varying(64) NOT NULL,
    revoked_at timestamp(6) with time zone,
    user_email character varying(320),
    user_id uuid NOT NULL,
    version bigint NOT NULL
);

--

CREATE TABLE IF NOT EXISTS company (
    company_id uuid NOT NULL,
    company_name character varying(255) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    usage_purpose character varying(50)
);

--

CREATE TABLE IF NOT EXISTS company_member (
    company_member_id uuid NOT NULL,
    can_approve boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid,
    member_email character varying(320) NOT NULL,
    member_name character varying(100) NOT NULL,
    member_role character varying(30) NOT NULL,
    member_status character varying(30) NOT NULL,
    company_id uuid NOT NULL,
    user_id uuid
);

--

CREATE TABLE IF NOT EXISTS project_member (
    project_member_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    project_id uuid NOT NULL,
    project_role character varying(30) NOT NULL,
    removed_at timestamp(6) with time zone,
    removed_by uuid,
    company_member_id uuid NOT NULL
);

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'app_user_pkey' AND conrelid = 'app_user'::regclass) THEN
        ALTER TABLE app_user ADD CONSTRAINT app_user_pkey PRIMARY KEY (user_id);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'audit_event_pkey' AND conrelid = 'audit_event'::regclass) THEN
        ALTER TABLE audit_event ADD CONSTRAINT audit_event_pkey PRIMARY KEY (audit_event_id);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'auth_session_pkey' AND conrelid = 'auth_session'::regclass) THEN
        ALTER TABLE auth_session ADD CONSTRAINT auth_session_pkey PRIMARY KEY (session_id);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'company_member_pkey' AND conrelid = 'company_member'::regclass) THEN
        ALTER TABLE company_member ADD CONSTRAINT company_member_pkey PRIMARY KEY (company_member_id);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'company_pkey' AND conrelid = 'company'::regclass) THEN
        ALTER TABLE company ADD CONSTRAINT company_pkey PRIMARY KEY (company_id);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'project_member_pkey' AND conrelid = 'project_member'::regclass) THEN
        ALTER TABLE project_member ADD CONSTRAINT project_member_pkey PRIMARY KEY (project_member_id);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ukhj27i4aw1n1mfdld6peg9yyij' AND conrelid = 'auth_session'::regclass) THEN
        ALTER TABLE auth_session ADD CONSTRAINT ukhj27i4aw1n1mfdld6peg9yyij UNIQUE (refresh_token_hash);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ukknnburxrqsghp0xwt3cy7hbxb' AND conrelid = 'app_user'::regclass) THEN
        ALTER TABLE app_user ADD CONSTRAINT ukknnburxrqsghp0xwt3cy7hbxb UNIQUE (auth_subject);
    END IF;
END $$;

--

CREATE UNIQUE INDEX IF NOT EXISTS ux_app_user_email_ci ON app_user USING btree (lower((email)::text)) WHERE (email IS NOT NULL);

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkap0batglc02feysgnoh0es9nb' AND conrelid = 'company_member'::regclass) THEN
        ALTER TABLE company_member ADD CONSTRAINT fkap0batglc02feysgnoh0es9nb FOREIGN KEY (company_id) REFERENCES company(company_id);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkcto317nbw51fun7nuqr6oxftr' AND conrelid = 'company_member'::regclass) THEN
        ALTER TABLE company_member ADD CONSTRAINT fkcto317nbw51fun7nuqr6oxftr FOREIGN KEY (user_id) REFERENCES app_user(user_id);
    END IF;
END $$;

--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkge9s6ldtg7fngojd5xm1c5kv0' AND conrelid = 'project_member'::regclass) THEN
        ALTER TABLE project_member ADD CONSTRAINT fkge9s6ldtg7fngojd5xm1c5kv0 FOREIGN KEY (company_member_id) REFERENCES company_member(company_member_id);
    END IF;
END $$;

--
CREATE TABLE email_verification (
    email_verification_id uuid NOT NULL,
    email character varying(320) NOT NULL,
    code_hash character varying(64) NOT NULL,
    attempt_count integer NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    code_expires_at timestamp(6) with time zone NOT NULL,
    verified_at timestamp(6) with time zone,
    verification_token_hash character varying(64),
    token_expires_at timestamp(6) with time zone,
    consumed_at timestamp(6) with time zone,
    CONSTRAINT email_verification_pkey PRIMARY KEY (email_verification_id),
    CONSTRAINT uk_email_verification_token UNIQUE (verification_token_hash)
);
-- 재발송 간격·시간당 발송 횟수 확인, 최신 인증번호 조회
CREATE INDEX idx_email_verification_email_created ON email_verification USING btree (email, created_at);

-- 비밀번호 재설정: 메일 링크의 일회용 토큰
CREATE TABLE password_reset_token (
    password_reset_token_id uuid NOT NULL,
    user_id uuid NOT NULL,
    token_hash character varying(64) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL,
    used_at timestamp(6) with time zone,
    CONSTRAINT password_reset_token_pkey PRIMARY KEY (password_reset_token_id),
    CONSTRAINT uk_password_reset_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_password_reset_token_user FOREIGN KEY (user_id) REFERENCES app_user(user_id)
);
-- 재발송 간격 확인
CREATE INDEX idx_password_reset_token_user_created ON password_reset_token USING btree (user_id, created_at);
