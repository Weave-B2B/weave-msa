# 저장소 작업 지침

- 작업 전 현재 브랜치·HEAD·기존 변경과 저장소의 템플릿·규칙을 확인하고 다른 작업의 소스·프로세스·데이터를 보존한다.
- [공통 개발·검증 절차](../weave-infra/docs/agent-development-loop.md)에 따라 **관련 테스트 → 작업 코드 반영 → 기동 확인·E2E → 결함 수정·재검증**을 진행한다. 변경 서비스와 공통 코드의 영향을 받는 서비스를 확인하고 DB·큐·기존 볼륨은 보존한다.
- 미커밋 수정·worktree 반영은 인프라의 `bash scripts/msa-local.sh dev all --msa-repo PATH`를 사용한다. 먼저 `--dry-run`으로 소스·런타임 경로를 확인하고 필요하면 `--root PATH`를 명시한다. 단일 서비스만 수정했다면 해당 그룹을 선택할 수 있으나 `shared-lib`·공통 Gradle 수정은 `all`로 반영한다. `dev`는 pull 없이 스냅샷을 빌드하며 `update`/`update --no-pull`은 깨끗한 checkout 전용이다. 임시 커밋·stash/reset으로 우회하지 않는다. 안전한 실행 경로가 없으면 E2E 미실행 범위를 보고한다.
- sibling 문서가 없으면 실제 인프라 checkout과 검증 환경을 먼저 확인한다. 이전 서버의 결과를 수정 코드 검증으로 보고하지 않는다.
- 문서만 바뀌면 서식·링크만 확인하고 서버를 교체하지 않는다. 별도 요청 없이 커밋·push·PR·병합·운영 배포는 하지 않는다.
