-- 문서 삭제 (소프트 삭제). 버전·청크·기준선 이력이 이 문서를 참조하므로 행은 남기고 목록에서만 뺀다.
ALTER TABLE document ADD COLUMN deleted_at timestamp(6) with time zone;
ALTER TABLE document ADD COLUMN deleted_by uuid;
