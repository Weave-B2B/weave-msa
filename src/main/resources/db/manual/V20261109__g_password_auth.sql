-- G: 이메일/비밀번호 로그인용 해시. 평문 비밀번호는 절대 저장하지 않는다.
ALTER TABLE app_user ADD COLUMN IF NOT EXISTS password_hash VARCHAR(100);

-- 이메일 로그인 계정과 Google 계정의 중복 생성을 방지한다.
CREATE UNIQUE INDEX IF NOT EXISTS ux_app_user_email_ci
    ON app_user (LOWER(email))
    WHERE email IS NOT NULL;
