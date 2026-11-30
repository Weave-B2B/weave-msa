-- 모놀리스 V12 반영.
ALTER TABLE estimate_line ADD COLUMN billable boolean NOT NULL DEFAULT true;
