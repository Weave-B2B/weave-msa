-- Existing local databases must add source columns before generated active keys.
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS retired_at timestamptz;
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS stable_item_key uuid;
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS active_stable_item_key uuid GENERATED ALWAYS AS (CASE WHEN retired_at IS NULL THEN stable_item_key ELSE NULL END) STORED;
CREATE UNIQUE INDEX IF NOT EXISTS uk_request_item_active_key ON request_item(review_version_id, active_stable_item_key);
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS retired_at timestamptz;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS stable_question_key uuid;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS active_stable_question_key uuid GENERATED ALWAYS AS (CASE WHEN retired_at IS NULL THEN stable_question_key ELSE NULL END) STORED;
CREATE UNIQUE INDEX IF NOT EXISTS uk_question_answer_active_key ON question_answer(review_version_id, active_stable_question_key);
