-- Weave 백엔드 스키마 baseline.
-- 이 시점까지의 테이블은 기존 수동 DDL(db/manual)과 엔티티(ddl-auto: update)로 만들어진 상태를 그대로 옮긴 것이다.
-- 이후 스키마 변경은 V<번호>__<설명>.sql 파일을 새로 추가한다 (이미 적용된 파일은 수정하지 않는다).
-- 생성 방법: docker exec weave-postgres pg_dump -U weave -d weave --schema-only --no-owner --no-privileges -n public





CREATE TABLE public.acceptance_evidence (
    acceptance_evidence_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    acceptance_record_id uuid NOT NULL
);



CREATE TABLE public.acceptance_record (
    acceptance_record_id uuid NOT NULL,
    acceptance_confirmed_at timestamp(6) with time zone,
    acceptance_note text,
    acceptance_status character varying(30) NOT NULL,
    created_by uuid NOT NULL,
    execution_id uuid NOT NULL
);



CREATE TABLE public.actual_effort (
    actual_effort_id uuid NOT NULL,
    actual_internal_rate numeric(18,2),
    actual_md numeric(10,2) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    effort_note text,
    job_role_id uuid NOT NULL,
    execution_id uuid NOT NULL
);



CREATE TABLE public.agreement_item (
    agreement_item_id uuid NOT NULL,
    agreed_amount numeric(18,2) NOT NULL,
    agreed_scope text,
    charge_type character varying(30) NOT NULL,
    request_item_id uuid NOT NULL,
    change_agreement_id uuid NOT NULL,
    stable_item_key uuid NOT NULL
);



CREATE TABLE public.ai_analysis (
    ai_analysis_id uuid NOT NULL,
    analysis_created_at timestamp(6) with time zone NOT NULL,
    analysis_status character varying(30) NOT NULL,
    analysis_type character varying(30) NOT NULL,
    completed_at timestamp(6) with time zone,
    error_code character varying(100),
    input_hash varchar(64),
    model_id character varying(255),
    prompt_version character varying(100),
    requested_by uuid,
    result jsonb,
    retry_count integer NOT NULL,
    retryable boolean,
    review_version_id uuid NOT NULL,
    input_snapshot jsonb
);



CREATE TABLE public.analysis_run (
    run_id uuid NOT NULL,
    project_id uuid NOT NULL,
    change_request_id uuid NOT NULL,
    run_status character varying(30) NOT NULL,
    state_revision bigint DEFAULT 0 NOT NULL,
    pending_agent_type character varying(10),
    pending_target_result_id character varying(255),
    pending_reason text,
    pending_kind character varying(20),
    created_by uuid,
    created_at timestamp with time zone NOT NULL,
    updated_at timestamp with time zone NOT NULL
);



CREATE TABLE public.analysis_run_agent (
    analysis_run_agent_id uuid NOT NULL,
    run_id uuid NOT NULL,
    agent_type character varying(10) NOT NULL,
    agent_status character varying(20) NOT NULL,
    current_result_id character varying(255),
    result_revision integer,
    upstream_result_ids jsonb DEFAULT '[]'::jsonb NOT NULL,
    stale boolean DEFAULT false NOT NULL,
    result_count integer DEFAULT 0 NOT NULL,
    started_at timestamp with time zone
);



CREATE TABLE public.app_user (
    user_id uuid NOT NULL,
    auth_subject character varying(255) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    email character varying(320),
    user_name character varying(100),
    password_hash character varying(100)
);



CREATE TABLE public.audit_event (
    audit_event_id uuid NOT NULL,
    action character varying(100) NOT NULL,
    actor_company_member_id uuid,
    actor_user_id uuid,
    company_id uuid NOT NULL,
    details jsonb NOT NULL,
    occurred_at timestamp(6) with time zone NOT NULL,
    project_id uuid,
    target_id uuid NOT NULL,
    target_type character varying(50) NOT NULL
);



CREATE TABLE public.auth_session (
    session_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL,
    refresh_token_hash character varying(64) NOT NULL,
    revoked_at timestamp(6) with time zone,
    user_email character varying(320),
    user_id uuid NOT NULL,
    version bigint NOT NULL
);



CREATE TABLE public.baseline (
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



CREATE TABLE public.baseline_document (
    baseline_document_id uuid NOT NULL,
    baseline_id uuid NOT NULL,
    document_version_id uuid NOT NULL,
    judgment_role character varying(30) DEFAULT 'BASELINE'::character varying NOT NULL,
    CONSTRAINT baseline_document_judgment_role_check CHECK (((judgment_role)::text = ANY ((ARRAY['BASELINE'::character varying, 'REFERENCE'::character varying])::text[])))
);



CREATE TABLE public.billing_candidate (
    billing_candidate_id uuid NOT NULL,
    agreement_item_id uuid NOT NULL,
    billing_ratio numeric(5,2) NOT NULL,
    checked_at timestamp(6) with time zone,
    eligibility_status character varying(30) NOT NULL,
    project_id uuid NOT NULL
);



CREATE TABLE public.billing_condition (
    billing_condition_id uuid NOT NULL,
    change_agreement_id uuid NOT NULL,
    checked_at timestamp(6) with time zone,
    company_member_id uuid,
    condition_status character varying(30) NOT NULL,
    condition_text text NOT NULL,
    file_object_id uuid
);



CREATE TABLE public.billing_evidence (
    billing_evidence_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    billing_record_id uuid NOT NULL
);



CREATE TABLE public.billing_record (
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



CREATE TABLE public.change_agreement (
    change_agreement_id uuid NOT NULL,
    acceptance_required boolean NOT NULL,
    agreed_amount numeric(18,2) NOT NULL,
    agreement_commercial_decision character varying(30) NOT NULL,
    agreement_currency character varying(3) NOT NULL,
    baseline_id uuid,
    completion_required boolean NOT NULL,
    created_by uuid NOT NULL,
    document_version_id uuid,
    finalized_at timestamp(6) with time zone NOT NULL,
    project_id uuid NOT NULL,
    customer_response_id uuid NOT NULL
);



CREATE TABLE public.change_request (
    change_request_id uuid NOT NULL,
    change_request_title character varying(500) NOT NULL,
    company_member_id uuid,
    cr_number character varying(100) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    needs_reanalysis boolean NOT NULL,
    priority character varying(30) NOT NULL,
    progress_status character varying(30) NOT NULL,
    project_id uuid NOT NULL,
    review_version_id uuid,
    lock_version bigint NOT NULL
);



CREATE TABLE public.company (
    company_id uuid NOT NULL,
    company_name character varying(255) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    usage_purpose character varying(50)
);



CREATE TABLE public.company_member (
    company_member_id uuid NOT NULL,
    can_approve boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid,
    member_email character varying(320) NOT NULL,
    member_name character varying(100) NOT NULL,
    member_role character varying(30) NOT NULL,
    member_status character varying(30) NOT NULL,
    company_id uuid NOT NULL,
    user_id uuid
);



CREATE TABLE public.customer_response (
    customer_response_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    responder_name character varying(100) NOT NULL,
    responder_position character varying(100),
    response_confirmed_at timestamp(6) with time zone NOT NULL,
    response_original_text text,
    response_status character varying(30) NOT NULL,
    delivery_record_id uuid NOT NULL
);



CREATE TABLE public.delivery_record (
    delivery_record_id uuid NOT NULL,
    created_by uuid NOT NULL,
    delivery_channel character varying(30) NOT NULL,
    delivery_note text,
    delivery_recipient character varying(500) NOT NULL,
    internal_approval_id uuid NOT NULL,
    sent_at timestamp(6) with time zone NOT NULL
);



CREATE TABLE public.document (
    document_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    document_title character varying(500) NOT NULL,
    document_type character varying(30) NOT NULL,
    project_id uuid NOT NULL,
    document_code character varying(30)
);



CREATE TABLE public.document_chunk (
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



CREATE TABLE public.document_version (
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
    CONSTRAINT document_version_extraction_failed_stage_check CHECK (((extraction_failed_stage)::text = ANY ((ARRAY['EXTRACT'::character varying, 'CHUNK'::character varying, 'EMBED'::character varying])::text[])))
);



CREATE TABLE public.estimate_line (
    estimate_line_id uuid NOT NULL,
    assumptions text,
    confirmed_at timestamp(6) with time zone,
    confirmed_by uuid,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid,
    estimate_edit_reason text,
    estimate_status character varying(30) NOT NULL,
    estimated_md numeric(10,2) NOT NULL,
    internal_rate_snapshot numeric(18,2) NOT NULL,
    job_role_id uuid NOT NULL,
    request_item_id uuid NOT NULL,
    role_rate_id uuid,
    selling_rate_snapshot numeric(18,2) NOT NULL,
    task text NOT NULL,
    shared_work_key character varying(120),
    linked_item_ids jsonb DEFAULT '[]'::jsonb NOT NULL
);



CREATE TABLE public.execution (
    execution_id uuid NOT NULL,
    actual_schedule_impact numeric(10,2),
    agreement_item_id uuid NOT NULL,
    authorized_at timestamp(6) with time zone NOT NULL,
    company_member_id uuid NOT NULL,
    completed_date date,
    execution_status character varying(30) NOT NULL
);



CREATE TABLE public.execution_status_history (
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



CREATE TABLE public.file_object (
    file_object_id uuid NOT NULL,
    company_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    file_purpose character varying(30) NOT NULL,
    mime_type character varying(100) NOT NULL,
    object_key text NOT NULL,
    original_filename character varying(500) NOT NULL,
    sha256 varchar(64) NOT NULL,
    size_bytes bigint NOT NULL,
    upload_status character varying(30) NOT NULL,
    project_id uuid NOT NULL
);



CREATE TABLE public.internal_approval (
    internal_approval_id uuid NOT NULL,
    approval_decided_at timestamp(6) with time zone,
    approval_reason text,
    approved_content_hash varchar(64),
    company_member_id uuid NOT NULL,
    internal_approval_status character varying(30) NOT NULL,
    proposal_version_id uuid NOT NULL,
    requested_at timestamp(6) with time zone NOT NULL,
    requester_member_id uuid NOT NULL
);



CREATE TABLE public.invoice_draft (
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



CREATE TABLE public.invoice_item (
    invoice_item_id uuid NOT NULL,
    billed_amount numeric(18,2) NOT NULL,
    billing_candidate_id uuid NOT NULL,
    invoice_draft_id uuid NOT NULL
);



CREATE TABLE public.item_evidence (
    item_evidence_id uuid NOT NULL,
    ai_analysis_id uuid,
    conflict_type character varying(30),
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid,
    document_chunk_id uuid NOT NULL,
    evidence_origin character varying(30) NOT NULL,
    excluded_at timestamp(6) with time zone,
    excluded_by uuid,
    exclusion_reason text,
    location_verified boolean NOT NULL,
    quote text,
    request_item_id uuid NOT NULL
);



CREATE TABLE public.job_role (
    job_role_id uuid NOT NULL,
    company_id uuid NOT NULL,
    job_role_code character varying(50) NOT NULL,
    job_role_name character varying(100) NOT NULL
);



CREATE TABLE public.judgment_evidence (
    judgment_evidence_id uuid NOT NULL,
    item_evidence_id uuid NOT NULL,
    pm_judgment_id uuid NOT NULL
);



CREATE TABLE public.pm_judgment (
    pm_judgment_id uuid NOT NULL,
    company_member_id uuid NOT NULL,
    judged_at timestamp(6) with time zone NOT NULL,
    judgment_reason text,
    request_item_id uuid NOT NULL,
    scope_status character varying(30) NOT NULL
);



CREATE TABLE public.project (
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



CREATE TABLE public.project_member (
    project_member_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    project_id uuid NOT NULL,
    project_role character varying(30) NOT NULL,
    removed_at timestamp(6) with time zone,
    removed_by uuid,
    company_member_id uuid NOT NULL
);



CREATE TABLE public.proposal_version (
    proposal_version_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    frozen_at timestamp(6) with time zone,
    proposal_content_hash varchar(64),
    proposal_currency character varying(3) NOT NULL,
    proposal_text text NOT NULL,
    proposal_version_no integer NOT NULL,
    proposed_amount numeric(18,2) NOT NULL,
    review_version_id uuid NOT NULL
);



CREATE TABLE public.question_answer (
    question_answer_id uuid NOT NULL,
    answer text,
    answered_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    question text NOT NULL,
    question_status character varying(30) NOT NULL,
    request_item_id uuid,
    review_version_id uuid NOT NULL,
    answered_by uuid,
    created_by uuid,
    retired_at timestamp(6) with time zone,
    retired_by uuid,
    retirement_reason text,
    stable_question_key uuid NOT NULL,
    previous_question_answer_id uuid,
    active_stable_question_key uuid GENERATED ALWAYS AS (
CASE
    WHEN (retired_at IS NULL) THEN stable_question_key
    ELSE NULL::uuid
END) STORED
);



CREATE TABLE public.rate_card_version (
    rate_card_version_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    hours_per_md numeric(10,2) NOT NULL,
    rate_card_version_no integer NOT NULL,
    rate_currency character varying(3) NOT NULL,
    rate_effective_date date NOT NULL,
    project_id uuid NOT NULL
);



CREATE TABLE public.request_attachment (
    request_attachment_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    request_source_id uuid NOT NULL
);



CREATE TABLE public.request_item (
    request_item_id uuid NOT NULL,
    content text NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid,
    item_edit_reason text,
    item_origin character varying(30) NOT NULL,
    item_type character varying(30) NOT NULL,
    source_end integer,
    source_start integer,
    stable_item_key uuid NOT NULL,
    request_source_id uuid,
    review_version_id uuid NOT NULL,
    predecessor_item_ids jsonb NOT NULL,
    retired_at timestamp(6) with time zone,
    retired_by uuid,
    retirement_reason text,
    active_stable_item_key uuid GENERATED ALWAYS AS (
CASE
    WHEN (retired_at IS NULL) THEN stable_item_key
    ELSE NULL::uuid
END) STORED
);



CREATE TABLE public.request_note (
    request_note_id uuid NOT NULL,
    body text NOT NULL,
    company_member_id uuid NOT NULL,
    note_created_at timestamp(6) with time zone NOT NULL,
    change_request_id uuid NOT NULL
);



CREATE TABLE public.request_source (
    request_source_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    received_at timestamp(6) with time zone NOT NULL,
    request_channel character varying(30) NOT NULL,
    request_original_text text NOT NULL,
    request_recipient character varying(500),
    requester character varying(500),
    source_content_hash varchar(64) NOT NULL,
    change_request_id uuid NOT NULL
);



CREATE TABLE public.response_evidence (
    response_evidence_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    customer_response_id uuid NOT NULL
);



CREATE TABLE public.review_version (
    review_version_id uuid NOT NULL,
    acceptance_required boolean NOT NULL,
    additional_days numeric(10,2),
    baseline_id uuid NOT NULL,
    commercial_reason text,
    completion_required boolean NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    frozen_at timestamp(6) with time zone,
    project_id uuid NOT NULL,
    review_commercial_decision character varying(30),
    review_content_hash varchar(64),
    review_status character varying(30) NOT NULL,
    review_version_no integer NOT NULL,
    schedule_assumptions text,
    schedule_status character varying(30) NOT NULL,
    change_request_id uuid NOT NULL,
    item_revision bigint NOT NULL,
    question_revision bigint NOT NULL
);



CREATE TABLE public.role_rate (
    role_rate_id uuid NOT NULL,
    internal_rate numeric(18,2) NOT NULL,
    selling_rate numeric(18,2) NOT NULL,
    job_role_id uuid NOT NULL,
    rate_card_version_id uuid NOT NULL
);



CREATE TABLE public.run_coordination (
    run_id uuid NOT NULL,
    coordination_state jsonb NOT NULL,
    execution_leases jsonb DEFAULT '{}'::jsonb NOT NULL,
    review_bundle jsonb,
    updated_at timestamp with time zone NOT NULL
);



CREATE TABLE public.run_input (
    run_input_id uuid NOT NULL,
    run_id uuid NOT NULL,
    kind character varying(20) NOT NULL,
    input_revision integer NOT NULL,
    payload text NOT NULL,
    submitted_by uuid NOT NULL,
    operation_id character varying(255),
    created_at timestamp with time zone NOT NULL
);



CREATE TABLE public.run_operation (
    run_operation_id uuid NOT NULL,
    run_id uuid NOT NULL,
    operation_id character varying(255) NOT NULL,
    request_type character varying(30) NOT NULL,
    request_digest varchar(64) NOT NULL,
    receipt jsonb NOT NULL,
    created_at timestamp with time zone NOT NULL
);



CREATE TABLE public.run_result (
    run_result_id uuid NOT NULL,
    run_id uuid NOT NULL,
    result_id character varying(255) NOT NULL,
    agent_type character varying(10) NOT NULL,
    result_revision integer NOT NULL,
    execution_status character varying(20) NOT NULL,
    upstream_result_ids jsonb DEFAULT '[]'::jsonb NOT NULL,
    result_payload jsonb NOT NULL,
    created_at timestamp with time zone NOT NULL,
    edited_by uuid,
    edited_from_result_id character varying(255),
    edit_reason text
);



CREATE TABLE public.run_review_resolution (
    run_review_resolution_id uuid NOT NULL,
    run_id uuid NOT NULL,
    operation_id character varying(255) NOT NULL,
    agent_type character varying(10) NOT NULL,
    kind character varying(20) NOT NULL,
    target_result_id character varying(255),
    decision character varying(20) NOT NULL,
    resolved_by uuid NOT NULL,
    comment text,
    created_at timestamp with time zone NOT NULL
);



ALTER TABLE ONLY public.acceptance_evidence
    ADD CONSTRAINT acceptance_evidence_pkey PRIMARY KEY (acceptance_evidence_id);



ALTER TABLE ONLY public.acceptance_record
    ADD CONSTRAINT acceptance_record_pkey PRIMARY KEY (acceptance_record_id);



ALTER TABLE ONLY public.actual_effort
    ADD CONSTRAINT actual_effort_pkey PRIMARY KEY (actual_effort_id);



ALTER TABLE ONLY public.agreement_item
    ADD CONSTRAINT agreement_item_pkey PRIMARY KEY (agreement_item_id);



ALTER TABLE ONLY public.ai_analysis
    ADD CONSTRAINT ai_analysis_pkey PRIMARY KEY (ai_analysis_id);



ALTER TABLE ONLY public.analysis_run_agent
    ADD CONSTRAINT analysis_run_agent_pkey PRIMARY KEY (analysis_run_agent_id);



ALTER TABLE ONLY public.analysis_run
    ADD CONSTRAINT analysis_run_pkey PRIMARY KEY (run_id);



ALTER TABLE ONLY public.app_user
    ADD CONSTRAINT app_user_pkey PRIMARY KEY (user_id);



ALTER TABLE ONLY public.audit_event
    ADD CONSTRAINT audit_event_pkey PRIMARY KEY (audit_event_id);



ALTER TABLE ONLY public.auth_session
    ADD CONSTRAINT auth_session_pkey PRIMARY KEY (session_id);



ALTER TABLE ONLY public.baseline_document
    ADD CONSTRAINT baseline_document_pkey PRIMARY KEY (baseline_document_id);



ALTER TABLE ONLY public.baseline
    ADD CONSTRAINT baseline_pkey PRIMARY KEY (baseline_id);



ALTER TABLE ONLY public.billing_candidate
    ADD CONSTRAINT billing_candidate_pkey PRIMARY KEY (billing_candidate_id);



ALTER TABLE ONLY public.billing_condition
    ADD CONSTRAINT billing_condition_pkey PRIMARY KEY (billing_condition_id);



ALTER TABLE ONLY public.billing_evidence
    ADD CONSTRAINT billing_evidence_pkey PRIMARY KEY (billing_evidence_id);



ALTER TABLE ONLY public.billing_record
    ADD CONSTRAINT billing_record_pkey PRIMARY KEY (billing_record_id);



ALTER TABLE ONLY public.change_agreement
    ADD CONSTRAINT change_agreement_pkey PRIMARY KEY (change_agreement_id);



ALTER TABLE ONLY public.change_request
    ADD CONSTRAINT change_request_pkey PRIMARY KEY (change_request_id);



ALTER TABLE ONLY public.company_member
    ADD CONSTRAINT company_member_pkey PRIMARY KEY (company_member_id);



ALTER TABLE ONLY public.company
    ADD CONSTRAINT company_pkey PRIMARY KEY (company_id);



ALTER TABLE ONLY public.customer_response
    ADD CONSTRAINT customer_response_pkey PRIMARY KEY (customer_response_id);



ALTER TABLE ONLY public.delivery_record
    ADD CONSTRAINT delivery_record_pkey PRIMARY KEY (delivery_record_id);



ALTER TABLE ONLY public.document_chunk
    ADD CONSTRAINT document_chunk_pkey PRIMARY KEY (document_chunk_id);



ALTER TABLE ONLY public.document
    ADD CONSTRAINT document_pkey PRIMARY KEY (document_id);



ALTER TABLE ONLY public.document_version
    ADD CONSTRAINT document_version_pkey PRIMARY KEY (document_version_id);



ALTER TABLE ONLY public.estimate_line
    ADD CONSTRAINT estimate_line_pkey PRIMARY KEY (estimate_line_id);



ALTER TABLE ONLY public.execution
    ADD CONSTRAINT execution_pkey PRIMARY KEY (execution_id);



ALTER TABLE ONLY public.execution_status_history
    ADD CONSTRAINT execution_status_history_pkey PRIMARY KEY (execution_status_history_id);



ALTER TABLE ONLY public.file_object
    ADD CONSTRAINT file_object_pkey PRIMARY KEY (file_object_id);



ALTER TABLE ONLY public.internal_approval
    ADD CONSTRAINT internal_approval_pkey PRIMARY KEY (internal_approval_id);



ALTER TABLE ONLY public.invoice_draft
    ADD CONSTRAINT invoice_draft_pkey PRIMARY KEY (invoice_draft_id);



ALTER TABLE ONLY public.invoice_item
    ADD CONSTRAINT invoice_item_pkey PRIMARY KEY (invoice_item_id);



ALTER TABLE ONLY public.item_evidence
    ADD CONSTRAINT item_evidence_pkey PRIMARY KEY (item_evidence_id);



ALTER TABLE ONLY public.job_role
    ADD CONSTRAINT job_role_pkey PRIMARY KEY (job_role_id);



ALTER TABLE ONLY public.judgment_evidence
    ADD CONSTRAINT judgment_evidence_pkey PRIMARY KEY (judgment_evidence_id);



ALTER TABLE ONLY public.pm_judgment
    ADD CONSTRAINT pm_judgment_pkey PRIMARY KEY (pm_judgment_id);



ALTER TABLE ONLY public.project_member
    ADD CONSTRAINT project_member_pkey PRIMARY KEY (project_member_id);



ALTER TABLE ONLY public.project
    ADD CONSTRAINT project_pkey PRIMARY KEY (project_id);



ALTER TABLE ONLY public.proposal_version
    ADD CONSTRAINT proposal_version_pkey PRIMARY KEY (proposal_version_id);



ALTER TABLE ONLY public.question_answer
    ADD CONSTRAINT question_answer_pkey PRIMARY KEY (question_answer_id);



ALTER TABLE ONLY public.rate_card_version
    ADD CONSTRAINT rate_card_version_pkey PRIMARY KEY (rate_card_version_id);



ALTER TABLE ONLY public.request_attachment
    ADD CONSTRAINT request_attachment_pkey PRIMARY KEY (request_attachment_id);



ALTER TABLE ONLY public.request_item
    ADD CONSTRAINT request_item_pkey PRIMARY KEY (request_item_id);



ALTER TABLE ONLY public.request_note
    ADD CONSTRAINT request_note_pkey PRIMARY KEY (request_note_id);



ALTER TABLE ONLY public.request_source
    ADD CONSTRAINT request_source_pkey PRIMARY KEY (request_source_id);



ALTER TABLE ONLY public.response_evidence
    ADD CONSTRAINT response_evidence_pkey PRIMARY KEY (response_evidence_id);



ALTER TABLE ONLY public.review_version
    ADD CONSTRAINT review_version_pkey PRIMARY KEY (review_version_id);



ALTER TABLE ONLY public.role_rate
    ADD CONSTRAINT role_rate_pkey PRIMARY KEY (role_rate_id);



ALTER TABLE ONLY public.run_coordination
    ADD CONSTRAINT run_coordination_pkey PRIMARY KEY (run_id);



ALTER TABLE ONLY public.run_input
    ADD CONSTRAINT run_input_pkey PRIMARY KEY (run_input_id);



ALTER TABLE ONLY public.run_operation
    ADD CONSTRAINT run_operation_pkey PRIMARY KEY (run_operation_id);



ALTER TABLE ONLY public.run_result
    ADD CONSTRAINT run_result_pkey PRIMARY KEY (run_result_id);



ALTER TABLE ONLY public.run_review_resolution
    ADD CONSTRAINT run_review_resolution_pkey PRIMARY KEY (run_review_resolution_id);



ALTER TABLE ONLY public.agreement_item
    ADD CONSTRAINT uk_agreement_item_request UNIQUE (change_agreement_id, request_item_id);



ALTER TABLE ONLY public.agreement_item
    ADD CONSTRAINT uk_agreement_item_stable_key UNIQUE (stable_item_key);



ALTER TABLE ONLY public.billing_candidate
    ADD CONSTRAINT uk_billing_candidate_agreement_item UNIQUE (agreement_item_id);



ALTER TABLE ONLY public.billing_record
    ADD CONSTRAINT uk_billing_record_draft UNIQUE (invoice_draft_id);



ALTER TABLE ONLY public.billing_record
    ADD CONSTRAINT uk_billing_record_external_number UNIQUE (external_invoice_number);



ALTER TABLE ONLY public.change_agreement
    ADD CONSTRAINT uk_change_agreement_response UNIQUE (customer_response_id);



ALTER TABLE ONLY public.change_request
    ADD CONSTRAINT uk_change_request_project_cr_number UNIQUE (project_id, cr_number);



ALTER TABLE ONLY public.document
    ADD CONSTRAINT uk_document_project_code UNIQUE (project_id, document_code);



ALTER TABLE ONLY public.execution
    ADD CONSTRAINT uk_execution_agreement_item UNIQUE (agreement_item_id);



ALTER TABLE ONLY public.invoice_item
    ADD CONSTRAINT uk_invoice_item_candidate UNIQUE (invoice_draft_id, billing_candidate_id);



ALTER TABLE ONLY public.item_evidence
    ADD CONSTRAINT uk_item_evidence_item_chunk_analysis UNIQUE (request_item_id, document_chunk_id, ai_analysis_id);



ALTER TABLE ONLY public.judgment_evidence
    ADD CONSTRAINT uk_judgment_evidence_judgment_evidence UNIQUE (pm_judgment_id, item_evidence_id);



ALTER TABLE ONLY public.proposal_version
    ADD CONSTRAINT uk_proposal_review_version_no UNIQUE (review_version_id, proposal_version_no);



ALTER TABLE ONLY public.question_answer
    ADD CONSTRAINT uk_question_answer_active_key UNIQUE (review_version_id, active_stable_question_key);



ALTER TABLE ONLY public.request_attachment
    ADD CONSTRAINT uk_request_attachment_source_file UNIQUE (request_source_id, file_object_id);



ALTER TABLE ONLY public.request_item
    ADD CONSTRAINT uk_request_item_active_key UNIQUE (review_version_id, active_stable_item_key);



ALTER TABLE ONLY public.request_item
    ADD CONSTRAINT uk_request_item_version_key UNIQUE (review_version_id, stable_item_key);



ALTER TABLE ONLY public.response_evidence
    ADD CONSTRAINT uk_response_evidence_file UNIQUE (customer_response_id, file_object_id);



ALTER TABLE ONLY public.review_version
    ADD CONSTRAINT uk_review_version_cr_no UNIQUE (change_request_id, review_version_no);



ALTER TABLE ONLY public.auth_session
    ADD CONSTRAINT ukhj27i4aw1n1mfdld6peg9yyij UNIQUE (refresh_token_hash);



ALTER TABLE ONLY public.app_user
    ADD CONSTRAINT ukknnburxrqsghp0xwt3cy7hbxb UNIQUE (auth_subject);



ALTER TABLE ONLY public.baseline
    ADD CONSTRAINT uksxwsg6wopxcq7jd3t66mqd7wm UNIQUE (change_agreement_id);



ALTER TABLE ONLY public.analysis_run_agent
    ADD CONSTRAINT uq_analysis_run_agent UNIQUE (run_id, agent_type);



ALTER TABLE ONLY public.analysis_run
    ADD CONSTRAINT uq_analysis_run_change_request UNIQUE (change_request_id);



ALTER TABLE ONLY public.run_input
    ADD CONSTRAINT uq_run_input UNIQUE (run_id, kind, input_revision);



ALTER TABLE ONLY public.run_operation
    ADD CONSTRAINT uq_run_operation UNIQUE (run_id, operation_id);



ALTER TABLE ONLY public.run_result
    ADD CONSTRAINT uq_run_result UNIQUE (run_id, result_id);



ALTER TABLE ONLY public.run_review_resolution
    ADD CONSTRAINT uq_run_review_resolution UNIQUE (run_id, operation_id);



CREATE INDEX idx_estimate_line_item ON public.estimate_line USING btree (request_item_id);



CREATE INDEX idx_estimate_line_status ON public.estimate_line USING btree (estimate_status);



CREATE INDEX idx_internal_approval_proposal ON public.internal_approval USING btree (proposal_version_id);



CREATE INDEX idx_pm_judgment_item_judged_at ON public.pm_judgment USING btree (request_item_id, judged_at);



CREATE UNIQUE INDEX uk_internal_approval_active ON public.internal_approval USING btree (proposal_version_id) WHERE ((internal_approval_status)::text = 'APPROVED'::text);



CREATE UNIQUE INDEX ux_app_user_email_ci ON public.app_user USING btree (lower((email)::text)) WHERE (email IS NOT NULL);



ALTER TABLE ONLY public.analysis_run_agent
    ADD CONSTRAINT analysis_run_agent_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);



ALTER TABLE ONLY public.document_version
    ADD CONSTRAINT fk297ymm812w8bd8tweq2qmbdpo FOREIGN KEY (file_object_id) REFERENCES public.file_object(file_object_id);



ALTER TABLE ONLY public.rate_card_version
    ADD CONSTRAINT fk40fu53hr20d6u87dpqqmmx1ia FOREIGN KEY (project_id) REFERENCES public.project(project_id);



ALTER TABLE ONLY public.role_rate
    ADD CONSTRAINT fk44uqs8up08svhgqr0mcfe927c FOREIGN KEY (rate_card_version_id) REFERENCES public.rate_card_version(rate_card_version_id);



ALTER TABLE ONLY public.request_item
    ADD CONSTRAINT fk63op05e6a45cdyf66ciaar91n FOREIGN KEY (review_version_id) REFERENCES public.review_version(review_version_id);



ALTER TABLE ONLY public.change_agreement
    ADD CONSTRAINT fk6aouycek3b6gjr1fgekpwvnwm FOREIGN KEY (customer_response_id) REFERENCES public.customer_response(customer_response_id);



ALTER TABLE ONLY public.baseline
    ADD CONSTRAINT fk6kc0w1f0l9ub2iqynqhq0pey FOREIGN KEY (project_id) REFERENCES public.project(project_id);



ALTER TABLE ONLY public.question_answer
    ADD CONSTRAINT fk9wljpsullmks8xtwyoxjqc89j FOREIGN KEY (review_version_id) REFERENCES public.review_version(review_version_id);



ALTER TABLE ONLY public.question_answer
    ADD CONSTRAINT fk_question_answer_previous FOREIGN KEY (previous_question_answer_id) REFERENCES public.question_answer(question_answer_id);



ALTER TABLE ONLY public.acceptance_record
    ADD CONSTRAINT fkaisgkcywlk6r3tns5uc747udj FOREIGN KEY (execution_id) REFERENCES public.execution(execution_id);



ALTER TABLE ONLY public.company_member
    ADD CONSTRAINT fkap0batglc02feysgnoh0es9nb FOREIGN KEY (company_id) REFERENCES public.company(company_id);



ALTER TABLE ONLY public.actual_effort
    ADD CONSTRAINT fkbayqgdll3d6f4d83sxi84esxp FOREIGN KEY (execution_id) REFERENCES public.execution(execution_id);



ALTER TABLE ONLY public.judgment_evidence
    ADD CONSTRAINT fkclbe6qw9cuu9rpum6cxigiu8k FOREIGN KEY (pm_judgment_id) REFERENCES public.pm_judgment(pm_judgment_id);



ALTER TABLE ONLY public.company_member
    ADD CONSTRAINT fkcto317nbw51fun7nuqr6oxftr FOREIGN KEY (user_id) REFERENCES public.app_user(user_id);



ALTER TABLE ONLY public.customer_response
    ADD CONSTRAINT fkdklyxiut94ddgsslx47o4v1n7 FOREIGN KEY (delivery_record_id) REFERENCES public.delivery_record(delivery_record_id);



ALTER TABLE ONLY public.agreement_item
    ADD CONSTRAINT fkdu2ot8ks73ivwhomb1pshy23d FOREIGN KEY (change_agreement_id) REFERENCES public.change_agreement(change_agreement_id);



ALTER TABLE ONLY public.document
    ADD CONSTRAINT fkebvohyx0uckt4eb2cpiqiciba FOREIGN KEY (project_id) REFERENCES public.project(project_id);



ALTER TABLE ONLY public.judgment_evidence
    ADD CONSTRAINT fkfvtfggka7d3cgv53us4rl9chu FOREIGN KEY (item_evidence_id) REFERENCES public.item_evidence(item_evidence_id);



ALTER TABLE ONLY public.billing_evidence
    ADD CONSTRAINT fkg8d3w76c0h9npyx3nr43wsdc1 FOREIGN KEY (billing_record_id) REFERENCES public.billing_record(billing_record_id);



ALTER TABLE ONLY public.file_object
    ADD CONSTRAINT fkgafjf29wqncpfc0e7sfu7026l FOREIGN KEY (project_id) REFERENCES public.project(project_id);



ALTER TABLE ONLY public.change_request
    ADD CONSTRAINT fkgb0c5nv9s8ywueuvvfuaskphh FOREIGN KEY (review_version_id) REFERENCES public.review_version(review_version_id);



ALTER TABLE ONLY public.document_chunk
    ADD CONSTRAINT fkgbr2t468uvefkjhimxemrjdrl FOREIGN KEY (document_version_id) REFERENCES public.document_version(document_version_id);



ALTER TABLE ONLY public.project_member
    ADD CONSTRAINT fkge9s6ldtg7fngojd5xm1c5kv0 FOREIGN KEY (company_member_id) REFERENCES public.company_member(company_member_id);



ALTER TABLE ONLY public.execution_status_history
    ADD CONSTRAINT fkgown2ko7hfivm2j0ajrduq4ju FOREIGN KEY (execution_id) REFERENCES public.execution(execution_id);



ALTER TABLE ONLY public.request_note
    ADD CONSTRAINT fkhlk7gjsc0twkfdba42upfcbuh FOREIGN KEY (change_request_id) REFERENCES public.change_request(change_request_id);



ALTER TABLE ONLY public.review_version
    ADD CONSTRAINT fkj3xvgdquv1i675bb73uv7ugy1 FOREIGN KEY (change_request_id) REFERENCES public.change_request(change_request_id);



ALTER TABLE ONLY public.baseline_document
    ADD CONSTRAINT fkjikw2xfjid3dlmsobu7u7mxwb FOREIGN KEY (baseline_id) REFERENCES public.baseline(baseline_id);



ALTER TABLE ONLY public.billing_record
    ADD CONSTRAINT fkkv61q39j1e9f87510r9ge86mn FOREIGN KEY (invoice_draft_id) REFERENCES public.invoice_draft(invoice_draft_id);



ALTER TABLE ONLY public.acceptance_evidence
    ADD CONSTRAINT fkl0east9dilbgsgiu13u8otnlm FOREIGN KEY (acceptance_record_id) REFERENCES public.acceptance_record(acceptance_record_id);



ALTER TABLE ONLY public.request_item
    ADD CONSTRAINT fkldfe7l9oji7c80eydcfsmluvj FOREIGN KEY (request_source_id) REFERENCES public.request_source(request_source_id);



ALTER TABLE ONLY public.baseline_document
    ADD CONSTRAINT fklyqhwhcfo4qa4cg1t3xi73m58 FOREIGN KEY (document_version_id) REFERENCES public.document_version(document_version_id);



ALTER TABLE ONLY public.document_version
    ADD CONSTRAINT fknvpdtplqabenasvgs0q5e3db4 FOREIGN KEY (document_id) REFERENCES public.document(document_id);



ALTER TABLE ONLY public.invoice_item
    ADD CONSTRAINT fkppkc2bq9j68tlbpewiugqmlfg FOREIGN KEY (billing_candidate_id) REFERENCES public.billing_candidate(billing_candidate_id);



ALTER TABLE ONLY public.question_answer
    ADD CONSTRAINT fkq2xc3x97q97hs2je01lu9wsxy FOREIGN KEY (request_item_id) REFERENCES public.request_item(request_item_id);



ALTER TABLE ONLY public.request_source
    ADD CONSTRAINT fkqlt7a5ftb9weo7c50j120u0uf FOREIGN KEY (change_request_id) REFERENCES public.change_request(change_request_id);



ALTER TABLE ONLY public.response_evidence
    ADD CONSTRAINT fkrlwiuneoupuflbhkq7y4ik2h8 FOREIGN KEY (customer_response_id) REFERENCES public.customer_response(customer_response_id);



ALTER TABLE ONLY public.request_attachment
    ADD CONSTRAINT fksf0jivck9rq663mtqu5tah4ot FOREIGN KEY (request_source_id) REFERENCES public.request_source(request_source_id);



ALTER TABLE ONLY public.invoice_item
    ADD CONSTRAINT fksr3gue99lptfj3vdjq0y0dl1n FOREIGN KEY (invoice_draft_id) REFERENCES public.invoice_draft(invoice_draft_id);



ALTER TABLE ONLY public.role_rate
    ADD CONSTRAINT fkvambwycu3i1k4f120fsx0uuf FOREIGN KEY (job_role_id) REFERENCES public.job_role(job_role_id);



ALTER TABLE ONLY public.run_coordination
    ADD CONSTRAINT run_coordination_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);



ALTER TABLE ONLY public.run_input
    ADD CONSTRAINT run_input_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);



ALTER TABLE ONLY public.run_operation
    ADD CONSTRAINT run_operation_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);



ALTER TABLE ONLY public.run_result
    ADD CONSTRAINT run_result_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);



ALTER TABLE ONLY public.run_review_resolution
    ADD CONSTRAINT run_review_resolution_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);




