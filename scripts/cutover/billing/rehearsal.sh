#!/usr/bin/env bash
# billing 전환 리허설: API 정상 흐름 + SQL 경계값 + 이전 전후 API 대조.
set -Eeuo pipefail
exec </dev/null
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"; cd "$root"
tmp="$(mktemp -d)"; db=billing_cutover_rehearsal; mono_pid=""; identity_pid=""; project_pid=""; change_pid=""; billing_pid=""
mono_dir="${MONOLITH_DIR:-$root/../weave-backend}"; pg_container="${PG_CONTAINER:-weave-postgres}"; pg_port="${PG_PORT:-5432}"
p_mono=18180; p_billing=18182; p_project=18183; p_identity=18184; p_change=18185
psql_db(){ docker exec -i "$pg_container" psql -q -U weave -v ON_ERROR_STOP=1 "$@"; }
cleanup(){ set +e; for p in "$mono_pid" "$identity_pid" "$project_pid" "$change_pid" "$billing_pid"; do [[ -n "$p" ]] && kill "$p" 2>/dev/null; done; sleep 2; psql_db -d weave -c "DROP DATABASE IF EXISTS $db" >/dev/null 2>&1; rm -rf "$tmp"; }; trap cleanup EXIT
wait_started(){ for _ in $(seq 1 120); do grep -q 'Started ' "$1" && return; grep -q 'APPLICATION FAILED' "$1" && break; sleep 1; done; tail -50 "$1" >&2; return 1; }
field(){ python3 -c "import json,sys; print(json.load(open(sys.argv[1]))$2)" "$1"; }
expect(){ local want="$1" label="$2"; shift 2; local got; got="$(curl -sS -o "$tmp/last.json" -w '%{http_code}' "$@")"; echo "  $label → $got (기대 $want)"; [[ "$got" == "$want" ]] || { head -c 500 "$tmp/last.json" >&2; exit 1; }; }
save(){ local name="$1" url="$2"; shift 2; curl -sSf "$url" "$@" >"$tmp/$name.json"; }
same(){ python3 - "$tmp/$1.json" "$tmp/$2.json" <<'PY'
import json,sys
left=json.load(open(sys.argv[1])); right=json.load(open(sys.argv[2]))
if left in ([],{} ) or right in ([],{}): raise SystemExit('비어 있는 API 응답은 비교할 수 없습니다')
if left != right: raise SystemExit('API 응답 차이')
for path in sys.argv[1:]: print(f'  비교 {path}: {len(open(path,"rb").read())} bytes')
PY
}
start(){
  local name="$1" port="$2" jar="$3"; shift 3
  env DB_URL="$DB_URL" DB_USERNAME=weave DB_PASSWORD=weave GOOGLE_CLIENT_ID=rehearsal SPRING_PROFILES_ACTIVE=default SERVER_PORT="$port" "$@" java -jar "$jar" >"$tmp/$name.log" 2>&1 &
  local pid=$!; case "$name" in identity) identity_pid=$pid;; project) project_pid=$pid;; change) change_pid=$pid;; billing) billing_pid=$pid;; esac
  wait_started "$tmp/$name.log"
}

echo '[1/9] 빌드·DB 준비'
"$mono_dir/gradlew" -p "$mono_dir" bootJar -x test --quiet; ./gradlew :identity-service:bootJar :project-service:bootJar :change-service:bootJar :billing-service:bootJar --quiet
mono_jar="$(ls "$mono_dir"/build/libs/*.jar | grep -v plain | head -1)"; identity_jar="$(ls identity-service/build/libs/*.jar | grep -v plain | head -1)"; project_jar="$(ls project-service/build/libs/*.jar | grep -v plain | head -1)"; change_jar="$(ls change-service/build/libs/*.jar | grep -v plain | head -1)"; billing_jar="$(ls billing-service/build/libs/*.jar | grep -v plain | head -1)"
hs="$(openssl rand -base64 32)"; token="$(openssl rand -hex 32)"; export DB_URL="jdbc:postgresql://localhost:$pg_port/$db" DB_USERNAME=weave DB_PASSWORD=weave GOOGLE_CLIENT_ID=rehearsal SPRING_PROFILES_ACTIVE=local SQS_ENABLED=false
psql_db -d weave -c "DROP DATABASE IF EXISTS $db" -c "CREATE DATABASE $db" >/dev/null 2>&1

echo '[2/9] 모놀리스 회원·회사·프로젝트·직무'
APP_JWT_SECRET_BASE64="$hs" SERVER_PORT=$p_mono java -jar "$mono_jar" >"$tmp/mono.log" 2>&1 & mono_pid=$!; wait_started "$tmp/mono.log"; api="http://localhost:$p_mono/api/v1"
email="billing-cutover-$(date +%s)@example.test"; password="LocalOnly-$(openssl rand -hex 8)"
curl -sf -X POST "$api/auth/email-verifications" -H 'Content-Type: application/json' -d "{\"name\":\"tester\",\"email\":\"$email\"}" >/dev/null; sleep 1
code="$(grep "to=$email" "$tmp/mono.log" | tail -1 | sed -E 's/.*인증번호 ([0-9]{6}).*/\1/')"; vtoken="$(curl -sf -X POST "$api/auth/email-verifications/confirm" -H 'Content-Type: application/json' -d "{\"email\":\"$email\",\"code\":\"$code\"}" | python3 -c "import json,sys;print(json.load(sys.stdin)['verificationToken'])")"; curl -sf -X POST "$api/auth/register" -H 'Content-Type: application/json' -d "{\"name\":\"tester\",\"email\":\"$email\",\"password\":\"$password\",\"verificationToken\":\"$vtoken\"}" >/dev/null; access="$(curl -sf -X POST "$api/auth/login" -H 'Content-Type: application/json' -d "{\"email\":\"$email\",\"password\":\"$password\"}" | python3 -c "import json,sys;print(json.load(sys.stdin)['accessToken'])")"; company="$(curl -sf -X POST "$api/companies" -H "Authorization: Bearer $access" -H 'Content-Type: application/json' -d '{"companyName":"billing-cutover"}' | python3 -c "import json,sys;print(json.load(sys.stdin)['companyId'])")"; auth=(-H "Authorization: Bearer $access" -H "X-Company-Id: $company" -H 'Content-Type: application/json'); project="$(curl -sf -X POST "$api/projects" "${auth[@]}" -d '{"projectName":"billing-cutover","customerName":"customer","contractType":"FIXED_PRICE","projectCurrency":"KRW"}' | python3 -c "import json,sys;print(json.load(sys.stdin)['projectId'])")"; role="$(curl -sf -X POST "$api/job-roles" "${auth[@]}" -d '{"jobRoleCode":"FE","jobRoleName":"Frontend"}' | python3 -c "import json,sys;print(json.load(sys.stdin)['jobRoleId'])")"; member="$(psql_db -d "$db" -Atc "select company_member_id from public.company_member where company_id='$company' limit 1")"

echo '[3/9] 합의 SQL과 청구 API 흐름'
agreement=00000000-0000-0000-0000-000000000931; item=00000000-0000-0000-0000-000000000932; evidence_acceptance=00000000-0000-0000-0000-000000000961; evidence_billing=00000000-0000-0000-0000-000000000962; evidence_customer=00000000-0000-0000-0000-000000000963
psql_db -d "$db" -v project="$project" -v company="$company" -v member="$member" -v agreement="$agreement" -v item="$item" <<'SQL'
INSERT INTO public.file_object(file_object_id,company_id,created_at,created_by,file_purpose,mime_type,object_key,original_filename,sha256,size_bytes,upload_status,project_id) VALUES
 ('00000000-0000-0000-0000-000000000930',:'company'::uuid,now(),:'member'::uuid,'CONTRACT_DOCUMENT','application/pdf','rehearsal/contract.pdf','contract.pdf',repeat('0',64),1,'UPLOADED',:'project'::uuid),
 ('00000000-0000-0000-0000-000000000961',:'company'::uuid,now(),:'member'::uuid,'ACCEPTANCE_EVIDENCE','application/pdf','rehearsal/acceptance.pdf','acceptance.pdf',repeat('1',64),1,'UPLOADED',:'project'::uuid),
 ('00000000-0000-0000-0000-000000000962',:'company'::uuid,now(),:'member'::uuid,'BILLING_EVIDENCE','application/pdf','rehearsal/billing.pdf','billing.pdf',repeat('2',64),1,'UPLOADED',:'project'::uuid),
 ('00000000-0000-0000-0000-000000000963',:'company'::uuid,now(),:'member'::uuid,'CUSTOMER_EVIDENCE','application/pdf','rehearsal/customer.pdf','customer.pdf',repeat('3',64),1,'UPLOADED',:'project'::uuid);
SQL
baseline=00000000-0000-0000-0000-000000000946
psql_db -d "$db" -v project="$project" -v member="$member" -v baseline="$baseline" <<'SQL'
INSERT INTO public.document(document_id,created_at,created_by,document_title,document_type,document_subtype,project_id,document_code) VALUES ('00000000-0000-0000-0000-000000000947',now(),:'member'::uuid,'baseline','CONTRACT','CONTRACT',:'project'::uuid,'B-1');
INSERT INTO public.document_version(document_version_id,created_at,created_by,document_approval_status,document_effective_date,document_version_no,extraction_status,document_id,file_object_id) VALUES ('00000000-0000-0000-0000-000000000948',now(),:'member'::uuid,'APPROVED','2026-11-30',1,'READY','00000000-0000-0000-0000-000000000947','00000000-0000-0000-0000-000000000930');
INSERT INTO public.baseline(baseline_id,baseline_effective_date,baseline_status,baseline_version_no,change_reason,created_at,created_by,project_id) VALUES (:'baseline'::uuid,'2026-11-30','ACTIVE',1,'billing rehearsal',now(),:'member'::uuid,:'project'::uuid);
INSERT INTO public.baseline_document(baseline_document_id,baseline_id,document_version_id,judgment_role) VALUES ('00000000-0000-0000-0000-000000000949',:'baseline'::uuid,'00000000-0000-0000-0000-000000000948','BASELINE');
SQL
expect 201 '변경 요청' -X POST "$api/projects/$project/change-requests" "${auth[@]}" -d '{"title":"billing rehearsal","priority":"HIGH","originalText":"billing","channel":"EMAIL","receivedAt":"2026-11-30T00:00:00Z"}'
cr="$(field "$tmp/last.json" "['changeRequestId']")"; expect 201 '검토 버전' -X POST "$api/projects/$project/change-requests/$cr/review-versions" "${auth[@]}" -d '{}'; rv="$(field "$tmp/last.json" "['reviewVersionId']")"; expect 200 '검토 항목 2개' -X PUT "$api/projects/$project/change-requests/$cr/review-versions/$rv/items" "${auth[@]}" -d '{"expectedItemRevision":0,"reason":"billing","items":[{"itemType":"FUNCTIONAL","content":"billing item","predecessorItemIds":[]},{"itemType":"FUNCTIONAL","content":"unbilled billing item","predecessorItemIds":[]}]}'
request_item="$(field "$tmp/last.json" "['items'][0]['requestItemId']")"
request_item_unbilled="$(field "$tmp/last.json" "['items'][1]['requestItemId']")"
psql_db -d "$db" -v project="$project" -v member="$member" -v agreement="$agreement" -v item="$item" -v rv="$rv" -v request_item="$request_item" -v request_item_unbilled="$request_item_unbilled" <<'SQL'
INSERT INTO public.proposal_version(proposal_version_id,created_at,created_by,proposal_currency,proposal_text,proposal_version_no,proposed_amount,review_version_id) VALUES ('00000000-0000-0000-0000-000000000951',now(),:'member'::uuid,'KRW','billing',1,150000,:'rv'::uuid);
INSERT INTO public.internal_approval(internal_approval_id,company_member_id,internal_approval_status,proposal_version_id,requested_at,requester_member_id) VALUES ('00000000-0000-0000-0000-000000000950',:'member'::uuid,'APPROVED','00000000-0000-0000-0000-000000000951',now(),:'member'::uuid);
INSERT INTO public.delivery_record(delivery_record_id,created_by,delivery_channel,delivery_recipient,internal_approval_id,sent_at) VALUES ('00000000-0000-0000-0000-000000000952',:'member'::uuid,'EMAIL','rehearsal','00000000-0000-0000-0000-000000000950',now());
INSERT INTO public.customer_response(customer_response_id,created_at,created_by,responder_name,response_confirmed_at,response_status,delivery_record_id) VALUES ('00000000-0000-0000-0000-000000000953',now(),:'member'::uuid,'rehearsal',now(),'ACCEPTED','00000000-0000-0000-0000-000000000952');
INSERT INTO public.response_evidence(response_evidence_id,file_object_id,customer_response_id) VALUES ('00000000-0000-0000-0000-000000000964','00000000-0000-0000-0000-000000000963','00000000-0000-0000-0000-000000000953');
INSERT INTO public.change_agreement(change_agreement_id,acceptance_required,agreed_amount,agreement_commercial_decision,agreement_currency,completion_required,created_by,finalized_at,project_id,customer_response_id) VALUES (:'agreement'::uuid,false,150000,'PAID','KRW',false,:'member'::uuid,now(),:'project'::uuid,'00000000-0000-0000-0000-000000000953');
INSERT INTO public.agreement_item(agreement_item_id,agreed_amount,agreed_scope,charge_type,request_item_id,change_agreement_id,stable_item_key) VALUES (:'item'::uuid,100000,'rehearsal','PAID',:'request_item'::uuid,:'agreement'::uuid,'00000000-0000-0000-0000-000000000954');
INSERT INTO public.agreement_item(agreement_item_id,agreed_amount,agreed_scope,charge_type,request_item_id,change_agreement_id,stable_item_key) VALUES ('00000000-0000-0000-0000-000000000965',50000,'unbilled rehearsal','PAID',:'request_item_unbilled'::uuid,:'agreement'::uuid,'00000000-0000-0000-0000-000000000966');
INSERT INTO public.billing_candidate(billing_candidate_id,agreement_item_id,billing_ratio,checked_at,eligibility_status,project_id) VALUES ('00000000-0000-0000-0000-000000000967','00000000-0000-0000-0000-000000000965',100,now(),'ELIGIBLE',:'project'::uuid);
SQL
# 2ad232d BillingDtos/Controller 대조: 실행 agreementItemId, 상태 status/reason/completedDate,
# 결과 efforts[jobRoleId,actualMd,actualInternalRate,note], 검수 status/note/confirmedAt/evidenceFileIds,
# 조건 text/evidenceFileId, 조건 상태 status/reason, 후보 agreementItemId/billingRatio,
# 청구서 projectId/description/items[billingCandidateId,amount]/taxAmount/billingDate/dueDate,
# 발행 externalInvoiceNumber/issuedDate/dueDate/correctionNote/evidenceFileIds.
expect 201 '실행 생성' -X POST "$api/billing/executions" "${auth[@]}" -d "{\"agreementItemId\":\"$item\"}"
execution="$(field "$tmp/last.json" "['id']")"
expect 200 'IN_PROGRESS' -X PATCH "$api/billing/executions/$execution/status" "${auth[@]}" -d '{"status":"IN_PROGRESS","reason":"start"}'
expect 200 'COMPLETED' -X PATCH "$api/billing/executions/$execution/status" "${auth[@]}" -d '{"status":"COMPLETED","reason":"done","completedDate":"2026-11-30"}'
expect 200 '실제 공수' -X POST "$api/billing/executions/$execution/results" "${auth[@]}" -d "{\"efforts\":[{\"jobRoleId\":\"$role\",\"actualMd\":1.25,\"actualInternalRate\":80000,\"note\":\"rehearsal\"}]}"
expect 201 '검수' -X POST "$api/billing/executions/$execution/acceptances" "${auth[@]}" -d "{\"status\":\"APPROVED\",\"note\":\"approved\",\"confirmedAt\":\"2026-11-30T00:00:00Z\",\"evidenceFileIds\":[\"$evidence_acceptance\"]}"
expect 201 '조건' -X POST "$api/billing/agreements/$agreement/conditions" "${auth[@]}" -d "{\"text\":\"approved\",\"evidenceFileId\":\"$evidence_billing\"}"
condition="$(field "$tmp/last.json" "['id']")"
expect 200 '조건 충족' -X PATCH "$api/billing/conditions/$condition/status" "${auth[@]}" -d '{"status":"SATISFIED","reason":"verified"}'
expect 201 '후보' -X POST "$api/billing/candidates" "${auth[@]}" -d "{\"agreementItemId\":\"$item\",\"billingRatio\":100}"
candidate="$(field "$tmp/last.json" "['id']")"
expect 201 '첫 청구서 60000' -X POST "$api/billing/invoices" "${auth[@]}" -d "{\"projectId\":\"$project\",\"description\":\"rehearsal-1\",\"items\":[{\"billingCandidateId\":\"$candidate\",\"amount\":60000}],\"taxAmount\":6000,\"billingDate\":\"2026-11-30\"}"
draft1="$(field "$tmp/last.json" "['id']")"
expect 201 '첫 청구서 발행' -X POST "$api/billing/invoices/$draft1/issues" "${auth[@]}" -d "{\"externalInvoiceNumber\":\"CUTOVER-30-1\",\"issuedDate\":\"2026-11-30\",\"evidenceFileIds\":[\"$evidence_billing\"]}"
expect 201 '두 번째 청구서 40000' -X POST "$api/billing/invoices" "${auth[@]}" -d "{\"projectId\":\"$project\",\"description\":\"rehearsal-2\",\"items\":[{\"billingCandidateId\":\"$candidate\",\"amount\":40000}],\"taxAmount\":4000,\"billingDate\":\"2026-11-30\"}"
draft2="$(field "$tmp/last.json" "['id']")"
expect 201 '두 번째 청구서 발행' -X POST "$api/billing/invoices/$draft2/issues" "${auth[@]}" -d "{\"externalInvoiceNumber\":\"CUTOVER-30-2\",\"issuedDate\":\"2026-11-30\",\"evidenceFileIds\":[\"$evidence_billing\"]}"

echo '[4/9] 정산 계획 3회차 저장과 입금 2건'
today="$(date -u +%F)"
echo "  입금 기준일: $today"
save plan-before "$api/billing/projects/$project/settlement-plan" "${auth[@]}"
rev="$(field "$tmp/plan-before.json" "['revision']")"
hash="$(field "$tmp/plan-before.json" "['contextHash']")"
rows="[{\"id\":\"00000000-0000-0000-0000-000000000933\",\"installment\":\"1\",\"name\":\"a\",\"basis\":\"invoice\",\"amount\":60000,\"invoiceId\":\"$draft1\"},{\"id\":\"00000000-0000-0000-0000-000000000934\",\"installment\":\"2\",\"name\":\"b\",\"basis\":\"invoice\",\"amount\":40000,\"invoiceId\":\"$draft2\"},{\"id\":\"00000000-0000-0000-0000-000000000935\",\"installment\":\"3\",\"name\":\"c\",\"basis\":\"plan only\",\"amount\":0}]"
curl -sSf -X PUT "$api/billing/projects/$project/settlement-plan" "${auth[@]}" -d "{\"expectedRevision\":$rev,\"expectedContextHash\":\"$hash\",\"rows\":$rows}" >"$tmp/last.json"
rev="$(field "$tmp/last.json" "['revision']")"
curl -sSf -X POST "$api/billing/projects/$project/settlement-plan/receipts" "${auth[@]}" -d "{\"expectedRevision\":$rev,\"invoiceId\":\"$draft1\",\"receivedAt\":\"$today\",\"note\":\"first\"}" >"$tmp/last.json"
rev="$(field "$tmp/last.json" "['revision']")"
curl -sSf -X POST "$api/billing/projects/$project/settlement-plan/receipts" "${auth[@]}" -d "{\"expectedRevision\":$rev,\"invoiceId\":\"$draft2\",\"receivedAt\":\"$today\",\"note\":\"second\"}" >/dev/null

echo '[5/9] 모놀리스 응답 저장'
for pair in "execution:/billing/executions/$execution" "acceptance:/billing/executions/$execution/acceptance" "candidates:/billing/projects/$project/candidates" "invoices:/billing/projects/$project/invoices" "plan:/billing/projects/$project/settlement-plan" "financial:/billing/projects/$project/financial-changes"; do name="${pair%%:*}"; path="${pair#*:}"; save "mono-$name" "$api$path" "${auth[@]}"; done
save mono-project-summary "$api/projects/summary" "${auth[@]}"
python3 - "$tmp/mono-project-summary.json" "$project" <<'PY'
import json,sys
data=json.load(open(sys.argv[1])); project=sys.argv[2]
json.dump({project: data.get('unbilled', [])}, open(sys.argv[1].replace('mono-project-summary','mono-unbilled'),'w'))
PY

echo '[6/9] 두 번째 프로젝트와 SQL 경계값'
project2="$(curl -sSf -X POST "$api/projects" "${auth[@]}" -d '{"projectName":"boundary","customerName":"boundary","contractType":"FIXED_PRICE","projectCurrency":"KRW"}' | python3 -c "import json,sys;print(json.load(sys.stdin)['projectId'])")"; role2="$(curl -sSf -X POST "$api/job-roles" "${auth[@]}" -d '{"jobRoleCode":"QA","jobRoleName":"QA"}' | python3 -c "import json,sys;print(json.load(sys.stdin)['jobRoleId'])")"; agreement2=00000000-0000-0000-0000-000000000936; item2=00000000-0000-0000-0000-000000000937
baseline2=00000000-0000-0000-0000-000000000955
psql_db -d "$db" -v project="$project2" -v member="$member" -v baseline="$baseline2" <<'SQL'
INSERT INTO public.baseline(baseline_id,baseline_effective_date,baseline_status,baseline_version_no,change_reason,created_at,created_by,project_id) VALUES (:'baseline'::uuid,'2026-11-30','ACTIVE',1,'boundary',now(),:'member'::uuid,:'project'::uuid);
SQL
expect 201 '경계 변경 요청' -X POST "$api/projects/$project2/change-requests" "${auth[@]}" -d '{"title":"boundary","priority":"HIGH","originalText":"boundary","channel":"EMAIL","receivedAt":"2026-11-30T00:00:00Z"}'; cr2="$(field "$tmp/last.json" "['changeRequestId']")"; expect 201 '경계 검토 버전' -X POST "$api/projects/$project2/change-requests/$cr2/review-versions" "${auth[@]}" -d '{}'; rv2="$(field "$tmp/last.json" "['reviewVersionId']")"; expect 200 '경계 검토 항목' -X PUT "$api/projects/$project2/change-requests/$cr2/review-versions/$rv2/items" "${auth[@]}" -d '{"expectedItemRevision":0,"reason":"boundary","items":[{"itemType":"FUNCTIONAL","content":"boundary","predecessorItemIds":[]}]}'
request_item2="$(field "$tmp/last.json" "['items'][0]['requestItemId']")"; agreement_response2=00000000-0000-0000-0000-000000000956
psql_db -d "$db" -v project="$project2" -v member="$member" -v agreement="$agreement2" -v item="$item2" -v role="$role2" -v rv="$rv2" -v request_item="$request_item2" -v response="$agreement_response2" <<'SQL'
INSERT INTO public.proposal_version(proposal_version_id,created_at,created_by,proposal_currency,proposal_text,proposal_version_no,proposed_amount,review_version_id) VALUES ('00000000-0000-0000-0000-000000000957',now(),:'member'::uuid,'KRW','boundary',1,9999999999999999.99,:'rv'::uuid);
INSERT INTO public.internal_approval(internal_approval_id,company_member_id,internal_approval_status,proposal_version_id,requested_at,requester_member_id) VALUES ('00000000-0000-0000-0000-000000000958',:'member'::uuid,'APPROVED','00000000-0000-0000-0000-000000000957',now(),:'member'::uuid);
INSERT INTO public.delivery_record(delivery_record_id,created_by,delivery_channel,delivery_recipient,internal_approval_id,sent_at) VALUES ('00000000-0000-0000-0000-000000000959',:'member'::uuid,'EMAIL','boundary','00000000-0000-0000-0000-000000000958',now());
INSERT INTO public.customer_response(customer_response_id,created_at,created_by,responder_name,response_confirmed_at,response_status,delivery_record_id) VALUES (:'response'::uuid,now(),:'member'::uuid,'boundary',now(),'ACCEPTED','00000000-0000-0000-0000-000000000959');
INSERT INTO public.change_agreement(change_agreement_id,acceptance_required,agreed_amount,agreement_commercial_decision,agreement_currency,completion_required,created_by,finalized_at,project_id,customer_response_id) VALUES (:'agreement'::uuid,false,9999999999999999.99,'PAID','KRW',false,:'member'::uuid,now(),:'project'::uuid,:'response'::uuid);
INSERT INTO public.agreement_item(agreement_item_id,agreed_amount,agreed_scope,charge_type,request_item_id,change_agreement_id,stable_item_key) VALUES (:'item'::uuid,9999999999999999.99,'boundary','PAID',:'request_item'::uuid,:'agreement'::uuid,'00000000-0000-0000-0000-000000000960');
SQL
psql_db -d "$db" -v project="$project2" -v member="$member" -v agreement="$agreement2" -v item="$item2" -v role="$role2" <<'SQL'
INSERT INTO public.execution(execution_id,actual_schedule_impact,agreement_item_id,authorized_at,company_member_id,completed_date,execution_status) VALUES ('00000000-0000-0000-0000-000000000938',NULL,:'item'::uuid,now(),:'member'::uuid,NULL,'NOT_STARTED');
INSERT INTO public.actual_effort(actual_effort_id,actual_internal_rate,actual_md,created_at,created_by,effort_note,job_role_id,execution_id) VALUES ('00000000-0000-0000-0000-000000000939',0,0,now(),:'member'::uuid,NULL,:'role'::uuid,'00000000-0000-0000-0000-000000000938');
INSERT INTO public.billing_condition(billing_condition_id,change_agreement_id,checked_at,company_member_id,condition_status,condition_text,file_object_id) VALUES ('00000000-0000-0000-0000-000000000940',:'agreement'::uuid,NULL,NULL,'PENDING','boundary',NULL);
INSERT INTO public.billing_candidate(billing_candidate_id,agreement_item_id,billing_ratio,checked_at,eligibility_status,project_id) VALUES ('00000000-0000-0000-0000-000000000941',:'item'::uuid,0,NULL,'PENDING',:'project'::uuid);
INSERT INTO public.invoice_draft(invoice_draft_id,billing_date,created_at,created_by,description,draft_due_date,draft_subtotal,draft_tax_amount,draft_total_amount,project_id) VALUES ('00000000-0000-0000-0000-000000000942',NULL,now(),:'member'::uuid,'boundary',NULL,0.01,0,0.01,:'project'::uuid);
INSERT INTO public.project_settlement_plan(project_id,revision,context_hash,rows,receipts,updated_by,updated_at) VALUES (:'project'::uuid,3,'boundary',jsonb_build_array(jsonb_build_object('id','00000000-0000-0000-0000-000000000943','installment','1','name','a','basis','b','amount',0.01),jsonb_build_object('id','00000000-0000-0000-0000-000000000944','installment','2','name','b','basis','b','amount',9999999999999999.99),jsonb_build_object('id','00000000-0000-0000-0000-000000000945','installment','3','name','c','basis','b','amount',0)),jsonb_build_array(jsonb_build_object('invoiceId','00000000-0000-0000-0000-000000000942','receivedAt','2026-12-01','note','a'),jsonb_build_object('invoiceId','00000000-0000-0000-0000-000000000942','receivedAt','2026-12-15','note','b')),:'member'::uuid,now());
SQL
kill "$mono_pid"; wait "$mono_pid" 2>/dev/null || true; mono_pid=""

echo '[7/9] 네 서비스 스키마 생성·이전'
for spec in "identity:$p_identity:$identity_jar" "project:$p_project:$project_jar" "change:$p_change:$change_jar" "billing:$p_billing:$billing_jar"; do name="${spec%%:*}"; rest="${spec#*:}"; port="${rest%%:*}"; jar="${rest#*:}"; start "$name" "$port" "$jar" APP_JWT_SECRET_BASE64="$hs" INTERNAL_SERVICE_TOKEN="$token"; pid_var="${name}_pid"; kill "${!pid_var}" 2>/dev/null || true; wait "${!pid_var}" 2>/dev/null || true; printf -v "$pid_var" ''; done
psql_db -d "$db" <<'SQL'
CREATE TEMP TABLE column_diff AS SELECT coalesce(p.table_name,b.table_name) table_name,coalesce(p.ordinal_position,b.ordinal_position) ordinal_position,p.column_name public_column,b.column_name billing_column,p.data_type public_type,b.data_type billing_type FROM (SELECT table_name,ordinal_position,column_name,data_type FROM information_schema.columns WHERE table_schema='public' AND table_name IN ('execution','execution_status_history','actual_effort','acceptance_record','acceptance_evidence','billing_condition','billing_candidate','billing_evidence','invoice_draft','invoice_item','billing_record','project_settlement_plan')) p FULL JOIN (SELECT table_name,ordinal_position,column_name,data_type FROM information_schema.columns WHERE table_schema='billing' AND table_name IN ('execution','execution_status_history','actual_effort','acceptance_record','acceptance_evidence','billing_condition','billing_candidate','billing_evidence','invoice_draft','invoice_item','billing_record','project_settlement_plan')) b USING(table_name,ordinal_position) WHERE p.column_name IS DISTINCT FROM b.column_name OR p.data_type IS DISTINCT FROM b.data_type;
DO $$ BEGIN IF EXISTS(SELECT 1 FROM column_diff) THEN RAISE EXCEPTION 'public/billing column structure differs'; END IF; END $$;
SQL
psql_db -d "$db" < scripts/cutover/identity/01-migrate.sql
psql_db -d "$db" < scripts/cutover/project/01-migrate.sql
psql_db -d "$db" < scripts/cutover/change/01-migrate.sql
psql_db -d "$db" < scripts/cutover/billing/01-migrate.sql
verify_output="$(psql_db -d "$db" -At < scripts/cutover/billing/02-verify.sql)"
if [[ -n "$verify_output" ]]; then
    echo 'billing 02-verify.sql에서 차이가 발견되었습니다:' >&2
    printf '%s\n' "$verify_output" >&2
    exit 1
fi
psql_db -d "$db" -At < scripts/cutover/billing/03-check-references.sql >"$tmp/refs"
if [[ -s "$tmp/refs" ]]; then
    echo 'billing 외부 참조가 존재하지 않습니다:' >&2
    cat "$tmp/refs" >&2
    exit 1
fi
if psql_db -d "$db" < scripts/cutover/billing/01-migrate.sql >/dev/null 2>"$tmp/repeat"; then
    echo 'billing 두 번째 이전이 중단되지 않았습니다' >&2
    exit 1
fi
verify_output="$(psql_db -d "$db" -At < scripts/cutover/billing/02-verify.sql)"
if [[ -n "$verify_output" ]]; then
    echo 'billing 02-verify.sql에서 차이가 발견되었습니다:' >&2
    printf '%s\n' "$verify_output" >&2
    exit 1
fi
psql_db -d "$db" -At < scripts/cutover/billing/03-check-references.sql >"$tmp/refs"
if [[ -s "$tmp/refs" ]]; then
    echo 'billing 외부 참조가 존재하지 않습니다:' >&2
    cat "$tmp/refs" >&2
    exit 1
fi
if psql_db -d "$db" < scripts/cutover/billing/01-migrate.sql >/dev/null 2>"$tmp/repeat"; then
    echo 'billing 두 번째 이전이 중단되지 않았습니다' >&2
    exit 1
fi

echo '[8/9] 네 서비스를 HTTP 연결 상태로 기동'
openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out "$tmp/rsa.pem" 2>/dev/null
start identity "$p_identity" "$identity_jar" APP_JWT_SECRET_BASE64="$hs" APP_JWT_RSA_PRIVATE_KEY="$(cat "$tmp/rsa.pem")" APP_JWT_RSA_KEY_ID=rehearsal INTERNAL_SERVICE_TOKEN="$token"
start project "$p_project" "$project_jar" APP_JWT_SECRET_BASE64="$hs" INTERNAL_SERVICE_TOKEN="$token" IDENTITY_SERVICE_BASE_URL="http://localhost:$p_identity" APP_JWT_JWK_SET_URI="http://localhost:$p_identity/.well-known/jwks.json"
start change "$p_change" "$change_jar" APP_JWT_SECRET_BASE64="$hs" INTERNAL_SERVICE_TOKEN="$token" IDENTITY_SERVICE_BASE_URL="http://localhost:$p_identity" PROJECT_SERVICE_BASE_URL="http://localhost:$p_project" APP_JWT_JWK_SET_URI="http://localhost:$p_identity/.well-known/jwks.json"
start billing "$p_billing" "$billing_jar" APP_JWT_SECRET_BASE64="$hs" INTERNAL_SERVICE_TOKEN="$token" IDENTITY_SERVICE_BASE_URL="http://localhost:$p_identity" PROJECT_SERVICE_BASE_URL="http://localhost:$p_project" CHANGE_SERVICE_BASE_URL="http://localhost:$p_change" APP_JWT_JWK_SET_URI="http://localhost:$p_identity/.well-known/jwks.json"

echo '[9/9] MSA API·미청구 합산·인증 비교'
msa="http://localhost:$p_billing/api/v1"; for pair in "execution:/billing/executions/$execution" "acceptance:/billing/executions/$execution/acceptance" "candidates:/billing/projects/$project/candidates" "invoices:/billing/projects/$project/invoices" "plan:/billing/projects/$project/settlement-plan" "financial:/billing/projects/$project/financial-changes"; do name="${pair%%:*}"; path="${pair#*:}"; save "msa-$name" "$msa$path" "${auth[@]}"; same "mono-$name" "msa-$name"; done
curl -sSf -X POST "http://localhost:$p_billing/internal/v1/billing/projects/unbilled-summaries" -H "X-Internal-Token: $token" -H 'Content-Type: application/json' -d "{\"projectIds\":[\"$project\"]}" >"$tmp/msa-unbilled.json"
python3 - "$tmp/mono-unbilled.json" "$tmp/msa-unbilled.json" <<'PY'
import json,sys
def n(x): return sorted((n(v) for v in x),key=str) if isinstance(x,list) else {k:n(v) for k,v in x.items()} if isinstance(x,dict) else x
left=json.load(open(sys.argv[1])); right=json.load(open(sys.argv[2]))
if left in ([],{}) or right in ([],{}) or not any(left.values()) or not any(right.values()): raise SystemExit('비어 있는 미청구 합산은 비교할 수 없습니다')
if n(left) != n(right): raise SystemExit('미청구 합산 불일치')
for path in sys.argv[1:]: print(f'  미청구 합산 {path}: {len(open(path,"rb").read())} bytes')
PY
expect 401 '내부 토큰 없는 요청' -X POST "http://localhost:$p_billing/internal/v1/billing/projects/unbilled-summaries" -H 'Content-Type: application/json' -d "{\"projectIds\":[\"$project\"]}"
echo '리허설 완료'
