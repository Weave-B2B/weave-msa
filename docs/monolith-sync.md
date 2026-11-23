# 모놀리스 반영 기록

> `weave-msa`는 모놀리스(`weave-backend`)를 커밋 이력째 복사해 만들었다. 모놀리스는 그 뒤로도 계속 개발되므로, 각 모듈을 작업할 때 복사 이후 모놀리스에 들어온 해당 패키지의 변경을 가져와 반영한다.
> 이 파일은 모듈별로 "모놀리스의 어느 커밋까지 반영했는지"를 기록한다. 반영할 때마다 코드 변경과 **같은 PR**에서 갱신한다.

## 기록

| 모듈 | 모놀리스 경로 | 마지막으로 반영한 모놀리스 커밋 | 반영한 날 | 상태 |
| --- | --- | --- | --- | --- |
| `billing-service` | `src/{main,test}/java/com/weave/billing` | `042d968` | 2026-11-23 | 모듈 분리됨, 다른 서비스 연결 전 |
| `shared-lib` | `src/{main,test}/java/com/weave/global` (`global/storage`, `JwtCurrentMemberProvider`, `LocalCurrentMemberProvider` 제외) | `042d968` | 2026-11-23 | 모듈 분리됨 |
| (루트) 변경 처리 | `changerequest`, `scope`, `estimate`, `agreement`, `run`, `common/ai` | `042d968` | 2026-11-23 | 작업 전 (루트 `src/`에 그대로) |
| (루트) 프로젝트·문서 | `project`, `global/storage` | `042d968` | 2026-11-23 | 작업 전 (루트 `src/`에 그대로) |
| (루트) 인증·조직 | `common` (`common/ai` 제외), `global/auth`의 `JwtCurrentMemberProvider`·`LocalCurrentMemberProvider` | `042d968` | 2026-11-23 | 작업 전 (루트 `src/`에 그대로) |

`042d968` = `042d968b54e772ab5e2ba672004342c4cca1317b` (복사 시점의 모놀리스 `dev`). 2026-11-23 기준 그 뒤로 모놀리스에 들어온 커밋은 없다.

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
