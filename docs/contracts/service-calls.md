# 서비스 간 호출 계약과 설계 결정

## 설계 결정

기준선 변경은 standalone project에서 BEFORE_COMMIT 동기 HTTP(L-1)로 change-service의 `baseline-changed`를 호출한다. 실패하면 기준선 생성도 롤백한다. 합의 확정 경로(L-2)는 change-service가 project의 `from-agreement`를 호출하고, project는 `fromAgreement=true` 이벤트를 발행하되 change-service를 재호출하지 않는다. 합의 트랜잭션이 이미 변경 요청 잠금을 보유할 수 있어 중복 호출·잠금 엉킴 위험을 피하기 위해서다. 남는 위험은 두 서비스 간 동기 호출의 네트워크 장애와 분산 트랜잭션 경계다.

프로젝트 생성 트랜잭션 안에서 identity의 PM 멤버 등록을 동기 HTTP로 호출한다. 실패하면 프로젝트 저장을 예외로 되돌린다. identity는 같은 프로젝트·회원 조합을 다시 등록해도 기존 멤버를 반환하도록 멱등 처리한다. 멤버 등록 성공 뒤 프로젝트 커밋이 실패하면 프로젝트가 없어 화면에 나오지 않는 고아 멤버 행이 남을 수 있으며, 정기 정리 또는 후속 정리 작업으로 처리한다.

프로젝트 생성용 identity 멤버 등록 API는 project-service가 보낸 `companyId`를 신뢰하고 `projectMembershipGateway.findCompanyId(projectId)` 확인을 건너뛴다. 프로젝트 서비스의 트랜잭션이 아직 커밋되지 않아 identity가 프로젝트 서비스에 회사를 되물을 수 없기 때문이다. 호출은 내부 서비스 토큰으로 인증된 프로젝트 소유 서비스에서만 가능하며, 대상 회원·등록자의 같은 회사 활성 상태 검증과 이미 활성인 멤버의 기존 ID 반환은 유지한다. 기존 멤버 등록 API의 회사 ID 재확인 동작은 변경하지 않는다.

감사 기록은 모놀리스와 같은 동기 HTTP로 호출한다. 감사 실패는 작업 실패로 전달한다. 작업이 나중에 롤백되어도 감사 행이 남을 수 있으며, SQS 전환은 후속 과제다.

불리는 쪽의 4xx 업무 오류가 `{"code","message","retryable"}` 형식이면 상태·code·message·retryable을 그대로 전달한다. 연결 실패, 시간 초과, 5xx, 401, 형식이 다른 4xx, 빈 본문은 부르는 쪽의 `…_EXTERNAL_NOT_CONNECTED` 503으로 변환한다. 204는 빈 결과로 처리한다.

## 호출 현황과 최종 목표

| 부르는 쪽 | 불리는 쪽 | 내부 API | 구현 |
| --- | --- | --- | --- |
| 모든 서비스 | identity | `/internal/v1/auth/members` | HTTP |
| billing | change | agreements 내부 API | HTTP |
| project | billing | `/internal/v1/billing/projects/unbilled-summaries` | HTTP |
| project | identity | 프로젝트 권한·멤버·감사 API | HTTP |
| project | change | 변경 요청 집계 API | HTTP |
| billing | identity/project | 권한·감사·검증·멤버십 API | HTTP |
| identity | project | 프로젝트 멤버십 API | HTTP |
| change | project/identity | 기존 루트 창구 | 루트 내부 호출 |

## 공통 호출 도구

`shared-lib`의 `com.weave.global.internalapi.InternalApiClient`를 사용한다. 생성자는 `baseUrl`, 토큰, `Duration`, 연결 실패용 `ErrorCode`를 받는다. `get`, `getOptional`, `post`, `postNoContent`와 `ParameterizedTypeReference` 오버로드를 제공하며 URI 템플릿 변수는 인코딩한다. 모든 요청은 `X-Internal-Token`을 붙이고 connect/read timeout을 적용한다. 원격 업무 오류는 `RemoteBusinessException`으로 원래 응답을 보존하고, 공통 예외 처리기가 같은 JSON으로 응답한다. 토큰은 로그나 예외 메시지에 넣지 않는다.

## 설정

서비스 주소는 `*_SERVICE_BASE_URL`, 호출 제한 시간은 `*_SERVICE_TIMEOUT`, 내부 인증 토큰은 `INTERNAL_SERVICE_TOKEN`으로 설정한다. 주소가 없으면 연결 전 구현을 사용한다. 루트 조립 앱에서는 루트 구현이 우선이며 `@Primary`로 선택한다.

각 독립 서비스의 연결 전 구현에는 `@Fallback`을 붙인다. 주소가 설정된 HTTP 구현이 있으면 Spring이 HTTP 구현을 선택하고, 주소가 없으면 fallback을 선택한다. 루트 조립 앱은 루트 `Root*Gateway`를 `@Primary`로 등록해 HTTP/fallback보다 우선한다.

billing의 HTTP 게이트웨이는 change·identity·project 주소 중 하나라도 설정되면 등록된다. 각 메서드는 자신이 필요한 클라이언트의 주소가 없으면 연결 전 구현으로 위임하며, 합의 조회는 change, 권한은 identity, 직군·증빙·멤버십은 project, 감사는 project 멤버십 조회 후 identity 감사 API를 사용한다.

청구 권한 매핑:

| billing 메서드 | identity `permission` |
|---|---|
| `assertProjectAccess` | `ACCESS` |
| `assertCanApprove` | `APPROVE` |
| `assertCanExecute` | `MANAGE` |
| `assertCanManageInvoice` | `MANAGE` |
| `assertCanIssueInvoice` | `APPROVE` |
