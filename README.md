# weave-backend

B2B 변경 요청 수익성 누수 방어 서비스 백엔드 — **모듈형 모놀리스** (Spring Boot 3.5 / Java 17 / PostgreSQL).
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
./gradlew bootRun         # local 프로필: ddl-auto=update
```

## 메모

- `ai_analysis`: 공통 관리 담당 미정 → `common.ai` 하위 패키지(G). B·C·D는 `AiAnalysisFacade`로만 분석 요청·결과 조회, 결과를 업무 데이터에 반영하는 건 각 파트 담당. 추후 별도 `aianalysis` 모듈로 분리 가능.
- `agreement_item`: E(`agreement`) 소유로 가정.
- 상태 컬럼(`*_status` 등)은 값 목록 확정 전이라 `String`. 확정되면 enum으로 교체.
- ERDCloud가 정보 우선. ERD 변경 시 엔티티도 같이 수정.
