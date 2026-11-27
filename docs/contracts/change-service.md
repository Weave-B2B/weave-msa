# change-service 내부 계약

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
