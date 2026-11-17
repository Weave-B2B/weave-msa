# weave-backend

B2B 변경 요청 수익성 누수 방어 서비스 백엔드 — **모듈형 모놀리스** (Spring Boot 3.5 / Java 25 / PostgreSQL).
엔티티는 ERD v0.6(ERDCloud) 기준 43개.

## 파트별 모듈

| 파트 | 패키지 | 업무 | 엔티티 수 | 엔티티 |
|---|---|---|---|---|
| A | `project` | 프로젝트 및 계약 기준선 | 10 | `project`, `file_object`, `document`, `document_version`, `document_chunk`, `baseline`, `baseline_document`, `job_role`, `rate_card_version`, `role_rate` |
| B | `changerequest` | 변경 요청 접수 및 구조화 | 7 | `change_request`, `review_version`, `request_source`, `request_attachment`, `request_item`, `question_answer`, `request_note` |
| C | `scope` | 합의 근거 검색 및 범위 판단 | 3 | `pm_judgment`, `item_evidence`, `judgment_evidence` |
| D | `estimate` | 영향 파악 및 내부 의사결정 | 2 | `estimate_line`, `internal_approval` |
| E | `agreement` | 고객 협의 및 최종 합의 | 6 | `proposal_version`, `delivery_record`, `customer_response`, `response_evidence`, `change_agreement`, `agreement_item` |
| F | `billing` | 실행·검수·청구 | 10 | `execution`, `actual_effort`, `acceptance_record`, `acceptance_evidence`, `billing_condition`, `billing_candidate`, `invoice_draft`, `invoice_item`, `billing_record`, `billing_evidence` |
| G | `common` | 공통 (인증·회사/구성원·감사·AI 분석 상태) | 5 | `app_user`, `company`, `company_member`, `project_member`, `ai_analysis` |

`common.ai` — G 안의 AI 분석 하위 패키지(G-12·G-13·G-17). 구조는 다른 모듈과 동일.

`global` — 공통 예외(ErrorCode / ErrorResponse / GlobalExceptionHandler), 설정.

## 모듈 내부 구조

```
com.weave.<module>
├── controller   REST API
├── service      비즈니스 로직 (@Transactional)
├── facade       다른 파트에 공개하는 유일한 진입점
├── dto          요청/응답 DTO, facade 반환 타입
├── entity       JPA 엔티티
└── repository   Spring Data JPA
```

## 모듈 경계 규칙

1. 다른 파트의 `entity / repository / service / controller`는 import 금지. **`facade`와 `dto`만** 사용.
2. 같은 파트 안의 FK는 `@ManyToOne(LAZY)`, **다른 파트의 FK는 `UUID xxxId` 필드**로만 보관.
3. `created_by` 등 작성자 컬럼은 ERD 메모대로 관계선 없이 UUID만 보관.
4. 위 1번은 `ModuleBoundaryTest`가 검사함 (DB 없이 `./gradlew test`).

## 오류 코드

- `global/exception/ErrorCode` — 모든 오류 코드 enum이 구현하는 interface
- `global/exception/GlobalErrorCode` — 어느 파트에도 속하지 않는 오류 (`GLOBAL_INVALID_INPUT`, `GLOBAL_NOT_FOUND` …)
- `<module>/exception/XxxErrorCode` — 파트 업무 오류, 해당 파트 소유

| 파트 | enum | 접두어 |
|---|---|---|
| A | `project.exception.ProjectErrorCode` | `PROJECT_` |
| B | `changerequest.exception.ChangeRequestErrorCode` | `CR_` |
| C | `scope.exception.ScopeErrorCode` | `SCOPE_` |
| D | `estimate.exception.EstimateErrorCode` | `ESTIMATE_` |
| E | `agreement.exception.AgreementErrorCode` | `AGREEMENT_` |
| F | `billing.exception.BillingErrorCode` | `BILLING_` |
| G | `common.exception.CommonErrorCode` | `COMMON_` |

규칙 (`ErrorCodeConventionTest`가 검사)
1. 코드는 **의미로 구분**: `파트접두어_상수이름` = `접두어_대상_상황` (예: `COMMON_MEMBER_NOT_FOUND`, `PROJECT_BASELINE_NOT_FOUND`, `CR_ALREADY_FROZEN`)
2. HTTP 상태는 응답 상태 줄에 있으므로 code에 숫자를 넣지 않음 (`COMMON_404` ✗)
3. 프론트 분기·로그 검색은 `code`로 함 (`message` 문구는 바뀔 수 있음)
4. 코드 문자열은 전 파트 통틀어 중복 불가
5. GLOBAL에 있는 오류를 파트에 다시 만들지 않음 (`PROJECT_INVALID_INPUT` ✗ → `GLOBAL_INVALID_INPUT` 사용)
6. 다른 파트의 `exception` 패키지는 import하지 않음 (`ModuleBoundaryTest`)

## 로컬 실행

```bash
docker compose up -d      # PostgreSQL 16 + pgvector
./gradlew bootRun         # local 프로필: schema는 Flyway(db/migration)가 만들고 앱은 validate만 한다
```

스키마 변경은 `db/manual`이 아니라 `src/main/resources/db/migration/V<번호>__<설명>.sql`로 추가한다. 자세한 절차와 기존 DB 적용 방법은 [docs/migrations/README.md](docs/migrations/README.md)를 참고한다.

## 메모

- `ai_analysis`: 공통 관리 담당 미정 → `common.ai` 하위 패키지(G). B·C·D는 `AiAnalysisFacade`로만 분석 요청·결과 조회, 결과를 업무 데이터에 반영하는 건 각 파트 담당. 추후 별도 `aianalysis` 모듈로 분리 가능.
- `agreement_item`: E(`agreement`) 소유로 가정.
- 상태 컬럼(`*_status` 등)은 값 목록 확정 전이라 `String`. 확정되면 enum으로 교체.
- ERDCloud가 정보 우선. ERD 변경 시 엔티티도 같이 수정.


## 프런트 연동 복구 (2026-11-03)

- 인증 연결은 최신 dev 브랜치의 B `ChangeRequestAuthenticationInterceptor`와 C `CurrentMember` 계약을 사용한다. 팀원이 추가한 공통 인증 처리를 재사용하며 별도 중복 인터셉터를 등록하지 않는다.
- local 프로필은 변경 요청의 최초 상태를 `RECEIVED`로 설정한다. `CHANGE_REQUEST_INITIAL_PROGRESS_STATUS`로 변경 가능하며 운영 정책은 별도다.
- 오래 실행 중인 서버의 classpath가 최신 의존성과 달라 500이 발생할 수 있다. Gradle 프로젝트를 갱신하고 기존 서버를 종료한 뒤 `./gradlew bootRun`으로 다시 실행한다.
- 기존 DB에는 baseline.change_agreement_id, change_request.lock_version, review/item revision 등의 컬럼이 누락되어 있었다. 로컬 ddl-auto=update와 기존 G/E 수동 마이그레이션을 적용했다.
- 기존 테이블 갱신 시 생성 컬럼이 참조 원본 컬럼보다 먼저 추가되면 Hibernate의 첫 update가 실패할 수 있다. `db/manual/V20261103__b_active_keys.sql`이 이 순서를 보완한다. 기존 업무 데이터가 있는 환경은 스키마·backfill 검토 후 적용한다.

### 로컬 S3

`docker compose up -d`는 PostgreSQL과 S3 개발 저장소도 실행한다. S3는 `127.0.0.1:4566`으로만 노출한다. ready hook `docker/localstack/init-s3.sh`가 weave-dev-files 버킷과 5173용 브라우저 CORS를 초기화한다.

이번 환경에서는 LocalStack 4.0.3의 이미지 digest를 고정해 테스트했다. 최신 이미지의 인증 요구 변경은 [공식 안내](https://blog.localstack.cloud/localstack-single-image-next-steps/)를 참고한다. 이 저장소는 개발용이며 운영 저장소가 아니다. 확인한 공개 버전에서 컨테이너 재생성 시 버킷 메타데이터·객체가 복구되지 않았으므로, 마운트 볼륨만으로 영구 보존을 보장하지 않는다. 재생성하면 테스트 파일 재업로드가 필요하다. 업무 파일의 영구 보관은 실제 S3 등 별도 저장소를 사용해야 한다.

### 실제 검증

프런트 5173의 /api 프록시를 통해 프로젝트 생성/조회, PDF upload-url→PUT→complete→문서 등록/조회, 기준선 생성/조회, 변경 요청 등록/조회, 검토 버전 생성, 항목 저장/조회, 범위 판단 저장/이력 조회가 2xx로 성공했다. 파일 업로드와 문서 등록은 실제 S3 개발 저장소를 사용했다. 색인 상태는 PENDING이며 AI 분석 완료를 흉내 내지 않았다. Google 로그인 프런트 연결과 AI 분석 완료 검증·프런트 연결은 별도 작업이다. 최신 dev에 추가된 AI 범위 분석 API는 이번 실행 검증에 포함하지 않았다.
