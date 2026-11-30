# 일괄 전환 런북

모든 서비스는 한 번의 점검 창에서 함께 전환한다. 세부 SQL과 서비스별 확인 항목은 [`identity-service.md`](identity-service.md), [`project-service.md`](project-service.md), [`change-service.md`](change-service.md), [`billing-service.md`](billing-service.md)를 따른다.

## 전체 순서

1. 점검 모드로 전환하고 모놀리스의 모든 쓰기(인증·프로젝트·변경·청구)를 중지한다.
2. 네 서비스를 배포해 각 Flyway가 빈 `identity`, `project`, `change`, `billing` 스키마를 만든다.
3. identity를 이전하고 `identity/02-verify.sql`이 0행인지 확인한다.
4. project를 이전하고 `project/02-verify.sql`이 0행인지 확인한다.
5. change를 이전하고 `change/02-verify.sql`이 0행인지 확인한다.
6. billing을 이전하고 `billing/02-verify.sql`과 `03-check-references.sql`이 모두 0행인지 확인한다.
7. 하나라도 차이가 나오면 전체 전환을 중단한다. `public`은 읽기만 했으므로 모놀리스 경로로 되돌릴 수 있다.
8. 인프라 경로를 전환하고 네 서비스의 내부 API·JWT·내부 토큰 연결을 확인한다.
   서비스별 경로 목록은 각 서비스 문서에서 확인한다.
9. 확인이 끝난 뒤 모놀리스 쓰기를 재개하지 않고 종료하며, MSA 쓰기를 재개한다.

뒤 서비스가 앞 서비스의 ID를 UUID로 참조하므로 identity → project → change → billing 순서가 필요하다. 인증을 먼저 옮기지 않고 서비스를 하나씩 전환하면 모놀리스에 남은 기능이 사용자를 확인할 수 없어 부분 전환이 불가능하다.

## 실행 계정과 통과 조건

마이그레이션 실행 계정은 `public` 읽기와 네 서비스 스키마 쓰기 권한을 가진 별도 관리 계정이다. 서비스 계정은 자기 스키마만 사용하도록 제한하므로 원본 읽기와 여러 스키마 쓰기를 동시에 맡기지 않는다. 각 단계는 migration 성공, 대조 SQL 0행, 외부 참조 0행을 확인한 뒤 다음 단계로 진행한다.

## 리허설 순서

다음 순서로 실제 모놀리스 리허설을 수행한다.

1. `identity/rehearsal.sh`
2. `project/rehearsal.sh`
3. `change/rehearsal.sh`
4. `billing/rehearsal.sh`

공통 환경변수는 `MONOLITH_DIR`, `PG_CONTAINER`(기본 `weave-postgres`), `PG_PORT`(기본 `5432`)이다. 세부 단계는 각 서비스 문서를 따른다.

## 되돌리기

차이가 있거나 내부 연결이 실패하면 9단계로 진행하지 않는다. 인프라 경로를 모놀리스로 되돌리고 MSA 쓰기를 중지한다. 원본 `public`은 삭제·수정하지 않았으므로 모놀리스 복귀가 가능하다.
