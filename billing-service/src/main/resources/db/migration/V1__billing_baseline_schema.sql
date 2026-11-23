-- 청구 서비스(billing-service) 스키마 baseline.
-- 모놀리스(weave-backend) V1__baseline_schema.sql에서 청구 테이블 11개와 그 테이블끼리의 제약·인덱스만 그대로 옮겼다
-- (모놀리스 복사 시점 042d968 기준. V2~V6에는 청구 테이블 변경이 없다).
-- 원본은 public 스키마를 명시했지만, 여기서는 스키마 이름을 빼서 Flyway가 설정한 스키마(spring.flyway.schemas = billing)에 만들어지게 했다.
-- 원본처럼 "없으면 만들기" 형태라 재실행해도 데이터는 바뀌지 않는다.

-- 원본: acceptance_evidence
CREATE TABLE IF NOT EXISTS acceptance_evidence (
    acceptance_evidence_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    acceptance_record_id uuid NOT NULL
);

-- 원본: acceptance_record
CREATE TABLE IF NOT EXISTS acceptance_record (
    acceptance_record_id uuid NOT NULL,
    acceptance_confirmed_at timestamp(6) with time zone,
    acceptance_note text,
    acceptance_status character varying(30) NOT NULL,
    created_by uuid NOT NULL,
    execution_id uuid NOT NULL
);

-- 원본: actual_effort
CREATE TABLE IF NOT EXISTS actual_effort (
    actual_effort_id uuid NOT NULL,
    actual_internal_rate numeric(18,2),
    actual_md numeric(10,2) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    effort_note text,
    job_role_id uuid NOT NULL,
    execution_id uuid NOT NULL
);

-- 원본: billing_candidate
CREATE TABLE IF NOT EXISTS billing_candidate (
    billing_candidate_id uuid NOT NULL,
    agreement_item_id uuid NOT NULL,
    billing_ratio numeric(5,2) NOT NULL,
    checked_at timestamp(6) with time zone,
    eligibility_status character varying(30) NOT NULL,
    project_id uuid NOT NULL
);

-- 원본: billing_condition
CREATE TABLE IF NOT EXISTS billing_condition (
    billing_condition_id uuid NOT NULL,
    change_agreement_id uuid NOT NULL,
    checked_at timestamp(6) with time zone,
    company_member_id uuid,
    condition_status character varying(30) NOT NULL,
    condition_text text NOT NULL,
    file_object_id uuid
);

-- 원본: billing_evidence
CREATE TABLE IF NOT EXISTS billing_evidence (
    billing_evidence_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    billing_record_id uuid NOT NULL
);

-- 원본: billing_record
CREATE TABLE IF NOT EXISTS billing_record (
    billing_record_id uuid NOT NULL,
    billed_subtotal numeric(18,2) NOT NULL,
    billed_tax_amount numeric(18,2) NOT NULL,
    billed_total_amount numeric(18,2) NOT NULL,
    billing_due_date date,
    correction_note text,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    external_invoice_number character varying(100),
    issued_date date NOT NULL,
    project_id uuid NOT NULL,
    invoice_draft_id uuid NOT NULL
);

-- 원본: execution
CREATE TABLE IF NOT EXISTS execution (
    execution_id uuid NOT NULL,
    actual_schedule_impact numeric(10,2),
    agreement_item_id uuid NOT NULL,
    authorized_at timestamp(6) with time zone NOT NULL,
    company_member_id uuid NOT NULL,
    completed_date date,
    execution_status character varying(30) NOT NULL
);

-- 원본: execution_status_history
CREATE TABLE IF NOT EXISTS execution_status_history (
    execution_status_history_id uuid NOT NULL,
    changed_at timestamp(6) with time zone NOT NULL,
    changed_by uuid NOT NULL,
    from_status character varying(30) NOT NULL,
    reason text NOT NULL,
    to_status character varying(30) NOT NULL,
    execution_id uuid NOT NULL,
    CONSTRAINT execution_status_history_from_status_check CHECK (((from_status)::text = ANY ((ARRAY['NOT_STARTED'::character varying, 'IN_PROGRESS'::character varying, 'ON_HOLD'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT execution_status_history_to_status_check CHECK (((to_status)::text = ANY ((ARRAY['NOT_STARTED'::character varying, 'IN_PROGRESS'::character varying, 'ON_HOLD'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying])::text[])))
);

-- 원본: invoice_draft
CREATE TABLE IF NOT EXISTS invoice_draft (
    invoice_draft_id uuid NOT NULL,
    billing_date date,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    description text,
    draft_due_date date,
    draft_subtotal numeric(18,2) NOT NULL,
    draft_tax_amount numeric(18,2) NOT NULL,
    draft_total_amount numeric(18,2) NOT NULL,
    project_id uuid NOT NULL
);

-- 원본: invoice_item
CREATE TABLE IF NOT EXISTS invoice_item (
    invoice_item_id uuid NOT NULL,
    billed_amount numeric(18,2) NOT NULL,
    billing_candidate_id uuid NOT NULL,
    invoice_draft_id uuid NOT NULL
);

-- 원본: acceptance_evidence acceptance_evidence_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'acceptance_evidence_pkey' AND conrelid = 'acceptance_evidence'::regclass) THEN
        ALTER TABLE acceptance_evidence ADD CONSTRAINT acceptance_evidence_pkey PRIMARY KEY (acceptance_evidence_id);
    END IF;
END $$;

-- 원본: acceptance_record acceptance_record_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'acceptance_record_pkey' AND conrelid = 'acceptance_record'::regclass) THEN
        ALTER TABLE acceptance_record ADD CONSTRAINT acceptance_record_pkey PRIMARY KEY (acceptance_record_id);
    END IF;
END $$;

-- 원본: actual_effort actual_effort_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'actual_effort_pkey' AND conrelid = 'actual_effort'::regclass) THEN
        ALTER TABLE actual_effort ADD CONSTRAINT actual_effort_pkey PRIMARY KEY (actual_effort_id);
    END IF;
END $$;

-- 원본: billing_candidate billing_candidate_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'billing_candidate_pkey' AND conrelid = 'billing_candidate'::regclass) THEN
        ALTER TABLE billing_candidate ADD CONSTRAINT billing_candidate_pkey PRIMARY KEY (billing_candidate_id);
    END IF;
END $$;

-- 원본: billing_condition billing_condition_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'billing_condition_pkey' AND conrelid = 'billing_condition'::regclass) THEN
        ALTER TABLE billing_condition ADD CONSTRAINT billing_condition_pkey PRIMARY KEY (billing_condition_id);
    END IF;
END $$;

-- 원본: billing_evidence billing_evidence_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'billing_evidence_pkey' AND conrelid = 'billing_evidence'::regclass) THEN
        ALTER TABLE billing_evidence ADD CONSTRAINT billing_evidence_pkey PRIMARY KEY (billing_evidence_id);
    END IF;
END $$;

-- 원본: billing_record billing_record_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'billing_record_pkey' AND conrelid = 'billing_record'::regclass) THEN
        ALTER TABLE billing_record ADD CONSTRAINT billing_record_pkey PRIMARY KEY (billing_record_id);
    END IF;
END $$;

-- 원본: execution execution_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'execution_pkey' AND conrelid = 'execution'::regclass) THEN
        ALTER TABLE execution ADD CONSTRAINT execution_pkey PRIMARY KEY (execution_id);
    END IF;
END $$;

-- 원본: execution_status_history execution_status_history_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'execution_status_history_pkey' AND conrelid = 'execution_status_history'::regclass) THEN
        ALTER TABLE execution_status_history ADD CONSTRAINT execution_status_history_pkey PRIMARY KEY (execution_status_history_id);
    END IF;
END $$;

-- 원본: invoice_draft invoice_draft_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'invoice_draft_pkey' AND conrelid = 'invoice_draft'::regclass) THEN
        ALTER TABLE invoice_draft ADD CONSTRAINT invoice_draft_pkey PRIMARY KEY (invoice_draft_id);
    END IF;
END $$;

-- 원본: invoice_item invoice_item_pkey
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'invoice_item_pkey' AND conrelid = 'invoice_item'::regclass) THEN
        ALTER TABLE invoice_item ADD CONSTRAINT invoice_item_pkey PRIMARY KEY (invoice_item_id);
    END IF;
END $$;

-- 원본: billing_candidate uk_billing_candidate_agreement_item
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_billing_candidate_agreement_item' AND conrelid = 'billing_candidate'::regclass) THEN
        ALTER TABLE billing_candidate ADD CONSTRAINT uk_billing_candidate_agreement_item UNIQUE (agreement_item_id);
    END IF;
END $$;

-- 원본: billing_record uk_billing_record_draft
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_billing_record_draft' AND conrelid = 'billing_record'::regclass) THEN
        ALTER TABLE billing_record ADD CONSTRAINT uk_billing_record_draft UNIQUE (invoice_draft_id);
    END IF;
END $$;

-- 원본: billing_record uk_billing_record_external_number
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_billing_record_external_number' AND conrelid = 'billing_record'::regclass) THEN
        ALTER TABLE billing_record ADD CONSTRAINT uk_billing_record_external_number UNIQUE (external_invoice_number);
    END IF;
END $$;

-- 원본: execution uk_execution_agreement_item
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_execution_agreement_item' AND conrelid = 'execution'::regclass) THEN
        ALTER TABLE execution ADD CONSTRAINT uk_execution_agreement_item UNIQUE (agreement_item_id);
    END IF;
END $$;

-- 원본: invoice_item uk_invoice_item_candidate
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_invoice_item_candidate' AND conrelid = 'invoice_item'::regclass) THEN
        ALTER TABLE invoice_item ADD CONSTRAINT uk_invoice_item_candidate UNIQUE (invoice_draft_id, billing_candidate_id);
    END IF;
END $$;

-- 원본: acceptance_record fkaisgkcywlk6r3tns5uc747udj
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkaisgkcywlk6r3tns5uc747udj' AND conrelid = 'acceptance_record'::regclass) THEN
        ALTER TABLE acceptance_record ADD CONSTRAINT fkaisgkcywlk6r3tns5uc747udj FOREIGN KEY (execution_id) REFERENCES execution(execution_id);
    END IF;
END $$;

-- 원본: actual_effort fkbayqgdll3d6f4d83sxi84esxp
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkbayqgdll3d6f4d83sxi84esxp' AND conrelid = 'actual_effort'::regclass) THEN
        ALTER TABLE actual_effort ADD CONSTRAINT fkbayqgdll3d6f4d83sxi84esxp FOREIGN KEY (execution_id) REFERENCES execution(execution_id);
    END IF;
END $$;

-- 원본: billing_evidence fkg8d3w76c0h9npyx3nr43wsdc1
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkg8d3w76c0h9npyx3nr43wsdc1' AND conrelid = 'billing_evidence'::regclass) THEN
        ALTER TABLE billing_evidence ADD CONSTRAINT fkg8d3w76c0h9npyx3nr43wsdc1 FOREIGN KEY (billing_record_id) REFERENCES billing_record(billing_record_id);
    END IF;
END $$;

-- 원본: execution_status_history fkgown2ko7hfivm2j0ajrduq4ju
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkgown2ko7hfivm2j0ajrduq4ju' AND conrelid = 'execution_status_history'::regclass) THEN
        ALTER TABLE execution_status_history ADD CONSTRAINT fkgown2ko7hfivm2j0ajrduq4ju FOREIGN KEY (execution_id) REFERENCES execution(execution_id);
    END IF;
END $$;

-- 원본: billing_record fkkv61q39j1e9f87510r9ge86mn
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkkv61q39j1e9f87510r9ge86mn' AND conrelid = 'billing_record'::regclass) THEN
        ALTER TABLE billing_record ADD CONSTRAINT fkkv61q39j1e9f87510r9ge86mn FOREIGN KEY (invoice_draft_id) REFERENCES invoice_draft(invoice_draft_id);
    END IF;
END $$;

-- 원본: acceptance_evidence fkl0east9dilbgsgiu13u8otnlm
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkl0east9dilbgsgiu13u8otnlm' AND conrelid = 'acceptance_evidence'::regclass) THEN
        ALTER TABLE acceptance_evidence ADD CONSTRAINT fkl0east9dilbgsgiu13u8otnlm FOREIGN KEY (acceptance_record_id) REFERENCES acceptance_record(acceptance_record_id);
    END IF;
END $$;

-- 원본: invoice_item fkppkc2bq9j68tlbpewiugqmlfg
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkppkc2bq9j68tlbpewiugqmlfg' AND conrelid = 'invoice_item'::regclass) THEN
        ALTER TABLE invoice_item ADD CONSTRAINT fkppkc2bq9j68tlbpewiugqmlfg FOREIGN KEY (billing_candidate_id) REFERENCES billing_candidate(billing_candidate_id);
    END IF;
END $$;

-- 원본: invoice_item fksr3gue99lptfj3vdjq0y0dl1n
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fksr3gue99lptfj3vdjq0y0dl1n' AND conrelid = 'invoice_item'::regclass) THEN
        ALTER TABLE invoice_item ADD CONSTRAINT fksr3gue99lptfj3vdjq0y0dl1n FOREIGN KEY (invoice_draft_id) REFERENCES invoice_draft(invoice_draft_id);
    END IF;
END $$;
