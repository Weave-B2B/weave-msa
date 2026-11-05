-- A파트 화면 기준 변경 (feat/#51). local은 ddl-auto: update로 자동 추가된다. prod(validate)는 배포 전에 실행한다.

-- 프로젝트: 총 계약 금액, 회사의 역할(안내용). 담당 PM은 G project_member(PM)로 관리하므로 컬럼 없음
ALTER TABLE project ADD COLUMN IF NOT EXISTS contract_amount NUMERIC(18, 2);
ALTER TABLE project ADD COLUMN IF NOT EXISTS company_role_name VARCHAR(50);

-- 문서 코드: 등록할 때 프로젝트 안에서 유형별 발급 (예: CTR-001). 기존 문서는 등록 순서대로 채운다
ALTER TABLE document ADD COLUMN IF NOT EXISTS document_code VARCHAR(30);
WITH numbered AS (
    SELECT document_id,
           CASE document_type
               WHEN 'CHANGE_ORDER' THEN 'CO'
               WHEN 'CONTRACT' THEN 'CTR'
               WHEN 'SOW' THEN 'SOW'
               WHEN 'FUNCTIONAL_SPEC' THEN 'FSP'
               WHEN 'QUOTATION' THEN 'QUO'
               WHEN 'APPROVAL_EVIDENCE' THEN 'APV'
               ELSE 'DOC'
           END AS prefix,
           ROW_NUMBER() OVER (PARTITION BY project_id,
               CASE document_type
                   WHEN 'CHANGE_ORDER' THEN 'CO'
                   WHEN 'CONTRACT' THEN 'CTR'
                   WHEN 'SOW' THEN 'SOW'
                   WHEN 'FUNCTIONAL_SPEC' THEN 'FSP'
                   WHEN 'QUOTATION' THEN 'QUO'
                   WHEN 'APPROVAL_EVIDENCE' THEN 'APV'
                   ELSE 'DOC'
               END ORDER BY created_at, document_id) AS seq
    FROM document
    WHERE document_code IS NULL
)
UPDATE document d
SET document_code = n.prefix || '-' || LPAD(n.seq::text, 3, '0')
FROM numbered n
WHERE d.document_id = n.document_id;
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'uk_document_project_code') THEN
        ALTER TABLE document ADD CONSTRAINT uk_document_project_code UNIQUE (project_id, document_code);
    END IF;
END $$;

-- 기준선 문서: 판단 역할(BASELINE/REFERENCE). 기준선은 만든 뒤 바꾸지 않는다 (바꾸면 새 기준선)
ALTER TABLE baseline_document ADD COLUMN IF NOT EXISTS judgment_role VARCHAR(30) NOT NULL DEFAULT 'BASELINE';

-- 문서 유형 APPROVAL_EVIDENCE(승인 증빙) 추가 — document_type은 VARCHAR라 DDL 변경 없음

-- 기준선: 기준 종료(ENDED) 시각·처리자
ALTER TABLE baseline ADD COLUMN IF NOT EXISTS ended_at TIMESTAMPTZ;
ALTER TABLE baseline ADD COLUMN IF NOT EXISTS ended_by UUID;

-- 수동 근거 청크(chunk_origin = 'MANUAL')는 컬럼 추가 없음
