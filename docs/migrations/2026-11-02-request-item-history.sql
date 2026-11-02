-- 기존 DB용. CR-14를 사용하기 전에 수동 적용한다. 새 테이블 생성에도 적용 가능하다.
-- request_item의 이력은 삭제하지 않고, 현재 항목에만 stable_item_key 중복 방지를 적용한다.
BEGIN;
LOCK TABLE request_item IN SHARE ROW EXCLUSIVE MODE;
ALTER TABLE review_version ADD COLUMN IF NOT EXISTS item_revision bigint NOT NULL DEFAULT 0;
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS retired_at timestamptz;
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS retired_by uuid;
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS retirement_reason text;
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS predecessor_item_ids jsonb NOT NULL DEFAULT '[]'::jsonb;
UPDATE review_version SET item_revision = 0 WHERE item_revision IS NULL;
ALTER TABLE review_version ALTER COLUMN item_revision SET DEFAULT 0;
ALTER TABLE review_version ALTER COLUMN item_revision SET NOT NULL;
UPDATE request_item SET predecessor_item_ids = '[]'::jsonb WHERE predecessor_item_ids IS NULL;
ALTER TABLE request_item ALTER COLUMN predecessor_item_ids SET DEFAULT '[]'::jsonb;
ALTER TABLE request_item ALTER COLUMN predecessor_item_ids SET NOT NULL;
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS active_stable_item_key uuid
    GENERATED ALWAYS AS (CASE WHEN retired_at IS NULL THEN stable_item_key ELSE NULL END) STORED;

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM request_item WHERE retired_at IS NULL
        GROUP BY review_version_id, stable_item_key HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'Duplicate active request item keys exist; resolve before migration';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'request_item'::regclass AND conname = 'uk_request_item_active_key'
    ) THEN
        ALTER TABLE request_item ADD CONSTRAINT uk_request_item_active_key
            UNIQUE (review_version_id, active_stable_item_key);
    END IF;
END $$;
ALTER TABLE request_item DROP CONSTRAINT IF EXISTS uk_request_item_version_key;
-- Hibernate 설정에 따라 기존 제약이 독립 인덱스로 만들어진 경우도 제거한다.
DROP INDEX IF EXISTS uk_request_item_version_key;
COMMIT;
