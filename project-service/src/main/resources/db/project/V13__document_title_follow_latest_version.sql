-- 새 버전을 올려도 문서 이름이 첫 파일 이름(…-v1.0)으로 남아 화면마다 이름이 달랐던 문서를 최신 버전 파일 이름으로 맞춘다.
-- 이름 끝에 버전 표기가 있고, 버전 표기만 다른 같은 문서일 때만 바꾼다 (사람이 정한 이름은 그대로).
WITH latest AS (
    SELECT DISTINCT ON (v.document_id) v.document_id,
           regexp_replace(f.original_filename, '\.(pdf|xlsx|docx|hwp)$', '', 'i') AS file_title
    FROM document_version v
    JOIN file_object f ON f.file_object_id = v.file_object_id
    ORDER BY v.document_id, v.document_version_no DESC
)
UPDATE document d
SET document_title = l.file_title
FROM latest l
WHERE l.document_id = d.document_id
  AND d.document_title ~* '[-_ ]?v\d+(\.\d+)*\s*(\(.*\))?$'
  AND d.document_title <> l.file_title
  AND lower(trim(regexp_replace(regexp_replace(d.document_title, '\s*\(.*?\)\s*', '', 'g'), '[-_ ]?v\d+(\.\d+)*$', '', 'i')))
    = lower(trim(regexp_replace(regexp_replace(l.file_title, '\s*\(.*?\)\s*', '', 'g'), '[-_ ]?v\d+(\.\d+)*$', '', 'i')));
