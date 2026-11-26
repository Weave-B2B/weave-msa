-- 엑셀 단가표 등록 출처 이력 및 Run 계산 컨텍스트 리비전 지원

CREATE TABLE IF NOT EXISTS public.rate_card_import_history (
    import_history_id     uuid        NOT NULL,
    project_id            uuid        NOT NULL,
    company_id            uuid        NOT NULL,
    document_version_id   uuid        NOT NULL,
    source_sha256         varchar(64) NOT NULL,
    normalized_input_hash varchar(64) NOT NULL,
    rate_card_version_id  uuid        NOT NULL,
    operation_id          varchar(255) NOT NULL,
    import_status         varchar(30) NOT NULL,
    created_by            uuid        NOT NULL,
    created_at            timestamptz NOT NULL,
    CONSTRAINT rate_card_import_history_pkey PRIMARY KEY (import_history_id),
    CONSTRAINT uq_rate_card_import_project_op UNIQUE (project_id, operation_id)
);

CREATE INDEX IF NOT EXISTS ix_rate_card_import_project_hash
    ON public.rate_card_import_history (project_id, normalized_input_hash);

CREATE INDEX IF NOT EXISTS ix_rate_card_import_project_docver
    ON public.rate_card_import_history (project_id, document_version_id);

-- run_input.kind에 CALCULATION_CONTEXT 등 확장 kind를 여유 있게 저장할 수 있도록 길이 확장
ALTER TABLE public.run_input
    ALTER COLUMN kind TYPE varchar(40);
