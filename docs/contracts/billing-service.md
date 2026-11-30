# billing-service 내부 계약

## POST `/internal/v1/billing/projects/unbilled-summaries`

`X-Internal-Token` 헤더가 필요하다. 요청 본문은 `projectIds`(UUID 문자열 배열)이며 누락 또는 `null`이면 `400 GLOBAL_INVALID_INPUT`이다.

응답은 프로젝트 UUID를 키로 하는 객체다. 각 항목은 `currency`(문자열), `amount`(숫자, 소수 2자리), `billableCount`(정수)다. 후보가 없으면 해당 프로젝트의 값은 `[]`이며, 요청 배열이 비어 있으면 `{}`를 반환한다.

```json
{"projectIds":["11111111-1111-1111-1111-111111111111"]}
```

```json
{"11111111-1111-1111-1111-111111111111":[{"currency":"KRW","amount":60000.00,"billableCount":1}]}
```

오류: 토큰 누락·불일치 또는 서버 토큰 공란은 `401 GLOBAL_UNAUTHORIZED`, 합의 서비스 연결 실패·인증 실패·5xx·타임아웃은 `503 BILLING_EXTERNAL_NOT_CONNECTED`, 합의 항목 404는 `404 GLOBAL_NOT_FOUND`다.
# 정산 계획 사용자 API

- `GET /api/v1/billing/projects/{id}/settlement-plan`
- `PUT /api/v1/billing/projects/{id}/settlement-plan`
- `POST /api/v1/billing/projects/{id}/settlement-plan/receipts`
- `GET /api/v1/billing/projects/{id}/financial-changes`

요청·응답 필드는 `SettlementDtos`와 같으며, 저장·입금 확인은 프로젝트별 billing DB advisory lock과 revision/context hash 검증으로 동시 수정을 막는다.
