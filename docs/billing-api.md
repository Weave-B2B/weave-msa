# F 실행·검수·청구 API

모든 API는 임시 인증 어댑터인 `X-Company-Member-Id` 헤더를 요구한다. F는 다른 모듈의 테이블을 직접
변경하지 않고 `BillingExternalGateway`를 통해 합의 항목, 프로젝트 권한, 직군, 파일을 조회한다.
현재 `feat/#6`에는 E/A/G 구현이 없으므로 기본 어댑터는 가짜 성공을 만들지 않고 명시적으로 실패한다.

## 상태

- 실행: `NOT_STARTED -> IN_PROGRESS -> COMPLETED`, `IN_PROGRESS <-> ON_HOLD`, 시작 전/진행/보류에서 `CANCELLED`.
  `COMPLETED`, `CANCELLED`는 종결 상태다. 모든 변경은 변경자·시각·사유와 함께 이력 테이블에 남는다.
- 검수: `PENDING`, `APPROVED`, `REJECTED`. 기존 결과를 덮지 않고 새 검수 기록으로 남긴다.
- 청구 후보: `PENDING`, `ELIGIBLE`, `BLOCKED`, `EXHAUSTED`.
- 청구서: `DRAFT`, `ISSUED`. 실제 발행 기록이 생긴 초안은 수정할 수 없다.

잘못된 Enum은 422, 불가능한 상태 전이·초과/중복 발행은 409로 응답한다. 금액과 MD는 모두
`BigDecimal`을 사용한다.

## API

- F-01 `GET /api/v1/billing/agreement-items/{id}/execution-eligibility`
- F-02 `POST /api/v1/billing/executions`
- F-03 `GET /api/v1/billing/executions/{id}`
- F-04 `PATCH /api/v1/billing/executions/{id}/status`
- F-05 `POST /api/v1/billing/executions/{id}/results`
- F-07 `PATCH /api/v1/billing/executions/{id}/results`
- F-08 `POST /api/v1/billing/executions/{id}/acceptances`
- F-09 `GET /api/v1/billing/executions/{id}/acceptance`
- F-10 `GET /api/v1/billing/agreement-items/{id}/billing-eligibility`
- M-35 `POST /api/v1/billing/candidates`
- F-11 `GET /api/v1/billing/projects/{id}/candidates`
- F-12 `POST /api/v1/billing/invoices`
- F-13 `GET /api/v1/billing/projects/{id}/invoices`
- F-14 `GET /api/v1/billing/invoices/{id}`
- F-15 `PATCH /api/v1/billing/invoices/{id}`
- F-16 `GET /api/v1/billing/invoices/{id}/document?disposition=inline|attachment`
- F-18 `POST /api/v1/billing/invoices/{id}/issues`
- F-19 `GET /api/v1/billing/agreement-items/{id}/amount-validation`

청구서는 여러 후보를 `invoice_item`으로 포함한다. 실제 발행 시 초안이 아닌 기존 `billing_record`에
연결된 항목만 누적 발행액에 포함하며, 후보 잠금과 청구서 잠금으로 동시 발행을 직렬화한다.
