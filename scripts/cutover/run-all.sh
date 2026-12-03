#!/usr/bin/env bash
# 일괄 전환 당일의 데이터 이전과 대조를 순서대로 실행한다.
set -Eeuo pipefail
finished=0

root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$root"

db="${CUTOVER_DB:-${1:-}}"
assume_yes=0
if [[ "${1:-}" == "--yes" ]]; then db="${CUTOVER_DB:-}"; assume_yes=1; fi
if [[ "${2:-}" == "--yes" ]]; then assume_yes=1; fi
if [[ -z "$db" ]]; then
  echo '사용법: scripts/cutover/run-all.sh [DB_NAME] [--yes]' >&2
  exit 2
fi

pg_container="${PG_CONTAINER:-}"
if [[ -n "$pg_container" ]]; then
  pg_user="${PGUSER:-weave_cutover}"
  psql_db() { docker exec -i "$pg_container" psql -q -U "$pg_user" -v ON_ERROR_STOP=1 "$@"; }
  target="컨테이너=$pg_container DB=$db 계정=$pg_user"
else
  pg_user="${PGUSER:-weave_cutover}"
  psql_db() { psql -v ON_ERROR_STOP=1 "$@"; }
  target="호스트=${PGHOST:-localhost} 포트=${PGPORT:-5432} DB=$db 계정=$pg_user"
fi

fail() {
  echo "전환 중단: $1" >&2
  echo '전체 전환을 중단하고 인프라 경로를 모놀리스로 복귀하십시오.' >&2
  echo '원본 public 스키마는 수정하지 않았으며, 이 스크립트는 되돌리기 작업을 수행하지 않습니다.' >&2
  exit 1
}

echo "접속 대상: $target"
if [[ "$assume_yes" -eq 0 && "${CUTOVER_ASSUME_YES:-0}" != 1 ]]; then
  printf '이 대상에 전환 SQL을 실행하려면 YES를 입력하십시오: '
  read -r confirmation
  if [[ "$confirmation" != YES ]]; then fail '확인 입력이 일치하지 않습니다.'; fi
fi

identity_tables='app_user company company_member project_member auth_session email_verification password_reset_token audit_event'
project_tables='project job_role file_object document document_version document_chunk baseline baseline_document rate_card_version role_rate rate_card_import_history project_margin_basis document_review document_review_finding'
change_tables='delivery_record customer_response change_request review_version request_source request_item question_answer request_note request_attachment pm_judgment item_evidence judgment_evidence estimate_line estimate_calculation_snapshot proposal_version internal_approval ai_analysis change_agreement agreement_item mail_connection mail_sender_rule response_evidence analysis_run analysis_run_agent run_coordination run_input run_operation run_result run_review_resolution'
billing_tables='execution execution_status_history actual_effort acceptance_record acceptance_evidence billing_condition billing_candidate billing_evidence invoice_draft invoice_item billing_record project_settlement_plan'

tmp="$(mktemp -d)"
cleanup() {
  set +e
  rm -rf "$tmp"
  if [[ "$finished" != 1 ]]; then
    echo '스크립트가 끝까지 실행되지 않았습니다' >&2
    exit 1
  fi
}
trap cleanup EXIT
public_rows_found=0

check_table() {
  local schema="$1" table="$2" count
  if ! psql_db -d "$db" -Atc "SELECT 1 FROM information_schema.tables WHERE table_schema='$schema' AND table_name='$table'" | grep -q '^1$'; then
    fail "$schema.$table 테이블이 없습니다. Flyway 상태를 확인하십시오."
  fi
  count="$(psql_db -d "$db" -Atc "SELECT count(*) FROM $schema.\"$table\"")"
  if [[ "$schema" == public && "$count" != 0 ]]; then public_rows_found=1; fi
  if [[ "$schema" != public && "$count" != 0 ]]; then
    fail "$schema.$table 대상 테이블이 비어 있지 않습니다 (현재 ${count}행)."
  fi
}

check_table_set() {
  local schema="$1" expected="$2" expected_file="$tmp/$schema.expected" actual_file="$tmp/$schema.actual" differences
  printf '%s\n' $expected | sort >"$expected_file"
  psql_db -d "$db" -Atc "SELECT table_name FROM information_schema.tables WHERE table_schema='$schema' AND table_type='BASE TABLE' AND table_name <> 'flyway_schema_history' ORDER BY table_name" >"$actual_file"
  if ! differences="$(diff -u "$expected_file" "$actual_file")"; then
    echo "$schema 스키마의 테이블 목록이 run-all.sh 목록과 다릅니다:" >&2
    printf '%s\n' "$differences" >&2
    fail "$schema 테이블 목록 점검"
  fi
}

echo '[사전 점검] 스키마·테이블·대상 빈 상태 확인'
for schema in identity project change billing; do
  if ! psql_db -d "$db" -Atc "SELECT 1 FROM information_schema.schemata WHERE schema_name='$schema'" | grep -q '^1$'; then
    fail "$schema 스키마가 없습니다. Flyway를 먼저 실행하십시오."
  fi
done
check_table_set identity "$identity_tables"
# Local-only compatibility: new company/override tables have no monolith counterpart.
# Only the explicitly listed, empty tables may be present. Production stays strict.
if [[ "${CUTOVER_LOCAL_RATE_EXTRAS:-0}" == 1 ]]; then
  [[ "$pg_container" == weave-msa-postgres ]] || fail 'local rate extras are allowed only in weave-msa-postgres'
  check_table_set public "$identity_tables $project_tables $change_tables $billing_tables"
  project_extras='company_rate_card_lock company_rate_card_version company_rate_card_row effective_rate_card_snapshot effective_rate_card_row project_rate_card_direct_import'
  actual_extras=''
  for table in $project_extras; do
    if psql_db -d "$db" -Atc "SELECT 1 FROM information_schema.tables WHERE table_schema='project' AND table_name='$table'" | grep -q '^1$'; then
      check_table project "$table"
      actual_extras="$actual_extras $table"
    fi
  done
  check_table_set project "$project_tables $actual_extras"
else
  check_table_set project "$project_tables"
fi
check_table_set change "$change_tables"
check_table_set billing "$billing_tables"
for table in $identity_tables; do check_table identity "$table"; check_table public "$table"; done
for table in $project_tables; do check_table project "$table"; check_table public "$table"; done
for table in $change_tables; do check_table change "$table"; check_table public "$table"; done
for table in $billing_tables; do check_table billing "$table"; check_table public "$table"; done
if [[ "$public_rows_found" -eq 0 ]]; then fail 'public 원본 데이터가 없습니다.'; fi

run_sql() {
  local service="$1" step="$2" file="$3" output="$4" started ended
  started="$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
  echo "[$started] $service $step 시작"
  local verify_flags=()
  if [[ "$service" == project && "$step" == 02-verify && "${CUTOVER_LOCAL_RATE_EXTRAS:-0}" == 1 ]]; then
    verify_flags=(-v local_msa_extras=1)
  fi
  if ! psql_db -d "$db" -At ${verify_flags[@]+"${verify_flags[@]}"} < "$file" >"$output"; then
    echo "[$(date -u '+%Y-%m-%dT%H:%M:%SZ')] $service $step SQL 오류" >&2
    cat "$output" >&2
    fail "$service $step"
  fi
  ended="$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
  if [[ "$step" == *verify* || "$step" == *references* ]]; then
    if [[ -s "$output" ]]; then
      echo "[$ended] $service $step 실패: 차이 $(wc -l <"$output" | tr -d ' ')행" >&2
      cat "$output" >&2
      fail "$service ${step}에서 0행이 아닌 결과"
    fi
    echo "[$ended] $service $step 완료: 0행"
  else
    echo "[$ended] $service $step 완료"
    if [[ "$step" == '01-migrate' ]]; then
      case "$service" in
        identity) tables="$identity_tables";;
        project) tables="$project_tables";;
        change) tables="$change_tables";;
        billing) tables="$billing_tables";;
      esac
      for table in $tables; do
        echo "  $service.$table: $(psql_db -d "$db" -Atc "SELECT count(*) FROM $service.\"$table\"")행"
      done
    fi
  fi
}

run_sql identity '01-migrate' scripts/cutover/identity/01-migrate.sql "$tmp/identity-01"
run_sql identity '02-verify' scripts/cutover/identity/02-verify.sql "$tmp/identity-02"
run_sql project '01-migrate' scripts/cutover/project/01-migrate.sql "$tmp/project-01"
run_sql project '02-verify' scripts/cutover/project/02-verify.sql "$tmp/project-02"
run_sql change '01-migrate' scripts/cutover/change/01-migrate.sql "$tmp/change-01"
run_sql change '02-verify' scripts/cutover/change/02-verify.sql "$tmp/change-02"
run_sql billing '01-migrate' scripts/cutover/billing/01-migrate.sql "$tmp/billing-01"
run_sql billing '02-verify' scripts/cutover/billing/02-verify.sql "$tmp/billing-02"
run_sql billing '03-check-references' scripts/cutover/billing/03-check-references.sql "$tmp/billing-03"
echo "[$(date -u '+%Y-%m-%dT%H:%M:%SZ')] 전체 전환 데이터 단계 완료"
finished=1
