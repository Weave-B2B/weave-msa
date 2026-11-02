-- CR-09·CR-14 SQL 적용 후, 새 CR-15 코드를 실행하기 전에 기존 DB에 적용한다.
BEGIN;
ALTER TABLE review_version ADD COLUMN IF NOT EXISTS question_revision bigint NOT NULL DEFAULT 0;
UPDATE review_version SET question_revision = 0 WHERE question_revision IS NULL;
ALTER TABLE review_version ALTER COLUMN question_revision SET DEFAULT 0;
ALTER TABLE review_version ALTER COLUMN question_revision SET NOT NULL;
LOCK TABLE question_answer IN SHARE ROW EXCLUSIVE MODE;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS stable_question_key uuid;
UPDATE question_answer SET stable_question_key = question_answer_id WHERE stable_question_key IS NULL;
ALTER TABLE question_answer ALTER COLUMN stable_question_key SET NOT NULL;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS previous_question_answer_id uuid;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS created_by uuid;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS answered_by uuid;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS retired_at timestamptz;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS retired_by uuid;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS retirement_reason text;
ALTER TABLE question_answer ADD COLUMN IF NOT EXISTS active_stable_question_key uuid
    GENERATED ALWAYS AS (CASE WHEN retired_at IS NULL THEN stable_question_key ELSE NULL END) STORED;
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM question_answer WHERE retired_at IS NULL
        GROUP BY review_version_id, stable_question_key HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'Duplicate active question keys exist; resolve before migration';
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conrelid = 'question_answer'::regclass
          AND conname = 'uk_question_answer_active_key'
    ) THEN
        ALTER TABLE question_answer ADD CONSTRAINT uk_question_answer_active_key
            UNIQUE (review_version_id, active_stable_question_key);
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conrelid = 'question_answer'::regclass
          AND conname = 'fk_question_answer_previous'
    ) THEN
        ALTER TABLE question_answer ADD CONSTRAINT fk_question_answer_previous
            FOREIGN KEY (previous_question_answer_id) REFERENCES question_answer(question_answer_id);
    END IF;
END $$;
COMMIT;
