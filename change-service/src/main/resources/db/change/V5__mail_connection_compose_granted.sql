-- 기존 Gmail 연결은 읽기 권한으로 유지한다.
ALTER TABLE mail_connection ADD COLUMN compose_granted boolean NOT NULL DEFAULT false;
