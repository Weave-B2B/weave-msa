-- E: 고객 협의 및 최종 합의. 다른 파트 소유 ID에는 물리 FK를 강제하지 않는다.
CREATE TABLE IF NOT EXISTS proposal_version (
    proposal_version_id UUID PRIMARY KEY,
    review_version_id UUID NOT NULL,
    proposal_version_no INTEGER NOT NULL,
    proposal_text TEXT NOT NULL,
    proposed_amount NUMERIC(18, 2) NOT NULL CHECK (proposed_amount >= 0),
    proposal_currency VARCHAR(3) NOT NULL,
    proposal_content_hash CHAR(64),
    frozen_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL,
    CONSTRAINT uk_proposal_review_version_no UNIQUE (review_version_id, proposal_version_no)
);

CREATE TABLE IF NOT EXISTS delivery_record (
    delivery_record_id UUID PRIMARY KEY,
    internal_approval_id UUID NOT NULL,
    delivery_recipient VARCHAR(500) NOT NULL,
    delivery_channel VARCHAR(30) NOT NULL
        CHECK (delivery_channel IN ('EMAIL', 'MESSENGER', 'MEETING', 'OTHER')),
    sent_at TIMESTAMPTZ NOT NULL,
    delivery_note TEXT,
    created_by UUID NOT NULL
);

CREATE TABLE IF NOT EXISTS customer_response (
    customer_response_id UUID PRIMARY KEY,
    delivery_record_id UUID NOT NULL REFERENCES delivery_record(delivery_record_id),
    response_status VARCHAR(30) NOT NULL
        CHECK (response_status IN ('APPROVED', 'REJECTED', 'RENEGOTIATION_REQUESTED')),
    response_original_text TEXT,
    responder_name VARCHAR(100) NOT NULL,
    responder_position VARCHAR(100),
    response_confirmed_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL
);

CREATE TABLE IF NOT EXISTS response_evidence (
    response_evidence_id UUID PRIMARY KEY,
    customer_response_id UUID NOT NULL REFERENCES customer_response(customer_response_id),
    file_object_id UUID NOT NULL,
    CONSTRAINT uk_response_evidence_file UNIQUE (customer_response_id, file_object_id)
);

CREATE TABLE IF NOT EXISTS change_agreement (
    change_agreement_id UUID PRIMARY KEY,
    customer_response_id UUID NOT NULL REFERENCES customer_response(customer_response_id),
    project_id UUID NOT NULL,
    document_version_id UUID,
    baseline_id UUID,
    agreement_commercial_decision VARCHAR(30) NOT NULL
        CHECK (agreement_commercial_decision IN ('PAID', 'FREE', 'REJECTED')),
    agreed_amount NUMERIC(18, 2) NOT NULL CHECK (agreed_amount >= 0),
    agreement_currency VARCHAR(3) NOT NULL,
    completion_required BOOLEAN NOT NULL,
    acceptance_required BOOLEAN NOT NULL,
    finalized_at TIMESTAMPTZ NOT NULL,
    created_by UUID NOT NULL,
    CONSTRAINT uk_change_agreement_response UNIQUE (customer_response_id)
);

CREATE TABLE IF NOT EXISTS agreement_item (
    agreement_item_id UUID PRIMARY KEY,
    agreed_scope TEXT,
    agreed_amount NUMERIC(18, 2) NOT NULL CHECK (agreed_amount >= 0),
    charge_type VARCHAR(30) NOT NULL CHECK (charge_type IN ('PAID', 'FREE')),
    change_agreement_id UUID NOT NULL REFERENCES change_agreement(change_agreement_id),
    request_item_id UUID NOT NULL,
    stable_item_key UUID NOT NULL,
    CONSTRAINT uk_agreement_item_request UNIQUE (change_agreement_id, request_item_id),
    CONSTRAINT uk_agreement_item_stable_key UNIQUE (stable_item_key)
);

-- ddl-auto=update로 먼저 생성된 개발 DB도 같은 구조로 올린다. 기존 행이 있다면 backfill 없이 진행하지 않는다.
ALTER TABLE agreement_item ADD COLUMN IF NOT EXISTS stable_item_key UUID;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM agreement_item WHERE stable_item_key IS NULL) THEN
        RAISE EXCEPTION 'agreement_item.stable_item_key backfill is required before applying E migration';
    END IF;
    ALTER TABLE agreement_item ALTER COLUMN stable_item_key SET NOT NULL;
END $$;
CREATE UNIQUE INDEX IF NOT EXISTS uk_agreement_item_stable_key
    ON agreement_item(stable_item_key);

ALTER TABLE baseline ADD COLUMN IF NOT EXISTS change_agreement_id UUID;
CREATE UNIQUE INDEX IF NOT EXISTS uk_baseline_change_agreement
    ON baseline(change_agreement_id) WHERE change_agreement_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_proposal_review ON proposal_version(review_version_id, proposal_version_no DESC);
CREATE INDEX IF NOT EXISTS idx_delivery_approval ON delivery_record(internal_approval_id, sent_at);
CREATE INDEX IF NOT EXISTS idx_response_delivery ON customer_response(delivery_record_id, response_confirmed_at);
CREATE INDEX IF NOT EXISTS idx_agreement_project ON change_agreement(project_id, finalized_at DESC);
CREATE INDEX IF NOT EXISTS idx_agreement_item_agreement ON agreement_item(change_agreement_id);
