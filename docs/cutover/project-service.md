# project-service 일괄 전환 런북

서비스 실행 계정은 `project_app`(project 스키마 소유)이며, SQL 이전은 `weave_cutover`로 수행한다. 새 리허설 DB에는 계정 생성 후 `02-grant-weave.sql`을 적용한다.

이 절차는 일괄 전환 당일 identity-service 이전과 같은 점검 시간에 수행한다. `public`은 모놀리스의 원본이며, 마이그레이션은 `public`을 읽기만 한다.

## 전제 조건

- project-service가 배포되어 있고 `project` 스키마와 권한이 인프라에서 준비되어 있다.
- project-service와 호출 서비스의 `INTERNAL_SERVICE_TOKEN`, JWT 검증 설정이 준비되어 있다.
- 다른 서비스의 project 창구 HTTP 연결이 준비되어 있다. 연결되지 않은 창구가 하나라도 있으면 전환하지 않는다.
- `scripts/cutover/project/01-migrate.sql`, `02-verify.sql`을 준비한다.

## 실행 순서

실제 전환일에는 이 문서의 SQL을 직접 실행하지 말고 `scripts/cutover/run-all.sh`가 전체 순서의 4단계에서 project 이전·대조를 실행하게 한다.

1. 점검 모드와 모놀리스 전체 쓰기 중지는 전체 순서 1단계에서 한 번에 수행한다.
2. `public` 읽기와 `project` 쓰기 권한이 있는 실행 계정으로 `01-migrate.sql`을 실행한다. 서비스 계정은 자기 스키마만 쓰므로 사용할 수 없다.
3. 같은 계정으로 `02-verify.sql`을 실행한다. 모든 결과가 0행이어야 하며, 차이가 있으면 전체 전환을 중단한다.
4. project 경로 전환은 네 서비스 확인이 끝난 전체 순서 8단계에서 수행한다.
5. MSA 쓰기 재개는 전체 순서 9단계에서 네 서비스가 모두 끝난 뒤 수행한다.

project-service를 배포하고 경로를 전환한다. 대상은 `/api/v1/projects/**`이며 `/api/v1/projects/{id}/change-requests/**`와 `/api/v1/projects/{id}/members/**`는 더 구체적인 규칙으로 먼저 평가한다. 경로 전환은 인프라 작업이다.

리허설에서 사용자 API는 인증·조직 창구가 아직 연결되지 않아 `503 PROJECT_EXTERNAL_NOT_CONNECTED`가 된다. 따라서 사용자 API는 리허설 대상에서 제외하고, 실제 전환 전 창구 연결을 완료해야 한다.

## 전환 후 확인 체크리스트

- [ ] 프로젝트 목록과 상세 조회가 성공한다.
- [ ] 문서 업로드·다운로드·색인(SQS)이 성공한다.
- [ ] `file_object`의 object key가 그대로이고 같은 S3 버킷에서 다운로드된다. S3 파일 자체는 옮기지 않는다.
- [ ] 기준선 생성·조회가 성공한다.
- [ ] 단가표 조회와 엑셀 가져오기가 성공한다.
- [ ] billing·변경 처리·인증이 project 내부 API를 호출할 수 있다.
- [ ] AI 서버의 기존 `/internal/v1/projects/{id}/rate-card` 등 내부 API가 성공한다.

## 되돌리기

문제가 있으면 경로를 모놀리스로 되돌린다. `public`의 옛 테이블은 그대로 있으므로 모놀리스는 계속 사용할 수 있다. 전환 뒤 `project`에만 생긴 새 프로젝트·문서·기준선은 `public`에 자동 반영되지 않는다. 되돌리기 전에 `project → public` 역이전이 필요한지 판단하고, 기본값은 해당 기간 데이터를 수동 확인해 별도 반영하는 것이다. 역이전은 이 런북의 자동 단계가 아니다.
