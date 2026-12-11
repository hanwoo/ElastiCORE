# elasticore-chartdb

[English](README.md) · [상세 가이드](GUIDE.ko.md)

[ChartDB](https://github.com/chartdb/chartdb) 다이어그램(“Export > JSON”이 쓰고 “Import > JSON”이 읽는 JSON)과
ElastiCORE blueprint를 양방향으로 변환합니다.

```
ChartDB 다이어그램 JSON  --to-yaml-->  <blueprint>/<domain>/env.yml
                                       <blueprint>/<domain>/model/*.yml
ChartDB 다이어그램 JSON  <--to-json--  같은 blueprint
```

한쪽에만 있는 정보는 상대편에 넣지 않습니다. 위치·색·note·인덱스 종류는 YAML에, `@access`·`@search`·DTO·포트는
JSON에 들어가지 않고, 옆에 따로 저장하는 파일(사이드카)도 없습니다. 대신 상대편의 기존 파일을 `-Pbase`로 주면
그 파일과 비교해서 **추가·삭제·변경된 부분만** 그 파일에 적용하고 나머지는 그대로 둡니다.

## 사용법

```bash
# 다이어그램 -> 새 blueprint
./gradlew :elasticore-project:elasticore-chartdb:chartdbToYaml \
    -Pjson=shop.chartdb.json -Pblueprint=src/main/resources/blueprint \
    -Pdomain=shop -Ppackage=com.acme.shop [-Pexpose=20] [-Pforce=true]

# 다이어그램 -> 기존 blueprint: 고친 사실을 선언하는 줄만 바꿈
./gradlew :elasticore-project:elasticore-chartdb:chartdbToYaml \
    -Pjson=shop.chartdb.json -Pbase=src/main/resources/blueprint [-Parchitecture=hexagonal] [-PdryRun=true]

# blueprint -> 새 다이어그램
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=src/main/resources/blueprint -Pjson=shop.chartdb.json [-Pname=Shop] \
    [-Pdatabase=postgresql|h2|oracle|sqlserver] [-Parchitecture=hexagonal] [-Poutput=v2] \
    [-Pcomments=true|all] [-Pdefaults=true] [-PoracleVersion=23]

# blueprint -> 기존 다이어그램: blueprint에서 바뀐 테이블·컬럼·인덱스·관계만 바꿈
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=src/main/resources/blueprint -Pbase        # -Pjson 생략: docs/<도메인>.chartdb.json

# chartdbSync -Pjson=... -Pblueprint=... 는 chartdbToYaml -Pbase 와 같습니다

# 왕복 변환 후 달라진 것을 보고
./gradlew :elasticore-project:elasticore-chartdb:chartdbVerify -Pjson=shop.chartdb.json [-Pwork=build/chartdb-verify]
```

상대 경로는 저장소 루트 기준입니다. 같은 명령을
`io.elasticore.chartdb.ChartDbConverter to-yaml|to-json|verify --key=value ...`로도 실행할 수 있습니다.

## 무엇이 어디로 가는가

모델은 DSL로 갑니다. 그림(배치)과 DSL에 표현 수단이 없는 DB 정보는 다이어그램 JSON에만 남습니다.

| ChartDB | Blueprint DSL |
|---|---|
| 테이블, 스키마 | `entity @table(name) @schema(name)`, 스키마마다 `model/<schema>.yml` |
| 뷰, materialized view | `entity @immutable` (materialized 여부는 JSON에만) |
| 컬럼 타입, 길이, 정밀도 | DSL 타입, `string(40)`, `decimal(12.2)` |
| DSL에 없는 타입(`jsonb`, `inet`, 배열 등) | 가장 가까운 DSL 타입 + `@columnDef('...')` |
| NOT NULL / PK / 자동 증가 / UNIQUE | `!` / `@id` / `@sequence` / `@unique` |
| 기본값 | `@default(...)` (손으로 쓴 blueprint → 다이어그램에서는 `-Pdefaults=true`일 때만) |
| 컬럼·테이블 주석 | `-- 주석` (손으로 쓴 blueprint → 다이어그램에서는 `-Pcomments=true`/`all`일 때만) |
| 외래 키(N:1, 1:1) | 엔티티 참조, `@OneToOne` |
| 복합 키에 속한 외래 키 | `@id @fk(Entity.field)` |
| N:M | `List<Entity> @ManyToMany` |
| 인덱스 | `@Index(name=..., columnList=..., unique=...)` |
| check 제약 | 범위이면 `@min`/`@max`. 제약 자체는 DSL에 단어가 없어 JSON에만 |
| enum 커스텀 타입 | `model/enum.yml`의 `enum @db(code) @json(code)` |
| composite 커스텀 타입 | `entity @embeddable`, 사용처는 `@Embedded` |

JSON에만 있는 것: 테이블 위치·크기·색·순서·소속 area, area, note, 뷰 dependency, id, 인덱스 타입(btree, gin 등)과
주석, collation, check 제약, 관계 이름, 그리고 DSL 표기로는 그대로 담을 수 없는 값(예: 고쳐 써야 했던 주석의 원문).
to-yaml이 콘솔에 종류별로 알려 줍니다(`not carried into the blueprint`).

`-Pbase` 없는 to-json은 테이블을 열 단위로 자동 배치하고 도메인(바운디드 컨텍스트)이나 스키마마다 area를
만듭니다. `-Pbase`를 주면 그 파일의 배치, id, blueprint가 담지 않는 정보가 그대로 남습니다.

**무엇을 바뀐 것으로 보나.** 두 쪽이 같은 사실을 다르게 적는 경우가 있습니다(ChartDB의
`timestamp_with_time_zone`과 blueprint의 `timestamptz`, N:M 관계와 조인 테이블, `serial`과 `int` + 자동 증가).
그래서 `-Pbase`로 준 파일을 blueprint로 썼다가 다시 읽은 모양도 같이 만들고, 지금 blueprint가
그 모양과 다르게 말하는 요소만 바뀐 것으로 봅니다. blueprint가 아예 담지 못하는 요소는 그 파일의 것으로 남습니다.
to-yaml `-Pbase`도 같아서, ChartDB 표기만 다르거나 blueprint가 담지 않는 정보만 다르면 바뀌는 줄이 없습니다.

## 기존 blueprint와의 왕복

- **blueprint → 다이어그램**은 blueprint만 읽어 생성기의 DDL과 같은 테이블을 그립니다. enum은 코드 길이의
  `varchar`, `@Embedded`는 펼친 컬럼이고, 조인·감사·outbox 테이블도 그립니다. `-Parchitecture`
  (`layered`/`ddd`/`hexagonal`, 코틀린은 `layered/kotlin`)는 프로젝트 `build.gradle`의 값을 줍니다.
  `SchemaSqlTest`가 petstore·template·template-ddd·template-kt의 `db/schema-postgresql.sql`과
  테이블·컬럼(순서 포함)·키·FK·인덱스가 일치하는지 검사합니다.
- **DB별 다이어그램**: `-Pdatabase`(기본 `postgresql`, 그 밖에 `h2`, `oracle`, `sqlserver`)를 주면 프로젝트 DDL
  (`elasticore-env-guide.md` 9-1절의 `db/schema-{db}.sql`)과 같은 표기로 그려서, ChartDB의 Export SQL이 그 DDL과 같은
  테이블을 선언합니다. 타입은 생성기의 `Database.type()`으로 정합니다. DDL처럼 주석과 `DEFAULT`는 기본으로 없고
  `-Pcomments`, `-Pdefaults`로 켭니다. 네 샘플 x 네 DB 모두 `SchemaSqlTest`와 `tools/chartdb-check-samples.sh`로
  확인했습니다. ChartDB의 SQL에는 시퀀스가 없고, Oracle·H2에서는 이름의 따옴표를 지워야 실행할 수 있습니다
  ([GUIDE.ko.md](GUIDE.ko.md) 5.1.1절).
- **다이어그램 → 기존 blueprint**는 `chartdbToYaml -Pbase`(또는 `chartdbSync`)가 고친 사실을 선언하는 줄만
  바꿉니다. 아무것도 고치지 않았거나 그림만 바뀌었으면 파일을 쓰지 않습니다. 한 줄로 되돌릴 수 없는 변경
  (임베디드·상속 컬럼, 생성기가 만드는 테이블, 테이블 삭제 등)은 적용하지 않고 `NOT APPLIED`로 알립니다.
  자세한 표는 [GUIDE.ko.md](GUIDE.ko.md) 4.5절.

## 검증한 것

- `samples/shop/shop_chartdb.json`(온라인 쇼핑몰: 회원, 상품, 재고, 주문, 배송, 현황. 테이블 28, 관계 34,
  커스텀 타입 12, area 6, note 2, 뷰 dependency 4)이 blueprint로 갔다가 자기 자신에(`-Pbase`) 되돌리면 바이트
  단위로 같게 돌아옵니다. 이 파일은 `samples/shop/build_shop_erd.py`가 생성합니다. blueprint에서 컬럼 하나와
  테이블 하나를 추가하면 JSON에서도 그것만 바뀝니다.
- petstore·template·template-ddd·template-kt의 blueprint로 만든 다이어그램이 `postgresql`, `h2`, `oracle`,
  `sqlserver` 각각에서(16개 조합) ChartDB 자체 import를 통과하고, ChartDB가 다시 내보낸 JSON이 blueprint를 바꾸지
  않으며, ChartDB의 SQL export가 `db/schema-{db}.sql`과 테이블·컬럼·키·FK·인덱스에서 일치합니다
  (ChartDB 1.21.0, `tools/chartdb-check-samples.sh`).
- ChartDB에 들어 있는 템플릿 다이어그램 50개가 차이 없이 왕복되고, 각 JSON을 그 JSON으로 만든 blueprint에
  `chartdbToYaml -Pbase`로 다시 반영해도 바뀌는 줄이 없습니다
  (`./gradlew :elasticore-project:elasticore-chartdb:test -Dchartdb.extra=<json 폴더>`. 폴더는
  `tools/templates.test.ts`로 만듭니다 - GUIDE 6절).
- 쇼핑몰 다이어그램에서 만든 blueprint를 `elcore3`이 받아들이고, 생성된 코드가 컴파일됩니다
  (Spring Boot 4에서 hexagonal·ddd, Spring Boot 3에서 layered). 이 항목은 2026-11에 확인한 것이고, 그 뒤
  upstream main을 합치고 변환기를 고친 다음에는 다시 돌리지 않았습니다.

## ChartDB 자체 코드로 검증

```bash
bash elasticore-project/elasticore-chartdb/tools/chartdb-check.sh elasticore-project/elasticore-sample-petstore hexagonal
```

ChartDB를 clone해서(처음 한 번) 만든 JSON을 ChartDB의 import 코드로 읽고, ChartDB가 다시 내보낸 JSON이
blueprint를 바꾸지 않는지, ChartDB의 SQL export가 프로젝트의 `db/schema-{db}.sql`(세 번째 인자로 DB, 기본 `postgresql`)과 테이블·컬럼·키·FK·
인덱스에서 일치하는지 확인합니다. git, Node.js, Python 3이 필요합니다. 자세한 내용은 [GUIDE.ko.md](GUIDE.ko.md) 6.1절.

## 한계

- 이름을 바꾼 것은 먼저 찾습니다. 이름이 비슷하고 컬럼이 대부분 같은 테이블, 타입이 같고 이름이 비슷하거나 같은
  자리에 있는 컬럼은 삭제 + 추가가 아니라 이름 변경입니다. JSON에서는 id·위치·관계를 유지한 채 이름만 바뀌고,
  YAML에서는 엔티티·필드 이름이 바뀝니다(다른 곳에서 그 이름을 쓰면 이름은 두고 `@table`·`@Column(name=...)`).
  점수가 같은 후보가 둘이면 추측하지 않습니다.
- JSON 파일은 `-Pjson`을 생략하면 프로젝트의 `docs/<도메인>.chartdb.json`이고, blueprint와 함께 커밋합니다.
- 요소는 id가 아니라 이름으로, 대소문자까지 적힌 그대로 맞춥니다. ChartDB가 import할 때마다 id를 새로 부여하기 때문입니다. `-Pbase`를
  주면 그 파일의 id가 유지되고, 주지 않으면 새로 매깁니다.
- 뷰의 SQL은 ChartDB 다이어그램 형식에 없어서 변환 대상이 아닙니다.
- PK가 없는 뷰는 DSL에서 컬럼 하나에 `@id`가 붙습니다(JPA 요구 사항). 다이어그램에서는 원래대로 유지됩니다.
