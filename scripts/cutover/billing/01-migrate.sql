-- billing 전환: public은 읽기만 하고 billing이 비어 있을 때 한 번만 실행한다.
BEGIN;

DO $$
DECLARE t text; n bigint;
BEGIN
  FOREACH t IN ARRAY ARRAY['execution','execution_status_history','actual_effort','acceptance_record','acceptance_evidence','billing_condition','billing_candidate','billing_evidence','invoice_draft','invoice_item','billing_record','project_settlement_plan'] LOOP
    EXECUTE format('SELECT count(*) FROM billing.%I', t) INTO n;
    IF n > 0 THEN RAISE EXCEPTION 'billing.% already contains % row(s); migration was not run', t, n; END IF;
  END LOOP;
END $$;

INSERT INTO billing.execution (execution_id,actual_schedule_impact,agreement_item_id,authorized_at,company_member_id,completed_date,execution_status)
SELECT execution_id,actual_schedule_impact,agreement_item_id,authorized_at,company_member_id,completed_date,execution_status FROM public.execution;
INSERT INTO billing.execution_status_history (execution_status_history_id,changed_at,changed_by,from_status,reason,to_status,execution_id)
SELECT execution_status_history_id,changed_at,changed_by,from_status,reason,to_status,execution_id FROM public.execution_status_history;
INSERT INTO billing.actual_effort (actual_effort_id,actual_internal_rate,actual_md,created_at,created_by,effort_note,job_role_id,execution_id)
SELECT actual_effort_id,actual_internal_rate,actual_md,created_at,created_by,effort_note,job_role_id,execution_id FROM public.actual_effort;
INSERT INTO billing.acceptance_record (acceptance_record_id,acceptance_confirmed_at,acceptance_note,acceptance_status,created_by,execution_id)
SELECT acceptance_record_id,acceptance_confirmed_at,acceptance_note,acceptance_status,created_by,execution_id FROM public.acceptance_record;
INSERT INTO billing.acceptance_evidence (acceptance_evidence_id,file_object_id,acceptance_record_id)
SELECT acceptance_evidence_id,file_object_id,acceptance_record_id FROM public.acceptance_evidence;
INSERT INTO billing.billing_condition (billing_condition_id,change_agreement_id,checked_at,company_member_id,condition_status,condition_text,file_object_id)
SELECT billing_condition_id,change_agreement_id,checked_at,company_member_id,condition_status,condition_text,file_object_id FROM public.billing_condition;
INSERT INTO billing.billing_candidate (billing_candidate_id,agreement_item_id,billing_ratio,checked_at,eligibility_status,project_id)
SELECT billing_candidate_id,agreement_item_id,billing_ratio,checked_at,eligibility_status,project_id FROM public.billing_candidate;
INSERT INTO billing.invoice_draft (invoice_draft_id,billing_date,created_at,created_by,description,draft_due_date,draft_subtotal,draft_tax_amount,draft_total_amount,project_id)
SELECT invoice_draft_id,billing_date,created_at,created_by,description,draft_due_date,draft_subtotal,draft_tax_amount,draft_total_amount,project_id FROM public.invoice_draft;
INSERT INTO billing.invoice_item (invoice_item_id,billed_amount,billing_candidate_id,invoice_draft_id)
SELECT invoice_item_id,billed_amount,billing_candidate_id,invoice_draft_id FROM public.invoice_item;
INSERT INTO billing.billing_record (billing_record_id,billed_subtotal,billed_tax_amount,billed_total_amount,billing_due_date,correction_note,created_at,created_by,external_invoice_number,issued_date,project_id,invoice_draft_id)
SELECT billing_record_id,billed_subtotal,billed_tax_amount,billed_total_amount,billing_due_date,correction_note,created_at,created_by,external_invoice_number,issued_date,project_id,invoice_draft_id FROM public.billing_record;
INSERT INTO billing.billing_evidence (billing_evidence_id,file_object_id,billing_record_id)
SELECT billing_evidence_id,file_object_id,billing_record_id FROM public.billing_evidence;
INSERT INTO billing.project_settlement_plan (project_id,revision,context_hash,rows,receipts,updated_by,updated_at)
SELECT project_id,revision,context_hash,rows,receipts,updated_by,updated_at FROM public.project_settlement_plan;

COMMIT;
