# D 영향 산정·수정·내부 승인 API 및 Run 연동

2026-11-18 · 현재 작업 트리 기준. 아래 `EST-*`는 이 문서의 별칭이며 기존 CN 명세의 D-01~D-08 번호를 재정의하지 않는다.

## 1. 책임과 API 수

D 공개 API는 **5개**다. 산정 실행·질문·문서 생성·최종 검토는 공통 Run 및 AI 총괄 API를 재사용한다. E(문서·고객 응답)와 F(실행·청구)의 API 개수와 일대일 대응하지 않는다.

| 별칭 | Method | Path | 성공 | 역할 |
|---|---|---|---|---|
| EST-READ | GET | `/api/v1/estimates/reviews/{reviewVersionId}` | 200 | 요약 및 전체 작업 라인·공유 연결 조회 |
| EST-PRICING | PATCH | `/api/v1/estimates/reviews/{reviewVersionId}/pricing` | 200 | 경비·별도 항목·할인 저장 및 정책 재확인. 기존 문서·검토 묶음 무효화 |
| EST-EDIT | PATCH | `/api/v1/estimates/lines/{estimateLineId}` | 200 | 작업·직군·MD·가정 수정, 금액 재계산, 해당 Run 수정본 기록 |
| EST-APPROVAL-READ | GET | `/api/v1/estimates/proposals/{proposalVersionId}/approval` | 200 | 활성 승인 우선 조회. 없으면 최근 승인 상태 조회 |
| EST-APPROVE | POST | `/api/v1/estimates/proposals/{proposalVersionId}/approval` | 200 | 전달 전 협의안 최초 승인/문안 재승인. 동일 해시 재요청은 기존 승인 반환 |

사용자는 공통 인증의 CurrentMember로 식별한다. 프로젝트 접근을 확인하며 승인에는 `can_approve` 권한이 필요하다. 공개 API에 내부 서비스 토큰을 노출하지 않는다.

## 2. 요청·응답

### EST-READ

응답: `totalMd`, `mdByRole`, `totalCost`, `totalPrice`, `margin`, `currency`, `lines`.

라인: `estimateLineId`, `requestItemId`(대표 항목), `itemIds`(전체 연결 항목), `jobRoleId`, `jobRoleCode`, `task`, `estimatedMd`, `internalRateSnapshot`, `sellingRateSnapshot`, `internalAmount`, `sellingAmount`, `assumptions`, `sharedWorkKey`, `estimateStatus`, `estimateEditReason`, 생성/확정 시각·행위자.

내부 원가·마진은 PM 내부 조회용이며 고객 문서에 넣지 않는다. `subtotal`, `discount`, `contingency`, `supplyAmount`, `vat`, `grandTotal`은 calc-v1 스냅샷으로 채운다. `pricing`에는 원본 입력·정책 해시·스냅샷 ID·계산 시각도 포함된다. 기존 `totalPrice/totalCost/margin`은 인건비 기준이며 요청 전체 직접원가·이익은 `pricing`에서 구분한다. `scheduleDays`, `estimatedCompletionDate`는 여전히 null이다. null은 0이 아니다.

### EST-EDIT

```json
{
  "task": "리뷰 API 개발",
  "jobRoleId": "실제-직군-UUID",
  "estimatedMd": 3.5,
  "assumptions": "기존 인증 API 재사용",
  "estimateEditReason": "PM 작업 범위 검토"
}
```

- MD는 유한한 0 이상, 0.5 단위. 작업·직군·MD·수정 사유는 필수다.
- 단가 금액을 직접 입력하는 기능은 없다. **최초 산정 단가표의 선택 직군 단가**를 사용한다.
- `roleRateId`는 선택 필드다. 전달하면 위 단가와 정확히 일치해야 한다. 다른 표의 단가를 전달해 임의로 바꾸지 않는다.
- 단가표 금액 변경은 A-33(새 버전 등록)의 책임이다. 새 버전을 적용하는 재산정·검토 대상 전환은 별도 작업이며, 이 PATCH에서 현재 표로 조용히 교체하지 않는다.
- 확정(CONFIRMED) 라인은 409. 실행 중인 Agent가 있으면 수정 전체를 거절하고 롤백한다.
- 응답은 수정된 라인이다. 최신 합계는 EST-READ로 조회한다.

### EST-APPROVE

먼저 E-04의 최신 협의안 상세를 조회하고 그 `contentHash`를 그대로 제출한다.

```json
{
  "expectedContentHash": "현재-문안의-64자리-소문자-SHA256",
  "reason": "고객 전달 전 문안 재검토 완료"
}
```

응답은 `internalApprovalId`, `proposalVersionId`, 승인 상태·승인 해시·행위자·시각·사유다.

- E 문안 수정(E-05)은 기존 APPROVED 기록을 SUPERSEDED로 바꾼다. 옛 승인 ID로 발송할 수 없다.
- 전달 전의 현재 문안 해시·권한·DB 산정 금액을 확인하고 새 승인 행을 만든다. 옛 승인 기록을 지우지 않는다.
- 동일 문안 해시를 재요청하면 활성 승인 행을 반환한다. DB도 협의안별 활성 APPROVED 하나만 허용한다.
- 고객 제안 금액을 E에서 임의로 바꾼 경우에는 문안 재승인만으로 통과할 수 없다. 재산정이 필요하다.
- 전달된(동결된) 협의안은 재승인하지 않는다. 이미 전달된 내용은 새 협의안/검토 버전 절차로 처리한다.

## 3. PM 수정 후 총괄 재생성 흐름

1. 기존 EST-EDIT로 DB 라인을 수정한다.
2. 같은 트랜잭션의 `EstimateChanged` 알림을 Run이 처리한다. 연결 Run이 없는 단독 산정은 라인만 수정한다.
3. 연결된 Run의 원래 Agent 3 산정 그룹에 최신 DB 라인을 반영한 **새 결과 ID**를 저장한다. 기존 결과는 보존한다. 그룹 연결이 모호하거나 실행 임대가 있으면 전체 수정을 롤백한다.
4. 새 결과의 `documents`/`draft`와 이전 최종 검토 묶음을 비우고 Run을 RUNNING으로 돌린다. `source.pm_edit_id`에 수정 결과 ID를 기록한다. 질문·전체 모델 호출 예산을 초기화하지 않는다.
5. 기존 AI `/api/v2/runs/{runId}/supervisor/execute`(또는 step)를 호출한다. 총괄은 새 상태를 읽고 `draft_documents`를 선택할 수 있다. 별도의 PM 전용 산정 실행 API는 없다.
6. Agent 3은 저장된 수정 공수·작업·가정을 복원해 문서를 재생성한다. 해당 경로에서는 작업 분해/공수 산정 모델을 다시 호출하지 않는다.
7. 새 결과·문서 fingerprint로 최종 검토한다. 검토 요청 및 승인 때 DB와 작업·직군·MD·가정·공유 관계·금액을 대조한다. 승인할 때 본문을 덧붙이거나 수정하지 않는다.

총괄은 다음 행동 선택권을 유지한다. PATCH 응답이 브라우저나 외부 모델을 자동 호출하지는 않으며, 클라이언트가 기존 execute로 이어 실행한다.

## 4. 함께 사용하는 경로

### AI 총괄 서버

| Method | Path | 목적 |
|---|---|---|
| POST | `/api/v2/runs` | Run·원본 입력 생성 |
| GET | `/api/v2/runs/{runId}/supervisor` | 총괄 상태·결과 조회 |
| POST | `/api/v2/runs/{runId}/supervisor/execute` | 질문·검토·보류까지 자동 진행 |
| POST | `/api/v2/runs/{runId}/supervisor/step` | 다음 행동 한 번 실행 |
| POST | `/api/v2/runs/{runId}/supervisor/answers` | 질문 답변 |
| POST | `/api/v2/runs/{runId}/supervisor/final-review` | 최신 묶음 승인/보류/반려 |
| POST | `/api/v2/runs/{runId}/supervisor/resume` | 보류 재개 |
| GET | `/api/v2/runs/{runId}/results/{resultId}` | 보존한 결과 버전 조회 |

### AI → Backend 내부 API (사람이 직접 호출하는 공개 승인 API가 아님)

기본 `/internal/v1/runs/{runId}`. `X-Internal-Token` 및 실제 행위자 `X-Actor-Member-Id` 사용.

| Method | suffix | 목적 |
|---|---|---|
| GET | `/coordination` | 공유 상태·현재 결과·검토 묶음 |
| POST | `/executions/acquire` | 실행 임대 |
| POST | `/executions/commit` | 결과 저장·필요 시 D 동기화 |
| POST | `/executions/unchanged` | 결과가 같으면 기존 버전 유지 |
| POST | `/coordination` | 총괄 조율 상태 저장 |
| POST | `/question-answers` | 답변 저장 |
| POST | `/final-review-requests` | 최신 묶음 검토 요청 |
| POST | `/final-review-decisions` | 승인 시 E 생성·D 내부 승인·라인 확정 |
| POST | `/llm-attempts` | 호출 예산 예약 |
| POST | `/resume` | 보류 재개 |

`/agent3/impacts`, `/agent3/orchestration/...`는 AI 단독 도구/세션 API다. 기존 순차 Run API와 총괄 API도 별도 경로다. 위 D 영속화·재생성 보장은 총괄의 fenced coordination 경로 기준이며 단독 세션 메모리를 업무 저장소로 간주하지 않는다.

## 5. 오류와 버전 보호

| 상황 | 처리 |
|---|---|
| 잘못된 필드/MD·단가 참조 | 400 또는 해당 업무 오류 |
| 인증 없음 / 권한 없음 | 401 / 403 |
| 라인·단가표·승인 없음 | 404 |
| 확정 라인·PM 수정 덮어쓰기·오래된 문안 해시·산정 스냅샷 불일치 | 409 |
| Run revision·결과 ID·임대 불일치 | Run 409 오류 |

`ESTIMATE_REVIEW_SNAPSHOT_STALE`이면 수정본과 같은 산정 결과·문서를 재생성하고 최신 묶음을 다시 검토한다. 업무상 정보 부족과 모델/검색 기술 실패는 AI 총괄에서 구분하며 내부 원가를 고객 질문이나 문안에 넣지 않는다.

단가표는 실제 프로젝트 UUID를 사용한다. 합성 키의 끝 버전 숫자만 보고 DB 표를 매칭하지 않는다. `linked_item_ids`/`itemIds`에 공유 작업 전체 UUID를 보존하고 `shared_work_key`는 최대 120자다. 같은 작업을 항목 수만큼 중복 계산하지 않는다.

## 6. SQL 및 검증 범위

신규 환경은 `V20261112__d_estimate_tables.sql`, 신규/기존 환경 모두 이어서 `V20261112__d_estimate_snapshot_upgrade.sql`을 적용한다. 승인 이력은 보존하며 기존 협의안별 단일 승인 UNIQUE를 활성 승인 부분 UNIQUE로 전환한다. 로컬 ddl-auto=update가 삭제한 UNIQUE 제약까지 정리해주지는 않으므로 업그레이드 SQL을 생략하지 않는다.

옛 가정 문자열에만 남은 공유 항목은 원본 run_result와 별도 대조가 필요하다. 계산식 v1의 현재 구현·잠정 정책·스냅샷 연결은 아래 절을 따른다. 정책의 업무 확정은 코드 구현·테스트 통과와 별개다.

실제 PostgreSQL의 Run·D 저장 및 PM 수정 알림·승인 이력을 검증한다. AI 총괄은 가상 모델로 수정본 재생성을 검증한다. 실제 B/A/G/E Facade·외부 LLM·브라우저까지 통과한 배포 E2E를 뜻하지 않는다. 산정 이력은 Run 결과 ID 조회로 제공하며 D 별도 이력 API는 아직 없다.


## 계산식 v1 스냅샷 연결 (2026-11-18)

### EST-PRICING

PM 승인 권한(`can_approve`)을 확인한다. 먼저 EST-READ의 `pricing.input_hash`를 읽는다.

```json
{
  "expectedInputHash": "최신 pricing.input_hash",
  "reason": "PM 경비 및 할인 검토",
  "adjustments": {
    "expenses_state": "CONFIRMED_NONE",
    "separate_items": [],
    "discount": {"amount": 100000}
  }
}
```

경비가 있으면 `expenses_state=ENTERED`와 `expenses`를 전달한다. 각 행은 `name`, `internal_cost`,
`billable`, `billable_amount`, 선택 `markup_ratio` 또는 `markup_amount`다. 별도 항목은 `name`, `amount`, `cost`다.
비용 미입력은 0원이 아니라 미확정이다. `discount`는 `amount`와 `ratio` 중 하나만 사용한다.

- 현재 입력 해시가 다르거나 확정 라인이면 수정하지 않는다. Run이 실행 중·완료·과거 검토 버전이면 기존 Run 규칙에 따라 전체 트랜잭션을 롤백한다.
- PM 조정값과 재계산 결과는 `estimate_calculation_snapshot`에 불변 행으로 보존한다. 동일 스냅샷의 문서 생성 커밋은 새 계산을 중복 저장하지 않는다.
- 이후 MD 수정에서도 경비·할인·캡처한 정책을 유지한다. 정책을 새 설정으로 갱신할 때 이 조정 API를 명시적으로 사용한다.
- API 응답은 최신 EST-READ 요약이다. 화면 전용 경비·할인 편집 폼은 후속이며, 이 단계는 저장 API와 기존 결과 표시를 제공한다.

### 내부 계산 API

- `POST /internal/v1/estimates/calculations`: 프로젝트·단가표 UUID, 작업 라인, 조정값, 이전 값을 받는다. 단가표는 백엔드에서 확인한다.
- `GET /internal/v1/estimates/policy`: 현재 공식 정책의 `policy_hash`를 반환한다.
- `POST /internal/v1/estimates/labor-totals`: 같은 프로젝트·단가표 UUID와 라인을 받아 기존 AI `Totals` 계약(`md`, `md_by_role`, `cost`, `price`, `margin` 등)으로 반환한다. 공식 계산기를 재사용하며 경비·VAT는 인건비 Totals에 더하지 않는다. 단가 누락이면 `NEEDS_INPUT`이다.
- `POST /internal/v1/estimates/validations`: `pricing` 전체 스냅샷, `project_id`, `rate_card_id`, `current`(기본 true), `require_confirmed`를 받는다. 입력 해시·DB 단가표·금액을 재검증하고 현재 정책/확정 조건을 확인한다. 성공 시 `valid=true`, `snapshot_id`를 반환한다. 검증·계산 API는 스냅샷을 저장하지 않는다.
- 모든 경로에 기존 내부 서비스 토큰 인증을 사용한다. 실제 Agent 3 커밋에서 검토 버전·라인과 대조하여 스냅샷을 저장한다. 외부 계산 요청의 행별 단가 지정은 거부한다.
- AI의 Python 금액·일정 공식과 승인 시 재계산은 제거했다. 기본 Backend 계산, 명시적 fake 모드에서는 Backend가 생성한 합성 고정 응답만 재생한다. 새 내부 API와 AI 어댑터를 함께 배포해야 한다.
- 일정은 기존 단계 범위(소요 영업일)다. 공식 API의 프로젝트 달력·종료일 연결은 후속이며 완료일·지연 일수는 임의로 생성하지 않는다.

### 승인·협의안

최종 승인에는 현재 입력과 일치하는 calc-v1 스냅샷이 필요하다. 이전 `/1`은 조회 가능하지만 승인 전에 재산정한다.
정책 미확정·경비 미입력·원가 미입력은 잠정이며, 공식 설정 `CALC_REQUIRE_CONFIRMED_POLICY` 기본값은 **true**다.
내부 검토용 잠정 문서 생성과 최종 승인 허용은 별개다.

E의 `proposedAmount`와 재승인 금액은 공급가액(VAT 별도)이다. 선택 필드 `calculationSnapshotHash`를
협의안에 연결하고 문안 해시에 포함한다. E에서 문구를 수정해도 계산 연결은 유지한다. 다른 계산 스냅샷의
과거 문안을 재승인하지 않는다. 금액 합계는 요청 전체 미반올림 합을 반올림하며, 그룹 표시 금액의 합을 강제하지 않는다.

### 배포 전

계산 스냅샷 테이블과 협의안 해시 컬럼은 Flyway `src/main/resources/db/migration/V5__estimate_calculation_snapshot_and_impact_workbook.sql`이 만든다(앱 기동 시 자동 적용). `db/manual/V20261118__d_calculation_snapshot.sql`은 이력 참고용이다. CN의 ERD에는 별도로 반영한다.
신규 엔티티/컬럼은 로컬 DB 통합 테스트로 검증했다. 운영 DDL·배포·커밋은 수행하지 않았다.
기존 결과는 자동으로 확정 처리하지 않고 재계산을 요구한다. 백엔드 계산 API와 AI 스냅샷 계약을 함께 배포해야 한다.

## 2026-11-21 엑셀 단가 등록·총괄 검토 연결

- `POST /api/v1/projects/{projectId}/rate-card-imports/preview`, `/confirm`: 업로드한 문서 버전의 원본으로 미리보기와 ADMIN 확인 등록을 수행한다. 단가·출처 이력은 Flyway V7 대상이다. 업로드만으로 가격을 변경하지 않는다.
- `/internal/v1/runs/{runId}/calculation-context`: 단가 UUID와 현재 승인 엑셀 버전/해시를 별도 리비전으로 저장한다. 일반 `/inputs`는 PM_REVIEW 전용이며 계산 컨텍스트를 받아들이지 않는다. 실행 중·완료 Run의 컨텍스트 갱신은 차단한다.
- 총괄 시작·재산정은 트랜잭션 밖에서 AI를 호출한다. 컨텍스트 갱신을 먼저 커밋한 뒤 새 리비전을 전달한다. 프로젝트 원본은 `ProjectFacade.findCurrentImpactWorkbook`의 DTO로 조회한다.
- 사용자 API 접두사: `/api/v1/projects/{projectId}/change-requests/{changeRequestId}/orchestrations`. 기존 `/start`, `/step`, `/status`, `/recalculate`에 `/answers`, `/final-review`, `/resume`을 추가했다.
- `/answers`: `{expectedStateRevision, operationId, questionId, answer, disposition}`. 답변 후 실행 가능 상태면 자동 재개한다. 실행·재산정·답변·재개는 ANALYZE 권한을 확인한다.
- `/final-review`: `{expectedStateRevision, operationId, decision}`. 검토 권한과 기대 리비전을 확인한 뒤 현재 AI 서버 검토 번들을 사용한다. 브라우저에서 받은 임의 번들/가격으로 승인하지 않는다.
- `/resume`: `{expectedStateRevision, operationId}`. 보류 해제 후 총괄을 자동 재개한다.
- 실제 서비스 프론트는 변경하지 않았다. AI 서버의 로컬 프로토타입을 검증용으로 연결했으며 실제 모델·S3·두 서버를 함께 사용하는 전체 E2E 완료와 모의 응답 UI 검증을 구분한다.
