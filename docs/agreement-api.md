# E 고객 협의 및 최종 합의 API

모든 API는 공통 인증 계층의 `CurrentMember`를 사용한다. 서비스는 해당 구성원이 프로젝트의 활성 멤버인지
검증하며 최종 승인에는 `can_approve=true`도 요구한다. local 프로필에서만 공통 인증 어댑터가 개발용 헤더를
해석하며, E 컨트롤러는 사용자 입력 ID를 직접 신뢰하지 않는다.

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

요청 DTO는 Java Enum과 Bean Validation으로 검증한다. 잘못된 Enum/필드 값은 400,
E 업무 오류는 합의된 정책에 따라 HTTP 400으로 통일하고 응답의 `code`로 구분한다. 인증 실패는 401,
프로젝트 권한 부족은 403, 예상하지 못한 서버 오류는 500을 유지한다.

## Enum과 전이

- `ProposalStatus`: `DRAFT`, `DELIVERED`. `DRAFT -> DELIVERED`만 허용하며 전달 후 수정이나 되돌리기는 금지한다.
- `CustomerResponseStatus`: `APPROVED`, `REJECTED`, `RENEGOTIATION_REQUESTED`. 응답은 이력으로 추가하며 기존 응답을 덮어쓰지 않는다.
- `DeliveryChannel`: `EMAIL`, `MESSENGER`, `MEETING`, `OTHER`.
- `CommercialDecision`: `PAID`, `FREE`, `REJECTED`. 고객 승인으로 확정되는 합의에는 `REJECTED`를 허용하지 않는다.
- `ChargeType`: `PAID`, `FREE`. 무상 합의 총액은 0이어야 하고 유상 합의에는 0보다 큰 유상 항목이 필요하다.

전달 시 내부 승인 ID가 협의안 버전과 일치하고 상태가 `APPROVED`이며 현재 문안 해시와 승인 해시가 같은지 검사한다.
E-05 수정은 기존 승인을 SUPERSEDED로 바꾼다. 전달 전 문안 재승인은 D의 `POST /api/v1/estimates/proposals/{proposalVersionId}/approval`을 사용한다.
요청은 E-04에서 읽은 `expectedContentHash`와 `reason`이며, 금액이 D 산정과 다르면 재승인을 거절한다. 최종 합의의 금액·통화가
승인된 협의안과 달라지면 E 업무 오류 400과 전용 오류 코드로 거절하여 D의 재산정·재승인을 요구한다. 합의 총액은 `BigDecimal`로만 계산하며
항목 합계와 정확히 일치해야 한다.

협의안 생성과 AI 초안 요청은 B의 현재 최신 동결 검토 버전만 허용한다. C의 모든 PM 판단이 확정되어야 하며
`UNCLEAR` 항목이 있으면 생성하지 않는다. 최종 합의 시 `stable_item_key`를 E에 스냅샷으로 저장하고 고유 제약을
적용하므로, 검토 버전이 바뀌어 `request_item_id`가 달라져도 동일 논리 항목을 중복 합의할 수 없다.

고객 응답 증빙은 A 파일 Facade로 검증한다. 변경합의서 문서 버전이 있으면 A-18을 호출해 같은 트랜잭션에서
새 기준선을 생성하고 `change_agreement_id`를 연결한다. 협의안 생성·수정, AI 요청, 전달, 고객 응답, 최종 합의는
G의 공통 감사 Facade에 기록한다.

## 아직 필요한 외부 연동

- E-01은 `ai_analysis` 작업을 등록한다. 실제 모델 실행과 완료 결과를 협의안 초안으로 반영하는 연동은 AI 파트의
  결과 계약이 제공된 후 연결한다.
- D 산정 조회·승인 해시·문안 재승인은 [D API와 Run 연동](estimate-run-integration.md)을 따른다. PM 수정 후 총괄 재생성은 기존 Run execute 경로를 사용한다.
- C의 `approved_change_ref`는 AI 결과 수신·저장 연동이 완료되면 E의
  `AgreementFacade.validateApprovedChangeReference`로 검증한다.

## DB 반영

운영은 `ddl-auto=validate`이므로 `db/manual/V20261103__e_agreement_tables.sql`을 배포 전에 적용해야 한다.
기존 `agreement_item` 데이터가 있다면 각 행의 `stable_item_key`를 먼저 backfill해야 하며, SQL은 누락 데이터가
있을 때 실패하도록 구성되어 있다.
