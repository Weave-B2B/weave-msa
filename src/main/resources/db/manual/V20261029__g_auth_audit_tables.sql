-- G-04~G-06: 서버 측 refresh-token 세션. 실제 refresh token은 저장하지 않고 해시만 저장한다.
CREATE TABLE IF NOT EXISTS auth_session (
    session_id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_user(user_id),
    user_email VARCHAR(320),
    refresh_token_hash VARCHAR(64) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_auth_session_user_id ON auth_session(user_id);
CREATE INDEX IF NOT EXISTS idx_auth_session_expires_at ON auth_session(expires_at);

-- G-01/G-02: CN이 직접 처리한 구성원 변경 이력. 타 파트 테이블로 FK를 강제하지 않는다.
CREATE TABLE IF NOT EXISTS audit_event (
    audit_event_id UUID PRIMARY KEY,
    actor_user_id UUID,
    actor_company_member_id UUID,
    company_id UUID NOT NULL,
    project_id UUID,
    action VARCHAR(100) NOT NULL,
    target_type VARCHAR(50) NOT NULL,
    target_id UUID NOT NULL,
    details JSONB NOT NULL DEFAULT '{}'::jsonb,
    occurred_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_audit_event_company_time
    ON audit_event(company_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_event_project_time
    ON audit_event(project_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_event_target_time
    ON audit_event(company_id, target_type, target_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_event_actor_time
    ON audit_event(actor_user_id, occurred_at DESC);

-- Active rows must be unique; a removed row can later be reactivated instead.
CREATE UNIQUE INDEX IF NOT EXISTS ux_project_member_active_assignment
    ON project_member(project_id, company_member_id)
    WHERE removed_at IS NULL;

-- Application-level checks alone cannot prevent two simultaneous invitations.
CREATE UNIQUE INDEX IF NOT EXISTS ux_company_member_company_email_ci
    ON company_member(company_id, LOWER(member_email));
