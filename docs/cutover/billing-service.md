# billing-service 일괄 전환 런북

서비스 실행 계정은 `billing_app`(billing 스키마 소유)이며, SQL 이전은 `weave_cutover`로 수행한다. 새 리허설 DB에는 계정 생성 후 `02-grant-weave.sql`을 적용한다.

## 전제 조건

- 모놀리스의 청구·실행·검수·정산 쓰기를 중지한다.
- billing-service Flyway V1/V2와 `01-migrate.sql`, `02-verify.sql`을 준비한다.
- 실행 계정은 `public` 읽기와 `billing` 쓰기 권한을 갖는다. `public`은 수정하지 않는다.
- identity·project·change 전환을 먼저 끝내고, `03-check-references.sql`을 실행할 수 있어야 한다.
- billing이 호출하는 identity·project·change 내부 API와 `INTERNAL_SERVICE_TOKEN`, JWT 설정을 준비한다.

## 순서

실제 전환일에는 이 문서의 SQL을 직접 실행하지 말고 `scripts/cutover/run-all.sh`가 전체 순서의 6단계에서 billing 이전·대조·외부 참조 확인을 실행하게 한다.

1. 점검 모드와 모놀리스 전체 쓰기 중지는 전체 순서 1단계에서 한 번에 수행한다.
2. `01-migrate.sql`을 실행한다. 대상 12개 테이블 중 하나라도 이미 데이터가 있으면 전체가 중단된다.
3. `02-verify.sql`을 실행한다. 모든 컬럼 행 비교, 건수, 프로젝트별 금액·공수, 상태별 건수가 모두 0행이어야 한다.
4. identity·project·change 스키마 전환 후 `03-check-references.sql`을 실행한다. 없는 외부 ID가 있으면 전체 전환을 중단한다.
5. billing 경로 전환은 네 서비스 확인이 끝난 전체 순서 8단계에서 수행한다.
6. MSA 쓰기 재개는 전체 순서 9단계에서 네 서비스가 모두 끝난 뒤 수행한다.

## 전환 후 확인

- [ ] 실행 상세와 상태 이력이 조회된다.
- [ ] 실제 공수의 MD·단가가 같다.
- [ ] 검수와 검수 증빙이 조회된다.
- [ ] 청구 조건·후보·잔여 청구액이 같다.
- [ ] 청구서 초안·항목·발행 기록·발행 증빙이 같다.
- [ ] 프로젝트별 청구 금액 합계가 같다.
- [ ] 정산 계획의 revision·rows·receipts가 같다.
- [ ] identity 권한, project 직무·파일 검증, change 합의 조회가 성공한다.
- [ ] 내부 미청구 합산 API가 성공하고 토큰 없는 호출은 401이다.

## 리허설

`MONOLITH_DIR=../weave-backend bash scripts/cutover/billing/rehearsal.sh`로 실행한다. 기본 Postgres 컨테이너와 포트는 `weave-postgres`, `5432`이며 `PG_CONTAINER`, `PG_PORT`로 바꿀 수 있다.

리허설은 회원·회사·프로젝트·직무를 API로 만들고 합의·합의 항목은 SQL로 준비한다. 실행 생성, 상태 변경, 실제 공수, 검수, 청구 조건, 후보, 청구서, 발행, 정산 계획은 모놀리스 API로 만든다. S3 파일은 옮기지 않고 project의 `file_object` 행만 SQL로 준비한다. 이전 전 모놀리스 API 응답을 저장한 뒤 identity·project·change·billing을 함께 띄워 같은 API를 호출하고 JSON 전체를 비교한다. 마지막으로 `02-verify.sql` 0행, 재실행 중단, 내부 API 401을 확인한다.

## 되돌리기

문제가 있으면 청구 경로를 모놀리스로 되돌리고 billing 쓰기를 중지한다. `public` 원본은 삭제하지 않는다. 전환 뒤 billing에만 생긴 데이터는 자동으로 `public`에 반영되지 않으므로 별도 검토한다.

## 원본과 다른 점

billing V2의 `project_settlement_plan`은 모놀리스 V14를 옮긴 것이다. billing에서는 project·company_member에 대한 교차 스키마 FK를 만들지 않고 UUID만 보관한다. 외부 ID 존재 여부는 전환 뒤 별도 SQL로 확인한다. S3 객체 자체는 이 절차의 대상이 아니다.
