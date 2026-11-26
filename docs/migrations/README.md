# DB 스키마 변경 (Flyway)

> **모놀리스 시절 기록이다.** 아래의 `src/main/resources/db/migration`은 모놀리스(weave-backend)와 지금은 없어진 MSA 루트 앱의 `public` 스키마 기준이다. MSA에서는 서비스마다 자기 스키마와 `<서비스>/src/main/resources/db/<서비스>/V<번호>__<설명>.sql`을 쓴다(identity·project·billing·change). "적용된 파일은 고치지 않고 새 버전을 추가한다"는 원칙은 그대로다.

테이블 스키마는 **Flyway 마이그레이션 파일이 유일한 정본**이다. Hibernate는 `ddl-auto: validate`로
엔티티와 실제 스키마가 맞는지만 검사하며 테이블을 만들지 않는다 (local 프로필 포함).

## 파일 위치

- 마이그레이션: `src/main/resources/db/migration/V<번호>__<설명>.sql`
  - 앱이 기동할 때 자동 실행된다. 이미 적용된 파일은 **수정하지 않는다** (체크섬이 달라져 기동이 실패한다).
- `db/manual/*.sql`: Flyway 도입 전에 운영/개발 DB에 수동으로 실행하던 변경 이력. **참고용이며 앱이 실행하지 않는다.**
  V1 baseline에 내용이 반영되어 있다.

## V0 / V1 baseline

- `V0__noop.sql`: **빈 베이스라인**. DDL이 없고 `baseline-version: 0`과 함께 쓴다.
- `V1__baseline_schema.sql`: Flyway 도입 시점의 스키마 전체(테이블 53개). 기존 `db/manual` 변경과
  엔티티 기준 스키마 생성 결과가 모두 반영되어 있다.

V1은 **빈 DB와 이미 테이블이 있는 DB 모두에서 실행된다**. 그래서 모든 DDL이 "없으면 만들기" 형태다
(`CREATE TABLE/INDEX IF NOT EXISTS`, 제약은 `pg_constraint` 확인 후 `ADD CONSTRAINT`).
이미 있는 테이블이면 그 문장은 건너뛰므로 기존 데이터는 바뀌지 않고, 빠진 객체만 추가된다.

새 스키마 변경은 V1을 고치지 말고 `V2__`, `V3__` … 파일을 새로 추가한다.
(V1은 이미 테이블이 있는 DB에서도 실행되므로, 원본 스키마와 같게 유지해야 한다.
변경 방법: `pg_dump --schema-only --no-owner --no-privileges -n public -T public.flyway_schema_history`로
다시 뽑아 위 형태로 바꾸고, 빈 DB에 적용한 결과가 기존 스키마와 같은지 diff로 확인한다.)

## DB 상태별 동작

| DB 상태 | Flyway 동작 |
|---|---|
| 빈 DB (새 로컬 볼륨, 새 RDS) | baseline 없이 V0 → V1 실행 (V0는 아무 것도 하지 않음) |
| 이미 테이블이 있는 DB (기존 로컬 볼륨, 기존 dev RDS) | V0를 baseline으로 기록하고 V1 실행 (기존 객체는 건너뛰고, 빠진 객체만 생성) |
| 이미 Flyway로 초기화된 DB (`flyway_schema_history` 있음) | baseline 없이 기록된 버전 다음부터 실행 |

> `baseline-on-migrate: true` + `baseline-version: 0` 조합이다. baseline 대상이 빈 V0이므로
> baseline이 기록되어도 V1은 **건너뛰지 않고 실행**된다. 이전에 `baseline-version: 1`을 쓰던 방식은
> 테이블이 있는 DB에서 V1을 통째로 건너뛰어, V1에만 있는 객체가 빠진 채로 기동될 수 있었다.
> `validate-on-migrate: true`이므로 V1 이후 스키마가 엔티티와 안 맞으면 기동이 실패한다.
>
> **V1은 기존 테이블의 컬럼 타입을 바꾸지 않는다.** 이미 있는 테이블이면 `CREATE TABLE IF NOT EXISTS`를
> 건너뛰므로, 예전에 `ddl-auto=update`가 만든 `char(64)`(bpchar) 같은 타입은 그대로 남는다.
> 컬럼 타입 차이는 새 마이그레이션(`V4__hash_columns_varchar64.sql` 등)에서 `ALTER COLUMN`으로 맞춘다.
>
> 반대로 **이미 테이블이 있는 DB에 V1이 새로 실행된 뒤**에는 V2 이후가 정상 동작한다. V2 이후 파일은
> `CREATE TABLE`/`ADD COLUMN`을 IF NOT EXISTS 없이 쓰므로 V1보다 먼저 수동으로 적용하지 않는다.
> 예전에 `db/manual`로 V2 내용을 먼저 적용한 DB는 `flyway_schema_history`가 없으면 V2가 `already exists`로 실패하므로,
> 그런 DB는 배포 전에 3절 점검(`2026-11-18-hash-columns-audit.sql`)으로 확인하고 인프라 담당과 상의한다.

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
| 기존 로컬 볼륨 | 앱을 실행하면 baseline(V0)이 기록되고 V1이 실행된다. 로컬 데이터가 필요 없으면 `docker compose -f compose.local.yaml down -v` 후 재기동해 빈 DB로 V1부터 새로 만드는 편이 단순하다 |
| 기존 dev RDS | ① 아래 3절 점검 스크립트(`2026-11-17-rds-baseline-audit.sql`)를 실행해 `V1`과 차이를 확인한다. ② 앱을 배포하면 Flyway가 V0 baseline을 기록하고 V1을 실행한다(기존 테이블은 건너뜀). ③ 배포 후 앱 기동 로그와 `flyway_schema_history`를 확인한다 |

### 3. 기존 DB baseline 점검 (읽기 전용)

`V1`과 실제 스키마가 다르면 `V2`부터의 변경이 적용되기 전에 앱이 `validate`에서 실패한다.
**DB에 아무것도 쓰지 않는** 아래 쿼리(전체 판본: [`2026-11-17-rds-baseline-audit.sql`](2026-11-17-rds-baseline-audit.sql))로 확인한다.

```sql
-- 1) 테이블 개수 (V1 기준 53, flyway_schema_history 제외)
select count(*) from information_schema.tables
where table_schema = 'public' and table_type = 'BASE TABLE'
  and table_name <> 'flyway_schema_history';

-- 2) 테이블별 컬럼 (V1 파일의 CREATE TABLE 결과와 비교)
select table_name || '.' || column_name || ':' || data_type
from information_schema.columns
where table_schema = 'public'
order by 1;

-- 3) 테이블 소유자 (전부 weave_app 이어야 한다)
select tableowner, count(*) from pg_tables
where schemaname = 'public' group by tableowner;
```

`flyway_schema_history` 테이블이 **있으면 이미 Flyway가 초기화된 DB**이므로 손대지 않는다.

점검 결과가 V1과 다를 때:

- **컬럼/테이블이 더 있음(V1에 없음)** → 그 변경을 `V2` 등 새 마이그레이션 파일로 옮긴다
  (기존 RDS에는 이미 있으므로 `V2`는 `ADD COLUMN IF NOT EXISTS` / `CREATE TABLE IF NOT EXISTS` 형태로 작성).
- **컬럼/테이블이 빠짐(DB에 없음)** → V1이 그 객체를 만들어 준다(테이블이면 컬럼까지, 컬럼이면 해당 컬럼만).
  컬럼 타입/제약까지 빠졌다면 V1이 컬럼을 추가하되 제약은 추가하지 않으므로, `V2`에서 보완한다.
- **타입·길이·NOT NULL 이 다름** → Hibernate `validate`가 실패할 수 있으니 새 마이그레이션(`V4` 등)에서 `ALTER COLUMN`으로 맞춘다.
  V1은 `CREATE TABLE IF NOT EXISTS`라 기존 테이블의 컬럼 타입을 바꾸지 않는다(빠진 컬럼만 추가된다).
  2026-11-18 실제 사례: dev RDS의 `ai_analysis.input_hash`가 `char(64)`(bpchar)로 남아 기동 시
  `Schema-validation ... found [bpchar (Types#CHAR)], but expecting [varchar(64) (Types#VARCHAR)]`로 실패 → `V4`에서 해시 7개 컬럼을 `varchar(64)`로 수정.
  타입 점검: [`2026-11-18-hash-columns-audit.sql`](2026-11-18-hash-columns-audit.sql) (해시 7개 타입, 64자 초과 값, 전체 컬럼 타입 덤프).
- `baseline-version: 0`과 V0는 그대로 두고, V1 파일도 함부로 고치지 않는다(빈 DB 생성 기준).

### 4. 기존 dev RDS 적용 절차 (DB 유지)

2026-11-17 점검 결과: public 테이블 53개, 소유자 전부 `weave_app`, `flyway_schema_history` 없음.
`weave_app`에 스키마 USAGE/CREATE 권한이 있고, 이 상태는 `V1__baseline_schema.sql`(53개 테이블)과 같다.
따라서 기존 데이터를 그대로 두고 아래 순서로 적용한다.

1. **스냅샷**: 적용 직전 RDS 자동 백업 또는 수동 스냅샷을 1회 만든다(되돌릴 지점).
2. **점검**: 3절 쿼리와 `2026-11-18-hash-columns-audit.sql` 실행 결과를 보관한다(테이블 53 / 컬럼 일치 / 소유자 `weave_app` / 해시 7개 타입, 64자 초과 0건).
3. **배포**: 백엔드를 새 버전으로 배포한다. 기동 시 Flyway가 `flyway_schema_history`를 만들고
   V0 baseline을 기록한 뒤 V1을 실행한다(이미 있는 객체는 `already exists, skipping` 로그와 함께 건너뜀).
4. **확인**:

   ```sql
   select installed_rank, version, description, type, success, installed_on
   from flyway_schema_history order by installed_rank;
   ```

   기대값: rank 1 = baseline(`type=BASELINE`, `version=0`), rank 2 = `version=1` SQL `success=true`.
5. **앱 확인**: 기동 로그에 `Schema-validation`/`Validate failed` 오류가 없는지, 헬스 체크·주요 API가 정상인지 확인한다.
6. **실패 시**: 설정만 되돌리거나(`SPRING_FLYWAY_ENABLED=false`) 직전 이미지로 롤백한다. DDL은 Flyway가
   트랜잭션으로 묶지만 실패한 파일은 `flyway_schema_history`에 `success=false`로 남으므로,
   원인을 고친 새 `V<n+1>` 파일로 진행하는 것을 원칙으로 한다(실패 행은 `flyway repair`).

로컬에서 미리 검증하려면 같은 RDS 스냅샷을 복원한 임시 DB에 `DB_URL`을 바꿔 기동해 본다.

## 주의

- `baseline-version: 0` + 빈 `V0__noop.sql`은 "V1 = 현재 스키마 전체(재실행 가능)"라는 전제다.
  이 전제를 바꾸려면 `baseline-version`, V0, V1 파일 구성을 함께 팀에서 결정해야 한다 (개별 파트에서 임의로 바꾸지 않는다).
- V1에 DDL을 추가할 때는 반드시 "없으면 만들기" 형태로 쓴다. 이미 테이블이 있는 DB에서도 실행되기 때문이다.
- 운영/개발 DB에 직접 DDL을 실행하지 않는다. 변경은 반드시 마이그레이션 파일로만 한다.
- `db/manual` 파일을 다시 실행하지 않는다.
- **스키마(`public`) 자체를 만지지 않는다.** `CREATE SCHEMA`·`ALTER SCHEMA`·`COMMENT ON SCHEMA`·
  `CREATE EXTENSION`·`GRANT`·`OWNER TO`는 넣지 않는다. 앱 계정(`weave_app`)은 DB `CREATE` 권한과
  스키마 소유권이 없다.
  - `CREATE SCHEMA IF NOT EXISTS public`는 아무 것도 하지 않아 보여도 **권한 검사를 먼저** 하므로
    `42501 permission denied for database`로 기동이 실패한다 (`V1` 26줄에서 실제 발생).
  - `COMMENT ON SCHEMA public`은 스키마 소유자만 실행할 수 있어 `must be owner of schema public`이 된다.
  - `pg_dump --schema-only`로 뽑으면 이 두 문이 딸려 오므로, 마이그레이션에 옮길 때 지운다.
    DDL은 모두 `public.`을 명시하므로 스키마 생성 없이도 동작한다.
- **엔티티에 `columnDefinition = "char(64)"`를 쓰지 않는다.** PostgreSQL의 `char` 컬럼은 JDBC가
  `bpchar (Types#CHAR)`로 보고하는데, Hibernate 6.6은 이 정의를 `Types#VARCHAR`로 기대하므로
  **DB 타입을 `char`·`varchar` 어느 쪽으로 맞춰도 validate가 통과하지 않는다.**
  - 실제 오류: `Schema-validation: wrong column type encountered in column [input_hash] in table [ai_analysis];
    found [bpchar (Types#CHAR)], but expecting [char(64) (Types#VARCHAR)]`
  - DB와 엔티티를 둘 다 `char(64)`로 일치시켜도 같은 오류가 난다(실측).
  - 해시·다이제스트 컬럼은 `@Column(name = "...", length = 64)`처럼 **길이만** 지정하고,
    DB는 `varchar(64)`를 쓴다. 이것이 V1 baseline의 정의이기도 하다.
  - 그러므로 이런 오류가 나도 **DB를 `char(64)`로 바꾸는 마이그레이션을 추가하지 않는다.**
    엔티티에서 `columnDefinition`을 제거하는 것이 수정이다.
  - 단, 이미 `char(64)`로 만들어진 기존 DB는 엔티티만 고쳐서는 통과하지 못한다. 그 DB에서는
    `ALTER TABLE ... ALTER COLUMN ... TYPE varchar(64)` 마이그레이션이 필요하다 (`V4__hash_columns_varchar64.sql`).
    엔티티를 `char`로 되돌리는 것은 답이 아니다(위 실측).

## 이력

- V5 (2026-11-20): PR #105가 `db/manual`에만 둔 계산 스냅샷 테이블(`estimate_calculation_snapshot`), `proposal_version.calculation_snapshot_hash`, 영향 산정 엑셀 허용값을 Flyway로 옮겼다. 수동 DDL을 이미 적용한 DB에서도 다시 실행해도 결과가 같다. 빈 DB와 수동 DDL·옛 값 목록 CHECK가 있는 DB 두 경우를 검증했다.
