#!/usr/bin/env bash
# project-service 전환 로컬 리허설.
# 실제 모놀리스(weave-backend)가 만든 프로젝트·문서 데이터를 public → project로 옮긴 뒤 project-service 내부 API로 그대로 나오는지 확인한다.
#
# 실행: 레포 루트에서
#   MONOLITH_DIR=../weave-backend ./gradlew :project-service:bootJar
#   bash scripts/cutover/project/rehearsal.sh
# 필요: 로컬 Postgres 컨테이너 weave-postgres (docker compose up -d), python3, openssl
# 새 DB(project_cutover_rehearsal)를 만들어 쓰고 끝나면 지운다. 비밀키·내부 토큰은 실행 중 생성하고 출력하지 않는다.
#
# 참고: 사용자 API(/api/v1/projects/**)는 이 리허설 대상이 아니다. 프로젝트 접근 확인을 인증·조직 창구로 하는데
# project-service 단독 실행에서는 그 창구가 아직 연결 전(503 PROJECT_EXTERNAL_NOT_CONNECTED)이고,
# local 프로필은 IDENTITY_SERVICE_BASE_URL이 비어 있으면 JWT 대신 개발용 헤더만 받기 때문이다.
# 그래서 데이터 이전과 서비스 간 내부 API까지만 확인한다.
set -Eeuo pipefail
finished=0
# 호출한 쪽의 표준 입력을 읽지 않는다(아래 docker exec -i가 붙여 넣은 다음 명령 줄을 삼키지 않게). 파일·heredoc 입력은 그대로 동작한다
exec </dev/null

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
cd "$repo_root"
work_dir="$(mktemp -d)"
db_name="project_cutover_rehearsal"
pg_container="${PG_CONTAINER:-weave-postgres}"
pg_port="${PG_PORT:-5432}"
port_root=18180
port_project=18183
monolith_pid=""
project_pid=""
monolith_dir="${MONOLITH_DIR:-$repo_root/../weave-backend}"
# 남아 있는 예전 jar를 쓰지 않도록 항상 빌드한다(바뀐 게 없으면 Gradle이 바로 끝낸다).
# 모놀리스 체크아웃이 MSA 반영 기준(docs/monolith-sync.md)보다 오래되면 마이그레이션이 모자라 기동에 실패한다.
"$monolith_dir/gradlew" -p "$monolith_dir" bootJar -x test --quiet
monolith_jar="$(ls "$monolith_dir"/build/libs/*.jar | grep -v plain | head -1)"
project_jar="$(ls project-service/build/libs/*.jar | grep -v plain | head -1)"
tables="project job_role file_object document document_version document_chunk baseline baseline_document rate_card_version role_rate rate_card_import_history project_margin_basis document_review document_review_finding"

export DB_URL="jdbc:postgresql://localhost:$pg_port/$db_name" DB_USERNAME=weave DB_PASSWORD=weave GOOGLE_CLIENT_ID=rehearsal
export SPRING_PROFILES_ACTIVE=local SQS_ENABLED=false
# 모놀리스와 project-service가 같은 HS256 비밀키를 쓴다 (전환 병행 기간 설정)
hs_secret="$(openssl rand -base64 32)"
internal_token="$(openssl rand -hex 32)"

db_user=weave
psql_db() { docker exec -i "$pg_container" psql -q -U "$db_user" -v ON_ERROR_STOP=1 "$@"; }
bootstrap_db() { psql_db -d "$1" -v identity_app_password=identity_app -v project_app_password=project_app -v change_app_password=change_app -v billing_app_password=billing_app -v weave_cutover_password=weave_cutover < docker/postgres/01-create-roles.sql; psql_db -d "$1" < docker/postgres/02-grant-weave.sql; }

cleanup() {
    set +e
    if [[ -n "$monolith_pid" ]]; then kill "$monolith_pid" 2>/dev/null; fi
    if [[ -n "$project_pid" ]]; then kill "$project_pid" 2>/dev/null; fi
    sleep 2
    psql_db -d weave -c "DROP DATABASE IF EXISTS $db_name" >/dev/null 2>&1
    rm -rf "$work_dir"
    if [[ "$finished" != 1 ]]; then
        echo '스크립트가 끝까지 실행되지 않았습니다' >&2
        exit 1
    fi
}
trap cleanup EXIT

wait_started() {
    for _ in $(seq 1 90); do
        grep -q "Started " "$1" && return 0
        grep -q "APPLICATION FAILED" "$1" && break
        sleep 1
    done
    echo "앱이 시작되지 않았습니다: $1" >&2
    tail -40 "$1" >&2
    return 1
}

json() { python3 -c "import json,sys; print(json.load(sys.stdin)$1)"; }
status() { curl -s -o "$work_dir/out.json" -w '%{http_code}' "$@"; }
internal() { status -H "X-Internal-Token: $internal_token" "$@"; }
out() { json "$1" < "$work_dir/out.json"; }
same() { [[ "$1" == "$2" ]] && echo "같음" || { echo "다름 ($1 / $2)"; return 1; }; }

echo "[1/5] 새 DB에서 모놀리스(weave-backend)로 가입·로그인·회사·프로젝트·직무·단가표 생성"
psql_db -d weave -c "DROP DATABASE IF EXISTS $db_name" -c "CREATE DATABASE $db_name" >/dev/null 2>&1
bootstrap_db "$db_name"
APP_JWT_SECRET_BASE64="$hs_secret" APP_ORCHESTRATION_AUTO_START=false SERVER_PORT=$port_root java -jar "$monolith_jar" >"$work_dir/monolith.log" 2>&1 &
monolith_pid=$!
wait_started "$work_dir/monolith.log"
api="http://localhost:$port_root/api/v1"
email="cutover-$(date +%s)@example.test"
password="LocalOnly-$(openssl rand -hex 8)"
curl -s -o /dev/null -X POST "$api/auth/email-verifications" -H 'Content-Type: application/json' \
    -d "{\"name\":\"tester\",\"email\":\"$email\"}"
sleep 1
# local 프로필은 메일 설정이 없으면 인증번호를 로그에 찍는다
code="$(grep "to=$email" "$work_dir/monolith.log" | tail -1 | sed -E 's/.*인증번호 ([0-9]{6}).*/\1/')"
verification="$(curl -s -X POST "$api/auth/email-verifications/confirm" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$email\",\"code\":\"$code\"}" | json "['verificationToken']")"
curl -s -o /dev/null -X POST "$api/auth/register" -H 'Content-Type: application/json' \
    -d "{\"name\":\"tester\",\"email\":\"$email\",\"password\":\"$password\",\"verificationToken\":\"$verification\"}"
access="$(curl -s -X POST "$api/auth/login" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$email\",\"password\":\"$password\"}" | json "['accessToken']")"
company_id="$(curl -s -X POST "$api/companies" -H "Authorization: Bearer $access" -H 'Content-Type: application/json' \
    -d '{"companyName":"cutover-co"}' | json "['companyId']")"
auth=(-H "Authorization: Bearer $access" -H "X-Company-Id: $company_id" -H 'Content-Type: application/json')
echo "  프로젝트 생성 → $(status -X POST "$api/projects" "${auth[@]}" \
    -d '{"projectName":"cutover-project","customerName":"cutover-customer","contractType":"FIXED_PRICE","projectCurrency":"KRW"}')"
project_id="$(out "['projectId']")"
# 단가표는 모든 직무 코드(PM·UX·FE·BE·QA)에 단가가 있어야 등록된다
role_rates=""
job_role_id=""
for role in PM UX FE BE QA; do
    created="$(status -X POST "$api/job-roles" "${auth[@]}" -d "{\"jobRoleCode\":\"$role\",\"jobRoleName\":\"$role\"}")"
    id="$(out "['jobRoleId']")"
    if [[ -z "$job_role_id" ]]; then job_role_id="$id"; fi
    role_rates="$role_rates${role_rates:+,}{\"jobRoleId\":\"$id\",\"internalRate\":700000,\"sellingRate\":900000}"
done
echo "  직무 5개 생성 → 마지막 응답 $created"
# JSON 본문은 변수로 만든 뒤 넘긴다 (macOS bash 3.2는 "…$(… "{…},{…}")" 안의 중괄호를 확장해 본문을 쪼갠다)
body="{\"rateEffectiveDate\":\"2026-01-01\",\"hoursPerMd\":8,\"rateCurrency\":\"KRW\",\"roleRates\":[$role_rates]}"
created="$(status -X POST "$api/projects/$project_id/rate-cards" "${auth[@]}" -d "$body")"
echo "  단가표 생성 → $created"
rate_card_id="$(out "['rateCardVersionId']")"
echo "  내 프로젝트 목록(모놀리스) → $(status "$api/projects" "${auth[@]}")"
kill "$monolith_pid"; wait "$monolith_pid" 2>/dev/null || true; monolith_pid=""

# 문서·파일·기준선·청크·엑셀 이력은 S3·AI가 있어야 API로 만들 수 있으므로, 위 프로젝트에 붙여 public에 직접 넣는다
file_id=00000000-0000-0000-0000-000000000105
version_id=00000000-0000-0000-0000-000000000107
chunk_id=00000000-0000-0000-0000-000000000108
psql_db -d "$db_name" -v project_id="$project_id" -v rate_card_id="$rate_card_id" <<'SQL'
CREATE TEMP TABLE ids AS SELECT
    p.project_id, p.company_id, p.created_by AS user_id,
    '00000000-0000-0000-0000-000000000105'::uuid AS file_id,
    '00000000-0000-0000-0000-000000000106'::uuid AS document_id,
    '00000000-0000-0000-0000-000000000107'::uuid AS version_id,
    '00000000-0000-0000-0000-000000000108'::uuid AS chunk_id,
    '00000000-0000-0000-0000-000000000109'::uuid AS baseline_id,
    '00000000-0000-0000-0000-000000000110'::uuid AS baseline_document_id,
    '00000000-0000-0000-0000-000000000114'::uuid AS document_review_id,
    '00000000-0000-0000-0000-000000000115'::uuid AS document_review_finding_id,
    '00000000-0000-0000-0000-000000000113'::uuid AS import_id,
    :'rate_card_id'::uuid AS rate_card_id
FROM public.project p WHERE p.project_id = :'project_id'::uuid;

-- 등급 전환 검증용: 같은 직군에 JUNIOR/MID 두 단가를 원본에 준비한다.
UPDATE public.role_rate
SET grade = 'JUNIOR'
WHERE rate_card_version_id = :'rate_card_id'::uuid
  AND job_role_id = (SELECT jr.job_role_id FROM public.job_role jr JOIN public.project p ON p.company_id = jr.company_id
                     WHERE p.project_id = :'project_id'::uuid AND jr.job_role_code = 'BE');
INSERT INTO public.role_rate (role_rate_id, internal_rate, selling_rate, job_role_id, rate_card_version_id, grade)
SELECT '00000000-0000-0000-0000-000000000116', 750000, 950000, job_role_id, :'rate_card_id'::uuid, 'MID'
FROM public.job_role
WHERE company_id = (SELECT company_id FROM public.project WHERE project_id = :'project_id'::uuid)
  AND job_role_code = 'BE';
INSERT INTO public.file_object SELECT file_id, company_id, now(), user_id, 'CONTRACT_DOCUMENT', 'application/pdf',
    'cutover/rehearsal.pdf', 'rehearsal.pdf', repeat('a', 64), 12, 'UPLOADED', project_id FROM ids;
INSERT INTO public.document
    (document_id, created_at, created_by, document_title, document_type, document_subtype, project_id, document_code, deleted_at, deleted_by)
    SELECT document_id, now(), user_id, 'rehearsal', 'FUNCTIONAL_SPEC', 'REQUIREMENTS_DEFINITION', project_id, 'CUTOVER-001', NULL, NULL FROM ids;
INSERT INTO public.document
    (document_id, created_at, created_by, document_title, document_type, document_subtype, project_id, document_code, deleted_at, deleted_by)
    SELECT '00000000-0000-0000-0000-000000000111'::uuid, now(), user_id, 'deleted rehearsal document',
           'FUNCTIONAL_SPEC', 'REQUIREMENTS_DEFINITION', project_id, 'CUTOVER-DELETED-001', now(), user_id FROM ids;
INSERT INTO public.document_version
    (document_version_id, created_at, created_by, document_approval_status,
     document_version_no, extraction_status, document_id, file_object_id, version_note)
    SELECT version_id, now(), user_id, 'APPROVED', 1, 'READY', document_id, file_id,
        '전환 리허설 버전 메모' FROM ids;
INSERT INTO public.document_chunk
    (document_chunk_id, chunk_origin, chunk_text, page_number, page_end, document_version_id)
    SELECT chunk_id, 'MANUAL', 'rehearsal chunk', 1, 1, version_id FROM ids;
INSERT INTO public.baseline (baseline_id, baseline_status, baseline_version_no, created_at, created_by, project_id)
    SELECT baseline_id, 'ACTIVE', 1, now(), user_id, project_id FROM ids;
INSERT INTO public.baseline_document SELECT baseline_document_id, baseline_id, version_id, 'BASELINE' FROM ids;
INSERT INTO public.rate_card_import_history SELECT import_id, project_id, company_id, version_id, repeat('b', 64),
    repeat('c', 64), rate_card_id, 'cutover-rehearsal', 'COMPLETED', user_id, now() FROM ids;
INSERT INTO public.document_review
    (document_review_id, project_id, target_key, targets, as_of, page_count,
     review_status, requested_by, requested_at, completed_at, coverage)
    SELECT document_review_id, project_id, 'cutover-review',
        jsonb_build_array(jsonb_build_object('documentVersionId', version_id,
        'documentId', document_id, 'documentVersionNo', 1)), current_date, 1,
        'COMPLETED', user_id, now(), now(), '{"checked":1,"total":1}'::jsonb FROM ids;
INSERT INTO public.document_review_finding
    (document_review_finding_id, document_review_id, finding_no, finding_type,
     finding_source, title, item_keys, handling_status)
    SELECT document_review_finding_id, document_review_id, 1, 'UNCHECKED',
        'system', '전환 리허설 후보', jsonb_build_array('cutover'), 'UNREVIEWED' FROM ids;
INSERT INTO public.project_margin_basis
    (revision, project_id, currency, as_of, contract_revenue, expected_direct_cost,
     included_agreement_ids, created_by, created_at)
    SELECT 1, project_id, 'KRW', current_date, 100, 60, '[]'::jsonb, user_id, now() FROM ids
    UNION ALL
    SELECT 2, project_id, 'KRW', current_date, 120, 70, '[]'::jsonb, user_id, now() FROM ids;
SQL

echo "  마진 기준값 2건을 public에 준비(IDENTITY 전환 검증)"
psql_db -d "$db_name" < docker/postgres/02-grant-weave.sql

echo "[2/5] project-service를 한 번 띄워 Flyway로 project 스키마·빈 테이블 생성"
DB_USERNAME=project_app DB_PASSWORD=project_app APP_JWT_SECRET_BASE64="$hs_secret" INTERNAL_SERVICE_TOKEN="$internal_token" SERVER_PORT=$port_project \
    java -jar "$project_jar" >"$work_dir/project-init.log" 2>&1 &
project_pid=$!
wait_started "$work_dir/project-init.log"
kill "$project_pid"; wait "$project_pid" 2>/dev/null || true; project_pid=""
echo "  project.project 건수(이전 전): $(psql_db -d $db_name -At -c 'select count(*) from project.project')"

echo "[3/5] 데이터 이전 → 검증 → 다시 실행하면 중단되는지"
db_user=weave_cutover
psql_db -d "$db_name" < scripts/cutover/project/01-migrate.sql >/dev/null
echo "  이전 후 건수(public / project):"
for t in $tables; do
    echo "    $t: $(psql_db -d $db_name -At -c "select (select count(*) from public.$t) || ' / ' || (select count(*) from project.$t)")"
done
verify="$(psql_db -d "$db_name" -At < scripts/cutover/project/02-verify.sql)"
echo "  02-verify.sql 결과: ${verify:-(0행, 차이 없음)}"
if [[ -n "$verify" ]]; then
    echo "project 02-verify.sql 결과가 0행이 아닙니다: $verify" >&2
    exit 1
fi
document_fields="$(psql_db -d "$db_name" -At -c "select d.document_subtype || ' / ' || v.version_note from project.document d join project.document_version v using (document_id) where d.document_id = '00000000-0000-0000-0000-000000000106'")"
echo "  문서 세부 유형·버전 메모 → $document_fields"
if [[ "$document_fields" != "REQUIREMENTS_DEFINITION / 전환 리허설 버전 메모" ]]; then exit 1; fi
margin_revision="$(psql_db -d "$db_name" -At -v project_id="$project_id" <<'SQL'
BEGIN;
INSERT INTO project.project_margin_basis
    (project_id, currency, as_of, contract_revenue, expected_direct_cost, included_agreement_ids, created_by, created_at)
SELECT p.project_id, 'KRW', current_date, 140, 80, '[]'::jsonb, p.created_by, now()
FROM project.project p WHERE p.project_id = :'project_id'::uuid
RETURNING revision;
ROLLBACK;
SQL
)"
if [[ "$margin_revision" -le 2 ]]; then echo "  전환 후 마진 revision이 시퀀스 충돌 없이 증가하지 않았습니다" >&2; exit 1; fi
echo "  전환 후 마진 기본 revision → $margin_revision (롤백됨, 2보다 큼)"
if psql_db -d "$db_name" < scripts/cutover/project/01-migrate.sql >/dev/null 2>"$work_dir/repeat.err"; then
    echo "  두 번째 실행이 중단되지 않았습니다" >&2; exit 1
fi
echo "  두 번째 실행 → 중단: $(grep -o 'project\.[a-z_]* already contains [0-9]* row(s)' "$work_dir/repeat.err" | head -1)"

echo "[4/5] project-service에서 이전된 데이터가 내부 API로 그대로 나오는지"
DB_USERNAME=project_app DB_PASSWORD=project_app APP_JWT_SECRET_BASE64="$hs_secret" INTERNAL_SERVICE_TOKEN="$internal_token" SERVER_PORT=$port_project \
    java -jar "$project_jar" >"$work_dir/project.log" 2>&1 &
project_pid=$!
wait_started "$work_dir/project.log"
base="http://localhost:$port_project/internal/v1/projects"
echo "  프로젝트 존재 확인 → $(internal "$base/$project_id/require")"
echo "  프로젝트의 회사 → $(internal "$base/$project_id/membership"), 모놀리스에서 만든 회사와 $(same "$(out "['companyId']")" "$company_id")"
echo "  현재 단가표 → $(internal "$base/$project_id/rate-cards/current"), 단가표 ID $(same "$(out "['rateCardVersionId']")" "$rate_card_id"), 판매 단가 $(out "['roleRates'][0]['sellingRate']")"
echo "  직무 목록 → $(internal "$base/$project_id/job-roles"), $(python3 -c "import json,sys; r=json.load(sys.stdin); print(f'{len(r)}개, 모놀리스에서 만든 직무 포함: {\"$job_role_id\" in [x[\"jobRoleId\"] for x in r]}')" < "$work_dir/out.json")"
body="{\"ids\":[\"$file_id\"]}"
code="$(internal -X POST "$base/files/query" -H 'Content-Type: application/json' -d "$body")"
echo "  파일 요약 → $code, 파일 이름 $(out "['$file_id']['fileName']")"
body="{\"ids\":[\"$chunk_id\"]}"
code="$(internal -X POST "$base/document-chunks/query" -H 'Content-Type: application/json' -d "$body")"
echo "  이전된 문서 청크 → $code, 본문 $(out "['$chunk_id']['chunkText']")"
if [[ "$(out "['$chunk_id']['chunkText']")" != "rehearsal chunk" ]]; then exit 1; fi
code="$(internal "$base/document-chunks/find?documentVersionId=$version_id&pageNumber=1")"
if [[ "$code" != 200 ]]; then
    echo "  이전된 문서 버전의 청크 → 기대 200, 실제 $code" >&2
    exit 1
fi
echo "  이전된 문서 버전의 청크 → $code, ID $(out "['documentChunkId']")"
if [[ "$(out "['documentChunkId']")" != "$chunk_id" ]]; then exit 1; fi
echo "  현재 기준선 있음 → $(internal "$base/$project_id/baseline/active"), active=$(out "['active']")"
echo "  AI용 기존 단가표 API → $(internal "$base/$project_id/rate-card")"
echo "  토큰 없이 내부 API → $(status "$base/$project_id/require") (401이어야 함)"

echo "[5/5] 정리 (앱 종료, DB 삭제)"
finished=1
