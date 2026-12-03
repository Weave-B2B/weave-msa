ALTER TABLE rate_card_version ADD COLUMN is_project_override boolean NOT NULL DEFAULT false;
CREATE TABLE effective_rate_card_snapshot (
    id uuid PRIMARY KEY, project_id uuid NOT NULL, company_version_id uuid NOT NULL REFERENCES company_rate_card_version(id),
    project_version_id uuid REFERENCES rate_card_version(rate_card_version_id), version_no integer NOT NULL,
    effective_date date NOT NULL, hours_per_md numeric(10,2) NOT NULL, currency varchar(3) NOT NULL,
    created_at timestamptz NOT NULL, created_by uuid NOT NULL
);
CREATE UNIQUE INDEX effective_rate_card_pair ON effective_rate_card_snapshot
    (project_id, company_version_id, COALESCE(project_version_id, '00000000-0000-0000-0000-000000000000'::uuid));
CREATE TABLE effective_rate_card_row (
    id uuid PRIMARY KEY, snapshot_id uuid NOT NULL REFERENCES effective_rate_card_snapshot(id),
    job_role_id uuid NOT NULL, role_code varchar(50) NOT NULL, grade varchar(16) NOT NULL,
    display_name varchar(255) NOT NULL, internal_rate numeric(18,2) NOT NULL, selling_rate numeric(18,2) NOT NULL,
    source varchar(16) NOT NULL, UNIQUE(snapshot_id, role_code, grade)
);
