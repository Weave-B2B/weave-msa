# change-service

변경 요청·범위·견적·합의·Run·AI 요청 기록의 코드 모듈이다.
`shared-lib`만 의존하며 루트 앱·프로젝트·인증·청구 코드 없이 빌드한다.

```bash
./gradlew :change-service:build
```

현재는 `java-library` JAR이며 독립 Boot 앱이 아니다.
실행·DB 설정·Flyway는 루트 앱이 관리한다. 루트가 이 모듈을 포함하고
`com.weave.integration.change`의 로컬 어댑터로 프로젝트·인증·감사를 연결한다.
합의 확정→기준선→재분석 표시와 감사 저장은 기존 동기 트랜잭션을 유지한다.

운영 코드는 전부 이 모듈에 있고, 독립 단위·MVC 테스트와 fixture도 이 모듈에 둔다.
실제 DB·루트 전체 앱·로컬 어댑터가 필요한 통합 테스트는 루트 `src/test`에 남긴다.
`ChangeServiceArchitectureTest`가 외부 도메인·루트 조립 코드 참조를 검사한다.

원본 반영 기준과 후속 독립 배포 작업은
[작업 기록](../docs/issue-3-change-service.md) 및
[모놀리스 반영 기록](../docs/monolith-sync.md)을 따른다.
전용 DB·독립 실행·원격 Gateway는 후속 단계다.

Gmail 수집 코드와 테스트는 `com.weave.mail`에 둔다. Gmail 설정과 Flyway V6·V9는
루트 앱에서 관리한다. 원본 V8도 순서대로 적용하도록 함께 포함했다.
V8은 nullable 제목 컬럼만 추가하며 Agent1 제목·요약 기능 코드는 별도 작업이다.
원본 변경 조회는 `python3 scripts/monolith-status.py mail`로 실행한다.
