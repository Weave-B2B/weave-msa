# identity-service 내부 멤버 조회 API

## 공개키 JWKS

`GET /.well-known/jwks.json`은 RS256 현재 공개키와 로테이션 중인 이전 공개키를 반환한다. 개인키가 설정되지 않은 환경에서는 `{"keys":[]}`를 반환한다. 인증 없이 접근 가능하지만 외부 공개 여부는 Ingress에서 내부망으로 제한한다.

다른 서비스가 JWT 요청을 받을 때 JWT의 사용자·세션이 유효하고 `X-Company-Id` 회사의 활성 구성원인지 확인하기 위해 호출한다.

## 요청

| 항목 | 값 |
|---|---|
| 메서드·경로 | `GET /internal/v1/auth/members` |
| `userId` | UUID 쿼리 파라미터. JWT `sub` 값 |
| `sessionId` | UUID 쿼리 파라미터. JWT `sid` 값 |
| `companyId` | UUID 쿼리 파라미터. 호출 요청의 `X-Company-Id` 헤더 값 |
| `X-Internal-Token` | identity와 호출 서비스가 공유하는 내부 서비스 토큰 |

예: `/internal/v1/auth/members?userId={userId}&sessionId={sessionId}&companyId={companyId}`

## 응답

세 상태 모두 HTTP 200으로 반환한다.

| 필드 | 타입 | 의미 |
|---|---|---|
| `status` | 문자열 | `ACTIVE_MEMBER`, `INACTIVE_SESSION`, `NOT_MEMBER` |
| `companyMemberId` | UUID 또는 null | 활성 구성원의 ID |
| `companyRole` | `ADMIN`, `PM`, `MEMBER` 또는 null | 호출 서비스가 사용할 회사 역할 |

```json
{"status":"ACTIVE_MEMBER","companyMemberId":"00000000-0000-0000-0000-000000000001","companyRole":"ADMIN"}
```

```json
{"status":"INACTIVE_SESSION","companyMemberId":null,"companyRole":null}
```

```json
{"status":"NOT_MEMBER","companyMemberId":null,"companyRole":null}
```

## 상태와 판단 순서

| 상태 | 조건 | 호출 서비스 처리 | 모놀리스에서 같은 동작이 있던 곳 |
|---|---|---|---|
| `INACTIVE_SESSION` | 세션 ID가 없거나, 세션 userId가 요청 userId와 다르거나, `revokedAt == null && expiresAt > now(UTC)`가 아니면 반환 | 401 | `JwtSecurityConfiguration.sessionValidator` |
| `NOT_MEMBER` | 유효한 세션 뒤에 회사·사용자·`ACTIVE` 멤버가 없거나 역할이 비어 있으면 반환 | 403 | `JwtCurrentMemberProvider`의 활성 멤버 조회와 `toCompanyRole` |
| `ACTIVE_MEMBER` | 위 검사를 통과하고 활성 멤버의 역할이 변환되면 반환 | 정상 처리 | `JwtCurrentMemberProvider` |

세션 판단을 먼저 수행하므로 세션이 유효하지 않으면 멤버 리포지토리를 조회하지 않는다. 활성 멤버가 여러 개면 모놀리스와 같이 첫 번째 결과를 사용한다.

## 역할 변환

| 원래 `memberRole` | 결과 |
|---|---|
| `OWNER`, `ADMIN`, `COMPANY_ADMIN` | `ADMIN` |
| `PM`, `PROJECT_MANAGER` | `PM` |
| `APPROVER`, `MEMBER` 등 그 밖의 값 | `MEMBER` |
| 빈 문자열, 공백만 있는 값, null | `NOT_MEMBER` |

역할은 trim 후 대문자로 정규화한다.

## 오류

| 상황 | 응답 |
|---|---|
| 필수 쿼리 파라미터 누락 또는 UUID 형식 오류 | 400 `GLOBAL_INVALID_INPUT` |
| `X-Internal-Token` 누락·불일치 또는 identity 설정 토큰이 비어 있음 | 401 `GLOBAL_UNAUTHORIZED` |
| 호출 측의 연결 실패, timeout, 5xx, identity의 401, 응답 형식 오류, status 누락, 모르는 status, `ACTIVE_MEMBER`의 ID·역할 누락 | shared-lib `HttpMemberLookup`이 503 `GLOBAL_SERVICE_UNAVAILABLE`으로 변환 |

## 설정

| 서비스 | 설정 | 기본값·의미 |
|---|---|---|
| identity-service | `INTERNAL_SERVICE_TOKEN` | 비어 있으면 내부 API 요청을 모두 거부 |
| 호출 서비스 | `IDENTITY_SERVICE_BASE_URL` | identity-service 주소. 비어 있으면 HTTP 조회 자동설정을 등록하지 않음 |
| 호출 서비스 | `INTERNAL_SERVICE_TOKEN` | identity와 같은 내부 API 토큰 |
| 호출 서비스 | `IDENTITY_SERVICE_TIMEOUT` | connect/read timeout. 기본 `3s` |

캐시는 두지 않는다. 로그아웃이나 역할 변경이 즉시 반영되어야 하기 때문이다.

## 프로젝트 권한·멤버십·감사 내부 API

모든 경로는 `X-Internal-Token`이 필요하며 `/internal/v1/auth/**` 인터셉터가 인증한다. 누락·불일치 토큰은 `401 GLOBAL_UNAUTHORIZED`, 필수 필드 누락은 `400 GLOBAL_INVALID_INPUT`이다.

- `POST /internal/v1/auth/project-permissions/check`: `{companyMemberId, projectId, permission}` (`UUID, UUID, ACCESS|APPROVE|MANAGE|AI_ANALYSIS_READ`)를 받아 성공 시 `204`를 반환한다. `AI_ANALYSIS_READ`는 `projectId` 생략을 허용하며 회사 관리자면 `204`, 일반 사용자는 `404 GLOBAL_NOT_FOUND`를 반환한다. 그 외 권한은 `projectId`가 필수이고 누락 시 `400 GLOBAL_INVALID_INPUT`이다.
- `POST /internal/v1/auth/project-members`: `{companyId, projectId, companyMemberId, role, addedBy}` (`UUID, UUID, UUID, ProjectRole, UUID`)를 받아 `200 {"projectMemberId":"..."}`를 반환한다.
- `GET /internal/v1/auth/project-members/role?projectId=...&companyMemberId=...`: `200 {"role":"PM"}` 또는 멤버가 없으면 `204`를 반환한다.
- `GET /internal/v1/auth/members/{companyMemberId}/project-ids`: `200 ["<projectId>"]`를 반환한다.
- `GET /internal/v1/auth/members/{companyMemberId}/joined-at`: `200 {"joinedAt":"<ISO-8601>"}` 회사 구성원이 된 시각(`company_member.created_at`)을 반환한다. ACTIVE가 아니면 `403`. change-service 신규 변경 요청 알림 기준.
- `POST /internal/v1/auth/project-managers/query`: `{projectIds:[UUID...]}`를 받아 `200 {"<projectId":[{"companyMemberId":"...","memberName":"...","memberEmail":"..."}]}`를 반환한다.
- `POST /internal/v1/auth/members/summaries/query`: `{companyMemberIds:[UUID...]}`를 받아 `200 {"<companyMemberId":{"companyMemberId":"...","memberName":"...","memberEmail":"..."}}`를 반환한다. project-service 문서 목록·버전 이력의 `createdByName` 조회에 사용한다. 기존 `GET /internal/v1/auth/members`와 경로가 겹치지 않는다.
- `GET /internal/v1/auth/projects/{projectId}/approvers`: 프로젝트 소속·미제거·ACTIVE·`canApprove=true` 구성원의 `MemberSummary[]`를 모놀리스 순서대로 반환한다.
- `POST /internal/v1/auth/audits`: `AuditRecord`의 `companyId, projectId, targetType, targetId, action, changedBy, before, after, reason, occurredAt`를 받아 성공 시 `204`를 반환한다. `occurredAt`은 ISO-8601 `OffsetDateTime`, before/after는 JSON 객체다.
- `POST /internal/v1/auth/change-request-permissions/check`: `{companyMemberId,projectId,action}` (`READ|CREATE|UPDATE|ASSIGN|ANALYZE`)를 받아 `assertChangeRequestPermission` 성공 시 `204`를 반환한다.
- `POST /internal/v1/auth/assignees/validate`: `{projectId,assigneeMemberId}`를 받아 `validateAssignee` 성공 시 `204`를 반환한다.

프로젝트 생성 중에는 project-service가 보낸 `companyId`를 신뢰해 프로젝트 서비스 내부 API로 회사 ID를 재조회하지 않는다. 프로젝트가 아직 커밋되지 않아 조회가 실패하기 때문이다. 내부 토큰으로 인증된 프로젝트 소유 서비스 호출이며, 대상·등록자의 활성 회사 구성원 검증과 멱등성은 그대로 적용한다.

## 프로젝트 읽기 전용 검사

새 권한 값이나 내부 API를 추가하지 않습니다. 변경 서비스·공통 웹 인터셉터는 기존 `GET /api/v1/users/me`를 요청자의 Bearer 토큰으로 조회하고, 활성 회사 구성원의 `companies[].projects[].projectRole`이 VIEWER이면 `403 COMMON_PROJECT_READ_ONLY`로 거절합니다. 같은 요청에서는 한 번만 조회하며, 다음 요청에서는 다시 조회합니다. 누락·형식 오류·조회 실패를 쓰기 허용으로 처리하지 않습니다. 로그인한 사용자의 역할이므로 클라이언트가 전달한 역할 값은 신뢰하지 않습니다.

회사 이메일 인증 여부는 역할을 바꾸지 않습니다. 기존 프로젝트 소속·행동별 권한 검사도 유지합니다. 권한 확인에는 실제 로그인의 Bearer 토큰이 필요하며 X-Dev 헤더만으로 역할을 추정하지 않습니다. 기존 identity의 프로필 응답을 사용하므로 이 권한 차단을 위해 identity를 먼저 배포할 필요가 없습니다. 회사 이메일 인증·비밀번호 변경 등 신규 identity 기능 자체는 해당 구현이 반영된 뒤 사용할 수 있습니다.

공개 `GET /api/v1/projects/{projectId}/access`는 project-service가 소속과 identity 역할을 확인하고 `{projectId, projectRole, readOnly}`를 반환합니다.
