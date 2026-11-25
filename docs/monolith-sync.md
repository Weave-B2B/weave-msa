# 모놀리스 반영 기록

> `weave-msa`는 모놀리스(`weave-backend`)를 커밋 이력째 복사해 만들었다. 모놀리스는 그 뒤로도 계속 개발되므로, 각 모듈을 작업할 때 복사 이후 모놀리스에 들어온 해당 패키지의 변경을 가져와 반영한다.
> 이 파일은 모듈별로 "모놀리스의 어느 커밋까지 반영했는지"를 기록한다. 반영할 때마다 코드 변경과 **같은 PR**에서 갱신한다.

## 기록

| 모듈 | 모놀리스 경로 | 마지막으로 반영한 모놀리스 커밋 | 반영한 날 | 상태 |
| --- | --- | --- | --- | --- |
| `billing-service` | `src/{main,test}/java/com/weave/billing` | `2b19794` | 2026-11-23 | 모듈 분리됨, 다른 서비스 연결 전. `042d968..2b19794`(#113) 확인, 해당 변경 없음 |
| `shared-lib` | `src/{main,test}/java/com/weave/global` (`global/storage`, `JwtCurrentMemberProvider`, `LocalCurrentMemberProvider` 제외) | `2b19794` | 2026-11-23 | 모듈 분리됨. `042d968..2b19794`(#113) 확인, 해당 변경 없음 |
| `identity-service` | `src/{main,test}/java/com/weave/common` (`common/ai` 제외), `global/auth`의 현재 사용자 구현 | `97d74fb` | 2026-11-25 | 모듈 분리됨. `042d968..97d74fb` 확인, 해당 패키지 변경 없음 |
| (루트) 변경 처리 | `changerequest`, `scope`, `estimate`, `agreement`, `run`, `common/ai` | `042d968` | 2026-11-23 | 작업 전 (루트 `src/`에 그대로) |
| (루트) 프로젝트·문서 | `project`, `global/storage` | `042d968` | 2026-11-23 | 작업 전 (루트 `src/`에 그대로) |

`042d968` = `042d968b54e772ab5e2ba672004342c4cca1317b` (복사 시점의 모놀리스 `dev`)
`2b19794` = 모놀리스 `dev`에 #113(`feat/#59-workbook-rate-card-and-run-sync`)이 머지된 커밋. 바뀐 곳은 `project`, `run`, `estimate`, 마이그레이션 `V7`(`run_input` 변경, 단가표 가져오기 이력 테이블), 로컬 설정으로, 모두 루트(아직 안 나눈 코드)에 해당한다. 루트 서비스들은 그 서비스를 모듈로 뗄 때 `042d968`부터 한 번에 맞춘다.

`97d74fb` = 모놀리스 `dev`에 #93(`feat/#92-project-unbilled-summary`)이 머지된 커밋. 이 범위에서 바뀐 곳은 `common/ai`와 마이그레이션 `V7~V9`이며 인증·조직 대상이 아니다.

**곧 들어올 변경:** 모놀리스 `feat/#92-project-unbilled-summary`(아직 `dev` 머지 전)가 `BillingFacade`·`BillingFacadeTest`(`billing-service`에서 고친 파일)를 바꾸고, 프로젝트 목록(`ProjectListService`)이 `BillingFacade`를 부르게 한다. 머지되면 ① `billing-service`로 가져올 때 import 줄이 충돌하고 새 메서드가 쓰는 `agreementFacade`를 `externalGateway`로 바꿔야 하며, ② 프로젝트·문서 → 청구 호출은 MSA에서 계약(청구 API를 화면에서 조합 등)으로 바꿔야 한다.

## 반영하는 방법 (요약)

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
