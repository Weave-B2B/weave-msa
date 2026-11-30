-- 모놀리스 V11 반영. change 스키마가 소유하므로 외부 스키마 FK는 두지 않는다.
ALTER TABLE estimate_line ADD COLUMN effort_rule jsonb;
