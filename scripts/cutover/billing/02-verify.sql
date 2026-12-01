-- 모든 결과는 차이만 출력한다. 검증 중 임시 테이블이 유지되도록 한 트랜잭션으로 실행한다.
BEGIN;
CREATE TEMP TABLE billing_cutover_row_diff(table_name text, side text, row_data jsonb) ON COMMIT DROP;
DO $$
DECLARE t text; side_name text;
BEGIN
  FOREACH t IN ARRAY ARRAY['execution','execution_status_history','actual_effort','acceptance_record','acceptance_evidence','billing_condition','billing_candidate','billing_evidence','invoice_draft','invoice_item','billing_record','project_settlement_plan'] LOOP
    EXECUTE format('INSERT INTO billing_cutover_row_diff SELECT %L,%L,to_jsonb(x) FROM (SELECT * FROM public.%I EXCEPT SELECT * FROM billing.%I) x',t,'public_not_billing',t,t);
    EXECUTE format('INSERT INTO billing_cutover_row_diff SELECT %L,%L,to_jsonb(x) FROM (SELECT * FROM billing.%I EXCEPT SELECT * FROM public.%I) x',t,'billing_not_public',t,t);
  END LOOP;
END $$;
SELECT table_name,side,row_data FROM billing_cutover_row_diff ORDER BY table_name,side,row_data;

WITH counts(table_name,public_count,billing_count) AS (VALUES
 ('execution',(SELECT count(*) FROM public.execution),(SELECT count(*) FROM billing.execution)),
 ('execution_status_history',(SELECT count(*) FROM public.execution_status_history),(SELECT count(*) FROM billing.execution_status_history)),
 ('actual_effort',(SELECT count(*) FROM public.actual_effort),(SELECT count(*) FROM billing.actual_effort)),
 ('acceptance_record',(SELECT count(*) FROM public.acceptance_record),(SELECT count(*) FROM billing.acceptance_record)),
 ('acceptance_evidence',(SELECT count(*) FROM public.acceptance_evidence),(SELECT count(*) FROM billing.acceptance_evidence)),
 ('billing_condition',(SELECT count(*) FROM public.billing_condition),(SELECT count(*) FROM billing.billing_condition)),
 ('billing_candidate',(SELECT count(*) FROM public.billing_candidate),(SELECT count(*) FROM billing.billing_candidate)),
 ('billing_evidence',(SELECT count(*) FROM public.billing_evidence),(SELECT count(*) FROM billing.billing_evidence)),
 ('invoice_draft',(SELECT count(*) FROM public.invoice_draft),(SELECT count(*) FROM billing.invoice_draft)),
 ('invoice_item',(SELECT count(*) FROM public.invoice_item),(SELECT count(*) FROM billing.invoice_item)),
 ('billing_record',(SELECT count(*) FROM public.billing_record),(SELECT count(*) FROM billing.billing_record)),
 ('project_settlement_plan',(SELECT count(*) FROM public.project_settlement_plan),(SELECT count(*) FROM billing.project_settlement_plan)))
SELECT * FROM counts WHERE public_count<>billing_count;

WITH p AS (SELECT project_id FROM public.invoice_draft UNION SELECT project_id FROM public.billing_record UNION SELECT project_id FROM public.billing_candidate UNION SELECT project_id FROM public.project_settlement_plan), s AS (
 SELECT p.project_id,coalesce((SELECT sum(draft_subtotal) FROM public.invoice_draft x WHERE x.project_id=p.project_id),0) public_draft_subtotal,coalesce((SELECT sum(draft_subtotal) FROM billing.invoice_draft x WHERE x.project_id=p.project_id),0) billing_draft_subtotal,
 coalesce((SELECT sum(draft_tax_amount) FROM public.invoice_draft x WHERE x.project_id=p.project_id),0) public_draft_tax,coalesce((SELECT sum(draft_tax_amount) FROM billing.invoice_draft x WHERE x.project_id=p.project_id),0) billing_draft_tax,
 coalesce((SELECT sum(draft_total_amount) FROM public.invoice_draft x WHERE x.project_id=p.project_id),0) public_draft_total,coalesce((SELECT sum(draft_total_amount) FROM billing.invoice_draft x WHERE x.project_id=p.project_id),0) billing_draft_total,
 coalesce((SELECT sum(i.billed_amount) FROM public.invoice_item i JOIN public.invoice_draft d USING(invoice_draft_id) WHERE d.project_id=p.project_id),0) public_items,coalesce((SELECT sum(i.billed_amount) FROM billing.invoice_item i JOIN billing.invoice_draft d USING(invoice_draft_id) WHERE d.project_id=p.project_id),0) billing_items,
 coalesce((SELECT sum(billed_subtotal) FROM public.billing_record x WHERE x.project_id=p.project_id),0) public_record_subtotal,coalesce((SELECT sum(billed_subtotal) FROM billing.billing_record x WHERE x.project_id=p.project_id),0) billing_record_subtotal,
 coalesce((SELECT sum(billed_tax_amount) FROM public.billing_record x WHERE x.project_id=p.project_id),0) public_record_tax,coalesce((SELECT sum(billed_tax_amount) FROM billing.billing_record x WHERE x.project_id=p.project_id),0) billing_record_tax,
 coalesce((SELECT sum(billed_total_amount) FROM public.billing_record x WHERE x.project_id=p.project_id),0) public_record_total,coalesce((SELECT sum(billed_total_amount) FROM billing.billing_record x WHERE x.project_id=p.project_id),0) billing_record_total,
 coalesce((SELECT sum(actual_md) FROM public.actual_effort e JOIN public.execution x USING(execution_id) JOIN public.billing_candidate c ON c.agreement_item_id=x.agreement_item_id WHERE c.project_id=p.project_id),0) public_md,coalesce((SELECT sum(actual_md) FROM billing.actual_effort e JOIN billing.execution x USING(execution_id) JOIN billing.billing_candidate c ON c.agreement_item_id=x.agreement_item_id WHERE c.project_id=p.project_id),0) billing_md,
 coalesce((SELECT sum(actual_md*actual_internal_rate) FROM public.actual_effort e JOIN public.execution x USING(execution_id) JOIN public.billing_candidate c ON c.agreement_item_id=x.agreement_item_id WHERE c.project_id=p.project_id),0) public_effort_amount,coalesce((SELECT sum(actual_md*actual_internal_rate) FROM billing.actual_effort e JOIN billing.execution x USING(execution_id) JOIN billing.billing_candidate c ON c.agreement_item_id=x.agreement_item_id WHERE c.project_id=p.project_id),0) billing_effort_amount
 FROM p)
SELECT * FROM s WHERE public_draft_subtotal<>billing_draft_subtotal OR public_draft_tax<>billing_draft_tax OR public_draft_total<>billing_draft_total OR public_items<>billing_items OR public_record_subtotal<>billing_record_subtotal OR public_record_tax<>billing_record_tax OR public_record_total<>billing_record_total OR public_md<>billing_md OR public_effort_amount<>billing_effort_amount;

WITH public_states AS (
 SELECT 'execution' name,execution_status state,count(*) n FROM public.execution GROUP BY 1,2 UNION ALL SELECT 'acceptance_record',acceptance_status,count(*) FROM public.acceptance_record GROUP BY 1,2 UNION ALL SELECT 'billing_condition',condition_status,count(*) FROM public.billing_condition GROUP BY 1,2 UNION ALL SELECT 'billing_candidate',eligibility_status,count(*) FROM public.billing_candidate GROUP BY 1,2), billing_states AS (
 SELECT 'execution' name,execution_status state,count(*) n FROM billing.execution GROUP BY 1,2 UNION ALL SELECT 'acceptance_record',acceptance_status,count(*) FROM billing.acceptance_record GROUP BY 1,2 UNION ALL SELECT 'billing_condition',condition_status,count(*) FROM billing.billing_condition GROUP BY 1,2 UNION ALL SELECT 'billing_candidate',eligibility_status,count(*) FROM billing.billing_candidate GROUP BY 1,2)
SELECT coalesce(p.name,b.name) name,coalesce(p.state,b.state) state,coalesce(p.n,0) public_count,coalesce(b.n,0) billing_count FROM public_states p FULL JOIN billing_states b USING(name,state) WHERE coalesce(p.n,0)<>coalesce(b.n,0);

SELECT 'invoice_status' AS name, p.project_id, p.public_draft, p.billing_draft, p.public_issued, p.billing_issued FROM (
 SELECT d.project_id,
 count(*) FILTER(WHERE r.billing_record_id IS NULL) public_draft,
 count(*) FILTER(WHERE r.billing_record_id IS NOT NULL) public_issued,
 (SELECT count(*) FROM billing.invoice_draft x WHERE x.project_id=d.project_id AND NOT EXISTS(SELECT 1 FROM billing.billing_record r2 WHERE r2.invoice_draft_id=x.invoice_draft_id)) billing_draft,
 (SELECT count(*) FROM billing.invoice_draft x WHERE x.project_id=d.project_id AND EXISTS(SELECT 1 FROM billing.billing_record r2 WHERE r2.invoice_draft_id=x.invoice_draft_id)) billing_issued
 FROM public.invoice_draft d LEFT JOIN public.billing_record r USING(invoice_draft_id) GROUP BY d.project_id) p
WHERE public_draft<>billing_draft OR public_issued<>billing_issued;

WITH plans AS (
 SELECT project_id,
        coalesce((SELECT sum((x->>'amount')::numeric) FROM jsonb_array_elements(public_plan.rows) x),0) AS public_row_amount,
        coalesce((SELECT sum((x->>'amount')::numeric) FROM jsonb_array_elements(billing_plan.rows) x),0) AS billing_row_amount,
        jsonb_array_length(public_plan.receipts) AS public_receipts,
        jsonb_array_length(billing_plan.receipts) AS billing_receipts
 FROM public.project_settlement_plan public_plan
 JOIN billing.project_settlement_plan billing_plan USING(project_id)
)
SELECT * FROM plans WHERE public_row_amount<>billing_row_amount OR public_receipts<>billing_receipts;

COMMIT;
