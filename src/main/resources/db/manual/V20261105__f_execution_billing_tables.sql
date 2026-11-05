-- F: 실행·검수·청구. 다른 파트 소유 ID에는 물리 FK를 강제하지 않는다.
CREATE TABLE IF NOT EXISTS execution (
    execution_id UUID PRIMARY KEY,
    execution_status VARCHAR(30) NOT NULL
        CHECK (execution_status IN ('NOT_STARTED', 'IN_PROGRESS', 'ON_HOLD', 'COMPLETED', 'CANCELLED')),
    company_member_id UUID NOT NULL,
    authorized_at TIMESTAMPTZ NOT NULL,
    completed_date DATE,
    actual_schedule_impact NUMERIC(10, 2),
    agreement_item_id UUID NOT NULL,
    CONSTRAINT uk_execution_agreement_item UNIQUE (agreement_item_id)
);

CREATE TABLE IF NOT EXISTS execution_status_history (
    execution_status_history_id UUID PRIMARY KEY,
    execution_id UUID NOT NULL REFERENCES execution(execution_id),
    from_status VARCHAR(30) NOT NULL,
    to_status VARCHAR(30) NOT NULL,
    reason TEXT NOT NULL,
    changed_by UUID NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL,
    CHECK (from_status IN ('NOT_STARTED', 'IN_PROGRESS', 'ON_HOLD', 'COMPLETED', 'CANCELLED')),
    CHECK (to_status IN ('NOT_STARTED', 'IN_PROGRESS', 'ON_HOLD', 'COMPLETED', 'CANCELLED'))
);

CREATE TABLE IF NOT EXISTS actual_effort (
    actual_effort_id UUID PRIMARY KEY,
    execution_id UUID NOT NULL REFERENCES execution(execution_id),
    job_role_id UUID NOT NULL,
    actual_md NUMERIC(10, 2) NOT NULL CHECK (actual_md > 0),
    actual_internal_rate NUMERIC(18, 2) CHECK (actual_internal_rate >= 0),
    effort_note TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL
);

CREATE TABLE IF NOT EXISTS acceptance_record (
    acceptance_record_id UUID PRIMARY KEY,
    execution_id UUID NOT NULL REFERENCES execution(execution_id),
    acceptance_status VARCHAR(30) NOT NULL
        CHECK (acceptance_status IN ('PENDING', 'APPROVED', 'REJECTED')),
    acceptance_note TEXT,
    acceptance_confirmed_at TIMESTAMPTZ,
    created_by UUID NOT NULL
);

CREATE TABLE IF NOT EXISTS acceptance_evidence (
    acceptance_evidence_id UUID PRIMARY KEY,
    acceptance_record_id UUID NOT NULL REFERENCES acceptance_record(acceptance_record_id),
    file_object_id UUID NOT NULL,
    CONSTRAINT uk_acceptance_evidence_file UNIQUE (acceptance_record_id, file_object_id)
);

CREATE TABLE IF NOT EXISTS billing_condition (
    billing_condition_id UUID PRIMARY KEY,
    change_agreement_id UUID NOT NULL,
    condition_text TEXT NOT NULL,
    condition_status VARCHAR(30) NOT NULL
        CHECK (condition_status IN ('PENDING', 'SATISFIED', 'WAIVED', 'FAILED')),
    file_object_id UUID,
    company_member_id UUID,
    checked_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS billing_candidate (
    billing_candidate_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    billing_ratio NUMERIC(5, 2) NOT NULL CHECK (billing_ratio > 0 AND billing_ratio <= 100),
    eligibility_status VARCHAR(30) NOT NULL
        CHECK (eligibility_status IN ('PENDING', 'ELIGIBLE', 'BLOCKED', 'EXHAUSTED')),
    checked_at TIMESTAMPTZ,
    agreement_item_id UUID NOT NULL,
    CONSTRAINT uk_billing_candidate_agreement_item UNIQUE (agreement_item_id)
);

CREATE TABLE IF NOT EXISTS invoice_draft (
    invoice_draft_id UUID PRIMARY KEY,
    project_id UUID NOT NULL,
    description TEXT,
    draft_subtotal NUMERIC(18, 2) NOT NULL CHECK (draft_subtotal >= 0),
    draft_tax_amount NUMERIC(18, 2) NOT NULL CHECK (draft_tax_amount >= 0),
    draft_total_amount NUMERIC(18, 2) NOT NULL CHECK (draft_total_amount >= 0),
    billing_date DATE,
    draft_due_date DATE,
    created_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL,
    CHECK (draft_total_amount = draft_subtotal + draft_tax_amount)
);

CREATE TABLE IF NOT EXISTS invoice_item (
    invoice_item_id UUID PRIMARY KEY,
    billed_amount NUMERIC(18, 2) NOT NULL CHECK (billed_amount > 0),
    invoice_draft_id UUID NOT NULL REFERENCES invoice_draft(invoice_draft_id),
    billing_candidate_id UUID NOT NULL REFERENCES billing_candidate(billing_candidate_id),
    CONSTRAINT uk_invoice_item_candidate UNIQUE (invoice_draft_id, billing_candidate_id)
);

CREATE TABLE IF NOT EXISTS billing_record (
    billing_record_id UUID PRIMARY KEY,
    invoice_draft_id UUID NOT NULL REFERENCES invoice_draft(invoice_draft_id),
    project_id UUID NOT NULL,
    external_invoice_number VARCHAR(100) NOT NULL,
    billed_subtotal NUMERIC(18, 2) NOT NULL CHECK (billed_subtotal >= 0),
    billed_tax_amount NUMERIC(18, 2) NOT NULL CHECK (billed_tax_amount >= 0),
    billed_total_amount NUMERIC(18, 2) NOT NULL CHECK (billed_total_amount >= 0),
    issued_date DATE NOT NULL,
    billing_due_date DATE,
    correction_note TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL,
    CONSTRAINT uk_billing_record_draft UNIQUE (invoice_draft_id),
    CONSTRAINT uk_billing_record_external_number UNIQUE (external_invoice_number),
    CHECK (billed_total_amount = billed_subtotal + billed_tax_amount)
);

CREATE TABLE IF NOT EXISTS billing_evidence (
    billing_evidence_id UUID PRIMARY KEY,
    billing_record_id UUID NOT NULL REFERENCES billing_record(billing_record_id),
    file_object_id UUID NOT NULL,
    CONSTRAINT uk_billing_evidence_file UNIQUE (billing_record_id, file_object_id)
);

CREATE INDEX IF NOT EXISTS idx_execution_status_history
    ON execution_status_history(execution_id, changed_at DESC);
CREATE INDEX IF NOT EXISTS idx_actual_effort_execution ON actual_effort(execution_id);
CREATE INDEX IF NOT EXISTS idx_acceptance_execution
    ON acceptance_record(execution_id, acceptance_confirmed_at DESC);
CREATE INDEX IF NOT EXISTS idx_billing_condition_agreement ON billing_condition(change_agreement_id);
CREATE INDEX IF NOT EXISTS idx_billing_candidate_project_status
    ON billing_candidate(project_id, eligibility_status);
CREATE INDEX IF NOT EXISTS idx_invoice_draft_project_created
    ON invoice_draft(project_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_invoice_item_candidate ON invoice_item(billing_candidate_id);
CREATE INDEX IF NOT EXISTS idx_billing_record_project_issued
    ON billing_record(project_id, issued_date DESC);
