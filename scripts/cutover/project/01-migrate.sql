-- Run after writes to the monolith have been stopped. This script only reads public.
BEGIN;

DO $$
DECLARE
    table_name text;
    row_count bigint;
BEGIN
    FOREACH table_name IN ARRAY ARRAY[
        'project', 'job_role', 'file_object', 'document', 'document_version',
        'document_chunk', 'baseline', 'baseline_document', 'rate_card_version',
        'role_rate', 'rate_card_import_history', 'project_margin_basis',
        'document_review', 'document_review_finding'
    ] LOOP
        EXECUTE format('SELECT count(*) FROM project.%I', table_name) INTO row_count;
        IF row_count > 0 THEN
            RAISE EXCEPTION 'project.% already contains % row(s); migration was not run', table_name, row_count;
        END IF;
    END LOOP;
END $$;

INSERT INTO project.project
    (project_id, company_id, contract_type, created_at, created_by, customer_name,
     end_date, project_currency, project_name, project_status, start_date,
     company_role_name, contract_amount)
SELECT project_id, company_id, contract_type, created_at, created_by, customer_name,
       end_date, project_currency, project_name, project_status, start_date,
       company_role_name, contract_amount
FROM public.project;

INSERT INTO project.job_role
    (job_role_id, company_id, job_role_code, job_role_name)
SELECT job_role_id, company_id, job_role_code, job_role_name
FROM public.job_role;

INSERT INTO project.file_object
    (file_object_id, company_id, created_at, created_by, file_purpose, mime_type,
     object_key, original_filename, sha256, size_bytes, upload_status, project_id)
SELECT file_object_id, company_id, created_at, created_by, file_purpose, mime_type,
       object_key, original_filename, sha256, size_bytes, upload_status, project_id
FROM public.file_object;

INSERT INTO project.document
    (document_id, created_at, created_by, document_title, document_type, document_subtype, project_id, document_code, deleted_at, deleted_by)
SELECT document_id, created_at, created_by, document_title, document_type, document_subtype, project_id, document_code, deleted_at, deleted_by
FROM public.document;

INSERT INTO project.document_version
    (document_version_id, created_at, created_by, document_approval_status,
     document_effective_date, document_version_no, extraction_error, extraction_status,
     document_id, file_object_id, extraction_completed_at, extraction_error_code,
     extraction_failed_stage, extraction_request_id, extraction_requested_at,
     extraction_retryable, extraction_version, section_count, version_note)
SELECT document_version_id, created_at, created_by, document_approval_status,
       document_effective_date, document_version_no, extraction_error, extraction_status,
       document_id, file_object_id, extraction_completed_at, extraction_error_code,
       extraction_failed_stage, extraction_request_id, extraction_requested_at,
       extraction_retryable, extraction_version, section_count, version_note
FROM public.document_version;

INSERT INTO project.project_margin_basis
    (revision, project_id, currency, as_of, contract_revenue, expected_direct_cost,
     included_agreement_ids, created_by, created_at)
SELECT revision, project_id, currency, as_of, contract_revenue, expected_direct_cost,
       included_agreement_ids, created_by, created_at
FROM public.project_margin_basis;

-- IDENTITY 값은 원본 revision을 그대로 복사했으므로 다음 기본값이 최대값 다음을 가리키게 한다.
SELECT setval(
    pg_get_serial_sequence('project.project_margin_basis', 'revision'),
    COALESCE((SELECT max(revision) FROM project.project_margin_basis), 0) + 1,
    false
);

INSERT INTO project.document_review
    (document_review_id, project_id, target_key, targets, as_of, page_count,
     requested_by, requested_at, completed_at, review_status, ai_analysis_id,
     error_code, retryable, unchecked, coverage)
SELECT document_review_id, project_id, target_key, targets, as_of, page_count,
       requested_by, requested_at, completed_at, review_status, ai_analysis_id,
       error_code, retryable, unchecked, coverage
FROM public.document_review;

INSERT INTO project.document_review_finding
    (document_review_finding_id, document_review_id, finding_no, finding_type, finding_source,
     change_kind, title, explanation, confidence, item_keys, handling_status,
     handling_note, handled_by, handled_at)
SELECT document_review_finding_id, document_review_id, finding_no, finding_type, finding_source,
       change_kind, title, explanation, confidence, item_keys, handling_status,
       handling_note, handled_by, handled_at
FROM public.document_review_finding;

INSERT INTO project.document_chunk
    (document_chunk_id, chunk_origin, chunk_text, end_offset, page_number, paragraph_ref,
     start_offset, document_version_id, heading, page_end, line_start, line_end, extraction_version)
SELECT document_chunk_id, chunk_origin, chunk_text, end_offset, page_number, paragraph_ref,
       start_offset, document_version_id, heading, page_end, line_start, line_end, extraction_version
FROM public.document_chunk;

INSERT INTO project.baseline
    (baseline_id, baseline_effective_date, baseline_status, baseline_version_no,
     change_reason, created_at, created_by, project_id, change_agreement_id, ended_at, ended_by)
SELECT baseline_id, baseline_effective_date, baseline_status, baseline_version_no,
       change_reason, created_at, created_by, project_id, change_agreement_id, ended_at, ended_by
FROM public.baseline;

INSERT INTO project.baseline_document
    (baseline_document_id, baseline_id, document_version_id, judgment_role)
SELECT baseline_document_id, baseline_id, document_version_id, judgment_role
FROM public.baseline_document;

INSERT INTO project.rate_card_version
    (rate_card_version_id, created_at, created_by, hours_per_md, rate_card_version_no,
     rate_currency, rate_effective_date, project_id)
SELECT rate_card_version_id, created_at, created_by, hours_per_md, rate_card_version_no,
       rate_currency, rate_effective_date, project_id
FROM public.rate_card_version;

INSERT INTO project.role_rate
    (role_rate_id, internal_rate, selling_rate, job_role_id, rate_card_version_id, grade)
SELECT role_rate_id, internal_rate, selling_rate, job_role_id, rate_card_version_id, grade
FROM public.role_rate;

INSERT INTO project.rate_card_import_history
    (import_history_id, project_id, company_id, document_version_id, source_sha256,
     normalized_input_hash, rate_card_version_id, operation_id, import_status, created_by, created_at)
SELECT import_history_id, project_id, company_id, document_version_id, source_sha256,
       normalized_input_hash, rate_card_version_id, operation_id, import_status, created_by, created_at
FROM public.rate_card_import_history;

-- V1 uses UUID identifiers; there are no serial/identity sequences to advance.
COMMIT;
