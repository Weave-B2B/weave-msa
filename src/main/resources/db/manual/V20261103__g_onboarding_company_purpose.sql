-- 온보딩 워크스페이스 생성: 사용 목적(안내용, 권한과 무관). local은 ddl-auto: update로 자동 추가된다.
ALTER TABLE company ADD COLUMN IF NOT EXISTS usage_purpose VARCHAR(50);
