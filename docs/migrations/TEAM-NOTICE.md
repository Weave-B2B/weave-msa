# [필독] 스키마 관리가 Flyway로 바뀝니다

DB 테이블 생성·변경을 **Flyway 마이그레이션 파일**로 통일합니다.
`ddl-auto: update`(엔티티 보고 자동으로 테이블 만드는 옵션)는 **더 이상 쓰지 않습니다.**

## 반드시 알아야 할 것 (5가지)

### 1. 로컬 DB 한 번은 초기화하세요

새로 받은 뒤 `./gradlew bootRun`만 하면 됩니다. 기존 로컬 DB(테이블이 이미 있는 DB)는 baseline만 기록되고
V1이 실행되지 않아 **로컬 스키마와 엔티티가 어긋나면 기동이 실패**할 수 있습니다.

```bash
docker compose -f compose.local.yaml down -v   # 로컬 DB 데이터 삭제
docker compose -f compose.local.yaml up -d postgres
./gradlew bootRun
```

로컬에 꼭 살려야 할 데이터가 있으면 초기화하지 말고 저에게 알려주세요.

### 2. 앞으로 스키마 변경은 `db/manual`이 아니라 `db/migration`

```text
✅ src/main/resources/db/migration/V2__add_xxx_column.sql
❌ src/main/resources/db/manual/V2026xxxx__xxx.sql      (앱이 실행하지 않음)
❌ 엔티티만 고치고 DDL 생략                          (이제 테이블이 안 생깁니다)
```

- 번호는 **팀에서 이어 쓰는 일련번호**입니다. 새 `V<n>__...sql`을 추가하면 됩니다(V1이 이미 있습니다).
- 같은 번호를 두 사람이 동시에 만들면 충돌합니다. **PR 올리기 전에 `origin/dev`의 `db/migration`에서 마지막 번호를 확인**하세요.
- **이미 머지된 파일(V1 등)은 절대 수정하지 마세요.** 체크섬이 달라져 앱 기동이 실패합니다.
- 파일 하나를 추가할 때 테이블·제약·인덱스를 그 파일 안에 같이 넣어주세요.

### 3. 엔티티와 DDL이 어긋나면 앱이 안 뜹니다

`ddl-auto`가 `validate`라서, 엔티티에 필드를 추가하고 마이그레이션을 빠뜨리면
**기동 시점에 실패**합니다(로그에 `Schema-validation: missing column ...`).

- 엔티티 변경 → 같은 PR에 `V<n>__...sql` 포함
- PR 올리기 전 `./gradlew bootRun`으로 기동 확인

### 4. `db/manual`은 이력 보관용으로만 남깁니다

기존 `db/manual/*.sql`은 **지우지 않고 그대로 둡니다**(참고용). 다만 앱이 실행하지 않으므로
새 변경을 거기에 추가하면 반영되지 않습니다. V1에 이미 내용이 모두 반영되어 있습니다.

### 5. 기존 dev RDS는 배포 전 확인 필요

이미 테이블이 있는 DB라 baseline만 기록되고 V1은 건너뜁니다.
현재 스키마와 V1이 같은지 점검하는 읽기 전용 쿼리는
[docs/migrations/README.md](README.md)의 "기존 DB baseline 점검"에 있습니다. **인프라 담당과 확인 후 배포**합니다.

## 자주 하는 실수

| 증상 | 원인 / 해결 |
|---|---|
| 기동 시 `Validate failed: checksum mismatch` | 이미 적용된 마이그레이션 파일을 수정함 → 파일을 되돌리거나 `V<n+1>`로 새로 추가 |
| 기동 시 `Schema-validation: missing table/column` | 엔티티는 바꿨는데 마이그레이션 파일이 없음 → `V<n>__...sql` 추가 |
| 컬럼을 추가했는데 로컬 DB에 안 보임 | 로컬 DB를 초기화하지 않음 → `down -v` 후 재기동 |
| `db/manual`에 SQL을 넣었는데 반영 안 됨 | 앱이 실행하지 않음 → `db/migration/V<n>`으로 옮김 |
| 로컬 기동이 `Schema-validation`으로 실패 | 로컬 DB가 Flyway 이전 스키마 → `down -v` 후 재기동 |

## 관련 문서

- 상세 절차: [docs/migrations/README.md](README.md)
