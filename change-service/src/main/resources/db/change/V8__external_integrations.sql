-- 사용자별 외부 서비스 OAuth 연결 및 프로젝트별 연동 매핑 (WEAVE-15 후속: Jira OAuth 2.0 및 확장 가능한 외부 연동 구조)

CREATE TABLE external_oauth_connection (
    connection_id uuid NOT NULL,
    company_member_id uuid NOT NULL,
    provider character varying(30) NOT NULL,
    external_account_id character varying(255),
    account_label character varying(320),
    refresh_token_enc text NOT NULL,
    access_token_enc text,
    access_token_expires_at timestamp(6) with time zone,
    scopes text,
    connection_status character varying(30) NOT NULL,
    metadata_json jsonb,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT external_oauth_connection_pkey PRIMARY KEY (connection_id),
    CONSTRAINT uk_external_oauth_connection_member_provider UNIQUE (company_member_id, provider)
);

CREATE INDEX idx_external_oauth_connection_member ON external_oauth_connection USING btree (company_member_id);

CREATE TABLE project_integration_mapping (
    mapping_id uuid NOT NULL,
    project_id uuid NOT NULL,
    company_member_id uuid NOT NULL,
    connection_id uuid NOT NULL,
    provider character varying(30) NOT NULL,
    site_id character varying(255) NOT NULL,
    site_url character varying(500) NOT NULL,
    site_name character varying(255),
    external_project_id character varying(100) NOT NULL,
    external_project_key character varying(50) NOT NULL,
    external_project_name character varying(255),
    enabled boolean NOT NULL DEFAULT true,
    last_tested_at timestamp(6) with time zone,
    created_at timestamp(6) with time zone NOT NULL,
    updated_at timestamp(6) with time zone NOT NULL,
    CONSTRAINT project_integration_mapping_pkey PRIMARY KEY (mapping_id),
    CONSTRAINT uk_project_integration_mapping_project_member_provider UNIQUE (project_id, company_member_id, provider),
    CONSTRAINT fk_project_integration_mapping_connection FOREIGN KEY (connection_id) REFERENCES external_oauth_connection(connection_id)
);

CREATE INDEX idx_project_integration_mapping_project_member ON project_integration_mapping USING btree (project_id, company_member_id);
CREATE INDEX idx_project_integration_mapping_connection ON project_integration_mapping USING btree (connection_id);
