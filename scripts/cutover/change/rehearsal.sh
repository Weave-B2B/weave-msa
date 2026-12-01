#!/usr/bin/env bash
# 변경 처리(change-service) 전환 리허설 (identity·project 이전도 함께 하는 일괄 전환 형태).
# 실제 모놀리스(weave-backend)로 데이터를 만들고 → public에서 change 스키마로 옮기고 → 검증하고 →
# change-service가 옮겨진 데이터를 그대로 읽는지 확인한다.
# 준비: 로컬 Postgres(weave-postgres 컨테이너), MONOLITH_DIR(기본 ../weave-backend, docs/monolith-sync.md의 반영 기준 이상)
# 실행: MONOLITH_DIR=../weave-backend bash scripts/cutover/change/rehearsal.sh
# 내부 토큰·JWT 키는 실행 중 만들고 출력하지 않는다.
set -Eeuo pipefail
finished=0
# 호출한 쪽의 표준 입력을 읽지 않는다(아래 docker exec -i가 붙여 넣은 다음 명령 줄을 삼키지 않게). 파일·heredoc 입력은 그대로 동작한다
exec </dev/null
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"; cd "$repo_root"
work_dir="$(mktemp -d)"; db_name=change_cutover_rehearsal; monolith_pid=""; change_pid=""; identity_pid=""; project_pid=""
pg_container="${PG_CONTAINER:-weave-postgres}"; pg_port="${PG_PORT:-5432}"
monolith_dir="${MONOLITH_DIR:-$repo_root/../weave-backend}"; port_monolith=18180; port_change=18185; port_identity=18184; port_project=18183
db_user=weave
psql_db() { docker exec -i "$pg_container" psql -q -U "$db_user" -v ON_ERROR_STOP=1 "$@"; }
bootstrap_db() { psql_db -d "$1" -v identity_app_password=identity_app -v project_app_password=project_app -v change_app_password=change_app -v billing_app_password=billing_app -v weave_cutover_password=weave_cutover < docker/postgres/01-create-roles.sql; psql_db -d "$1" < docker/postgres/02-grant-weave.sql; }
cleanup() {
    set +e
    if [[ -n "$monolith_pid" ]]; then kill "$monolith_pid" 2>/dev/null; fi
    if [[ -n "$change_pid" ]]; then kill "$change_pid" 2>/dev/null; fi
    if [[ -n "$identity_pid" ]]; then kill "$identity_pid" 2>/dev/null; fi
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
    for _ in $(seq 1 120); do
        grep -q 'Started ' "$1" && return 0
        grep -q 'APPLICATION FAILED' "$1" && break
        sleep 1
    done
    tail -30 "$1" >&2
    return 1
}
field() { python3 -c "import json,sys; print(json.load(open(sys.argv[1]))$1)" "$work_dir/out.json"; }
# expect <기대 상태> <설명> <curl 인자...>: 상태가 다르면 응답을 보여 주고 멈춘다
expect() {
    local want="$1" label="$2"; shift 2
    local got; got="$(curl -s -o "$work_dir/out.json" -w '%{http_code}' "$@")"
    echo "  $label → $got (기대 $want)"
    if [[ "$got" != "$want" ]]; then
        echo "  응답: $(head -c 300 "$work_dir/out.json")" >&2
        exit 1
    fi
}

echo '[1/6] 모놀리스와 change-service jar 빌드 (예전 jar를 쓰지 않도록 항상 빌드)'
"$monolith_dir/gradlew" -p "$monolith_dir" bootJar -x test --quiet
./gradlew :change-service:bootJar :identity-service:bootJar :project-service:bootJar --quiet
monolith_jar="$(ls "$monolith_dir"/build/libs/*.jar | grep -v plain | head -1)"
change_jar="$(ls change-service/build/libs/*.jar | grep -v plain | head -1)"
identity_jar="$(ls identity-service/build/libs/*.jar | grep -v plain | head -1)"
project_jar="$(ls project-service/build/libs/*.jar | grep -v plain | head -1)"
export DB_URL="jdbc:postgresql://localhost:$pg_port/$db_name" DB_USERNAME=weave DB_PASSWORD=weave GOOGLE_CLIENT_ID=rehearsal SPRING_PROFILES_ACTIVE=local SQS_ENABLED=false
hs_secret="$(openssl rand -base64 32)"; internal_token="$(openssl rand -hex 32)"
psql_db -d weave -c "DROP DATABASE IF EXISTS $db_name" -c "CREATE DATABASE $db_name" >/dev/null 2>&1
bootstrap_db "$db_name"

echo '[2/6] 새 DB에서 모놀리스로 가입·로그인·회사·프로젝트 생성 (API)'
APP_JWT_SECRET_BASE64="$hs_secret" APP_ORCHESTRATION_AUTO_START=false SERVER_PORT=$port_monolith java -jar "$monolith_jar" >"$work_dir/monolith.log" 2>&1 &
monolith_pid=$!
wait_started "$work_dir/monolith.log"
api="http://localhost:$port_monolith/api/v1"
email="cutover-$(date +%s)@example.test"; password="LocalOnly-$(openssl rand -hex 8)"
body="{\"name\":\"tester\",\"email\":\"$email\"}"
curl -s -o /dev/null -X POST "$api/auth/email-verifications" -H 'Content-Type: application/json' -d "$body"; sleep 1
code="$(grep "to=$email" "$work_dir/monolith.log" | tail -1 | sed -E 's/.*인증번호 ([0-9]{6}).*/\1/')"
body="{\"email\":\"$email\",\"code\":\"$code\"}"
expect 200 '이메일 인증' -X POST "$api/auth/email-verifications/confirm" -H 'Content-Type: application/json' -d "$body"
verification="$(field "['verificationToken']")"
body="{\"name\":\"tester\",\"email\":\"$email\",\"password\":\"$password\",\"verificationToken\":\"$verification\"}"
curl -s -o /dev/null -X POST "$api/auth/register" -H 'Content-Type: application/json' -d "$body"
body="{\"email\":\"$email\",\"password\":\"$password\"}"
expect 200 '로그인' -X POST "$api/auth/login" -H 'Content-Type: application/json' -d "$body"
access="$(field "['accessToken']")"
expect 201 '회사 생성' -X POST "$api/companies" -H "Authorization: Bearer $access" -H 'Content-Type: application/json' -d '{"companyName":"cutover-co"}'
company_id="$(field "['companyId']")"
auth=(-H "Authorization: Bearer $access" -H "X-Company-Id: $company_id" -H 'Content-Type: application/json')
body='{"projectName":"cutover-project","customerName":"cutover-customer","contractType":"FIXED_PRICE","projectCurrency":"KRW"}'
expect 201 '프로젝트 생성' -X POST "$api/projects" "${auth[@]}" -d "$body"
project_id="$(field "['projectId']")"
member_id="$(psql_db -d "$db_name" -Atc "SELECT company_member_id FROM public.company_member WHERE company_id = '$company_id' LIMIT 1")"

echo '[3/6] 변경 요청·검토 버전·항목은 모놀리스 API로, 기준선(S3 업로드 필요)과 합의는 SQL로'
psql_db -d "$db_name" -v project_id="$project_id" -v company_id="$company_id" -v member_id="$member_id" <<'SQL'
INSERT INTO public.file_object(file_object_id,company_id,created_at,created_by,file_purpose,mime_type,object_key,original_filename,sha256,size_bytes,upload_status,project_id)
VALUES ('00000000-0000-0000-0000-000000000810',:'company_id'::uuid,now(),:'member_id'::uuid,'CONTRACT_DOCUMENT','application/pdf','rehearsal/baseline.pdf','baseline.pdf',repeat('0',64),1,'UPLOADED',:'project_id'::uuid);
INSERT INTO public.document(document_id,created_at,created_by,document_title,document_type,document_subtype,project_id,document_code)
VALUES ('00000000-0000-0000-0000-000000000811',now(),:'member_id'::uuid,'rehearsal baseline','CONTRACT','CONTRACT',:'project_id'::uuid,'CTR-001');
INSERT INTO public.document_version(document_version_id,created_at,created_by,document_approval_status,document_effective_date,document_version_no,extraction_status,document_id,file_object_id)
VALUES ('00000000-0000-0000-0000-000000000812',now(),:'member_id'::uuid,'APPROVED','2026-11-26',1,'READY','00000000-0000-0000-0000-000000000811','00000000-0000-0000-0000-000000000810');
INSERT INTO public.baseline(baseline_id,baseline_effective_date,baseline_status,baseline_version_no,change_reason,created_at,created_by,project_id)
VALUES ('00000000-0000-0000-0000-000000000804','2026-11-26','ACTIVE',1,'cutover rehearsal',now(),:'member_id'::uuid,:'project_id'::uuid);
INSERT INTO public.baseline_document(baseline_document_id,baseline_id,document_version_id,judgment_role)
VALUES ('00000000-0000-0000-0000-000000000813','00000000-0000-0000-0000-000000000804','00000000-0000-0000-0000-000000000812','BASELINE');
SQL
echo '  기준선 1개(SQL)'
cr_title='cutover change'
body="{\"title\":\"$cr_title\",\"priority\":\"HIGH\",\"originalText\":\"rehearsal request\",\"channel\":\"EMAIL\",\"receivedAt\":\"2026-11-26T00:00:00Z\"}"
expect 201 '변경 요청 생성(API)' -X POST "$api/projects/$project_id/change-requests" "${auth[@]}" -d "$body"
cr_id="$(field "['changeRequestId']")"
expect 201 '검토 버전 생성(API)' -X POST "$api/projects/$project_id/change-requests/$cr_id/review-versions" "${auth[@]}" -d '{}'
rv_id="$(field "['reviewVersionId']")"
body='{"expectedItemRevision":0,"reason":"cutover rehearsal","items":[{"itemType":"FUNCTIONAL","content":"rehearsal item","predecessorItemIds":[]}]}'
expect 200 '검토 항목 저장(API)' -X PUT "$api/projects/$project_id/change-requests/$cr_id/review-versions/$rv_id/items" "${auth[@]}" -d "$body"
item_id="$(field "['items'][0]['requestItemId']")"
psql_db -d "$db_name" -v project_id="$project_id" -v member_id="$member_id" -v item_id="$item_id" -v rv_id="$rv_id" <<'SQL'
INSERT INTO public.delivery_record(delivery_record_id,created_by,delivery_channel,delivery_recipient,internal_approval_id,sent_at)
VALUES ('00000000-0000-0000-0000-000000000819',:'member_id'::uuid,'EMAIL','rehearsal','00000000-0000-0000-0000-000000000817',now());
INSERT INTO public.customer_response(customer_response_id,created_at,created_by,responder_name,response_confirmed_at,response_status,delivery_record_id)
VALUES ('00000000-0000-0000-0000-000000000815',now(),:'member_id'::uuid,'rehearsal',now(),'ACCEPTED','00000000-0000-0000-0000-000000000819');
INSERT INTO public.change_agreement(change_agreement_id,acceptance_required,agreed_amount,agreement_commercial_decision,agreement_currency,completion_required,created_by,finalized_at,project_id,customer_response_id)
VALUES ('00000000-0000-0000-0000-000000000814',false,123456,'PAID','KRW',false,:'member_id'::uuid,now(),:'project_id'::uuid,'00000000-0000-0000-0000-000000000815');
INSERT INTO public.agreement_item(agreement_item_id,agreed_amount,agreed_scope,charge_type,request_item_id,change_agreement_id,stable_item_key)
VALUES ('00000000-0000-0000-0000-000000000816',123456,'rehearsal','PAID',:'item_id'::uuid,'00000000-0000-0000-0000-000000000814','00000000-0000-0000-0000-000000000806');
INSERT INTO public.estimate_line
    (estimate_line_id,created_at,estimate_status,estimated_md,internal_rate_snapshot,job_role_id,
     request_item_id,selling_rate_snapshot,task,linked_item_ids,effort_rule,billable)
VALUES ('00000000-0000-0000-0000-000000000820',now(),'DRAFT',1.00,1000,
        '00000000-0000-0000-0000-000000000821',:'item_id'::uuid,1500,'rehearsal estimate','[]'::jsonb,
        '{"mode":"MANUAL","reason":"cutover rehearsal"}'::jsonb,false);
INSERT INTO public.proposal_version
    (proposal_version_id,created_at,created_by,proposal_currency,proposal_text,proposal_version_no,
     proposed_amount,review_version_id,registration_details)
VALUES ('00000000-0000-0000-0000-000000000822',now(),:'member_id'::uuid,'KRW','rehearsal proposal',1,123456,:'rv_id'::uuid,
        '{"registeredBy":"rehearsal","registrationNote":"cutover rehearsal"}'::jsonb);
SQL
echo '  합의 1개·합의 항목 1개(SQL, 123,456 KRW)'
kill "$monolith_pid"; wait "$monolith_pid" 2>/dev/null || true; monolith_pid=""
psql_db -d "$db_name" < docker/postgres/02-grant-weave.sql

echo '[4/6] public → change 이전과 검증'
# change 스키마·테이블은 change-service의 Flyway(db/change V1)가 만든다. 한 번 띄웠다가 내린다
DB_USERNAME=change_app DB_PASSWORD=change_app APP_JWT_SECRET_BASE64="$hs_secret" INTERNAL_SERVICE_TOKEN="$internal_token" SERVER_PORT=$port_change java -jar "$change_jar" >"$work_dir/change-init.log" 2>&1 &
change_pid=$!
wait_started "$work_dir/change-init.log"
kill "$change_pid"; wait "$change_pid" 2>/dev/null || true; change_pid=""
db_user=weave_cutover
psql_db -d "$db_name" < scripts/cutover/change/01-migrate.sql >/dev/null
for t in change_request review_version request_source request_item change_agreement agreement_item customer_response delivery_record; do
    echo "    $t: $(psql_db -d "$db_name" -Atc "SELECT (SELECT count(*) FROM public.$t) || ' / ' || (SELECT count(*) FROM change.$t)")"
done
verify="$(psql_db -d "$db_name" -At < scripts/cutover/change/02-verify.sql)"
echo "  02-verify.sql 결과: ${verify:-(0행, 차이 없음)}"
if [[ -n "$verify" ]]; then
    echo 'change 02-verify.sql에서 차이가 발견되었습니다:' >&2
    printf '%s\n' "$verify" >&2
    exit 1
fi
if psql_db -d "$db_name" < scripts/cutover/change/01-migrate.sql >/dev/null 2>"$work_dir/repeat.err"; then
    echo '  두 번째 실행이 멈추지 않았다' >&2; exit 1
fi
echo "  두 번째 실행 → 중단: $(grep -o 'change\.[a-z_]* already contains [0-9]* row(s)' "$work_dir/repeat.err" | head -1)"

echo '[5/6] change-service가 이전된 데이터를 그대로 읽는지'
# 서비스는 로그인 사용자를 identity에, 프로젝트 정보를 project에 HTTP로 묻는다.
# 일괄 전환처럼 같은 DB에서 identity·project도 이전하고(scripts/cutover/identity, project) 함께 띄운다
DB_USERNAME=identity_app DB_PASSWORD=identity_app APP_JWT_SECRET_BASE64="$hs_secret" SERVER_PORT=$port_identity java -jar "$identity_jar" >"$work_dir/identity-init.log" 2>&1 &
identity_pid=$!
wait_started "$work_dir/identity-init.log"
kill "$identity_pid"; wait "$identity_pid" 2>/dev/null || true; identity_pid=""
psql_db -d "$db_name" < scripts/cutover/identity/01-migrate.sql >/dev/null
echo "  identity 이전: 검증 $(psql_db -d "$db_name" -At < scripts/cutover/identity/02-verify.sql | wc -l | tr -d ' ')행 차이"
DB_USERNAME=project_app DB_PASSWORD=project_app APP_JWT_SECRET_BASE64="$hs_secret" SERVER_PORT=$port_project java -jar "$project_jar" >"$work_dir/project-init.log" 2>&1 &
project_pid=$!
wait_started "$work_dir/project-init.log"
kill "$project_pid"; wait "$project_pid" 2>/dev/null || true; project_pid=""
psql_db -d "$db_name" < scripts/cutover/project/01-migrate.sql >/dev/null
echo "  project 이전: 검증 $(psql_db -d "$db_name" -At < scripts/cutover/project/02-verify.sql | wc -l | tr -d ' ')행 차이"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$work_dir/rsa.pem" 2>/dev/null
DB_USERNAME=identity_app DB_PASSWORD=identity_app APP_JWT_SECRET_BASE64="$hs_secret" APP_JWT_RSA_PRIVATE_KEY="$(cat "$work_dir/rsa.pem")" APP_JWT_RSA_KEY_ID=rehearsal INTERNAL_SERVICE_TOKEN="$internal_token" \
    SERVER_PORT=$port_identity java -jar "$identity_jar" >"$work_dir/identity.log" 2>&1 &
identity_pid=$!
wait_started "$work_dir/identity.log"
SPRING_PROFILES_ACTIVE=default APP_JWT_SECRET_BASE64="$hs_secret" INTERNAL_SERVICE_TOKEN="$internal_token" SQS_ENABLED=false \
    IDENTITY_SERVICE_BASE_URL="http://localhost:$port_identity" APP_JWT_JWK_SET_URI="http://localhost:$port_identity/.well-known/jwks.json" \
    DB_USERNAME=project_app DB_PASSWORD=project_app CHANGE_SERVICE_BASE_URL="http://localhost:$port_change" SERVER_PORT=$port_project java -jar "$project_jar" >"$work_dir/project.log" 2>&1 &
project_pid=$!
wait_started "$work_dir/project.log"
SPRING_PROFILES_ACTIVE=default APP_ORCHESTRATION_AUTO_START=false DB_USERNAME=change_app DB_PASSWORD=change_app APP_JWT_SECRET_BASE64="$hs_secret" INTERNAL_SERVICE_TOKEN="$internal_token" \
    IDENTITY_SERVICE_BASE_URL="http://localhost:$port_identity" APP_JWT_JWK_SET_URI="http://localhost:$port_identity/.well-known/jwks.json" \
    DB_USERNAME=change_app DB_PASSWORD=change_app PROJECT_SERVICE_BASE_URL="http://localhost:$port_project" SERVER_PORT=$port_change java -jar "$change_jar" >"$work_dir/change.log" 2>&1 &
change_pid=$!
wait_started "$work_dir/change.log"
capi="http://localhost:$port_change"
body="{\"projectIds\":[\"$project_id\"]}"
expect 200 '내부 API 변경 요청 건수' -X POST "$capi/internal/v1/change-requests/counts" -H "X-Internal-Token: $internal_token" -H 'Content-Type: application/json' -d "$body"
echo "    열린 요청·전체: $(field "['$project_id']['openCount']") / $(field "['$project_id']['totalCount']") (기대 1 / 1)"
if [[ "$(field "['$project_id']['totalCount']")" != 1 ]]; then
    echo 'change 내부 API 변경 요청 건수가 기대값과 다릅니다' >&2
    exit 1
fi
expect 200 '내부 API 합의 항목' "$capi/internal/v1/agreements/items/00000000-0000-0000-0000-000000000816" -H "X-Internal-Token: $internal_token"
echo "    금액·통화: $(field "['agreedAmount']") $(field "['currency']") (기대 123456 KRW), 프로젝트 같음: $([[ "$(field "['projectId']")" == "$project_id" ]] && echo 예 || echo 아니오)"
expect 200 '사용자 API 변경 요청 목록(모놀리스 access 토큰 그대로)' "$capi/api/v1/projects/$project_id/change-requests" -H "Authorization: Bearer $access" -H "X-Company-Id: $company_id"
echo "    제목: $(field "['items'][0]['title']") (기대 $cr_title), 건수: $(python3 -c "import json,sys;print(len(json.load(open(sys.argv[1]))['items']))" "$work_dir/out.json") (기대 1)"
expect 401 '토큰 없이 내부 API' "$capi/internal/v1/agreements/items/00000000-0000-0000-0000-000000000816"

echo '[6/6] 정리 (앱 종료, DB·키·임시 파일 삭제)'
finished=1
