BEGIN;
-- 새 테이블 없이 문서/파일/처리 상태의 CHECK 허용값을 확장한다. 기존 데이터는 변경하지 않는다.
DO $$
DECLARE r record;
BEGIN
  FOR r IN SELECT c.conname, c.conrelid::regclass AS relation
    FROM pg_constraint c WHERE c.contype='c' AND (
      (c.conrelid='document'::regclass AND pg_get_constraintdef(c.oid) LIKE '%document_type%') OR
      (c.conrelid='file_object'::regclass AND pg_get_constraintdef(c.oid) LIKE '%file_purpose%') OR
      (c.conrelid='document_version'::regclass AND pg_get_constraintdef(c.oid) LIKE '%extraction_status%'))
  LOOP EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I',r.relation,r.conname); END LOOP;
END $$;
ALTER TABLE document ADD CONSTRAINT document_document_type_check CHECK (document_type IN
 ('CHANGE_ORDER','CONTRACT','SOW','FUNCTIONAL_SPEC','QUOTATION','APPROVAL_EVIDENCE','OTHER','IMPACT_WORKBOOK'));
ALTER TABLE file_object ADD CONSTRAINT file_object_file_purpose_check CHECK (file_purpose IN
 ('CONTRACT_DOCUMENT','REQUEST_ATTACHMENT','CUSTOMER_EVIDENCE','ACCEPTANCE_EVIDENCE','BILLING_EVIDENCE','IMPACT_WORKBOOK'));
ALTER TABLE document_version ADD CONSTRAINT document_version_extraction_status_check CHECK (extraction_status IN
 ('PENDING','READY','FAILED','STORED'));

COMMIT;
