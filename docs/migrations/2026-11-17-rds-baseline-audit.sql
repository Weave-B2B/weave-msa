-- 기존 dev RDS용 "V1 = 현재 스키마 전체" 점검 (읽기 전용, DB에 아무것도 쓰지 않는다).
-- 앱을 배포하기 전에 DB 소유 계정(weave_app)으로 실행하고 결과를 PR/인프라 채널에 남긴다.
-- 기준: src/main/resources/db/migration/V1__baseline_schema.sql (테이블 53개, 소유자 weave_app)
-- V1은 "없으면 만들기" DDL이라 차이가 있어도 기동은 되지만, 빠진 컬럼·다른 타입은 validate에서 실패한다.

-- 1) 테이블 개수: 53, flyway_schema_history 는 없어야 한다 (있으면 이미 Flyway 초기화된 DB)
select count(*) filter (where table_name <> 'flyway_schema_history') as baseline_tables,
       count(*) filter (where table_name = 'flyway_schema_history') as flyway_tables
from information_schema.tables
where table_schema = 'public' and table_type = 'BASE TABLE';

-- 2) 아래 목록(53개)과 public 테이블이 정확히 같은지 비교
select string_agg(table_name, ', ' order by table_name) as public_tables
from information_schema.tables
where table_schema = 'public' and table_type = 'BASE TABLE'
  and table_name <> 'flyway_schema_history';
-- 기대값: acceptance_evidence, acceptance_record, actual_effort, agreement_item, ai_analysis,
--   analysis_run, analysis_run_agent, app_user, audit_event, auth_session, baseline, baseline_document,
--   billing_candidate, billing_condition, billing_evidence, billing_record, change_agreement,
--   change_request, company, company_member, customer_response, delivery_record, document,
--   document_chunk, document_version, estimate_line, execution, execution_status_history, file_object,
--   internal_approval, invoice_draft, invoice_item, item_evidence, job_role, judgment_evidence,
--   pm_judgment, project, project_member, proposal_version, question_answer, rate_card_version,
--   request_attachment, request_item, request_note, request_source, response_evidence, review_version,
--   role_rate, run_coordination, run_input, run_operation, run_result, run_review_resolution

-- 3) 테이블 소유자: 전부 weave_app 이어야 한다
select tableowner, count(*)
from pg_tables
where schemaname = 'public' and tablename <> 'flyway_schema_history'
group by tableowner;

-- 4) 컬럼: table_name.column_name. data_type 순서로 정렬해 V1 파일의 CREATE TABLE과 비교한다
select table_name || '.' || column_name || ':' || data_type as column_def
from information_schema.columns
where table_schema = 'public'
order by 1;

-- 5) db/manual 로 반영된 변경이 실제 DB에 있는지 확인 (없으면 V2가 먼저 실행되도록 아래를 V2로 옮긴다)
select 'company.usage_purpose' as item, count(*) > 0 as ok
from information_schema.columns where table_schema = 'public' and table_name = 'company' and column_name = 'usage_purpose'
union all
select 'app_user.password_hash', count(*) > 0
from information_schema.columns where table_schema = 'public' and table_name = 'app_user' and column_name = 'password_hash'
union all
select 'document_chunk.heading', count(*) > 0
from information_schema.columns where table_schema = 'public' and table_name = 'document_chunk' and column_name = 'heading'
union all
select 'ai_analysis.input_snapshot', count(*) > 0
from information_schema.columns where table_schema = 'public' and table_name = 'ai_analysis' and column_name = 'input_snapshot'
union all
select 'change_request.lock_version', count(*) > 0
from information_schema.columns where table_schema = 'public' and table_name = 'change_request' and column_name = 'lock_version'
union all
select 'review_version.item_revision', count(*) > 0
from information_schema.columns where table_schema = 'public' and table_name = 'review_version' and column_name = 'item_revision'
union all
select 'request_item.active_stable_item_key', count(*) > 0
from information_schema.columns where table_schema = 'public' and table_name = 'request_item' and column_name = 'active_stable_item_key'
union all
select 'estimate_line.linked_item_ids', count(*) > 0
from information_schema.columns where table_schema = 'public' and table_name = 'estimate_line' and column_name = 'linked_item_ids'
union all
select 'analysis_run.state_revision', count(*) > 0
from information_schema.columns where table_schema = 'public' and table_name = 'analysis_run' and column_name = 'state_revision'
union all
select 'run_coordination table', count(*) > 0
from information_schema.tables where table_schema = 'public' and table_name = 'run_coordination';

-- 6) 제약 (V1의 제약이 전부 있는지 확인. PK 53, UNIQUE 28, FK 44)
select conrelid::regclass as table_name, conname, contype
from pg_constraint
where connamespace = 'public'::regnamespace
order by 1, 2;
