# 모놀리스 반영 기록

> `weave-msa`는 모놀리스(`weave-backend`)를 커밋 이력째 복사해 만들었다. 모놀리스는 그 뒤로도 계속 개발되므로, 각 모듈을 작업할 때 복사 이후 모놀리스에 들어온 해당 패키지의 변경을 가져와 반영한다.
> 이 파일은 모듈별로 "모놀리스의 어느 커밋까지 반영했는지"를 기록한다. 반영할 때마다 코드 변경과 **같은 PR**에서 갱신한다.

## 기록

- 문서·기준선 휴지통·중복 업로드·문서 검토 보완: 모놀리스 dev에 병합되지 않은 로컬 브랜치(`local/review-running-reuse`, 15개 커밋)를 `project-service`에 선택 이식했다. 마이그레이션은 `V19`→`V12`(기준선 소프트 삭제), `V20`→`V13`(문서 이름이 최신 버전 파일 이름을 따름)으로 번호를 바꾸고 `public.` 스키마 접두를 뺐다. 기준선이 변경 합의·판단 검토의 근거로 쓰였는지는 모놀리스처럼 다른 모듈 테이블을 직접 조회하지 않고 `change-service`의 `POST /internal/v1/change-requests/baseline-evidence-usage`로 묻는다. 이 이식만으로 프로젝트 모듈 전체 동기화 기준을 올리지는 않는다.
- 단가표 직군 자동 생성: 모놀리스 PR #152의 `RateCardImportService` 및 관련 테스트를 `project-service`에 선택 이식했다. 이 이식만으로 프로젝트 모듈 전체 동기화 기준을 올리지는 않는다.

| 모듈 | 모놀리스 경로 | 마지막으로 반영한 모놀리스 커밋 | 반영한 날 | 상태 |
| --- | --- | --- | --- | --- |
| `billing-service` | `src/{main,test}/java/com/weave/billing` | `a748204` | 2026-12-02 | #42 범위 변경 없음 |
| `shared-lib` | `src/{main,test}/java/com/weave/global` (`global/storage`, `JwtCurrentMemberProvider`, `LocalCurrentMemberProvider` 제외) | `a748204` | 2026-12-02 | #42 범위 변경 없음 |
| `change-service/mail` | `src/{main,test}/java/com/weave/mail` | `a748204` | 2026-12-02 | #42 범위 변경 없음 |
| `change-service` | `changerequest`, `scope`, `estimate`, `agreement`, `run`, `common/ai` | `a748204` | 2026-12-02 | #42 반영: Agent 1 분석 원문 고정·제목 저장 연결 |
| `identity-service` | `src/{main,test}/java/com/weave/common` (`common/ai` 제외), `global/auth`의 현재 사용자 구현 | `a748204` | 2026-12-02 | #42 범위 변경 없음 |
| `project-service` | `project`, `global/storage` | `a748204` | 2026-12-02 | #42 범위 변경 없음 |

`042d968` = `042d968b54e772ab5e2ba672004342c4cca1317b` (복사 시점의 모놀리스 `dev`)
`2b19794` = 모놀리스 `dev`에 #113(`feat/#59-workbook-rate-card-and-run-sync`)이 머지된 커밋. 바뀐 곳은 `project`, `run`, `estimate`, 마이그레이션 `V7`(`run_input` 변경, 단가표 가져오기 이력 테이블), 로컬 설정으로, 모두 루트(아직 안 나눈 코드)에 해당한다. 변경 처리는 #3에서 해당 변경을 Gateway 계약에 맞춰 반영했다. 프로젝트·문서는 Java 코드와 엑셀 템플릿 이관이 남아 있어 기준을 유지한다. 공유 루트의 새 V7은 원본 그대로 추가했으며 기존 마이그레이션은 수정하지 않았다.

`d99d22f` = #111 회신 재분석 수정(`d7aa449`) 병합 커밋.
변경 처리의 ExternalMailIntakeFacade·테스트는 원본 그대로 반영했다.
같은 커밋의 mail/MailSyncService·테스트 정렬 변경은 사람 2 범위 밖이라 미반영이다.
변경 처리 반영 기준을 전체 메일 수집 흐름의 반영 기준으로 사용하지 않는다.
mail은 이후 #16에서 `988e57d`까지 반영(`change-service/mail` 행)했다.

`97d74fb` = 모놀리스 `dev`에 #93(`feat/#92-project-unbilled-summary`)이 머지된 커밋. 이 범위에서 바뀐 곳은 `common/ai`와 마이그레이션 `V7~V9`이며 인증·조직 대상이 아니다.

`988e57d`의 모놀리스 #92를 반영해 프로젝트 목록의 미청구 합산은 청구 내부 API를 호출한다. 청구 주소가 없을 때 프로젝트는 연결 전 구현으로 빈 목록을 반환하고, 주소를 설정한 뒤 호출이 실패하면 오류를 숨기지 않는다.
#92와 함께 프로젝트 목록 CSV 맨 앞 BOM 제거도 반영했다.

`988e57d`는 모놀리스 PR #118 머지 커밋이며, 이 범위에서는 #92와 #115를 반영했다.

## 반영하는 방법 (요약)

사람 2 담당 범위는 `python3 scripts/monolith-status.py change` 또는
`python3 scripts/monolith-status.py billing`로 기록 기준의 변경을 조회할 수 있다.
먼저 `git fetch monolith`를 실행한다. 도구는 코드를 적용하거나 반영 기준을 갱신하지 않는다.
변경 처리의 #3 진행 및 미반영 항목은 [작업 기록](issue-3-change-service.md)에 있다.

변경 처리 운영 코드·테스트·fixture는 모두 `change-service`에 있다. 상태: 2단계 — #59·#120(advisory lock)·#124·#127 change 영역 및 #21 요청 API 8개 구현, 기준 커밋: `2ad232d`.
모놀리스 쪽 경로(`src/{main,test}/java/com/weave/<패키지>`)의 변경을 `--directory=<모듈>`로 붙이면 된다.
단, 모놀리스에서 다른 파트 Facade를 직접 부르는 줄은 MSA의 창구 인터페이스 호출로 바꿔야 하고,
DB 통합 테스트는 서비스 앱 컨텍스트와 창구 인터페이스 mock으로 바꿔야 한다(#18 반영 예 참고).
마이그레이션은 패치하지 않고, 해당 서비스의 `db/<서비스>`에 새 버전 파일로 옮긴다.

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
