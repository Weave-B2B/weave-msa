-- 기준선 AI 추천: 문서마다 넣은 근거 한 줄을 남긴다 (weave-frontend/docs/baseline-ai-recommend.md 2.2)
-- 기준선 전체 근거는 기존 baseline.change_reason에 남긴다
ALTER TABLE baseline_document ADD COLUMN IF NOT EXISTS selection_reason varchar(500);
