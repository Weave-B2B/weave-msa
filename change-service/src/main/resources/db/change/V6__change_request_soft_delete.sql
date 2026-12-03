-- 변경 요청 삭제 (휴지통). 복원하거나 완전 삭제할 수 있다. 요청 번호는 다시 쓰지 않는다.
ALTER TABLE change_request ADD COLUMN deleted_at timestamp(6) with time zone;
ALTER TABLE change_request ADD COLUMN deleted_by uuid;
