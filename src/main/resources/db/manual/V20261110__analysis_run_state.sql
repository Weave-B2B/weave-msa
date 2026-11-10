-- AI Server Orchestration + Backend State Management: Run 상태·결과·operation 저장.
-- AI Server가 요청한 상태 변경을 Backend가 검증하고 영속화한다. 실행 순서는 Backend가 정하지 않는다.
-- local 프로필은 ddl-auto=update로 같은 테이블이 만들어진다. 운영은 이 스크립트를 수동 적용한다.

CREATE TABLE IF NOT EXISTS analysis_run (
    run_id                   UUID PRIMARY KEY,
    project_id               UUID        NOT NULL,
    change_request_id        UUID        NOT NULL,
    run_status               VARCHAR(30) NOT NULL,
    state_revision           BIGINT      NOT NULL DEFAULT 0,
    pending_agent_type       VARCHAR(10),
    pending_target_result_id VARCHAR(255),
    pending_reason           TEXT,
    pending_kind             VARCHAR(20),
    created_by               UUID,
    created_at               TIMESTAMPTZ NOT NULL,
    updated_at               TIMESTAMPTZ NOT NULL,
    CONSTRAINT uq_analysis_run_change_request UNIQUE (change_request_id)
);

CREATE TABLE IF NOT EXISTS analysis_run_agent (
    analysis_run_agent_id UUID PRIMARY KEY,
    run_id                UUID        NOT NULL REFERENCES analysis_run (run_id),
    agent_type            VARCHAR(10) NOT NULL,
    agent_status          VARCHAR(20) NOT NULL,
    current_result_id     VARCHAR(255),
    result_revision       INTEGER,
    upstream_result_ids   JSONB       NOT NULL DEFAULT '[]'::jsonb,
    stale                 BOOLEAN     NOT NULL DEFAULT FALSE,
    result_count          INTEGER     NOT NULL DEFAULT 0,
    started_at            TIMESTAMPTZ,
    CONSTRAINT uq_analysis_run_agent UNIQUE (run_id, agent_type)
);

CREATE TABLE IF NOT EXISTS run_result (
    run_result_id       UUID PRIMARY KEY,
    run_id              UUID         NOT NULL REFERENCES analysis_run (run_id),
    result_id           VARCHAR(255) NOT NULL,
    agent_type          VARCHAR(10)  NOT NULL,
    result_revision     INTEGER      NOT NULL,
    execution_status    VARCHAR(20)  NOT NULL,
    upstream_result_ids JSONB        NOT NULL DEFAULT '[]'::jsonb,
    result_payload      JSONB        NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL,
    edited_by           UUID,
    edited_from_result_id VARCHAR(255),
    edit_reason         TEXT,
    CONSTRAINT uq_run_result UNIQUE (run_id, result_id)
);

CREATE TABLE IF NOT EXISTS run_operation (
    run_operation_id UUID PRIMARY KEY,
    run_id           UUID         NOT NULL REFERENCES analysis_run (run_id),
    operation_id     VARCHAR(255) NOT NULL,
    request_type     VARCHAR(30)  NOT NULL,
    request_digest   CHAR(64)     NOT NULL,
    receipt          JSONB        NOT NULL,
    created_at       TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_run_operation UNIQUE (run_id, operation_id)
);

-- 검토/입력 대기 해제 이력 (감사용, 불변)
CREATE TABLE IF NOT EXISTS run_review_resolution (
    run_review_resolution_id UUID PRIMARY KEY,
    run_id             UUID         NOT NULL REFERENCES analysis_run (run_id),
    operation_id       VARCHAR(255) NOT NULL,
    agent_type         VARCHAR(10)  NOT NULL,
    kind               VARCHAR(20)  NOT NULL,
    target_result_id   VARCHAR(255),
    decision           VARCHAR(20)  NOT NULL,
    resolved_by        UUID         NOT NULL,
    comment            TEXT,
    created_at         TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_run_review_resolution UNIQUE (run_id, operation_id)
);

-- Run 입력 문서 (불변, 추가만). REQUEST_INPUT: {agent1_input, rate_card_id}, PM_REVIEW: AI의 PMReview JSON 그대로.
-- Backend는 payload 내용을 해석하지 않고 보관한다(내용 검증은 AI Agent 계약이 소유).
CREATE TABLE IF NOT EXISTS run_input (
    run_input_id   UUID PRIMARY KEY,
    run_id         UUID         NOT NULL REFERENCES analysis_run (run_id),
    kind           VARCHAR(20)  NOT NULL,
    input_revision INTEGER      NOT NULL,
    payload        TEXT         NOT NULL,
    submitted_by   UUID         NOT NULL,
    operation_id   VARCHAR(255),
    created_at     TIMESTAMPTZ  NOT NULL,
    CONSTRAINT uq_run_input UNIQUE (run_id, kind, input_revision)
);
