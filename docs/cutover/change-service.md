# change-service 일괄 전환 런북

## 전제 조건

- 모놀리스 쓰기 중지와 배포 창구를 공지한다.
- `change-service`의 Flyway V1과 `scripts/cutover/change/01-migrate.sql`, `02-verify.sql`을 준비한다.
- 실행 계정은 `public` 읽기와 `change` 쓰기 권한을 갖는다. 서비스 계정은 마이그레이션 계정으로 사용하지 않는다.
- 내부 호출 토큰과 JWT 검증 설정, identity·project·AI·메일·billing의 change 경로 연결을 준비한다.

## 순서

1. 점검 모드로 전환하고 변경 요청·검토·견적·합의·실행 관련 쓰기를 중지한다.
2. 실행 계정으로 `01-migrate.sql`을 실행한다. `public`은 읽기만 하며, `change` 대상 테이블이 비어 있지 않으면 전체 트랜잭션이 중단된다.
3. `02-verify.sql`을 실행한다. 테이블별 건수·ID 양방향 차집합·요청별 검토 버전/항목 수·생성 컬럼 차이가 모두 0행이어야 한다.
4. change-service를 배포하고 API 경로를 전환한다. 사용자 변경 요청·검토·항목 경로와 내부 counts/reanalysis 경로를 함께 확인한다.
5. 아래 확인을 끝낸 뒤 쓰기를 재개한다.

## 전환 후 확인

- 변경 요청 등록과 목록/상세 조회
- 검토 버전·항목 저장, AI 분석 요청/결과 조회
- 합의 확정 → 기준선 생성 → 재분석 대상 표시
- 메일 연결·sender rule과 수신 변경 요청 연결
- billing의 합의 조회 및 금액/통화 확인
- 내부 API의 project·identity 권한 검증과 토큰 없는 요청의 거부

## 리허설

`MONOLITH_DIR=../weave-backend bash scripts/cutover/change/rehearsal.sh`(레포 루트에서, 로컬 Postgres 필요). 모놀리스 체크아웃은 `docs/monolith-sync.md`의 반영 기준 이상이어야 한다(예전 jar를 쓰지 않도록 스크립트가 항상 빌드한다).

1. 실제 모놀리스를 새 DB로 띄워 가입·로그인·회사·프로젝트, 변경 요청·검토 버전·검토 항목을 **API로** 만든다. 기준선(S3 업로드가 필요)과 합의(확정까지 흐름이 길다)는 **SQL로** 넣는다.
2. `01-migrate.sql`로 `public` → `change` 이전, `02-verify.sql` 0행, 두 번째 실행 중단을 확인한다.
3. 일괄 전환처럼 같은 DB에서 identity·project도 각자의 `01-migrate.sql`로 이전한다(검증 0행). 서비스는 로그인 사용자를 identity에, 프로젝트 정보를 project에 HTTP로 묻기 때문이다.
4. identity·project·change-service를 띄우고 다음을 값으로 확인한다.
   - 내부 API `POST /internal/v1/change-requests/counts` → 열린 요청·전체 1 / 1
   - 내부 API `GET /internal/v1/agreements/items/{id}` → SQL로 넣은 합의 금액·통화, 같은 프로젝트
   - 사용자 API `GET /api/v1/projects/{projectId}/change-requests` → **모놀리스가 발급한 access 토큰 그대로** 200, 같은 제목·건수(change → identity 사용자 확인, change → project 프로젝트 확인을 거친다)
   - 토큰 없이 내부 API → 401
5. 앱을 끄고 DB·RSA 키·임시 파일을 지운다.

change-service를 identity 없이 띄우면 사용자 API는 401(사용자 확인 불가), project 없이 띄우면 503 `CR_EXTERNAL_NOT_CONNECTED`이다(리허설을 만들면서 확인).

## 되돌리기

문제가 있으면 경로를 모놀리스로 되돌리고 change-service 쓰기를 중지한다. `public` 원본은 삭제하지 않았으므로 기존 데이터는 남아 있다. 전환 중 change에 새로 기록된 데이터는 자동으로 public에 역반영되지 않으므로, 재전환 전에 변경분을 별도로 검토한다. 필요 시 승인된 역이전 SQL을 별도 점검 창에서 실행하며 이 런북은 자동 삭제/역이전을 수행하지 않는다.

## 원본과 다른 점

change-service V1은 서비스 경계를 위해 교차 FK 2개를 제거했다. `mail_connection.company_member_id → identity.company_member`, `mail_sender_rule.project_id → project.project`는 UUID 참조만 유지한다. 따라서 이전 시 FK 순서는 change 내부 관계에만 적용하고, identity/project 존재 여부는 전환 전후 연결 점검으로 확인한다.
