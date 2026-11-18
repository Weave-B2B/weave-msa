-- 해시·다이제스트 컬럼 타입을 V1 baseline(varchar(64))과 일치시킨다.
--
-- 배경: dev RDS는 Flyway 도입 전 ddl-auto=update로 만들어져 해시 컬럼이 char(64)(bpchar)다.
--   V1은 CREATE TABLE IF NOT EXISTS라 기존 테이블에는 손대지 않으므로, Flyway를 적용해도 RDS 컬럼은
--   char(64)로 남았다. 엔티티는 #101에서 columnDefinition="char(64)"를 지워 varchar(64)를 기대하므로
--   Hibernate validate가 아래처럼 실패한다.
--     Schema-validation: wrong column type encountered in column [input_hash] in table [ai_analysis];
--     found [bpchar (Types#CHAR)], but expecting [varchar(64) (Types#VARCHAR)]
--
-- char(64) -> varchar(64)는 길이가 같아 값이 그대로 유지된다(char는 값을 채워 넣어 두었고, 길이를 줄이지 않는다).
-- 이미 varchar(64)인 새 DB(V1 기준)에서는 같은 타입으로의 ALTER라 데이터가 바뀌지 않는다.
--
-- USING "컬럼"::varchar(64)를 붙이는 이유: PostgreSQL은 char·text -> varchar(64) 같은
-- 텍스트 타입 변환에 묵시적 캐스팅을 해 주지 않아, USING이 없으면
--   "column ... cannot be cast automatically to type character varying(64)"
-- 로 실패한다 (실측). RDS가 char(64)가 아니라 text·varchar(>64) 등으로 다르게 만들어져 있어도
-- 이 문장 하나로 varchar(64)까지 맞춘다.
-- 단, 명시적 캐스팅은 길이를 줄일 때(text -> varchar(64), varchar(100) -> varchar(64)) 64자 초과 값을
-- 잘라서 저장한다(실측). 배포 전에 docs/migrations/2026-11-18-hash-columns-audit.sql의
-- 2)번 점검을 실행해 64자 초과 0건을 확인한다. 해시·다이제스트는 원래 64자 hex라 0건이 정상이고,
-- 0건이면 char(64) -> varchar(64)는 길이를 줄이지 않으므로 이 경로를 타지 않는다.
--
-- password_hash·refresh_token_hash는 #101 대상이 아니고 엔티티 길이도 다르므로(AppUser 100, AuthSession 64)
-- 이 파일에서 바꾸지 않는다. RDS 점검 결과가 V1과 다를 때 별도로 판단한다.
-- 점검 쿼리: docs/migrations/2026-11-18-hash-columns-audit.sql (읽기 전용)

ALTER TABLE public.ai_analysis       ALTER COLUMN input_hash            TYPE varchar(64) USING input_hash::varchar(64);
ALTER TABLE public.file_object       ALTER COLUMN sha256                TYPE varchar(64) USING sha256::varchar(64);
ALTER TABLE public.request_source    ALTER COLUMN source_content_hash   TYPE varchar(64) USING source_content_hash::varchar(64);
ALTER TABLE public.review_version    ALTER COLUMN review_content_hash   TYPE varchar(64) USING review_content_hash::varchar(64);
ALTER TABLE public.proposal_version  ALTER COLUMN proposal_content_hash TYPE varchar(64) USING proposal_content_hash::varchar(64);
ALTER TABLE public.internal_approval ALTER COLUMN approved_content_hash TYPE varchar(64) USING approved_content_hash::varchar(64);
ALTER TABLE public.run_operation     ALTER COLUMN request_digest        TYPE varchar(64) USING request_digest::varchar(64);
