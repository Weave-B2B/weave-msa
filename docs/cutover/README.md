# 일괄 전환 런북

모든 서비스는 한 번의 점검 창에서 함께 전환한다. 세부 SQL과 서비스별 확인 항목은 [`identity-service.md`](identity-service.md), [`project-service.md`](project-service.md), [`change-service.md`](change-service.md), [`billing-service.md`](billing-service.md)를 따른다.

## 기준 모놀리스와 확인 범위

| 항목 | 값 |
| --- | --- |
| 스크립트가 맞춰진 모놀리스 DB 구조 | Flyway `V18`까지 (MSA project 마이그레이션 `V5`·`V6`, 서비스별 반영 기준은 `docs/monolith-sync.md`) |
| 마지막으로 리허설한 모놀리스 | `dev`의 `a9d6efe` (2026-12-01) |
| 옮기는 테이블 | 63개 (identity 8, project 14, change 29, billing 12). 모놀리스 `public`의 테이블 전체에서 `flyway_schema_history`만 뺀 목록과 같다 |

모놀리스에 새 Flyway 파일(`V17` 이후)이 생기거나 테이블·칸이 바뀌면, 해당 서비스의 마이그레이션과 `01-migrate.sql`·`02-verify.sql`·`run-all.sh` 테이블 목록을 맞춘 뒤 위 표를 갱신하고 리허설을 다시 돌린다. 반영하지 않고 실행하면 `run-all.sh` 시작 전 점검(테이블 목록)이나 대조(한쪽에만 있는 칸)에서 멈춘다.

전환 직전에 모놀리스가 위 표보다 앞서 있는지 확인한다.

```bash
git fetch monolith
git log --oneline bd057d2..monolith/dev -- src/main/resources/db/migration   # 출력이 없으면 DB 구조 변경 없음
```

## 전체 순서

1. 점검 모드로 전환하고 모놀리스의 모든 쓰기(인증·프로젝트·변경·청구)를 중지한다.
2. 네 서비스를 배포해 각 Flyway가 빈 `identity`, `project`, `change`, `billing` 스키마를 만든다.
3~6. `scripts/cutover/run-all.sh`로 identity → project → change → billing 이전과 각 대조, billing 외부 참조 확인을 순서대로 실행한다. 하나라도 오류가 나거나 대조 결과가 0행이 아니면 즉시 멈춘다.
7. 하나라도 차이가 나오면 전체 전환을 중단한다. `public`은 읽기만 했으므로 모놀리스 경로로 되돌릴 수 있다.
8. 인프라 경로를 전환하고 네 서비스의 내부 API·JWT·내부 토큰 연결을 확인한다.
   서비스별 경로 목록은 각 서비스 문서에서 확인한다.
9. 확인이 끝난 뒤 모놀리스 쓰기를 재개하지 않고 종료하며, MSA 쓰기를 재개한다.

뒤 서비스가 앞 서비스의 ID를 UUID로 참조하므로 identity → project → change → billing 순서가 필요하다. 인증을 먼저 옮기지 않고 서비스를 하나씩 전환하면 모놀리스에 남은 기능이 사용자를 확인할 수 없어 부분 전환이 불가능하다.

## 실행 계정과 통과 조건

서비스 계정은 `identity_app`, `project_app`, `change_app`, `billing_app`이며 자기 스키마만 소유한다. 마이그레이션 실행 계정은 `weave_cutover`로 `public` 읽기와 네 서비스 스키마의 DML·sequence 권한만 가진다. `weave`는 관리 계정이다. 각 단계는 migration 성공, 대조 SQL 0행, 외부 참조 0행을 확인한 뒤 다음 단계로 진행한다.

리허설 DB를 새로 만들 때마다 `docker/postgres/02-grant-weave.sql`을 대상 DB에 적용한다. 이 SQL은 실행한 관리 계정이 이후 `public`에 만드는 테이블에도 `weave_cutover`의 SELECT 권한을 자동 부여한다. 다만 원본 테이블 소유자가 다른 계정일 수 있으므로 전환 직전에 (나)를 한 번 더 적용한다. 계정 생성 SQL은 클러스터에서 한 번만 실행하고, 운영에서는 두 SQL에 비밀번호를 psql 변수로 전달한다. 서비스가 Flyway로 나중에 만드는 테이블도 `ALTER DEFAULT PRIVILEGES`로 `weave_cutover`에 DML 권한이 부여된다.

## 리허설 순서

다음 순서로 실제 모놀리스 리허설을 수행한다.

1. `identity/rehearsal.sh`
2. `project/rehearsal.sh`
3. `change/rehearsal.sh`
4. `billing/rehearsal.sh`

공통 환경변수는 `MONOLITH_DIR`, `PG_CONTAINER`(기본 `weave-postgres`), `PG_PORT`(기본 `5432`)이다. 세부 단계는 각 서비스 문서를 따른다.

리허설은 모놀리스와 change-service를 `APP_ORCHESTRATION_AUTO_START=false`로 실행한다. 직접 등록 변경 요청의 비동기 AI 자동 시작이 검토 버전 생성과 경쟁하지 않도록 하기 위해서다.

실제 전환에서는 `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD` 또는 `PGSERVICE`를 설정하고 다음처럼 실행한다. 비밀번호는 인자로 전달하지 않는다.

```bash
export PGHOST=db.example.internal PGPORT=5432 PGDATABASE=weave PGUSER=weave_cutover
scripts/cutover/run-all.sh weave
```

스크립트는 호스트·DB·계정(비밀번호 제외)을 출력하고 `YES` 확인을 받은 뒤 실행한다. 자동 리허설에서는 `CUTOVER_DB=weave_cutover PG_CONTAINER=weave-postgres scripts/cutover/run-all.sh --yes`처럼 `--yes`를 사용한다. SQL 오류, 대상 스키마의 기존 행, 대조/외부 참조의 0행 위반이 발생하면 그 단계와 결과를 출력하고 다음 단계로 진행하지 않는다.
종료 상태가 0이면 전체 단계가 성공한 것이고, 0이 아니면 중간 중단이다.

## 되돌리기

차이가 있거나 내부 연결이 실패하면 9단계로 진행하지 않는다. 인프라 경로를 모놀리스로 되돌리고 MSA 쓰기를 중지한다. 원본 `public`은 삭제·수정하지 않았으므로 모놀리스 복귀가 가능하다.
