-- Optional creation-form description. Existing projects retain NULL.
ALTER TABLE project.project ADD COLUMN project_description text;
ALTER TABLE project.project ADD CONSTRAINT project_description_length_check
    CHECK (project_description IS NULL OR char_length(project_description) <= 5000);
