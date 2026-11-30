-- #126 문서 세부 유형(화면 분류)과 버전 메모. document_type(저장·AI용)은 그대로 둔다.
ALTER TABLE document ADD COLUMN document_subtype varchar(40);
UPDATE document SET document_subtype = CASE document_type
    WHEN 'CONTRACT' THEN 'CONTRACT'
    WHEN 'CHANGE_ORDER' THEN 'AMENDMENT'
    WHEN 'SOW' THEN 'STATEMENT_OF_WORK'
    WHEN 'FUNCTIONAL_SPEC' THEN 'FUNCTIONAL_SPEC'
    WHEN 'QUOTATION' THEN 'QUOTATION'
    WHEN 'APPROVAL_EVIDENCE' THEN 'APPROVAL_CONFIRMATION'
    WHEN 'IMPACT_WORKBOOK' THEN 'IMPACT_WORKBOOK'
    ELSE 'REFERENCE' END
WHERE document_subtype IS NULL;
ALTER TABLE document ALTER COLUMN document_subtype SET NOT NULL;

ALTER TABLE document_version ADD COLUMN version_note varchar(1000);
