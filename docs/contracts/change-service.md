# change-service 내부 계약

## 1단계(#127 제외) 추가 계약

### 견적·목록·최신성

- `GET /api/v1/change-requests/{changeRequestId}/estimates/{reviewVersionId}/reviewers` — 승인 가능 구성원 목록을 반환한다.
- 워크스페이스 변경 요청 목록은 원문 출처와 project의 labels/query 결과를 포함한다.
- 견적 계산·재분석 최신성 검증은 기준선 버전과 적용 단가 버전을 비교한다.
- `GET /api/v1/agreements/proposals/{proposalId}/pdf/{QUOTATION|AGREEMENT_DRAFT}`는 최신 협의안·검토 버전·견적을 검증한 PDF를 반환한다. `expectedContentHash`가 필요하며 다운로드는 `approvalId`와 내부 승인 상태까지 검증한다.

change-service가 호출하는 상대 서비스 내부 API:

| 창구 | 서비스 | 내부 API |
|---|---|---|
| `ChangeIdentityGateway.getApprovers` | identity | `GET /internal/v1/auth/projects/{projectId}/approvers` |
| `ChangeProjectGateway.getProjectLabels` | project | `POST /internal/v1/projects/labels/query` |
| `ChangeProjectGateway.findBaselineVersionNo` | project | `GET /internal/v1/projects/{projectId}/baselines/{baselineId}/version` |
| `ChangeProjectGateway.findAppliedRateVersions` | project | `POST /internal/v1/projects/rate-versions/query` |
| `ChangeProjectGateway.getBaselineContractReferences` | project | `GET /internal/v1/projects/{projectId}/baselines/{baselineId}/contract-references` |

모든 내부 호출은 `X-Internal-Token`을 사용하며 상대 서비스의 4xx 업무 오류와 연결 실패(503) 전달 규칙을 따른다.

## 구현됨(#22) (project 마진이 호출)

### DOC_REVIEW (#21 project가 호출, 구현됨(#22))

project가 발송한 DOC_REVIEW의 대상 ID는 `documentReviewId`이며, project의 결과 반영이 성공한 뒤에만 change가 `ai_analysis`를 완료 처리한다. project가 5xx 또는 연결 실패를 반환하면 완료 처리하지 않고 예외를 전파해 AI 재시도를 유도한다. project 400은 공통 경로에서 `OUTPUT_INVALID`, 404는 change가 `COMMON_DOC_REVIEW_TARGET_NOT_FOUND`(409)로 변환해 공통 경로에서 비재시도 실패로 기록한다.

| 창구 메서드 | 예정 내부 API | 요청·응답 |
|---|---|---|
| `requestDocumentReview` | `POST /internal/v1/ai-analyses/document-reviews` | `{documentReviewId,requestedBy,input}` → 모놀리스 `AiJobView`와 같은 `{aiAnalysisId,status}` |
| `getAiJudgmentRefs` | `POST /internal/v1/judgments/document-refs/query` | `{projectId,documentChunkIds}` → 청크 정보가 없는 판정 참조 배열. project가 자기 `document_chunk`로 `documentVersionId,heading,pageNumber`를 보강한다. |

project-service의 `HttpProjectMarginGateway`가 호출하는 API는 구현되어 있다. 모든 경로는 `X-Internal-Token`을 요구하고 기존 업무 오류 JSON과 HTTP 상태를 그대로 반환한다. `getEstimateSummary`는 `X-Actor-Member-Id` 헤더를 사용한다.

| 창구 메서드 | 예정 내부 API | 요청·응답 |
|---|---|---|
| `listFinalizedAmounts` — 모놀리스 `AgreementFacade.listFinalizedAmounts` 대응. 부르는 곳: project 마진(#21), billing 정산(#23 예정) | `GET /internal/v1/agreements/finalized-amounts?projectId=` | `[{agreementId,amount,currency,finalizedAt}]` |
| `hasFinalizedItems` — 모놀리스 `AgreementFacade.hasFinalizedItems` 대응. 부르는 곳: project 마진(#21), billing 정산(#23 예정) | `POST /internal/v1/agreements/finalized-items/exists` | `{ids:[UUID]}` → `{exists:boolean}` |
| `getCurrentReviewItems` — 모놀리스 `ChangeRequestFacade.getCurrentReviewItems` 대응. 부르는 곳: project 마진(#21) | `GET /internal/v1/change-requests/{requestId}/current-review-items` | `{requestId,projectId,reviewVersionId,itemIds}` |
| `isCurrentEstimateReview` — 모놀리스 `ChangeRequestFacade.isCurrentEstimateReview` 대응. 부르는 곳: project 마진(#21) | `GET /internal/v1/estimates/review-versions/{reviewVersionId}/current?requestId=` | `{exists:boolean}` |
| `getReviewDetail` — 모놀리스 `ChangeRequestFacade.getReviewDetail` 대응. 부르는 곳: project 마진(#21) | `GET /internal/v1/change-requests/{requestId}/review-versions/{reviewVersionId}?projectId=` | `{items:[{requestItemId,stableItemKey,changeKind}]}` |
| `getEstimateSummary` — 모놀리스 `EstimateFacade.getEstimateSummary` 대응. 부르는 곳: project 마진(#21), billing 정산(#23 예정) | `GET /internal/v1/estimates/review-versions/{reviewVersionId}/summary` | `X-Actor-Member-Id` 헤더, `{currency,supplyAmount,pricing,lines:[{requestItemId,itemIds}]}` |
| `isCalculationCurrent` — 모놀리스 `EstimateFacade.isCalculationCurrent` 대응. 부르는 곳: project 마진(#21) | `POST /internal/v1/estimates/review-versions/{reviewVersionId}/calculation-current` | pricing JSON → `{exists:boolean}` |
| `hasInvalidatedImpact` — 모놀리스 `OrchestrationFacade.hasInvalidatedImpact` 대응. 부르는 곳: project 마진(#21) | `GET /internal/v1/change-requests/{requestId}/impact-invalidated` | `{exists:boolean}` |

두 API 모두 `X-Internal-Token`이 필요하며 change-service의 `/internal/**` 토큰 인터셉터(`InternalServiceTokenInterceptor`)가 인증한다. 토큰이 없거나 틀리면 `401 GLOBAL_UNAUTHORIZED`다.

## GET `/internal/v1/agreements/items/{agreementItemId}`

## 정산 계획 내부 API

- `GET /internal/v1/agreements/finalized-budget-items?projectId=` — `FinalizedBudgetItem[]` (`agreementId,requestItemId,amount,currency,decision`)
- `GET /internal/v1/change-requests/request-items/{requestItemId}/context` — `requestItemId,changeRequestId,projectId,reviewVersionId`를 반환한다.

```json
{"agreementItemId":"...","changeAgreementId":"...","projectId":"...","agreedAmount":100000.00,"currency":"KRW","chargeType":"PAID","completionRequired":true,"acceptanceRequired":true}
```

없는 항목은 기존 facade 예외에 따라 `404 GLOBAL_NOT_FOUND`다.

## GET `/internal/v1/agreements/{agreementId}/project`

```json
{"projectId":"..."}
```

없는 합의는 기존 `AgreementFacade.getAgreement` 예외에 따라 `404 GLOBAL_NOT_FOUND`다.

## 변경 처리 조회 내부 API

두 경로 모두 `X-Internal-Token`이 필요하며 change-service의 `/internal/**` 토큰 인터셉터(`InternalServiceTokenInterceptor`)가 인증한다. 토큰 누락·불일치는 `401 GLOBAL_UNAUTHORIZED`, 필수 값 누락은 `400 GLOBAL_INVALID_INPUT`이다.

- `POST /internal/v1/change-requests/counts`: `{projectIds:[UUID...]}`를 받아 `200 {"<projectId>":{"openCount":1,"totalCount":2}}`를 반환한다. 빈 배열은 빈 객체다.
- `GET /internal/v1/change-requests/reanalysis-targets/count?baselineId=<UUID>`: `200 {"count":1}`을 반환한다. baselineId 누락·형식 오류는 `400 GLOBAL_INVALID_INPUT`이다.
- `POST /internal/v1/change-requests/baseline-changed`: `{projectId,previousBaselineId,newBaselineId,newBaselineVersionNo,changedBy,changedAt}`를 받아 진행 중 변경 요청을 잠그고 표시한다. `200 {"markedCount":1}`. `previousBaselineId`가 null이면 0이다.
project-service에서 받는 단가표의 각 `roleRates` 항목은 `grade`를 포함하며, change-service는 직군과 등급으로 단가를 선택한다.
