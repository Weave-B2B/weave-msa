# DB 스키마 변경 (Flyway)

테이블 스키마는 **Flyway 마이그레이션 파일이 유일한 정본**이다. Hibernate는 `ddl-auto: validate`로
엔티티와 실제 스키마가 맞는지만 검사하며 테이블을 만들지 않는다 (local 프로필 포함).

## 파일 위치

- 마이그레이션: `src/main/resources/db/migration/V<번호>__<설명>.sql`
  - 앱이 기동할 때 자동 실행된다. 이미 적용된 파일은 **수정하지 않는다** (체크섬이 달라져 기동이 실패한다).
- `db/manual/*.sql`: Flyway 도입 전에 운영/개발 DB에 수동으로 실행하던 변경 이력. **참고용이며 앱이 실행하지 않는다.**
  V1 baseline에 내용이 반영되어 있다.

## V1 baseline

`V1__baseline_schema.sql`은 Flyway 도입 시점의 스키마 전체(테이블 53개)를 담은 파일이다.
기존 `db/manual` 변경과 엔티티 기준 스키마 생성 결과가 모두 반영되어 있다.

새 스키마 변경은 V1을 고치지 말고 `V2__`, `V3__` … 파일을 새로 추가한다.
로컬 DB 볼륨이 남아 있는 상태에서 기존 테이블이 있으면 `baseline-on-migrate: true` 때문에
V1은 실행되지 않고 baseline만 기록된다. 아래 "기존 DB" 절차를 따른다.

## DB 상태별 동작

| DB 상태 | Flyway 동작 |
|---|---|
| 빈 DB (새 로컬 볼륨, 새 RDS) | V1부터 전부 실행 |
| 이미 테이블이 있는 DB (기존 로컬 볼륨, 기존 dev RDS) | baseline(version 1)만 기록하고 V1은 건너뜀 |

## 절차

### 1. 로컬에서 스키마 변경하기

1. `V<다음 번호>__<설명>.sql`을 `db/migration`에 추가한다.
2. 로컬 DB를 띄우고 앱을 실행하면 자동 적용된다.

   ```bash
   docker compose -f compose.local.yaml up -d postgres
   ./gradlew bootRun   # SPRING_PROFILES_ACTIVE=local + application-secret.yml 필요
   ```

3. 적용 확인:

   ```sql
   select version, description, success, installed_on from flyway_schema_history order by installed_rank;
   ```

### 2. 기존 DB(이미 테이블이 있는 DB)에 적용하기

| DB | 절차 |
|---|---|
| 기존 로컬 볼륨 | 앱을 실행하면 baseline 1이 기록되고 이후 `V2`부터 실행된다. 로컬 데이터가 필요 없으면 `docker compose -f compose.local.yaml down -v` 후 재기동해 V1부터 새로 만드는 편이 단순하다 |
| 기존 dev RDS | ① 아래 "기존 DB baseline 점검"을 먼저 실행해 `V1`과 차이가 없는지 확인한다. ② 앱을 배포하면 Flyway가 그 자리에서 baseline을 기록하고 `V2`부터 적용한다 |

### 3. 기존 DB baseline 점검 (읽기 전용)

`V1`과 실제 스키마가 다르면 `V2`부터의 변경이 적용되기 전에 앱이 `validate`에서 실패한다.
**DB에 아무것도 쓰지 않는** 아래 쿼리로 확인한다.

```sql
-- 1) 테이블 개수 (V1 기준 53, flyway_schema_history 제외)
select count(*) from information_schema.tables
where table_schema = 'public' and table_type = 'BASE TABLE'
  and table_name <> 'flyway_schema_history';

-- 2) 테이블별 컬럼 (V1 파일의 CREATE TABLE 결과와 비교)
select table_name || '.' || column_name
from information_schema.columns
where table_schema = 'public'
order by 1;
```

`flyway_schema_history` 테이블이 **있으면 이미 Flyway가 초기화된 DB**이므로 손대지 않는다.

## 주의

- `baseline-version: 1`은 "V1 = 현재 스키마 전체"라는 전제다. 이 전제를 바꾸려면
  `baseline-version`과 V1 파일 구성을 함께 팀에서 결정해야 한다 (개별 파트에서 임의로 바꾸지 않는다).
- 운영/개발 DB에 직접 DDL을 실행하지 않는다. 변경은 반드시 마이그레이션 파일로만 한다.
- `db/manual` 파일을 다시 실행하지 않는다.
