ALTER TABLE role_rate
    ADD COLUMN grade varchar(16) NOT NULL DEFAULT 'UNSPECIFIED',
    ADD CONSTRAINT role_rate_grade_check
        CHECK (grade IN ('UNSPECIFIED', 'JUNIOR', 'MID', 'SENIOR')),
    ADD CONSTRAINT role_rate_version_role_grade_unique
        UNIQUE (rate_card_version_id, job_role_id, grade);
