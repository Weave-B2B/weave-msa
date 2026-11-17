-- function 항목의 하위 분류(feature_add·feature_change·ui_content·non_functional). 그 외 유형과 기존 행은 NULL
ALTER TABLE request_item ADD COLUMN IF NOT EXISTS change_kind varchar(30);
