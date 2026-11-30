# change-service 내부 계약

## #22에서 구현 예정 (project 마진이 호출)

### DOC_REVIEW (#21 project가 호출)

아래 API는 #22에서 구현 예정이다. project가 발송한 DOC_REVIEW의 대상 ID는 `documentReviewId`이며, project의 결과 반영이 성공한 뒤에만 change가 `ai_analysis`를 완료 처리한다. project가 5xx 또는 연결 실패를 반환하면 완료 처리하지 않고 AI 재시도를 요청한다.

| 창구 메서드 | 예정 내부 API | 요청·응답 |
|---|---|---|
| `requestDocumentReview` | `POST /internal/v1/ai-analyses/document-reviews` | `{documentReviewId,requestedBy,input}` → 모놀리스 `AiJobView`와 같은 `{aiAnalysisId,status}` |
| `getAiJudgmentRefs` | `POST /internal/v1/judgments/document-refs/query` | `{projectId,documentVersionIds}` → 모놀리스 `scope.dto.DocumentJudgmentRef`와 같은 필드의 배열 |

현재 change-service 코드에는 아래 내부 API가 없다. #22에서 구현하며, project-service의 `HttpProjectMarginGateway`는 이 계약을 호출한다. 모든 경로는 `X-Internal-Token`을 요구하고 기존 업무 오류 JSON과 HTTP 상태를 그대로 반환한다. `getEstimateSummary`는 기존 change-service의 행위자 전달 관례인 `X-Actor-Member-Id` 헤더를 사용하도록 구현한다.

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
