-- 요청 항목의 고객 의도 (#127, AI #183). 기존 행은 NULL = 이전 기준으로 분석된 항목
ALTER TABLE request_item ADD COLUMN intent VARCHAR(30);
