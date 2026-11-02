-- 기존 DB에 한 번 수동 적용. 중복 데이터를 자동으로 삭제하지 않는다.
BEGIN;
LOCK TABLE review_version IN SHARE ROW EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM review_version
        GROUP BY change_request_id, review_version_no
        HAVING count(*) > 1
    ) THEN
        RAISE EXCEPTION 'Duplicate review version numbers exist; resolve them before adding the constraint';
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conrelid = 'review_version'::regclass
          AND conname = 'uk_review_version_cr_no'
    ) THEN
        ALTER TABLE review_version
            ADD CONSTRAINT uk_review_version_cr_no
            UNIQUE (change_request_id, review_version_no);
    END IF;
END $$;
COMMIT;
