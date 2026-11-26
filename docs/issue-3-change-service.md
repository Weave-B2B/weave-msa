# #3 변경 처리 코드 모듈 분리 — 작업 기록

> #3 당시의 기록이다. 여기 나오는 "루트 앱·루트 조립 어댑터"는 #18에서 없앴다. 지금 change-service는 독립 실행 앱(`change` 스키마, 포트 8085)이고, 프로젝트·인증은 HTTP 내부 API로 부른다(README의 서비스 간 연결 현황 참고).

## 결과

사람 2의 변경 처리 경계 정리와 코드 모듈 이동을 완료했다.
`change-service`는 현재 **독립 빌드 가능한 라이브러리 모듈**이며, 독립 배포 서비스는 아니다.
루트 앱이 모듈과 로컬 어댑터를 조립해 기존 업무·DB 트랜잭션을 유지한다.
운영 라우팅·DB 이관·외부 API 연결·배포는 수행하지 않았다.
커밋·push 상태는 Git 이력으로 확인하며, PR 병합·배포는 별도 절차다.

```text
weave-msa/
├── shared-lib/
├── billing-service/          기존 독립 앱, 외부 연동은 아직 NotConnected
├── change-service/
│   ├── build.gradle          shared-lib만 의존, java-library
│   └── src/
│       ├── main/java         244개 클래스, Java 패키지 유지
│       └── test/             독립 테스트·ArchUnit·계산/범위 fixture
└── src/
    ├── main/java             인증·조직·프로젝트·메일·루트 조립 어댑터
    ├── main/resources        기존 설정·Flyway 단일 원본
    └── test                  전체 앱·DB·로컬 연결 계층 통합 테스트
```

운영 패키지: `changerequest`, `scope`, `estimate`, `agreement`, `run`, `common.ai`.
추가 계약은 `change.integration` 및 각 패키지의 `integration`에 둔다.
모듈명은 기존 레포의 `*-service` 규칙에 맞춰 `change-service`로 확정했다.

## 완료한 작업

| 작업 | 결과 |
| --- | --- |
| 원본 변경 추적 | monolith 원격·push 차단·서비스별 조회 도구 준비 |
| 원본 #113 반영 | Run 계산 컨텍스트·재산정·검토 API·견적 검증·fixture·설정·새 V7 반영 |
| 원본 #111 담당 변경 반영 | 회신 재분석의 이전 항목 복원·반영 누락 수정 |
| run·estimate·scope 경계 | 소유 Gateway·DTO로 프로젝트·인증 직접 의존 제거 |
| changerequest·agreement·common.ai 경계 | ChangeIdentityGateway·ChangeProjectGateway와 소유 enum/record 적용 |
| 기준선 이벤트 | 루트 브리지로 같은 트랜잭션에서 전달, BEFORE_COMMIT 유지 |
| 파일 이동 | 운영 244개·기존 독립 테스트 42개·fixture 3개 이동. 전체 모듈 경계 테스트 추가 |
| Gradle | 서비스 모듈은 shared-lib만 의존. 루트 조립 앱이 change-service를 포함 |
| 파라미터 메타데이터 | 라이브러리에서도 -parameters 유지, 기존 MVC 계약 보존 |
| 빌드·테스트 | 모듈 단독·루트 패키징·전체 DB 테스트 통과 |
| 이동 리허설 | 루트 src 없는 임시 공간에서 shared-lib+change-service 단독 빌드 통과 |
| Docker 구성 | 루트 이미지가 변경 처리 모듈을 복사·패키징하도록 수정. 이미지 빌드·배포는 미실행 |
| 청구 | 기존 Gateway 경계·독립 빌드·17개 테스트 확인. HTTP 외부 연동은 이번 범위 밖 |

## 동작 보존과 조립 방식

루트의 프로젝트·메일 코드에는 변경 처리로 향하는 역방향 호출이 남아 있다.
루트가 `implementation project(':change-service')`로 조립한다.
서비스 모듈이 루트를 참조하는 방향은 허용하지 않으며 Gradle 규칙이 이를 막는다.

루트 전용 `com.weave.integration.change` 구현은 기존 CommonFacade·ProjectFacade에 위임한다.
변경 처리 모듈에는 이 구현·프로젝트 DTO·인증 DTO·외부 엔티티를 넣지 않는다.
직군 enum은 문자열로, 금액은 BigDecimal 그대로 매핑한다. 감사 map의 null 값도 보존한다.

합의 확정→기준선 생성→재분석 표시는 기존 동기 트랜잭션을 유지한다.
`BaselineChangedEventBridge`가 프로젝트 이벤트를 같은 트랜잭션 안에서 소유 이벤트로 변환하고,
기존 `BaselineChangedListener`가 BEFORE_COMMIT에 처리한다.
실제 Spring 이벤트·트랜잭션 동기화 테스트에서 처리 시점과 실패 시 커밋 차단을 확인했다.

SQS 전송·결과 수신 구현과 AI HTTP 계약은 변경하지 않았다. 같은 Java 패키지로 모듈에 이동했다.
`Agent1DecompositionService`의 인증 참조만 소유 계약으로 변경했다.
독립 앱·DB로 전환하면 별도의 API/이벤트 계약과 사용자에게 보이는 상태 전환 설계가 필요하다.

## 원본 추적

- 원본 복사 기준: `042d968`.
- #113 반영 기준: `2b19794`, 원본 커밋 `13b350f`.
- 최신 변경 처리 반영 기준: `d99d22f`, 원본 커밋 `d7aa449` (#111).
- 모놀리스 전체 merge는 하지 않았다. 기존 Flyway V0~V6의 blob은 변경하지 않았다.
- 새 V7과 계산 golden fixture는 해당 원본 blob 그대로 반영했다.
- 프로젝트 Java 코드·테스트·엑셀 템플릿은 사람 1 범위이므로 이관하지 않았다.
- `findCurrentImpactWorkbook`은 루트 전용 Run Project 어댑터가 기존 Repository를
  원본 #113과 동일한 조건으로 조회한다. 프로젝트 공개 API가 준비되면 위임 구현을 교체한다.
- #111의 mail/MailSyncService·테스트 정렬 수정은 사람 2 범위 밖이라 미반영이다.
  전체 메일 수집 흐름을 최신으로 맞췄다는 뜻은 아니므로 메일 담당에게 공유해야 한다.
- MSA dev의 CI 변경(PR #5, `6a01684`)은 fast-forward로 반영했다.

```bash
git fetch monolith
python3 scripts/monolith-status.py change
python3 scripts/monolith-status.py billing
```

조회 도구는 코드·기록을 수정하지 않고, 바뀐 파일의 현재 MSA 위치도 보여 준다.
운영 코드는 `change-service/src/main/java`에, 통합 테스트 일부는 루트에 있다.
원본 테스트 패치를 전부 `--directory=change-service`로 적용하면 안 된다.
출력된 실제 위치를 확인하고 적용한다. 설정·마이그레이션은 별도로 검토한다.

## 검증

```bash
# DB 없이 독립 코드 모듈 검증
./gradlew :change-service:build :shared-lib:build :billing-service:build

# 루트 앱 패키징
./gradlew :bootJar

# 전체 테스트: 테스트 전용 DB 환경변수와 WEAVE_DB_TEST=true 필요
./gradlew build

# 파트 경계와 로컬 조립 테스트
./gradlew :test --tests com.weave.ModuleBoundaryTest --tests 'com.weave.integration.change.*'

# 기존 계산 fixture 도구의 클래스패스
./gradlew calculationFixtureClasspath
```

2026-11-23 전체 빌드 결과:

| 대상 | 통과 | 건너뜀 | 실패 |
| --- | ---: | ---: | ---: |
| change-service | 407 | 0 | 0 |
| 루트 앱 | 243 | 1 | 0 |
| shared-lib | 19 | 0 | 0 |
| billing-service | 17 | 0 | 0 |
| 합계 | 686 | 1 | 0 |

건너뛴 1개는 별도 수동 실행용 ContractServerLauncherTest다.
임시 PostgreSQL(pgvector pg16)을 별도 포트·일회용 저장소로 생성해 실제 DB 테스트를 활성화했다.
V0~V7 마이그레이션 성공을 확인했고 검증 후 임시 컨테이너를 제거했다.
기존 개발 DB·볼륨·SQS·AI 서버는 검증에 사용하지 않았다.
전체 빌드 로그: `/private/tmp/weave-issue3-full-build.log`.

추가로 루트 src를 제외한 임시 공간에서 change-service·shared-lib만 복사해 빌드·407개 테스트를
통과했다. 루트 Boot JAR에 change-service JAR가 포함되고 시작 클래스가 WeaveApplication인 것도 확인했다.
모듈 이동 후 기존 파트 경계 검사가 양쪽 소스를 검사하도록 보완하고 통과를 확인했다.

## 이동 스크립트

```bash
python3 scripts/move-change-module.py          # dry-run
python3 scripts/move-change-module.py --apply  # 이동, 기존 대상이 있으면 중단
```

스크립트는 Java 패키지를 바꾸지 않으며 대상 파일을 덮어쓰지 않는다.
루트 앱·외부 Facade·조립 계층이 필요한 테스트는 루트에 유지한다.
현재 재실행 계획은 0개다. Git의 rename 추적을 위해 이동과 무관한 포맷 정리는 하지 않았다.
이력에 반영할 때 경계 수정과 위치 이동을 별도 커밋/PR로 검토할 수 있게 정리한다.

## 이번 단계 밖의 후속 작업

- 변경 처리 독립 Boot 앱·전용 Flyway/DB·실제 HTTP/이벤트 연결·내부 인증.
- 프로젝트·메일의 역방향 호출을 원격 계약으로 전환하고 루트 조립 의존 제거.
- 합의·기준선 흐름의 분산 처리 상태와 실패·재시도 정책 합의.
- 청구의 NotConnected 구현을 실제 외부 연동으로 교체.
- 운영 데이터 이관·라우팅 전환·배포 및 모놀리스 원본 코드 제거.
- 메일 담당의 #111 수집 순서 변경 반영, 프로젝트 담당의 #113 프로젝트 코드 반영.

이 후속 작업 전까지 모놀리스 원본 코드는 지우지 않고 서비스별 추적을 계속한다.

## 2026-11-24 재검증

현재 chore/#3의 미커밋 변경을 대상으로 재검증했다. 최신 monolith/dev는 여전히 d99d22f이며
변경 처리 담당 코드의 추가 미반영 변경은 없다. 사람 1의 미병합 작업과 통합한 검증은 아니다.

### 발견·수정한 회귀

청구 Dockerfile과 동일하게 shared-lib·billing-service만 복사한 임시 환경에서
루트 build.gradle의 무조건적인 `project(':change-service')` 참조 때문에 Gradle 설정이 실패했다.
`findProject(':change-service')`로 등록 여부를 확인한 뒤 루트 조립 의존을 추가하도록 수정했다.
청구 이미지에 변경 처리 소스를 추가하지 않고 기존 서비스별 빌드 분리를 유지한다.
수정 후 청구 전용 환경의 build·17개 테스트·Boot JAR 패키징이 통과했다.

### 실행 결과

- 새 일회용 PostgreSQL에서 `WEAVE_DB_TEST=true ./gradlew build --rerun-tasks` 실행.
  전체 687개 중 686개 통과, 수동 계약 서버 테스트 1개만 건너뜀. 실패 0개.
- Flyway V0~V7 적용 성공. 검증용 프로세스와 DB 컨테이너는 종료·제거했다.
- mock 없이 실제 루트 Boot JAR 기동 성공. 변경 처리 JAR 포함과 WeaveApplication 진입점 확인.
- SMTP 인증 정보가 없는 환경의 원래 health 응답은 메일 검사 때문에 503이었다.
  이 검증 프로세스에만 `--management.health.mail.enabled=false`를 지정하면
  `/actuator/health`가 HTTP 200, DB·diskSpace·ping·ssl 모두 UP이었다.
  저장소의 메일 health 설정은 수정하지 않았다. 실제 SMTP·SQS·AI 연동은 검증 대상 밖이다.
- `git diff --check`, 원본 변경 조회 및 이동 스크립트 재실행 계획 0개 확인.
- 전체 빌드 로그: `/private/tmp/weave-issue3-review-full-build.log`.
- 실제 기동 로그: `/private/tmp/weave-issue3-review-startup-isolated.log`.

현재 코드 모듈 분리 단계의 검증은 통과했다. 독립 배포 전환 및 사람 1 작업 병합 후의
통합 검증은 별도로 필요하다. 재검증 시점에는 커밋·push 전 상태였다.


## 2026-11-26 dev 통합 준비

- 작업 브랜치 chore/#3에 origin/dev `d61181c`를 병합했다.
- identity-service 분리, 공통 JWT/JWKS 검증, 내부 멤버십 조회 변경을 보존했다.
- Dockerfile·README·build.gradle·settings.gradle·반영 기록의 충돌 5건을 해결했다.
- 루트는 identity-service와 change-service를 모두 조립한다. 모듈이 존재할 때만
  의존을 등록해 서비스별 일부 파일만 복사하는 Docker 빌드를 유지한다.
- 원본 모놀리스 반영 기준은 서비스별 기록을 그대로 유지한다. #115 반영 작업은 별도다.
- 임시 PostgreSQL에서 전체 build --rerun-tasks 통과:
  루트 212개, change-service 407개, identity-service 46개, shared-lib 58개,
  billing-service 20개 통과. 수동 계약 서버 1개만 건너뜀(총 744개, 통과 743개).
- 실제 루트 JAR 기동 및 DB health UP 확인. SMTP 검사는 검증 프로세스에서만 제외했다.
- 사람 1 리뷰 후 dev 병합을 위한 PR을 준비한다. 원격 dev 직접 push는 하지 않는다.
