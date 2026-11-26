# change-service 내부 계약

두 API 모두 `X-Internal-Token`이 필요하며 루트 앱의 `/internal/**` 인터셉터가 인증한다. 토큰이 없거나 틀리면 `401 GLOBAL_UNAUTHORIZED`다.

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
