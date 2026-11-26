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
