CREATE TABLE project_rate_card_direct_import (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES project(project_id),
    company_id uuid NOT NULL,
    operation_id varchar(100) NOT NULL,
    source_sha256 varchar(64) NOT NULL,
    normalized_hash varchar(64) NOT NULL,
    source_xlsx bytea NOT NULL,
    rate_card_version_id uuid NOT NULL REFERENCES rate_card_version(rate_card_version_id),
    created_by uuid NOT NULL,
    created_at timestamptz NOT NULL,
    UNIQUE(project_id, operation_id)
);
