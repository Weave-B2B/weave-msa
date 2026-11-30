BEGIN;

-- Every query returns only mismatches. An empty result set is the success signal.
WITH counts(table_name, public_count, identity_count) AS (
    VALUES
        ('app_user', (SELECT count(*) FROM public.app_user), (SELECT count(*) FROM identity.app_user)),
        ('company', (SELECT count(*) FROM public.company), (SELECT count(*) FROM identity.company)),
        ('company_member', (SELECT count(*) FROM public.company_member), (SELECT count(*) FROM identity.company_member)),
        ('project_member', (SELECT count(*) FROM public.project_member), (SELECT count(*) FROM identity.project_member)),
        ('auth_session', (SELECT count(*) FROM public.auth_session), (SELECT count(*) FROM identity.auth_session)),
        ('email_verification', (SELECT count(*) FROM public.email_verification), (SELECT count(*) FROM identity.email_verification)),
        ('password_reset_token', (SELECT count(*) FROM public.password_reset_token), (SELECT count(*) FROM identity.password_reset_token)),
        ('audit_event', (SELECT count(*) FROM public.audit_event), (SELECT count(*) FROM identity.audit_event))
)
SELECT table_name, public_count, identity_count
FROM counts
WHERE public_count <> identity_count;

WITH active_sessions AS (
    SELECT
        (SELECT count(*) FROM public.auth_session WHERE revoked_at IS NULL AND expires_at > now()) AS public_count,
        (SELECT count(*) FROM identity.auth_session WHERE revoked_at IS NULL AND expires_at > now()) AS identity_count
)
SELECT 'active_sessions' AS check_name, public_count, identity_count
FROM active_sessions
WHERE public_count <> identity_count;

WITH membership_counts AS (
    SELECT c.company_id, c.company_name,
           (SELECT count(*) FROM public.company_member m WHERE m.company_id = c.company_id AND m.member_status = 'ACTIVE') AS public_count,
           (SELECT count(*) FROM identity.company_member m WHERE m.company_id = c.company_id AND m.member_status = 'ACTIVE') AS identity_count
    FROM public.company c
)
SELECT 'company_active_members' AS check_name, company_id, company_name, public_count, identity_count
FROM membership_counts
WHERE public_count <> identity_count;

WITH project_counts AS (
    SELECT p.project_id,
           (SELECT count(*) FROM public.project_member m WHERE m.project_id = p.project_id AND m.removed_at IS NULL) AS public_count,
           (SELECT count(*) FROM identity.project_member m WHERE m.project_id = p.project_id AND m.removed_at IS NULL) AS identity_count
    FROM (SELECT DISTINCT project_id FROM public.project_member) p
)
SELECT 'project_members' AS check_name, project_id, public_count, identity_count
FROM project_counts
WHERE public_count <> identity_count;

WITH id_sets AS (
    SELECT 'app_user' AS table_name, (SELECT count(*) FROM (SELECT user_id FROM public.app_user EXCEPT SELECT user_id FROM identity.app_user) x) AS missing, (SELECT count(*) FROM (SELECT user_id FROM identity.app_user EXCEPT SELECT user_id FROM public.app_user) x) AS extra
    UNION ALL SELECT 'company', (SELECT count(*) FROM (SELECT company_id FROM public.company EXCEPT SELECT company_id FROM identity.company) x), (SELECT count(*) FROM (SELECT company_id FROM identity.company EXCEPT SELECT company_id FROM public.company) x)
    UNION ALL SELECT 'company_member', (SELECT count(*) FROM (SELECT company_member_id FROM public.company_member EXCEPT SELECT company_member_id FROM identity.company_member) x), (SELECT count(*) FROM (SELECT company_member_id FROM identity.company_member EXCEPT SELECT company_member_id FROM public.company_member) x)
    UNION ALL SELECT 'project_member', (SELECT count(*) FROM (SELECT project_member_id FROM public.project_member EXCEPT SELECT project_member_id FROM identity.project_member) x), (SELECT count(*) FROM (SELECT project_member_id FROM identity.project_member EXCEPT SELECT project_member_id FROM public.project_member) x)
    UNION ALL SELECT 'auth_session', (SELECT count(*) FROM (SELECT session_id FROM public.auth_session EXCEPT SELECT session_id FROM identity.auth_session) x), (SELECT count(*) FROM (SELECT session_id FROM identity.auth_session EXCEPT SELECT session_id FROM public.auth_session) x)
)
SELECT table_name, missing, extra FROM id_sets WHERE missing <> 0 OR extra <> 0;
CREATE TEMP TABLE IF NOT EXISTS identity_column_diff(table_name text, side text, column_name text);
CREATE TEMP TABLE IF NOT EXISTS identity_row_diff(table_name text, primary_key text, different_columns text);
DO $$
DECLARE
 t text; pk_join text; pk_public text; pk_service text; pk_public_first text; pk_service_first text; diff_columns text; diff_condition text;
BEGIN
 FOREACH t IN ARRAY ARRAY['app_user', 'company', 'company_member', 'project_member', 'auth_session', 'email_verification', 'password_reset_token', 'audit_event'] LOOP
  INSERT INTO identity_column_diff SELECT coalesce(p.table_name,s.table_name),CASE WHEN p.column_name IS NULL THEN 'service_only' ELSE 'public_only' END,coalesce(p.column_name,s.column_name)
  FROM (SELECT table_name,column_name FROM information_schema.columns WHERE table_schema='public' AND table_name=t) p FULL JOIN (SELECT table_name,column_name FROM information_schema.columns WHERE table_schema='identity' AND table_name=t) s USING(table_name,column_name) WHERE p.column_name IS NULL OR s.column_name IS NULL;
  SELECT string_agg(format('p.%1$I = s.%1$I',a.attname),' AND ' ORDER BY k.ord),string_agg(format('%I',a.attname),', ' ORDER BY k.ord),string_agg(format('%I',a.attname),', ' ORDER BY k.ord),max(format('%I',a.attname)) FILTER(WHERE k.ord=1),max(format('%I',a.attname)) FILTER(WHERE k.ord=1) INTO pk_join,pk_public,pk_service,pk_public_first,pk_service_first FROM pg_index i CROSS JOIN LATERAL unnest(i.indkey) WITH ORDINALITY k(attnum,ord) JOIN pg_attribute a ON a.attrelid=i.indrelid AND a.attnum=k.attnum WHERE i.indrelid=format('public.%I',t)::regclass AND i.indisprimary;
  IF pk_join IS NULL THEN RAISE EXCEPTION 'primary key not found for public.%',t; END IF;
  SELECT string_agg(format('CASE WHEN p.%1$I IS DISTINCT FROM s.%1$I THEN %2$L END',c.column_name,c.column_name),', ' ORDER BY c.ordinal_position),string_agg(format('p.%1$I IS DISTINCT FROM s.%1$I',c.column_name,c.column_name),' OR ' ORDER BY c.ordinal_position) INTO diff_columns,diff_condition FROM information_schema.columns c WHERE c.table_schema='public' AND c.table_name=t AND EXISTS(SELECT 1 FROM information_schema.columns x WHERE x.table_schema='identity' AND x.table_name=t AND x.column_name=c.column_name);
  EXECUTE format($q$ INSERT INTO identity_row_diff(table_name,primary_key,different_columns) SELECT %L,CASE WHEN s.%s IS NULL THEN concat_ws('|',p.%s) ELSE concat_ws('|',s.%s) END,CASE WHEN s.%s IS NULL THEN '<missing in identity>' WHEN p.%s IS NULL THEN '<missing in public>' ELSE array_to_string(array_remove(ARRAY[%s],NULL),',') END FROM public.%I p FULL JOIN identity.%I s ON %s WHERE s.%s IS NULL OR p.%s IS NULL OR (%s) $q$,t,pk_service_first,pk_public,pk_service,pk_service_first,pk_public_first,diff_columns,t,t,pk_join,pk_service_first,pk_public_first,diff_condition);
 END LOOP;
END $$;
SELECT table_name,side,column_name FROM identity_column_diff ORDER BY table_name,side,column_name;
SELECT table_name,primary_key,different_columns FROM identity_row_diff ORDER BY table_name,primary_key;

COMMIT;
