# G 파트 독립 개발 범위 구현안 v0.2

작성 기준: 기존 `weave-backend` 소스 및 G-04~G-21 API 목록. 아직 팀에서 확정하지 않은 역할/상태 정책은 **초기 제안**으로 표시한다.

## 구현 범위

- G-01 회사 감사 이력 조회
- G-02 특정 대상 변경 이력 조회
- G-04 Google 로그인 및 Weave access token 발급
- G-05 access token 재발급 (HttpOnly refresh cookie 회전)
- G-06 로그아웃 (refresh session 폐기)
- G-07 내 정보 및 회사/프로젝트 소속 조회
- G-08 프로젝트 구성원 목록 조회
- G-09 프로젝트 구성원 추가
- G-10 프로젝트 구성원 제거 (soft delete)
- G-18 회사 구성원 목록 조회
- G-19 회사 구성원 초대 레코드 생성 (이메일 발송 미포함)
- G-20 회사 구성원 역할/승인 권한/상태 변경
- G-21 역할별 행동 권한 조회
- G-17 AI 분석 상태·결과 조회 (2026-11-20 추가, #108)

## 아직 별도 합의가 필요한 범위

- G-12 AI 분석 재시도: 실제 AI 실행 주체와 재시도 가능 상태를 AI 실행 계층과 합의해야 한다.
- G-13 실패 작업 조회: 실패 상태 정의와 작업 데이터 소유권을 AI 파트와 합의해야 한다.
- G-14 변경 요청 상태 요약: 변경 요청 서비스와 요약 책임 및 API 계약을 합의해야 한다.

## API 목록

| API | Method | Path | 목적 |
|---|---|---|---|
| G-01 | GET | `/api/v1/companies/{companyId}/audit-events` | 회사 감사 이벤트의 페이지 조회 |
| G-02 | GET | `/api/v1/companies/{companyId}/audit-events/targets/{targetType}/{targetId}` | 특정 대상의 감사 이력 조회 |
| G-04 | POST | `/api/v1/auth/google` | Google ID Token 검증 및 Weave 토큰 발급 |
| G-05 | POST | `/api/v1/auth/refresh` | HttpOnly refresh cookie로 토큰 회전 |
| G-06 | POST | `/api/v1/auth/logout` | refresh session 폐기 및 쿠키 만료 |
| G-07 | GET | `/api/v1/users/me` | 로그인한 사용자와 소속/역할 조회 |
| G-08 | GET | `/api/v1/projects/{projectId}/members?role=PM` | 프로젝트 구성원 조회, role 필터 선택 |
| G-09 | POST | `/api/v1/projects/{projectId}/members` | 회사 구성원을 프로젝트에 추가 |
| G-10 | DELETE | `/api/v1/projects/{projectId}/members/{projectMemberId}` | 프로젝트 구성원 제거(soft delete) |
| G-18 | GET | `/api/v1/companies/{companyId}/members?role=PM` | 회사 구성원 조회, role 필터 선택 |
| G-19 | POST | `/api/v1/companies/{companyId}/members` | 회사 초대 레코드 생성 |
| G-20 | PATCH | `/api/v1/companies/{companyId}/members/{companyMemberId}` | 역할/승인권한/상태 변경 |
| G-21 | GET | `/api/v1/roles/{role}/permissions` | 역할별 행동 권한 목록 조회 |
| G-17 | GET | `/api/v1/ai-analyses/{aiAnalysisId}` | AI 분석 상태·결과·오류 코드·재시도 가능 여부 조회 |

## 권한 및 상태 정책 주의

- `OWNER`, `ADMIN`, `COMPANY_ADMIN`은 회사 구성원 관리 권한으로 초기 구현했다. 회사 구성원 목록 조회는 `OWNER`, `ADMIN`, `COMPANY_ADMIN`, `PM`에게 허용한다. 감사 이력 조회는 관리자 역할만 허용한다.
- 프로젝트 구성원 관리는 회사 관리자 또는 해당 프로젝트의 `PM`/`PROJECT_MANAGER`에게 허용하는 초기 정책이다.
- G-09에서 허용하는 프로젝트 역할 값은 `PM`, `PROJECT_MANAGER`, `APPROVER`, `MEMBER`, `DEVELOPER`, `VIEWER`다. 팀이 역할값을 확정하면 반드시 해당 목록을 조정해야 한다.
- 회사 구성원 상태는 `INVITED`, `ACTIVE`, `INACTIVE`, `SUSPENDED`를 초기 허용값으로 사용한다.
- G-21 권한표는 코드 내 초기 매핑이며, 팀 합의 전에는 확정된 보안 정책으로 보아서는 안 된다.

## 감사 이력의 현재 범위

`audit_event`는 G 파트가 직접 처리하는 회사 구성원 초대/수정, 프로젝트 구성원 추가/제거를 기록한다. AI 실행 서비스가 생성하는 이벤트는 아직 이 표로 자동 수집하지 않는다. 추후 CN·AI 공통 감사 이벤트 계약을 합의한 뒤 확장해야 한다.

## 데이터 마이그레이션

`application-local.yml`의 `ddl-auto: update`가 활성화된 로컬 프로파일에서는 테이블을 자동 생성/갱신한다. `validate` 등 자동 갱신을 하지 않는 환경에서는 실행 전에 프로젝트 루트에서 아래 SQL을 한 번 실행한다.

```bash
docker compose exec -T postgres psql -U weave -d weave < src/main/resources/db/manual/V20261029__g_auth_audit_tables.sql
```

이 SQL은 `auth_session`, `audit_event`를 `CREATE TABLE IF NOT EXISTS`로 생성하고 인덱스를 추가한다. 활성 프로젝트 배정과 회사별 이메일 초대의 중복을 막는 유니크 인덱스도 포함한다. 기존 데이터에 중복 행이 있다면 인덱스 생성 전에 먼저 정리해야 한다. 기존 DB 볼륨을 삭제하거나 재생성할 필요는 없다.

## 권장 검증 순서

1. `./gradlew compileJava`
2. 위 DB SQL 실행
3. 기존 로컬 DB 포트 설정에 맞춰 환경변수 지정 후 `./gradlew bootRun`
4. Google 로그인 후 `/api/v1/users/me` 호출
5. 관리자 계정으로 회사 구성원 조회/초대/수정 테스트
6. 프로젝트 ID가 있는 데이터로 G-08/G-09/G-10 테스트
7. 구성원 초대·수정 및 프로젝트 구성원 추가/제거 후 G-01/G-02 감사 이력 확인
8. refresh token 회전 및 로그아웃 이후 access token 무효화 확인

## 검증 제한

작업 환경에서는 Gradle 배포 파일 다운로드가 DNS 네트워크 제한으로 실패해 전체 Java 컴파일/통합 테스트를 완료하지 못했다. 따라서 이 버전은 코드 구현안이며, 팀 저장소에 병합하기 전에 로컬 컴파일 및 API 통합 테스트를 통과시켜야 한다.
