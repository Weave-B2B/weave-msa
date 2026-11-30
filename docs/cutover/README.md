# 일괄 전환 런북

모든 서비스는 한 번의 점검 창에서 함께 전환한다. 세부 SQL과 서비스별 확인 항목은 [`identity-service.md`](identity-service.md), [`project-service.md`](project-service.md), [`change-service.md`](change-service.md), [`billing-service.md`](billing-service.md)를 따른다.

## 전체 순서

1. 점검 모드로 전환하고 모놀리스의 모든 쓰기(인증·프로젝트·변경·청구)를 중지한다.
2. 네 서비스를 배포해 각 Flyway가 빈 `identity`, `project`, `change`, `billing` 스키마를 만든다.
3~6. `scripts/cutover/run-all.sh`로 identity → project → change → billing 이전과 각 대조, billing 외부 참조 확인을 순서대로 실행한다. 하나라도 오류가 나거나 대조 결과가 0행이 아니면 즉시 멈춘다.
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

실제 전환에서는 `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD` 또는 `PGSERVICE`를 설정하고 다음처럼 실행한다. 비밀번호는 인자로 전달하지 않는다.

```bash
export PGHOST=db.example.internal PGPORT=5432 PGDATABASE=weave PGUSER=cutover
scripts/cutover/run-all.sh weave
```

스크립트는 호스트·DB·계정(비밀번호 제외)을 출력하고 `YES` 확인을 받은 뒤 실행한다. 자동 리허설에서는 `CUTOVER_DB=weave_cutover PG_CONTAINER=weave-postgres scripts/cutover/run-all.sh --yes`처럼 `--yes`를 사용한다. SQL 오류, 대상 스키마의 기존 행, 대조/외부 참조의 0행 위반이 발생하면 그 단계와 결과를 출력하고 다음 단계로 진행하지 않는다.
종료 상태가 0이면 전체 단계가 성공한 것이고, 0이 아니면 중간 중단이다.

## 되돌리기

차이가 있거나 내부 연결이 실패하면 9단계로 진행하지 않는다. 인프라 경로를 모놀리스로 되돌리고 MSA 쓰기를 중지한다. 원본 `public`은 삭제·수정하지 않았으므로 모놀리스 복귀가 가능하다.
