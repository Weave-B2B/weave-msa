-- A파트 AI 색인 청크 저장 (feat/#73). local은 ddl-auto: update로 자동 추가된다. prod(validate)는 배포 전에 실행한다.

-- AI 색인 청크는 AI가 만든 UUID를 그대로 쓰므로 DB 기본값에 기대지 않는다 (수동 청크는 서버가 UUID 발급)
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS heading VARCHAR(500);
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS page_end INTEGER;
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS line_start INTEGER;
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS line_end INTEGER;
ALTER TABLE document_chunk ADD COLUMN IF NOT EXISTS extraction_version VARCHAR(100);
