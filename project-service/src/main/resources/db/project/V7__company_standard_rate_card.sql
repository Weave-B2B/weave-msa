CREATE TABLE company_rate_card_lock (company_id uuid PRIMARY KEY);
CREATE TABLE company_rate_card_version (
    id uuid PRIMARY KEY, company_id uuid NOT NULL, version_no integer NOT NULL,
    effective_date date NOT NULL, hours_per_md numeric(10,2) NOT NULL,
    currency varchar(3) NOT NULL, source_sha256 varchar(64) NOT NULL,
    normalized_hash varchar(64) NOT NULL, operation_id varchar(100) NOT NULL,
    created_by uuid NOT NULL, created_at timestamptz NOT NULL,
    UNIQUE(company_id, version_no), UNIQUE(company_id, operation_id)
);
CREATE TABLE company_rate_card_row (
    version_id uuid NOT NULL REFERENCES company_rate_card_version(id),
    role_code varchar(30) NOT NULL, grade varchar(16) NOT NULL,
    display_name varchar(255) NOT NULL, internal_rate numeric(18,2) NOT NULL,
    selling_rate numeric(18,2) NOT NULL,
    PRIMARY KEY(version_id, role_code, grade)
);
