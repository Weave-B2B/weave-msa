-- Run after writes to the monolith have been stopped. This script only reads public.
BEGIN;

DO $$
DECLARE
    table_name text;
    row_count bigint;
BEGIN
    FOREACH table_name IN ARRAY ARRAY[
        'app_user', 'company', 'company_member', 'project_member',
        'auth_session', 'email_verification', 'password_reset_token', 'audit_event'
    ] LOOP
        EXECUTE format('SELECT count(*) FROM identity.%I', table_name) INTO row_count;
        IF row_count > 0 THEN
            RAISE EXCEPTION 'identity.% already contains % row(s); migration was not run', table_name, row_count;
        END IF;
    END LOOP;
END $$;

INSERT INTO identity.app_user
    (user_id, auth_subject, created_at, email, user_name, password_hash)
SELECT user_id, auth_subject, created_at, email, user_name, password_hash
FROM public.app_user;

INSERT INTO identity.company
    (company_id, company_name, created_at, usage_purpose)
SELECT company_id, company_name, created_at, usage_purpose
FROM public.company;

INSERT INTO identity.company_member
    (company_member_id, can_approve, created_at, created_by, member_email,
     member_name, member_role, member_status, company_id, user_id)
SELECT company_member_id, can_approve, created_at, created_by, member_email,
       member_name, member_role, member_status, company_id, user_id
FROM public.company_member;

INSERT INTO identity.project_member
    (project_member_id, created_at, project_id, project_role, removed_at,
     removed_by, company_member_id)
SELECT project_member_id, created_at, project_id, project_role, removed_at,
       removed_by, company_member_id
FROM public.project_member;

INSERT INTO identity.auth_session
    (session_id, created_at, expires_at, refresh_token_hash, revoked_at,
     user_email, user_id, version)
SELECT session_id, created_at, expires_at, refresh_token_hash, revoked_at,
       user_email, user_id, version
FROM public.auth_session;

INSERT INTO identity.email_verification
    (email_verification_id, email, code_hash, attempt_count, created_at,
     code_expires_at, verified_at, verification_token_hash, token_expires_at,
     consumed_at)
SELECT email_verification_id, email, code_hash, attempt_count, created_at,
       code_expires_at, verified_at, verification_token_hash, token_expires_at,
       consumed_at
FROM public.email_verification;

INSERT INTO identity.password_reset_token
    (password_reset_token_id, user_id, token_hash, created_at, expires_at, used_at)
SELECT password_reset_token_id, user_id, token_hash, created_at, expires_at, used_at
FROM public.password_reset_token;

INSERT INTO identity.audit_event
    (audit_event_id, action, actor_company_member_id, actor_user_id, company_id,
     details, occurred_at, project_id, target_id, target_type)
SELECT audit_event_id, action, actor_company_member_id, actor_user_id, company_id,
       details, occurred_at, project_id, target_id, target_type
FROM public.audit_event;

-- V1 uses UUID identifiers; there are no serial/identity sequences to advance.
COMMIT;
