-- Durable wake-up intent, separate from immutable answer operation receipts.
CREATE TABLE run_continuation (
    run_id uuid PRIMARY KEY REFERENCES analysis_run(run_id) ON DELETE CASCADE,
    generation uuid NOT NULL,
    actor_member_id uuid NOT NULL,
    next_attempt_at timestamptz NOT NULL,
    claim_token uuid,
    claim_until timestamptz,
    attempts integer NOT NULL DEFAULT 0,
    last_error varchar(100)
);
CREATE INDEX ix_run_continuation_due ON run_continuation(next_attempt_at);
