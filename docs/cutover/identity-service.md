# identity-service 일괄 전환 런북

서비스 실행 계정은 `identity_app`(identity 스키마 소유)이며, SQL 이전은 `weave_cutover`로 수행한다. 새 리허설 DB에는 계정 생성 후 `02-grant-weave.sql`을 적용한다.

이 절차는 일괄 전환 당일에 수행한다. `public`은 모놀리스가 계속 사용하는 원본이며, 이 절차는 `public`의 데이터나 마이그레이션을 수정·삭제하지 않는다.

## 전제 조건

- identity-service의 RS256 개인키와 JWKS가 배포되어 있고, 서비스들의 `APP_JWT_JWK_SET_URI`가 JWKS 주소를 가리킨다.
- 기존 `APP_JWT_SECRET_BASE64`는 병행 기간 동안 identity-service와 JWT를 검증하는 다른 서비스(billing 등) **모두에** 유지한다. 그래야 전환 직전에 모놀리스가 발급한 HS256 토큰이 identity와 다른 서비스에서 계속 통과한다. 내부 서비스 호출용 `INTERNAL_SERVICE_TOKEN`도 유지한다.
- 운영 변경 창구, DB 접속 정보, Ingress 변경 권한, 롤백 담당자를 확인한다.
- `scripts/cutover/identity/01-migrate.sql`과 `02-verify.sql`을 준비한다.

## 실행 순서

실제 전환일에는 이 문서의 SQL을 직접 실행하지 말고 `scripts/cutover/run-all.sh`가 전체 순서의 3단계에서 identity 이전·대조를 실행하게 한다.

1. 점검 모드와 모놀리스 전체 쓰기 중지는 전체 순서 1단계에서 한 번에 수행한다.
2. 네 서비스 Flyway로 빈 스키마를 만드는 작업은 전체 순서 2단계에서 수행한다.
3. `public` 읽기와 `identity` 쓰기 권한을 가진 관리 계정으로 `01-migrate.sql`을 실행한다. 서비스 계정은 자기 스키마만 접근하므로 사용할 수 없다.
4. 같은 계정으로 `02-verify.sql`을 실행한다. 모든 결과가 0행이어야 하며, 한 행이라도 나오면 전체 전환을 중단한다.
5. 경로 전환과 아래 확인 항목은 네 서비스 대조가 끝난 전체 순서 8단계에서 수행한다.

identity 대상 경로는 `/api/v1/auth/**`, `/api/v1/users/**`, `/api/v1/companies/**`, `/api/v1/roles/**`, `/api/v1/projects/{id}/members/**`이며 프로젝트 멤버 경로를 일반 `/api/v1/projects/**`보다 먼저 평가한다. Ingress 변경은 인프라 작업이다.

## 전환 후 확인 체크리스트

- [ ] 기존 로그인 사용자가 다시 로그인하지 않아도 기존 HS256 access 토큰과 refresh 쿠키로 계속 인증된다.
- [ ] 새 로그인은 성공하고 새 access 토큰은 RS256이며 `kid`가 있다.
- [ ] 기존 refresh 쿠키로 토큰 갱신이 성공하고 새 토큰이 RS256이다.
- [ ] 로그아웃이 성공하고 폐기된 refresh 쿠키를 다시 사용할 수 없다.
- [ ] 비밀번호 재설정 메일 요청·확인·새 비밀번호 로그인이 성공한다.
- [ ] 회사 구성원 목록과 프로젝트 멤버 목록 조회가 성공한다.
- [ ] billing 등 다른 서비스의 JWT 호출이 JWKS로 성공한다.
- [ ] 오류 로그, 세션 수, 회원 수에 이상이 없다.

## 되돌리기

문제가 있으면 Ingress를 모놀리스로 되돌린다. `public`의 옛 테이블은 남아 있으므로 모놀리스는 그대로 사용할 수 있다. 다만 전환 뒤 identity에만 만들어진 새 가입자·새 세션·변경 데이터는 `public`에 자동 반영되지 않는다. 롤백 후 새 가입자는 다시 가입해야 하고, 전환 뒤 변경사항은 별도로 기록해 재전환 때 반영한다. identity-service가 발급한 RS256 토큰은 모놀리스가 검증하지 못하므로, 그 사이 발급된 토큰을 가진 사용자는 다시 로그인해야 한다.

## HS256 병행 종료

기존 access TTL이 모두 지난 뒤 `APP_JWT_SECRET_BASE64`를 제거한다(키 교체 문서의 병행 기간 원칙과 동일).
