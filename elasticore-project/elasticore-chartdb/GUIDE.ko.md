# ChartDB JSON ↔ ElastiCORE YAML 변환 가이드

ChartDB 다이어그램 JSON과 ElastiCORE blueprint(YAML)를 서로 변환하고, JSON을 ChartDB에서 ERD로 여는
방법을 순서대로 정리한 문서입니다. 요약과 매핑 표만 필요하면 [README.ko.md](README.ko.md)를 보세요.

- [1. 전체 흐름](#1-전체-흐름)
- [2. 준비](#2-준비)
- [3. JSON을 ERD로 보기 (ChartDB)](#3-json을-erd로-보기-chartdb)
- [4. JSON → YAML](#4-json--yaml)
- [5. YAML → JSON](#5-yaml--json)
- [6. 왕복 검증](#6-왕복-검증)
- [7. 일상 작업 순서](#7-일상-작업-순서)
- [8. 변환 규칙](#8-변환-규칙)
- [9. 한쪽에만 있는 정보](#9-한쪽에만-있는-정보) — 바뀐 것 가려내기, 이름 변경, 대소문자, 이전 버전(chartdb.yml)
- [10. 콘솔 메시지 읽는 법](#10-콘솔-메시지-읽는-법)
- [11. 문제 해결](#11-문제-해결)

## 1. 전체 흐름

```
        ChartDB (브라우저)
   Export Diagram │ ▲ Import / Restore Diagram
                  ▼ │
      docs/shop.chartdb.json       ← 저장소에 커밋 (-Pjson 기본 위치)
     chartdbToYaml │ ▲ chartdbToJson
     [-Pbase=기존 blueprint] │ │ [-Pbase=기존 JSON]
                   ▼ │
   blueprint/
   └─ shop/
      ├─ env.yml               ← 도메인 설정
      └─ model/*.yml           ← 엔티티, enum (스키마마다 파일 하나)
                   │
                   ▼ ./gradlew elcore3
        Spring Boot 코드 (엔티티, 서비스, REST …)
```

- **모델**(테이블, 컬럼, 키, 관계, 인덱스)은 `model/*.yml`의 DSL로 갑니다.
- **ChartDB에만 있는 정보**(위치, 색, area, note, 인덱스 종류, collation, check 제약, 관계 이름 등)는 YAML에
  넣지 않습니다. blueprint 옆에 따로 저장하는 파일(사이드카)도 없습니다.
- **YAML에만 있는 정보**(`@access`, `@search`, `states`, DTO, 포트, 주석 문구 등)는 JSON에 넣지 않습니다.
- 대신 변환할 때 **상대편 기존 파일을 `-Pbase`로 주면**, 기존 파일과 비교해서 **추가·삭제·변경된 부분만**
  그 파일에 적용합니다. 나머지는 기존 파일 그대로라서 서로의 정보에 영향을 주지 않습니다.

| 방향 | `-Pbase` 없이 | `-Pbase`를 주면 |
|---|---|---|
| JSON → YAML (`chartdbToYaml`) | 새 blueprint를 씀 | 기존 blueprint에서 바뀐 사실을 선언하는 **줄만** 고침(4.5절) |
| YAML → JSON (`chartdbToJson`) | 새 다이어그램을 그림(자동 배치) | 기존 JSON에서 바뀐 테이블·컬럼·인덱스·관계만 고침(5.2절) |

- 두 파일의 요소는 **이름**으로 맞춥니다. 이름은 적힌 그대로, 대소문자까지 비교합니다(`User` ≠ `user`).
- 테이블·컬럼 **이름을 바꾼 것**은 삭제 + 추가가 아니라 이름 변경으로 찾아서 반영합니다(9.2절). JSON에서는 id·위치·
  색이, YAML에서는 어노테이션·주석이 그대로 남습니다.
- 다이어그램 JSON은 프로젝트의 `docs/<도메인>.chartdb.json`에 두고 blueprint와 함께 커밋합니다. `-Pjson`을
  생략하면 이 경로를 씁니다(5.2절).

## 2. 준비

| 항목 | 내용 |
|---|---|
| JDK | 17 이상 (저장소 빌드 요구 사항. 이 모듈 자체는 Java 8 문법) |
| Gradle | 저장소의 wrapper(8.8) |
| 실행 위치 | 저장소 루트 `ElastiCORE/`. 상대 경로는 모두 루트 기준 |

아래 예시는 `./gradlew`로 적었습니다. Windows `cmd`에서는 `gradlew.bat`을 씁니다.

> 로컬 작업본에서 `gradle/wrapper/gradle-wrapper.properties`가 9.7.1로 바뀌어 있다면
> `git checkout gradle/wrapper/gradle-wrapper.properties`로 8.8로 되돌린 뒤 실행하세요.
> 이 모듈은 Gradle 8.8에서만 확인했습니다.

태스크 이름이 길어서 아래에서는 `:elasticore-project:elasticore-chartdb:`를 `:…chartdb:`로 줄여 쓰지 않고
전체를 적습니다. 그대로 복사해서 쓰면 됩니다.

## 3. JSON을 ERD로 보기 (ChartDB)

### 3.1 ChartDB 열기

세 가지 중 하나를 고릅니다. 어느 쪽이든 다이어그램은 브라우저의 IndexedDB에 저장되고 서버로 올라가지 않습니다.

**A. 클라우드 버전** — 설치 없이 <https://app.chartdb.io> 접속. 계정이 필요 없습니다.

**B. Docker**

```bash
docker run -p 8080:80 ghcr.io/chartdb/chartdb:latest
# 브라우저에서 http://localhost:8080
```

**C. 소스에서 실행**

```bash
git clone https://github.com/chartdb/chartdb
cd chartdb
npm install
npm run dev        # 콘솔에 나오는 주소(기본 http://localhost:5173)로 접속
```

### 3.2 JSON 불러오기

1. ChartDB를 열면 처음에 DB 종류를 고르는 창이 뜹니다. 빈 다이어그램을 하나 만들거나 창을 닫습니다.
2. 상단 메뉴에서 **Backup → Restore Diagram**을 고릅니다.
   (버전에 따라 **File → Import → .json**으로 표시됩니다. 대화상자 제목은 “Import Diagram”입니다.)
3. JSON 파일을 끌어다 놓거나 선택하고 **Import**를 누릅니다.
4. 새 다이어그램으로 열립니다. 현재 열려 있던 다이어그램은 그대로 남습니다.

바로 해 볼 수 있는 파일: `elasticore-project/elasticore-chartdb/samples/shop/shop_chartdb.json`
(온라인 쇼핑몰 ERD. 테이블 28, 관계 34, area 6, note 2)

### 3.3 화면에서 확인할 것

| 보이는 것 | JSON의 위치 |
|---|---|
| 색이 칠해진 큰 사각형(영역) | `areas` |
| 테이블 카드와 헤더 색 | `tables[].x/y/color/width` |
| 테이블 사이의 선과 1 / N 표시 | `relationships[].sourceCardinality/targetCardinality` |
| 뷰에서 원본 테이블로 가는 점선 | `dependencies` |
| 메모지 | `notes` |
| 왼쪽 패널의 Custom Types | `customTypes` (enum, composite) |
| 테이블을 펼쳤을 때의 Indexes, Check | `tables[].indexes`, `tables[].checkConstraints` |

스키마가 여러 개인 다이어그램은 왼쪽 위의 스키마 필터에서 보일 스키마를 고를 수 있습니다.
전부 보려면 모든 스키마를 선택합니다.

### 3.4 ChartDB에서 JSON 내보내기

편집한 다이어그램을 다시 변환하려면 **Backup → Export Diagram**(또는 **File → Export as → JSON**)에서
JSON 형식을 골라 저장합니다. 이 파일이 4장의 입력입니다.

> ChartDB는 불러오고 내보낼 때마다 `id`를 새로 붙입니다. 그래서 변환기는 `id`가 아니라 이름
> (`스키마.테이블.컬럼`)으로 대상을 찾고 비교합니다. 내보낸 파일의 id가 바뀌어 있어도 정상입니다.
> 내보낸 JSON은 `docs/<도메인>.chartdb.json`에 덮어써 저장해 두면 다음 변환의 `-Pbase`가 됩니다.

### 3.5 SQL로도 확인하기

ChartDB의 **File → Export SQL**에서 DB 종류를 고르면 같은 다이어그램의 DDL을 볼 수 있습니다.
쇼핑몰 샘플의 결과는 `samples/shop/shop.chartdb.sql`에 넣어 두었습니다.

## 4. JSON → YAML

### 4.1 명령

```bash
./gradlew :elasticore-project:elasticore-chartdb:chartdbToYaml \
    -Pjson=elasticore-project/elasticore-chartdb/samples/shop/shop_chartdb.json \
    -Pblueprint=build/shop-blueprint \
    -Pdomain=shop \
    -Ppackage=com.acme.shop
```

이미 있는 blueprint에 반영할 때는 이 명령이 아니라 `-Pbase`를 씁니다(4.5절).

| 옵션 | 필수 | 뜻 | 기본값 |
|---|---|---|---|
| `-Pjson` | | ChartDB에서 내보낸 JSON 파일 | `<프로젝트>/docs/<도메인>.chartdb.json` |
| `-Pblueprint` | ○ | blueprint 루트 폴더. 보통 `src/main/resources/blueprint` | |
| `-Pdomain` | | 도메인 이름. `<blueprint>/<domain>/` 폴더가 됩니다 | `erd` |
| `-Ppackage` | | 생성될 코드의 기본 패키지 | `com.example.<domain>` |
| `-Pexpose` | | 숫자를 주면 모든 테이블에 `@expose(n)`을 붙여 REST API를 엽니다(n은 페이지 크기) | 붙이지 않음 |
| `-Pforce` | | `true`이면 이미 있는 도메인을 덮어씁니다 | `false` |
| `-Pbase` | | 이미 있는 blueprint 루트. 주면 새로 쓰지 않고 바뀐 줄만 고칩니다(4.5절). 이때 `-Pblueprint`는 필요 없습니다 | 없음 |

`<blueprint>/<domain>/env.yml`이 이미 있으면 멈춥니다. 손으로 고친 blueprint를 실수로 덮어쓰지 않기
위한 것이고, 덮어쓰려면 `-Pforce=true`를 줍니다.

### 4.2 만들어지는 파일

```
build/shop-blueprint/
└─ shop/
   ├─ env.yml                  도메인 이름, 패키지, API 경로
   └─ model/
      ├─ member.yml            스키마 member의 테이블
      ├─ catalog.yml           스키마 catalog의 테이블
      ├─ inventory.yml
      ├─ sales.yml
      ├─ shipping.yml
      ├─ report.yml            뷰, materialized view
      ├─ enum.yml              enum 커스텀 타입
      └─ value.yml             composite 커스텀 타입 (@embeddable)
```

스키마가 없는 다이어그램(MySQL 등)은 엔티티가 파일 하나에 모입니다.

다이어그램에 있지만 blueprint에 담지 않은 것은 콘솔에 종류별로 나옵니다(`not carried into the blueprint`).
그 정보는 원래 JSON 파일에 그대로 있으므로, 나중에 `chartdbToJson -Pbase=<그 JSON>`으로 되돌리면 유지됩니다.

### 4.3 결과 예

ChartDB의 `catalog.products` 테이블은 `model/catalog.yml`에서 이렇게 됩니다(일부).

```yaml
  Product:
    meta: entity @table(products) @schema(catalog)
          @Index(name="idx_products_category_status", columnList="category_id,status")
          @Index(name="idx_products_brand", columnList="brand_id") -- 상품
    fields:
      id:           long @id @sequence -- 상품 ID
      category:     Category! -- 분류
      brand:        Brand -- 브랜드
      code:         string(40)! @unique -- 상품 코드
      name:         string(200)! -- 상품 이름
      description:  text -- 상세 설명
      listPrice:    decimal(12.2)! -- 정가
      keywords:     string[] @columnDef('varchar(50)[]') -- 검색 키워드
      attributes:   string @columnDef('jsonb') -- 상품 속성 (색상, 소재 ...)
      createdAt:    datetime! @default(now) -- 등록 일시
```

- `category_id` 외래 키 컬럼은 엔티티 참조 `category: Category!`가 되었습니다.
- `!`는 NOT NULL, `-- …`는 컬럼 주석입니다.
- DSL에 없는 타입 `jsonb`는 `string`에 `@columnDef`로 원래 타입을 남겼습니다.

### 4.4 코드 생성까지

만든 blueprint를 Spring Boot 프로젝트의 `src/main/resources/blueprint`에 두고 생성합니다.

```bash
./gradlew elcore3        # 프로젝트의 build.gradle에 io.elasticore 플러그인이 있어야 합니다
./gradlew compileJava
```

쇼핑몰 샘플로 확인한 조합은 다음과 같습니다.

| 아키텍처 | Spring Boot | 결과 |
|---|---|---|
| hexagonal | 4 | 생성·컴파일 성공 |
| ddd | 4 | 생성·컴파일 성공 |
| layered | 3 | 컴파일 성공 |
| layered | 4 | 컴파일 실패 — 생성된 `XxxCoreService`의 `delete(Specification)` 호출 27건. 변환기가 아니라 생성기의 layered 템플릿 쪽 문제 |

### 4.5 기존 blueprint에 고친 ERD 반영하기 (chartdbToYaml -Pbase)

`-Pbase` 없는 `chartdbToYaml`은 다이어그램만 보고 blueprint를 **새로 씁니다**. 이미 있는 blueprint
(`@access`, `@search`, `states`, 주석, DTO…)에는 `-Pbase`로 그 blueprint를 줍니다. ChartDB에서 고친 JSON과
기존 blueprint를 비교해서 **고친 사실을 선언하는 줄만** 바꿉니다. `chartdbSync` 태스크도 같은 일을 합니다
(`-Pblueprint`가 `-Pbase` 역할).

```bash
# 1) blueprint -> JSON, 2) ChartDB에서 고치고 docs/<도메인>.chartdb.json으로 내보내기, 3) 반영
./gradlew :elasticore-project:elasticore-chartdb:chartdbToYaml \
    -Pbase=elasticore-project/elasticore-sample-petstore/src/main/resources/blueprint \
    -Parchitecture=hexagonal [-PdryRun=true]
# JSON이 다른 곳에 있으면 -Pjson=<파일>
```

| 옵션 | 필수 | 뜻 |
|---|---|---|
| `-Pjson` | | ChartDB에서 내보낸(고친) JSON. 생략하면 `<프로젝트>/docs/<도메인>.chartdb.json`(5.2절) |
| `-Pbase` | ○ | 반영할 기존 blueprint 루트 (`chartdbSync`에서는 `-Pblueprint`) |
| `-Parchitecture` | | `chartdbToJson` 때 준 값과 같은 값 |
| `-Poutput`, `-Pdatabase`, `-Pcomments`, `-Pdefaults`, `-PoracleVersion` | | `chartdbToJson` 때 준 값과 같은 값(5.1.1절). `-Pdatabase`는 생략하면 JSON의 DB 종류를 따름 |
| `-PdryRun` | | `true`이면 무엇을 바꿀지만 보여 주고 아무 파일도 쓰지 않습니다 |

동작: 지금 blueprint가 주는 다이어그램을 계산해서 고친 JSON과 **이름 기준으로** 비교하고(ChartDB가 id를 새로
매기므로 id는 보지 않습니다. 이름은 적힌 그대로, 대소문자까지 비교합니다), 차이마다 해당 줄을 고칩니다.
이름을 바꾼 테이블·컬럼은 9.2절의 규칙으로 찾아서 선언한 줄의 이름을 바꿉니다.

JSON은 blueprint가 **담을 수 있는 만큼으로** 비교합니다. JSON을 blueprint로 썼다가 다시 읽은 모양(9.1절)과
지금 blueprint가 같은 요소는 고친 것이 아닙니다. 그래서 ChartDB의 표기(`character varying` ↔ `varchar`,
`timestamp with time zone` ↔ `timestamptz`)나 blueprint가 담지 못하는 정보(위치, 색,
area, note, collation, 인덱스 종류, check 제약)만 다르면 아무 줄도 바뀌지 않습니다.

| ERD에서 고친 것 | blueprint에서 바뀌는 것 |
|---|---|
| 컬럼 추가 | 그 엔티티 `fields:`의 끝에 필드 한 줄 |
| 컬럼 삭제 | 그 필드 줄 삭제 |
| NOT NULL, 길이, 타입 | 그 줄의 타입 단어만 (`string(30)!` → `string(60)!`). `money`, `quantity`처럼 쓴 단어는 유지 |
| PK, 자동 증가, unique | 그 줄에 `@id`, `@sequence`, `@unique` |
| 참조 컬럼의 NOT NULL | 참조 필드의 `!` (`category: Category` → `Category!`) |
| 인덱스 추가·삭제 | 엔티티 `meta:` 줄의 `@Index(name=…, columnList=…)` |
| 테이블 추가 | 그 도메인 모델 파일 끝에 엔티티 하나 |
| 컬럼 이름 변경 | 그 필드 줄의 이름(`imagePath:` → `imageUrl:`, 값 열 정렬 유지). 다른 곳에서 그 필드 이름을 쓰면 이름은 두고 `@Column(name="image_url")` |
| 테이블 이름 변경 | 엔티티 이름(`Country:` → `Countries:`). 다른 곳에서 그 엔티티를 쓰면 이름은 두고 `meta:` 줄에 `@table(countries)`. 스키마가 바뀌면 `@schema(…)` |
| 위치·색·area·note, collation, 인덱스 종류 등 ChartDB 정보만 변경 | 아무 파일도 쓰지 않음 (blueprint가 담지 않는 정보) |
| 아무것도 안 고침 | 아무 파일도 쓰지 않음 |

줄의 나머지(`@search(like)`, `@label(…)`, `-- 설명`, 정렬 공백)와 줄 끝 문자(CRLF/LF), 다른 파일은 그대로입니다.

콘솔 출력:

```
[chartdb] applied      shop/model/entity.yml:45 Product.category: Category @dtype(CategoryDTO) @ManyToOne …  ->  Category! @dtype(CategoryDTO) @ManyToOne …
[chartdb] applied      shop/model/entity.yml:47 added: memoText: string(300)
[chartdb] applied      shop/model/entity.yml:32 Item.imagePath: column image_path renamed to image_url  imagePath:   string(100)  ->  imageUrl:    string(100)
[chartdb] NOT APPLIED  shop_products.created_by changed (varchar(50) -> varchar(222)): it is inherited from AuditEntity, … change AuditEntity.createdBy yourself
[chartdb] DIFFERS      - column shop_products.created_by varchar(50)
[chartdb] DIFFERS      + column shop_products.created_by varchar(222)
[chartdb] note  shop_products_aud: the generated code makes this table; it is as the blueprint now gives it
```

- `applied` — 고친 줄(`파일:줄번호`).
- `NOT APPLIED` — 한 줄로 되돌릴 수 없어서 **적용하지 않은** 변경과 이유. 직접 고쳐야 합니다.
- `DIFFERS` — 반영 후 blueprint를 다시 읽어 JSON과 비교했을 때 아직 다른 것(`-` blueprint, `+` JSON).
  한 줄이라도 있으면 종료 코드가 1입니다.
- `note … the generated code makes this table` — 감사 테이블처럼 엔티티를 따라 바뀌는 테이블. 차이로 치지 않습니다.

적용하지 않고 보고만 하는 변경:

| 변경 | 이유 |
|---|---|
| `@Embedded` 값에서 펼쳐진 컬럼 | 그 값을 품은 모든 테이블의 컬럼이라 값 객체(`Address.city`)를 직접 고쳐야 함 |
| 상속받은 컬럼 | 부모(`AuditEntity.createdBy`)를 고치면 모든 자식이 바뀜 |
| 생성기가 만드는 테이블·컬럼(조인·감사·outbox 테이블, `_bidx`, JOINED 자식의 키) | 선언하는 줄이 없음 |
| 테이블 삭제 | 다른 엔티티·DTO·규칙이 그 엔티티를 부를 수 있음 |
| 참조 컬럼의 타입 | 대상 엔티티의 키 타입을 따름 |
| 유지되는 컬럼에 대한 FK(관계) 추가·삭제 | 참조 필드로 바꾸는 일은 다른 줄·DTO에 영향이 있어 직접 고침 |
| 참조 컬럼(`item_id`)·임베디드·상속 컬럼의 이름 변경 | 컬럼 이름이 필드 이름과 대상의 키에서 나오므로 필드나 값 객체를 직접 고침 |
| 이름 변경으로 찾지 못한 변경(이름도 컬럼도 많이 다름) | "컬럼 삭제 + 추가"로 반영되고, 테이블이면 삭제가 `NOT APPLIED`. `-PdryRun=true`로 미리 확인(11장) |
| DSL에 타입 단어가 없는 DB 타입 | 추가 시에는 `string` + `@columnDef('…')`로 쓰고, 변경은 보고만 함 |

`dto.yml`, `port/*.yml`, `states`, 권한 설정은 건드리지 않습니다. 삭제한 필드를 DTO나 규칙이 쓰고 있으면
`elcore3` 실행 때 드러나므로 반영 뒤에는 코드를 다시 생성해 확인하세요.

## 5. YAML → JSON

### 5.1 명령

```bash
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=build/shop-blueprint \
    -Pjson=build/shop.chartdb.json
```

기존 다이어그램이 있으면 `-Pbase`를 붙입니다(5.2절).

| 옵션 | 필수 | 뜻 | 기본값 |
|---|---|---|---|
| `-Pblueprint` | ○ | blueprint 루트 폴더 (도메인 폴더들의 부모) | |
| `-Pjson` | | 쓸 JSON 파일 (`-Pbase`와 같은 파일이어도 됨) | `<프로젝트>/docs/<도메인>.chartdb.json` |
| `-Pbase` | | 이미 있는 다이어그램 JSON(ChartDB에서 내보낸 것). 주면 새로 그리지 않고 바뀐 부분만 그 JSON에 적용합니다(5.2절). 값 없이 `-Pbase`만 주면 `-Pjson` 파일 자신(아직 없으면 새로 그림) | 없음 |
| `-Pdatabase` | | 프로젝트 DDL의 DB: `postgresql`, `h2`, `oracle`, `sqlserver` (`postgres`, `mssql`, `sql_server`도 됨) | `postgresql`, `-Pbase`가 있으면 그 JSON의 DB |
| `-Poutput` | | 프로젝트 `build.gradle`이 `output = 'v2'`(2.x 생성기 코드 유지)이면 `v2`. 2.x 코드는 `@OneToOne(mappedBy=…)` 쪽에도 컬럼을 만들고, 3.x 코드는 만들지 않습니다 | 없음(3.x) |
| `-Pcomments` | | `false`: 주석 없음. `true`: 컬럼의 `-- 설명`을 컬럼 주석으로(`ddl { comments = true }`와 같음). `all`: 엔티티 설명도 테이블 주석으로 | `false` |
| `-Pdefaults` | | `true`이면 `@default(…)`를 컬럼의 `DEFAULT`로 그립니다 | `false` |
| `-PoracleVersion` | | `ddl { oracleVersion }`과 같은 값. 23 이상이면 Oracle의 boolean이 `BOOLEAN`, 아니면 `NUMBER(1)` | 없음 |
| `-Pname` | | 다이어그램 이름 | 도메인 이름들, `-Pbase`가 있으면 그 JSON의 이름 |
| `-Parchitecture` | | 프로젝트 `build.gradle`의 `architecture`(와 언어): `layered`, `ddd`, `hexagonal`, 코틀린이면 `layered/kotlin` | `layered` |

`-Parchitecture`는 blueprint가 아니라 프로젝트의 `build.gradle`(`elasticore { architecture = … }`)에 있는 값이라
따로 줍니다. 참조 컬럼 이름(`referenceColumn: short`는 ddd·hexagonal에서만 적용: `customer_id` /
`customer_customer_id`)과 outbox·감사 테이블이 이 값에 따라 달라집니다. 프로젝트의 값과 다르게 주면
그림이 실제 DDL과 어긋납니다.

만든 JSON은 3.2절의 방법으로 ChartDB에서 엽니다.

### 5.1.1 DB별 다이어그램 — 프로젝트 DDL과 같은 SQL이 나오게

ElastiCORE는 모델을 DB별 DDL(`db/schema-{db}.sql`)로 씁니다(`elasticore-env-guide.md` 9-1절, `ddl { databases = [...] }`).
`-Pdatabase`를 주면 같은 DB의 표기로 다이어그램을 만들어서, ChartDB의 **Export SQL**이 그 DDL과 같은 테이블을
선언합니다. 타입 표기는 이 모듈의 표가 아니라 생성기의 `Database.type()`을 그대로 써서 정합니다.

```bash
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=elasticore-project/elasticore-sample-petstore/src/main/resources/blueprint \
    -Pjson=build/petstore-oracle.chartdb.json \
    -Parchitecture=hexagonal -Pdatabase=oracle -PoracleVersion=23
```

| `-Pdatabase` | ChartDB의 DB 종류 | `long` 키 | `string(30)` | `money(12.2)` | `timestamp` | `boolean` |
|---|---|---|---|---|---|---|
| `postgresql` | `postgresql` | `bigint` (+자동 증가) | `varchar(30)` | `numeric(12,2)` | `timestamptz` | `boolean` |
| `h2` | `generic` | `bigint generated by default as identity` | `varchar(30)` | `decimal(12,2)` | `timestamp with time zone` | `boolean` |
| `oracle` | `oracle` | `number(19) generated by default on null as identity` | `varchar2(30 char)` | `number(12,2)` | `timestamp(6) with time zone` | `number(1)`, 23부터 `boolean` |
| `sqlserver` | `sql_server` | `bigint` (+자동 증가 → `IDENTITY(1,1)`) | `nvarchar(30)` | `decimal(12,2)` | `datetimeoffset(6)` | `bit` |

- **기본값(`DEFAULT`)은 그리지 않습니다.** `@default(…)`는 엔티티 필드의 초기값(`private UserRole role = UserRole.USER;`)이고
  DDL에는 `DEFAULT`가 없습니다. ERD에 보이게 하려면 `-Pdefaults=true`.
- **주석은 DDL과 같이 기본으로 없습니다.** `ddl { comments = true }`를 쓰는 프로젝트는 `-Pcomments=true`
  (컬럼 주석만. 엔티티 설명은 DDL에도 쓰이지 않습니다). ERD를 읽기 좋게 테이블 설명까지 넣으려면 `-Pcomments=all`.
- **H2는 ChartDB에 없는 DB**라 `generic` 다이어그램으로 만듭니다.
- **크기가 타입 이름에 들어가는 경우가 있습니다**(`varchar2(30 char)`, `number(19)`, `datetime2(6)`). ChartDB의 SQL export가
  `varchar`·`decimal` 등 몇 가지 타입의 크기만 쓰기 때문에, 그 밖의 타입은 이름에 넣어야 SQL에 나옵니다. Oracle·H2의
  자동 증가(`generated by default … as identity`)도 같은 이유로 타입 이름에 붙습니다(ChartDB는 Oracle·generic을
  PostgreSQL export로 쓰는데, 거기에는 `bigserial`밖에 없습니다).

ChartDB가 만든 SQL이 DDL과 다른 점(ChartDB의 SQL export가 정하는 것이라 JSON으로 바꿀 수 없음):

| 차이 | 내용 |
|---|---|
| 시퀀스 | `CREATE SEQUENCE`(`ref_tag_seq`, `revinfo_seq` …)가 없습니다. ChartDB에 시퀀스 요소가 없습니다 |
| 이름 따옴표 | 모든 이름을 `"ps_product"`(SQL Server는 `[ps_product]`)로 감쌉니다. **Oracle·H2에서는 따옴표로 감싼 소문자 이름이 DDL의 이름(대문자로 저장됨)과 다른 테이블이 되므로, 그 SQL을 실제로 실행하려면 따옴표를 지워야 합니다** |
| 제약 이름 | PostgreSQL·Oracle·H2에서는 FK 이름을 새로 짓고(`fk_ps_product_category_id_ps_category_category_id`) 인덱스 이름 앞에 테이블 이름을 붙입니다. SQL Server export는 JSON의 이름을 그대로 씁니다 |
| SQL Server의 필터 인덱스 | DDL의 `CREATE UNIQUE INDEX … WHERE x IS NOT NULL`에서 `WHERE`가 빠집니다 |
| 스키마 생성문 | Oracle은 스키마를 만들지 않는데(사용자) ChartDB는 `CREATE SCHEMA`를 씁니다 |
| 복합 PK의 컬럼 순서 | 컬럼 순서대로 씁니다(`("rev", "order_id")`) |

같은 옵션은 `-Pbase`와 함께 쓸 때(`chartdbToYaml -Pbase`, `chartdbToJson -Pbase`)에도 줄 수 있습니다. 주지 않으면
기존 JSON의 DB 종류로, 프로젝트 DDL처럼 그린 것과 ERD에서 시작한 blueprint처럼(enum·composite 커스텀 타입,
주석, 기본값 포함) 그린 것 중 **기존 JSON과 덜 다른 쪽**을 골라 비교합니다.

`mysql` 등 생성기가 DDL을 쓰지 않는 DB를 주면 ChartDB의 그 DB 타입으로 그리지만, 비교할 DDL이 없어 일치는 보장하지 않습니다.

### 5.2 기존 JSON에 반영하기 (-Pbase)

ChartDB에서 배치를 정리하고 note·area를 넣은 다이어그램이 있으면, 그 JSON을 `-Pbase`로 줍니다. blueprint를
고친 부분만 그 JSON에 적용되고 나머지는 그대로입니다.

JSON은 `<프로젝트>/docs/<도메인>.chartdb.json`에 두고 blueprint와 함께 커밋합니다. `-Pjson`을 생략하면 이
경로를 씁니다. 프로젝트는 blueprint가 `src/main/resources/blueprint`이면 그 위, 아니면 blueprint 폴더의 부모이고,
도메인이 여럿이면 이름을 `-`로 잇습니다(petstore: `docs/petstore-refdata.chartdb.json`).

```bash
# docs/<도메인>.chartdb.json에 바뀐 부분만 (처음이면 새로 그림)
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=elasticore-project/elasticore-sample-petstore/src/main/resources/blueprint \
    -Pbase -Parchitecture=hexagonal

# 위치를 직접 줄 때
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=... -Pbase=docs/petstore.chartdb.json -Pjson=docs/petstore.chartdb.json
```

| blueprint에서 고친 것 | JSON에서 바뀌는 것 |
|---|---|
| 엔티티 추가 | 테이블 추가(그림 아래쪽, 같은 이름의 area가 있으면 그 area). 새 FK 관계도 추가 |
| 엔티티 삭제 | 그 테이블과 그 테이블의 관계·dependency 삭제 |
| 필드 추가 | 컬럼 추가. blueprint에서 앞에 있는 컬럼 바로 뒤에 들어감 |
| 필드 삭제 | 컬럼 삭제. 그 컬럼만 가리키던 인덱스·관계도 삭제 |
| 타입·길이·NOT NULL·키·자동 증가·unique | 그 컬럼의 해당 속성만 |
| `@Index` 추가·삭제·변경 | 그 인덱스만 |
| 참조 추가·삭제, 1:1 ↔ N:1 | 그 관계만 |
| 엔티티·필드 이름 변경 | 그 테이블·컬럼의 이름만. id·위치·색·관계·인덱스 유지(9.2절) |
| 아무것도 안 고침 | 아무것도 안 바뀜. `-Pjson`이 `-Pbase`와 같으면 파일도 쓰지 않음 |

그대로 두는 것: 테이블·컬럼·인덱스·관계·area·note의 `id`, 위치, 색, 너비, area, note, dependency, 컬럼 순서,
collation, 인덱스 종류, check 제약, 관계 이름, 커스텀 타입, 다이어그램 이름·DB 종류, 그리고 blueprint가 담지 못하는
테이블·컬럼·인덱스·관계(예: ChartDB에서만 그린 테이블).

비교는 이름 기준이고 대소문자까지 적힌 그대로입니다. 이름 변경은 따로 찾습니다. 같은 사실을 다르게 적은 것은
바뀐 것으로 보지 않습니다(9.1절).
콘솔에는 바뀐 것이 한 줄씩 `applied`로 나옵니다.

```
[chartdb] applied      ps_item.name: varchar(30) NOT NULL -> varchar(60) NOT NULL
[chartdb] applied      ps_item.bar_code added (varchar(20))
[chartdb] applied      table ps_wish_list added
[chartdb] applied      relationship ps_wish_list.item_id>ps_item.item_id added
[chartdb] applied      table ps_country renamed to ps_countries
[chartdb] applied      ps_item.description renamed to details
```

### 5.3 새로 그릴 때 (-Pbase 없음)

기존 ElastiCORE 프로젝트의 blueprint도 그대로 변환됩니다.

```bash
# 예: petstore 샘플
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=elasticore-project/elasticore-sample-petstore/src/main/resources/blueprint \
    -Pjson=build/petstore.chartdb.json
```

- 테이블은 열 단위로 자동 배치됩니다.
- 도메인(바운디드 컨텍스트)이나 스키마마다 area가 하나씩 만들어집니다.
- 그림은 생성기가 만드는 DDL(`db/schema-postgresql.sql`)과 같은 테이블을 갖습니다. 테이블 구조는
  blueprint만 읽어서 계산합니다(생성된 코드나 DB를 보지 않습니다).
  - `env.yml`의 `table.prefix`는 `@table(이름)` 앞에도 붙습니다.
  - enum은 커스텀 타입이 아니라 저장되는 코드 길이의 `varchar`입니다(`code: string(3) @code` → `varchar(3)`).
  - `@Embedded` 값은 별도 테이블·타입 없이 보유 테이블의 컬럼으로 펼쳐집니다. 어느 한 곳에서라도
    선택적으로(`!` 없이) 보유하면 그 값의 컬럼은 모든 테이블에서 NULL 허용입니다.
  - `@abstract`의 필드는 자식 테이블로 내려가고, `JOINED` 상속의 부모는 자기 테이블을 가집니다.
  - `@OneToOne(mappedBy=…)`는 역방향이라 컬럼이 없습니다(상대 쪽 컬럼 하나만 있음). `-Poutput=v2`인
    프로젝트에서는 2.x 코드대로 이쪽에도 컬럼·FK·unique 인덱스가 생깁니다.
  - 엔티티가 없는 테이블도 그려집니다: `@ManyToMany`·컬렉션의 조인 테이블, `@audited`의 감사 테이블
    (`_aud`, 설정에 따라 `_hist`)과 `revinfo`, ddd의 outbox 테이블, 암호화 컬럼의 `_bidx` 컬럼.
  - FK·unique·인덱스 이름은 생성기와 같은 규칙(`fk_…`, `uk_…`, `ix_…`)입니다.
- check 제약과 `DEFAULT`는 그리지 않습니다. DSL에 check를 선언하는 단어가 없고, `@default`는 필드 초기값이라
  둘 다 DDL에 없기 때문입니다(`DEFAULT`는 `-Pdefaults=true`로 그릴 수 있음).

확인한 결과(각 샘플의 `schema-postgresql.sql`과 테이블·컬럼 순서·타입·NOT NULL·키·FK·인덱스가 일치):
petstore는 테이블 15·관계 10, template-ddd는 테이블 34·관계 21(area는 `billing`, `board`, `catalog`,
`forum`, `shop`), template은 테이블 31·관계 26, template-kt는 테이블 39·관계 26이고 커스텀 타입은 모두 0입니다.
`SchemaSqlTest`가 이 일치를 네 샘플 각각 `postgresql`, `h2`, `oracle`, `sqlserver`의 `schema-{db}.sql`에 대해
(16개 조합) 검사합니다. 시퀀스(`CREATE SEQUENCE`)는 ChartDB에 요소가 없어 그리지 않습니다.

> 포트(`port/*.yml`)가 있는 blueprint는 경로에 `src/main/resources/blueprint`가 들어 있어야 로더가 읽습니다.
> 복사본으로 시험할 때도 `어딘가/src/main/resources/blueprint` 모양으로 두세요.

## 6. 왕복 검증

JSON → YAML → JSON을 한 번에 돌려서 달라진 것이 있는지 봅니다. 만든 blueprint를 원래 JSON에
`-Pbase`로 되돌리는 것이므로(5.2절), blueprint가 담지 않는 정보는 원래 JSON의 것이 그대로 남고, blueprint가
담는 모델이 그대로 돌아오면 원래 파일과 같은 파일이 나옵니다.

```bash
./gradlew :elasticore-project:elasticore-chartdb:chartdbVerify \
    -Pjson=elasticore-project/elasticore-chartdb/samples/shop/shop_chartdb.json \
    -Pwork=build/chartdb-verify
```

| 옵션 | 필수 | 뜻 | 기본값 |
|---|---|---|---|
| `-Pjson` | ○ | 검사할 JSON | |
| `-Pwork` | | 중간 결과를 둘 폴더 | `build/chartdb-verify` |

성공하면 `round trip: the diagram came back as it went in`이 나오고, 달라진 것이 있으면 한 줄에 하나씩
`LOST  경로: 원래 값 -> 돌아온 값`과 `LOST  changed coming back: …`(되돌릴 때 JSON에 적용된 변경)으로 나옵니다. 작업 폴더에 blueprint와 되돌린 JSON이 남으므로 직접
열어 볼 수 있습니다.

직접 만든 다이어그램을 처음 변환할 때는 `chartdbToYaml`보다 먼저 이 명령을 돌려 보는 것을 권합니다.

폴더에 든 JSON 전체를 검사하려면 테스트를 씁니다. JSON마다 위 왕복과, 같은 JSON을 만든 blueprint에
`-Pbase`로 다시 반영했을 때 바뀌는 줄이 없는지를 봅니다.

```bash
./gradlew :elasticore-project:elasticore-chartdb:test -Dchartdb.extra=<JSON이 든 폴더>
```

ChartDB에 들어 있는 템플릿 다이어그램 50개를 그 폴더로 뽑으려면 ChartDB clone(6.1절이 받아 두는
`build/chartdb-src`)에서 `tools/templates.test.ts`를 돌립니다.

```bash
cd elasticore-project/elasticore-chartdb/build/chartdb-src
mkdir -p src/__ext && cp ../../tools/templates.test.ts src/__ext/
CHARTDB_OUT=<JSON을 쓸 폴더(절대 경로)> npx vitest run src/__ext/templates.test.ts
```

### 6.1 ChartDB 자체 코드로 검증하기 (tools/chartdb-check.sh)

위 검증은 변환기끼리의 왕복입니다. 만든 JSON을 **ChartDB가 실제로 읽는지**, ChartDB가 그 JSON으로 만든
**SQL이 생성기의 DDL과 같은지**는 `tools/`의 스크립트가 ChartDB 소스를 받아서 확인합니다.

```bash
# 프로젝트 폴더, 그 프로젝트 build.gradle의 architecture, DB(생략하면 postgresql)를 줍니다
bash elasticore-project/elasticore-chartdb/tools/chartdb-check.sh \
    elasticore-project/elasticore-sample-petstore hexagonal

# 다른 DB: h2, oracle, sqlserver. ddl { oracleVersion = 23 }인 프로젝트는 ORACLE_VERSION도 줍니다
ORACLE_VERSION=23 bash elasticore-project/elasticore-chartdb/tools/chartdb-check.sh \
    elasticore-project/elasticore-sample-petstore hexagonal oracle

# DDL을 커밋한 샘플 4개 x DB 4개를 한 번에
bash elasticore-project/elasticore-chartdb/tools/chartdb-check-samples.sh
```

필요한 것: `git`, Node.js(`npm`, `npx`), Python 3, bash(Windows는 Git Bash).
처음 실행하면 ChartDB를 `elasticore-chartdb/build/chartdb-src`에 clone하고 `npm install`을 합니다(한 번만).

| 환경 변수 | 뜻 | 기본값 |
|---|---|---|
| `CHARTDB_HOME` | 이미 받아 둔 ChartDB clone(`node_modules` 포함) | `elasticore-chartdb/build/chartdb-src` |
| `ORACLE_VERSION` | 프로젝트의 `ddl { oracleVersion }` (DB가 `oracle`일 때만 쓰임) | 없음 |
| `PYTHON` | `sqlcmp.py`를 돌릴 Python 3 | `python3`, 없으면 `python` |

하는 일과 출력:

```
[check] ChartDB ee95448 chore(main): release 1.21.0 (#1121)
[chartdb] 15 table(s), 10 relationship(s), 0 custom type(s)
[check] import   ok: ChartDB reads the diagram (…/elasticore-sample-petstore-postgresql.reexport.json, ….chartdb.sql)
[check] sync     ok: ChartDB's export changes nothing in the blueprint
[check] sql      ok: ChartDB's SQL has the tables of schema-postgresql.sql
  column 91/91 (same 91), fk 10/10 (same 10), key 15/15 (same 15), sequence 1/0 (same 0), table 15/15 (same 15), unique 1/1 (same 1)
  - sequence ref_tag_seq
```

| 단계 | 무엇을 확인하나 |
|---|---|
| `chartdbToJson` | 프로젝트의 blueprint로 JSON을 만듭니다 |
| `import` | ChartDB의 "Import Diagram" 코드(`diagramFromJSONInput`)가 JSON을 받아들이고, 테이블·관계 수가 그대로이며 모든 관계·인덱스가 실제 테이블·필드를 가리키는지 |
| `sync` | ChartDB의 "Export Diagram" 코드(`diagramToJSONOutput`)가 다시 쓴 JSON을 `chartdbSync -PdryRun=true`에 넣었을 때 바꿀 것이 없는지(아무것도 안 고친 ERD는 blueprint를 바꾸지 않음) |
| `sql` | ChartDB의 SQL export(`exportBaseSQL`)와 프로젝트의 `db/schema-{db}.sql`을 사실 단위로 비교 |

`sql` 줄의 `column 91/91 (same 91)`은 "DDL의 컬럼 91개 / ChartDB SQL의 컬럼 91개 (일치 91개)"입니다. 그 아래
`- …`는 DDL에만, `+ …`는 ChartDB SQL에만 있는 것입니다. 하나라도 어긋나면 종료 코드가 1입니다.

SQL 비교는 문장이 아니라 사실(테이블, 컬럼의 타입·NOT NULL·identity, PK, FK, unique, 인덱스) 단위입니다.
ChartDB의 SQL은 표기가 달라서 다음은 같은 것으로 봅니다.

- 타입 표기: `bigserial` = `BIGINT GENERATED BY DEFAULT AS IDENTITY`, `timestamp` = `TIMESTAMP(6)`,
  `numeric(38)` = `NUMERIC(38,0)` 등.
- 제약 이름은 비교하지 않습니다. ChartDB가 FK·인덱스 이름을 새로 짓기 때문입니다
  (`fk_ps_product_category_id_ps_category_category_id`). JSON 안의 이름은 `SchemaSqlTest`가 검사합니다.
- 복합 PK의 컬럼 순서. ChartDB는 컬럼 순서대로(`("rev", "order_id")`), DDL은 `(order_id, rev)`로 씁니다.
- 시퀀스(`- sequence …`)는 항상 DDL에만 나옵니다. ChartDB에 시퀀스 요소가 없기 때문이며 실패로 치지 않습니다.

결과 파일은 `elasticore-chartdb/build/chartdb-check/`에 남습니다: `<프로젝트>-<db>.json`(만든 JSON),
`.reexport.json`(ChartDB가 다시 쓴 JSON), `.chartdb.sql`(ChartDB의 SQL), `.sqlcmp.txt`, `.vitest.log`.

> 프로젝트 폴더를 그대로 주세요. blueprint만 다른 곳에 복사하면 `application.yml`의 설정
> (감사 테이블 접미사 `audit_table_suffix` 등)을 읽지 못해 `_hist`가 `_aud`로 나오는 식으로 DDL과 어긋납니다.

`tools/`의 파일:

| 파일 | 역할 |
|---|---|
| `chartdb-check.sh` | 위 순서를 한 번에 실행 |
| `validate.test.ts` | ChartDB clone의 `src/__ext/`에 복사되어 vitest로 도는 검사. 직접 쓰려면 `CHARTDB_FILES="a.json;b.json" npx vitest run src/__ext/validate.test.ts` |
| `sqlcmp.py` | `python sqlcmp.py <DDL.sql> <ChartDB.sql> [postgresql\|h2\|oracle\|sqlserver]` — 두 SQL을 사실 단위로 비교 |
| `chartdb-check-samples.sh` | DDL을 커밋한 샘플 4개 x DB 4개에 `chartdb-check.sh`를 실행 |
| `templates.test.ts` | ChartDB의 템플릿 다이어그램 50개를 JSON으로 내보냄(6절의 `-Dchartdb.extra`용) |

## 7. 일상 작업 순서

JSON 파일(`<프로젝트>/docs/<도메인>.chartdb.json`)과 blueprint를 둘 다 버전 관리에 넣고, 한쪽을 고치면
`-Pbase`로 다른 쪽에 바뀐 부분만 반영합니다. 한쪽에만 있는 정보(9장)는 각자의 파일에 남습니다.

**ERD에서 시작할 때**

1. ChartDB에서 ERD를 그리고 JSON으로 내보냅니다(`docs/shop.chartdb.json`).
2. `chartdbVerify`로 손실이 없는지 확인합니다.
3. `chartdbToYaml`(`-Pbase` 없이)로 프로젝트의 `src/main/resources/blueprint`에 씁니다.
4. `elcore3`으로 코드를 생성합니다.

**blueprint를 고친 뒤 ERD를 갱신할 때**

1. `model/*.yml`을 고칩니다.
2. `chartdbToJson -Pblueprint=<blueprint> -Pbase`로 바뀐 부분만 `docs/shop.chartdb.json`에 넣습니다.
3. ChartDB에서 불러와 새 테이블의 위치를 정리하고, 다시 내보내서 같은 파일에 저장합니다.
   그림만 바꾼 것이라 blueprint에는 반영할 것이 없습니다.

**ERD를 고친 뒤 blueprint를 갱신할 때**

1. ChartDB에서 `docs/shop.chartdb.json`을 불러와 고치고, 같은 파일로 내보냅니다. JSON이 아직 없는 blueprint라면
   먼저 `chartdbToJson -Pblueprint=<blueprint> -Pbase`로 만듭니다(파일이 없으면 새로 그림).
2. `chartdbToYaml -Pbase=<blueprint> -PdryRun=true`로 바뀔 줄과 적용되지 않을 변경을 먼저 봅니다. 이름 변경이
   `renamed`로 나오는지, 삭제 + 추가로 나오는지도 여기서 확인합니다.
3. `chartdbToYaml -Pbase=<blueprint>`로 반영하고, `NOT APPLIED`로 나온 것은 직접 고칩니다.
4. `elcore3`으로 코드를 다시 생성합니다.

**주의** — `-Pbase` 없는 `chartdbToYaml -Pforce=true`는 `env.yml`과 `model/*.yml`을 다시 씁니다. 이미 있는
blueprint에는 `-Pbase`를 쓰세요. `-Pbase` 없는 `chartdbToJson`도 그림을 새로 그리므로 정리한 배치가 없어집니다.

**이름을 크게 바꿀 때** — 이름과 컬럼을 한꺼번에 많이 바꾸면 이름 변경으로 찾지 못할 수 있습니다(9.2절). 이름만
먼저 바꿔 반영하고, 나머지 변경은 그다음에 하면 안전합니다.

## 8. 변환 규칙

### 8.1 이름

| ChartDB | DSL | 비고 |
|---|---|---|
| 테이블 `order_items` | 엔티티 `OrderItem` | 복수형은 단수로, snake_case는 PascalCase로 |
| 컬럼 `list_price` | 필드 `listPrice` | camelCase |
| 외래 키 컬럼 `category_id` | 필드 `category` | 참조 필드는 `_id`를 뗍니다 |

DSL 이름에서 생성기가 유도하는 DB 이름이 원래 이름과 다르면 `@table(...)`, `@Column(...)`/`@col(...)`으로
원래 이름을 적어 둡니다. Java 예약어나 생성기가 쓰는 이름과 겹치면 필드 이름을 바꾸고 원래 컬럼 이름을
같은 방식으로 남깁니다. 대소문자도 그대로 남습니다: ChartDB의 `User` 테이블은 `@table(User)`이고, 다시
JSON으로 그리면 `User`입니다.

### 8.2 구조

| ChartDB | DSL |
|---|---|
| 테이블, 스키마 | `entity @table(name) @schema(name)` |
| 뷰 | `entity @immutable` |
| materialized view | `entity @immutable` (materialized 여부는 JSON에만) |
| NOT NULL | 타입 뒤 `!` |
| 기본 키 | `@id` |
| 자동 증가 | `@sequence` |
| UNIQUE 컬럼 | `@unique` |
| 기본값 | `@default(...)` (enum 컬럼은 `@default(EnumName.CONSTANT)`). 손으로 쓴 blueprint → JSON에서는 `-Pdefaults=true`일 때만 그림 |
| 테이블·컬럼 주석 | `-- 주석`. 손으로 쓴 blueprint → JSON에서는 `-Pcomments=true`/`all`일 때만 그림 (5.1.1절) |
| 인덱스 | `@Index(name="…", columnList="a,b", unique="true")` |
| 테이블 check 제약 | DSL에 단어가 없어 blueprint에 넣지 않음(JSON에만) |
| 컬럼 check | 범위이면 `@min`/`@max`. 제약 자체는 JSON에만 |
| enum 커스텀 타입 | `model/enum.yml`의 `enum @db(code) @json(code)` |
| composite 커스텀 타입 | `entity @embeddable`, 쓰는 쪽은 `@Embedded` |
| 배열 컬럼 | `타입[]` + `@columnDef` |

### 8.3 관계

| ChartDB 관계 | DSL |
|---|---|
| N:1 (외래 키) | `category: Category!` — 대상 엔티티 타입의 필드 |
| 자기 참조 | `parent: Category` |
| 1:1 | `order: Order! @OneToOne` |
| 복합 기본 키에 속한 외래 키 | `productId: long @id @fk(Product.id)` — 컬럼을 그대로 두고 참조만 표시 |
| N:M | `products: List<Product> @ManyToMany` |
| 뷰 dependency | DSL에 없음 → JSON에만 |

엔티티 참조로 옮길 수 없는 관계(기본 키가 아닌 컬럼을 가리키는 것, 같은 컬럼 쌍의 중복 관계 등)는
blueprint에 넣지 않습니다. `chartdbToJson -Pbase`로 되돌리면 원래 JSON의 것이 그대로 남습니다.

키끼리 잇는 1:1 관계(JOINED 상속의 부모-자식처럼)는 여러 1:1이 모이는 쪽을 참조되는 테이블로 보고, 다른 쪽
키 컬럼에 `@fk(부모.키)`를 씁니다. 그 밖에는 ChartDB의 방향대로 target이 키를 가진 테이블입니다.

### 8.4 타입

DSL 타입마다 표준 DB 타입이 하나 있습니다. ChartDB의 타입이 표준과 같으면 DSL 타입만 쓰고,
다르면 가장 가까운 DSL 타입에 `@columnDef('원래 타입')`을 붙입니다.

| ChartDB (PostgreSQL 기준) | DSL |
|---|---|
| `varchar(n)` | `string(n)` |
| `text` | `text` |
| `bigint` / `integer` | `long` / `int` |
| `smallint` | `int @columnDef('smallint')` |
| `numeric(p,s)` | `decimal(p.s)` |
| `real` | `float` |
| `boolean` | `boolean` |
| `date` / `timestamp` | `date` / `datetime` |
| `char(2)` | `string @columnDef('char(2)')` |
| `jsonb`, `inet`, `tsvector` 등 | `string @columnDef('…')` |

### 8.5 DSL이 그대로 못 담는 주석

- 주석에 `=`나 짝이 맞지 않는 괄호가 있으면 따옴표로 감싸서 씁니다: `-- "깊이 (1 = 대분류)"`
- `@`는 `(at)`로 바꿔 씁니다.
- 이렇게 고쳐 쓴 주석이나 한 줄로 쓸 수 없는 주석은 원문이 JSON에만 남습니다. `-Pbase`로 되돌리면 원래
  주석이 그대로입니다.

## 9. 한쪽에만 있는 정보

| ChartDB JSON에만 있는 것 (YAML에 넣지 않음) | YAML에만 있는 것 (JSON에 넣지 않음) |
|---|---|
| 테이블·area·note의 위치, 크기, 색, 펼침, 소속 area | `@access`, `@search`, `@expose`, `@label`, `@terms` 등 코드 생성용 어노테이션 |
| note, area, 뷰 dependency | `states`, DTO(`dto.yml`), 포트(`port/*.yml`), `env.yml` 설정 |
| element의 `id`, `createdAt`, 다이어그램 이름·DB 에디션 | 필드 이름, 엔티티 이름(테이블·컬럼 이름은 공유) |
| collation, 인덱스 종류(btree, gin …), check 제약, 관계 이름 | 주석의 원래 줄 모양, 정렬 공백, 줄 끝 문자 |
| DSL로 옮길 수 없는 관계·커스텀 타입 이름 | `@default`·주석(기본은 JSON에 그리지 않음. 5.1.1절 옵션) |

어느 쪽도 상대편 정보를 자기 파일에 따로 저장하지 않습니다. 대신 `-Pbase`로 상대편 기존 파일을 받아서 그
파일을 직접 고칩니다.

### 9.1 바뀐 것을 가려내는 방법

두 파일이 같은 사실을 다르게 적는 경우가 있습니다(ChartDB의
`timestamp_with_time_zone`과 blueprint의 `timestamptz`, ChartDB의 N:M 관계와 blueprint의 조인 테이블,
`serial`과 `int` + 자동 증가, 컬럼의 UNIQUE와 unique 인덱스). 그래서 기존 JSON을 blueprint로 한 번
쓰고 다시 읽은 모양("JSON을 blueprint가 말하는 모양")을 같이 만들어 요소마다 비교합니다.

| 요소의 상태 | 처리 |
|---|---|
| 지금 blueprint = 기존 JSON | 바뀌지 않음 |
| 지금 blueprint = "JSON을 blueprint가 말하는 모양" | 바뀌지 않음. JSON의 표기를 그대로 둠 |
| "JSON을 blueprint가 말하는 모양"에 없는 JSON 요소 | blueprint가 담을 수 없는 것. 그대로 둠 |
| 그 밖에 다른 것 | 바뀐 것. 그 요소만 적용 |

JSON → YAML(`-Pbase`)도 같은 방법으로 비교하므로, ChartDB 표기만 다르거나 blueprint가 담지 못하는 정보만
다르면 바뀌는 줄이 없습니다.

### 9.2 이름 변경

이름으로 맞추므로, 그냥 두면 이름을 바꾼 테이블·컬럼은 "삭제 + 추가"가 되어 id·위치·어노테이션을
잃습니다. 그래서 먼저 이름 변경을 찾습니다.

| 무엇 | 같은 것으로 보는 조건 |
|---|---|
| 테이블 | 지워진 테이블과 추가된 테이블이 ① 이름이 비슷하고(유사도 0.5 이상) 컬럼이 60% 이상 같음, ② 이름이 조금 비슷하고(0.3) 컬럼이 90% 이상 같음, ③ 이름은 같고 스키마만 다르며 컬럼이 절반 이상 같음 중 하나 |
| 컬럼 | 같은 테이블(이름이 바뀐 테이블 포함)에서 지워진 컬럼과 추가된 컬럼이 타입이 같고 이름이 비슷함(0.5) |
| 컬럼(자리) | 위 규칙으로 짝이 안 된 컬럼이 양쪽에 하나씩만 남았고, 타입이 같고, 앞뒤 컬럼이 같은 자리 |

- 유사도는 `_`·`-`를 빼고 소문자로 바꾼 이름의 편집 거리로 잽니다. 한쪽이 다른 쪽을 통째로 포함하면
  (`user` ↔ `users`, `item` ↔ `item_name`) 비슷한 것으로 봅니다. 컬럼이 같다는 것은 이름이 같거나, 위 규칙으로
  이름이 바뀐 것이고 타입이 같은 것입니다.
- 점수가 같은 후보가 둘 이상이면 추측하지 않고 삭제 + 추가로 둡니다.
- JSON에서는 그 요소의 이름만 바꿉니다. id·위치·색·관계·인덱스는 그대로이고, 그 밖에 바뀐 속성(길이 등)은
  따로 반영됩니다. 콘솔: `applied  table ps_country renamed to ps_countries`, `applied  ps_item.description renamed to details`.
- YAML에서는 그 이름이 **다른 곳에서 쓰이지 않으면** 엔티티·필드 이름을 바꿉니다(값 열 정렬 유지). 도메인의 다른
  yml(참조, DTO, 포트, 규칙)에서 쓰이면 이름은 두고 `@table(...)`·`@Column(name="...")`으로 새 테이블·컬럼 이름만
  적습니다. 참조 필드의 컬럼(`item_id`), 임베디드·상속 컬럼은 `NOT APPLIED`로 알려 줍니다. `@Index`의
  `columnList`에 있는 옛 컬럼 이름도 바꿉니다.

예: 다음은 모두 이름 변경으로 찾습니다.

| 바꾼 것 | 근거 |
|---|---|
| `ps_country` → `ps_countries` | 이름 유사도 0.73, 컬럼 같음 |
| `printable_name` → `print_name` (같은 `varchar`) | 이름 유사도 0.69, 타입 같음 |
| `item.name` → `item_name` | 한쪽이 다른 쪽을 포함(0.75), 타입 같음 |
| `description` → `details` (같은 자리, 같은 타입) | 남은 컬럼이 양쪽에 하나씩, 앞뒤 컬럼 같음 |

`ps_country`를 지우고 컬럼이 전혀 다른 `ps_shelf`를 추가하면 이름 변경이 아니라 삭제 + 추가입니다.

### 9.3 대소문자

이름은 적힌 그대로 비교합니다. `User`와 `user`는 다른 테이블이고, `@table(User)`는 `User` 테이블입니다.
(이름 변경의 유사도만 대소문자를 무시하고 잽니다.)

### 9.4 이전 버전에서 넘어올 때 (chartdb.yml)

이전 버전은 YAML에 없는 ChartDB 정보(배치 등)를 blueprint 폴더의 `chartdb.yml`에 따로 저장했습니다. 지금은
그 정보를 JSON에만 두고 `-Pbase`로 유지하므로, `chartdb.yml`은 읽지도 쓰지도 않습니다.

- ChartDB에서 내보낸 JSON이 이미 있으면: 그 JSON을 `docs/<도메인>.chartdb.json`에 두고 `chartdb.yml`을 지웁니다.
- `chartdb.yml`에만 배치가 남아 있으면: 이전 버전(`c3ab3cfa`)으로 `chartdbToJson`을 한 번 실행해 그 배치가 들어간
  JSON을 `docs/<도메인>.chartdb.json`에 만든 뒤 `chartdb.yml`을 지웁니다. 그다음부터는 그 JSON이 `-Pbase`입니다.

## 10. 콘솔 메시지 읽는 법

모든 줄은 `[chartdb]`로 시작합니다.

| 접두 | 뜻 | 조치 |
|---|---|---|
| `N table(s), …` | 변환한 개수 | |
| `wrote <파일>` | 쓴 파일 | |
| `note` | 변환기가 내린 결정. 예: `jsonb is not a type the DSL has; kept as a string with @columnDef` | 확인만 |
| `not carried into the blueprint (…)` | 다이어그램에는 있지만 blueprint에 넣지 않은 항목의 종류와 개수 | 확인만. JSON에 남아 있음 |
| `applied` | `-Pbase`로 고친 줄(YAML) 또는 고친 요소(JSON) | 확인 |
| `applied … renamed to …` | 이름 변경으로 찾은 것(9.2절). YAML에서 `(the field keeps its name: … is named elsewhere)`가 붙으면 이름은 두고 `@Column`/`@table`을 썼다는 뜻 | 의도한 이름 변경인지 확인 |
| `NOT APPLIED` / `DIFFERS` | 한 줄로 반영하지 못한 변경 / 반영 후에도 남은 차이(4.5절) | 직접 고침 |
| `WARN` | 입력에 문제가 있어 그 부분을 빼고 변환함. 예: 없는 테이블을 가리키는 관계 | 원본 다이어그램 수정 |
| `DSL` | 만든 blueprint를 ElastiCORE 로더가 읽으며 낸 메시지 | 비어 있어야 정상. 나오면 변환기 문제 |
| `LOST` | 왕복 후 달라진 값 | 비어 있어야 정상. 나오면 변환기 문제 |

`note` 중 하나는 기억해 둘 만합니다. 기본 키가 없는 뷰는 JPA 엔티티가 될 수 없어서 DSL에서 컬럼 하나에
`@id`를 붙입니다. `-Pbase`로 되돌릴 때 뷰의 키·NOT NULL·unique 차이는 바뀐 것으로 보지 않으므로 원래대로
(기본 키 없음) 남습니다.

## 11. 문제 해결

| 증상 | 원인과 해결 |
|---|---|
| `… already holds a domain. Pass --force=true …` | 대상 도메인이 이미 있습니다. 덮어쓸 것이면 `-Pforce=true`, 아니면 `-Pdomain`이나 `-Pblueprint`를 바꿉니다 |
| 콘솔의 한글이 깨져 보임 | Windows 콘솔 인코딩 문제입니다. 파일 내용은 UTF-8로 정상입니다. `chcp 65001` 후 실행하면 줄어듭니다 |
| ChartDB에서 불러왔는데 테이블 일부가 안 보임 | 스키마 필터에서 해당 스키마가 꺼져 있습니다. 모든 스키마를 선택합니다 |
| ChartDB가 “Error importing diagram”을 냄 | ChartDB JSON이 아니거나 손으로 고치다 형식이 깨진 파일입니다. `chartdbToJson`으로 다시 만듭니다 |
| 되돌린 JSON의 `id`가 원본과 다름 | `-Pbase` 없이 만들었기 때문입니다. `-Pbase`를 주면 기존 요소의 id가 유지되고, 새 요소만 새 id를 받습니다 |
| 자동 배치가 마음에 안 듦 | ChartDB에서 정리한 뒤 내보내고, 다음부터는 그 JSON을 `chartdbToJson -Pbase`로 씁니다 |
| 이전 버전의 `chartdb.yml`이 남아 있음 | 더 이상 쓰지 않습니다. 배치를 옮기는 방법은 9.4절 |
| 이름을 바꿨는데 삭제 + 추가로 나옴 | 이름이 너무 다르거나 컬럼도 많이 바뀌었거나, 비슷한 후보가 둘이라 추측하지 않은 경우입니다(9.2절). 이름만 먼저 바꿔 반영한 뒤 나머지를 고칩니다 |
| 다른 컬럼인데 이름 변경으로 나옴 | 같은 자리·같은 타입의 컬럼 하나를 지우고 하나를 추가하면 이름 변경으로 봅니다. 삭제와 추가를 따로 두 번 반영합니다 |
| `User`와 `user`가 둘 다 생김 | 대소문자를 적힌 그대로 비교합니다(9.3절). 한쪽 표기로 맞춥니다 |
| `docs/…chartdb.json`이 아닌 곳에 써짐 | `-Pjson`을 생략하면 blueprint의 프로젝트 기준 `docs/<도메인들을 -로 이은 이름>.chartdb.json`입니다(5.2절). 다른 경로는 `-Pjson`으로 줍니다 |
| 뷰의 SELECT 문이 안 넘어옴 | ChartDB 다이어그램 JSON에 뷰의 SQL이 없습니다. 변환 대상이 아닙니다 |
| `Unsupported class file major version` 등 Gradle 오류 | wrapper 버전을 확인합니다(2장) |

## 부록: Gradle 없이 실행

같은 기능을 Java 메인 클래스로 직접 실행할 수 있습니다. 클래스패스에는 이 모듈과 `elasticore-base`,
Jackson(databind, dataformat-yaml)이 필요합니다.

```
io.elasticore.chartdb.ChartDbConverter to-yaml [--json=…] --blueprint=… [--domain=…] [--package=…] [--expose=20] [--force=true]
io.elasticore.chartdb.ChartDbConverter to-yaml [--json=…] --base=<기존 blueprint> [to-json에 준 옵션] [--dryRun=true]
io.elasticore.chartdb.ChartDbConverter to-json --blueprint=… [--json=…] [--base[=<기존 JSON>]] [--database=postgresql|h2|oracle|sqlserver] [--name=…]
                                               [--architecture=layered|ddd|hexagonal[/kotlin]] [--comments=false|true|all]
                                               [--defaults=true] [--oracleVersion=23]
io.elasticore.chartdb.ChartDbConverter sync    --json=… --blueprint=… [to-json에 준 옵션] [--dryRun=true]
io.elasticore.chartdb.ChartDbConverter verify  --json=… [--work=build/chartdb-verify]
```

`--json`을 생략하면 `<프로젝트>/docs/<도메인>.chartdb.json`입니다. to-json의 값 없는 `--base=`는 그 `--json` 파일
자신이고, 아직 없으면 새로 그립니다.
