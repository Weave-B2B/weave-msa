# weave-msa

`weave-msa`는 `weave-backend`(Spring Boot 3.5·Java 25·PostgreSQL)를 서비스별 Gradle 모듈로 옮기는 레포다. 모놀리스와 같은 Java 패키지를 유지하면서, 청구·인증·프로젝트·변경 처리 네 서비스가 각자 혼자 뜨는 앱이고, 서로 HTTP 내부 API로 통신한다. 서비스 모듈은 `shared-lib`만 의존한다(루트 조립 앱은 #18에서 없앴다). 아직 실제로 전환된 서비스는 없다. 운영 트래픽은 계속 모놀리스가 받고, 데이터 이전·경로 전환은 일괄 전환 때 수행한다.

## 레포 구조

```text
weave-msa/
├─ architecture-test/                전체 모듈 구조 규칙 테스트 전용
├─ project-service/                  프로젝트·문서
├─ billing-service/                  청구
├─ identity-service/                 인증·조직
├─ change-service/                   변경 처리·메일 코드와 테스트
├─ shared-lib/                       공통 라이브러리
├─ scripts/cutover/                  서비스별 전환 리허설
├─ docs/contracts/                   내부 API 계약
└─ <서비스>/Dockerfile               독립 서비스 이미지
```

| 모듈 | 서비스 | 원래 모놀리스 패키지 | 실행 방식·포트(local) | 스키마 | 이미지 |
|---|---|---|---|---|---|
| `shared-lib` | 공통 라이브러리 | `global` 중 공통 예외·설정 | 실행하지 않음 | 없음 | 없음 |
| `project-service` | 프로젝트·문서 | `project`, `global/storage` | `:project-service:bootRun`, 8083 | `project` | `project-service/Dockerfile` |
| `billing-service` | 청구 | `billing` | `:billing-service:bootRun`, 8082 | `billing` | `billing-service/Dockerfile` |
| `identity-service` | 인증·조직 | `common`(AI 제외), `global/auth` | `:identity-service:bootRun`, 8084 | `identity` | `identity-service/Dockerfile` |
| `change-service` | 변경 처리·메일 | `changerequest`, `scope`, `estimate`, `agreement`, `run`, `common.ai`, `mail` | `:change-service:bootRun`, 8085 | `change` | `change-service/Dockerfile` |
| `architecture-test` | 구조 규칙 검사 | `ErrorCodeConventionTest`, `ModuleBoundaryTest` | `:architecture-test:test` | 없음 | 없음 |

모든 서비스는 아직 실제 전환 전이다. 위 독립 실행은 모듈과 내부 API를 검증하기 위한 형태이며, 운영 트래픽·기존 데이터·외부 경로는 모놀리스에 남아 있다.

`change-service`의 `mail`은 별도 서비스가 아니라 변경 처리 모듈 안에 있다. 루트 프로젝트는 실행 앱이 아니라 Gradle 빌드 묶음이다.

## 모놀리스 반영 현황

| 모듈 | 마지막 반영 커밋·날짜 | 상태 |
|---|---|---|
| `billing-service` | `988e57d` · 2026-11-26 | #92 미청구 합산 반영. 합의·인증·프로젝트 호출은 `HttpBillingExternalGateway`로 HTTP 연결(#18). |
| `change-service` | `988e57d` · 2026-11-26 | #115 Agent 1 제목·요약 반영이다. |
| `change-service/mail` | `988e57d` · 2026-11-26 | 반영할 모놀리스 변경이 없다. |
| `project-service` | `988e57d` · 2026-11-26 | #92 반영(청구 내부 API 연결, 연결 전 빈 목록), CSV BOM 제거 포함이다. |
| `identity-service` | `988e57d` · 2026-11-26 | 해당 패키지 변경이 없어 기준 커밋만 갱신했다. |
| `shared-lib` | `988e57d` · 2026-11-26 | 해당 패키지 변경이 없어 기준 커밋만 갱신했다. |

상세 기준과 반영 절차는 [docs/monolith-sync.md](docs/monolith-sync.md)에 있다. `988e57d`는 모놀리스 PR #118 머지 커밋이며, 이번 범위에서 #92와 #115를 반영했다.

## 모놀리스와 달라진 점

| 항목 | 모놀리스 | MSA | 작업자가 알아야 할 것 |
|---|---|---|---|
| 코드 위치 | `src/main/java/com/weave/<패키지>` 한 곳 | `project`→project-service, `billing`→billing-service, `common`→identity-service, 변경 처리·mail→change-service, 공통 global→shared-lib | Java 패키지는 같고 파일 경로만 모듈 아래로 바뀐다. |
| 다른 파트 호출 | 다른 파트 Facade 직접 호출 | 창구 인터페이스(`…Gateway`) 뒤에 HTTP 구현과 연결 전 구현을 둔다 | 다른 서비스 클래스를 import하지 말고 창구 인터페이스와 DTO를 추가한다. |
| 서비스 간 통신 | 메서드 호출 | 내부 API `/internal/v1/…`와 `X-Internal-Token` | 계약은 `docs/contracts/*.md`에 기록하고 응답 호환성을 지킨다. |
| DB | `public` 하나, `db/migration` | 서비스마다 스키마(`identity`, `project`, `billing`, `change`)와 `db/<서비스>` Flyway. `public`은 모놀리스 데이터(전환 때 각 스키마로 이전) | 새 마이그레이션은 소유 서비스에 추가하고 적용된 파일은 고치지 않는다. |
| 로그인 토큰 | HS256 공유 키 | identity의 RS256·JWKS, 전환 기간 HS256 병행 | `APP_JWT_JWK_SET_URI`와 `INTERNAL_SERVICE_TOKEN`을 환경에 맞게 설정한다. |
| 현재 사용자 확인 | `CommonFacade` | `shared-lib`의 `HttpMemberLookup`→identity 내부 API | 호출하는 서비스에 `IDENTITY_SERVICE_BASE_URL`을 설정한다. |
| 실행 | 앱 하나, 8080 | billing 8082, project 8083, identity 8084, change(메일 포함) 8085 (local 포트) | 서비스마다 `./gradlew :<모듈>:bootRun`. 다른 서비스 기능을 쓰려면 해당 서비스도 띄우고 주소를 넣는다. |
| 이미지 | Dockerfile 하나 | 서비스마다 `<서비스>/Dockerfile` 4개 | Docker build context는 레포 루트다. |
| 관측 | `application-observability.yml` 하나, 관리 포트 8081 | 서비스마다 `application-observability.yml`. 로컬 관리 포트 billing 9082, project 9083, identity 9084, change 9085(앱 포트 + 1000), `application` 태그는 서비스 이름. 네 이미지 모두 OpenTelemetry Java agent 포함 | 로컬 관리 포트는 겹치지 않게 임시로 정한 값이라 관측 담당이 바꿔도 된다. k8s는 프로필 대신 환경 변수(`MANAGEMENT_SERVER_PORT=8081` 등)로 켠다. |
| 빌드·CI | 루트 빌드 | 모듈 빌드·전체 빌드, 구조 규칙(`architecture-test`), gitleaks, 서비스 이미지 4개 | 문서만 바뀐 CI는 빌드·이미지를 건너뛴다. |
| 서비스 간 연결 | Facade 직접 호출 | 모든 창구 인터페이스가 HTTP 내부 API로 연결된다(아래 표). 트랜잭션을 넘는 흐름(프로젝트 생성 + PM 등록, 기준선 변경 → 재분석 표시)도 동기 HTTP다 | 주소 환경변수가 없으면 연결 전 구현(503 또는 빈 결과)이 쓰인다. 서비스마다 `*_SERVICE_BASE_URL`을 넣는다. |
| 프런트 API | `/api/v1/…` | 같은 경로 유지 | 응답 형식·오류 코드는 유지하고 내부 API만 서비스 계약으로 추가한다. |

### 서비스 간 연결 현황

창구 인터페이스(부르는 쪽 모듈에 둔, 필요한 메서드만 적은 Java 인터페이스)마다 구현이 둘 있고, 주소 환경변수가 있으면 HTTP 구현, 없으면 연결 전 구현이 쓰인다. 고르는 규칙과 설계 결정은 [docs/contracts/service-calls.md](docs/contracts/service-calls.md)에 있다.

1. **HTTP 구현**(`Http…Gateway`): 서비스를 따로 띄우고 주소 환경변수가 있을 때. `shared-lib`의 `InternalApiClient`로 `X-Internal-Token`을 붙여 부른다. 불리는 쪽 업무 오류(예: 403 `GLOBAL_FORBIDDEN`)는 상태·코드를 그대로 전달하고, 연결 실패·시간 초과·5xx는 503 `…_EXTERNAL_NOT_CONNECTED`로 바꾼다.
2. **연결 전 구현**(`NotConnected…Gateway`, `@Fallback`): 주소가 없을 때. 503을 낸다(프로젝트→청구 미청구만 빈 목록).

| 부르는 쪽 → 불리는 쪽 | 창구 인터페이스 | 내부 API | 주소 환경변수 (부르는 쪽에 설정) |
|---|---|---|---|
| 모든 서비스 → identity (로그인 사용자 확인) | `shared-lib` `HttpMemberLookup` | `GET /internal/v1/auth/members` | `IDENTITY_SERVICE_BASE_URL` |
| project → identity (권한·PM 등록·역할·PM 목록·감사) | `ProjectIdentityGateway` | `/internal/v1/auth/project-permissions/check`, `project-members`, `project-members/role`, `members/{id}/project-ids`, `project-managers/query`, `audits` | `IDENTITY_SERVICE_BASE_URL` |
| project → 변경 처리 (변경 요청 수·재분석 대상 수) | `ProjectChangeRequestGateway` | `/internal/v1/change-requests/counts`, `reanalysis-targets/count`, `baseline-changed`(기준선 변경 알림) | `CHANGE_SERVICE_BASE_URL` |
| project → billing (요약 카드 미청구) | `ProjectBillingGateway` | `POST /internal/v1/billing/projects/unbilled-summaries` | `BILLING_SERVICE_BASE_URL` |
| billing → 합의 (합의 항목·합의의 프로젝트) | `BillingExternalGateway` | `/internal/v1/agreements/items/{id}`, `/{id}/project` | `CHANGE_SERVICE_BASE_URL` |
| billing → identity (권한 5종·감사) | `BillingExternalGateway` | `/internal/v1/auth/project-permissions/check`, `audits` | `IDENTITY_SERVICE_BASE_URL` |
| billing → project (직무·증빙 검증, 감사용 회사 ID) | `BillingExternalGateway` | `/internal/v1/projects/{id}/job-roles/{id}/validate`, `acceptance-evidence/validate`, `billing-evidence/validate`, `membership` | `PROJECT_SERVICE_BASE_URL` |
| identity → project (프로젝트의 회사 ID) | `ProjectMembershipGateway` | `GET /internal/v1/projects/{id}/membership` | `PROJECT_SERVICE_BASE_URL` |
| 변경 처리 → project (프로젝트·첨부·기준선·청크·단가표·영향 워크북, 합의 확정 → 기준선 생성) | `ChangeProjectGateway`, `ScopeProjectGateway`, `EstimateProjectGateway`, `RunProjectGateway` | `/internal/v1/projects/...`(#13 계약), `/{id}/baselines/from-agreement` | `PROJECT_SERVICE_BASE_URL` |
| 변경 처리 → identity (권한·변경 요청 권한·담당자·감사) | `ChangeIdentityGateway`, `ScopeIdentityGateway`, `EstimateAuthorizationGateway`, `RunAuthorizationGateway` | `/internal/v1/auth/project-permissions/check`, `change-request-permissions/check`, `assignees/validate`, `audits` | `IDENTITY_SERVICE_BASE_URL` |

기준선 흐름(모놀리스에서는 같은 트랜잭션의 이벤트): project가 기준선을 만들면 그 트랜잭션 안에서 change의 `baseline-changed`를 불러 진행 중 변경 요청에 "재분석 필요"를 표시한다(change가 꺼져 있으면 기준선 생성도 롤백). 합의 확정으로 change가 project에 기준선 생성을 요청할 때는 project가 다시 알리지 않고, change가 자기 트랜잭션에서 표시한다(서로 되부르면 잠금이 엉킴).

모든 호출에 같은 `INTERNAL_SERVICE_TOKEN`이 필요하다. 계약(경로·필드·오류)은 `docs/contracts/`의 `identity-service.md`, `project-service.md`, `billing-service.md`, `change-service.md`에 있다. 컨테이너로 띄워 서로 통신하는지 확인한 기록은 project-docs `task/infra/1120-msa/test`에 있다.

## 모듈 의존 규칙

| 규칙 | 어떻게 막나 |
|---|---|
| 서비스 모듈(`*-service`)은 `shared-lib`만 의존하고 다른 서비스를 의존하지 않는다. `architecture-test`만 테스트 구성에서 모든 모듈을 의존한다 | Gradle 규칙(루트 `build.gradle`), `ModuleBoundaryTest`(architecture-test) |
| `shared-lib`는 어떤 모듈도 의존하지 않는다 | `SharedLibArchitectureTest` |
| 독립 서비스는 HTTP API·이벤트로 연결하고 변경 처리 모듈은 소유 Gateway·DTO를 사용한다 | `ChangeServiceArchitectureTest`와 연결 계층 리뷰 |
| 서비스 내부의 controller/repository 및 integration 접근 규칙을 지킨다 | `BillingArchitectureTest`, `ProjectArchitectureTest`, `IdentityArchitectureTest` |
| 업무별 내부 구조 규칙을 지킨다 | `EstimateArchitectureTest`, `ScopeArchitectureTest`, `RunCoordinationArchitectureTest` |

## 모듈 내부 구조

```
com.weave.<module>
├── controller   REST API
├── service      비즈니스 로직 (@Transactional)
├── facade       다른 파트에 공개하는 유일한 진입점
├── dto          요청/응답 DTO, facade 반환 타입
├── entity       JPA 엔티티
└── repository   Spring Data JPA
```

## 모듈 경계 규칙

1. 다른 파트의 `entity / repository / service / controller`는 import하지 않는다. **`facade`와 `dto`만** 사용하며, 외부 호출은 소유 Gateway 계약과 DTO를 사용한다.
2. 같은 파트의 FK는 `@ManyToOne(LAZY)`, 다른 파트의 FK는 `UUID xxxId` 필드로만 보관한다.
3. `created_by` 등 작성자 컬럼은 관계선 없이 UUID만 보관한다.
4. `architecture-test`의 `ModuleBoundaryTest`가 검사한다: `./gradlew :architecture-test:test --tests com.weave.ModuleBoundaryTest`. 모듈 사이의 의존성은 Gradle과 각 모듈 ArchUnit 테스트가 막는다.

## 명령 (레포 루트에서)

모든 명령은 레포 루트에서 실행한다.

| 목적 | 명령 |
|---|---|
| 전체 빌드·테스트 | `./gradlew build` |
| 프로젝트 빌드·테스트 | `./gradlew :project-service:build` |
| 청구 빌드·테스트 | `./gradlew :billing-service:build` |
| 인증·조직 빌드·테스트 | `./gradlew :identity-service:build` |
| 변경 처리 빌드·테스트 | `./gradlew :change-service:build` |
| 구조 규칙 테스트 | `./gradlew :architecture-test:test` |
| 이미지 빌드 | `docker build -f project-service/Dockerfile -t weave-project:local .` |
| 이미지 빌드 | `docker build -f billing-service/Dockerfile -t weave-billing:local .` |
| 이미지 빌드 | `docker build -f identity-service/Dockerfile -t weave-identity:local .` |
| 이미지 빌드 | `docker build -f change-service/Dockerfile -t weave-change:local .` |

이미지 명령을 포함한 모든 명령은 반드시 레포 루트에서 실행한다. JWT 키 로테이션은 [docs/jwt-key-rotation.md](docs/jwt-key-rotation.md)를 참고한다. DB 통합 테스트는 `WEAVE_DB_TEST=true`와 `DB_URL`(새 데이터베이스 권장, Flyway가 서비스 스키마를 만든다)로 켠다. CI도 같은 방식으로 job마다 빈 PostgreSQL에서 DB 통합 테스트를 돌린다(`.github/workflows/ci-cd.yml`). DB 통합 테스트는 관리 계정(`weave`)으로 실행한다. 일부 테스트가 임시 스키마를 만들기 때문에 서비스 계정으로 실행하면 해당 테스트에서 권한 오류가 난다. 테스트 실행에서는 연결 풀을 3개로 줄인다(루트 `build.gradle`). 모듈 이동은 `python3 scripts/move-change-module.py`로 계획을 보고 필요할 때 `--apply`를 붙인다.

### 청구 서비스 로컬 실행

```bash
docker compose up -d
DB_URL=jdbc:postgresql://localhost:5432/weave DB_USERNAME=billing_app DB_PASSWORD=billing_app \
  ./gradlew :billing-service:bootRun

# 합의(change-service 8085)·인증(8084)·프로젝트(8083)를 HTTP로 부른다. 넣지 않은 주소의 기능은 503이다.
IDENTITY_SERVICE_BASE_URL=http://localhost:8084 CHANGE_SERVICE_BASE_URL=http://localhost:8085 PROJECT_SERVICE_BASE_URL=http://localhost:8083 \
INTERNAL_SERVICE_TOKEN=<같은-내부-토큰> APP_JWT_SECRET_BASE64=<같은-base64-키> \
./gradlew :billing-service:bootRun
```

- 로컬 DB 계정은 `identity_app`, `project_app`, `change_app`, `billing_app`이며 각 서비스는 자기 스키마만 사용한다. `weave`는 DB 초기화·사람이 확인할 때 쓰는 관리 계정이고, `weave_cutover`는 데이터 전환용 계정이다.
- 청구 서비스는 `billing` 스키마와 청구 테이블을 만든다. 스키마 생성 권한이 없으면 미리 만들고 `FLYWAY_CREATE_SCHEMAS=false`로 실행한다.
- 기존 데이터가 필요 없으면 `docker compose down -v` 후 다시 띄우는 것이 가장 간단하다. 기존 볼륨을 유지하려면 컨테이너 안에서 다음처럼 실행한다. Postgres init script는 새 볼륨에서만 자동 실행된다.
  ```bash
  docker exec -i weave-postgres psql -U weave -d weave -v ON_ERROR_STOP=1 \
    -v identity_app_password=identity_app -v project_app_password=project_app \
    -v change_app_password=change_app -v billing_app_password=billing_app \
    -v weave_cutover_password=weave_cutover < docker/postgres/01-create-roles.sql
  docker exec -i weave-postgres psql -U weave -d weave -v ON_ERROR_STOP=1 < docker/postgres/02-grant-weave.sql
  ```
- `02-grant-weave.sql`은 관리 계정이 이후 `public`에 만드는 테이블에도 `weave_cutover`의 SELECT 권한이 자동으로 부여되도록 default privilege를 설정한다. 전환 직전에는 원본 테이블 소유자가 다를 수 있으므로 (나)를 한 번 더 적용한다.
- 주소를 넣지 않은 서비스의 호출(예: `PROJECT_SERVICE_BASE_URL`이 없을 때 직무·증빙 검증·감사)은 `503 BILLING_EXTERNAL_NOT_CONNECTED`다.

## DB·Flyway

같은 Postgres DB를 쓰되 서비스마다 자기 스키마와 자기 Flyway 기록표를 갖는다.

```
weave DB
├─ public   ← 모놀리스에서 전환하는 기존 테이블·데이터
├─ billing  ← 청구 서비스: 청구 마이그레이션·테이블
├─ identity ← 인증·조직 서비스: 인증 마이그레이션·테이블
└─ project  ← 프로젝트 서비스: 프로젝트 마이그레이션·테이블
```

- 서비스 마이그레이션은 `billing-service/src/main/resources/db/billing`, `identity-service/src/main/resources/db/identity`, `project-service/src/main/resources/db/project`에 둔다. 서비스별 버전 번호를 분리한다.
- 서비스마다 폴더 이름을 다르게 두어 서비스별 Flyway 리소스를 분리한다.
- Flyway는 자기 기록표의 체크섬을 검증한다. 적용된 마이그레이션 파일은 **절대 고치지 않는다**. 변경은 새 버전 파일로 추가한다.
- 새 서비스 스키마는 빈 테이블로 시작하고 기존 `public` 데이터는 복사·검증·트래픽 전환 후 별도 정리한다.
- 스키마 생성 권한이 없는 환경은 인프라에서 스키마를 미리 만들고 `FLYWAY_CREATE_SCHEMAS=false`로 실행한다.

### 로컬 실행과 전환 리허설

`docker compose up -d`로 로컬 의존성을 준비하고 change 8085, billing 8082, project 8083, identity 8084를 local 프로필로 실행한다.

일괄 전환 순서는 먼저 [`docs/cutover/README.md`](docs/cutover/README.md)를 보고, 서비스별 세부 절차를 따른다.

identity 리허설은 `MONOLITH_DIR=../weave-backend ./gradlew :identity-service:bootJar && MONOLITH_DIR=../weave-backend bash scripts/cutover/identity/rehearsal.sh`, project 리허설은 `MONOLITH_DIR=../weave-backend ./gradlew :project-service:bootJar && MONOLITH_DIR=../weave-backend bash scripts/cutover/project/rehearsal.sh`로 실행한다. 실제 절차는 `docs/cutover/` 문서를 따른다.
billing 리허설은 `MONOLITH_DIR=../weave-backend bash scripts/cutover/billing/rehearsal.sh`로 실행한다. 기본 Postgres 컨테이너·포트는 `weave-postgres:5432`이며 `PG_CONTAINER`, `PG_PORT`로 바꿀 수 있다. 실제 절차는 `docs/cutover/billing-service.md`를 따른다.

## 모놀리스 변경 반영

모놀리스 변경은 [docs/monolith-sync.md](docs/monolith-sync.md)의 모듈별 기준 커밋과 절차에 따라 반영한다.

```bash
git remote add monolith https://github.com/Weave-B2B/weave-backend.git
git fetch monolith
```

- `git merge monolith/dev`처럼 통째로 merge하지 않는다. 해당 패키지 변경만 패치로 가져온다.
- 모놀리스에서 옮겨 온 파일은 고치지 않는다. 정리·리팩터링·이름 변경은 전환이 끝난 뒤 한다.

## 이슈·커밋

- MSA 작업 이슈는 이 레포에서 새로 만들고, 모놀리스 이슈는 `weave-backend`에 있다.
- 복사 시점 이전 커밋 메시지의 `#번호`는 `weave-backend` 이슈 번호다.
- 브랜치 흐름은 `dev` → `main`이다.

## 오류 코드

- `global/exception/ErrorCode`와 `GlobalErrorCode`는 `shared-lib`에 있다.
- 업무 enum은 각 소유 모듈에 있다: `ProjectErrorCode`는 `project-service`, `ChangeRequestErrorCode`·`ScopeErrorCode`·`EstimateErrorCode`·`AgreementErrorCode`·`RunErrorCode`·`MailErrorCode`는 `change-service`, `BillingErrorCode`는 `billing-service`, `CommonErrorCode`는 `identity-service`다.

| 파트 | enum | 접두어 |
|---|---|---|
| A | `project.exception.ProjectErrorCode` | `PROJECT_` |
| B | `changerequest.exception.ChangeRequestErrorCode` | `CR_` |
| C | `scope.exception.ScopeErrorCode` | `SCOPE_` |
| D | `estimate.exception.EstimateErrorCode` | `ESTIMATE_` |
| E | `agreement.exception.AgreementErrorCode` | `AGREEMENT_` |
| F | `billing.exception.BillingErrorCode` | `BILLING_` |
| G | `common.exception.CommonErrorCode` | `COMMON_` |
| 메일 | `mail.exception.MailErrorCode` | `MAIL_` |
| 실행 | `run.exception.RunErrorCode` | `RUN_` |

규칙은 파트 접두어로 의미를 구분하고, HTTP 숫자를 코드에 넣지 않으며, 프론트·로그는 `code`를 사용하고, 전 파트 코드 문자열을 중복하지 않는다. GLOBAL 오류를 중복 정의하지 않으며 다른 파트의 `exception` 패키지를 import하지 않는다. `architecture-test`의 `ErrorCodeConventionTest`는 shared-lib·identity-service·project-service·billing-service·change-service의 enum을 검사한다.

## 서비스 로컬 실행 (네 서비스를 함께)

```bash
docker compose up -d     # Postgres(+ LocalStack S3). SQS·AI까지 쓰려면 weave-infra의 compose.local.yaml(LocalStack S3·SQS)을 쓴다

# 각 서비스는 자기 계정으로 실행한다 (값은 직접 만들고 출력·커밋하지 않는다)
export DB_URL=jdbc:postgresql://localhost:5432/weave GOOGLE_CLIENT_ID=local
export APP_JWT_SECRET_BASE64="$(openssl rand -base64 32)" INTERNAL_SERVICE_TOKEN="$(openssl rand -hex 24)"
export IDENTITY_SERVICE_BASE_URL=http://localhost:8084 PROJECT_SERVICE_BASE_URL=http://localhost:8083 \
       BILLING_SERVICE_BASE_URL=http://localhost:8082 CHANGE_SERVICE_BASE_URL=http://localhost:8085 \
       APP_JWT_JWK_SET_URI=http://localhost:8084/.well-known/jwks.json

DB_USERNAME=identity_app DB_PASSWORD=identity_app ./gradlew :identity-service:bootRun   # 터미널마다 하나씩 (RS256 서명 키는 identity의 application-secret.yml)
DB_USERNAME=project_app DB_PASSWORD=project_app ./gradlew :project-service:bootRun
DB_USERNAME=billing_app DB_PASSWORD=billing_app ./gradlew :billing-service:bootRun
DB_USERNAME=change_app DB_PASSWORD=change_app ./gradlew :change-service:bootRun
```

- local 프로필은 identity 주소가 없으면 개발용 헤더(`X-Dev-*`)로 사용자를 받는다. 위처럼 identity를 띄우고 주소를 넣으면 JWT로 받는다.
- 서비스를 하나만 띄우면 그 서비스가 부르는 다른 서비스 기능은 503(`…_EXTERNAL_NOT_CONNECTED`)이다.
- Prometheus 지표를 보려면 `SPRING_PROFILES_ACTIVE=local,observability`로 띄운다. 지표는 관리 포트의 `/actuator/prometheus`(billing 9082, project 9083, identity 9084, change 9085)에 있다. 로컬 메일 서버(`MAIL_HOST`)가 없으면 identity의 `/actuator/health`는 메일 항목 때문에 503이다(모놀리스와 같음).
- 컨테이너로 네 서비스 + AI + LocalStack을 함께 띄우는 스크립트와 결과는 project-docs `task/infra/1120-msa/test`에 있다.
- change-service 비동기 오케스트레이션은 `AI_ORCHESTRATION_ASYNC=true`(기본값)로 켜며, `false`면 기존처럼 실행 완료를 기다린다.

루트는 빌드 묶음이며 실행 앱이 아니다. 스키마 변경은 각 서비스의 `src/main/resources/db/<서비스>/`에 추가하며 자세한 절차는 [docs/migrations/README.md](docs/migrations/README.md)를 따른다.

## 메모

- `ai_analysis`는 `change-service`의 `common.ai` 소유이며 업무 파트는 `AiAnalysisFacade`로 접근한다.
- `agreement_item`은 E(`agreement`) 소유다.
- 상태 컬럼은 값 목록 확정 전까지 `String`으로 둔다.
- ERDCloud가 정보 우선이며 ERD 변경 시 엔티티도 함께 수정한다.

## 업무 패키지 참고

| 파트 | 현재 위치 | 업무 |
|---|---|---|
| A | `project-service/com.weave.project` | 프로젝트·문서·계약 기준선 |
| B | `change-service/com.weave.changerequest` | 변경 요청 접수·구조화 |
| C | `change-service/com.weave.scope` | 합의 근거 검색·범위 판단 |
| D | `change-service/com.weave.estimate` | 영향 파악·내부 의사결정 |
| E | `change-service/com.weave.agreement` | 고객 협의·최종 합의 |
| F | `billing-service/com.weave.billing` | 실행·검수·청구 |
| G | `identity-service/com.weave.common` | 인증·회사·구성원·감사 |
| AI | `change-service/com.weave.common.ai` | AI 분석 상태·결과 |
| 메일 | `change-service/com.weave.mail` | Gmail 연결·수집 |

## 모놀리스 시절 기록

아래는 현재 MSA 구조가 아닌 2026-11-03 모놀리스 시절의 프런트·수동 DB 기록이다. 내용은 삭제하지 않고 보존한다.

### 프런트 연동 복구 (2026-11-03)

- 인증 연결은 최신 dev 브랜치의 B `ChangeRequestAuthenticationInterceptor`와 C `CurrentMember` 계약을 사용한다. 팀원이 추가한 공통 인증 처리를 재사용하며 별도 중복 인터셉터를 등록하지 않는다.
- local 프로필은 변경 요청의 최초 상태를 `RECEIVED`로 설정한다. `CHANGE_REQUEST_INITIAL_PROGRESS_STATUS`로 변경 가능하며 운영 정책은 별도다.
- 오래 실행 중인 서버의 classpath가 최신 의존성과 달라 500이 발생할 수 있다. Gradle 프로젝트를 갱신하고 기존 서버를 종료한 뒤 `./gradlew bootRun`으로 다시 실행한다.
- 기존 DB에는 baseline.change_agreement_id, change_request.lock_version, review/item revision 등의 컬럼이 누락되어 있었다. 로컬 ddl-auto=update와 기존 G/E 수동 마이그레이션을 적용했다.
- 기존 테이블 갱신 시 생성 컬럼이 참조 원본 컬럼보다 먼저 추가되면 Hibernate의 첫 update가 실패할 수 있다. `db/manual/V20261103__b_active_keys.sql`이 이 순서를 보완한다. 기존 업무 데이터가 있는 환경은 스키마·backfill 검토 후 적용한다.

### 로컬 S3

`docker compose up -d`는 PostgreSQL과 S3 개발 저장소도 실행한다. S3는 `127.0.0.1:4566`으로만 노출한다. ready hook `docker/localstack/init-s3.sh`가 weave-dev-files 버킷과 5173용 브라우저 CORS를 초기화한다.

이번 환경에서는 LocalStack 4.0.3의 이미지 digest를 고정해 테스트했다. 최신 이미지의 인증 요구 변경은 [공식 안내](https://blog.localstack.cloud/localstack-single-image-next-steps/)를 참고한다. 이 저장소는 개발용이며 운영 저장소가 아니다. 확인한 공개 버전에서 컨테이너 재생성 시 버킷 메타데이터·객체가 복구되지 않았으므로, 마운트 볼륨만으로 영구 보존을 보장하지 않는다. 재생성하면 테스트 파일 재업로드가 필요하다. 업무 파일의 영구 보관은 실제 S3 등 별도 저장소를 사용해야 한다.

### 실제 검증

프런트 5173의 /api 프록시를 통해 프로젝트 생성/조회, PDF upload-url→PUT→complete→문서 등록/조회, 기준선 생성/조회, 변경 요청 등록/조회, 검토 버전 생성, 항목 저장/조회, 범위 판단 저장/이력 조회가 2xx로 성공했다. 파일 업로드와 문서 등록은 실제 S3 개발 저장소를 사용했다. 색인 상태는 PENDING이며 AI 분석 완료를 흉내 내지 않았다. Google 로그인 프런트 연결과 AI 분석 완료 검증·프런트 연결은 별도 작업이다. 최신 dev에 추가된 AI 범위 분석 API는 이번 실행 검증에 포함하지 않았다.
