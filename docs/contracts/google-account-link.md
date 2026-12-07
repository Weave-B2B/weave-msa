# 기존 이메일 계정에 Google 연결

기존 `POST /api/v1/auth/google`는 이메일이 같다는 이유로 계정을 자동 병합하지 않는다.
`COMMON_AUTH_ACCOUNT_LINK_REQUIRED`가 나오면 기존 계정으로 로그인한 뒤 **설정 → 개인 설정 → Google 로그인**에서 연결한다.

## 연결 상태

`GET /api/v1/auth/google/link`

- 서비스 access token 필요: `Authorization: Bearer {accessToken}`
- 회사 선택 및 `X-Company-Id`는 필요하지 않다.
- `200`: `{"linked":false,"passwordLoginAvailable":true}`
- Google과 비밀번호를 모두 사용하는 계정은 두 값 모두 `true`다.

## 연결

`POST /api/v1/auth/google/link`

```json
{
  "idToken": "Google Identity Services에서 받은 ID Token",
  "currentPassword": "현재 Weave 비밀번호"
}
```

- 유효한 서비스 access token, 현재 비밀번호, Google ID Token을 모두 확인한다.
- 기존 Google 검증기를 사용해 서명·issuer·audience·만료·인증된 이메일을 검증한다.
- Google 이메일은 현재 계정의 이메일과 대소문자 무관하게 같아야 한다.
- 성공: `204 No Content`. 같은 연결의 재시도도 204다.
- 다른 계정이 사용 중인 Google subject와 이미 연결된 다른 Google 계정으로의 교체는 거절한다.
- 비밀번호 변경과 같은 사용자 행 잠금을 사용한다. 기존 `auth_subject` UNIQUE 제약으로 동시 중복 연결을 막는다.
- 사용자 ID·비밀번호 해시·회사/프로젝트 구성원·역할은 변경하지 않는다. 기존 이메일 로그인도 계속 가능하다.
- 연결 뒤 Google 로그인 시 기존 이메일 계정의 이름·이메일을 Google 프로필로 덮어쓰지 않는다.
- DB 컬럼·마이그레이션·Ingress 변경은 없다. 한 계정에 연결 가능한 Google identity는 하나다.

| HTTP | 오류 code | 상황 |
|---|---|---|
| 401 | 보안 필터의 인증 실패 | 서비스 access token 누락·만료·위조 |
| 400 | GLOBAL_INVALID_INPUT | 필수값 누락, 입력 길이 오류 |
| 400 | COMMON_PASSWORD_CURRENT_INVALID | 현재 비밀번호 오류 |
| 400 | COMMON_AUTH_GOOGLE_EMAIL_MISMATCH | Google 이메일이 현재 계정과 다름 |
| 409 | COMMON_AUTH_GOOGLE_ACCOUNT_ALREADY_LINKED | 다른 계정의 Google subject 또는 다른 Google identity로 교체 시도 |
| 409 | COMMON_AUTH_GOOGLE_LINK_NOT_ALLOWED | 비밀번호 자격이 없는 계정의 연결 시도 |
| 401 | COMMON_GOOGLE_ID_TOKEN_INVALID | Google 토큰 서명·issuer·audience·만료 검증 실패 |
| 401 | COMMON_GOOGLE_EMAIL_NOT_VERIFIED | Google 이메일 인증 미확인 |
| 503 | COMMON_GOOGLE_CLIENT_ID_NOT_CONFIGURED | 기존 Google Client ID 설정 누락 |
| 503 | COMMON_GOOGLE_IDENTITY_PROVIDER_UNAVAILABLE | Google 인증 정보 조회 일시 장애 |

권한 없는 요청을 위해 이 경로를 공개 로그인 API 목록에 넣지 않는다. 요청 DTO는 로그 출력 시 비밀번호와 토큰을 가린다.
프론트는 토큰·비밀번호를 localStorage/sessionStorage에 저장하지 않고, 성공·취소 시 비밀번호 입력을 비운다.

## 검증

- 서비스 단위 테스트: 현재 비밀번호·이메일 불일치·Google 토큰 실패·중복·동시 UNIQUE 충돌·동일 연결 재시도·자격 유지.
- 보안 설정 테스트: 무인증·만료 Bearer는 연결 API에 진입할 수 없음. 기존 공개 로그인/재발급 경로는 유지.
- `GoogleAccountLinkIntegrationTest`: `WEAVE_DB_TEST=true` 및 별도 PostgreSQL DB를 지정해서 실행한다.
  실제 HTTP·JWT·트랜잭션·DB UNIQUE를 사용하고 Google 검증 경계만 테스트 대역으로 교체한다.
  이메일/Google 로그인 병행, 기존 권한 유지, 동시 연결 한 건만 성공, 연결 후 비밀번호 변경과 세션 폐기를 확인한다.
- 실제 Google 계정 선택·실 ID Token 발급은 설정된 Google Client ID 환경에서 별도로 확인해야 한다.
