-- 수집 메일 의도 분류 결과 (#85). 변경요청이 아니면 progress_status = 'DISMISSED' (목록·집계 기본 제외)
ALTER TABLE change_request ADD COLUMN intake_intent varchar(30);
ALTER TABLE change_request ADD COLUMN intake_confidence double precision;
ALTER TABLE change_request ADD COLUMN intake_reason varchar(500);
ALTER TABLE change_request ADD COLUMN intake_review_required boolean NOT NULL DEFAULT false;
