-- No rows are seeded. An absent decision keeps the legacy project allowlist.
CREATE TABLE company_mail_ai_policy (
    company_id UUID NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    mode VARCHAR(16) NOT NULL CHECK (mode IN ('ALLOW', 'BLOCK')),
    changed_by UUID NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (company_id, revision)
);
