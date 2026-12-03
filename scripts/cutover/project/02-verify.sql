BEGIN;

-- Every query returns only mismatches. Empty result sets are the success signal.
WITH counts(table_name, public_count, project_count) AS (
    VALUES
        ('project', (SELECT count(*) FROM public.project), (SELECT count(*) FROM project.project)),
        ('job_role', (SELECT count(*) FROM public.job_role), (SELECT count(*) FROM project.job_role)),
        ('file_object', (SELECT count(*) FROM public.file_object), (SELECT count(*) FROM project.file_object)),
        ('document', (SELECT count(*) FROM public.document), (SELECT count(*) FROM project.document)),
        ('project_margin_basis', (SELECT count(*) FROM public.project_margin_basis), (SELECT count(*) FROM project.project_margin_basis)),
        ('document_review', (SELECT count(*) FROM public.document_review), (SELECT count(*) FROM project.document_review)),
        ('document_review_finding', (SELECT count(*) FROM public.document_review_finding), (SELECT count(*) FROM project.document_review_finding)),
        ('document_version', (SELECT count(*) FROM public.document_version), (SELECT count(*) FROM project.document_version)),
        ('document_chunk', (SELECT count(*) FROM public.document_chunk), (SELECT count(*) FROM project.document_chunk)),
        ('baseline', (SELECT count(*) FROM public.baseline), (SELECT count(*) FROM project.baseline)),
        ('baseline_document', (SELECT count(*) FROM public.baseline_document), (SELECT count(*) FROM project.baseline_document)),
        ('rate_card_version', (SELECT count(*) FROM public.rate_card_version), (SELECT count(*) FROM project.rate_card_version)),
        ('role_rate', (SELECT count(*) FROM public.role_rate), (SELECT count(*) FROM project.role_rate)),
        ('rate_card_import_history', (SELECT count(*) FROM public.rate_card_import_history), (SELECT count(*) FROM project.rate_card_import_history))
)
SELECT table_name, public_count, project_count FROM counts WHERE public_count <> project_count;

WITH sequence_state AS (
    SELECT CASE WHEN is_called THEN last_value + 1 ELSE last_value END AS next_revision,
           COALESCE((SELECT max(revision) FROM project.project_margin_basis), 0) AS max_revision
    FROM project.project_margin_basis_revision_seq
)
SELECT 'project_margin_basis_revision_sequence' AS check_name, next_revision, max_revision
FROM sequence_state
WHERE next_revision <= max_revision;

WITH field_mismatches(check_name, mismatches) AS (
    SELECT 'document_subtype', count(*)
    FROM public.document d JOIN project.document p USING (document_id)
    WHERE d.document_subtype IS DISTINCT FROM p.document_subtype
    UNION ALL
    SELECT 'version_note', count(*)
    FROM public.document_version d JOIN project.document_version p USING (document_version_id)
    WHERE d.version_note IS DISTINCT FROM p.version_note
    UNION ALL
    SELECT 'document_soft_delete', count(*)
    FROM public.document d JOIN project.document p USING (document_id)
    WHERE d.deleted_at IS DISTINCT FROM p.deleted_at OR d.deleted_by IS DISTINCT FROM p.deleted_by
    UNION ALL
    SELECT 'role_rate_grade', count(*)
    FROM public.role_rate d JOIN project.role_rate p USING (role_rate_id)
    WHERE d.grade IS DISTINCT FROM p.grade
)
SELECT check_name, mismatches FROM field_mismatches WHERE mismatches <> 0;

WITH id_sets(table_name, missing, extra) AS (
    SELECT 'project', (SELECT count(*) FROM (SELECT project_id FROM public.project EXCEPT SELECT project_id FROM project.project) x), (SELECT count(*) FROM (SELECT project_id FROM project.project EXCEPT SELECT project_id FROM public.project) x)
    UNION ALL SELECT 'job_role', (SELECT count(*) FROM (SELECT job_role_id FROM public.job_role EXCEPT SELECT job_role_id FROM project.job_role) x), (SELECT count(*) FROM (SELECT job_role_id FROM project.job_role EXCEPT SELECT job_role_id FROM public.job_role) x)
    UNION ALL SELECT 'file_object', (SELECT count(*) FROM (SELECT file_object_id FROM public.file_object EXCEPT SELECT file_object_id FROM project.file_object) x), (SELECT count(*) FROM (SELECT file_object_id FROM project.file_object EXCEPT SELECT file_object_id FROM public.file_object) x)
    UNION ALL SELECT 'document', (SELECT count(*) FROM (SELECT document_id FROM public.document EXCEPT SELECT document_id FROM project.document) x), (SELECT count(*) FROM (SELECT document_id FROM project.document EXCEPT SELECT document_id FROM public.document) x)
    UNION ALL SELECT 'document_version', (SELECT count(*) FROM (SELECT document_version_id FROM public.document_version EXCEPT SELECT document_version_id FROM project.document_version) x), (SELECT count(*) FROM (SELECT document_version_id FROM project.document_version EXCEPT SELECT document_version_id FROM public.document_version) x)
    UNION ALL SELECT 'document_chunk', (SELECT count(*) FROM (SELECT document_chunk_id FROM public.document_chunk EXCEPT SELECT document_chunk_id FROM project.document_chunk) x), (SELECT count(*) FROM (SELECT document_chunk_id FROM project.document_chunk EXCEPT SELECT document_chunk_id FROM public.document_chunk) x)
    UNION ALL SELECT 'baseline', (SELECT count(*) FROM (SELECT baseline_id FROM public.baseline EXCEPT SELECT baseline_id FROM project.baseline) x), (SELECT count(*) FROM (SELECT baseline_id FROM project.baseline EXCEPT SELECT baseline_id FROM public.baseline) x)
    UNION ALL SELECT 'baseline_document', (SELECT count(*) FROM (SELECT baseline_document_id FROM public.baseline_document EXCEPT SELECT baseline_document_id FROM project.baseline_document) x), (SELECT count(*) FROM (SELECT baseline_document_id FROM project.baseline_document EXCEPT SELECT baseline_document_id FROM public.baseline_document) x)
    UNION ALL SELECT 'rate_card_version', (SELECT count(*) FROM (SELECT rate_card_version_id FROM public.rate_card_version EXCEPT SELECT rate_card_version_id FROM project.rate_card_version) x), (SELECT count(*) FROM (SELECT rate_card_version_id FROM project.rate_card_version EXCEPT SELECT rate_card_version_id FROM public.rate_card_version) x)
    UNION ALL SELECT 'role_rate', (SELECT count(*) FROM (SELECT role_rate_id FROM public.role_rate EXCEPT SELECT role_rate_id FROM project.role_rate) x), (SELECT count(*) FROM (SELECT role_rate_id FROM project.role_rate EXCEPT SELECT role_rate_id FROM public.role_rate) x)
    UNION ALL SELECT 'rate_card_import_history', (SELECT count(*) FROM (SELECT import_history_id FROM public.rate_card_import_history EXCEPT SELECT import_history_id FROM project.rate_card_import_history) x), (SELECT count(*) FROM (SELECT import_history_id FROM project.rate_card_import_history EXCEPT SELECT import_history_id FROM public.rate_card_import_history) x)
)
SELECT table_name, missing, extra FROM id_sets WHERE missing <> 0 OR extra <> 0;

WITH project_counts AS (
    SELECT p.project_id,
      (SELECT count(*) FROM public.document d WHERE d.project_id = p.project_id) AS public_documents,
      (SELECT count(*) FROM project.document d WHERE d.project_id = p.project_id) AS project_documents,
      (SELECT count(*) FROM public.document_version v JOIN public.document d ON d.document_id=v.document_id WHERE d.project_id=p.project_id) AS public_versions,
      (SELECT count(*) FROM project.document_version v JOIN project.document d ON d.document_id=v.document_id WHERE d.project_id=p.project_id) AS project_versions,
      (SELECT count(*) FROM public.baseline b WHERE b.project_id=p.project_id) AS public_baselines,
      (SELECT count(*) FROM project.baseline b WHERE b.project_id=p.project_id) AS project_baselines,
      (SELECT count(*) FROM public.rate_card_version r WHERE r.project_id=p.project_id) AS public_rate_cards,
      (SELECT count(*) FROM project.rate_card_version r WHERE r.project_id=p.project_id) AS project_rate_cards
    FROM public.project p
)
SELECT * FROM project_counts WHERE public_documents<>project_documents OR public_versions<>project_versions OR public_baselines<>project_baselines OR public_rate_cards<>project_rate_cards;

WITH active AS (
 SELECT (SELECT count(*) FROM public.baseline WHERE baseline_status='ACTIVE') public_count,
        (SELECT count(*) FROM project.baseline WHERE baseline_status='ACTIVE') project_count
)
SELECT 'active_baselines' check_name, public_count, project_count FROM active WHERE public_count<>project_count;
CREATE TEMP TABLE IF NOT EXISTS project_column_diff(table_name text, side text, column_name text);
CREATE TEMP TABLE IF NOT EXISTS project_row_diff(table_name text, primary_key text, different_columns text);
DO $$
DECLARE
 t text; pk_join text; pk_public text; pk_service text; pk_public_first text; pk_service_first text; diff_columns text; diff_condition text;
BEGIN
 FOREACH t IN ARRAY ARRAY['project', 'job_role', 'file_object', 'document', 'document_version', 'document_chunk', 'baseline', 'baseline_document', 'rate_card_version', 'role_rate', 'rate_card_import_history', 'project_margin_basis', 'document_review', 'document_review_finding'] LOOP
  INSERT INTO project_column_diff SELECT coalesce(p.table_name,s.table_name),CASE WHEN p.column_name IS NULL THEN 'service_only' ELSE 'public_only' END,coalesce(p.column_name,s.column_name)
  FROM (SELECT table_name,column_name FROM information_schema.columns WHERE table_schema='public' AND table_name=t) p FULL JOIN (SELECT table_name,column_name FROM information_schema.columns WHERE table_schema='project' AND table_name=t) s USING(table_name,column_name) WHERE p.column_name IS NULL OR s.column_name IS NULL;
  SELECT string_agg(format('p.%1$I = s.%1$I',a.attname),' AND ' ORDER BY k.ord),string_agg(format('%I',a.attname),', ' ORDER BY k.ord),string_agg(format('%I',a.attname),', ' ORDER BY k.ord),max(format('%I',a.attname)) FILTER(WHERE k.ord=1),max(format('%I',a.attname)) FILTER(WHERE k.ord=1) INTO pk_join,pk_public,pk_service,pk_public_first,pk_service_first FROM pg_index i CROSS JOIN LATERAL unnest(i.indkey) WITH ORDINALITY k(attnum,ord) JOIN pg_attribute a ON a.attrelid=i.indrelid AND a.attnum=k.attnum WHERE i.indrelid=format('public.%I',t)::regclass AND i.indisprimary;
  IF pk_join IS NULL THEN RAISE EXCEPTION 'primary key not found for public.%',t; END IF;
  SELECT string_agg(format('CASE WHEN p.%1$I IS DISTINCT FROM s.%1$I THEN %2$L END',c.column_name,c.column_name),', ' ORDER BY c.ordinal_position),string_agg(format('p.%1$I IS DISTINCT FROM s.%1$I',c.column_name,c.column_name),' OR ' ORDER BY c.ordinal_position) INTO diff_columns,diff_condition FROM information_schema.columns c WHERE c.table_schema='public' AND c.table_name=t AND EXISTS(SELECT 1 FROM information_schema.columns x WHERE x.table_schema='project' AND x.table_name=t AND x.column_name=c.column_name);
  EXECUTE format($q$ INSERT INTO project_row_diff(table_name,primary_key,different_columns) SELECT %L,CASE WHEN s.%s IS NULL THEN concat_ws('|',p.%s) ELSE concat_ws('|',s.%s) END,CASE WHEN s.%s IS NULL THEN '<missing in project>' WHEN p.%s IS NULL THEN '<missing in public>' ELSE array_to_string(array_remove(ARRAY[%s],NULL),',') END FROM public.%I p FULL JOIN project.%I s ON %s WHERE s.%s IS NULL OR p.%s IS NULL OR (%s) $q$,t,pk_service_first,pk_public,pk_service,pk_service_first,pk_public_first,diff_columns,t,t,pk_join,pk_service_first,pk_public_first,diff_condition);
 END LOOP;
END $$;
-- Only the local migration wrapper may allow the new MSA-only default column.
-- The row comparison above still checks every shared column, and all migrated
-- legacy project rates must keep is_project_override=false.
\if :{?local_msa_extras}
DO $$
BEGIN
 IF EXISTS (SELECT 1 FROM project_column_diff WHERE table_name='rate_card_version' AND side='service_only' AND column_name='is_project_override') THEN
   IF NOT EXISTS (SELECT 1 FROM project.rate_card_version WHERE is_project_override IS DISTINCT FROM false) THEN
     DELETE FROM project_column_diff WHERE table_name='rate_card_version' AND side='service_only' AND column_name='is_project_override';
   END IF;
 END IF;
END $$;
\endif
SELECT table_name,side,column_name FROM project_column_diff ORDER BY table_name,side,column_name;
SELECT table_name,primary_key,different_columns FROM project_row_diff ORDER BY table_name,primary_key;

COMMIT;
