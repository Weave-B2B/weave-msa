
BEGIN;

ALTER TABLE change_request
    ADD COLUMN IF NOT EXISTS lock_version BIGINT;

UPDATE change_request
    SET lock_version = 0
    WHERE lock_version IS NULL;

ALTER TABLE change_request
    ALTER COLUMN lock_version SET DEFAULT 0,
    ALTER COLUMN lock_version SET NOT NULL;

COMMIT;