BEGIN;

-- Empty result sets mean success. Only mismatches are returned.
CREATE TEMP TABLE cutover_mismatch (check_name text, public_value text, change_value text);
CREATE TEMP TABLE change_column_diff (table_name text, side text, column_name text);
CREATE TEMP TABLE change_row_diff (table_name text, primary_key text, different_columns text);

DO $$
DECLARE
 t text; pk_join text; pk_public text; pk_service text; pk_public_first text; pk_service_first text; diff_columns text; diff_condition text;
BEGIN
 FOREACH t IN ARRAY ARRAY['delivery_record', 'customer_response', 'change_request', 'review_version', 'request_source', 'request_item', 'question_answer', 'request_note', 'request_attachment', 'pm_judgment', 'item_evidence', 'judgment_evidence', 'estimate_line', 'estimate_calculation_snapshot', 'proposal_version', 'internal_approval', 'ai_analysis', 'change_agreement', 'agreement_item', 'mail_connection', 'mail_sender_rule', 'response_evidence', 'analysis_run', 'analysis_run_agent', 'run_coordination', 'run_input', 'run_operation', 'run_result', 'run_review_resolution'] LOOP
  INSERT INTO change_column_diff SELECT coalesce(p.table_name,s.table_name),CASE WHEN p.column_name IS NULL THEN 'service_only' ELSE 'public_only' END,coalesce(p.column_name,s.column_name)
  FROM (SELECT table_name,column_name FROM information_schema.columns WHERE table_schema='public' AND table_name=t) p FULL JOIN (SELECT table_name,column_name FROM information_schema.columns WHERE table_schema='change' AND table_name=t) s USING(table_name,column_name) WHERE p.column_name IS NULL OR s.column_name IS NULL;
  SELECT string_agg(format('p.%1$I = s.%1$I',a.attname),' AND ' ORDER BY k.ord),string_agg(format('%I',a.attname),', ' ORDER BY k.ord),string_agg(format('%I',a.attname),', ' ORDER BY k.ord),max(format('%I',a.attname)) FILTER(WHERE k.ord=1),max(format('%I',a.attname)) FILTER(WHERE k.ord=1) INTO pk_join,pk_public,pk_service,pk_public_first,pk_service_first FROM pg_index i CROSS JOIN LATERAL unnest(i.indkey) WITH ORDINALITY k(attnum,ord) JOIN pg_attribute a ON a.attrelid=i.indrelid AND a.attnum=k.attnum WHERE i.indrelid=format('public.%I',t)::regclass AND i.indisprimary;
  IF pk_join IS NULL THEN RAISE EXCEPTION 'primary key not found for public.%',t; END IF;
  SELECT string_agg(format('CASE WHEN p.%1$I IS DISTINCT FROM s.%1$I THEN %2$L END',c.column_name,c.column_name),', ' ORDER BY c.ordinal_position),string_agg(format('p.%1$I IS DISTINCT FROM s.%1$I',c.column_name,c.column_name),' OR ' ORDER BY c.ordinal_position) INTO diff_columns,diff_condition FROM information_schema.columns c WHERE c.table_schema='public' AND c.table_name=t AND EXISTS(SELECT 1 FROM information_schema.columns x WHERE x.table_schema='change' AND x.table_name=t AND x.column_name=c.column_name);
  EXECUTE format($q$ INSERT INTO change_row_diff(table_name,primary_key,different_columns) SELECT %L,CASE WHEN s.%s IS NULL THEN concat_ws('|',p.%s) ELSE concat_ws('|',s.%s) END,CASE WHEN s.%s IS NULL THEN '<missing in change>' WHEN p.%s IS NULL THEN '<missing in public>' ELSE array_to_string(array_remove(ARRAY[%s],NULL),',') END FROM public.%I p FULL JOIN change.%I s ON %s WHERE s.%s IS NULL OR p.%s IS NULL OR (%s) $q$,t,pk_service_first,pk_public,pk_service,pk_service_first,pk_public_first,diff_columns,t,t,pk_join,pk_service_first,pk_public_first,diff_condition);
 END LOOP;
END $$;
SELECT table_name,side,column_name FROM change_column_diff ORDER BY table_name,side,column_name;
SELECT table_name,primary_key,different_columns FROM change_row_diff ORDER BY table_name,primary_key;

COMMIT;
