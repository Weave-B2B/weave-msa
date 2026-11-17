-- function 항목의 하위 분류(feature_add·feature_change·ui_content·non_functional). 그 외 유형과 기존 행은 NULL
-- (db/manual/V20261116__b_request_item_change_kind.sql 를 이미 수동 적용한 DB도 있으므로 IF NOT EXISTS)
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS change_kind varchar(30);
