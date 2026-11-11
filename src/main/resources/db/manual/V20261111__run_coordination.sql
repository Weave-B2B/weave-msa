-- AI Server Orchestration + Backend State Management: Run 조율 상태, lease, review bundle 저장
CREATE TABLE IF NOT EXISTS run_coordination (
    run_id             UUID PRIMARY KEY REFERENCES analysis_run (run_id),
    coordination_state JSONB NOT NULL,
    execution_leases   JSONB NOT NULL DEFAULT '{}'::jsonb,
    review_bundle      JSONB,
    updated_at         TIMESTAMPTZ NOT NULL
);
