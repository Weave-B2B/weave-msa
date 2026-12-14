-- Existing personal mappings remain private. Only explicit administrator opt-in enables sharing.
ALTER TABLE project_integration_mapping ADD COLUMN shared_with_project boolean NOT NULL DEFAULT false;
CREATE UNIQUE INDEX uk_project_integration_mapping_shared_jira
    ON project_integration_mapping (project_id, provider)
    WHERE shared_with_project = true AND provider = 'JIRA';
