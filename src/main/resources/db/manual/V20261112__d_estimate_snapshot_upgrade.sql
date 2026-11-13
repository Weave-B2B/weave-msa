-- Run after V20261112__d_estimate_tables.sql. Safe for existing and fresh schemas.
-- No prior estimate/approval rows are removed.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = current_schema()
               AND table_name = 'internal_approval' AND column_name = 'approval_requester_id')
       AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = current_schema()
               AND table_name = 'internal_approval' AND column_name = 'requester_member_id') THEN
        ALTER TABLE internal_approval RENAME COLUMN approval_requester_id TO requester_member_id;
    END IF;
    IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = current_schema()
               AND table_name = 'internal_approval' AND column_name = 'approval_decided_by')
       AND NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = current_schema()
               AND table_name = 'internal_approval' AND column_name = 'company_member_id') THEN
        ALTER TABLE internal_approval RENAME COLUMN approval_decided_by TO company_member_id;
    END IF;
END $$;
ALTER TABLE estimate_line ADD COLUMN IF NOT EXISTS shared_work_key VARCHAR(120);
ALTER TABLE estimate_line ALTER COLUMN shared_work_key TYPE VARCHAR(120);
ALTER TABLE estimate_line ADD COLUMN IF NOT EXISTS linked_item_ids JSONB;
UPDATE estimate_line SET linked_item_ids = jsonb_build_array(request_item_id::text)
 WHERE linked_item_ids IS NULL OR linked_item_ids = '[]'::jsonb;
ALTER TABLE estimate_line ALTER COLUMN linked_item_ids SET DEFAULT '[]'::jsonb;
ALTER TABLE estimate_line ALTER COLUMN linked_item_ids SET NOT NULL;
ALTER TABLE estimate_line ALTER COLUMN created_by DROP NOT NULL;
ALTER TABLE internal_approval ALTER COLUMN approved_content_hash TYPE CHAR(64);
ALTER TABLE internal_approval ALTER COLUMN approved_content_hash DROP NOT NULL;
ALTER TABLE internal_approval ALTER COLUMN approval_decided_at DROP NOT NULL;
-- Historic secondary links stored only in assumptions cannot be inferred safely here.
-- Reconcile those old rows using their original Agent 3 run_result before partial re-estimation.

-- Preserve approval history while allowing exactly one active approval per proposal.
DO $$
DECLARE constraint_row record;
BEGIN
    FOR constraint_row IN
        SELECT c.conname FROM pg_constraint c
        WHERE c.conrelid = 'internal_approval'::regclass AND c.contype = 'u'
          AND pg_get_constraintdef(c.oid) = 'UNIQUE (proposal_version_id)'
    LOOP
        EXECUTE format('ALTER TABLE internal_approval DROP CONSTRAINT %I', constraint_row.conname);
    END LOOP;
END $$;
CREATE UNIQUE INDEX IF NOT EXISTS uk_internal_approval_active ON internal_approval(proposal_version_id)
 WHERE internal_approval_status = 'APPROVED';
