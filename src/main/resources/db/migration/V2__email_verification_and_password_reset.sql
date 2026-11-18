-- 이메일 가입 인증번호와 비밀번호 재설정 토큰
-- 인증번호·토큰 원문은 저장하지 않고 SHA-256 해시만 저장한다

-- 이메일 가입 인증: 인증번호(6자리) 발송 → 확인되면 가입용 일회용 토큰 발급 → 가입 시 소비
CREATE TABLE public.email_verification (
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
CREATE INDEX idx_email_verification_email_created ON public.email_verification USING btree (email, created_at);

-- 비밀번호 재설정: 메일 링크의 일회용 토큰
CREATE TABLE public.password_reset_token (
    password_reset_token_id uuid NOT NULL,
    user_id uuid NOT NULL,
    token_hash character varying(64) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL,
    used_at timestamp(6) with time zone,
    CONSTRAINT password_reset_token_pkey PRIMARY KEY (password_reset_token_id),
    CONSTRAINT uk_password_reset_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_password_reset_token_user FOREIGN KEY (user_id) REFERENCES public.app_user(user_id)
);
-- 재발송 간격 확인
CREATE INDEX idx_password_reset_token_user_created ON public.password_reset_token USING btree (user_id, created_at);
