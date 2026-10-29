# E 고객 협의 및 최종 합의 API

모든 API는 현재 인증 계층이 제공되지 않은 통합 단계이므로 `X-Company-Member-Id` 헤더를 요구한다.
서비스는 해당 구성원이 프로젝트의 활성 멤버인지 검증하며 최종 승인에는 `can_approve=true`도 요구한다.
인증 모듈이 완성되면 이 헤더는 인증 Principal 어댑터로 교체한다.

| ID | Method | Path | 성공 코드 | 설명 |
|---|---|---|---|---|
| E-01 | POST | `/api/v1/agreements/proposal-ai-jobs` | 202 | AI 협의안 작업을 PENDING으로 등록한다. 가짜 결과를 생성하지 않는다. |
| E-02 | POST | `/api/v1/agreements/proposals` | 201 | 협의안 신규 버전을 생성한다. 수정 가능한 초안이 있으면 409다. |
| E-03 | GET | `/api/v1/agreements/reviews/{reviewVersionId}/proposals` | 200 | 협의안 버전 목록을 최신순으로 조회한다. |
| E-04 | GET | `/api/v1/agreements/proposals/{proposalVersionId}` | 200 | 협의안 상세를 조회한다. |
| E-05 | PATCH | `/api/v1/agreements/proposals/{proposalVersionId}` | 200 | 전달 전 초안만 수정한다. |
| E-06 | POST | `/api/v1/agreements/proposals/{proposalVersionId}/deliveries` | 201 | 승인된 버전의 수동 전달 사실을 기록하고 버전을 동결한다. |
| E-07 | GET | `/api/v1/agreements/reviews/{reviewVersionId}/history` | 200 | 전달·승인·거절·재협의 응답을 시간순으로 조회한다. |
| E-08 | POST | `/api/v1/agreements/deliveries/{deliveryRecordId}/responses` | 201 | 고객 응답과 증빙을 기록한다. 승인 시 합의와 항목을 원자적으로 확정한다. |

요청 DTO는 Java Enum과 Bean Validation으로 검증한다. 잘못된 Enum/필드 값은 422,
권한 부족은 403, 존재하지 않는 자원은 404, 불가능한 상태 전이와 재승인 필요 조건은 409다.

## Enum과 전이

- `ProposalStatus`: `DRAFT`, `DELIVERED`. `DRAFT -> DELIVERED`만 허용하며 전달 후 수정이나 되돌리기는 금지한다.
- `CustomerResponseStatus`: `APPROVED`, `REJECTED`, `RENEGOTIATION_REQUESTED`. 응답은 이력으로 추가하며 기존 응답을 덮어쓰지 않는다.
- `DeliveryChannel`: `EMAIL`, `MESSENGER`, `MEETING`, `OTHER`.
- `CommercialDecision`: `PAID`, `FREE`, `REJECTED`. 고객 승인으로 확정되는 합의에는 `REJECTED`를 허용하지 않는다.
- `ChargeType`: `PAID`, `FREE`. 무상 합의 총액은 0이어야 하고 유상 합의에는 0보다 큰 유상 항목이 필요하다.

전달 시 내부 승인 ID가 협의안 버전과 일치하고 상태가 `APPROVED`인지 검사한다. 최종 합의의 금액·통화가
승인된 협의안과 달라지면 409로 거절하여 D의 재산정·재승인을 요구한다. 합의 총액은 `BigDecimal`로만 계산하며
항목 합계와 정확히 일치해야 한다.

## 아직 필요한 외부 연동

- 공통 AI 실행기: E-01은 `ai_analysis` 작업만 PENDING으로 만든다. 실제 모델 실행·완료 결과 반영기는 아직 없다.
- A-18 기준선 생성: 승인 합의에는 기준선 참조만 저장한다. A 모듈에 A-18 공개 인터페이스가 생기면 합의 확정 후 호출해야 한다.
- 감사 로그: G 모듈에 감사 이벤트 저장 기능이 없어 현재 변경자와 시각을 각 E 엔티티에 보존한다.
- 인증 Principal: G 인증이 구현되기 전까지 구성원 UUID 헤더 어댑터를 사용한다.
