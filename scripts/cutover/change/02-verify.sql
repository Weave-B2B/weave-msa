-- Empty result sets mean success. Only mismatches are returned.
CREATE TEMP TABLE cutover_mismatch (check_name text, public_value text, change_value text);

DO $$ DECLARE r record; p bigint; c bigint; BEGIN
  FOR r IN SELECT * FROM (VALUES
    ('agreement_item','agreement_item_id'),('ai_analysis','ai_analysis_id'),('analysis_run','run_id'),('analysis_run_agent','analysis_run_agent_id'),('change_agreement','change_agreement_id'),('change_request','change_request_id'),('customer_response','customer_response_id'),('delivery_record','delivery_record_id'),('estimate_calculation_snapshot','sequence_id'),('estimate_line','estimate_line_id'),('internal_approval','internal_approval_id'),('item_evidence','item_evidence_id'),('judgment_evidence','judgment_evidence_id'),('mail_connection','mail_connection_id'),('mail_sender_rule','mail_sender_rule_id'),('pm_judgment','pm_judgment_id'),('proposal_version','proposal_version_id'),('question_answer','question_answer_id'),('request_attachment','request_attachment_id'),('request_item','request_item_id'),('request_note','request_note_id'),('request_source','request_source_id'),('response_evidence','response_evidence_id'),('review_version','review_version_id'),('run_coordination','run_id'),('run_input','run_input_id'),('run_operation','run_operation_id'),('run_result','run_result_id'),('run_review_resolution','run_review_resolution_id')) x(table_name,id_column) LOOP
    EXECUTE format('select count(*) from public.%I',r.table_name) INTO p; EXECUTE format('select count(*) from change.%I',r.table_name) INTO c;
    IF p<>c THEN INSERT INTO cutover_mismatch VALUES ('row count:'||r.table_name,p::text,c::text); END IF;
    EXECUTE format('select count(*) from (select %I from public.%I except select %I from change.%I) x',r.id_column,r.table_name,r.id_column,r.table_name) INTO p;
    IF p<>0 THEN INSERT INTO cutover_mismatch VALUES ('missing IDs:'||r.table_name,p::text,''); END IF;
    EXECUTE format('select count(*) from (select %I from change.%I except select %I from public.%I) x',r.id_column,r.table_name,r.id_column,r.table_name) INTO c;
    IF c<>0 THEN INSERT INTO cutover_mismatch VALUES ('extra IDs:'||r.table_name,'',c::text); END IF;
  END LOOP;
END $$;

INSERT INTO cutover_mismatch
SELECT 'review counts:'||p.change_request_id,
       p.review_versions||'/'||p.items, c.review_versions||'/'||c.items
FROM (SELECT change_request_id,count(*) AS review_versions,(SELECT count(*) FROM public.request_item i JOIN public.review_version v ON v.review_version_id=i.review_version_id WHERE v.change_request_id=r.change_request_id) items FROM public.review_version r GROUP BY change_request_id) p
FULL JOIN (SELECT change_request_id,count(*) AS review_versions,(SELECT count(*) FROM change.request_item i JOIN change.review_version v ON v.review_version_id=i.review_version_id WHERE v.change_request_id=r.change_request_id) items FROM change.review_version r GROUP BY change_request_id) c USING (change_request_id)
WHERE p.review_versions IS DISTINCT FROM c.review_versions OR p.items IS DISTINCT FROM c.items;

INSERT INTO cutover_mismatch
SELECT 'generated:question_answer:'||p.question_answer_id,p.active_stable_question_key::text,c.active_stable_question_key::text
FROM public.question_answer p JOIN change.question_answer c USING (question_answer_id)
WHERE p.active_stable_question_key IS DISTINCT FROM c.active_stable_question_key
UNION ALL
SELECT 'generated:request_item:'||p.request_item_id,p.active_stable_item_key::text,c.active_stable_item_key::text
FROM public.request_item p JOIN change.request_item c USING (request_item_id)
WHERE p.active_stable_item_key IS DISTINCT FROM c.active_stable_item_key;

SELECT check_name, public_value, change_value FROM cutover_mismatch ORDER BY check_name;

-- V2~V4 신규 칸도 값 손실 없이 옮겨졌는지 확인한다.
SELECT 'estimate_line.effort_rule' AS check_name,
       (SELECT count(*) FROM public.estimate_line WHERE effort_rule IS NOT NULL)::text AS public_value,
       (SELECT count(*) FROM change.estimate_line WHERE effort_rule IS NOT NULL)::text AS change_value
WHERE (SELECT count(*) FROM public.estimate_line WHERE effort_rule IS NOT NULL)
   IS DISTINCT FROM (SELECT count(*) FROM change.estimate_line WHERE effort_rule IS NOT NULL)
UNION ALL
SELECT 'estimate_line.billable',
       (SELECT count(*) FROM public.estimate_line WHERE billable IS DISTINCT FROM true)::text,
       (SELECT count(*) FROM change.estimate_line WHERE billable IS DISTINCT FROM true)::text
WHERE (SELECT count(*) FROM public.estimate_line WHERE billable IS DISTINCT FROM true)
   IS DISTINCT FROM (SELECT count(*) FROM change.estimate_line WHERE billable IS DISTINCT FROM true)
UNION ALL
SELECT 'proposal_version.registration_details',
       (SELECT count(*) FROM public.proposal_version WHERE registration_details IS NOT NULL)::text,
       (SELECT count(*) FROM change.proposal_version WHERE registration_details IS NOT NULL)::text
WHERE (SELECT count(*) FROM public.proposal_version WHERE registration_details IS NOT NULL)
   IS DISTINCT FROM (SELECT count(*) FROM change.proposal_version WHERE registration_details IS NOT NULL);
