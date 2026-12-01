#!/usr/bin/env bash
# identity-service 전환 로컬 리허설.
# 실제 모놀리스(weave-backend)로 가입·로그인한 사용자가 데이터 이전 뒤 identity-service에서 다시 로그인하지 않고 쓸 수 있는지 확인한다.
#
# 실행: 레포 루트에서
#   MONOLITH_DIR=../weave-backend ./gradlew :identity-service:bootJar
#   bash scripts/cutover/identity/rehearsal.sh
# 필요: 로컬 Postgres 컨테이너 weave-postgres (docker compose up -d), python3, openssl
# 새 DB(identity_cutover_rehearsal)를 만들어 쓰고 끝나면 지운다. 비밀키·RSA 키는 실행 중 생성하고 지운다.
set -Eeuo pipefail
finished=0
# 호출한 쪽의 표준 입력을 읽지 않는다(아래 docker exec -i가 붙여 넣은 다음 명령 줄을 삼키지 않게). 파일·heredoc 입력은 그대로 동작한다
exec </dev/null

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
cd "$repo_root"
work_dir="$(mktemp -d)"
db_name="identity_cutover_rehearsal"
pg_container="${PG_CONTAINER:-weave-postgres}"
pg_port="${PG_PORT:-5432}"
port_root=18080
port_identity=18084
monolith_pid=""
identity_pid=""
monolith_dir="${MONOLITH_DIR:-$repo_root/../weave-backend}"
# 남아 있는 예전 jar를 쓰지 않도록 항상 빌드한다(바뀐 게 없으면 Gradle이 바로 끝낸다).
# 모놀리스 체크아웃이 MSA 반영 기준(docs/monolith-sync.md)보다 오래되면 마이그레이션이 모자라 기동에 실패한다.
"$monolith_dir/gradlew" -p "$monolith_dir" bootJar -x test --quiet
monolith_jar="$(ls "$monolith_dir"/build/libs/*.jar | grep -v plain | head -1)"
identity_jar="$(ls identity-service/build/libs/*.jar | grep -v plain | head -1)"

export DB_URL="jdbc:postgresql://localhost:$pg_port/$db_name" DB_USERNAME=weave DB_PASSWORD=weave GOOGLE_CLIENT_ID=rehearsal
export SPRING_PROFILES_ACTIVE=local
# 모놀리스와 identity가 같은 HS256 비밀키를 쓴다 (전환 병행 기간 설정)
hs_secret="$(openssl rand -base64 32)"

db_user=weave
psql_db() { docker exec -i "$pg_container" psql -q -U "$db_user" -v ON_ERROR_STOP=1 "$@"; }
bootstrap_db() { psql_db -d "$1" -v identity_app_password=identity_app -v project_app_password=project_app -v change_app_password=change_app -v billing_app_password=billing_app -v weave_cutover_password=weave_cutover < docker/postgres/01-create-roles.sql; psql_db -d "$1" < docker/postgres/02-grant-weave.sql; }

cleanup() {
    set +e
    if [[ -n "$monolith_pid" ]]; then kill "$monolith_pid" 2>/dev/null; fi
    if [[ -n "$identity_pid" ]]; then kill "$identity_pid" 2>/dev/null; fi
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
token_header() { python3 -c "import base64,json,sys; s=sys.argv[1].split('.')[0]; s+='='*(-len(s)%4); print(json.loads(base64.urlsafe_b64decode(s)))" "$1"; }
status() { curl -s -o "$work_dir/out.json" -w '%{http_code}' "$@"; }

echo "[1/5] 새 DB에서 모놀리스(weave-backend)로 가입·로그인·회사 생성"
psql_db -d weave -c "DROP DATABASE IF EXISTS $db_name" -c "CREATE DATABASE $db_name" >/dev/null 2>&1
bootstrap_db "$db_name"
APP_JWT_SECRET_BASE64="$hs_secret" SERVER_PORT=$port_root java -jar "$monolith_jar" >"$work_dir/monolith.log" 2>&1 &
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
access="$(curl -s -c "$work_dir/cookies" -X POST "$api/auth/login" -H 'Content-Type: application/json' \
    -d "{\"email\":\"$email\",\"password\":\"$password\"}" | json "['accessToken']")"
company_id="$(curl -s -X POST "$api/companies" -H "Authorization: Bearer $access" -H 'Content-Type: application/json' \
    -d '{"companyName":"cutover-co"}' | json "['companyId']")"
echo "  내 정보(모놀리스) → $(status "$api/users/me" -H "Authorization: Bearer $access")"
kill "$monolith_pid"; wait "$monolith_pid" 2>/dev/null || true; monolith_pid=""
psql_db -d "$db_name" < docker/postgres/02-grant-weave.sql

echo "[2/5] identity-service를 한 번 띄워 Flyway로 identity 스키마·빈 테이블 생성"
DB_USERNAME=identity_app DB_PASSWORD=identity_app APP_JWT_SECRET_BASE64="$hs_secret" SERVER_PORT=$port_identity java -jar "$identity_jar" >"$work_dir/identity-init.log" 2>&1 &
identity_pid=$!
wait_started "$work_dir/identity-init.log"
kill "$identity_pid"; wait "$identity_pid" 2>/dev/null || true; identity_pid=""
echo "  identity.app_user 건수(이전 전): $(psql_db -d $db_name -At -c 'select count(*) from identity.app_user')"

echo "[3/5] 데이터 이전 → 검증 → 다시 실행하면 중단되는지"
db_user=weave_cutover
psql_db -d "$db_name" < scripts/cutover/identity/01-migrate.sql >/dev/null
echo "  이전 후 건수(public / identity):"
for t in app_user company company_member auth_session audit_event; do
    echo "    $t: $(psql_db -d $db_name -At -c "select (select count(*) from public.$t) || ' / ' || (select count(*) from identity.$t)")"
done
verify="$(psql_db -d "$db_name" -At < scripts/cutover/identity/02-verify.sql)"
echo "  02-verify.sql 결과: ${verify:-(0행, 차이 없음)}"
if [[ -n "$verify" ]]; then
    echo "identity 02-verify.sql 결과가 0행이 아닙니다: $verify" >&2
    exit 1
fi
if psql_db -d "$db_name" < scripts/cutover/identity/01-migrate.sql >/dev/null 2>"$work_dir/repeat.err"; then
    echo "  두 번째 실행이 중단되지 않았습니다" >&2; exit 1
fi
echo "  두 번째 실행 → 중단: $(grep -o 'identity\.[a-z_]* already contains [0-9]* row(s)' "$work_dir/repeat.err" | head -1)"

echo "[4/5] identity-service(RS256 키 + HS256 병행)에서 모놀리스 토큰·쿠키 그대로 사용"
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$work_dir/rsa.pem" 2>/dev/null
DB_USERNAME=identity_app DB_PASSWORD=identity_app APP_JWT_SECRET_BASE64="$hs_secret" APP_JWT_RSA_PRIVATE_KEY="$(cat "$work_dir/rsa.pem")" APP_JWT_RSA_KEY_ID=rehearsal \
    SERVER_PORT=$port_identity java -jar "$identity_jar" >"$work_dir/identity.log" 2>&1 &
identity_pid=$!
wait_started "$work_dir/identity.log"
api="http://localhost:$port_identity/api/v1"
echo "  내 정보(모놀리스 access 토큰 그대로) → $(status "$api/users/me" -H "Authorization: Bearer $access")"
echo "  회사 구성원 조회 → $(status "$api/companies/$company_id/members" -H "Authorization: Bearer $access")"
echo "  토큰 갱신(모놀리스 refresh 쿠키 그대로) → $(status -b "$work_dir/cookies" -c "$work_dir/cookies" -X POST "$api/auth/refresh")"
new_access="$(json "['accessToken']" < "$work_dir/out.json")"
echo "  내 정보(새 RS256 토큰) → $(status "$api/users/me" -H "Authorization: Bearer $new_access")"
echo "  로그아웃 → $(status -b "$work_dir/cookies" -X POST "$api/auth/logout")"
echo "  로그아웃 후 새 토큰으로 내 정보 → $(status "$api/users/me" -H "Authorization: Bearer $new_access")"

echo "[5/5] 정리 (앱 종료, DB·키 삭제)"
finished=1
