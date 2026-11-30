-- 문서 검토(#127, 정책 5·6): 문서 버전 비교 + AI 다중 문서 검토 실행과 문제 후보.
-- 실행은 공통 ai_analysis(analysis_type = DOC_REVIEW)로 큐에 보내고, ai_analysis.review_version_id에는 document_review_id를 넣는다
-- (ai_analysis.review_version_id는 외래키가 없는 '분석 대상 ID'로 쓰인다).
CREATE TABLE IF NOT EXISTS document_review (
    document_review_id uuid NOT NULL PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES project(project_id),
    target_key varchar(64) NOT NULL,
    targets jsonb NOT NULL,
    as_of date,
    page_count integer NOT NULL,
    review_status varchar(30) NOT NULL,
    ai_analysis_id uuid,
    error_code varchar(100),
    retryable boolean NOT NULL DEFAULT false,
    unchecked jsonb,
    coverage jsonb,
    requested_by uuid NOT NULL,
    requested_at timestamp(6) with time zone NOT NULL,
    completed_at timestamp(6) with time zone
);
CREATE INDEX IF NOT EXISTS ix_document_review_project_target ON document_review (project_id, target_key, requested_at DESC);
-- 같은 대상 조합은 동시에 하나만 실행한다
CREATE UNIQUE INDEX IF NOT EXISTS uk_document_review_running ON document_review (project_id, target_key)
    WHERE review_status IN ('QUEUED', 'RUNNING');

CREATE TABLE IF NOT EXISTS document_review_finding (
    document_review_finding_id uuid NOT NULL PRIMARY KEY,
    document_review_id uuid NOT NULL REFERENCES document_review(document_review_id),
    finding_no integer NOT NULL,
    finding_type varchar(30) NOT NULL,
    finding_source varchar(10) NOT NULL,
    change_kind varchar(20),
    title varchar(500) NOT NULL,
    explanation text,
    confidence varchar(10),
    item_keys jsonb NOT NULL,
    handling_status varchar(20) NOT NULL,
    handling_note text,
    handled_by uuid,
    handled_at timestamp(6) with time zone,
    CONSTRAINT uk_document_review_finding_no UNIQUE (document_review_id, finding_no)
);
