-- Weave 백엔드 스키마 baseline.
-- 이 시점까지의 테이블은 기존 수동 DDL(db/manual)과 엔티티(ddl-auto)로 만들어진 상태를 그대로 옮긴 것이다.
-- 이후 스키마 변경은 V<번호>__<설명>.sql 파일을 새로 추가한다 (이미 적용된 파일은 수정하지 않는다).
-- 생성 방법: pg_dump -U <user> -d <db> --schema-only --no-owner --no-privileges -n public
-- 주의: 테이블이 이미 있는 DB(dev RDS)에서도 V1이 실행되므로 모든 DDL을 "없으면 만들기" 형태로 쓴다.
--       (CREATE ... IF NOT EXISTS, 제약은 pg_constraint 확인 후 추가) 재실행해도 데이터는 바뀌지 않는다.
-- 아래 SET 문은 pg_dump 기본값이다 (search_path는 각 DDL이 public.으로 명시한다).

-- Dumped from database version 16.15 (Debian 16.15-1.pgdg12+2)
-- Dumped by pg_dump version 16.15 (Debian 16.15-1.pgdg12+2)

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- 스키마 생성/코멘트는 넣지 않는다 (pg_dump 기본 출력에서 제외).
-- public 스키마는 DB를 만들 때 이미 존재하고, 아래 DDL은 모두 public.을 명시한다.
-- CREATE SCHEMA는 IF NOT EXISTS여도 실행 전에 DB CREATE 권한을 검사해 42501로 실패하고,
-- COMMENT ON SCHEMA는 스키마 소유자만 실행할 수 있다. 앱 계정(weave_app)에는 두 권한이 없다.

SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: acceptance_evidence; Type: TABLE; Schema: public; Owner: -
--
-- 기존 객체(테이블·제약·인덱스)는 건너뛰고, 빠진 것만 만든다. 재실행해도 데이터는 바뀌지 않는다.
--

CREATE TABLE IF NOT EXISTS public.acceptance_evidence (
    acceptance_evidence_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    acceptance_record_id uuid NOT NULL
);

--
-- Name: acceptance_record; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.acceptance_record (
    acceptance_record_id uuid NOT NULL,
    acceptance_confirmed_at timestamp(6) with time zone,
    acceptance_note text,
    acceptance_status character varying(30) NOT NULL,
    created_by uuid NOT NULL,
    execution_id uuid NOT NULL
);

--
-- Name: actual_effort; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.actual_effort (
    actual_effort_id uuid NOT NULL,
    actual_internal_rate numeric(18,2),
    actual_md numeric(10,2) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    effort_note text,
    job_role_id uuid NOT NULL,
    execution_id uuid NOT NULL
);

--
-- Name: agreement_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.agreement_item (
    agreement_item_id uuid NOT NULL,
    agreed_amount numeric(18,2) NOT NULL,
    agreed_scope text,
    charge_type character varying(30) NOT NULL,
    request_item_id uuid NOT NULL,
    change_agreement_id uuid NOT NULL,
    stable_item_key uuid NOT NULL
);

--
-- Name: ai_analysis; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.ai_analysis (
    ai_analysis_id uuid NOT NULL,
    analysis_created_at timestamp(6) with time zone NOT NULL,
    analysis_status character varying(30) NOT NULL,
    analysis_type character varying(30) NOT NULL,
    completed_at timestamp(6) with time zone,
    error_code character varying(100),
    input_hash character varying(64),
    model_id character varying(255),
    prompt_version character varying(100),
    requested_by uuid,
    result jsonb,
    retry_count integer NOT NULL,
    retryable boolean,
    review_version_id uuid NOT NULL,
    input_snapshot jsonb
);

--
-- Name: analysis_run; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.analysis_run (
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

--
-- Name: analysis_run_agent; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.analysis_run_agent (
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

--
-- Name: app_user; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.app_user (
    user_id uuid NOT NULL,
    auth_subject character varying(255) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    email character varying(320),
    user_name character varying(100),
    password_hash character varying(100)
);

--
-- Name: audit_event; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.audit_event (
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

--
-- Name: auth_session; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.auth_session (
    session_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    expires_at timestamp(6) with time zone NOT NULL,
    refresh_token_hash character varying(64) NOT NULL,
    revoked_at timestamp(6) with time zone,
    user_email character varying(320),
    user_id uuid NOT NULL,
    version bigint NOT NULL
);

--
-- Name: baseline; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.baseline (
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

--
-- Name: baseline_document; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.baseline_document (
    baseline_document_id uuid NOT NULL,
    baseline_id uuid NOT NULL,
    document_version_id uuid NOT NULL,
    judgment_role character varying(30) DEFAULT 'BASELINE'::character varying NOT NULL,
    CONSTRAINT baseline_document_judgment_role_check CHECK (((judgment_role)::text = ANY ((ARRAY['BASELINE'::character varying, 'REFERENCE'::character varying])::text[])))
);

--
-- Name: billing_candidate; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.billing_candidate (
    billing_candidate_id uuid NOT NULL,
    agreement_item_id uuid NOT NULL,
    billing_ratio numeric(5,2) NOT NULL,
    checked_at timestamp(6) with time zone,
    eligibility_status character varying(30) NOT NULL,
    project_id uuid NOT NULL
);

--
-- Name: billing_condition; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.billing_condition (
    billing_condition_id uuid NOT NULL,
    change_agreement_id uuid NOT NULL,
    checked_at timestamp(6) with time zone,
    company_member_id uuid,
    condition_status character varying(30) NOT NULL,
    condition_text text NOT NULL,
    file_object_id uuid
);

--
-- Name: billing_evidence; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.billing_evidence (
    billing_evidence_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    billing_record_id uuid NOT NULL
);

--
-- Name: billing_record; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.billing_record (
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

--
-- Name: change_agreement; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.change_agreement (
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

--
-- Name: change_request; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.change_request (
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

--
-- Name: company; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.company (
    company_id uuid NOT NULL,
    company_name character varying(255) NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    usage_purpose character varying(50)
);

--
-- Name: company_member; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.company_member (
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

--
-- Name: customer_response; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.customer_response (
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

--
-- Name: delivery_record; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.delivery_record (
    delivery_record_id uuid NOT NULL,
    created_by uuid NOT NULL,
    delivery_channel character varying(30) NOT NULL,
    delivery_note text,
    delivery_recipient character varying(500) NOT NULL,
    internal_approval_id uuid NOT NULL,
    sent_at timestamp(6) with time zone NOT NULL
);

--
-- Name: document; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.document (
    document_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    document_title character varying(500) NOT NULL,
    document_type character varying(30) NOT NULL,
    project_id uuid NOT NULL,
    document_code character varying(30)
);

--
-- Name: document_chunk; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.document_chunk (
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

--
-- Name: document_version; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.document_version (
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

--
-- Name: estimate_line; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.estimate_line (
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

--
-- Name: execution; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.execution (
    execution_id uuid NOT NULL,
    actual_schedule_impact numeric(10,2),
    agreement_item_id uuid NOT NULL,
    authorized_at timestamp(6) with time zone NOT NULL,
    company_member_id uuid NOT NULL,
    completed_date date,
    execution_status character varying(30) NOT NULL
);

--
-- Name: execution_status_history; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.execution_status_history (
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

--
-- Name: file_object; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.file_object (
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

--
-- Name: internal_approval; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.internal_approval (
    internal_approval_id uuid NOT NULL,
    approval_decided_at timestamp(6) with time zone,
    approval_reason text,
    approved_content_hash character varying(64),
    company_member_id uuid NOT NULL,
    internal_approval_status character varying(30) NOT NULL,
    proposal_version_id uuid NOT NULL,
    requested_at timestamp(6) with time zone NOT NULL,
    requester_member_id uuid NOT NULL
);

--
-- Name: invoice_draft; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.invoice_draft (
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

--
-- Name: invoice_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.invoice_item (
    invoice_item_id uuid NOT NULL,
    billed_amount numeric(18,2) NOT NULL,
    billing_candidate_id uuid NOT NULL,
    invoice_draft_id uuid NOT NULL
);

--
-- Name: item_evidence; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.item_evidence (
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

--
-- Name: job_role; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.job_role (
    job_role_id uuid NOT NULL,
    company_id uuid NOT NULL,
    job_role_code character varying(50) NOT NULL,
    job_role_name character varying(100) NOT NULL
);

--
-- Name: judgment_evidence; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.judgment_evidence (
    judgment_evidence_id uuid NOT NULL,
    item_evidence_id uuid NOT NULL,
    pm_judgment_id uuid NOT NULL
);

--
-- Name: pm_judgment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.pm_judgment (
    pm_judgment_id uuid NOT NULL,
    company_member_id uuid NOT NULL,
    judged_at timestamp(6) with time zone NOT NULL,
    judgment_reason text,
    request_item_id uuid NOT NULL,
    scope_status character varying(30) NOT NULL
);

--
-- Name: project; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.project (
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

--
-- Name: project_member; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.project_member (
    project_member_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    project_id uuid NOT NULL,
    project_role character varying(30) NOT NULL,
    removed_at timestamp(6) with time zone,
    removed_by uuid,
    company_member_id uuid NOT NULL
);

--
-- Name: proposal_version; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.proposal_version (
    proposal_version_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    frozen_at timestamp(6) with time zone,
    proposal_content_hash character varying(64),
    proposal_currency character varying(3) NOT NULL,
    proposal_text text NOT NULL,
    proposal_version_no integer NOT NULL,
    proposed_amount numeric(18,2) NOT NULL,
    review_version_id uuid NOT NULL
);

--
-- Name: question_answer; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.question_answer (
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

--
-- Name: rate_card_version; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.rate_card_version (
    rate_card_version_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    hours_per_md numeric(10,2) NOT NULL,
    rate_card_version_no integer NOT NULL,
    rate_currency character varying(3) NOT NULL,
    rate_effective_date date NOT NULL,
    project_id uuid NOT NULL
);

--
-- Name: request_attachment; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.request_attachment (
    request_attachment_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    request_source_id uuid NOT NULL
);

--
-- Name: request_item; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.request_item (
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

--
-- Name: request_note; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.request_note (
    request_note_id uuid NOT NULL,
    body text NOT NULL,
    company_member_id uuid NOT NULL,
    note_created_at timestamp(6) with time zone NOT NULL,
    change_request_id uuid NOT NULL
);

--
-- Name: request_source; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.request_source (
    request_source_id uuid NOT NULL,
    created_at timestamp(6) with time zone NOT NULL,
    created_by uuid NOT NULL,
    received_at timestamp(6) with time zone NOT NULL,
    request_channel character varying(30) NOT NULL,
    request_original_text text NOT NULL,
    request_recipient character varying(500),
    requester character varying(500),
    source_content_hash character varying(64) NOT NULL,
    change_request_id uuid NOT NULL
);

--
-- Name: response_evidence; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.response_evidence (
    response_evidence_id uuid NOT NULL,
    file_object_id uuid NOT NULL,
    customer_response_id uuid NOT NULL
);

--
-- Name: review_version; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.review_version (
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
    review_content_hash character varying(64),
    review_status character varying(30) NOT NULL,
    review_version_no integer NOT NULL,
    schedule_assumptions text,
    schedule_status character varying(30) NOT NULL,
    change_request_id uuid NOT NULL,
    item_revision bigint NOT NULL,
    question_revision bigint NOT NULL
);

--
-- Name: role_rate; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.role_rate (
    role_rate_id uuid NOT NULL,
    internal_rate numeric(18,2) NOT NULL,
    selling_rate numeric(18,2) NOT NULL,
    job_role_id uuid NOT NULL,
    rate_card_version_id uuid NOT NULL
);

--
-- Name: run_coordination; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.run_coordination (
    run_id uuid NOT NULL,
    coordination_state jsonb NOT NULL,
    execution_leases jsonb DEFAULT '{}'::jsonb NOT NULL,
    review_bundle jsonb,
    updated_at timestamp with time zone NOT NULL
);

--
-- Name: run_input; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.run_input (
    run_input_id uuid NOT NULL,
    run_id uuid NOT NULL,
    kind character varying(20) NOT NULL,
    input_revision integer NOT NULL,
    payload text NOT NULL,
    submitted_by uuid NOT NULL,
    operation_id character varying(255),
    created_at timestamp with time zone NOT NULL
);

--
-- Name: run_operation; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.run_operation (
    run_operation_id uuid NOT NULL,
    run_id uuid NOT NULL,
    operation_id character varying(255) NOT NULL,
    request_type character varying(30) NOT NULL,
    request_digest character varying(64) NOT NULL,
    receipt jsonb NOT NULL,
    created_at timestamp with time zone NOT NULL
);

--
-- Name: run_result; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.run_result (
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

--
-- Name: run_review_resolution; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE IF NOT EXISTS public.run_review_resolution (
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

--
-- Name: acceptance_evidence acceptance_evidence_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'acceptance_evidence_pkey' AND conrelid = 'public.acceptance_evidence'::regclass) THEN
        ALTER TABLE public.acceptance_evidence ADD CONSTRAINT acceptance_evidence_pkey PRIMARY KEY (acceptance_evidence_id);
    END IF;
END $$;

--
-- Name: acceptance_record acceptance_record_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'acceptance_record_pkey' AND conrelid = 'public.acceptance_record'::regclass) THEN
        ALTER TABLE public.acceptance_record ADD CONSTRAINT acceptance_record_pkey PRIMARY KEY (acceptance_record_id);
    END IF;
END $$;

--
-- Name: actual_effort actual_effort_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'actual_effort_pkey' AND conrelid = 'public.actual_effort'::regclass) THEN
        ALTER TABLE public.actual_effort ADD CONSTRAINT actual_effort_pkey PRIMARY KEY (actual_effort_id);
    END IF;
END $$;

--
-- Name: agreement_item agreement_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'agreement_item_pkey' AND conrelid = 'public.agreement_item'::regclass) THEN
        ALTER TABLE public.agreement_item ADD CONSTRAINT agreement_item_pkey PRIMARY KEY (agreement_item_id);
    END IF;
END $$;

--
-- Name: ai_analysis ai_analysis_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ai_analysis_pkey' AND conrelid = 'public.ai_analysis'::regclass) THEN
        ALTER TABLE public.ai_analysis ADD CONSTRAINT ai_analysis_pkey PRIMARY KEY (ai_analysis_id);
    END IF;
END $$;

--
-- Name: analysis_run_agent analysis_run_agent_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'analysis_run_agent_pkey' AND conrelid = 'public.analysis_run_agent'::regclass) THEN
        ALTER TABLE public.analysis_run_agent ADD CONSTRAINT analysis_run_agent_pkey PRIMARY KEY (analysis_run_agent_id);
    END IF;
END $$;

--
-- Name: analysis_run analysis_run_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'analysis_run_pkey' AND conrelid = 'public.analysis_run'::regclass) THEN
        ALTER TABLE public.analysis_run ADD CONSTRAINT analysis_run_pkey PRIMARY KEY (run_id);
    END IF;
END $$;

--
-- Name: app_user app_user_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'app_user_pkey' AND conrelid = 'public.app_user'::regclass) THEN
        ALTER TABLE public.app_user ADD CONSTRAINT app_user_pkey PRIMARY KEY (user_id);
    END IF;
END $$;

--
-- Name: audit_event audit_event_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'audit_event_pkey' AND conrelid = 'public.audit_event'::regclass) THEN
        ALTER TABLE public.audit_event ADD CONSTRAINT audit_event_pkey PRIMARY KEY (audit_event_id);
    END IF;
END $$;

--
-- Name: auth_session auth_session_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'auth_session_pkey' AND conrelid = 'public.auth_session'::regclass) THEN
        ALTER TABLE public.auth_session ADD CONSTRAINT auth_session_pkey PRIMARY KEY (session_id);
    END IF;
END $$;

--
-- Name: baseline_document baseline_document_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'baseline_document_pkey' AND conrelid = 'public.baseline_document'::regclass) THEN
        ALTER TABLE public.baseline_document ADD CONSTRAINT baseline_document_pkey PRIMARY KEY (baseline_document_id);
    END IF;
END $$;

--
-- Name: baseline baseline_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'baseline_pkey' AND conrelid = 'public.baseline'::regclass) THEN
        ALTER TABLE public.baseline ADD CONSTRAINT baseline_pkey PRIMARY KEY (baseline_id);
    END IF;
END $$;

--
-- Name: billing_candidate billing_candidate_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'billing_candidate_pkey' AND conrelid = 'public.billing_candidate'::regclass) THEN
        ALTER TABLE public.billing_candidate ADD CONSTRAINT billing_candidate_pkey PRIMARY KEY (billing_candidate_id);
    END IF;
END $$;

--
-- Name: billing_condition billing_condition_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'billing_condition_pkey' AND conrelid = 'public.billing_condition'::regclass) THEN
        ALTER TABLE public.billing_condition ADD CONSTRAINT billing_condition_pkey PRIMARY KEY (billing_condition_id);
    END IF;
END $$;

--
-- Name: billing_evidence billing_evidence_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'billing_evidence_pkey' AND conrelid = 'public.billing_evidence'::regclass) THEN
        ALTER TABLE public.billing_evidence ADD CONSTRAINT billing_evidence_pkey PRIMARY KEY (billing_evidence_id);
    END IF;
END $$;

--
-- Name: billing_record billing_record_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'billing_record_pkey' AND conrelid = 'public.billing_record'::regclass) THEN
        ALTER TABLE public.billing_record ADD CONSTRAINT billing_record_pkey PRIMARY KEY (billing_record_id);
    END IF;
END $$;

--
-- Name: change_agreement change_agreement_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'change_agreement_pkey' AND conrelid = 'public.change_agreement'::regclass) THEN
        ALTER TABLE public.change_agreement ADD CONSTRAINT change_agreement_pkey PRIMARY KEY (change_agreement_id);
    END IF;
END $$;

--
-- Name: change_request change_request_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'change_request_pkey' AND conrelid = 'public.change_request'::regclass) THEN
        ALTER TABLE public.change_request ADD CONSTRAINT change_request_pkey PRIMARY KEY (change_request_id);
    END IF;
END $$;

--
-- Name: company_member company_member_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'company_member_pkey' AND conrelid = 'public.company_member'::regclass) THEN
        ALTER TABLE public.company_member ADD CONSTRAINT company_member_pkey PRIMARY KEY (company_member_id);
    END IF;
END $$;

--
-- Name: company company_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'company_pkey' AND conrelid = 'public.company'::regclass) THEN
        ALTER TABLE public.company ADD CONSTRAINT company_pkey PRIMARY KEY (company_id);
    END IF;
END $$;

--
-- Name: customer_response customer_response_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'customer_response_pkey' AND conrelid = 'public.customer_response'::regclass) THEN
        ALTER TABLE public.customer_response ADD CONSTRAINT customer_response_pkey PRIMARY KEY (customer_response_id);
    END IF;
END $$;

--
-- Name: delivery_record delivery_record_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'delivery_record_pkey' AND conrelid = 'public.delivery_record'::regclass) THEN
        ALTER TABLE public.delivery_record ADD CONSTRAINT delivery_record_pkey PRIMARY KEY (delivery_record_id);
    END IF;
END $$;

--
-- Name: document_chunk document_chunk_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'document_chunk_pkey' AND conrelid = 'public.document_chunk'::regclass) THEN
        ALTER TABLE public.document_chunk ADD CONSTRAINT document_chunk_pkey PRIMARY KEY (document_chunk_id);
    END IF;
END $$;

--
-- Name: document document_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'document_pkey' AND conrelid = 'public.document'::regclass) THEN
        ALTER TABLE public.document ADD CONSTRAINT document_pkey PRIMARY KEY (document_id);
    END IF;
END $$;

--
-- Name: document_version document_version_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'document_version_pkey' AND conrelid = 'public.document_version'::regclass) THEN
        ALTER TABLE public.document_version ADD CONSTRAINT document_version_pkey PRIMARY KEY (document_version_id);
    END IF;
END $$;

--
-- Name: estimate_line estimate_line_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'estimate_line_pkey' AND conrelid = 'public.estimate_line'::regclass) THEN
        ALTER TABLE public.estimate_line ADD CONSTRAINT estimate_line_pkey PRIMARY KEY (estimate_line_id);
    END IF;
END $$;

--
-- Name: execution execution_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'execution_pkey' AND conrelid = 'public.execution'::regclass) THEN
        ALTER TABLE public.execution ADD CONSTRAINT execution_pkey PRIMARY KEY (execution_id);
    END IF;
END $$;

--
-- Name: execution_status_history execution_status_history_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'execution_status_history_pkey' AND conrelid = 'public.execution_status_history'::regclass) THEN
        ALTER TABLE public.execution_status_history ADD CONSTRAINT execution_status_history_pkey PRIMARY KEY (execution_status_history_id);
    END IF;
END $$;

--
-- Name: file_object file_object_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'file_object_pkey' AND conrelid = 'public.file_object'::regclass) THEN
        ALTER TABLE public.file_object ADD CONSTRAINT file_object_pkey PRIMARY KEY (file_object_id);
    END IF;
END $$;

--
-- Name: internal_approval internal_approval_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'internal_approval_pkey' AND conrelid = 'public.internal_approval'::regclass) THEN
        ALTER TABLE public.internal_approval ADD CONSTRAINT internal_approval_pkey PRIMARY KEY (internal_approval_id);
    END IF;
END $$;

--
-- Name: invoice_draft invoice_draft_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'invoice_draft_pkey' AND conrelid = 'public.invoice_draft'::regclass) THEN
        ALTER TABLE public.invoice_draft ADD CONSTRAINT invoice_draft_pkey PRIMARY KEY (invoice_draft_id);
    END IF;
END $$;

--
-- Name: invoice_item invoice_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'invoice_item_pkey' AND conrelid = 'public.invoice_item'::regclass) THEN
        ALTER TABLE public.invoice_item ADD CONSTRAINT invoice_item_pkey PRIMARY KEY (invoice_item_id);
    END IF;
END $$;

--
-- Name: item_evidence item_evidence_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'item_evidence_pkey' AND conrelid = 'public.item_evidence'::regclass) THEN
        ALTER TABLE public.item_evidence ADD CONSTRAINT item_evidence_pkey PRIMARY KEY (item_evidence_id);
    END IF;
END $$;

--
-- Name: job_role job_role_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'job_role_pkey' AND conrelid = 'public.job_role'::regclass) THEN
        ALTER TABLE public.job_role ADD CONSTRAINT job_role_pkey PRIMARY KEY (job_role_id);
    END IF;
END $$;

--
-- Name: judgment_evidence judgment_evidence_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'judgment_evidence_pkey' AND conrelid = 'public.judgment_evidence'::regclass) THEN
        ALTER TABLE public.judgment_evidence ADD CONSTRAINT judgment_evidence_pkey PRIMARY KEY (judgment_evidence_id);
    END IF;
END $$;

--
-- Name: pm_judgment pm_judgment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'pm_judgment_pkey' AND conrelid = 'public.pm_judgment'::regclass) THEN
        ALTER TABLE public.pm_judgment ADD CONSTRAINT pm_judgment_pkey PRIMARY KEY (pm_judgment_id);
    END IF;
END $$;

--
-- Name: project_member project_member_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'project_member_pkey' AND conrelid = 'public.project_member'::regclass) THEN
        ALTER TABLE public.project_member ADD CONSTRAINT project_member_pkey PRIMARY KEY (project_member_id);
    END IF;
END $$;

--
-- Name: project project_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'project_pkey' AND conrelid = 'public.project'::regclass) THEN
        ALTER TABLE public.project ADD CONSTRAINT project_pkey PRIMARY KEY (project_id);
    END IF;
END $$;

--
-- Name: proposal_version proposal_version_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'proposal_version_pkey' AND conrelid = 'public.proposal_version'::regclass) THEN
        ALTER TABLE public.proposal_version ADD CONSTRAINT proposal_version_pkey PRIMARY KEY (proposal_version_id);
    END IF;
END $$;

--
-- Name: question_answer question_answer_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'question_answer_pkey' AND conrelid = 'public.question_answer'::regclass) THEN
        ALTER TABLE public.question_answer ADD CONSTRAINT question_answer_pkey PRIMARY KEY (question_answer_id);
    END IF;
END $$;

--
-- Name: rate_card_version rate_card_version_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'rate_card_version_pkey' AND conrelid = 'public.rate_card_version'::regclass) THEN
        ALTER TABLE public.rate_card_version ADD CONSTRAINT rate_card_version_pkey PRIMARY KEY (rate_card_version_id);
    END IF;
END $$;

--
-- Name: request_attachment request_attachment_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'request_attachment_pkey' AND conrelid = 'public.request_attachment'::regclass) THEN
        ALTER TABLE public.request_attachment ADD CONSTRAINT request_attachment_pkey PRIMARY KEY (request_attachment_id);
    END IF;
END $$;

--
-- Name: request_item request_item_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'request_item_pkey' AND conrelid = 'public.request_item'::regclass) THEN
        ALTER TABLE public.request_item ADD CONSTRAINT request_item_pkey PRIMARY KEY (request_item_id);
    END IF;
END $$;

--
-- Name: request_note request_note_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'request_note_pkey' AND conrelid = 'public.request_note'::regclass) THEN
        ALTER TABLE public.request_note ADD CONSTRAINT request_note_pkey PRIMARY KEY (request_note_id);
    END IF;
END $$;

--
-- Name: request_source request_source_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'request_source_pkey' AND conrelid = 'public.request_source'::regclass) THEN
        ALTER TABLE public.request_source ADD CONSTRAINT request_source_pkey PRIMARY KEY (request_source_id);
    END IF;
END $$;

--
-- Name: response_evidence response_evidence_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'response_evidence_pkey' AND conrelid = 'public.response_evidence'::regclass) THEN
        ALTER TABLE public.response_evidence ADD CONSTRAINT response_evidence_pkey PRIMARY KEY (response_evidence_id);
    END IF;
END $$;

--
-- Name: review_version review_version_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'review_version_pkey' AND conrelid = 'public.review_version'::regclass) THEN
        ALTER TABLE public.review_version ADD CONSTRAINT review_version_pkey PRIMARY KEY (review_version_id);
    END IF;
END $$;

--
-- Name: role_rate role_rate_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'role_rate_pkey' AND conrelid = 'public.role_rate'::regclass) THEN
        ALTER TABLE public.role_rate ADD CONSTRAINT role_rate_pkey PRIMARY KEY (role_rate_id);
    END IF;
END $$;

--
-- Name: run_coordination run_coordination_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_coordination_pkey' AND conrelid = 'public.run_coordination'::regclass) THEN
        ALTER TABLE public.run_coordination ADD CONSTRAINT run_coordination_pkey PRIMARY KEY (run_id);
    END IF;
END $$;

--
-- Name: run_input run_input_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_input_pkey' AND conrelid = 'public.run_input'::regclass) THEN
        ALTER TABLE public.run_input ADD CONSTRAINT run_input_pkey PRIMARY KEY (run_input_id);
    END IF;
END $$;

--
-- Name: run_operation run_operation_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_operation_pkey' AND conrelid = 'public.run_operation'::regclass) THEN
        ALTER TABLE public.run_operation ADD CONSTRAINT run_operation_pkey PRIMARY KEY (run_operation_id);
    END IF;
END $$;

--
-- Name: run_result run_result_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_result_pkey' AND conrelid = 'public.run_result'::regclass) THEN
        ALTER TABLE public.run_result ADD CONSTRAINT run_result_pkey PRIMARY KEY (run_result_id);
    END IF;
END $$;

--
-- Name: run_review_resolution run_review_resolution_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_review_resolution_pkey' AND conrelid = 'public.run_review_resolution'::regclass) THEN
        ALTER TABLE public.run_review_resolution ADD CONSTRAINT run_review_resolution_pkey PRIMARY KEY (run_review_resolution_id);
    END IF;
END $$;

--
-- Name: agreement_item uk_agreement_item_request; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_agreement_item_request' AND conrelid = 'public.agreement_item'::regclass) THEN
        ALTER TABLE public.agreement_item ADD CONSTRAINT uk_agreement_item_request UNIQUE (change_agreement_id, request_item_id);
    END IF;
END $$;

--
-- Name: agreement_item uk_agreement_item_stable_key; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_agreement_item_stable_key' AND conrelid = 'public.agreement_item'::regclass) THEN
        ALTER TABLE public.agreement_item ADD CONSTRAINT uk_agreement_item_stable_key UNIQUE (stable_item_key);
    END IF;
END $$;

--
-- Name: billing_candidate uk_billing_candidate_agreement_item; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_billing_candidate_agreement_item' AND conrelid = 'public.billing_candidate'::regclass) THEN
        ALTER TABLE public.billing_candidate ADD CONSTRAINT uk_billing_candidate_agreement_item UNIQUE (agreement_item_id);
    END IF;
END $$;

--
-- Name: billing_record uk_billing_record_draft; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_billing_record_draft' AND conrelid = 'public.billing_record'::regclass) THEN
        ALTER TABLE public.billing_record ADD CONSTRAINT uk_billing_record_draft UNIQUE (invoice_draft_id);
    END IF;
END $$;

--
-- Name: billing_record uk_billing_record_external_number; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_billing_record_external_number' AND conrelid = 'public.billing_record'::regclass) THEN
        ALTER TABLE public.billing_record ADD CONSTRAINT uk_billing_record_external_number UNIQUE (external_invoice_number);
    END IF;
END $$;

--
-- Name: change_agreement uk_change_agreement_response; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_change_agreement_response' AND conrelid = 'public.change_agreement'::regclass) THEN
        ALTER TABLE public.change_agreement ADD CONSTRAINT uk_change_agreement_response UNIQUE (customer_response_id);
    END IF;
END $$;

--
-- Name: change_request uk_change_request_project_cr_number; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_change_request_project_cr_number' AND conrelid = 'public.change_request'::regclass) THEN
        ALTER TABLE public.change_request ADD CONSTRAINT uk_change_request_project_cr_number UNIQUE (project_id, cr_number);
    END IF;
END $$;

--
-- Name: document uk_document_project_code; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_document_project_code' AND conrelid = 'public.document'::regclass) THEN
        ALTER TABLE public.document ADD CONSTRAINT uk_document_project_code UNIQUE (project_id, document_code);
    END IF;
END $$;

--
-- Name: execution uk_execution_agreement_item; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_execution_agreement_item' AND conrelid = 'public.execution'::regclass) THEN
        ALTER TABLE public.execution ADD CONSTRAINT uk_execution_agreement_item UNIQUE (agreement_item_id);
    END IF;
END $$;

--
-- Name: invoice_item uk_invoice_item_candidate; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_invoice_item_candidate' AND conrelid = 'public.invoice_item'::regclass) THEN
        ALTER TABLE public.invoice_item ADD CONSTRAINT uk_invoice_item_candidate UNIQUE (invoice_draft_id, billing_candidate_id);
    END IF;
END $$;

--
-- Name: item_evidence uk_item_evidence_item_chunk_analysis; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_item_evidence_item_chunk_analysis' AND conrelid = 'public.item_evidence'::regclass) THEN
        ALTER TABLE public.item_evidence ADD CONSTRAINT uk_item_evidence_item_chunk_analysis UNIQUE (request_item_id, document_chunk_id, ai_analysis_id);
    END IF;
END $$;

--
-- Name: judgment_evidence uk_judgment_evidence_judgment_evidence; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_judgment_evidence_judgment_evidence' AND conrelid = 'public.judgment_evidence'::regclass) THEN
        ALTER TABLE public.judgment_evidence ADD CONSTRAINT uk_judgment_evidence_judgment_evidence UNIQUE (pm_judgment_id, item_evidence_id);
    END IF;
END $$;

--
-- Name: proposal_version uk_proposal_review_version_no; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_proposal_review_version_no' AND conrelid = 'public.proposal_version'::regclass) THEN
        ALTER TABLE public.proposal_version ADD CONSTRAINT uk_proposal_review_version_no UNIQUE (review_version_id, proposal_version_no);
    END IF;
END $$;

--
-- Name: question_answer uk_question_answer_active_key; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_question_answer_active_key' AND conrelid = 'public.question_answer'::regclass) THEN
        ALTER TABLE public.question_answer ADD CONSTRAINT uk_question_answer_active_key UNIQUE (review_version_id, active_stable_question_key);
    END IF;
END $$;

--
-- Name: request_attachment uk_request_attachment_source_file; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_request_attachment_source_file' AND conrelid = 'public.request_attachment'::regclass) THEN
        ALTER TABLE public.request_attachment ADD CONSTRAINT uk_request_attachment_source_file UNIQUE (request_source_id, file_object_id);
    END IF;
END $$;

--
-- Name: request_item uk_request_item_active_key; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_request_item_active_key' AND conrelid = 'public.request_item'::regclass) THEN
        ALTER TABLE public.request_item ADD CONSTRAINT uk_request_item_active_key UNIQUE (review_version_id, active_stable_item_key);
    END IF;
END $$;

--
-- Name: request_item uk_request_item_version_key; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_request_item_version_key' AND conrelid = 'public.request_item'::regclass) THEN
        ALTER TABLE public.request_item ADD CONSTRAINT uk_request_item_version_key UNIQUE (review_version_id, stable_item_key);
    END IF;
END $$;

--
-- Name: response_evidence uk_response_evidence_file; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_response_evidence_file' AND conrelid = 'public.response_evidence'::regclass) THEN
        ALTER TABLE public.response_evidence ADD CONSTRAINT uk_response_evidence_file UNIQUE (customer_response_id, file_object_id);
    END IF;
END $$;

--
-- Name: review_version uk_review_version_cr_no; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uk_review_version_cr_no' AND conrelid = 'public.review_version'::regclass) THEN
        ALTER TABLE public.review_version ADD CONSTRAINT uk_review_version_cr_no UNIQUE (change_request_id, review_version_no);
    END IF;
END $$;

--
-- Name: auth_session ukhj27i4aw1n1mfdld6peg9yyij; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ukhj27i4aw1n1mfdld6peg9yyij' AND conrelid = 'public.auth_session'::regclass) THEN
        ALTER TABLE public.auth_session ADD CONSTRAINT ukhj27i4aw1n1mfdld6peg9yyij UNIQUE (refresh_token_hash);
    END IF;
END $$;

--
-- Name: app_user ukknnburxrqsghp0xwt3cy7hbxb; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'ukknnburxrqsghp0xwt3cy7hbxb' AND conrelid = 'public.app_user'::regclass) THEN
        ALTER TABLE public.app_user ADD CONSTRAINT ukknnburxrqsghp0xwt3cy7hbxb UNIQUE (auth_subject);
    END IF;
END $$;

--
-- Name: baseline uksxwsg6wopxcq7jd3t66mqd7wm; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uksxwsg6wopxcq7jd3t66mqd7wm' AND conrelid = 'public.baseline'::regclass) THEN
        ALTER TABLE public.baseline ADD CONSTRAINT uksxwsg6wopxcq7jd3t66mqd7wm UNIQUE (change_agreement_id);
    END IF;
END $$;

--
-- Name: analysis_run_agent uq_analysis_run_agent; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uq_analysis_run_agent' AND conrelid = 'public.analysis_run_agent'::regclass) THEN
        ALTER TABLE public.analysis_run_agent ADD CONSTRAINT uq_analysis_run_agent UNIQUE (run_id, agent_type);
    END IF;
END $$;

--
-- Name: analysis_run uq_analysis_run_change_request; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uq_analysis_run_change_request' AND conrelid = 'public.analysis_run'::regclass) THEN
        ALTER TABLE public.analysis_run ADD CONSTRAINT uq_analysis_run_change_request UNIQUE (change_request_id);
    END IF;
END $$;

--
-- Name: run_input uq_run_input; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uq_run_input' AND conrelid = 'public.run_input'::regclass) THEN
        ALTER TABLE public.run_input ADD CONSTRAINT uq_run_input UNIQUE (run_id, kind, input_revision);
    END IF;
END $$;

--
-- Name: run_operation uq_run_operation; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uq_run_operation' AND conrelid = 'public.run_operation'::regclass) THEN
        ALTER TABLE public.run_operation ADD CONSTRAINT uq_run_operation UNIQUE (run_id, operation_id);
    END IF;
END $$;

--
-- Name: run_result uq_run_result; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uq_run_result' AND conrelid = 'public.run_result'::regclass) THEN
        ALTER TABLE public.run_result ADD CONSTRAINT uq_run_result UNIQUE (run_id, result_id);
    END IF;
END $$;

--
-- Name: run_review_resolution uq_run_review_resolution; Type: CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'uq_run_review_resolution' AND conrelid = 'public.run_review_resolution'::regclass) THEN
        ALTER TABLE public.run_review_resolution ADD CONSTRAINT uq_run_review_resolution UNIQUE (run_id, operation_id);
    END IF;
END $$;

--
-- Name: idx_estimate_line_item; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX IF NOT EXISTS idx_estimate_line_item ON public.estimate_line USING btree (request_item_id);

--
-- Name: idx_estimate_line_status; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX IF NOT EXISTS idx_estimate_line_status ON public.estimate_line USING btree (estimate_status);

--
-- Name: idx_internal_approval_proposal; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX IF NOT EXISTS idx_internal_approval_proposal ON public.internal_approval USING btree (proposal_version_id);

--
-- Name: idx_pm_judgment_item_judged_at; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX IF NOT EXISTS idx_pm_judgment_item_judged_at ON public.pm_judgment USING btree (request_item_id, judged_at);

--
-- Name: uk_internal_approval_active; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX IF NOT EXISTS uk_internal_approval_active ON public.internal_approval USING btree (proposal_version_id) WHERE ((internal_approval_status)::text = 'APPROVED'::text);

--
-- Name: ux_app_user_email_ci; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX IF NOT EXISTS ux_app_user_email_ci ON public.app_user USING btree (lower((email)::text)) WHERE (email IS NOT NULL);

--
-- Name: analysis_run_agent analysis_run_agent_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'analysis_run_agent_run_id_fkey' AND conrelid = 'public.analysis_run_agent'::regclass) THEN
        ALTER TABLE public.analysis_run_agent ADD CONSTRAINT analysis_run_agent_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);
    END IF;
END $$;

--
-- Name: document_version fk297ymm812w8bd8tweq2qmbdpo; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fk297ymm812w8bd8tweq2qmbdpo' AND conrelid = 'public.document_version'::regclass) THEN
        ALTER TABLE public.document_version ADD CONSTRAINT fk297ymm812w8bd8tweq2qmbdpo FOREIGN KEY (file_object_id) REFERENCES public.file_object(file_object_id);
    END IF;
END $$;

--
-- Name: rate_card_version fk40fu53hr20d6u87dpqqmmx1ia; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fk40fu53hr20d6u87dpqqmmx1ia' AND conrelid = 'public.rate_card_version'::regclass) THEN
        ALTER TABLE public.rate_card_version ADD CONSTRAINT fk40fu53hr20d6u87dpqqmmx1ia FOREIGN KEY (project_id) REFERENCES public.project(project_id);
    END IF;
END $$;

--
-- Name: role_rate fk44uqs8up08svhgqr0mcfe927c; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fk44uqs8up08svhgqr0mcfe927c' AND conrelid = 'public.role_rate'::regclass) THEN
        ALTER TABLE public.role_rate ADD CONSTRAINT fk44uqs8up08svhgqr0mcfe927c FOREIGN KEY (rate_card_version_id) REFERENCES public.rate_card_version(rate_card_version_id);
    END IF;
END $$;

--
-- Name: request_item fk63op05e6a45cdyf66ciaar91n; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fk63op05e6a45cdyf66ciaar91n' AND conrelid = 'public.request_item'::regclass) THEN
        ALTER TABLE public.request_item ADD CONSTRAINT fk63op05e6a45cdyf66ciaar91n FOREIGN KEY (review_version_id) REFERENCES public.review_version(review_version_id);
    END IF;
END $$;

--
-- Name: change_agreement fk6aouycek3b6gjr1fgekpwvnwm; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fk6aouycek3b6gjr1fgekpwvnwm' AND conrelid = 'public.change_agreement'::regclass) THEN
        ALTER TABLE public.change_agreement ADD CONSTRAINT fk6aouycek3b6gjr1fgekpwvnwm FOREIGN KEY (customer_response_id) REFERENCES public.customer_response(customer_response_id);
    END IF;
END $$;

--
-- Name: baseline fk6kc0w1f0l9ub2iqynqhq0pey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fk6kc0w1f0l9ub2iqynqhq0pey' AND conrelid = 'public.baseline'::regclass) THEN
        ALTER TABLE public.baseline ADD CONSTRAINT fk6kc0w1f0l9ub2iqynqhq0pey FOREIGN KEY (project_id) REFERENCES public.project(project_id);
    END IF;
END $$;

--
-- Name: question_answer fk9wljpsullmks8xtwyoxjqc89j; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fk9wljpsullmks8xtwyoxjqc89j' AND conrelid = 'public.question_answer'::regclass) THEN
        ALTER TABLE public.question_answer ADD CONSTRAINT fk9wljpsullmks8xtwyoxjqc89j FOREIGN KEY (review_version_id) REFERENCES public.review_version(review_version_id);
    END IF;
END $$;

--
-- Name: question_answer fk_question_answer_previous; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fk_question_answer_previous' AND conrelid = 'public.question_answer'::regclass) THEN
        ALTER TABLE public.question_answer ADD CONSTRAINT fk_question_answer_previous FOREIGN KEY (previous_question_answer_id) REFERENCES public.question_answer(question_answer_id);
    END IF;
END $$;

--
-- Name: acceptance_record fkaisgkcywlk6r3tns5uc747udj; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkaisgkcywlk6r3tns5uc747udj' AND conrelid = 'public.acceptance_record'::regclass) THEN
        ALTER TABLE public.acceptance_record ADD CONSTRAINT fkaisgkcywlk6r3tns5uc747udj FOREIGN KEY (execution_id) REFERENCES public.execution(execution_id);
    END IF;
END $$;

--
-- Name: company_member fkap0batglc02feysgnoh0es9nb; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkap0batglc02feysgnoh0es9nb' AND conrelid = 'public.company_member'::regclass) THEN
        ALTER TABLE public.company_member ADD CONSTRAINT fkap0batglc02feysgnoh0es9nb FOREIGN KEY (company_id) REFERENCES public.company(company_id);
    END IF;
END $$;

--
-- Name: actual_effort fkbayqgdll3d6f4d83sxi84esxp; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkbayqgdll3d6f4d83sxi84esxp' AND conrelid = 'public.actual_effort'::regclass) THEN
        ALTER TABLE public.actual_effort ADD CONSTRAINT fkbayqgdll3d6f4d83sxi84esxp FOREIGN KEY (execution_id) REFERENCES public.execution(execution_id);
    END IF;
END $$;

--
-- Name: judgment_evidence fkclbe6qw9cuu9rpum6cxigiu8k; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkclbe6qw9cuu9rpum6cxigiu8k' AND conrelid = 'public.judgment_evidence'::regclass) THEN
        ALTER TABLE public.judgment_evidence ADD CONSTRAINT fkclbe6qw9cuu9rpum6cxigiu8k FOREIGN KEY (pm_judgment_id) REFERENCES public.pm_judgment(pm_judgment_id);
    END IF;
END $$;

--
-- Name: company_member fkcto317nbw51fun7nuqr6oxftr; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkcto317nbw51fun7nuqr6oxftr' AND conrelid = 'public.company_member'::regclass) THEN
        ALTER TABLE public.company_member ADD CONSTRAINT fkcto317nbw51fun7nuqr6oxftr FOREIGN KEY (user_id) REFERENCES public.app_user(user_id);
    END IF;
END $$;

--
-- Name: customer_response fkdklyxiut94ddgsslx47o4v1n7; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkdklyxiut94ddgsslx47o4v1n7' AND conrelid = 'public.customer_response'::regclass) THEN
        ALTER TABLE public.customer_response ADD CONSTRAINT fkdklyxiut94ddgsslx47o4v1n7 FOREIGN KEY (delivery_record_id) REFERENCES public.delivery_record(delivery_record_id);
    END IF;
END $$;

--
-- Name: agreement_item fkdu2ot8ks73ivwhomb1pshy23d; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkdu2ot8ks73ivwhomb1pshy23d' AND conrelid = 'public.agreement_item'::regclass) THEN
        ALTER TABLE public.agreement_item ADD CONSTRAINT fkdu2ot8ks73ivwhomb1pshy23d FOREIGN KEY (change_agreement_id) REFERENCES public.change_agreement(change_agreement_id);
    END IF;
END $$;

--
-- Name: document fkebvohyx0uckt4eb2cpiqiciba; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkebvohyx0uckt4eb2cpiqiciba' AND conrelid = 'public.document'::regclass) THEN
        ALTER TABLE public.document ADD CONSTRAINT fkebvohyx0uckt4eb2cpiqiciba FOREIGN KEY (project_id) REFERENCES public.project(project_id);
    END IF;
END $$;

--
-- Name: judgment_evidence fkfvtfggka7d3cgv53us4rl9chu; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkfvtfggka7d3cgv53us4rl9chu' AND conrelid = 'public.judgment_evidence'::regclass) THEN
        ALTER TABLE public.judgment_evidence ADD CONSTRAINT fkfvtfggka7d3cgv53us4rl9chu FOREIGN KEY (item_evidence_id) REFERENCES public.item_evidence(item_evidence_id);
    END IF;
END $$;

--
-- Name: billing_evidence fkg8d3w76c0h9npyx3nr43wsdc1; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkg8d3w76c0h9npyx3nr43wsdc1' AND conrelid = 'public.billing_evidence'::regclass) THEN
        ALTER TABLE public.billing_evidence ADD CONSTRAINT fkg8d3w76c0h9npyx3nr43wsdc1 FOREIGN KEY (billing_record_id) REFERENCES public.billing_record(billing_record_id);
    END IF;
END $$;

--
-- Name: file_object fkgafjf29wqncpfc0e7sfu7026l; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkgafjf29wqncpfc0e7sfu7026l' AND conrelid = 'public.file_object'::regclass) THEN
        ALTER TABLE public.file_object ADD CONSTRAINT fkgafjf29wqncpfc0e7sfu7026l FOREIGN KEY (project_id) REFERENCES public.project(project_id);
    END IF;
END $$;

--
-- Name: change_request fkgb0c5nv9s8ywueuvvfuaskphh; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkgb0c5nv9s8ywueuvvfuaskphh' AND conrelid = 'public.change_request'::regclass) THEN
        ALTER TABLE public.change_request ADD CONSTRAINT fkgb0c5nv9s8ywueuvvfuaskphh FOREIGN KEY (review_version_id) REFERENCES public.review_version(review_version_id);
    END IF;
END $$;

--
-- Name: document_chunk fkgbr2t468uvefkjhimxemrjdrl; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkgbr2t468uvefkjhimxemrjdrl' AND conrelid = 'public.document_chunk'::regclass) THEN
        ALTER TABLE public.document_chunk ADD CONSTRAINT fkgbr2t468uvefkjhimxemrjdrl FOREIGN KEY (document_version_id) REFERENCES public.document_version(document_version_id);
    END IF;
END $$;

--
-- Name: project_member fkge9s6ldtg7fngojd5xm1c5kv0; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkge9s6ldtg7fngojd5xm1c5kv0' AND conrelid = 'public.project_member'::regclass) THEN
        ALTER TABLE public.project_member ADD CONSTRAINT fkge9s6ldtg7fngojd5xm1c5kv0 FOREIGN KEY (company_member_id) REFERENCES public.company_member(company_member_id);
    END IF;
END $$;

--
-- Name: execution_status_history fkgown2ko7hfivm2j0ajrduq4ju; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkgown2ko7hfivm2j0ajrduq4ju' AND conrelid = 'public.execution_status_history'::regclass) THEN
        ALTER TABLE public.execution_status_history ADD CONSTRAINT fkgown2ko7hfivm2j0ajrduq4ju FOREIGN KEY (execution_id) REFERENCES public.execution(execution_id);
    END IF;
END $$;

--
-- Name: request_note fkhlk7gjsc0twkfdba42upfcbuh; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkhlk7gjsc0twkfdba42upfcbuh' AND conrelid = 'public.request_note'::regclass) THEN
        ALTER TABLE public.request_note ADD CONSTRAINT fkhlk7gjsc0twkfdba42upfcbuh FOREIGN KEY (change_request_id) REFERENCES public.change_request(change_request_id);
    END IF;
END $$;

--
-- Name: review_version fkj3xvgdquv1i675bb73uv7ugy1; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkj3xvgdquv1i675bb73uv7ugy1' AND conrelid = 'public.review_version'::regclass) THEN
        ALTER TABLE public.review_version ADD CONSTRAINT fkj3xvgdquv1i675bb73uv7ugy1 FOREIGN KEY (change_request_id) REFERENCES public.change_request(change_request_id);
    END IF;
END $$;

--
-- Name: baseline_document fkjikw2xfjid3dlmsobu7u7mxwb; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkjikw2xfjid3dlmsobu7u7mxwb' AND conrelid = 'public.baseline_document'::regclass) THEN
        ALTER TABLE public.baseline_document ADD CONSTRAINT fkjikw2xfjid3dlmsobu7u7mxwb FOREIGN KEY (baseline_id) REFERENCES public.baseline(baseline_id);
    END IF;
END $$;

--
-- Name: billing_record fkkv61q39j1e9f87510r9ge86mn; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkkv61q39j1e9f87510r9ge86mn' AND conrelid = 'public.billing_record'::regclass) THEN
        ALTER TABLE public.billing_record ADD CONSTRAINT fkkv61q39j1e9f87510r9ge86mn FOREIGN KEY (invoice_draft_id) REFERENCES public.invoice_draft(invoice_draft_id);
    END IF;
END $$;

--
-- Name: acceptance_evidence fkl0east9dilbgsgiu13u8otnlm; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkl0east9dilbgsgiu13u8otnlm' AND conrelid = 'public.acceptance_evidence'::regclass) THEN
        ALTER TABLE public.acceptance_evidence ADD CONSTRAINT fkl0east9dilbgsgiu13u8otnlm FOREIGN KEY (acceptance_record_id) REFERENCES public.acceptance_record(acceptance_record_id);
    END IF;
END $$;

--
-- Name: request_item fkldfe7l9oji7c80eydcfsmluvj; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkldfe7l9oji7c80eydcfsmluvj' AND conrelid = 'public.request_item'::regclass) THEN
        ALTER TABLE public.request_item ADD CONSTRAINT fkldfe7l9oji7c80eydcfsmluvj FOREIGN KEY (request_source_id) REFERENCES public.request_source(request_source_id);
    END IF;
END $$;

--
-- Name: baseline_document fklyqhwhcfo4qa4cg1t3xi73m58; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fklyqhwhcfo4qa4cg1t3xi73m58' AND conrelid = 'public.baseline_document'::regclass) THEN
        ALTER TABLE public.baseline_document ADD CONSTRAINT fklyqhwhcfo4qa4cg1t3xi73m58 FOREIGN KEY (document_version_id) REFERENCES public.document_version(document_version_id);
    END IF;
END $$;

--
-- Name: document_version fknvpdtplqabenasvgs0q5e3db4; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fknvpdtplqabenasvgs0q5e3db4' AND conrelid = 'public.document_version'::regclass) THEN
        ALTER TABLE public.document_version ADD CONSTRAINT fknvpdtplqabenasvgs0q5e3db4 FOREIGN KEY (document_id) REFERENCES public.document(document_id);
    END IF;
END $$;

--
-- Name: invoice_item fkppkc2bq9j68tlbpewiugqmlfg; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkppkc2bq9j68tlbpewiugqmlfg' AND conrelid = 'public.invoice_item'::regclass) THEN
        ALTER TABLE public.invoice_item ADD CONSTRAINT fkppkc2bq9j68tlbpewiugqmlfg FOREIGN KEY (billing_candidate_id) REFERENCES public.billing_candidate(billing_candidate_id);
    END IF;
END $$;

--
-- Name: question_answer fkq2xc3x97q97hs2je01lu9wsxy; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkq2xc3x97q97hs2je01lu9wsxy' AND conrelid = 'public.question_answer'::regclass) THEN
        ALTER TABLE public.question_answer ADD CONSTRAINT fkq2xc3x97q97hs2je01lu9wsxy FOREIGN KEY (request_item_id) REFERENCES public.request_item(request_item_id);
    END IF;
END $$;

--
-- Name: request_source fkqlt7a5ftb9weo7c50j120u0uf; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkqlt7a5ftb9weo7c50j120u0uf' AND conrelid = 'public.request_source'::regclass) THEN
        ALTER TABLE public.request_source ADD CONSTRAINT fkqlt7a5ftb9weo7c50j120u0uf FOREIGN KEY (change_request_id) REFERENCES public.change_request(change_request_id);
    END IF;
END $$;

--
-- Name: response_evidence fkrlwiuneoupuflbhkq7y4ik2h8; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkrlwiuneoupuflbhkq7y4ik2h8' AND conrelid = 'public.response_evidence'::regclass) THEN
        ALTER TABLE public.response_evidence ADD CONSTRAINT fkrlwiuneoupuflbhkq7y4ik2h8 FOREIGN KEY (customer_response_id) REFERENCES public.customer_response(customer_response_id);
    END IF;
END $$;

--
-- Name: request_attachment fksf0jivck9rq663mtqu5tah4ot; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fksf0jivck9rq663mtqu5tah4ot' AND conrelid = 'public.request_attachment'::regclass) THEN
        ALTER TABLE public.request_attachment ADD CONSTRAINT fksf0jivck9rq663mtqu5tah4ot FOREIGN KEY (request_source_id) REFERENCES public.request_source(request_source_id);
    END IF;
END $$;

--
-- Name: invoice_item fksr3gue99lptfj3vdjq0y0dl1n; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fksr3gue99lptfj3vdjq0y0dl1n' AND conrelid = 'public.invoice_item'::regclass) THEN
        ALTER TABLE public.invoice_item ADD CONSTRAINT fksr3gue99lptfj3vdjq0y0dl1n FOREIGN KEY (invoice_draft_id) REFERENCES public.invoice_draft(invoice_draft_id);
    END IF;
END $$;

--
-- Name: role_rate fkvambwycu3i1k4f120fsx0uuf; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'fkvambwycu3i1k4f120fsx0uuf' AND conrelid = 'public.role_rate'::regclass) THEN
        ALTER TABLE public.role_rate ADD CONSTRAINT fkvambwycu3i1k4f120fsx0uuf FOREIGN KEY (job_role_id) REFERENCES public.job_role(job_role_id);
    END IF;
END $$;

--
-- Name: run_coordination run_coordination_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_coordination_run_id_fkey' AND conrelid = 'public.run_coordination'::regclass) THEN
        ALTER TABLE public.run_coordination ADD CONSTRAINT run_coordination_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);
    END IF;
END $$;

--
-- Name: run_input run_input_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_input_run_id_fkey' AND conrelid = 'public.run_input'::regclass) THEN
        ALTER TABLE public.run_input ADD CONSTRAINT run_input_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);
    END IF;
END $$;

--
-- Name: run_operation run_operation_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_operation_run_id_fkey' AND conrelid = 'public.run_operation'::regclass) THEN
        ALTER TABLE public.run_operation ADD CONSTRAINT run_operation_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);
    END IF;
END $$;

--
-- Name: run_result run_result_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_result_run_id_fkey' AND conrelid = 'public.run_result'::regclass) THEN
        ALTER TABLE public.run_result ADD CONSTRAINT run_result_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);
    END IF;
END $$;

--
-- Name: run_review_resolution run_review_resolution_run_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'run_review_resolution_run_id_fkey' AND conrelid = 'public.run_review_resolution'::regclass) THEN
        ALTER TABLE public.run_review_resolution ADD CONSTRAINT run_review_resolution_run_id_fkey FOREIGN KEY (run_id) REFERENCES public.analysis_run(run_id);
    END IF;
END $$;

--
-- PostgreSQL database dump complete
--

