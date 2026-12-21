# weave-msa

### zipercent의 프로젝트 변경 관리 백엔드

**계약을 기준으로 요청을 검토하고, 변경의 영향부터 합의·실행·정산까지 기록합니다.**

`weave-msa`는 zipercent의 업무 데이터와 API를 관리하는 저장소입니다. 계정·프로젝트·변경·청구를 4개 독립 서비스로 나누고, AI 분석 결과를 실제 검토·승인·합의 흐름에 연결합니다.

[서비스 바로가기](https://zipercent.cloud) · [프로젝트 Overview](https://github.com/Weave-B2B) · [Frontend](https://github.com/Weave-B2B/weave-frontend) · [AI Agent](https://github.com/Weave-B2B/weave-ai-agent)

<br>

## 백엔드가 연결하는 업무

```mermaid
flowchart LR
    A[프로젝트·계약 기준] --> B[변경 요청]
    B --> C[AI 분석·PM 검토]
    C --> D[공수·비용·일정 산정]
    D --> E[제안·고객 합의]
    E --> F[실행·검수·청구·정산]
```

| 업무 | 백엔드의 역할 |
| --- | --- |
| **판단 기준 관리** | 문서 버전과 기준선을 관리하고 검토 당시의 기준 보존 |
| **요청·검토 관리** | 원문·첨부·항목·질문·답변과 PM 판단 기록 |
| **AI 작업 연결** | 분석 입력·상태·결과, 대기·재시도·재개 관리 |
| **영향 산정** | 직무·단가·정책을 적용한 계산과 검토·승인 |
| **합의 이후 추적** | 제안·합의를 실행·검수·청구·입금 확인으로 연결 |
| **접근 통제** | 회사·프로젝트·행동별 권한을 API에서 검사 |

<br>

## 4개 서비스의 역할

### identity-service · 사용자와 권한

사용자 인증과 회사·프로젝트 참여 관계를 관리합니다.

- 이메일·Google 로그인, 이메일 인증·비밀번호 재설정
- 회사 생성·초대·수락, 구성원과 프로젝트 멤버 배정
- 역할·행동별 권한, 회사 이메일 인증
- Google 계정 연결, 회사 나가기·소유권 이전·회원 탈퇴

[서비스 상세 보기 →](identity-service/README.md)

### project-service · 프로젝트와 판단 기준

변경 요청을 판단하는 데 필요한 프로젝트·문서·기준 데이터를 관리합니다.

- 프로젝트 생성·조회·수정, 홈 집계·즐겨찾기·열람
- 파일 업로드·다운로드, 문서 버전·청크·문서 검토
- 기준선 구성·변경과 대상 요청의 재분석 연계
- 회사·프로젝트 단가표, 일정·재무 기준

[서비스 상세 보기 →](project-service/README.md)

### change-service · 변경 검토와 합의

요청 수신부터 AI 검토·영향 산정·고객 합의까지 처리합니다.

- 요청 원문·첨부·메모, 검토 버전·항목·질문·답변
- AI 분석 조정, 범위 제안·PM 판단·근거 관리
- 공수·비용·일정·가격 검토와 승인
- 협의안·PDF·전달·응답·합의, Gmail·Jira·GitHub 연동

[서비스 상세 보기 →](change-service/README.md)

### billing-service · 실행과 정산

최종 합의가 실제 실행·청구로 이어지는 과정을 관리합니다.

- 합의 항목의 실행 가능 여부, 실행·결과·검수
- 청구 조건·후보·청구서 작성·발행·PDF
- 합의·청구 금액 검증과 미청구 집계
- 정산 계획·청구서 연결·입금 확인

[서비스 상세 보기 →](billing-service/README.md)

<br>

## 서비스는 어떻게 연결되나요?

```mermaid
flowchart TB
    CLIENT[Frontend / API 라우팅]
    CLIENT --> ID[identity-service]
    CLIENT --> PR[project-service]
    CLIENT --> CH[change-service]
    CLIENT --> BI[billing-service]
    PR -->|권한·멤버십| ID
    CH -->|권한·담당자| ID
    BI -->|권한·승인| ID
    CH -->|문서·기준선·단가| PR
    BI -->|최종 합의·산정| CH
    BI -->|계약·재무 기준| PR
    PR --> Q[SQS / 비동기 작업]
    CH --> Q
    CH --> AI[AI API]
    Q --> WORKER[AI worker]
```

도식은 주요 호출 관계입니다. 전체 계약은 [서비스 간 호출 문서](docs/contracts/service-calls.md)에서 관리합니다.

| 경계 | 연결 방식 |
| --- | --- |
| **서비스 간 업무 호출** | 내부 HTTP API와 호출 측 Gateway·DTO |
| **AI 장시간 작업** | SQS 요청·결과와 백엔드 작업 상태 |
| **서비스 데이터** | 소유 서비스의 DB 계정·스키마·Flyway 이력 |
| **공통 코드** | `shared-lib`의 인증·예외·HTTP·메시징 기능 |

다른 서비스의 엔티티·Repository를 직접 사용하지 않습니다. 서비스 간 작업은 단일 DB 트랜잭션으로 가정하지 않으며 실패·재시도·중복 결과를 업무 상태와 함께 처리합니다.

<br>

## 핵심 설계

### AI 제안과 업무 확정을 구분합니다

AI 모델 실행·색인·검색은 별도 [AI Agent](https://github.com/Weave-B2B/weave-ai-agent)가 담당합니다. 백엔드는 분석 입력·상태·결과를 보존하고 PM 판단·답변·승인과 연결합니다.

금액은 LLM 답변을 그대로 사용하지 않고 백엔드의 단가·정책·계산 도구로 처리합니다.

### 당시의 검토 기준을 남깁니다

문서 버전·프로젝트 기준선·CR 검토 버전을 구분합니다. 기준선 변경은 대상 요청의 재분석 필요 상태로 연결하고 과거 결과는 보존합니다.

항목·질문 개정 번호로 오래된 화면의 저장을 검사하고 동결 버전은 수정 대상에서 구분합니다.

### 회사 참여와 프로젝트 권한을 나눕니다

**계정 → 회사 참여 → 프로젝트 배정 → 행동 권한**을 확인합니다. 회사 이메일 인증이 프로젝트 권한을 대신하지 않으며 VIEWER의 변경 작업도 서버에서 제한합니다.

### 금액과 처리 상태를 구분합니다

합의·청구·입금 확인은 각각의 상태로 관리합니다. 금액은 `BigDecimal`과 통화를 함께 다루고 공급가액·세액·총액을 구분합니다.

정산에서는 청구서 중복 연결과 오래된 기준의 저장을 검사합니다. 입금 확인은 업무 기록이며 은행 자동 대사를 의미하지 않습니다.

<br>

## 기술과 저장소 구조

| 영역 | 기술 |
| --- | --- |
| 애플리케이션 | Java 25, Spring Boot 3.5.6, Gradle |
| 인증·권한 | Spring Security, JWT·JWKS, 회사·프로젝트 역할 |
| 데이터 | Spring Data JPA, PostgreSQL, Flyway |
| 외부 연결 | 내부 HTTP Gateway, S3, SQS, SES, OAuth |
| 검증 | 서비스별 테스트·통합 테스트·아키텍처 검사 |
| 패키징 | 서비스별 실행 JAR·Docker 이미지 |

```text
weave-msa/
├── identity-service/      계정·회사·멤버십·권한
├── project-service/       프로젝트·문서·기준선
├── change-service/        변경 요청·AI·산정·합의·외부 연동
├── billing-service/       실행·검수·청구·정산
├── shared-lib/            공통 인증·예외·HTTP·메시징
├── architecture-test/     모듈·패키지 의존 경계 검사
└── docs/contracts/        API·서비스 간 호출 계약
```

각 서비스는 독립 Spring Boot 애플리케이션입니다. 루트는 Gradle 빌드 묶음이며 별도 실행 앱이 아닙니다. 서비스 모듈은 `shared-lib`만 의존하고 구조 검사는 서비스 간 직접 의존을 확인합니다.

<br>

## API·설계 문서

| 문서 | 내용 |
| --- | --- |
| [서비스 간 호출](docs/contracts/service-calls.md) | 서비스 의존 관계·내부 계약 |
| [identity](docs/contracts/identity-service.md) | 인증·구성원·권한 |
| [project](docs/contracts/project-service.md) | 프로젝트·문서·기준선 |
| [change](docs/contracts/change-service.md) | 변경 요청·검토·AI 연결 |
| [billing](docs/contracts/billing-service.md) | 실행·청구·정산 |
| [프로젝트 멤버십](docs/contracts/project-membership.md) | 회사 참여·프로젝트 생성·배정 |
| [일정·예산](docs/contracts/project-tabs.md) | 연동 업무·예산 조회 |
| [계정 종료](docs/contracts/account-departure.md) | 회사 나가기·소유권 이전·탈퇴 |

<details>
<summary>개발·검증 안내</summary>

JDK 25를 준비하고 저장소 루트에서 실행합니다.

```bash
# 전체 테스트
./gradlew test

# 특정 서비스와 구조 검사
./gradlew :project-service:test :architecture-test:test

# 서비스 실행 파일 생성
./gradlew :project-service:bootJar
```

- 실행에는 DB·인증·내부 서비스 주소 등의 환경 설정이 필요합니다.
- 시크릿 템플릿은 각 서비스의 `application-secret.example.yml`을 참고합니다.
- 실제 자격증명은 커밋하지 않습니다.
- DB 변경은 소유 서비스의 Flyway 새 버전으로 추가합니다.
- 적용된 마이그레이션 수정과 버전 번호 중복을 피합니다.

</details>

---

코드·구성 기준: **2026-12-21 dev**. 코드·저장소에는 기존 프로젝트명 Weave를 사용합니다.
