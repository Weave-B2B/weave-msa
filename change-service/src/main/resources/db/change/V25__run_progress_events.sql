CREATE TABLE run_progress (
    seq BIGSERIAL NOT NULL,
    run_id UUID NOT NULL REFERENCES analysis_run(run_id) ON DELETE CASCADE,
    event_id VARCHAR(64) NOT NULL,
    stage_id VARCHAR(64) NOT NULL,
    agent_id VARCHAR(32) NOT NULL,
    agent_execution_id VARCHAR(64),
    attempt INT NOT NULL DEFAULT 1,
    tool_call_id VARCHAR(64),
    event_type VARCHAR(40) NOT NULL,
    icon_type VARCHAR(24) NOT NULL,
    tool_name VARCHAR(64),
    status VARCHAR(24) NOT NULL,
    message TEXT NOT NULL,
    payload JSONB,
    duration_ms INT,
    occurred_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (run_id, seq),
    UNIQUE (run_id, event_id)
);

CREATE INDEX ix_run_progress_run_stage_seq ON run_progress(run_id, stage_id, seq);
