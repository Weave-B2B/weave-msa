-- D파트(영향 산정 및 내부 결재) 테이블 정의 (feat/#59).
-- local 프로필은 ddl-auto=update로 자동 추가된다. prod(validate)는 배포 전에 실행한다.

CREATE TABLE IF NOT EXISTS estimate_line (
    estimate_line_id       UUID PRIMARY KEY,
    request_item_id        UUID           NOT NULL,
    role_rate_id           UUID,
    job_role_id            UUID           NOT NULL,
    task                   TEXT           NOT NULL,
    estimated_md           NUMERIC(10, 2) NOT NULL,
    internal_rate_snapshot NUMERIC(18, 2) NOT NULL,
    selling_rate_snapshot  NUMERIC(18, 2) NOT NULL,
    assumptions            TEXT,
    shared_work_key        VARCHAR(120),
    linked_item_ids        JSONB NOT NULL DEFAULT '[]'::jsonb,
    estimate_status        VARCHAR(30)    NOT NULL,
    estimate_edit_reason   TEXT,
    created_at             TIMESTAMPTZ    NOT NULL,
    created_by             UUID,
    confirmed_at           TIMESTAMPTZ,
    confirmed_by           UUID
);

CREATE INDEX IF NOT EXISTS idx_estimate_line_item ON estimate_line (request_item_id);
CREATE INDEX IF NOT EXISTS idx_estimate_line_status ON estimate_line (estimate_status);

CREATE TABLE IF NOT EXISTS internal_approval (
    internal_approval_id     UUID PRIMARY KEY,
    proposal_version_id      UUID        NOT NULL,
    requester_member_id    UUID        NOT NULL,
    company_member_id      UUID        NOT NULL,
    internal_approval_status VARCHAR(30) NOT NULL,
    approval_reason          TEXT,
    approved_content_hash    CHAR(64),
    requested_at             TIMESTAMPTZ NOT NULL,
    approval_decided_at      TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_internal_approval_proposal ON internal_approval (proposal_version_id);

CREATE UNIQUE INDEX IF NOT EXISTS uk_internal_approval_active ON internal_approval(proposal_version_id)
 WHERE internal_approval_status = 'APPROVED';
