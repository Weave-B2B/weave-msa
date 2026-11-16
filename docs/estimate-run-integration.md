# D 영향 산정·수정·내부 승인 API 및 Run 연동

2026-11-13 · 현재 작업 트리 기준. 아래 `EST-*`는 이 문서의 별칭이며 기존 CN 명세의 D-01~D-08 번호를 재정의하지 않는다.

## 1. 책임과 API 수

D 공개 API는 **4개**다. 산정 실행·질문·문서 생성·최종 검토는 공통 Run 및 AI 총괄 API를 재사용한다. E(문서·고객 응답)와 F(실행·청구)의 API 개수와 일대일 대응하지 않는다.

| 별칭 | Method | Path | 성공 | 역할 |
|---|---|---|---|---|
| EST-READ | GET | `/api/v1/estimates/reviews/{reviewVersionId}` | 200 | 요약 및 전체 작업 라인·공유 연결 조회 |
| EST-EDIT | PATCH | `/api/v1/estimates/lines/{estimateLineId}` | 200 | 작업·직군·MD·가정 수정, 금액 재계산, 해당 Run 수정본 기록 |
| EST-APPROVAL-READ | GET | `/api/v1/estimates/proposals/{proposalVersionId}/approval` | 200 | 활성 승인 우선 조회. 없으면 최근 승인 상태 조회 |
| EST-APPROVE | POST | `/api/v1/estimates/proposals/{proposalVersionId}/approval` | 200 | 전달 전 협의안 최초 승인/문안 재승인. 동일 해시 재요청은 기존 승인 반환 |

사용자는 공통 인증의 CurrentMember로 식별한다. 프로젝트 접근을 확인하며 승인에는 `can_approve` 권한이 필요하다. 공개 API에 내부 서비스 토큰을 노출하지 않는다.

## 2. 요청·응답

### EST-READ

응답: `totalMd`, `mdByRole`, `totalCost`, `totalPrice`, `margin`, `currency`, `lines`.

라인: `estimateLineId`, `requestItemId`(대표 항목), `itemIds`(전체 연결 항목), `jobRoleId`, `jobRoleCode`, `task`, `estimatedMd`, `internalRateSnapshot`, `sellingRateSnapshot`, `internalAmount`, `sellingAmount`, `assumptions`, `sharedWorkKey`, `estimateStatus`, `estimateEditReason`, 생성/확정 시각·행위자.

내부 원가·마진은 PM 내부 조회용이며 고객 문서에 넣지 않는다. `subtotal`, `discount`, `contingency`, `supplyAmount`, `vat`, `grandTotal`, `scheduleDays`, `estimatedCompletionDate`는 계산식 v1 미연결 필드로 현재 null이다. null은 0이 아니다.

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

옛 가정 문자열에만 남은 공유 항목은 원본 run_result와 별도 대조가 필요하다. 계산식 v1의 할인·예비비·VAT·반올림 규칙은 이번에 임의로 추가하지 않았다. 공식 계산 버전·입출력 스냅샷 확정 후 AI/BE/문안/승인 대조를 함께 확장해야 한다.

실제 PostgreSQL의 Run·D 저장 및 PM 수정 알림·승인 이력을 검증한다. AI 총괄은 가상 모델로 수정본 재생성을 검증한다. 실제 B/A/G/E Facade·외부 LLM·브라우저까지 통과한 배포 E2E를 뜻하지 않는다. 산정 이력은 Run 결과 ID 조회로 제공하며 D 별도 이력 API는 아직 없다.
