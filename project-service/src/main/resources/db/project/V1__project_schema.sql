-- project-service 스키마 (project).
-- 루트(모놀리스) db/migration V0~V7을 적용한 최종 public 스키마에서 프로젝트·문서 테이블 11개를 pg_dump --schema-only로 뽑아
-- 스키마 이름(public.)만 지웠다. 열·기본값·CHECK·PK·UNIQUE·인덱스·FK는 모놀리스와 같다.
-- 11개 테이블 밖을 가리키는 FK는 원래 없다 (회사·사용자·변경 합의 ID는 FK 없이 uuid 열로만 둔다).
-- 모놀리스 마이그레이션 파일은 고치지 않는다. 일괄 전환 때 public → project 데이터 이전은 scripts/cutover/project에서 한다.

CREATE TABLE baseline (
    baseline_id uuid NOT NULL,
    baseline_effective_date date,
    baseline_status character varying(30) NOT NULL,
    baseline_version_no integer NOT NULL,
    change_reason text,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    project_id uuid NOT NULL,
    change_agreement_id uuid,
    ended_at timestamp(6) with time zone,
    ended_by uuid
);

CREATE TABLE baseline_document (
    baseline_document_id uuid NOT NULL,
    baseline_id uuid NOT NULL,
    document_version_id uuid NOT NULL,
    judgment_role character varying(30) DEFAULT 'BASELINE'::character varying NOT NULL,
    CONSTRAINT baseline_document_judgment_role_check CHECK (((judgment_role)::text = ANY (ARRAY[('BASELINE'::character varying)::text, ('REFERENCE'::character varying)::text])))
);

CREATE TABLE document (
    document_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    document_title character varying(500) NOT NULL,
    document_type character varying(30) NOT NULL,
    project_id uuid NOT NULL,
    document_code character varying(30)
);

CREATE TABLE document_chunk (
    document_chunk_id uuid NOT NULL,
    chunk_origin character varying(30) NOT NULL,
    chunk_text text NOT NULL,
    end_offset integer,
    page_number integer,
    paragraph_ref character varying(255),
    start_offset integer,
    document_version_id uuid NOT NULL,
    heading character varying(500),
    page_end integer,
    line_start integer,
    line_end integer,
    extraction_version character varying(100)
);

CREATE TABLE document_version (
    document_version_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    document_approval_status character varying(30) NOT NULL,
    document_effective_date date,
    document_version_no integer NOT NULL,
    extraction_error text,
    extraction_status character varying(30) NOT NULL,
    document_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    extraction_completed_at timestamp(6) with time zone,
    extraction_error_code character varying(100),
    extraction_failed_stage character varying(30),
    extraction_request_id uuid,
    extraction_requested_at timestamp(6) with time zone,
    extraction_retryable boolean,
    extraction_version character varying(100),
    section_count integer,
    CONSTRAINT document_version_extraction_failed_stage_check CHECK (((extraction_failed_stage)::text = ANY (ARRAY[('EXTRACT'::character varying)::text, ('CHUNK'::character varying)::text, ('EMBED'::character varying)::text])))
);

CREATE TABLE file_object (
    file_object_id uuid NOT NULL,
    company_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    file_purpose character varying(30) NOT NULL,
    mime_type character varying(100) NOT NULL,
    object_key text NOT NULL,
    original_filename character varying(500) NOT NULL,
    sha256 character varying(64) NOT NULL,
    size_bytes bigint NOT NULL,
    upload_status character varying(30) NOT NULL,
    project_id uuid NOT NULL
);

CREATE TABLE job_role (
    job_role_id uuid NOT NULL,
    company_id uuid NOT NULL,
    job_role_code character varying(50) NOT NULL,
    job_role_name character varying(100) NOT NULL
);

CREATE TABLE project (
    project_id uuid NOT NULL,
    company_id uuid NOT NULL,
    contract_type character varying(30) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    customer_name character varying(255) NOT NULL,
    end_date date,
    project_currency character varying(3) NOT NULL,
    project_name character varying(255) NOT NULL,
    project_status character varying(30) NOT NULL,
    start_date date,
    company_role_name character varying(50),
    contract_amount numeric(18,2)
);

CREATE TABLE rate_card_import_history (
    import_history_id uuid NOT NULL,
    project_id uuid NOT NULL,
    company_id uuid NOT NULL,
    document_version_id uuid NOT NULL,
    source_sha256 character varying(64) NOT NULL,
    normalized_input_hash character varying(64) NOT NULL,
    rate_card_version_id uuid NOT NULL,
    operation_id character varying(255) NOT NULL,
    import_status character varying(30) NOT NULL,
    created_by uuid NOT NULL,
    created_at timestamp with time zone NOT NULL
);

CREATE TABLE rate_card_version (
    rate_card_version_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    hours_per_md numeric(10,2) NOT NULL,
    rate_card_version_no integer NOT NULL,
    rate_currency character varying(3) NOT NULL,
    rate_effective_date date NOT NULL,
    project_id uuid NOT NULL
);

CREATE TABLE role_rate (
    role_rate_id uuid NOT NULL,
    internal_rate numeric(18,2) NOT NULL,
    selling_rate numeric(18,2) NOT NULL,
    job_role_id uuid NOT NULL,
    rate_card_version_id uuid NOT NULL
);

ALTER TABLE baseline_document ADD CONSTRAINT baseline_document_pkey PRIMARY KEY (baseline_document_id);

ALTER TABLE baseline ADD CONSTRAINT baseline_pkey PRIMARY KEY (baseline_id);

ALTER TABLE document_chunk ADD CONSTRAINT document_chunk_pkey PRIMARY KEY (document_chunk_id);

ALTER TABLE document ADD CONSTRAINT document_pkey PRIMARY KEY (document_id);

ALTER TABLE document_version ADD CONSTRAINT document_version_pkey PRIMARY KEY (document_version_id);

ALTER TABLE file_object ADD CONSTRAINT file_object_pkey PRIMARY KEY (file_object_id);

ALTER TABLE job_role ADD CONSTRAINT job_role_pkey PRIMARY KEY (job_role_id);

ALTER TABLE project ADD CONSTRAINT project_pkey PRIMARY KEY (project_id);

ALTER TABLE rate_card_import_history ADD CONSTRAINT rate_card_import_history_pkey PRIMARY KEY (import_history_id);

ALTER TABLE rate_card_version ADD CONSTRAINT rate_card_version_pkey PRIMARY KEY (rate_card_version_id);

ALTER TABLE role_rate ADD CONSTRAINT role_rate_pkey PRIMARY KEY (role_rate_id);

ALTER TABLE document ADD CONSTRAINT uk_document_project_code UNIQUE (project_id, document_code);

ALTER TABLE baseline ADD CONSTRAINT uksxwsg6wopxcq7jd3t66mqd7wm UNIQUE (change_agreement_id);

ALTER TABLE rate_card_import_history ADD CONSTRAINT uq_rate_card_import_project_op UNIQUE (project_id, operation_id);

ALTER TABLE document_version ADD CONSTRAINT fk297ymm812w8bd8tweq2qmbdpo FOREIGN KEY (file_object_id) REFERENCES file_object(file_object_id);

ALTER TABLE rate_card_version ADD CONSTRAINT fk40fu53hr20d6u87dpqqmmx1ia FOREIGN KEY (project_id) REFERENCES project(project_id);

ALTER TABLE role_rate ADD CONSTRAINT fk44uqs8up08svhgqr0mcfe927c FOREIGN KEY (rate_card_version_id) REFERENCES rate_card_version(rate_card_version_id);

ALTER TABLE baseline ADD CONSTRAINT fk6kc0w1f0l9ub2iqynqhq0pey FOREIGN KEY (project_id) REFERENCES project(project_id);

ALTER TABLE document ADD CONSTRAINT fkebvohyx0uckt4eb2cpiqiciba FOREIGN KEY (project_id) REFERENCES project(project_id);

ALTER TABLE file_object ADD CONSTRAINT fkgafjf29wqncpfc0e7sfu7026l FOREIGN KEY (project_id) REFERENCES project(project_id);

ALTER TABLE document_chunk ADD CONSTRAINT fkgbr2t468uvefkjhimxemrjdrl FOREIGN KEY (document_version_id) REFERENCES document_version(document_version_id);

ALTER TABLE baseline_document ADD CONSTRAINT fkjikw2xfjid3dlmsobu7u7mxwb FOREIGN KEY (baseline_id) REFERENCES baseline(baseline_id);

ALTER TABLE baseline_document ADD CONSTRAINT fklyqhwhcfo4qa4cg1t3xi73m58 FOREIGN KEY (document_version_id) REFERENCES document_version(document_version_id);

ALTER TABLE document_version ADD CONSTRAINT fknvpdtplqabenasvgs0q5e3db4 FOREIGN KEY (document_id) REFERENCES document(document_id);

ALTER TABLE role_rate ADD CONSTRAINT fkvambwycu3i1k4f120fsx0uuf FOREIGN KEY (job_role_id) REFERENCES job_role(job_role_id);

CREATE INDEX ix_rate_card_import_project_docver ON rate_card_import_history USING btree (project_id, document_version_id);

CREATE INDEX ix_rate_card_import_project_hash ON rate_card_import_history USING btree (project_id, normalized_input_hash);
