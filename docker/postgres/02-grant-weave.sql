-- 대상 데이터베이스마다 관리 계정으로 실행한다.
-- 서비스 계정은 자기 스키마만 소유하고, weave_cutover는 public 읽기와 서비스 스키마 DML만 가진다.

CREATE SCHEMA IF NOT EXISTS identity AUTHORIZATION identity_app;
CREATE SCHEMA IF NOT EXISTS project AUTHORIZATION project_app;
CREATE SCHEMA IF NOT EXISTS change AUTHORIZATION change_app;
CREATE SCHEMA IF NOT EXISTS billing AUTHORIZATION billing_app;

ALTER SCHEMA identity OWNER TO identity_app;
ALTER SCHEMA project OWNER TO project_app;
ALTER SCHEMA change OWNER TO change_app;
ALTER SCHEMA billing OWNER TO billing_app;

DO $$
DECLARE
    item record;
    object record;
BEGIN
    FOR item IN
        SELECT * FROM (VALUES
            ('identity', 'identity_app'),
            ('project', 'project_app'),
            ('change', 'change_app'),
            ('billing', 'billing_app')
        ) AS schemas(schema_name, owner_name)
    LOOP
        FOR object IN
            SELECT c.relname, c.relkind
            FROM pg_class c
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = item.schema_name
              AND c.relkind IN ('r', 'p', 'v', 'm')
              AND c.relowner <> item.owner_name::regrole
        LOOP
            IF object.relkind IN ('r', 'p') THEN
                EXECUTE format('ALTER TABLE %I.%I OWNER TO %I', item.schema_name, object.relname, item.owner_name);
            ELSIF object.relkind = 'v' THEN
                EXECUTE format('ALTER VIEW %I.%I OWNER TO %I', item.schema_name, object.relname, item.owner_name);
            ELSE
                EXECUTE format('ALTER MATERIALIZED VIEW %I.%I OWNER TO %I', item.schema_name, object.relname, item.owner_name);
            END IF;
        END LOOP;

        FOR object IN
            SELECT c.relname
            FROM pg_class c
            JOIN pg_namespace n ON n.oid = c.relnamespace
            WHERE n.nspname = item.schema_name
              AND c.relkind = 'S'
              AND c.relowner <> item.owner_name::regrole
              AND NOT EXISTS (
                  SELECT 1 FROM pg_depend d
                  WHERE d.classid = 'pg_class'::regclass
                    AND d.objid = c.oid
                    AND d.deptype = 'a'
              )
        LOOP
            EXECUTE format('ALTER SEQUENCE %I.%I OWNER TO %I', item.schema_name, object.relname, item.owner_name);
        END LOOP;
    END LOOP;
END $$;

REVOKE ALL ON SCHEMA identity, project, change, billing FROM PUBLIC;
GRANT USAGE ON SCHEMA identity TO identity_app;
GRANT USAGE ON SCHEMA project TO project_app;
GRANT USAGE ON SCHEMA change TO change_app;
GRANT USAGE ON SCHEMA billing TO billing_app;

REVOKE ALL ON ALL TABLES IN SCHEMA identity, project, change, billing FROM PUBLIC;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA identity, project, change, billing FROM PUBLIC;

GRANT USAGE ON SCHEMA public TO weave_cutover;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO weave_cutover;
ALTER DEFAULT PRIVILEGES IN SCHEMA public
  GRANT SELECT ON TABLES TO weave_cutover;

GRANT USAGE ON SCHEMA identity, project, change, billing TO weave_cutover;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA identity, project, change, billing TO weave_cutover;
GRANT USAGE, SELECT, UPDATE ON ALL SEQUENCES IN SCHEMA identity, project, change, billing TO weave_cutover;

ALTER DEFAULT PRIVILEGES FOR ROLE identity_app IN SCHEMA identity
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO weave_cutover;
ALTER DEFAULT PRIVILEGES FOR ROLE identity_app IN SCHEMA identity
  GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO weave_cutover;
ALTER DEFAULT PRIVILEGES FOR ROLE project_app IN SCHEMA project
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO weave_cutover;
ALTER DEFAULT PRIVILEGES FOR ROLE project_app IN SCHEMA project
  GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO weave_cutover;
ALTER DEFAULT PRIVILEGES FOR ROLE change_app IN SCHEMA change
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO weave_cutover;
ALTER DEFAULT PRIVILEGES FOR ROLE change_app IN SCHEMA change
  GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO weave_cutover;
ALTER DEFAULT PRIVILEGES FOR ROLE billing_app IN SCHEMA billing
  GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO weave_cutover;
ALTER DEFAULT PRIVILEGES FOR ROLE billing_app IN SCHEMA billing
  GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO weave_cutover;
