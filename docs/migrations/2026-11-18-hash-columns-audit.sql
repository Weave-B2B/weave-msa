-- 기존 dev RDS 컬럼 타입을 V1 baseline과 비교하는 점검 (읽기 전용, DB에 아무것도 쓰지 않는다).
-- 배경: V1은 CREATE TABLE IF NOT EXISTS라 기존 테이블의 컬럼 타입을 바꾸지 않는다.
--   ddl-auto=update로 만들어진 컬럼이 V1과 타입이 다르면 Flyway V1은 조용히 지나가고
--   Hibernate validate로 앱이 죽는다. 2026-11-18 dev RDS가 ai_analysis.input_hash를 char(64)(bpchar)로 갖고 있어
--   Schema-validation(varchar(64) 기대)에서 실패했다. V4__hash_columns_varchar64.sql이 그 7개를 varchar(64)로 맞춘다.
--
-- 사용: DB 소유 계정(weave_app)으로 실행하고 결과를 PR/인프라 채널에 남긴다.
-- 기준 파일: src/main/resources/db/migration/V1__baseline_schema.sql (이미 적용된 V1은 고치지 않는다)

-- 1) 해시·다이제스트 7개 컬럼의 실제 타입 (V4 대상)
--    기대값(V1): 전부 character varying / 64. 'is_ok'가 전부 true면 V4는 타입을 바꾸지 않고 지나간다.
--    'current_type'이 character(bpchar)면 V4가 char -> varchar(64)로 바꾼다.
select c.table_name,
       c.column_name,
       c.data_type,
       c.character_maximum_length as max_len,
       (c.data_type = 'character varying' and c.character_maximum_length = 64) as is_ok
from information_schema.columns c
where c.table_schema = 'public'
  and (c.table_name, c.column_name) in (
        ('ai_analysis', 'input_hash'),
        ('file_object', 'sha256'),
        ('request_source', 'source_content_hash'),
        ('review_version', 'review_content_hash'),
        ('proposal_version', 'proposal_content_hash'),
        ('internal_approval', 'approved_content_hash'),
        ('run_operation', 'request_digest'))
order by 1, 2;
-- 컬럼이 아예 없으면(0 rows) V1이 아래 누락 점검대로 만들지만 타입은 V4가 맞춘다.

-- 2) V4가 값을 잃지 않는지: 64자를 넘는 값이 있는지 (전부 0이어야 한다)
--    PostgreSQL의 USING "컬럼"::varchar(64)는 64자 초과 값을 조용히 잘라낸다.
--    해시·다이제스트는 원래 64자 hex라 0건이 정상이다. 0건이 아니면 V4 배포 전에 원인을 확인한다.
select 'ai_analysis.input_hash' as column_ref, count(*) filter (where length(input_hash) > 64) as over_64 from public.ai_analysis
union all
select 'file_object.sha256', count(*) filter (where length(sha256) > 64) from public.file_object
union all
select 'request_source.source_content_hash', count(*) filter (where length(source_content_hash) > 64) from public.request_source
union all
select 'review_version.review_content_hash', count(*) filter (where length(review_content_hash) > 64) from public.review_version
union all
select 'proposal_version.proposal_content_hash', count(*) filter (where length(proposal_content_hash) > 64) from public.proposal_version
union all
select 'internal_approval.approved_content_hash', count(*) filter (where length(approved_content_hash) > 64) from public.internal_approval
union all
select 'run_operation.request_digest', count(*) filter (where length(request_digest) > 64) from public.run_operation;

-- 3) 나머지 컬럼 타입 전수 비교 기초 자료: table.column:data_type(len) 전체 덤프
--    V1의 CREATE TABLE과 비교해 '타입·길이·NOT NULL'이 다른 컬럼을 찾는다 (docs/migrations/README.md 3절).
--    UDT(enum·배열)은 udt_name까지 출력한다.
select table_name || '.' || column_name || ':' || data_type
       || coalesce('(' || character_maximum_length || ')', '')
       || case when data_type = 'USER-DEFINED' then '(' || udt_name || ')' else '' end
       || case when is_nullable = 'NO' then ' NOT NULL' else '' end as column_def
from information_schema.columns
where table_schema = 'public'
order by 1;

-- 4) V1로도 채워지지 않는 차이: V1은 타입을 바꾸지 않으므로(IF NOT EXISTS) 위 3)의 타입 차이는 앱이 validate에서 실패한다.
--    타입 차이가 나온 컬럼은 V5 이후 새 마이그레이션의 ALTER COLUMN으로 맞춘다 (V1 수정 금지).
