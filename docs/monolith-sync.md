# 모놀리스 반영 기록

> `weave-msa`는 모놀리스(`weave-backend`)를 커밋 이력째 복사해 만들었다. 모놀리스는 그 뒤로도 계속 개발되므로, 각 모듈을 작업할 때 복사 이후 모놀리스에 들어온 해당 패키지의 변경을 가져와 반영한다.
> 이 파일은 모듈별로 "모놀리스의 어느 커밋까지 반영했는지"를 기록한다. 반영할 때마다 코드 변경과 **같은 PR**에서 갱신한다.

## 기록

| 모듈 | 모놀리스 경로 | 마지막으로 반영한 모놀리스 커밋 | 반영한 날 | 상태 |
| --- | --- | --- | --- | --- |
| `billing-service` | `src/{main,test}/java/com/weave/billing` | `2b19794` | 2026-11-23 | 모듈 분리됨, 다른 서비스 연결 전. `042d968..2b19794`(#113) 확인, 해당 변경 없음 |
| `shared-lib` | `src/{main,test}/java/com/weave/global` (`global/storage`, `JwtCurrentMemberProvider`, `LocalCurrentMemberProvider` 제외) | `2b19794` | 2026-11-23 | 모듈 분리됨. `042d968..2b19794`(#113) 확인, 해당 변경 없음 |
| `change-service/mail` | `src/{main,test}/java/com/weave/mail` | `988e57d` | — | Gmail 수집 코드 및 원본 V8·V9 반영. V8은 적용 순서를 위해 포함한 nullable 제목 컬럼이며 Agent1 제목·요약 기능 코드는 변경 처리 행 기준으로 별도 추적. |
| `change-service` | `changerequest`, `scope`, `estimate`, `agreement`, `run`, `common/ai` | `d99d22f` | 2026-11-23 | #3 코드 모듈 이동·경계 정리 완료. #113·#111 담당 변경 반영. 실행·동기 연결·public 스키마는 루트에서 유지. 임시 DB 전체 빌드 검증, 독립 배포 전 |
| `identity-service` | `src/{main,test}/java/com/weave/common` (`common/ai` 제외), `global/auth`의 현재 사용자 구현 | `97d74fb` | 2026-11-25 | 모듈 분리됨. `042d968..97d74fb` 확인, 해당 패키지 변경 없음 |
| `project-service` | `project`, `global/storage` | `988e57d` | 2026-11-26 | 모듈 분리됨. #92 `ProjectListService` 미청구 합산 미반영(청구 연결 후) |

`042d968` = `042d968b54e772ab5e2ba672004342c4cca1317b` (복사 시점의 모놀리스 `dev`)
`2b19794` = 모놀리스 `dev`에 #113(`feat/#59-workbook-rate-card-and-run-sync`)이 머지된 커밋. 바뀐 곳은 `project`, `run`, `estimate`, 마이그레이션 `V7`(`run_input` 변경, 단가표 가져오기 이력 테이블), 로컬 설정으로, 모두 루트(아직 안 나눈 코드)에 해당한다. 변경 처리는 #3에서 해당 변경을 Gateway 계약에 맞춰 반영했다. 프로젝트·문서는 Java 코드와 엑셀 템플릿 이관이 남아 있어 기준을 유지한다. 공유 루트의 새 V7은 원본 그대로 추가했으며 기존 마이그레이션은 수정하지 않았다.

`d99d22f` = #111 회신 재분석 수정(`d7aa449`) 병합 커밋.
변경 처리의 ExternalMailIntakeFacade·테스트는 원본 그대로 반영했다.
같은 커밋의 mail/MailSyncService·테스트 정렬 변경은 사람 2 범위 밖이라 미반영이다.
변경 처리 반영 기준을 전체 메일 수집 흐름의 반영 기준으로 사용하지 않는다.

`97d74fb` = 모놀리스 `dev`에 #93(`feat/#92-project-unbilled-summary`)이 머지된 커밋. 이 범위에서 바뀐 곳은 `common/ai`와 마이그레이션 `V7~V9`이며 인증·조직 대상이 아니다.

`988e57d`에는 모놀리스 #92가 이미 머지되어 있지만, MSA 프로젝트·문서에는 미청구 합산을 반영하지 않고 `List.of()`로 남겼다. 청구 연결 방식(청구 내부 API 또는 화면 조합)이 정해진 뒤 반영한다.
#92 커밋 `f10465f`는 프로젝트 목록 CSV 내보내기 맨 앞의 BOM(`﻿`)도 지웠다(`ProjectListService`와 `ProjectListServiceTest`의 기대값 모두). 엑셀에서 한글 CSV가 깨지지 않게 넣어 둔 문자라 의도인지 확인되지 않아 MSA에서는 BOM을 유지했다. #92를 반영할 때 이 줄이 의도한 변경인지 작성자에게 확인한 뒤 가져온다.

**곧 들어올 변경:** 프로젝트·문서 → 청구 호출은 MSA에서 계약(청구 API를 화면에서 조합 등)으로 바꿔야 한다.

## 반영하는 방법 (요약)

사람 2 담당 범위는 `python3 scripts/monolith-status.py change` 또는
`python3 scripts/monolith-status.py billing`로 기록 기준의 변경을 조회할 수 있다.
먼저 `git fetch monolith`를 실행한다. 도구는 코드를 적용하거나 반영 기준을 갱신하지 않는다.
변경 처리의 #3 진행 및 미반영 항목은 [작업 기록](issue-3-change-service.md)에 있다.

변경 처리 운영 코드는 `change-service/src/main/java`로 이동했다.
독립 테스트·fixture도 모듈에 있고, 루트 앱·실제 DB·외부 Facade가 필요한 통합 테스트는
루트 `src/test`에 남아 있다. 조회 도구의 "MSA 적용 위치"를 확인해 파일별로 반영한다.
변경 처리 테스트 전체에 `--directory=change-service`를 일괄 적용하지 않는다.
현재 루트 조립 앱을 유지하므로 설정·Flyway의 단일 원본도 루트에 있다.

```bash
# 처음 한 번: 모놀리스를 원격 저장소로 추가 (원격 설정은 clone하면 따라오지 않음)
git remote add monolith https://github.com/Weave-B2B/weave-backend.git

git fetch monolith
BASE=042d968                                     # 위 표의 "마지막으로 반영한 모놀리스 커밋"
PATHS="src/main/java/com/weave/billing src/test/java/com/weave/billing"

git log --oneline $BASE..monolith/dev -- $PATHS  # 무엇이 바뀌었나 (비어 있으면 맞출 것 없음)
git diff $BASE..monolith/dev -- $PATHS \
  | git apply --3way --directory=billing-service # 모듈 경로로 붙여 적용
```

- 비교는 항상 **모놀리스 쪽 경로**로 한다. `weave-msa`에서 파일을 모듈로 옮겨도 모놀리스 이력은 그대로라서 비교에 영향이 없다.
- `git merge monolith/dev`(통째로 합치기)는 하지 않는다.
- 마이그레이션(`src/main/resources/db/migration`)·설정·의존성 변경은 패치로 가져오지 않고, 해당 서비스 부분만 손으로 옮긴다.
- 전환이 끝난 모듈은 모놀리스에서 해당 패키지를 지우고 상태를 "전환 완료"로 바꾼다. 그 뒤로는 맞추지 않는다.
