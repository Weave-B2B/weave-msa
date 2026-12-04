CREATE TABLE project_member_preference (
    project_preference_id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    project_id uuid NOT NULL REFERENCES project(project_id) ON DELETE CASCADE,
    company_member_id uuid NOT NULL,
    favorite boolean NOT NULL DEFAULT false,
    last_viewed_at timestamptz,
    CONSTRAINT uk_project_preference_member UNIQUE (project_id, company_member_id)
);
CREATE INDEX ix_project_preference_member ON project_member_preference(company_member_id);
