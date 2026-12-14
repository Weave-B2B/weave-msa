-- 메일 자동 수집 CR의 오케스트레이션 자동 시작 실패 사유 (#90). 성공하면 비운다
ALTER TABLE change_request ADD COLUMN auto_start_failure_reason varchar(500);
