-- input_hash alone cannot reproduce model input when a review version changes before it is frozen.
ALTER TABLE ai_analysis ADD COLUMN IF NOT EXISTS input_snapshot JSONB;
