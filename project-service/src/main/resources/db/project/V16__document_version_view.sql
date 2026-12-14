-- 문서 자동 등록: 보관함 NEW·새 버전 배지를 사용자별로 지운다 (weave-frontend docs/document-auto-register.md 6.3).
-- 사용자가 문서 버전을 열어 보거나 등록 결과에서 확인하면 한 줄 남긴다. 배지는 등록 후 7일이 지나면 기록 없이도 사라진다.
CREATE TABLE document_version_view (
    document_version_id uuid NOT NULL REFERENCES document_version(document_version_id) ON DELETE CASCADE,
    company_member_id uuid NOT NULL,
    viewed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (document_version_id, company_member_id)
);
CREATE INDEX ix_document_version_view_member ON document_version_view(company_member_id);
