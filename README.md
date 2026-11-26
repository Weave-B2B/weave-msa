# weave-msa

`weave-backend`(모듈형 모놀리스, Spring Boot 3.5 / Java 25 / PostgreSQL)를 **MSA로 나누는 레포**다.
`weave-backend`를 커밋 이력째 복사해 만들었고(복사 시점 `042d968`), 서비스를 하나씩 Gradle 모듈로 떼어 낸다. 모놀리스(`weave-backend`)는 그대로 운영되며, 서비스가 하나씩 전환될 때마다 모놀리스에서 해당 코드를 지운다.

## 레포 구조

```
weave-msa/
├─ settings.gradle      모듈 목록 (폴더가 있는 모듈만 등록)
├─ build.gradle         루트 앱 설정 + 모듈 공통 설정(subprojects) + 모듈 의존 규칙
├─ shared-lib/          공통 모듈 (라이브러리)
├─ billing-service/     청구 서비스 (실행 앱, Dockerfile, billing 스키마)
├─ identity-service/    인증·조직 서비스 (실행 앱, identity 스키마)
├─ project-service/     프로젝트·문서 서비스 (실행 앱, project 스키마)
├─ change-service/      변경 처리 코드 모듈 (실행·DB·동기 연결은 루트에서 조립)
├─ src/                 루트 앱 (프로젝트·문서·메일·로컬 연결 계층·통합 테스트)
├─ Dockerfile           루트 앱 이미지
└─ docs/monolith-sync.md  모듈별로 모놀리스 변경을 어디까지 반영했는지 기록
```

| 모듈 | 서비스 | 원래 패키지 (모놀리스) | 상태 |
| --- | --- | --- | --- |
| `shared-lib` | 공통 | `global` (`global.storage`, `JwtCurrentMemberProvider`, `LocalCurrentMemberProvider` 제외) | 분리됨 |
| `billing-service` | 청구 | `billing` | 분리됨. 다른 서비스 연결 전 (`NotConnectedBillingExternalGateway`) |
| `change-service` | 변경 처리 | `changerequest`, `scope`, `estimate`, `agreement`, `run`, `common.ai` + 소유 계약 `change.integration` | 코드·단위 테스트 분리됨. 실행·DB·동기 연결은 루트 앱에서 유지 |
| `identity-service` | 인증·조직 | `common` (`common.ai` 제외), `global/auth` | 분리됨 |
| `project-service` | 프로젝트·문서 | `project`, `global/storage` | 분리됨 |

Java 패키지 이름(`com.weave.billing` 등)은 모놀리스와 같다. 파일 위치만 모듈 아래로 옮겼다.

`change-service`는 현재 라이브러리 JAR다. `./gradlew :change-service:build`는 루트 소스 없이도
통과하지만, 실행은 기존 루트 `:bootRun`으로 한다. 루트가 `change-service`를 포함하고
`src/main/java/com/weave/integration/change`의 어댑터로 기존 Facade를 연결한다.
이 단계에서는 합의 확정→기준선→재분석 표시와 감사 저장의 기존 트랜잭션을 유지한다.
독립 Boot 앱·전용 DB·HTTP/이벤트 연동은 후속 전환 범위다.
작업 내용과 검증은 [#3 작업 기록](docs/issue-3-change-service.md)에 있다.

## 모듈 의존 규칙

| 규칙 | 어떻게 막나 |
| --- | --- |
| 서비스 모듈(`*-service`)은 `shared-lib`만 의존한다. 다른 서비스 모듈이나 루트(아직 안 나눈 코드)를 의존하지 않는다 | 루트 `build.gradle`이 빌드를 실패시킨다. 다른 서비스 클래스는 import 자체가 컴파일 오류 |
| `shared-lib`는 어떤 모듈도 의존하지 않는다 | 위와 같음 |
| 독립 배포 서비스는 HTTP API·이벤트로 연결한다. 변경 처리 코드 모듈은 소유 Gateway·DTO를 사용하고, 전환 기간 루트에서 동기 구현을 제공한다 | Gradle 경계 + `ChangeServiceArchitectureTest`, 루트 연결 계층 리뷰 |
| `shared-lib`에는 `com.weave.global` 패키지만, 엔티티·레포지토리 금지 | `SharedLibArchitectureTest` (ArchUnit) |
| 서비스 안: controller는 repository를 직접 쓰지 않음, 다른 서비스를 부르는 HTTP 클라이언트는 `integration` 패키지에서만 | `BillingArchitectureTest` (ArchUnit) |
| 독립 실행하는 청구·인증은 각각 billing·identity 스키마를 사용한다. 루트 조립 앱은 public 스키마·Flyway를 유지한다 | 서비스별 전환 상태와 설정, 리뷰 |

## 명령 (레포 루트에서)

JWT RS256 전환 및 키 로테이션 절차는 [docs/jwt-key-rotation.md](docs/jwt-key-rotation.md)를 참고한다. 전환 기간에는 identity의 RS256과 기존 HS256을 함께 검증할 수 있다.

| 하고 싶은 것 | 명령 |
| --- | --- |
| 전체 빌드 + 테스트 | `./gradlew build` (루트 앱 테스트는 PostgreSQL 필요) |
| 인증·조직 빌드 + 테스트 | `./gradlew :identity-service:build` |
| 청구만 빌드 + 테스트 | `./gradlew :billing-service:build` (DB 필요 없음) |
| 변경 처리만 빌드 + 테스트 | `./gradlew :change-service:build` (DB 필요 없음) |
| 공통 모듈만 | `./gradlew :shared-lib:build` |
| 루트 앱 테스트만 | `./gradlew :test` (앞의 `:` 필요. 없으면 모든 모듈에서 실행) |
| 청구만 실행 | `./gradlew :billing-service:bootRun` (local 프로필, 포트 8082) |
| 청구 이미지 | `docker build -f billing-service/Dockerfile -t weave-billing:local .` (반드시 레포 루트에서) |
| 인증·조직 실행 | `./gradlew :identity-service:bootRun` (local 프로필, 포트 8084) |
| 인증·조직 이미지 | `docker build -f identity-service/Dockerfile -t weave-identity:local .` (반드시 레포 루트에서) |
| 프로젝트·문서 실행 | `./gradlew :project-service:bootRun` (local 프로필, 포트 8083) |
| 프로젝트·문서 이미지 | `docker build -f project-service/Dockerfile -t weave-project:local .` (반드시 레포 루트에서) |
| 루트 앱 이미지 | `docker build -t weave-msa-root:local .` |

변경 처리의 DB·전체 앱 통합 테스트는 루트 `src/test`에 남아 있다.
`WEAVE_DB_TEST=true`와 테스트 전용 DB 설정으로 활성화한다. 계산·범위 fixture는
`change-service/src/test/resources`가 원본이며 루트 테스트도 이 경로를 재사용한다.
이동 스크립트는 `python3 scripts/move-change-module.py`로 계획을 보고 `--apply`로 실행한다.
현재 이동 완료 상태에서 다시 조회하면 0개다.

### 청구 서비스 로컬 실행

```bash
docker compose up -d      # PostgreSQL (루트 앱과 같은 weave DB를 쓰고, 청구 테이블은 billing 스키마에 따로 만든다)
DB_URL=jdbc:postgresql://localhost:5432/weave DB_USERNAME=weave DB_PASSWORD=weave \
  ./gradlew :billing-service:bootRun

# billing-service는 identity-service(기본 http://localhost:8084)의 내부 API로 세션·멤버십을 확인한다. identity를 연결하지 않은 개발 환경에서는 개발용 헤더로만 호출할 수 있다.
# local에서 JWT로 billing을 호출하려면 identity를 먼저 8084로 띄우고 두 앱에 같은 JWT 키·내부 토큰을 넣는다.
IDENTITY_SERVICE_BASE_URL=http://localhost:8084 \
INTERNAL_SERVICE_TOKEN=<같은-내부-토큰> APP_JWT_SECRET_BASE64=<같은-base64-키> \
./gradlew :billing-service:bootRun
curl -H "X-Dev-Company-Id: <UUID>" -H "X-Dev-Member-Id: <UUID>" -H "X-Dev-Member-Role: PM" \
  http://localhost:8082/api/v1/billing/executions/<UUID>
```

- 처음 뜰 때 Flyway가 `billing` 스키마와 청구 테이블 11개를 만든다. dev처럼 앱 계정에 스키마 생성 권한이 없는 환경은 인프라에서 스키마를 미리 만들고 `FLYWAY_CREATE_SCHEMAS=false`로 띄운다.
- 다른 서비스(합의·프로젝트·권한·감사)가 필요한 API는 아직 `503 BILLING_EXTERNAL_NOT_CONNECTED`를 응답한다. `BillingExternalGateway`의 HTTP 구현이 들어오면 연결된다.

## DB·Flyway

같은 Postgres DB를 모놀리스와 함께 쓰되, **서비스마다 자기 스키마와 자기 Flyway 기록표**를 갖는다.

```
weave DB
├─ public 스키마   ← 모놀리스: flyway_schema_history (V0~V6, 모놀리스 파일 체크섬) + 기존 테이블·데이터
└─ billing 스키마  ← 청구 서비스: flyway_schema_history (청구 V1~) + 청구 테이블
└─ project 스키마  ← 프로젝트 서비스: flyway_schema_history (프로젝트 V1~) + 프로젝트 테이블
```

- 마이그레이션은 **서비스 모듈 안의 `db/<서비스 이름>`** 에 둔다 (`billing-service/src/main/resources/db/billing`, `identity-service/src/main/resources/db/identity`, `project-service/src/main/resources/db/project`). 버전 번호도 서비스마다 따로다.
- 루트 앱은 `db/migration`을 쓴다. 루트가 서비스 모듈을 임시로 의존하면(지금은 `identity-service`, `project-service`) 그 모듈의 리소스도 루트 classpath에 올라가므로, 서비스도 `db/migration`에 두면 루트 Flyway가 같은 버전(V1)을 두 번 보고 실패한다. 그래서 서비스마다 폴더 이름을 다르게 한다.
- Flyway는 자기 기록표에 적힌 마이그레이션만 체크섬을 검사하므로, 서비스 스키마를 추가해도 모놀리스 쪽 체크섬은 깨지지 않는다 (2026-11-23 같은 DB에 모놀리스·청구 서비스를 차례로 띄워 모놀리스 `Successfully validated 7 migrations` 확인).
- **모놀리스의 이미 적용된 마이그레이션 파일(`src/main/resources/db/migration/V*.sql`)은 절대 고치지 않는다.** 고치면 RDS 기록과 체크섬이 달라져 모놀리스가 뜨지 않는다. 지울 테이블이 있으면 새 버전 파일을 추가한다.
- 새 서비스 스키마는 **빈 테이블로** 시작한다. 기존 데이터(`public`)는 서비스를 전환할 때 따로 옮긴다 (복사 → 검증 → 트래픽 전환 → 옛 테이블 읽기 전용 기간 → 새 버전 마이그레이션으로 정리).
- dev처럼 앱 계정에 스키마 생성 권한이 없는 환경은 인프라에서 스키마를 미리 만들고 권한을 준 뒤 `FLYWAY_CREATE_SCHEMAS=false`로 띄운다.

## 모놀리스 변경 반영

모놀리스는 계속 개발되므로, 모듈을 작업할 때 복사 이후 모놀리스에 들어온 해당 패키지의 변경을 가져온다. 모듈별 기준 커밋과 절차는 [docs/monolith-sync.md](docs/monolith-sync.md)에 있다.

```bash
git remote add monolith https://github.com/Weave-B2B/weave-backend.git   # 처음 한 번 (clone하면 따라오지 않음)
git fetch monolith
```

- `git merge monolith/dev`(통째로 합치기)는 하지 않는다. 해당 패키지의 변경만 패치로 가져와 모듈 아래에 적용한다.
- 충돌을 줄이려면, 모놀리스에서 옮겨 온 파일은 되도록 고치지 말고 다른 서비스 호출 같은 새 코드는 새 클래스로 추가한다. 옮겨 온 파일의 정리 작업(포맷·이름·리팩터링)은 전환이 끝날 때까지 하지 않는다.

## 이슈·커밋

- MSA 작업 이슈는 이 레포에서 새로 만든다. 모놀리스 이슈는 `weave-backend`에 있다.
- **복사 시점 이전 커밋 메시지의 `#번호`는 `weave-backend`의 이슈 번호**다 (이 레포 이슈와 번호가 겹칠 수 있음).
- 브랜치 흐름은 `dev` → `main`.

---

## 업무 패키지 참고

아래는 기존 파트 구분이다. B~E 및 run·common.ai 코드는 `change-service`에 있고,
F는 `billing-service`, common.ai를 제외한 G는 `identity-service`, A는 루트에 남아 있다.

| 파트 | 패키지 | 업무 | 엔티티 수 | 엔티티 |
|---|---|---|---|---|
| A | `project` | 프로젝트 및 계약 기준선 | 10 | `project`, `file_object`, `document`, `document_version`, `document_chunk`, `baseline`, `baseline_document`, `job_role`, `rate_card_version`, `role_rate` |
| B | `changerequest` | 변경 요청 접수 및 구조화 | 7 | `change_request`, `review_version`, `request_source`, `request_attachment`, `request_item`, `question_answer`, `request_note` |
| C | `scope` | 합의 근거 검색 및 범위 판단 | 3 | `pm_judgment`, `item_evidence`, `judgment_evidence` |
| D | `estimate` | 영향 파악 및 내부 의사결정 | 2 | `estimate_line`, `internal_approval` |
| E | `agreement` | 고객 협의 및 최종 합의 | 6 | `proposal_version`, `delivery_record`, `customer_response`, `response_evidence`, `change_agreement`, `agreement_item` |
| F | `billing` (**`billing-service` 모듈로 분리됨**) | 실행·검수·청구 | 10 | `execution`, `actual_effort`, `acceptance_record`, `acceptance_evidence`, `billing_condition`, `billing_candidate`, `invoice_draft`, `invoice_item`, `billing_record`, `billing_evidence` |
| G | `common` (`common.ai`는 `change-service`, 나머지는 `identity-service`) | 공통 (인증·회사/구성원·감사·AI 분석 상태) | 5 | `app_user`, `company`, `company_member`, `project_member`, `ai_analysis` |

`common.ai` — Java 패키지는 유지하며 실제 파일은 `change-service`에 있다.

`global` — 공통 예외(ErrorCode / ErrorResponse / GlobalExceptionHandler), 설정. **대부분 `shared-lib` 모듈로 옮겼다.** `global.storage`는 루트에 남아 있고, 인증·조직의 `JwtCurrentMemberProvider`·`LocalCurrentMemberProvider`는 `identity-service`로 이동했다. 루트 앱은 과도기 동안 `identity-service`를 임시 의존한다.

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

1. 다른 파트의 `entity / repository / service / controller`는 import 금지. **`facade`와 `dto`만** 사용.
   서비스 소유 Gateway 계약(`change.integration` 및 각 파트의 `integration`)은 외부 호출을 위한 공개 계약이다.
2. 같은 파트 안의 FK는 `@ManyToOne(LAZY)`, **다른 파트의 FK는 `UUID xxxId` 필드**로만 보관.
3. `created_by` 등 작성자 컬럼은 ERD 메모대로 관계선 없이 UUID만 보관.
4. 위 1번은 루트의 `ModuleBoundaryTest`가 검사함 (DB 없이 `./gradlew :test --tests com.weave.ModuleBoundaryTest`). 모듈로 나눈 서비스 사이의 경계는 Gradle이 막는다 (위 "모듈 의존 규칙").

## 오류 코드

- `global/exception/ErrorCode` (`shared-lib`) — 모든 오류 코드 enum이 구현하는 interface
- `global/exception/GlobalErrorCode` (`shared-lib`) — 어느 파트에도 속하지 않는 오류 (`GLOBAL_INVALID_INPUT`, `GLOBAL_NOT_FOUND` …)
- `<module>/exception/XxxErrorCode` — 파트 업무 오류, 해당 파트 소유

| 파트 | enum | 접두어 |
|---|---|---|
| A | `project.exception.ProjectErrorCode` | `PROJECT_` |
| B | `changerequest.exception.ChangeRequestErrorCode` | `CR_` |
| C | `scope.exception.ScopeErrorCode` | `SCOPE_` |
| D | `estimate.exception.EstimateErrorCode` | `ESTIMATE_` |
| E | `agreement.exception.AgreementErrorCode` | `AGREEMENT_` |
| F | `billing.exception.BillingErrorCode` (`billing-service`) | `BILLING_` |
| G | `common.exception.CommonErrorCode` | `COMMON_` |

규칙 (루트의 `ErrorCodeConventionTest`가 검사. 루트 클래스패스의 shared-lib·identity-service·change-service를 포함하며, 별도 앱인 billing-service는 검사 대상이 아니다)
1. 코드는 **의미로 구분**: `파트접두어_상수이름` = `접두어_대상_상황` (예: `COMMON_MEMBER_NOT_FOUND`, `PROJECT_BASELINE_NOT_FOUND`, `CR_ALREADY_FROZEN`)
2. HTTP 상태는 응답 상태 줄에 있으므로 code에 숫자를 넣지 않음 (`COMMON_404` ✗)
3. 프론트 분기·로그 검색은 `code`로 함 (`message` 문구는 바뀔 수 있음)
4. 코드 문자열은 전 파트 통틀어 중복 불가
5. GLOBAL에 있는 오류를 파트에 다시 만들지 않음 (`PROJECT_INVALID_INPUT` ✗ → `GLOBAL_INVALID_INPUT` 사용)
6. 다른 파트의 `exception` 패키지는 import하지 않음 (`ModuleBoundaryTest`)

## 루트 앱 로컬 실행

```bash
docker compose up -d      # PostgreSQL 16 + pgvector
./gradlew :bootRun        # 루트 앱. local 프로필: schema는 Flyway(db/migration)가 만들고 앱은 validate만 한다
```

identity 전환 로컬 리허설(모놀리스로 로그인 → 데이터 이전 → identity에서 같은 토큰·쿠키 사용): `./gradlew bootJar :identity-service:bootJar && bash scripts/cutover/identity/rehearsal.sh` (로컬 Postgres 필요). 실제 전환 절차는 `docs/cutover/identity-service.md`.
project-service 전환 로컬 리허설(모놀리스 데이터 생성 → public에서 project로 이전 → 내부 API 확인): `./gradlew bootJar :project-service:bootJar && bash scripts/cutover/project/rehearsal.sh` (로컬 Postgres 필요). 실제 전환 절차는 `docs/cutover/project-service.md`.

스키마 변경은 `db/manual`이 아니라 `src/main/resources/db/migration/V<번호>__<설명>.sql`로 추가한다. 자세한 절차와 기존 DB 적용 방법은 [docs/migrations/README.md](docs/migrations/README.md)를 참고한다.

## 메모

- `ai_analysis`: `change-service`의 `common.ai` 소유. 각 업무 파트는 `AiAnalysisFacade`로 요청·결과를 조회한다.
- `agreement_item`: E(`agreement`) 소유로 가정.
- 상태 컬럼(`*_status` 등)은 값 목록 확정 전이라 `String`. 확정되면 enum으로 교체.
- ERDCloud가 정보 우선. ERD 변경 시 엔티티도 같이 수정.


## 프런트 연동 복구 (2026-11-03)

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
