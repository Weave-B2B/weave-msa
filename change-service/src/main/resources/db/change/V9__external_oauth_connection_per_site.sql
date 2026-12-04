-- 사용자별 다중 Jira 사이트(cloudId) OAuth 연결 지원
ALTER TABLE external_oauth_connection
    ADD COLUMN site_id character varying(255),
    ADD COLUMN site_name character varying(255),
    ADD COLUMN site_url character varying(500);

UPDATE external_oauth_connection
SET site_id   = COALESCE(NULLIF(metadata_json -> 0 ->> 'id', ''), connection_id::text),
    site_name = metadata_json -> 0 ->> 'name',
    site_url  = metadata_json -> 0 ->> 'url'
WHERE site_id IS NULL;

ALTER TABLE external_oauth_connection
    ALTER COLUMN site_id SET NOT NULL;

ALTER TABLE external_oauth_connection
    DROP CONSTRAINT uk_external_oauth_connection_member_provider;

ALTER TABLE external_oauth_connection
    ADD CONSTRAINT uk_external_oauth_connection_member_provider_site
        UNIQUE (company_member_id, provider, site_id);
