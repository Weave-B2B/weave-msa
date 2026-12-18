-- Run 단위 작업 점유: 한 Run을 동시에 한 워커 작업만 이어 실행한다.
-- 단계 실행 점유(execution lease)와 달리 작업 시작부터 끝까지 잡아, 단계 사이(확인 게이트 등)에도 중복 실행을 막는다.
CREATE TABLE run_worker_lease (
    run_id uuid PRIMARY KEY REFERENCES analysis_run(run_id) ON DELETE CASCADE,
    holder_token uuid NOT NULL,
    operation_id varchar(200),
    acquired_at timestamptz NOT NULL,
    expires_at timestamptz NOT NULL
);
