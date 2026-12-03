-- 기준선 삭제 (휴지통). 판단·합의에 쓰이지 않은 과거 기준선만 지울 수 있다. 버전 번호는 다시 매기지 않는다.
ALTER TABLE baseline ADD COLUMN deleted_at timestamp(6) with time zone;
ALTER TABLE baseline ADD COLUMN deleted_by uuid;
