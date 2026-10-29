BEGIN;
CREATE TABLE IF NOT EXISTS execution_status_history (
 execution_status_history_id UUID PRIMARY KEY,
 execution_id UUID NOT NULL REFERENCES execution(execution_id),
 from_status VARCHAR(30) NOT NULL,
 to_status VARCHAR(30) NOT NULL,
 reason TEXT NOT NULL,
 changed_by UUID NOT NULL,
 changed_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX IF NOT EXISTS ix_execution_status_history_execution ON execution_status_history(execution_id, changed_at);
ALTER TABLE execution ADD CONSTRAINT uk_execution_agreement_item UNIQUE (agreement_item_id);
ALTER TABLE billing_candidate ADD CONSTRAINT uk_billing_candidate_agreement_item UNIQUE (agreement_item_id);
ALTER TABLE invoice_item ADD CONSTRAINT uk_invoice_item_candidate UNIQUE (invoice_draft_id, billing_candidate_id);
ALTER TABLE billing_record ADD CONSTRAINT uk_billing_record_draft UNIQUE (invoice_draft_id);
ALTER TABLE billing_record ADD CONSTRAINT uk_billing_record_external_number UNIQUE (external_invoice_number);
COMMIT;
