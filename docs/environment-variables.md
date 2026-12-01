# 환경 변수 목록

백엔드가 읽는 환경 변수를 정리한 문서다. 기준 파일은 `application.yml`, `application-local.yml`, `application-secret.example.yml`, `compose.yaml`, `Dockerfile`, `.github/workflows/ci-cd.yml`이다. 설정을 바꾸면 이 문서도 함께 고친다.

## 1. 애플리케이션 런타임 (Spring Boot)

### 필수 (기본값 없음)

| 변수 | 용도 | 로컬 값 / 비고 |
|---|---|---|
| `DB_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/weave` |
| `DB_USERNAME` | DB 계정 | 서비스별 `identity_app` / `project_app` / `change_app` / `billing_app` |
| `DB_PASSWORD` | DB 비밀번호 | 로컬 기본값은 계정 이름과 같다(로컬 전용). **운영에서는 이 값을 쓰지 않고, 서비스 계정마다 따로 정한 비밀번호를 Secret으로 주입한다.** 계정을 만들 때 `01-create-roles.sql`에 같은 비밀번호를 넘긴다 |
| `GOOGLE_CLIENT_ID` | Google OAuth 클라이언트 ID | 팀 공유 채널에서 받는다 |
| `APP_JWT_SECRET_BASE64` | JWT 서명 키 (Base64, 32바이트 이상) | `openssl rand -base64 32`로 생성한다 |
| `APP_JWT_RSA_PRIVATE_KEY` | identity RS256 PKCS#8 PEM 개인키 | Secrets Manager → ExternalSecret 주입 |
| `APP_JWT_RSA_KEY_ID` | identity 현재 RSA `kid` | 개인키 설정 시 필수 |
| `APP_JWT_RSA_PREVIOUS_PUBLIC_KEYS` | 이전 공개키 목록 (`kid=Base64(X.509 DER 공개키)`, 쉼표 구분) | 키 로테이션 기간에만 설정 |
| `APP_JWT_JWK_SET_URI` | 서비스가 읽을 identity JWKS 주소 | 예: `http://localhost:8084/.well-known/jwks.json` |
| `INTERNAL_SERVICE_TOKEN` | 서비스 간 내부 API 인증 토큰 | 네 서비스(identity·project·billing·change)에 같은 값으로 설정한다 |

로컬에서는 `application-secret.example.yml`을 `application-secret.yml`로 복사해서 값을 채운다. 이 파일은 git에 올리지 않는다.

```bash
cp <서비스>-service/src/main/resources/application-secret.example.yml <서비스>-service/src/main/resources/application-secret.yml
```

같은 이름의 환경 변수가 있으면 환경 변수 값을 쓴다. 운영 환경에서는 환경 변수나 Secret으로 주입한다.

### 선택 (기본값 있음)

| 변수 | 기본값 | 용도 |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | `local` (Docker 이미지는 `prod`) | 활성 프로필 |
| `APP_ACCESS_TOKEN_TTL_SECONDS` | `3600` (1시간) | Access 토큰 유효 시간 |
| `APP_REFRESH_TOKEN_TTL_SECONDS` | `1209600` (14일) | Refresh 토큰 유효 시간 |
| `APP_REFRESH_COOKIE_SECURE` | `false` | Refresh 쿠키에 Secure 속성을 붙일지 여부 |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000` | CORS 허용 Origin (쉼표로 구분) |
| `S3_BUCKET` | `weave-files` | S3 버킷 이름 (local 프로필은 `weave-dev-files`로 고정) |
| `AWS_REGION` | `ap-northeast-2` | S3 리전 |
| `MAIL_HOST` | (비어 있음) | 인증번호·비밀번호 재설정 메일 SMTP 서버. dev는 `smtp.gmail.com`. 비어 있으면 발송하지 않는다 (local 프로필은 메일 내용을 WARN 로그로 출력, 그 밖은 503) |
| `MAIL_PORT` | `587` | SMTP 포트 (STARTTLS) |
| `MAIL_USERNAME` / `MAIL_PASSWORD` | (비어 있음) | SMTP 계정. Gmail은 2단계 인증을 켠 계정의 **앱 비밀번호**(16자리). 운영은 Secret으로 주입 |
| `MAIL_FROM` | `MAIL_USERNAME` | 보내는 사람 주소 (Gmail은 로그인 계정과 같아야 한다) |
| `MAIL_FROM_NAME` | `Weave` | 보내는 사람 이름 |
| `APP_WEB_BASE_URL` | `http://localhost:5173` | 비밀번호 재설정 메일 링크(`<주소>/#/password-new?token=…`)에 쓰는 프론트 주소 |
| `IDENTITY_SERVICE_BASE_URL` | (비어 있음) | billing의 identity-service 주소. 로컬 billing은 `http://localhost:8084`를 secret 예시에 사용한다 |
| `IDENTITY_SERVICE_TIMEOUT` | `PT3S` | billing→identity 연결·읽기 타임아웃 |
| `CHANGE_SERVICE_BASE_URL` | (비어 있음) | billing이 합의 내부 API(change-service)를 부를 주소. 비어 있으면 합의 조회가 503 `BILLING_EXTERNAL_NOT_CONNECTED` |
| `CHANGE_SERVICE_TIMEOUT` | `3s` | billing→change-service(합의) 연결·읽기 타임아웃 |
| `PROJECT_SERVICE_BASE_URL` | (비어 있음) | billing·identity가 project-service 내부 API를 부를 주소 |
| `PROJECT_SERVICE_TIMEOUT` | `3s` | billing·identity→project-service 연결·읽기 타임아웃 |

project-service 호출 설정:

| 변수 | 기본값 | 용도 |
|---|---|---|
| `CHANGE_SERVICE_BASE_URL` | (비어 있음) | project-service가 change-service 내부 API를 부를 주소 |
| `CHANGE_SERVICE_TIMEOUT` | `3s` | project-service→change-service 연결·읽기 타임아웃 |

### Gmail 자동 수집 (선택, #111)

`GMAIL_ENABLED=true`일 때만 쓴다. 흐름·GCP 준비는 [gmail-ingestion.md](gmail-ingestion.md).

| 변수 | 기본값 | 용도 |
|---|---|---|
| `GMAIL_ENABLED` | `false` | 기능 전체 켜기. false면 연결·수집 API가 `MAIL_GMAIL_NOT_CONFIGURED`(503), 웹훅은 403 |
| `GMAIL_CLIENT_ID` | `GOOGLE_CLIENT_ID` | Gmail 연결용 OAuth 웹 클라이언트 ID |
| `GMAIL_CLIENT_SECRET` | (비어 있음) | 같은 클라이언트의 secret. **Secret으로 주입** |
| `GMAIL_REDIRECT_URI` | `http://localhost:8085/api/v1/mail/gmail/callback` | OAuth 콜백. 환경별 도메인으로 바꾸고 GCP 클라이언트에 등록 |
| `GMAIL_FRONTEND_REDIRECT_URL` | (비어 있음) | 연결 후 돌려보낼 프론트 화면. 비어 있으면 JSON 응답 |
| `GMAIL_TOKEN_KEY_BASE64` | (비어 있음) | refresh token 암호화 키(32바이트, `openssl rand -base64 32`). **환경마다 새로 생성·Secret 주입**, 바꾸면 전원 재연결 |
| `GMAIL_PUBSUB_TOPIC` | (비어 있음) | `projects/<id>/topics/<topic>`. 비어 있으면 watch 미등록(이벤트 수신 없음) |
| `GMAIL_PUSH_AUDIENCE` | (비어 있음) | push 구독 OIDC audience = `https://<도메인>/api/v1/mail/gmail/webhook` |
| `GMAIL_PUSH_SERVICE_ACCOUNT` | (비어 있음) | push 구독 인증 서비스 계정 이메일 |
| `GMAIL_WATCH_LABEL` | `INBOX` | 감시할 라벨 |

### local 프로필 전용 (`application-local.yml`)

| 변수 | 기본값 | 용도 |
|---|---|---|
| `S3_ENDPOINT` | `http://localhost:4566` | 서버가 접속하는 LocalStack 주소 |
| `S3_PUBLIC_ENDPOINT` | (비어 있음) | Presigned URL에 넣을 주소. 비어 있으면 `S3_ENDPOINT`를 쓴다. 백엔드를 Docker로 띄울 때만 `http://localhost:4566`으로 지정한다 |
| `CHANGE_REQUEST_INITIAL_PROGRESS_STATUS` | `RECEIVED` | 변경 요청을 만들 때의 초기 진행 상태 |

### AWS 자격 증명 (운영)

운영 설정에는 S3 access key를 넣지 않는다. access key가 비어 있으면 앱은 AWS 기본 자격 증명 체인을 쓴다. 따라서 IRSA나 인스턴스 역할을 쓰거나, 표준 변수인 `AWS_ACCESS_KEY_ID`와 `AWS_SECRET_ACCESS_KEY`를 주입하면 된다.

## 2. 로컬 인프라 (`compose.yaml`)

## 2-1. project-service

project-service는 아래 환경 변수를 읽는다. DB·JWT·내부 서비스 연결 변수는 identity/billing과 같은 이름을 사용한다.

| 변수 | 기본값 | 용도 |
|---|---|---|
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | 없음 | PostgreSQL 연결과 `project` 스키마 |
| `APP_JWT_SECRET_BASE64` | 빈 값 | HS256 JWT 검증 키 |
| `APP_JWT_JWK_SET_URI` | 빈 값 | RS256 JWT JWKS 주소 |
| `IDENTITY_SERVICE_BASE_URL` | 빈 값 | identity-service 주소 |
| `IDENTITY_SERVICE_TIMEOUT` | `3s` | identity-service 연결 타임아웃 |
| `BILLING_SERVICE_BASE_URL` | 빈 값 | project-service가 청구 내부 API를 호출할 주소 |
| `BILLING_SERVICE_TIMEOUT` | `3s` | project-service→billing 연결·읽기 타임아웃 |
| `INTERNAL_SERVICE_TOKEN` | 빈 값 | 내부 서비스 인증 토큰 |
| `S3_BUCKET` | `weave-files` (local: `weave-dev-files`) | 파일 저장 버킷 |
| `AWS_REGION` | `ap-northeast-2` | S3/SQS 리전 |
| `S3_ENDPOINT` / `S3_PUBLIC_ENDPOINT` | localstack / 빈 값 | local S3 endpoint와 presigned URL endpoint |
| `SQS_ENABLED` | `false` | 문서 색인 SQS 사용 여부 |
| `SQS_ENDPOINT` | 빈 값 (local: `http://localhost:4566`) | SQS endpoint |
| `SQS_INDEX_REQUEST_URL` / `SQS_INDEX_RESULT_URL` | 빈 값 (localstack 기본 URL) | 색인 요청·결과 큐 |
| `SQS_RESULT_VISIBILITY_SECONDS` | `60` | 결과 큐 visibility timeout |
| `SQS_MAX_RECEIVE_COUNT` | `3` | 결과 메시지 최대 수신 횟수 |
| `FLYWAY_CREATE_SCHEMAS` | `true` | `project` 스키마 자동 생성 |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173,http://localhost:3000` | CORS 허용 Origin |
| `SERVER_PORT` | `8083` (local) | HTTP 포트 |

| 서비스 | 변수 | 값 |
|---|---|---|
| postgres | `POSTGRES_DB` / `POSTGRES_USER` / `POSTGRES_PASSWORD` | `weave` / `weave` / `weave` (관리 계정) |
| localstack | `SERVICES` | `s3` |
| localstack | `PERSISTENCE` | `"1"` |

LocalStack이 준비되면 `docker/localstack/init-s3.sh`가 `weave-dev-files` 버킷과 CORS 설정을 만든다.

## 3. CI/CD (GitHub Actions)

| 위치 | 변수 | 비고 |
|---|---|---|
| Repo Variables | `AWS_ROLE_ARN` | OIDC로 맡을 IAM 역할 ARN(`weave-github-actions-ecr`, weave-backend와 같은 역할). 비어 있으면 ECR 푸시를 건너뛴다 |
| Repo Variables | `IMAGE_PLATFORM` | `linux/amd64`(기본) 또는 `linux/arm64` |
| 워크플로 env | `ECR_REPOSITORY` | `weave-<모듈 이름>` (예: `weave-identity-service`). 이미지마다 저장소가 따로 있으며 ECR에 미리 만들어 둬야 한다. dev/main 머지 때 `dev-<SHA 7자리>`·`main-<SHA 7자리>` 태그로 푸시하고, 배포(Argo CD)에는 아직 연결하지 않는다 |
| 워크플로 env | `AWS_REGION` | `ap-northeast-2` (하드코딩) |
| 워크플로 env | `GITLEAKS_VERSION` | `8.28.0` (시크릿 스캔) |
| build-and-test env | `SPRING_PROFILES_ACTIVE`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `GOOGLE_CLIENT_ID` | CI 전용 더미 값 |
| build-and-test env | `APP_JWT_SECRET_BASE64` | 실행할 때마다 `openssl rand -base64 32`로 생성한다 |

Repo Variables는 Settings > Secrets and variables > Actions > Variables에서 설정한다. Repository Secrets는 쓰지 않는다. AWS 인증은 OIDC로 받는다.

## 4. 운영 배포 체크리스트

- [ ] 필수 변수 5개(`DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `GOOGLE_CLIENT_ID`, `APP_JWT_SECRET_BASE64`)를 Secret으로 주입했다.
- [ ] identity-service에 `APP_JWT_RSA_PRIVATE_KEY`·`APP_JWT_RSA_KEY_ID`를, JWT를 검증하는 서비스에 `APP_JWT_JWK_SET_URI`를 넣었다 (RS256). `APP_JWT_SECRET_BASE64`는 HS256 병행 기간에만 둔다.
- [ ] HTTPS 환경에서 `APP_REFRESH_COOKIE_SECURE=true`로 설정했다.
- [ ] `CORS_ALLOWED_ORIGINS`에 실제 프론트엔드 도메인을 넣었다.
- [ ] `S3_BUCKET`을 실제 버킷 이름으로 지정했다. 지정하지 않으면 `weave-files`가 된다.
- [ ] S3 접근 권한(IRSA 또는 인스턴스 역할)을 부여했다.
- [ ] (Gmail 사용 시) `GMAIL_CLIENT_SECRET`·`GMAIL_TOKEN_KEY_BASE64`를 Secret으로 주입하고, OAuth 클라이언트와 같은 GCP 프로젝트에 Pub/Sub 토픽·push 구독(`/api/v1/mail/gmail/webhook`)을 만들었다.

> 참고: 아직 `application-prod.yml`이 없다. Docker 이미지는 `prod` 프로필로 뜨지만 prod 전용 설정이 없어서 모든 값이 `application.yml` 기본값을 따른다.
