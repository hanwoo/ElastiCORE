# ElastiCORE 환경 설정 가이드 (env.yml)

`env.yml`은 ElastiCORE 도메인별 환경 설정 파일로, 코드 생성 모드, 프레임워크, 네임스페이스, 어노테이션 등을 정의한다.
각 도메인 디렉토리(`src/main/resources/blueprint/{domain}/`)에 위치하며, DSL 기반 모델링 전에 환경 정보를 기술한다. 모든 도메인이 함께 쓰는 설정은 `blueprint/env.yml` 에 한 번만 적을 수 있다 (1-1절, 3.1).
**동작:** 표시가 있는 절은 거기서만 동작합니다. **안 됨:** 은 그 밖에서 무엇이 되는지 적습니다 - 빌드 중단, 경고, 또는 생성 안 됨.

---

## 1. 기본 구조

```yaml
elasticore:
  enable: true
  config:
    domainName: myDomain        # 도메인명 (생성될 패키지와 파일명에 사용)
    framework: springboot3      # 프레임워크 (springboot3)
    mode: jpa                   # 생성 모드: jpa, mybatis, mongo, uml, dsl (쉼표로 복수 지정 가능)
    j2ee: 17                    # Jakarta EE 버전 (17 이상)
  namespace:
    entity: com.example.domain.entity
    dto: com.example.domain.dto
    repository: com.example.domain.repository
    service: com.example.domain.service
    control: com.example.domain.controller
```

**필수 설정 항목:**
- `domainName`: 도메인 식별자. 생성 코드의 패키지명과 API 경로에 사용
- `framework`: 대상 프레임워크 (`springboot3`)
- `mode`: 코드 생성 모드
- `j2ee`: Jakarta EE 버전 (`17` 이상, javax는 deprecated)

---

## 1-1. 모든 도메인이 함께 쓰는 설정: `blueprint/env.yml` (3.1)

`blueprint/` 바로 아래의 `env.yml` 에 도메인들이 함께 쓰는 설정을 두면, 각 도메인의 `env.yml` 은 다른 것만 적습니다.
이 파일이 있는 프로젝트만 영향을 받습니다: 없으면 모든 도메인을 지금까지처럼 읽습니다.

```
src/main/resources/blueprint/
  env.yml              <- 모든 도메인이 상속
  shop/env.yml         <- domainName 과 다른 것
  catalog/env.yml
```

```yaml
# blueprint/env.yml
elasticore:
  config:
    framework: springboot
    mode: jpa
    j2ee: jakarta
    apiPath: "/api/v1"
    annotations:
      genid: "genid(io.elasticore.springboot3.util.IdUtils.newId)"
  namespace:                       # 패턴: 이것만으로는 아무것도 생성하지 않음
    base: com.acme
    entity:      "{base}.domain.{domain}.entity"
    dto:         "{base}.domain.{domain}.dto"
    enumeration: "{base}.domain.{domain}.enums"
    repository:  "{base}.domain.{domain}.repository"
    service:     "{base}.domain.{domain}.service"
    control:     "{base}.domain.{domain}.control"
    port:        "{base}.domain.{domain}.port"
```

```yaml
# blueprint/catalog/env.yml: DTO·열거형·포트만 있는 도메인
elasticore:
  enable: true
  config:
    domainName: catalog
    table:
      prefix: cat_
  namespace:
    dto:
    enumeration:
    port:
```

**네임스페이스: 무엇을 생성할지는 도메인이, 패키지는 루트가 정합니다.**

| 도메인 `env.yml` 에 | 결과 |
|---|---|
| 키가 없음 (`port` 를 안 적음) | 생성 안 됨, 루트 파일이 없을 때와 같음 |
| 값 없는 키 (`port:`) | 생성, 루트의 패턴으로: `{base}` 는 루트의 `namespace.base`, `{domain}` 은 도메인의 `domainName` (없으면 폴더 이름) |
| 값 있는 키 (`port: com.x.port`) | 그 값 |
| 값 없는 키인데 루트에 그 패턴이 없음 | 경고 (`namespace.port has no value, and blueprint/env.yml has no pattern for it ...`); 생성 안 됨 |
| `namespace:` 절이 없음 | 아무것도 생성 안 됨 |

- `{domain}` 없는 루트 값도 됩니다: 모든 도메인이 함께 쓰는 패키지. 패턴은 `module://` 접두어로 시작할 수 있습니다 (8.2절).
- 도메인에 적은 `namespace: base: ...` 는 뜻이 그대로입니다 (8.0절): 그 base 아래 13개 키. 값 없이 (`base:`) 적으면 루트의 `base` 를 씁니다.
- **패키지가 패턴과 다른 도메인** (패턴은 `...enums` 인데 `...enumeration` 을 쓰는 도메인) 은 그 키를 값 없이 적는 순간 클래스가 패턴의 패키지로 옮겨집니다; 손으로 쓴 import 는 컴파일러가 찾아 줍니다. 패키지를 그대로 두려면 그 도메인 파일에 값을 적어 둔 채로 두세요.

**그 밖의 모든 키**
- 맵은 키 단위로 합쳐지고 도메인이 이깁니다: `config:`, `annotations:`, `interface:`, `table:`, ... 도메인은 어노테이션 항목을 더하거나, 이름으로 바꿉니다.
- 리스트 (`publisher.rules`, `publisher.suppress`, `context.uses`, ...) 는 도메인의 리스트로 통째로 바뀌고, 이어 붙지 않습니다: 자기 리스트를 적는 도메인은 전부를 적습니다.
- 도메인이 값 없이 적은 키는 루트의 값을 씁니다. 상속된 키를 지우는 문법은 없습니다: 도메인이 자기 값을 적습니다. 상속된 `annotations:` 항목은 모델이 쓰지 않으면 아무것도 생성하지 않습니다.
- `domainName` 과 `enable` 은 도메인마다 하나입니다. 루트 파일에 있으면 경고하고 무시합니다; 빌드는 계속됩니다.

**순서** - 루트 파일은 `env.yml` 의 아래 층입니다:

```
1. 도메인의 env.yml
2. blueprint/env.yml
3. 빌드 (elasticore { }, -Delasticore.*)
4. 기본값
```

빌드 설정이 도메인 `env.yml` 보다 이기는 키 (`springBoot`, 3-1절) 는 루트 파일보다도 이깁니다.

**결과 보기.** 빌드는 파일을 읽을 때 그것이 주는 양을 한 줄로 말합니다 - 위의 두 파일과 `shop` 도메인이면:

```text
[ElastiCORE] blueprint/env.yml: 13 settings inherited by 2 domains
```

`./gradlew elcore3 -PlistRules` 는 도메인마다 읽힌 설정을 나열하고, 루트 파일에서 온 것에 `*` 를 붙입니다 (위의 `catalog`, layered Java 빌드):

```text
[rules] catalog: jpa-springboot-v3
  settings (* from blueprint/env.yml):
    * config.framework = springboot
    * config.mode = jpa
    * config.j2ee = jakarta
    * config.apiPath = /api/v1
    * config.annotations.genid = genid(io.elasticore.springboot3.util.IdUtils.newId)
      config.domainName = catalog
      config.table.prefix = cat_
    * namespace.dto = com.acme.domain.catalog.dto
    * namespace.enumeration = com.acme.domain.catalog.enums
    * namespace.port = com.acme.domain.catalog.port
```

모든 읽는 곳이 이 파일을 같게 읽습니다: `elcore3` (룰 엔진), `elcore` 와 `output = 'v2'` (2.x 생성기), `@ElastiCore`
어노테이션 프로세서, 빌드의 GraphQL 연결 (루트 파일의 `graphql:` 이 켬), TypeScript 클라이언트 검사 (루트 파일이 바뀌면 생성된
클라이언트가 옛 모델의 것이 됨). 멀티 모듈 빌드 (`-Delasticore.modules`) 는 모듈마다 그 모듈의 `blueprint/` 에서 루트 파일 하나를 읽습니다.

**3.1 이전에는** `blueprint/env.yml` 을 읽지 않았습니다. 그런 파일이 남아 있는 프로젝트는 3.1부터 그것이 적용됩니다: 첫 빌드에 위의 줄이 보입니다.

---

## 2. 생성 모드 상세

### 2.1 JPA 모드 (기본)

```yaml
config:
  mode: jpa
```

**생성 항목:** Entity, DTO, SearchDTO, Repository, Service, Controller, Mapper

**table 설정:**
```yaml
config:
  table:
    prefix: "tbl_"        # 테이블명 접두사 (@Table(name="tbl_xxx"))
    autoJoin: true         # 자동 JOIN FETCH (기본값: false)
  tableSchema: "schema_a"   # DB 스키마 지정 (@Table(schema="schema_a")) - Since: 2.1.260409
```

- `prefix`: 엔티티의 `@Table` 어노테이션에 적용되는 테이블명 접두사
- `tableSchema`: 도메인 내 모든 엔티티에 `@Table(schema="...")` 적용. 엔티티별 `@schema` 어노테이션이 우선
- `autoJoin`:
  - `true`: 모든 엔티티 참조 필드에 대해 페이지 검색(`findBySearch`) 시 JOIN FETCH 자동 적용 (N+1 방지)
  - `false` (기본값): `@fetchjoin` 어노테이션이 명시된 필드에만 JOIN FETCH 적용

**`@fetchjoin` vs `autoJoin` 관계:**
- `@fetchjoin`은 필드 단위로 개별 지정하는 방식
- `autoJoin: true`는 도메인 전체에 일괄 적용하는 방식
- 두 방식은 동시에 사용 가능하며, `autoJoin: true`일 때 `@fetchjoin` 없는 필드도 모두 JOIN FETCH 대상이 됨

**JPA 추가 설정:**
```yaml
config:
  jpa:
    useQueryMethod: true   # Repository에 커스텀 쿼리 메서드 생성
```

### 2.2 Multi-Mode

```yaml
config:
  mode: jpa,uml    # JPA 코드 + Mermaid UML 다이어그램 동시 생성
```

쉼표로 구분하여 여러 모드를 동시 실행한다. 각 모드의 산출물이 모두 생성된다.

> **3.0 규칙 엔진(`elcore3` - 플러그인의 기본값)은 `jpa`, `mybatis`, `mongo` 코드를 씁니다**(`mongo` 는 레이어드
> Java 만 - 2.4 절). 셋 다 없는 도메인(`mode: uml` 단독 등)은 `elcore3` 가 아무 소스도 쓰지 않고 거절하므로, 그런
> 프로젝트는 `elasticore { output = 'v2' }` 로 2.x 생성기를 씁니다(빌드가 `elcore` 를 부름). 함께 적은 `uml`·`dsl` 은
> `elcore3` 가 쓰지 않고 경고만 냅니다 - 그 산출물은 `./gradlew elcore` 로 만듭니다. 저장 방식을 여럿 적으면(`jpa,mongo`)
> jpa, mybatis, mongo 순으로 앞의 것 하나를 씁니다(한 도메인은 한 저장 방식).

### 2.3 MyBatis 모드 (3.0)
> **동작:** v3, Java 와 Kotlin (layered, ddd, hexagonal) · **안 됨:** 2.x-compatible output (output = 'v2') (빌드 중단)

JPA 대신 MyBatis 로 저장하는 도메인. **모델(DSL)은 그대로이고 `mode` 한 단어만 바꿉니다.** Since: 3.0.261030-rc5

```yaml
config:
  mode: mybatis
```

**만들어지는 것** - DTO·검색 DTO·컨트롤러·접근 검사·매퍼(`<도메인>Mapper`)는 JPA 와 같고, 저장 쪽만 다릅니다.

| 파일 | 내용 |
|---|---|
| `<Entity>.java` (`.kt`) | 엔티티 - JPA 어노테이션이 없는 평범한 클래스. to-one 관계는 대상 클래스 그대로 (`Customer customer`) |
| `<Entity>Repository.java` (`.kt`) | MyBatis 매퍼 인터페이스 (`@Mapper`). 서비스가 `helper.getOrder()` (Kotlin 에서는 `helper.order`) 로 부르는 것 |
| `<Entity>Repository.xml` | 그 SQL - 같은 패키지 경로의 `src/main/resources` 아래 (MyBatis 가 저절로 찾는 곳) |
| `<Entity>CoreService.java` (`.kt`) | JPA 판과 **메서드 이름·시그니처가 같은** 서비스. 컨트롤러와 확장 서비스는 JPA 판 그대로 |
| `db/<domain>-schema.sql` | 테이블·외래키·`@Index` - H2 용. 프로젝트 DDL(9-1 절)이 켜져 있으면 그쪽 `db/schema-{db}.sql` 이 대신합니다 |

**Kotlin** (`elasticore { language = 'kotlin' }`) - 같은 도메인을 Kotlin 으로, layered·ddd·hexagonal 모두 만듭니다 (번들
`mybatis-springboot-kt`, `ddd-mybatis-springboot-kt`, `hexagonal-mybatis-springboot-kt` - Java 와 똑같이 `architecture`·`language`·`mode` 로
저절로 고릅니다. 도메인이 `jpa-springboot-kt`, `ddd-springboot-kt`, `hexagonal-springboot-kt` 를 적으면 MyBatis 판으로 읽습니다). 모델은
하나도 바뀌지 않습니다. XML·스키마·DDL 은 Java 판과 글자 하나까지 같습니다. 엔티티는 `var` 프로퍼티와 인자 없는 생성자를 가진 Kotlin 클래스이고,
MyBatis 가 그것을 채웁니다. 매퍼는 함수가 곧 SQL 문인 Kotlin 인터페이스입니다. MyBatis 는 인터페이스 자신의 함수만 실행하고, 인터페이스 안의
Kotlin 함수 본문은 (빌드가 `-Xjvm-default=all` 을 주지 않는 한) 그런 함수가 아니므로, Java 인터페이스가 `default` 메서드로 쓰는 것은 같은 파일의
**확장 함수**입니다 - `existsById`, 선언한 쿼리의 페이지(`findByStatus(status, pageable)`), `existsBy...`, 네이티브 쿼리 행을 통째로 다시 읽기.
`static` 으로 쓰는 것(`SORT_COLUMNS`, `hasCondition`, `orderBy`)은 인터페이스의 `companion object`(`@JvmStatic`)입니다. 생성 코드는 이것들을
import 합니다. 다른 패키지의 직접 쓴 코드는 확장 함수를 이름으로 import 합니다 (`import com.x.shop.infrastructure.persistence.existsById` - IDE 가
제안). 아웃박스 매퍼의 `save` 와 릴레이의 읽기도 확장 함수입니다. MyBatis 의 Kotlin 에서는 `testCode` 가 서비스 테스트를 쓰지 않습니다(한 번
알림 - 그 뼈대는 JPA 용). `elasticore-template-kt-mybatis`(`elasticore-template-mybatis` 의 상점과 멤버를 가진 애그리거트)와
`elasticore-template-kt-ddd-mybatis`(`elasticore-template-ddd-mybatis` 의 블루프린트와 테스트)가 H2 에서, CI 에서는 Oracle·PostgreSQL·SQL Server
에서 확인합니다. Since: 3.1

**DB 별 스키마** - PostgreSQL·Oracle·SQL Server 의 스키마와 마이그레이션은 프로젝트 DDL 이 씁니다(9-1 절, `elasticore { ddl {} }`).
타입은 그 DB 에서 Hibernate 가 고르는 것과 같습니다. 그래서 JPA 로 만든 테이블과 서로 읽을 수 있습니다.
생성되는 SQL 은 이름에 따옴표를 치지 않으므로, 어느 DB 의 예약어(`level`, `date`, `user`, `order` ...)인 테이블·컬럼 이름은
생성 때 경고합니다 - `@table`·`@column` 으로 다른 이름을 주세요.

| 모델 | H2 | PostgreSQL | Oracle (12c+) | SQL Server (2016+) |
|---|---|---|---|---|
| 생성 키 (`@sequence`) | `GENERATED BY DEFAULT AS IDENTITY` | 같음 | `GENERATED BY DEFAULT ON NULL AS IDENTITY` | `IDENTITY(1,1)` |
| `string(n)` | `VARCHAR(n)` | `VARCHAR(n)` | `VARCHAR2(n CHAR)` (4000 넘으면 `CLOB`) | `NVARCHAR(n)` (4000 넘으면 `NVARCHAR(MAX)`) |
| `text`·`clob` / `blob` | `CLOB` / `BLOB` | `TEXT` / `BYTEA` | `CLOB` / `BLOB` | `NVARCHAR(MAX)` / `VARBINARY(MAX)`. JPA 의 `clob` 은 Hibernate 매핑대로 `VARCHAR(MAX)` - 한글 등은 UTF-8 collation(2019+)으로 |
| `long` / `int` | `BIGINT` / `INTEGER` | 같음 | `NUMBER(19)` / `NUMBER(10)` | `BIGINT` / `INT` |
| `boolean` | `BOOLEAN` | `BOOLEAN` | `NUMBER(1)` | `BIT` |
| `decimal(p.s)`·`money(p.s)` | `DECIMAL(p,s)` | `NUMERIC(p,s)` | `NUMBER(p,s)` | `DECIMAL(p,s)` |
| `double` / `float` | `DOUBLE PRECISION` / `REAL` | 같음 | `BINARY_DOUBLE` / `BINARY_FLOAT` | `FLOAT(53)` / `REAL` |
| `datetime`·`timestamp` / `time` | `TIMESTAMP` / `TIME` | `TIMESTAMP(6)` / `TIME` | `TIMESTAMP(6)` / `DATE` | `DATETIME2(6)` / `TIME` |
| enum (`@db(code)`) | `VARCHAR(코드 길이)` | 같음 | `VARCHAR2(코드 길이 CHAR)` | `VARCHAR(코드 길이)` |

SQL Server 의 `UNIQUE` 는 NULL 을 하나만 받으므로, 값이 없어도 되는 `@unique` 컬럼은 `WHERE ... IS NOT NULL` 을 단
유일 인덱스로 씁니다(다른 DB 는 그대로 `UNIQUE`).

**XML 이 하는 일**

- **한 행 + to-one 관계**: 키를 가진 관계(`@ManyToOne` 등)는 모두 LEFT JOIN 으로 한 문장에 읽습니다(한 단계). 지연 로딩이
  없으므로 N+1 이 생기지 않습니다 - 페이지 검색은 count 와 본문, **두 문장**입니다. 조인한 행의 관계는 키만 옵니다.
- **검색**: 검색 DTO 의 조건(`@search`)마다 `<if>` 한 줄. 값이 있을 때만 적용되고, 빈 문자열은 조건이 아닙니다(JPA 와 같음).
  `eq`·`like`(대소문자 무시, 부분 일치)·`between`(From/To)·`>`·`>=`·`<`·`<=`·`!=`·`isnull`·`_%`(앞부분 일치)·`%_`(뒷부분 일치)
  를 씁니다. 값 하나인 필드의 `in` 은 JPA 처럼 같음 비교입니다.
- **정렬**: 엔티티의 속성(`amount`, `customer.name`)만 됩니다. 그 밖의 값은 400 - 요청의 글자가 SQL 에 들어가지 않습니다.
  정렬이 없으면 키 순서입니다.
- **페이지**: H2·MySQL·MariaDB·PostgreSQL 은 `LIMIT/OFFSET`, Oracle(12c+)·Tibero·SQL Server·DB2 는 `OFFSET ... FETCH`.
  런타임 라이브러리가 MyBatis 에 DB 종류를 알려 줍니다(`DatabaseIdProvider`) - 따로 설정할 것은 없습니다.
  (`OFFSET ... FETCH` 쪽은 H2 의 Oracle 모드에서 확인했습니다 - `elasticore-template-mybatis` 의 테스트.)
  이 DB 종류는 앱이 직접 쓴 매퍼에도 적용됩니다: `databaseId` 를 단 문장이 그 DB 에서 쓰이게 됩니다. 원치 않으면
  `elasticore.mybatis.database-id=false` - 그러면 생성된 매퍼는 `LIMIT/OFFSET` 으로 페이지를 나눕니다.
- **쓰기**: insert(DB 가 만든 키는 되돌려 받음), 모든 컬럼 update(`@updatable(false)` 컬럼은 빼고 - 처음 값 유지), 키로
  delete. `@jpa:Version` 이 있으면 같은 UPDATE 에서 비교하고 1 올립니다 - 낡은 버전은 409.
- **enum**: JPA 와 같은 값으로 저장합니다(`@db(code)` 면 코드 `N`, 아니면 이름). 두 방식이 같은 테이블을 읽을 수 있습니다.
- **Money·Quantity**: `money(10.2)` 는 금액(DECIMAL), `quantity` 는 개수(INTEGER) 한 컬럼 - JPA 변환기와 같은 값.
  런타임 라이브러리의 `MoneyTypeHandler`·`QuantityTypeHandler` 를 XML 이 이름으로 씁니다.
- **값 객체(`@embeddable` + `@Embedded`)**: 그 필드들이 행의 컬럼입니다(JPA 처럼 각자의 컬럼 이름, `@embedded(work)` 면
  `work_street` 처럼 앞에 붙임). 행과 조인한 행 모두에서 읽고, 모든 컬럼이 비면 값은 null 입니다. 정렬·검색은
  `homeAddress.city` 처럼 씁니다. 값이 선택(`!` 없음)이면 그 컬럼은 모두 NULL 을 허용합니다.
  **DTO 가 값 객체를 그대로 싣습니다** (`CustomerDTO.homeAddress`) - 주소를 보내고 받을 수 있게. (JPA 레이어드 DTO 는 싣지
  않습니다.)
- **컬렉션 관계** (`lines: List<OrderLine> @OneToMany(mappedBy="order")`): 대상의 관계 필드(`order`)로 읽습니다.
  - **읽기**: 한 행이든 한 페이지든, 컬렉션마다 **한 문장**으로 그 행들 키의 `IN (...)` 을 읽어 나눠 줍니다(키 500 개씩 -
    Oracle 의 IN 한도). 주문 한 페이지와 주문줄은 세 문장입니다. 순서는 대상의 키 순서입니다.
  - **애그리거트의 멤버**(서비스·API 가 없는 `OrderLine` 처럼 `@root` 아닌 엔티티)는 루트와 함께 씁니다: 루트 DTO 가
    `@dtype(List<OrderLineDTO>)` 로 줄을 싣고(`@Valid` - 줄의 `@min(1)` 도 검사), 저장할 때 함께 insert, 수정 요청에 줄이
    있으면 이전 줄을 지우고 새로 씀, 루트를 지우면 줄을 먼저 지웁니다(JPA 의 cascade·orphanRemoval). 멤버는 서비스 없이
    매퍼(`OrderLineRepository`)만 생성됩니다. 줄을 바꾸는 수정은 줄을 새로 쓰므로, DB 가 만드는 줄 키는 매번 새 값입니다
    (다른 테이블이 줄 키를 가리키면 그 수정은 409). `lines: []` 는 줄을 모두 지웁니다(검증이 허락할 때).
    멤버 안의 컬렉션(줄의 하위 목록)은 거절합니다 - 루트는 한 단계까지 씁니다.
  - 다른 루트의 컬렉션(`Category.products`)은 읽기만 합니다 - 그 행은 자기 서비스로 씁니다. 애그리거트 안이라도
    자기 서비스(`@expose`·`@service`)가 있는 엔티티는 그쪽으로만 씁니다.
  - 큰 값(`text`·`clob`·`blob`, 4000 자 넘는 문자열)은 정렬 목록에 없고, 검색은 `like`·앞부분·뒷부분 일치만 됩니다
    (Oracle 은 CLOB 을 비교·정렬하지 못합니다).
  - `mappedBy` 가 없는 컬렉션(JPA 의 조인 테이블)·`@ManyToMany`·값 컬렉션은 거절합니다.
- **id 로 가리키는 관계** (`@joinBy`): `customerId: long` 과 `customer: Customer @ManyToOne @joinBy(customerId)` 처럼
  행이 id 를 값으로 갖고 관계는 그 컬럼으로 조인만 합니다. 쓰는 것은 id 입니다. `@owner(customerId)` 를 레이어드에서
  쓸 때의 모양입니다(헥사고날은 이 둘을 저절로 만듭니다).

- **1:1 관계의 반대편** (`customer: Customer @OneToOne(mappedBy="vipProfile")`): 키는 상대 행(`Customer.vipProfile`)에
  하나만 있고, 이쪽은 그 컬럼으로 조인해 읽기만 합니다(JPA 처럼 컬럼 하나).
- **`@abstract` 부모 (`@extend(AuditEntity)`)**: 부모의 필드가 행의 컬럼입니다(JPA 의 `@MappedSuperclass`). 감사 필드를
  모아 둔 부모가 이 모양입니다. `@abstract` 가 아닌 부모(테이블 상속)는 거절합니다. Since: 3.0.261030-rc6

**JPA 가 대신 해 주던 것을 서비스가 합니다**: `@genid` 키 만들기, `@jpa:CreatedDate`·`@jpa:LastModifiedDate` 시각 찍기,
`@jpa:CreatedBy`·`@jpa:LastModifiedBy` 에 쓴 사람 넣기 - 앱의 `AuditorAware` 빈이 말하는 사람(JPA 감사가 묻는 그 빈.
없으면 null). Since: 3.0.261030-rc6

**repository.yml 의 쿼리** - 매퍼 인터페이스에 DSL 이 적은 이름·시그니처 그대로 생기고, XML 에 그 문장이 생깁니다.
Since: 3.0.261030-rc6
- **이름으로 읽는 쿼리**(`query` 없음): Spring Data 처럼 이름을 읽습니다 - `find·count·exists·delete` + `By`, `First/TopN`,
  `Distinct`, `And`·`Or`, `Is·Not·LessThan(Equal)·GreaterThan(Equal)·Before·After·Between·IsNull·IsNotNull·Like·NotLike·
  StartingWith·EndingWith·Containing·NotContaining·In·NotIn·True·False·IgnoreCase·AllIgnoreCase`, `OrderBy...Asc/Desc`.
  속성은 행·값 객체·조인한 행의 것(`findByCustomerName` 은 `customer.name`). `pageable: true` 면 `Page` 를 count 와 한 페이지로.
  `findAllByOrderBySkuDesc` 처럼 조건 없이 순서만 적어도 됩니다. `Containing`·`StartingWith`·`EndingWith` 는 값의 `%`·`_` 를
  글자 그대로 찾고(JPA 처럼), 빈 목록의 `In` 은 행이 없고 `NotIn` 은 모든 행입니다. `Stream` 은 거절(`List` 로).
  도메인 규칙(DDD·헥사고날)의 루트에서 `deleteBy...` 는 행을 읽어 하나씩 지웁니다(아래 표).
- **`nativeQuery: true` 인 SQL**: 적은 그대로 실행하고 `:name`(또는 `?1`)을 그 파라미터로 묶습니다. 엔티티를 답하면 키로
  다시 읽어 조인한 행까지 채우고(쿼리가 준 순서대로), DTO 를 답하면 컬럼 별칭으로 채웁니다(`AS customerId`).
  `UPDATE`·`DELETE`·`INSERT` 는 바뀐 행 수를 답합니다.
- **JPQL**(`nativeQuery` 없이 `query` 를 적은 것)은 거절합니다 - MyBatis 는 SQL 을 실행합니다. `nativeQuery: true` 와 DB 의 SQL 로.

**dbms 포트** (`port: ... meta: dbms`) - MyBatis 도메인에서는 포트도 MyBatis 로 생성합니다: 포트의 SQL 을 담은 매퍼
(`<Port>Mapper` + XML)와 포트를 구현하는 어댑터(`<Port>Adapter`, 빈)가 `infrastructure.persistence`(없으면 repository 패키지)에
생깁니다 - 런타임 프록시 대신. SQL 은 포트 DSL 에 적은 그대로이고, `:name` 은 `#{}`, 줄 끝의 `/* if:name */` 는 `<if>`(값이 있을
때 - 빈 문자열은 없음), 블록 `/* if:name */ ... /* if-end */` 도 같습니다. 블록 안에 블록과 조건 줄을 둘 수 있습니다:
`/* if-end */` 는 열린 블록 중 가장 안쪽 것을 닫습니다(런타임과 같음). 결과는 런타임과 같은 규칙으로 바꿉니다(컬럼 별칭을
camelCase 로 DTO 에, 값 하나면 첫 컬럼 - NULL 이면 null, 모든 컬럼이 NULL 인 행은 필드가 모두 null 인 DTO, `Map` 에는
모든 컬럼이 - NULL 이면 null 로 - 들어감. 이것은 MyBatis Spring Boot starter 가 적용하는 런타임 라이브러리의
`PortRowColumns` 가 합니다). `/* if:` 에 식(JEXL - `input.x > 3`)을 쓴 포트는 거절합니다 - 이름 하나로. 답이 없는(`void`) 메서드는 문장만 실행합니다.
페이지는 count 와 한 페이지입니다. count 는 SQL 의 마지막 `ORDER BY` 를 빼고 셉니다(SQL Server 는 파생 테이블 안의
`ORDER BY` 를 받지 않음) - 뒤에 `LIMIT`·`OFFSET`·`FETCH` 가 있으면 그대로 둡니다. 페이지는 입력의 것, 또는 `Pageable`
파라미터의 것입니다(`customersByPage(String lastName, Pageable pageable)`. 포트 인터페이스가 import 합니다). 호출의 정렬 -
입력의 `sortCode`·`sortColumn`, 없으면 `Pageable`(또는 `Sort`) 파라미터의 `Sort`, sortCode 처럼 검사 - 은 SQL 자신의
`ORDER BY` 맨 앞에 들어가고(SQL 의 항목은 동점 정리용으로 뒤에 남음), SQL 에 `ORDER BY` 가 없거나 `/* if: */` 가 그것을
빼면 그 자리의 `ORDER BY` 가 됩니다. 순서가 전혀 없는 페이지는 SQL Server 에서 `ORDER BY (SELECT NULL)` 로 자릅니다(순서
없이는 페이지를 자르지 않음) - `ORDER BY` 가 조건이 거짓인 `/* if: */` 줄·블록 안에 있을 때도 그렇습니다.
Since: 3.0.261030-rc6 (블록 안의 블록, `Pageable` 과 그 `Sort`, `/* if: */` 안의 `ORDER BY`, 맵의 NULL 컬럼: 3.0.261112-rc12)

JPA 가 없는 앱(MyBatis 만 쓰는 앱)에서 런타임 프록시로 남는 dbms 포트는 JDBC 로 실행됩니다(`JdbcDbmsGateway` - 런타임
라이브러리가 저절로 등록). 그런 포트의 JPQL 은 거절됩니다.

**테이블·컬럼 이름은 JPA 와 같습니다** - `@table`·`table.prefix`·`@column`, 없으면 이름을 snake case 로,
관계 컬럼은 `필드_대상키`(`customer_customer_id`). JPA 로 쓰던 테이블을 그대로 읽습니다.

**빌드** - JPA 대신 MyBatis 와 Spring Data 의 페이지 타입을 둡니다.

```gradle
dependencies {
    implementation 'org.mybatis.spring.boot:mybatis-spring-boot-starter:3.0.5'   // Spring Boot 4: 4.0.0
    implementation 'org.springframework.data:spring-data-commons'                // Page, Pageable, Sort
    // spring-boot-starter-data-jpa 는 필요 없습니다
}
```

```properties
# 생성된 스키마로 테이블 만들기 (H2 등 임베디드 DB 는 기본으로 실행, 그 밖에는 spring.sql.init.mode=always)
spring.sql.init.schema-locations=classpath:db/shop-schema.sql      # 프로젝트 DDL 이면 classpath:db/schema-h2.sql
# PostgreSQL / Oracle / SQL Server 면 프로젝트 DDL(9-1 절)이 쓴 그 DB 의 파일, 또는 Flyway 마이그레이션
# spring.sql.init.schema-locations=classpath:db/schema-oracle.sql
```

DB 는 `elasticore-sample-petstore-mybatis`(펫스토어 전체)와 `elasticore-template-mybatis`(모든 검색 조건·모든 컬럼 타입)의
테스트가 H2 와 실제 Oracle 23 Free·PostgreSQL 16·SQL Server 2022 에서 확인합니다(CI 의 "Oracle, PostgreSQL and
SQL Server").

**직접 쓰는 쿼리**: 생성된 XML 의 문장을 고쳐도 됩니다(힌트, 조건, 정렬 ...) - 모델이 바뀌어도 고친 내용은 남습니다(9-2
생성 파일 병합). **새 문장**은 매퍼 인터페이스와 XML 을 하나 더 만들어(`OrderQueryMapper` + `OrderQueryMapper.xml`) 확장
서비스(`OrderService`)에서 씁니다 - 생성된 XML 과 매퍼 인터페이스에 문장과 메서드를 더해도 병합으로 남지만, 그러면
모델이 바뀔 때마다 생성 코드와 같은 자리에서 합쳐야 해 충돌할 곳이 늘어납니다.

**아직 거절하는 것** (조용히 빠뜨리지 않고 빌드가 멈춥니다):
- `mappedBy` 없는 컬렉션, `@ManyToMany`, 값 컬렉션(`List<String>`, `string[]`), 다른 도메인 엔티티의 컬렉션
- 값 객체 안의 값 객체·관계, 키 두 개 이상(`@IdClass`), `@abstract` 가 아닌 부모(테이블 상속),
  JDBC 타입이 없는 타입(`UUID` 등), 행의 값 필드를 가리키지 않는 `@joinBy`, 상대가 키를 갖지 않는 `@OneToOne(mappedBy)`
- 시퀀스·UUID 로 만드는 키(`@sequence(SEQUENCE)` 등 - IDENTITY 만), 키가 아닌 `@sequence`
- 시각 타입이 아닌 `@jpa:CreatedDate`, `@audited`(행의 이력은 Hibernate Envers 의 것 - MyBatis 의 쓰기는 이력을 남기지 않음)
- 조인한 행보다 먼 검색 경로(`@ref(shop.region.name)`) - 빼면 조건부 수정·삭제가 모든 행에 미치므로
- repository.yml 의 JPQL, 이름이 쿼리로 읽히지 않는 메서드, `Stream` 을 답하는 메서드, 레이어드에서 멤버가 있는 루트의
  `deleteBy...`(멤버를 남김 - 도메인 규칙에서는 하나씩 지움), 조건이 없는 `deleteBy`·`existsBy`
- 레이어드에서 루트가 to-one 관계(`@OneToOne`·`@ManyToOne` + `@cascade`)로 갖는 서비스 없는 멤버 - 레이어드 서비스는 그것을
  쓰지 않습니다. 그 엔티티에 서비스를 주거나 도메인 규칙(`architecture = 'ddd'`·`'hexagonal'`)으로
- 도메인 규칙의 룰셋을 직접 고르면서 `mybatis-ddd` 를 빠뜨린 `publisher.rules`
- JPA 도메인의 엔티티가 MyBatis 도메인의 엔티티를 가리키는 것(반대는 됨), 2.x 코드를 지키는 도메인과 같은 프로젝트,
  Java 빌드가 `publisher.rules` 에 Kotlin MyBatis 번들(`mybatis-springboot-kt`)을 적은 것, Kotlin 빌드가 Java 번들을 적은 것

#### DDD·헥사고날 (`architecture = 'ddd'`·`'hexagonal'` + `mode: mybatis`)

도메인 모델과 헥사고날도 MyBatis 로 생성합니다(묶음 `ddd-mybatis-springboot`·`hexagonal-mybatis-springboot` - 빌드의
`architecture` 와 `mode` 로 저절로 고름. 도메인 env.yml 의 `publisher.rules` 에 `ddd-springboot`·`hexagonal-springboot` 를
적어도 MyBatis 판으로 읽습니다). Since: 3.0.261030-rc6

모델은 JPA 판과 같고, 만들어지는 것도 같습니다 - 루트와 `<Root>Base`, 멤버, 값 객체, 도메인 이벤트, 불변식, 팩토리,
명령(`commands:`), 생명주기(`states:`), `@snapshot`·`@compute`, 포트
(`<Root>RepositoryPort`·`<Root>QueryPort`·`<Root>UseCase`), 아웃박스, 아키텍처 테스트. 도메인(`domain.model`)에는 JPA·Spring
Data 의 이름이 하나도 없습니다(JPA 판은 `mapping: xml` 로 얻는 것을 여기서는 그대로).

다른 것은 **저장소 어댑터**(`<Root>RepositoryAdapter`)입니다. JPA 가 스스로 하던 일을 어댑터가 한 줄씩 합니다:

| JPA 가 하던 것 | MyBatis 어댑터 |
|---|---|
| `save()` 가 새 행인지 판단 | 버전이 없으면(또는 키가 없으면) INSERT, 아니면 UPDATE |
| 변경 감지·`@Version` | 모든 컬럼 UPDATE + 같은 문장에서 버전 비교·증가(낡으면 409), 메모리의 버전도 올림 - 루트도 멤버도 |
| 멤버 cascade·orphanRemoval | 저장된 멤버 행과 비교 - 빠진 것 DELETE, 남은 것 UPDATE, 새것 INSERT (멤버 키가 유지됨) |
| to-one 멤버 cascade (`@OneToOne @cascade` 등) | 루트보다 먼저 INSERT/UPDATE(루트가 키를 가짐), 바뀌거나 빠진 이전 멤버 DELETE(저장된 행을 세션 캐시를 비우고 읽어 비교) |
| `delete()` | 낡은 버전이면 아무것도 지우기 전에 409(`SELECT ... FOR UPDATE`, SQL Server 는 `UPDLOCK` 으로 트랜잭션 끝까지 행을 잠금 - SQL Server 는 페이징처럼 MyBatis 의 database id 로 구분 - `useAffectedRows=true` 인 MySQL 처럼 바뀐 행만 세는 DB 에서도 같음), 멤버 컬렉션 → 행 → to-one 멤버(저장된 것과 메모리의 것) 순서로 DELETE, 그 사이 발생한 이벤트 발행 |
| 파생 `deleteBy...` | 조건의 행을 읽어 하나씩 `delete()` 처럼 지움(삭제 가드·멤버) - Spring Data JPA 의 파생 삭제처럼 |
| `@PrePersist`·`@PreUpdate`(불변식)·`@PreRemove`·`@PostLoad`·`@PostPersist` | 루트가 구현하는 `io.elasticore.springboot3.domain.Lifecycle` 의 같은 순간을 어댑터가 부름 |
| `@DomainEvents` 발행 | 저장·삭제 뒤 `ApplicationEventPublisher` 로 발행하고 비움(한 번만) |
| `@CreatedDate`·`@CreatedBy` 등 감사 | 저장 때 시각과 `AuditorAware` 의 사람을 넣음 - 멤버의 것도(멤버만 감사 필드를 가져도) |
| 영속성 컨텍스트(같은 트랜잭션에선 같은 객체) | MyBatis 세션은 쓰기가 없는 동안 같은 조회에 같은 객체를 돌려줌(쓰기 뒤에는 새 객체) - 어댑터는 트랜잭션에서 처음 본 행만 컬렉션을 채우고 `afterLoad`(메모리의 변경을 덮지 않음) |
| `EntityManager.find` (참조 검사·`@snapshot`) | 어댑터가 `Lookup.Source` - 런타임이 등록하는 `Lookup` 빈이 타입별로 찾아 줌(JPA 도메인의 루트는 앱의 `EntityManager` 로) |
| 지연 로딩 | 없음 - 행은 조인한 행과 함께, 컬렉션은 페이지 단위로 한 문장씩 읽음 |

애플리케이션 서비스는 포트만 받습니다(`<Root>RepositoryPort`, `<Root>QueryPort`, `Lookup`) - 확장 서비스의 생성자도
그 셋입니다. 검색 포트는 `Specification` 대신 검색 DTO 를 받습니다(`findAll(OrderSrchDTO, owner, Pageable)`).
애그리거트의 멤버는 `@service` 를 적어도 자기 서비스가 없고 루트가 씁니다 - `@aggregate(Order)` 로 적은 것도, 모델이
멤버로 만든 것(`@cascade` 로 들고 있거나 `@root` 의 `@OneToMany(mappedBy=...)` 가 가진 것)도. 매퍼(`<Member>Repository`)만
생기며, 그것을 부르는 것은 루트의 어댑터뿐입니다.

`publisher.rules` 로 룰셋을 직접 고르면 `ddd-*`·`hex-*` 와 함께 `mybatis-ddd` 를 적어야 합니다(JPA 콜백을 `Lifecycle` 로
옮기는 룰셋) - 빠지면 이유를 밝혀 멈춥니다. 묶음(`ddd-springboot`·`hexagonal-springboot`)을 적으면 저절로 들어갑니다.

아웃박스(`outbox: true`)는 MyBatis 매퍼로 쓰고, 릴레이는 DB 마다의 잠금으로 다음 행을 가져갑니다 - PostgreSQL·Oracle
`FOR UPDATE SKIP LOCKED`, SQL Server `UPDLOCK, READPAST`, H2 `FOR UPDATE`. 테이블은 프로젝트 DDL 에 들어갑니다.

`elasticore-template-ddd-mybatis` 가 `elasticore-template-ddd` 의 모델과 테스트를 MyBatis 위에서 돌립니다(H2, 그리고 CI 의
Oracle·PostgreSQL·SQL Server).

`@formula` 필드는 엔티티에 남지만 MyBatis 가 읽지 않아 값이 null 이고, 검색 조건에서도 빠집니다(경고).

### 2.4 MongoDB 모드
> **동작:** v3 레이어드·ddd·hexagonal - Java·Kotlin (Spring Boot 3 에서 실행 확인); 2.x generator (레이어드) · **안 됨:** 단독(standalone) 서버에서 `outbox: true` (MongoDB 트랜잭션은 레플리카 셋이 필요 - 쓰기가 실패)

MongoDB 에 저장하는 도메인. **모델(DSL)은 그대로이고 `mode` 한 단어만 바꿉니다.** Since: 3.0.261119

```yaml
config:
  mode: mongo
```

**생성되는 것** - DTO, 검색 DTO, 컨트롤러, 접근 검사, `@deleted`, API 오류 응답, 매퍼는 JPA 와 같습니다. 저장 쪽만
다르고, 프로젝트는 JPA 대신 `spring-boot-starter-data-mongodb` 를 선언합니다.

| 파일 | 내용 |
|---|---|
| `<Entity>.java` | `@Document(collection = "<테이블 이름>")`, `@Id`, `@Version`, `@CreatedDate`..., `@unique` 는 `@Indexed(unique = true, sparse = true)`, `@index` 는 `@CompoundIndex`, `@Field` 는 이름을 준 `@column` 에만 |
| `<Entity>Repository.java` | `extends MongoRepository<Entity, Id>` 와 검색: `criteria(searchDTO, owner)`, `hasCondition`, `sort` (`SORT_FIELDS` 만) |
| `<Entity>CoreService.java` | JPA 판과 **메서드 이름·시그니처가 같은** 서비스. 저장소와 `MongoTemplate` 위에서 동작(검색은 Criteria 의 `Query`, 페이지) |

**Kotlin 으로** (`language = 'kotlin'`, 3.0.261121 부터) 같은 파일이 `.kt` 로 나옵니다: 엔티티는 같은 애노테이션을 단 `var` 프로퍼티의 클래스, 저장소의 검색은 `companion object` (`@JvmStatic` 이라 `OrderRepository.criteria(...)` 를 Java 와 Kotlin 에서 똑같이 부름), 번들은 `mongo-springboot-kt`. 참조는 참조 대상 클래스의 프록시로 지연 로딩되는데 Kotlin 클래스는 final 이므로, Kotlin JPA 프로젝트가 `@Entity` 를 여는 것처럼 `build.gradle` 에서 문서를 엽니다:

```groovy
plugins { id 'org.jetbrains.kotlin.plugin.allopen' version '<사용하는 Kotlin 버전>' }
allOpen { annotation 'org.springframework.data.mongodb.core.mapping.Document' }
```

**모델이 저장되는 모양**

| DSL | 문서 안 |
|---|---|
| `@expose` / `@service` / `@repository` 가 있는 엔티티 | 자기 컬렉션 |
| `customer: Customer @ManyToOne` (Customer 는 자기 컬렉션) | 고객의 id, 읽을 때 지연 로딩 (`@DocumentReference(lazy = true)`) |
| `lines: List<OrderLine> @OneToMany(mappedBy=...)` (OrderLine 은 서비스 없음) | 주문 문서 안의 라인; 되돌아가는 관계(`order`)는 저장 안 함 (`@Transient`) |
| 관계의 반대쪽(자기 컬렉션으로의 `mappedBy`), `@joinBy`, `@formula` | 저장 안 함 (`@Transient`) |
| `@embeddable` 값 | 중첩 문서 |
| `@db(code)` enum, `money`, `quantity` | JPA 변환기가 쓰는 값 (`AttributeValueConverter`) - `NEW` 가 아니라 코드 `"N"` |
| `decimal` | `Decimal128` - 숫자로 비교·정렬 |
| `long @sequence` | `elasticore_sequences` 컬렉션의 번호(`MongoSequences`, `$inc`), 1 부터 - 멤버도 |

검색 조건: `eq`, `!=`, `>` `>=` `<` `<=`, `between`, `in`, `isnull`, 텍스트(`like`, 접두, 접미, 대소문자 무시)는 값의
문자를 이스케이프한 정규식. 검색 경로는 문서의 값, 임베디드 값의 값, 참조의 id(`customer.customerId`)까지이고 그보다
먼 것(`customer.name`)은 빌드를 멈춥니다.
문서에 저장하지 않는 관계 - 일대일의 반대쪽(`mappedBy`) - 의 id 는 검색 DTO 가
여전히 펼치지만(`cardCardId`) 검색에서 빠지고, 그 값을 보낸 요청은 400 으로 거절됩니다.
그 관계에 `@search` 를 직접 쓴 경우에만 빌드가 경고합니다.

인덱스는 `spring.data.mongodb.auto-index-creation=true` 일 때만 만들어집니다(Spring Data 기본값은 off).
쓰기는 문서 하나 단위이고 여러 문서를 묶는 트랜잭션은 없습니다(일괄 수정은 문서를 하나씩). 아래의 경우만 예외입니다.

**ddd 와 hexagonal** (3.1 부터): `mode: mongo` 에 `architecture = 'ddd'` 또는 `'hexagonal'` 이면 Spring Data MongoDB 위에
도메인 모델을 씁니다 (번들 `ddd-mongo-springboot`, `hexagonal-mongo-springboot`, Kotlin 은 `-kt`). DSL 은 JPA 와 같습니다:
행위 클래스, 저장소 포트와 조회 포트, `@invariant`, `@event`, `@factory`, `commands:`, `states:`, `@snapshot`.
- 애그리거트의 멤버(`@aggregate(Order)`, 루트의 `@OneToMany`, cascade 된 `@OneToOne`)는 `@service` 가 있어도 루트 문서 안의
  중첩 문서입니다: 자기 컬렉션·저장소·API 가 없습니다. 루트가 문서 하나이므로 그 저장은 그 자체로 원자적입니다.
- 저장소 어댑터(`<Root>RepositoryAdapter`, `MongoRepository` 와 `MongoTemplate` 위)가 JPA 가 스스로 하던 일을 합니다:
  insert·update 전 불변식, 삭제 가드, 루트와 새 멤버의 키(`@sequence`, `@genid`), 생성·수정 시각, 버전 비교(409),
  문서를 쓴 뒤 도메인 이벤트 발행.
- id 로 가리키는 다른 애그리거트(`customerId`)는 id 만 저장하고, 객체(`order.customer`)는 그 id 로 문서와 함께 읽습니다
  (`@DocumentReference(lookup = ...)`, Java 는 지연 로딩, Kotlin 은 바로 - 문서마다 읽기 한 번 더). 쓰지는 않으며,
  DTO 의 `@ref(customer.firstName)` 도 채워집니다.
- 조회 포트는 MyBatis 처럼 검색 DTO 를 받습니다. 저장소 DSL 의 쿼리(`repository.yml`)는 쓰지 않습니다 (경고).
- `outbox: true`: 서비스의 쓰기와 커맨드가 도메인 자신의 매니저(`<domain>MongoTransactionManager`, 생성된
  `<Domain>OutboxTransactions` 가 선언)로 MongoDB 트랜잭션에서 돌아, 이벤트는 변경과 함께 기록되거나 아예 안 됩니다.
  **MongoDB 트랜잭션은 레플리카 셋이 필요합니다** (MongoDB 4.4 이상) - `--replSet` 으로 띄운 노드 하나면 충분하고, 단독
  서버에서는 쓰기가 실패하며 애플리케이션이 시작할 때 경고합니다. 릴레이는 인스턴스 하나에서 돌리세요: MongoDB 에는
  건너뛸 행 잠금이 없습니다. JPA·MyBatis 도메인이 함께 있으면 그 저장소의 트랜잭션 매니저를 직접 선언하세요(`@Primary`):
  이 매니저가 있으면 Spring Boot 가 그것을 만들지 않습니다 (시작할 때 경고).
- outbox 가 없으면 트랜잭션도 없습니다: `@TransactionalEventListener` 는 `fallbackExecution = true` 일 때만 이벤트를 듣습니다.
`elasticore-template-ddd-mongo`(Java)와 `elasticore-template-kt-ddd-mongo`(Kotlin)가 이렇게 상점과 청구 도메인을 생성하고
레플리카 셋(Testcontainers)에서 API 를 돌립니다.

**아직 안 됨** (빌드 중단, 또는 적은 대로): 복합 키; `@abstract(entity)` 계층;
`@ManyToMany`; `mappedBy` 없는 다른 컬렉션 문서의 컬렉션; `@count`, `@onDelete`; DDL (쓰지 않음).
`elasticore-template-mongo` 가 상점을 생성·컴파일하고 실제 MongoDB(Testcontainers)에서 API 를 돌립니다.
`elasticore-template-kt-mongo` 는 같은 일을 Kotlin 으로, 같은 테스트로 합니다.

### 2.5 UML 모드
> **동작:** 2.x generator · **안 됨:** v3 에서 `jpa`·`mybatis` 와 함께 (경고); v3 에서 단독 (빌드 중단)

```yaml
config:
  mode: uml
```

**생성 항목:** Mermaid 다이어그램, 엔티티 관계도 HTML 문서

### 2.6 DSL 모드
> **동작:** 2.x generator · **안 됨:** v3 에서 `jpa`·`mybatis` 와 함께 (경고); v3 에서 단독 (빌드 중단)

```yaml
config:
  mode: dsl
```

**생성 항목:** DSL 전용 코드 산출물 (JPA 없이 모델 정의만 사용하는 경우)

---

## 3. supportAI (제거됨)

`supportAI`는 확장 서비스(`XxxService`)를 Spring AI 도구(`@Tool`)로 생성하던 설정입니다. 제거되었습니다: 설정은 무시되고, 서비스는 도구 없이 생성되며, `supportAI: true`를 만나면 생성할 때 경고가 출력됩니다. `env.yml`에서 이 줄을 빼 주세요.

- 이유: 도구는 에이전트가 이미 호출할 수 있는 REST API를 반복했고(대신 OpenAPI 문서를 주세요), 엔티티마다 도구가 십여 개씩 늘었으며, 조건 삭제를 모델에게 맡기게 했습니다.
- 이전 버전이 도구를 넣어 생성한 서비스, 3.0 코드(`elcore3`)일 때: 손대지 않은 파일은 도구 없이 다시 생성됩니다. 고친 파일은 도구 메서드만 빠지고, 고친 줄과 겹치지 않으면 고친 내용이 남습니다(`MERGED(your edits kept)`, 9-2). 새 파일에는 다른 확장 서비스와 같이 `@Primary`가 없습니다.
- 2.x 코드(`output = 'v2'`, `-Pv2`, `merge = false`)에서는 서비스가 한 번만 생성되고 다시 쓰이지 않으므로 도구가 남습니다. `KEPT(yours ...)`나 `SKIP(user-owned)`로 남은 파일도 같습니다. Spring AI 의존성을 빼기 전에 `@Tool` 메서드를 직접 지우세요(다시 생성하려면 파일을 지우세요) - 또는 필요한 것은 그 의존성과 함께 직접 작성한 코드로 남겨 두세요.

---

## 3-1. Spring Boot 4 (ElastiCORE 3.0)

ElastiCORE **3.0**은 Spring Boot 3과 4 둘 다 지원합니다. 2.2는 Spring Boot 3만 지원합니다.
확인한 버전: Spring Boot 4.0.10, Hibernate 7.2, Spring Data JPA 4.0, Jackson 3.1.

> **Spring Boot 3 의 Spring Framework.** `elasticore-springboot3` 은 마지막 Boot 3 릴리스인 Spring Boot 3.5.16, 곧
> Spring Framework 6.2.19 로 빌드합니다. 6.2.19 이후의 6.2 릴리스는 Spring 의 상용 지원으로만 나옵니다. 6.2.19 에 보고된
> CVE(spring-web 의 CVE-2026-59281, spring-webflux·spring-webmvc 권고)의 오픈소스 수정은 Spring Boot 4 와 함께 오는
> 7.0.9 입니다. 라이브러리가 Spring 웹 스택에서 직접 부르는 것은 `WebClient`(HTTP 포트)뿐입니다: 자기 WebFlux·MVC
> 엔드포인트를 두지 않고, 바인딩 오류를 HTML 로 그리지 않습니다.
> 실제로 도는 Spring 버전은 애플리케이션 자신의 Spring Boot BOM 이 정합니다 - 그 수정이 필요하면
> Spring Boot 4(`elasticore-springboot4`)나 상용 지원 6.2 로 옮기십시오.

### 프로젝트에서 바꿀 것

```gradle
plugins {
    id 'org.springframework.boot' version '4.0.10'         // 4.x
    id 'io.spring.dependency-management' version '1.1.7'
    id 'io.elasticore' version '3.0.x'
}

dependencies {
    implementation 'io.elasticore.springboot4:elasticore-springboot4:3.0.x'   // springboot3 대신
    implementation 'org.springframework.boot:spring-boot-starter-webmvc'      // Boot 4: starter-web 의 새 이름
    implementation 'org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.3'  // Boot 4 용 3.x

    testImplementation 'org.springframework.boot:spring-boot-starter-webmvc-test'  // MockMvc 테스트
}
```

- Gradle **8.14 이상** (Spring Boot 4 Gradle 플러그인의 요구)
- Kotlin은 **2.2 이상**, Jackson Kotlin 모듈은 `tools.jackson.module:jackson-module-kotlin`
- `elasticore-springboot4`의 Java 패키지는 `io.elasticore.springboot3` 그대로입니다. 생성된 코드의 import가 바뀌지 않으므로, Boot 3 → 4 전환은 의존성 한 줄입니다.

### ElastiCORE가 알아서 하는 것

플러그인이 빌드에 적용된 Spring Boot Gradle 플러그인의 버전을 읽습니다(루트에 `apply false`로만 선언해도 됨). Boot 4이면 생성 코드가 바뀝니다.

| 생성물 | Spring Boot 3 | Spring Boot 4 |
|---|---|---|
| enum (`@json`) | Jackson 2 `CustomSerializer`/`CustomDeserializer` | `@JsonValue` + `@JsonCreator` (Jackson 2·3 공통 `jackson-annotations`) |
| outbox recorder (DDD) | Jackson 2 `ObjectMapper` | Jackson 3 `JsonMapper` (앱이 등록한 것) |
| Kotlin (`language = 'kotlin'`) | 그대로 | `Specification` 타입 파라미터에 `T : Any`, `Page.map`에 `!!` (Spring Data 4의 JSpecify 선언) |
| HTTP 포트 클라이언트 (런타임) | Jackson 2 코덱 | Jackson 3 코덱 (`elasticore-springboot4`) |
| 요청 본문에서 거절된 필드 (`RequestShapeAdvice`, API 오류의 `typeMismatch`) | Jackson 2 의 경로 | Jackson 3 의 경로 (`elasticore-springboot4`; 웹 계층을 Jackson 2 로 되돌린 앱은 Jackson 2 의 경로) - 응답은 같음 |
| HTTP 포트 (선택: `httpPort: spring`) | ElastiCORE 런타임 | Spring이 구현하는 `@HttpExchange` 인터페이스 + `@ImportHttpServices` (`elasticore-dsl-port-guide.md` 2.7) |
| 엔티티, 리포지터리, 서비스, 컨트롤러 | 그대로 | 그대로 (Hibernate 7·Spring Data 4에서 컴파일·실행 확인) |
| 2.x 호환 출력(`output = 'v2'`)의 검색 조건 삭제 `delete(SrchDTO)` | `delete(Specification)` 한 번 | 행을 읽어 하나씩 삭제(`findAll` + `deleteAll`) - Spring Data JPA 4 에는 `delete(Specification)` 이 없음. 3.0.261113-rc13 부터, 그 전에는 컴파일 안 됨 |

**왜 enum이 바뀌어야 하나**: Spring Boot 4의 웹 계층은 Jackson 3으로 JSON을 씁니다. Jackson 3은 Jackson 2의 `@JsonSerialize`/`@JsonDeserialize`를 보지 않으므로, 예전 enum은 **오류 없이** 코드(`"DRF"`) 대신 이름(`"DRAFT"`)으로 나갑니다. 컴파일도 되고 기동도 되어서 API 응답이 바뀐 것을 테스트로만 알 수 있습니다.

생성할 때 로그 첫머리에 결정된 버전이 나옵니다. **Boot 4 프로젝트인데 `Spring Boot: 3`이 보이면** enum이 이름으로 나가게 되니, 아래 중 하나로 직접 적습니다:

```
[ElastiCORE] Spring Boot: 4.0.10 (build) - enums and the outbox are written for Jackson 3
```

| 어디에 | 쓰는 법 | 언제 |
|---|---|---|
| `build.gradle` | `elasticore { springBoot = '4' }` | 플러그인을 쓰는데 감지가 안 될 때 (Boot 플러그인 없이 BOM만 쓰는 경우 등) |
| `env.yml` | `elasticore: config: springBoot: 4` | 플러그인 없이 생성할 때 - 애노테이션 프로세서(`./gradlew build`), 직접 만든 JavaExec 태스크 |
| JavaExec | `systemProperty 'elasticore.springBoot', '4'` | 직접 만든 생성 태스크 |

빌드 쪽 값(첫 줄, 셋째 줄)이 `env.yml`보다 우선합니다. 숫자로 읽을 수 없는 값(`boot4`)은 경고를 내고 3으로 생성합니다.

### 직접 고칠 것 (프로젝트 코드)

ElastiCORE가 만들지 않은 코드는 Spring Boot 4 마이그레이션 가이드를 따릅니다. 예제 프로젝트에서 실제로 고친 것:

| 증상 | 수정 |
|---|---|
| `package org.springframework.boot.test.autoconfigure.web.servlet does not exist` | `org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc` + `spring-boot-starter-webmvc-test` |
| `No qualifying bean of type 'com.fasterxml.jackson.databind.ObjectMapper'` | `tools.jackson.databind.ObjectMapper` (Boot 4는 Jackson 3 매퍼를 등록) |
| `JsonNode.asText()` 경고 | Jackson 3: `asString()` |

---

## 4. 어노테이션 설정

```yaml
config:
  annotations:
    # ID 생성기
    genid: "genid(io.elasticore.springboot3.util.IdUtils.newId)"

    # Entity 코드 생성 시 적용 (@entity: 접두사)
    stringarray: "@entity:Convert(converter = io.elasticore.springboot3.util.StringArrayConverter.class)"
    integerarray: "@entity:Convert(converter = io.elasticore.springboot3.util.IntegerArrayConverter.class)"

    # DTO 코드 생성 시 적용 (@dto: 접두사)
    email: "@dto:Email(message = 'Invalid email format')"
    phone: "@dto:Pattern(regexp = '^[0-9-]+$', message = 'Invalid phone format')"
```

**어노테이션 적용 범위 접두사:**
- `@entity:` - Entity 클래스 생성 시에만 적용
- `@dto:` - DTO 클래스 생성 시에만 적용
- 접두사 없음 - 모든 생성 코드에 적용

**모델 파일에서의 사용:**
```yaml
entity:
  User:
    fields:
      id: string @genid                  # ID 자동 생성
      tags: string[] @env:stringarray     # StringArrayConverter 적용
      email: string @env:email            # Email 검증 어노테이션
```

`@env:` 접두사로 env.yml에 정의된 어노테이션을 참조한다. 빌드 시 실제 어노테이션 코드로 치환된다.

**genid 설정:**
- `genid` 키는 특별 처리되며, 엔티티 필드에 `@genid` 사용 시 지정된 ID 생성기 메서드가 `@PrePersist`에 등록됨
- 형식: `genid(패키지.클래스.메서드)`

**응답에서 개인정보 가리기** (`elasticore-springboot3` / `elasticore-springboot4`, 3.0.261121 부터):
```yaml
config:
  annotations:
    maskphone: "@dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.PHONE)"
    maskname:  "@dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.NAME)"
```
```yaml
      telNumber: string(20) @env:maskphone   # 010-1234-5678 -> 010-****-5678
      name:      string(50) @env:maskname    # 홍길동 -> 홍*동
```
- `@dto:` 이므로 `@Mask` 는 DTO 필드에만 붙고, 엔티티와 DB 에는 값이 그대로 저장된다.
- Jackson 모듈은 런타임이 스스로 등록한다(Boot 3 은 Jackson 2, Boot 4 는 Jackson 3). 생성되는 DTO 는 둘 다 같다.
- `MaskType`: `PHONE`(가운데 묶음), `EMAIL`(로컬 부분 앞 두 글자만), `NAME`(첫 글자와 끝 글자만), `PLATE`(끝 숫자 네 개), `CARD`(앞뒤 네 자리만), `RRN`(앞 일곱 자리만).
- 가리는 것은 응답 JSON 뿐이고 요청은 보낸 그대로 읽는다. 본인과 관리자도 가린 값을 받는다.
- 읽은 DTO 를 그대로 다시 보내도 된다: 3.0 코드의 수정(`PUT`, `PUT /batch`; JPA, MyBatis, MongoDB, Java, Kotlin)은 가린 필드의 글자를 저장된 값을 가린 것 - `@encrypt` 면 복호화한 값 - 과 비교해 같으면 저장된 값을 그대로 둔다. 그 밖의 글자는 저장하고, 생성은 보낸 그대로 저장한다. 필드는 클래스 이름 `io.elasticore.springboot3.mask.Mask`(또는 `runtimePackages` 가 바꾼 이름)로 찾는다. 지켜지지 않는 곳: 조건 수정(`updateBySpecification`), 매퍼를 직접 부르는 직접 짠 코드. 인자가 `MaskType` 상수가 아닌 `@Mask` 는 DSL 경고(`... names no MaskType constant - an update writes the field as sent, masked text included`)를 내고, 수정은 그 필드를 보낸 그대로 저장한다.

**옵션이 있는 모양, 직접 만든 클래스, 목록에서만 가리기** (3.1 부터; issue 355, 392 - `@Mask` 의 런타임 옵션이며 DSL 단어가 아니다; JPA, MyBatis, MongoDB; Java, Kotlin; 모든 아키텍처):
```yaml
config:
  annotations:
    maskaccount: "@dto:io.elasticore.springboot3.mask.Mask(value = io.elasticore.springboot3.mask.MaskType.DIGITS, tail = 4)"
    maskdetail:  "@dto:io.elasticore.springboot3.mask.Mask(io.elasticore.springboot3.mask.MaskType.ALL)"
    maskfamily:  "@dto:io.elasticore.springboot3.mask.Mask(value = io.elasticore.springboot3.mask.MaskType.PARTS, keep = 1)"
    maskbase:    "@dto:io.elasticore.springboot3.mask.Mask(using = com.acme.mask.BaseAddressMask.class)"
    masklistphone: "@dto:io.elasticore.springboot3.mask.Mask(value = io.elasticore.springboot3.mask.MaskType.PHONE, scope = io.elasticore.springboot3.mask.MaskScope.LIST)"
```
```yaml
      account:     string(30)  @env:maskaccount    # 110-123-456789 -> ***-***-**6789
      detail:      string(100) @env:maskdetail     # 101동 202호 -> **** ****
      fullName:    string(50)  @env:maskfamily     # Kim Minsu -> Kim *****
      baseAddress: string(200) @env:maskbase       # 경기도 성남시 분당구 판교역로 166 -> 경기도 성남시 분당구 **** ***
      telNumber:   string(20)  @env:masklistphone  # 목록·페이지: 010-****-5678, 한 건 응답: 010-1234-5678
```
- `DIGITS` (`head`, `tail`): 앞 `head` 개와 끝 `tail` 개를 뺀 모든 숫자를 가리고 구분자는 둔다 - `CARD`(4, 4), `RRN`(7, 0) 이 쓰는 규칙이다. 숫자가 `head + tail` 개 이하면 전부 가린다. `head = 6` 이면 900101-1234567 은 900101-******* 이 된다.
- `PARTS` (`separator`, 주지 않으면 공백; `keep`, 주지 않으면 0): 값을 구분자로 나눠 앞 `keep` 개 부분은 두고 나머지 부분의 글자를 가리며, 구분자는 둔다. `keep = 0` 이면 모든 부분을 가린다(공백 기준이면 `ALL` 과 같다).
- `ALL`: 공백을 뺀 모든 글자를 가린다.
- `using`: JDK 의 `java.util.function.UnaryOperator<String>` 을 구현한 직접 만든 클래스 - ElastiCORE 인터페이스가 아니다 - 이며, 인자 없는 생성자가 있고 상태가 없어야 한다: 런타임이 하나 만들어 함께 쓴다. `value` 대신 쓰인다. Kotlin 프로젝트도 `@dto:` 줄에는 `X.class` 로 쓰고, 생성되는 Kotlin DTO 가 `X::class` 로 쓴다(모든 `@dto:` 줄의 클래스 리터럴; 배열 `{A.class, B.class}` 는 바꾸지 않는다). 한국 도로명 기본 주소를 시·도·군·구까지(지역에 따라 한 부분, 두 부분, 세 부분) 두고 나머지를 가리는 예:
  ```java
  public class BaseAddressMask implements java.util.function.UnaryOperator<String> {
      private static final java.util.regex.Pattern REGION = java.util.regex.Pattern.compile(".+[시도군구]");

      @Override
      public String apply(String address) {
          String[] parts = address.split(" ", -1);
          StringBuilder out = new StringBuilder();
          boolean region = true;
          for (int i = 0; i < parts.length; i++) {
              if (i > 0) out.append(' ');
              region = region && i < 3 && REGION.matcher(parts[i]).matches();   // 시·군·구까지, 많아야 세 부분
              out.append(region ? parts[i] : "*".repeat(parts[i].codePointCount(0, parts[i].length())));
          }
          return out.toString();
      }
  }
  ```
  `서울특별시 강남구 테헤란로 123` -> `서울특별시 강남구 **** ***`; `경기도 성남시 분당구 판교역로 166` -> `경기도 성남시 분당구 **** ***`; `경기도 화성시 동탄대로 1` -> `경기도 화성시 **** *`; `세종특별자치시 한누리대로 2130` -> `세종특별자치시 ***** ****` (런타임 테스트가 이 넷을 확인한다).
- `scope = MaskScope.LIST`: 값이 어느 깊이에서든 JSON 배열 안에 쓰일 때 - 목록·페이지 응답, 한 건 응답 안의 목록(회사 응답 안의 담당자들) - 와 내보내기(`POST .../export`, CSV, .xlsx)에서 가린다. 한 건 응답(`GET .../{id}`, 생성·수정의 응답)은 그대로 보여 준다. 기본값은 `ALWAYS` 다. `LIST` 는 보여 주는 방식일 뿐 접근 제어가 아니다: 한 건을 읽을 수 있는 사람은 값을 그대로 본다 - 누가 읽을 수 있는지는 `@access` 로 정한다. 직접 짠 코드가 먼저 트리로 바꾼 값(`valueToTree`, 한 건의 `convertValue`)은 그때 정해진다: 나중에 그 트리를 목록에 넣어도 그대로 보인다.
- 왕복: 수정은 돌려받은 값을, 응답이 쓴 것과 같은 함수 - DTO 필드의 `@Mask` 를 읽는 `Masks.of(dto.getClass(), "field")` - 로 가린 저장값과 비교한다. 목록에서 돌려보낸 행에도 가린 글자가 오므로 범위와 관계없이 비교한다. `@Mask(MaskType.X)` 만 쓰면 생성 코드는 지금처럼 `MaskType.X.apply(...)` 이므로 옵션을 쓰지 않는 프로젝트는 생성 결과가 그대로다. 응답, 내보내기, 수정은 한 함수 `Masks.of(Mask)` 로 가린다.
- 모양이 읽지 않는 옵션(`PHONE` 의 `head`, `DIGITS` 의 `keep`, `using` 옆의 모양 옵션)이나 음수는 필드를 짚는 DSL 경고다. 빌드는 계속되고, 런타임은 음수를 0 으로 읽는다.

**컬럼을 암호화해 저장하기** (`elasticore-springboot3` / `elasticore-springboot4`, 3.0.261121 부터): 3.0 코드의 `@encrypt`(어노테이션 가이드)가 하고, `@search(eq)` 에는 블라인드 인덱스도 쓴다. 생성기 없이 쓸 때는 런타임의 컨버터를 이름으로 둔다:
```yaml
config:
  annotations:
    encrypt: "@entity:jakarta.persistence.Convert(converter=io.elasticore.springboot3.crypto.EncryptConverter.class)"
```
```yaml
      telNumber: string(200) @env:encrypt @env:maskphone   # v1:... in the column; the length must hold the ciphertext
```
- 키는 Spring 프로퍼티이고 런타임의 자동 설정이 읽는다; 저장소에 두지 않는다 (환경 변수나 vault):
```yaml
elasticore:
  crypto:
    key: ${CRYPTO_KEY}               # base64 of 32 bytes (openssl rand -base64 32): every write uses it
    index-key: ${CRYPTO_INDEX_KEY}   # another 32 bytes: the blind index of @encrypt @search(eq)
    key-version: v1                  # the prefix of what the key writes; v1 when unsaid
```
- 암호화 필드가 있는 애플리케이션은 `elasticore.crypto.key` 와 `elasticore.crypto.index-key` 없이 시작하지 않는다(메시지가 빠진 것의 이름을 말함); 32바이트 base64 가 아닌 키, 키와 같은 인덱스 키, v1 ~ v9 가 아닌 키 버전은 어떤 시작도 멈춘다.
- 키 교체: 새 키를 만들어 `elasticore.crypto.key` 에 두고 `elasticore.crypto.key-version=v2` 로, 옛 키는 `elasticore.crypto.keys.v1` 에 둔다. 행은 접두어가 말하는 키로 읽고, 그 컬럼의 모든 쓰기(새 행, 바뀐 값)는 `v2:` 가 된다; 쓰지 않은 행은 `v1:` 그대로이고, JPA 에서 다른 컬럼만 바뀐 행도 그렇다(생성된 엔티티는 `@DynamicUpdate`: 바뀐 컬럼만 쓴다); MyBatis 는 모든 컬럼을 쓰므로 그 행을 수정하면 `v2:` 로 다시 쓰인다. 모든 행을 옮기려면 이미 있는 행처럼 일회성 작업을 돌린다(어노테이션 가이드, `@encrypt`): 값마다 `decrypt` 해 `encrypt(v)` 를 다시 쓰고, `v1:` 로 시작하는 행이 없어지면 `keys.v1` 을 뺀다. 인덱스 키는 이렇게 바꾸지 않는다: 새 인덱스 키는 모든 `_bidx` 컬럼을 다시 써야 한다(`Bidx.of`, `Bidx.ofDigits`).
- env 별칭은 암호화만 한다: 그 컬럼을 같음으로 검색하면 아무것도 찾지 못한다(매번 글자가 다름). 검색은 인덱스를 쓰는 `@encrypt @search(eq)` 로 한다.

---

## 5. jsonview 설정

```yaml
config:
  jsonview: auto  # false(기본) | true | auto
```

- **용도**: Jackson @JsonView 기반 DTO 필드 가시성 제어
- **기본값**: `false`
- **사용 가능 값**: `false`, `true`, `auto`
- **설명**:
  - `false`: 비활성화 (기본). 개별 entity/dto에 `@jsonview` 지정 시에만 활성화
  - `true`: 수동 모드. DTO 필드에 `@view` 어노테이션 필요
  - `auto`: 자동 모드. 기존 어노테이션(@id, @genid, @jpa:CreatedDate 등)에서 가시성 자동 추론

**사용 예시**:
```yaml
elasticore:
  config:
    jsonview: auto
```

상세 설명은 `elasticore-annotation-guide.md` 4.6 섹션 참조.

---

## 6. 템플릿/테스트 코드 설정

### 6.1 커스텀 템플릿

```yaml
config:
  template:
    entity: "custom/entity.tmpl"
    dto: "custom/dto.tmpl"
    service: "custom/service.tmpl"
    repository: "custom/repository.tmpl"
    port: "custom/port.tmpl"
    mapper: "custom/mapper.tmpl"
    enum: "custom/enum.tmpl"
    serviceExt: "custom/service_extend.tmpl"
    serviceTest: "custom/service_test.tmpl"
    templateHelper: "custom/repository_helper.tmpl"
```

각 생성 대상별로 커스텀 `.tmpl` 파일 경로를 지정할 수 있다. 미지정 시 기본 내장 템플릿을 사용한다.

### 6.1.1 트랜잭션 Outbox
> **동작:** ddd, hexagonal - JPA, MyBatis, MongoDB (레플리카 셋; 3.1 부터) · **안 됨:** layered (생성 안 됨); 단독 서버의 MongoDB (쓰기가 실패; 애플리케이션이 시작할 때 경고)

```yaml
config:
  outbox: true          # 도메인 이벤트를 Outbox 로 내보냄 (기본값: false)
```

- DDD/헥사고날 번들에서, `@event` 를 선언한 루트가 있을 때 도메인마다
  `<Domain>OutboxMessage` / `OutboxRepository` / `OutboxRecorder` / `OutboxRelay` 생성
- 이벤트가 변경과 **같은 트랜잭션**에 기록되고, 커밋 후 애플리케이션의 `OutboxPublisher` 빈으로 전송
- 전송 주기: `elasticore.outbox.relay-delay-ms` (기본 5000, 앱에서 `@EnableScheduling` 필요)
- 사용 사례: 마이크로서비스 간 이벤트 연동(Kafka/RabbitMQ), 외부 시스템 웹훅, 감사 로그 적재
- MongoDB (`mode: mongo`): 트랜잭션이 MongoDB 트랜잭션이므로 **서버는 레플리카 셋이어야 합니다** (`--replSet` 으로 띄운
  노드 하나면 충분); 도메인은 `<Domain>OutboxTransactions` 도 받습니다 - 2.4 절

### 6.1.2 도메인에서 JPA 걷어내기 (`mapping: xml`)
> **동작:** v3, Kotlin, JPA · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator - 클래스에 어노테이션이 남고 orm.xml 은 쓰지 않음 (생성 안 됨)

```yaml
config:
  mapping: xml          # JPA 매핑을 META-INF/orm.xml 로 (기본값: 어노테이션)
```

- 헥사고날의 "안쪽은 기술을 모른다" 를 지킵니다: 도메인 클래스(엔티티·Base·행위 클래스·임베더블·
  불변식 리스너)에서 `jakarta.persistence` 와 Hibernate 어노테이션을 **모두 걷어내고**, 같은 매핑을
  `src/main/resources/META-INF/orm.xml` 에 씁니다 (JPA 가 자동으로 읽는 파일 - 설정 불필요).
- 변경 감지, `@Version`, 지연 로딩, 생명주기 콜백은 그대로입니다 (JPA 표준 XML).
- 함께 옮겨지는 것: enum 의 DB 변환기 -> `persistence` 네임스페이스의 `XxxConverter`, 조회 메타 클래스
  `Q` -> `persistence` 네임스페이스. 멤버 삭제 검사의 프록시 풀기는 런타임 `Proxies.real()` 로.
- 개발자 소유 행위 클래스(`SalesOrder`)의 `@Entity`/`@Table`/`@DynamicUpdate` 도 걷어냅니다 (나머지 코드는 그대로).
- Hibernate 전용 기능: `@DynamicUpdate` 는 XML 형태가 없어 빠집니다(모든 컬럼 UPDATE). `@Formula`, Envers
  (`@Audited`) 등은 클래스에 남기고 경고합니다.
- **남는 의존**(메타데이터 수준): Spring Data 의 감사 어노테이션(`@CreatedDate` 등)과 도메인 이벤트 발행
  (`@DomainEvents`), enum 의 JSON 코드 변환(Jackson). 도메인 패키지에 `jakarta.persistence`, `org.hibernate` 는 없습니다.
- **Kotlin**: 클래스를 열어 주는 all-open/no-arg 플러그인은 `@Entity` 를 보고 동작하므로, 이 모드에서는 도메인
  클래스에 대신 붙는 `@io.elasticore.springboot3.entity.PersistentModel` 을 등록해야 합니다 (안 하면 클래스가
  final 이 되어 지연 로딩 프록시가 동작하지 않습니다).
  ```groovy
  allOpen { annotation 'io.elasticore.springboot3.entity.PersistentModel' }
  noArg   { annotation 'io.elasticore.springboot3.entity.PersistentModel' }
  ```
  빌드에 `runtimePackages` 가 있으면(`elasticore-rule-guide.md`) 클래스에는 매핑된 이름이 붙습니다 -
  `'io.elasticore.springboot3': 'com.acme.runtime'` 이면 `@com.acme.runtime.entity.PersistentModel` - 두 줄도 그것을 적습니다.
- Envers(`@Audited`)를 쓰는 도메인은 그 어노테이션이 남으므로, 생성되는 아키텍처 테스트가 `org.hibernate.envers` 는 허용합니다.
- 사용자가 만든 `META-INF/orm.xml` 이 있으면 덮어쓰지 않고 `META-INF/elasticore-orm.xml` 에 쓰고
  `spring.jpa.mapping-resources` 설정을 안내합니다.
- 사용 사례: 도메인 모델 단위 테스트를 JPA 없이, 헥사고날 규칙을 아키텍처 테스트로 강제(`archTest`), 규제 산업의 계층 분리 감사

### 6.1.3 아키텍처 테스트 (`archTest: true`)

```yaml
config:
  archTest: true        # 계층 경계를 ArchUnit 테스트로 (기본값: false)
```

- `src/test/java/<기본 패키지>/<Domain>ArchitectureTest.java` (Kotlin 은 `src/test/kotlin`) 를 **처음 한 번** 쓰고, 그 뒤로는 다른 한 번 생성 파일처럼 DSL 을 따라갑니다(아래).
  네임스페이스로 계층을 읽습니다: 도메인(`entity`, `enumeration`, `event`, `domainService`, `domainRepository`),
  애플리케이션(`service`, `dto`, `inboundPort`, `queryPort`), 어댑터(`control`), 영속성(`persistence`, `repository`).
- 네임스페이스가 기본 패키지 아래에서 단어로 계층을 나눌 때 - `namespace: { base: ... }` 가 그렇게 놓습니다:
  `domain.model`, `application`, `adapter.in.web`, `infrastructure.persistence` - 직접 쓴 코드가 거기 더한 패키지도
  읽습니다. 기본 패키지 다음 첫 단어로 놓습니다: `domain.*` 는 도메인, `application.*` 은 애플리케이션,
  `adapter.*`, `infrastructure.*` 와 `control`·`repository`·`persistence` 의 첫 단어(`interfaces` 같은 것)는
  둘 다의 바깥이고, `adapter.out.*` 은 영속성(바깥으로 나가는 쪽)과 함께 놓습니다. 그래서
  직접 쓴 `domain.policy` 클래스가 `infrastructure.mail` 을 쓰면 테스트가 실패합니다. 놓을 수 없는 패키지
  (`config` 같은 것)는 DSL 경고를 한 번 내고 검사하지 않습니다. 기본 패키지 자신(애플리케이션 클래스)과 테스트
  소스는 빼고 봅니다. 단어가 계층을 말하지 않는 layered 레이아웃은 네임스페이스만으로 읽습니다.
- 한 번 생성된 파일은 다른 한 번 생성 파일처럼 사용자의 것입니다: 고치지 않았으면 다음 빌드에서 새 패키지 목록을 받고,
  고쳤으면 3-way 병합(9-2)을 거칩니다 - 겹치지 않는 곳의 사용자 규칙은 남습니다.
  3.0.261121 이후로 올릴 때: 아무도 고치지 않은 테스트는 DSL 을 바꾸지 않아도 넓어진 목록을 받으므로, 직접 쓴 `domain.*` 코드가
  `infrastructure.*`·`adapter.*` 를 쓰거나 `application.*` 코드가 포트를 거치지 않고 그것들을 쓰는 곳에서 이제 실패할 수 있습니다.
  예전 목록으로 돌리는 스위치는 없습니다: 그 의존을 도메인이나 애플리케이션이 선언한 포트 뒤로 옮기세요.
- `ddd`·`hexagonal` 의 규칙 (도메인의 규칙에 `ddd-aggregate` 가 있을 때): 도메인은 바깥 계층에 의존하지 않음 / 애플리케이션은 어댑터·영속성 클래스에 의존하지 않음(포트로만) /
  도메인은 웹을 모름 / (`mapping: xml` 이면) 도메인은 `jakarta.persistence`·`org.hibernate` 를 모름.
- `layered` 의 규칙 (그 밖의 선택): 서비스(`service`, `dto`)는 웹(`control`)에 의존하지 않음 / 영속성과 엔티티는 서비스나 웹에
  의존하지 않음 - DTO(`dto`)와 아웃바운드 포트(`port`)는 함께 쓰는 것이라 허용 / (`mapping: xml` 이면) 엔티티는 `jakarta.persistence`·`org.hibernate` 를 모름.
  layered 의 서비스는 리포지토리와 영속성 헬퍼를 직접 부르므로, 헥사고날의 규칙으로는 실패합니다.
  이전 버전이 헥사고날 규칙으로 테스트를 써 둔 layered 프로젝트는 `<Domain>ArchitectureTest` 를 지우면 layered 규칙을 받습니다 (직접 쓴 규칙은 먼저 옮겨 두세요).
- 테스트 의존성이 필요합니다: `testImplementation 'com.tngtech.archunit:archunit-junit5:1.3.0'`
- 사용 사례: 코드 리뷰 없이도 계층 위반을 빌드에서 차단, 팀 합류자에게 경계를 코드로 전달

### 6.1.4 바운디드 컨텍스트 (`context:`, 3.0)
> **동작:** v3 · **안 됨:** 2.x generator (생성 안 됨)

blueprint 도메인 하나가 바운디드 컨텍스트 하나입니다. `context:` 를 적은 도메인은 **다른 컨텍스트에서 무엇을 가져다
쓰는지(`uses`)**, **다른 컨텍스트가 무엇을 써도 되는지(`publishes`)** 를 선언하고, 빌드가 그 경계를 지킵니다.

```yaml
# blueprint/catalog/env.yml
config:
  context:
    publishes: [ProductDTO, Unit]   # 다른 컨텍스트가 필드 타입으로 써도 되는 것 (DTO, enum, @embeddable)

# blueprint/shop/env.yml
config:
  context:
    uses: catalog                   # 이 컨텍스트가 기대는 상위(upstream) 컨텍스트들
    publishes: [OrderPlaced]        # 이벤트도 내보낼 수 있음 (루트 이름 + 이벤트 이름)
```

| 상황 | 결과 |
|---|---|
| `shop` 의 필드가 `catalog` 의 `ProductDTO` 를 씀 (uses·publishes 둘 다 있음) | 통과 |
| `shop` 의 필드가 `catalog` 의 엔티티 `Product` 를 씀 (`product: Product @ManyToOne`) | **빌드 실패**: 다른 컨텍스트의 엔티티는 필드 타입이 될 수 없음 — `productId: long` 으로 식별자만 들거나 `catalog` 가 내보내는 DTO 를 씀 |
| `uses` 에 없는 컨텍스트의 타입을 씀 | **빌드 실패** (`... does not declare it (config.context.uses: catalog)`) |
| 상대가 `publishes` 를 선언했는데 거기 없는 타입을 씀 (`publishes: []` 는 아무것도 내보내지 않음) | **빌드 실패** (`... which catalog does not publish`) |
| 상대가 `context:` 는 있지만 `publishes` 를 선언하지 않음 | `uses` 에만 있으면 통과 |
| `publishes` 에 엔티티나 없는 이름을 적음 | DSL 경고 (그 컨텍스트의 이벤트 이름은 정상) |
| 어느 쪽도 `context:` 가 없음 | 예전과 같음 (이름은 모든 도메인에서 찾고, DDD 번들은 경고만) |

- 검사 대상: 엔티티·DTO 필드의 타입(`List<X>` 의 X 포함, `catalog:Product` 처럼 도메인 이름을 붙인 것 포함), DTO 의
  `@template(...)`, 엔티티의 `@extend(...)` - 직접 쓴 코드가 import 하는 클래스(다른 컨텍스트 이벤트의 리스너,
  `elasticore-dsl-guide.md` 8장)는 아닙니다. 두 도메인에 같은 이름이 있으면 어느 쪽인지 정할 수 없어 검사하지 않습니다
  (로더가 경고: 타입 이름은 모든 도메인에서 하나뿐 - 하나의 이름을 바꾸세요). 3.0 규칙 엔진(`elcore3`)이 생성 전에 검사하고, 실패하면 모든 문제를 한 번에 말한 뒤 빌드를 멈춥니다.
  2.x 생성기(`elcore`)는 `context:` 를 읽지 않습니다.
- **컨텍스트 지도**: 어느 도메인이든 `context:` 를 적으면 `blueprint/context-map.md` 가 생깁니다 (Mermaid 그림 —
  GitHub 에서 그대로 보임). 화살표는 쓰이는 쪽(upstream)에서 쓰는 쪽으로, 건너가는 타입·이벤트 이름이 붙습니다.
  `elasticore-template-ddd` 의 `catalog`·`shop`·`billing` 이 예시입니다 (`billing` 이 `shop:OrderPlaced` 를 받음).
- 사용 사례:
  - 모놀리식 안에서 도메인끼리 엔티티를 직접 엮어 경계가 무너지는 것을 빌드에서 막기 (나중에 서비스로 떼어낼 때 비용 감소)
  - AI 가 DSL 을 고칠 때 다른 컨텍스트의 엔티티를 끌어다 쓰는 실수를 즉시 거절
  - 컨텍스트끼리는 이벤트로만 이어지게 하기 (주문이 들어오면 청구 컨텍스트가 영수증 발행) — 무엇을 내보내는지가
    `publishes` 한 줄에 남음
  - 팀/조직 경계와 컨텍스트를 맞추고, `context-map.md` 로 의존 관계를 문서화

### 6.1.5 GraphQL API (`graphql:`, 3.0)
> **동작:** v3 (JPA와 MyBatis, Java와 Kotlin, Spring Boot 3과 4) · **미지원:** 2.x 생성기

```yaml
config:
  graphql:
    enable: true          # REST 컨트롤러마다 GraphQL 컨트롤러를 하나씩 (기본값: false)
    mutations: true       # false: 조회만
    path: /graphql        # spring.graphql.path. 이 값을 쓰는 도메인은 모두 같은 값을 써야 합니다
```

- REST API가 제공하는 엔티티마다 `control` 패키지에 `<Entity>GraphQlController`를 생성합니다. 대상은 키가 있는 `@expose` 엔티티이고,
  ddd·hexagonal 번들에서는 각 루트입니다. 같은 서비스(헥사곤에서는 유스케이스)를 호출하므로
  접근 권한, 검증, 불변식, `@deleted`, lifecycle이 REST와 똑같이 적용됩니다.
- 연산 이름은 엔티티 이름을 따릅니다: `member(memberId)`, `members(search)`(검색 DTO가 페이징하면 페이지),
  `createMember(input)`, `updateMember(input)`, `deleteMember(memberId)`, 그리고 커맨드마다 mutation 하나(`shipOrder(orderId, command)`).
  `@readonly`, `@expose(methods=...)`, `@restExclude`는 REST에서와 같은 연산을 뺍니다.
- **스키마는 빌드가 컴파일된 클래스에서 씁니다**: 컴파일이 끝나면 `elcoreGraphQl`이 컨트롤러와, 컨트롤러가 받고 돌려주는 DTO를
  읽어 `src/main/resources/graphql/<domain>.graphqls`(그 도메인의 `extend type Query/Mutation`과 그 도메인만 쓰는 타입)와
  `elasticore.graphqls`(루트 타입, 스칼라, 여러 도메인이 함께 쓰는 타입)를 씁니다. 필드는 클래스에 있기 때문에 스키마에 들어갑니다.
  그래서 setter 없는 값 객체, `@JsonProperty(access = WRITE_ONLY)` 비밀번호(보내기만 하고 응답에는 없음),
  `Long`·`BigDecimal`·`Date`·`DateTime`·`Money` 같은 스칼라가 모두 클래스를 따릅니다. 이어서 `graphql/` 아래의 모든 `.graphqls`를
  (직접 쓴 파일 포함) 하나의 스키마로 빌드해 보고, 빌드되지 않으면 파일과 이유를 출력하고 빌드를 멈춥니다.
  검색 입력(`members(search)`)에서는 입력 타입 이름이 다른 클래스의 것과 겹칠 속성(`Role`과 `RoleDTO`의 `RoleInput`)을 빼고 그렇다고 알립니다. REST 검색은 그 속성을 받습니다.
- 거부는 GraphQL 오류가 되고, `extensions`에 REST와 같은 상태와 코드를 담습니다: `NOT_FOUND` 404, `FORBIDDEN` 403, `BAD_REQUEST` 400,
  `CONFLICT` 409(중복, 오래된 버전, 커맨드를 허용하지 않는 상태), `UNPROCESSABLE` 422. 데이터베이스나 MongoDB가 거부한
  것은 종류만 말합니다 - 코드 `unique`, `referenced`, `required`, `check`, `conflict`, `stale`과 REST API와 같은 문장. SQL,
  인덱스, 값을 담은 드라이버의 메시지는 내보내지 않습니다.
- 여러 도메인이 스키마 하나와 엔드포인트 하나를 함께 씁니다. `path`가 서로 다르거나, 그런 두 도메인이 같은 이름의 엔티티를
  제공하면 빌드(`elcore3`)가 두 도메인을 밝히고 멈춥니다. 직접 쓰는 `.graphqls`에는 `type Query`가 아니라 `extend type Query`를 씁니다.
- 의존성: `implementation 'org.springframework.boot:spring-boot-starter-graphql'`
  (테스트: `testImplementation 'org.springframework.graphql:spring-graphql-test'`).
- 아직 없음: subscription, 커서(Connection) 페이지, GraphQL용 TypeScript 클라이언트.
- 활용 예: 주문 한 페이지를 주문 라인까지 한 번에 가져오고 싶은 화면, 같은 REST API 옆에서 GraphQL을 선호하는 파트너,
  스키마를 읽고 쿼리를 쓰는 AI·BI 도구.
- 예제: `elasticore-template-ddd`의 `shop`과 `billing`(`GraphQlApiTest`), `elasticore-template-kt`의 `shop`(`ShopGraphQlTest`).

### 6.2 테스트 코드 생성
> **동작:** `"true"`: 2.x generator, 2.x-compatible output (output = 'v2'), Kotlin; `"contract"`: v3 Java 와 Kotlin - 모든 아키텍처, JPA, MyBatis, MongoDB · **안 됨:** `"true"`: v3 Java (layered, ddd, hexagonal), MyBatis (mode: mybatis) (생성 안 됨), Kotlin 의 MongoDB (mode: mongo) (경고, 생성 안 됨); `"contract"`: 2.x generator (생성 안 됨), 2.x-compatible output (경고, 생성 안 됨)

```yaml
config:
  testCode: "true"      # "true": 서비스 단위 테스트; "contract": 계약 테스트 (6.2.1); 기본값 "false"
```

- `"true"` 설정 시 JUnit 5 + Mockito 기반 서비스 단위 테스트 자동 생성 - 2.x 코드(`output = 'v2'`)와 Kotlin 에서만, v3 Java 번들과 MyBatis 는 만들지 않음
- 복합 키(Composite Key) 엔티티도 자동으로 올바르게 처리
- 모든 필드 타입에 대한 샘플 데이터 자동 생성
- CRUD 및 검색(List/Page) 메서드에 대한 완전한 테스트 커버리지 제공

생성된 테스트 파일은 `src/test/java/` 하위에 서비스 패키지 경로로 배치된다.

**`*Service` 에 직접 쓴 메서드의 테스트.** 생성된 테스트는 이를 다루지 않는다. 쓰는 메서드에는 자기 `@Transactional` 이
필요하고(CoreService 는 `readOnly = true`, JPA 와 MyBatis), 테스트 트랜잭션 - 테스트 클래스의 `@Transactional` - 은
빠진 것을 가린다: `@Transactional(propagation = Propagation.NOT_SUPPORTED)` 나 HTTP API 로, 배포할 데이터베이스에서
테스트한다(H2 는 그 쓰기를 거절하지 않는다). `elasticore-dev-guide.md` 의 "`*Service` 에 직접 쓴 메서드".

#### 6.2.1 계약 테스트 (`testCode: "contract"`, 3.0)

DSL 이 선언한 것을 프로젝트 자신의 API 로 확인하는 테스트. `"contract"` 는 이것만 쓴다 - Mockito 도, 서비스 단위 테스트도
없다. `"true"` 의 뜻은 그대로이고, `"contract"` 를 쓰지 않는 모델은 이전과 똑같은 것을 생성한다.

| DSL 이 말하는 것 | 테스트 |
|---|---|
| `states:` 의 이동 | 나열한 각 상태에서 허용: 2xx, 상태가 바뀌고 들어간 상태의 `@stamp` 가 채워짐; 행이 도달할 수 있는 다른 각 상태에서 거부: 409 `state.<Entity>.<field>.<command>`. 새 행은 `initial` 에서 시작. 참조의 키를 담는 필드와 같은 이름·타입인 명령 파라미터(`board: Board` 의 `boardId`)에는 테스트가 먼저 만든 행의 키를 - 그 행이 필요한 행이 만들듯이 - 보낸다 |
| `!` (필수) | null 로 보내면: 400, 그 필드, `NotNull` |
| `string(n)`, `@length` | n 자는 통과, n + 1 자는 거부: 400 `Size` (최소 길이가 있으면 그것도) |
| `@min`, `@max` | 경계값은 통과, 한 단계 넘으면 거부: 400 `Min` / `Max` (소수 타입은 `DecimalMin` / `DecimalMax`) |
| `@pattern` | 식에서 만들어 - 그 식으로 확인한 - 값은 통과, 맞지 않는 값은 거부: 400 `Pattern`. 비밀번호 규칙 - `^` 다음 lookahead `(?=.*X)`: 각 X 의 문자를 담은 값은 통과, 나머지 식에는 맞지만 하나를 빠뜨린 값은 거부 |
| `@notblank`, `@email` | 텍스트는 통과, 공백뿐인 텍스트(`"   "`)는 거부: 400 `NotBlank`; 주소는 통과, `@` 를 뺀 그 주소는 거부: 400 `Email` |
| `@past`, `@future` | date, datetime, timestamp 에서: 1년 전(후)은 통과, 반대쪽으로 지금을 넘은 값은 거부 - date 는 이틀(요청 중 자정이 지나도 넘은 채로), datetime·timestamp 는 하루: 400 `Past` / `Future` (`PastOrPresent`, `FutureOrPresent`) - 테스트가 실행될 때의 시계로 |
| `@minsize(n)` | 멤버 n 개는 통과, n - 1 개는 거부: 400 `Size` |
| `@invariant` | `price > 0`, `items.size > 0`, `notNull`, `notEmpty`: 경계는 통과, 하나 넘으면 거부: 422 `invariant.<Entity>.<rule>` |
| `@access` | API 가 제공하는 각 작업 - read, search, create, update, delete, 각 명령 - 을 그 항목, 없으면 `*`, 없으면 `admin` 수준으로: 각 항(term)이 들이는 호출자는 통과(2xx; 검색은 그 행을 찾음); 방문자는 401 `not-signed-in`, 어떤 항도 들이지 않는 역할의 호출자는 403 `forbidden`, `owner` 가 있는 곳에서는 남의 행에 대한 호출자가 404 `not-found` (검색은 그 행을 찾지 못함). `REP&owner` 는 자기 행이라도 다른 역할을, 남의 행이면 REP 도 거부; `owner\|MANAGER` 는 둘 중 하나면 들인다. 소유자로 키를 정하는 행(`@owner` 가 요청이 정하는 키)의 방문자 create 는 서비스가 하듯 401 로 거부 |
| `@Mask` (env.yml 의 `@dto:` 애노테이션) | 마스크 모양의 값을 보낸다 - 세 묶음의 전화번호, 주소, 충분한 숫자: 읽기와 검색은 필드의 `MaskType` 이 그 값으로 만드는 것(생성된 수정이 비교하는 것과 같은 그 `apply`)을 보여 준다. 수정(`PUT`)이 돌려보낸 가린 글자는 저장된 값을 지키고, 새 값은 바꾼다(issue 270) - 애플리케이션을 거치지 않고 읽거나(`JdbcTemplate`, `MongoTemplate`), 아니면 `@encrypt @search(eq)` 검색으로 찾는다. 옵션이나 `using` 이 있으면 기대값은 `Masks.of(TheDTO.class, "field").apply(sent)` 이고, `scope = MaskScope.LIST` 면 읽기는 보낸 값을, 검색과 내보내기(`@expose(methods)` 에 있을 때)는 가린 값을 보여 준다 |
| `@encrypt` | 컬럼에는 평문이 없고 보낸 값으로 복호화된다; API 는 값을 답한다. `@search(eq)` 면: 그 값으로 검색하면 행을 찾고, 다른 값으로는 찾지 못한다 |
| `@expose(methods)` 의 `export` | 테스트 자신의 행 둘 - 검색이 찾는 텍스트를 함께 가진다(검색이 그런 텍스트를 받지 않으면 호출자가 볼 수 있는 모든 행): `POST .../export` 의 파일(CSV)은 같은 본문으로 검색이 답하는 행을 담는다 - 검색이 맞추는 만큼, 검색의 순서로, 모든 응답이 보여 주는 키로 정렬해(`sortCode` `<key>-`). `elasticore.export.max-rows` 가 그 행 수면 쓰이고, 하나 적으면 아무것도 쓰기 전에 400 `export.too-many-rows` 로 거부된다 - 파일이 아닌 problem |

- 파일: `<Domain>ContractSupport` 와, API 가 생성하는 엔티티마다 `<Entity>ContractTest` - `src/test/java/<base package>/`
  (Kotlin 은 `src/test/kotlin`). 한 번 쓰고, 그 뒤 DSL 이 바뀌면 병합한다 - 고친 곳은 유지 - 아키텍처 테스트와 같다.
- 모든 요청은 support 클래스를 거친다: `request(builder)` 는 모든 요청에 덧붙는 것 - 생성 시에는 없음; CSRF 쿠키와
  헤더를 여기에 - 이고, `signIn()` 은 테스트가 로그인하는 방법이다. 작업이 호출자를 묻는 곳(`@access`)에서는 애플리케이션
  자신으로서 테스트용으로 만든 관리자를 생성된 로그인(`@signin`)으로 로그인시킨다; 생성된 로그인이 없으면 요청은
  애플리케이션으로서 실행되고(`CurrentUser.runAsSystem`), `@access` 의 테스트는 쓰지 않는다.
  로그인이 없는 이유는 support 클래스의 주석이 말한다: 실행에 `@signin` 이 없거나, 그 principal 을 만들 수 없거나 - 후자는
  요약의 이유와 함께(`Member (signing in): password: ...` - 생성기가 값을 만들 수 없는 `@pattern` 등).
- `@access` 의 테스트는 자기만의 principal 로 로그인한다: `signIn(role)` 이 애플리케이션 자신으로서 `@signin` 엔티티의 역할 필드에
  그 역할을 넣어 하나를 만들고(`@json(code)` 로 쓴 `UserRole.MANAGER` 면 `"M"`), 생성된 로그인으로 로그인시킨 뒤 `Caller` 를 돌려준다 -
  그 키(행의 `@owner` 가 담는 값)와 세션; `sentBy(caller, ...)` 는 그 호출자로, `null` 이면 방문자로 요청을 보낸다. 로그인의 세션은
  로그인이 응답한 쿠키와 함께 보관되고 둘 다 보내진다(`perform`, `sentBy`): Spring Session(`spring-session-jdbc` 등)에서는 로그인된
  세션이 컨테이너의 것이 아니라 그 `SESSION` 쿠키가 가리키는 세션이다; 컨테이너가 세션을 보관하는 곳에서는 쿠키가 없어 더 보내는 것이 없다.
  이전 버전(3.0.261126 전)이 쓴 지원 클래스는 병합으로 이 줄들을 받는다(`MERGED(your edits kept)`). 사용자가 고친 줄이 그 줄들과
  만나면 `KEPT` 로 남고 실행이 위치를 알려 준다 - `cookies` 줄을 `build/elasticore/contract/` 에서 직접 옮겨 온다.
  호출자의 행은 관리자가 - 관리자가 로그인하지 않는 곳에서는 애플리케이션 자신으로서(`asTheSystem`) - owner 를 보내 만들거나,
  서버가 `@owner` 를 정하는 곳에서는 그 호출자가 만든다; `@signin` 엔티티 자신의 행은 그 호출자의 것이다. 프로젝트의 방식으로 로그인하려면
  `signIn(role)` 을 고친다.
  병합이 이 멤버 없이 남긴 프로젝트의 support 클래스에는 `@access` 의 테스트를 쓰지 않는다(빌드는 깨지지
  않는다): 요약이 빠진 멤버를 말하고, 생성된 버전은 `build/elasticore/contract/` 에 있다.
- 프로젝트의 가입이 만드는 호출자: support 클래스에 `newSignInRow(role)` 을 쓴다 - Java `protected Map<String, Object>
  newSignInRow(String role) throws Exception`, Kotlin `protected fun newSignInRow(role: String?): Map<String, Any?>`, 클래스의 맨
  끝에. 그 역할의 호출자 행을 프로젝트의 방식으로(가입이 만드는 대로, 프로젝트의 서비스로) 만들고 그 로그인, 평문 비밀번호, 키를
  돌려준다: `obj("email", email, "password", "Secret-1", "memberId", id)`. `role` 은 요청이 보내는 역할 필드의 값이고(`null`: 역할
  없는 호출자), 애플리케이션 자신으로서 실행된다. 실행이 디스크의 프로젝트 support 클래스에서 이것을 찾으면 `signIn()` 과
  `signIn(role)` 은 모델로 만든 행 대신 - 모델이 만들 수 있는 곳에서도 - 이것이 만든 행을 생성된 로그인으로 로그인시키고,
  `@access` 의 테스트를 쓴다 - API 가 create 를 받지 않는 곳(`@expose(20, methods="read,search,update")`)에서도.
  생성되지 않고 인터페이스도 아니다: 없으면 빌드는 전과 같고, 모델로 principal 을 만들 수 없는 곳에서는 요약과 support 클래스의
  주석이 무엇을 쓸지 말한다(`Member (signing in): its API takes no create, ... - to sign callers in, write protected Map<String,
  Object> newSignInRow(String role) ...`). 각 항목이 기대하는 답은 여전히 테스트가 정한다. 다른 시그니처는 이것으로 읽지 않는다.
  `elasticore-template-ddd` 의 `forum` 도메인이 이렇게 한다.
- 프로젝트 코드가 만드는 행 (issue 358): support 클래스에 `new<Entity>Row()` 를 쓴다 - Java `protected Map<String, Object>
  newNoticeRow() throws Exception`, Kotlin `protected fun newNoticeRow(): Map<String, Any?>`, `newSignInRow` 처럼 클래스의 맨
  끝에. 그 엔티티의 행을 프로젝트의 방식으로(프로젝트의 서비스로, 프로젝트 코드가 만들듯이) 만들고 키와 함께 답한다:
  `obj("noticeId", notices.save(notice).getNoticeId())`. 애플리케이션 자신으로 실행되므로 `create=none` 도 통과한다.
  실행이 디스크의 support 클래스에서 이것을 찾으면, 테스트가 필요로 하는 그 엔티티의 행은 모두 이것이 만든 행이다 - 모델의 행을
  `POST` 해서 만든 행이 아니다: `@access` 테스트의 행(read, search, update, delete, 명령, `states:` 의 이동)과 다른 엔티티가
  가리키는 행. 필드는 API 가 수정을 받을 때 `PUT` 으로 검사한다(`assertUpdated(put(NOTICE, obj("noticeId", id, "title",
  text(50))))`, 51자는 400 `Size` 로 거절). `!` (`NotNull`) 는 검사하지 않는다 - 수정은 보내지 않은 것을 그대로 둔다. 모델의 행을
  생성해야만 검사되는 것 - 허용되는 생성, `@invariant`, 새 행이 시작하는 상태, `@Mask`, `@encrypt`, export - 는 쓰지 않고
  센다. API 가 생성을 받지 않는 엔티티(`create=none`: 서버가 쓰는 로그, 다른 엔티티의 명령이 만드는 기록)와,
  모델이 만드는 행을 `beforeSave` 가 거절하는(422: 부모가 어떤 상태일 때만 만드는 기록) 엔티티에 쓴다.
  없으면 테스트는 예전 그대로다. API 가 생성을 받지 않으면(`create=none`) 그런 행이 필요한 테스트는 쓰지 않는다
  (중단(abort)될 수밖에 없으므로).
  요약이 무엇을 쓸지 말한다
  (`AccessLog: its API takes no create (create=none), so no row of it is made to test its fields and @access with - to have
  them written, write protected Map<String, Object> newAccessLogRow() throws Exception in ForumContractSupport: ...`).
  `protected` 로 선언한 것만 읽는다 - 같은 이름의 private 도우미는 프로젝트의 것이다. 생성되는 코드도 인터페이스도 아니다. `elasticore-template-ddd` 의 `forum` 도메인이 이렇게 한다(`Notice`, `AccessLog`).
- `create=none`, `update=none`, `delete=none` (모든 항이 `none` 인 연산): 방문자와 다른 역할의 호출자는 다른 항목처럼 거절되고,
  관리자도 거절된다 - `AccessPolicy` 가 답하는 대로 403 `forbidden`. update 와 delete 는 `new<Entity>Row()` 가 만든 행(생성이
  열려 있으면 생성한 행)에 보낸다.
- 아무도 로그인하지 않을 때: `@owner` 엔티티의 행은 애플리케이션 자신이 owner 없이 만든다(서버는 호출자로 `@owner` 를 정한다).
  요약은 그런 엔티티를 하나씩 세고(`Verification: its rows are made without their owner (@owner(memberId)) - ...`), 그 행에 대한
  5xx 응답은 - 테스트가 필요로 하는 행, 단계, 이동 - 테스트를 이유와 함께 중단한다(`withoutOwner`): 애플리케이션 자신의 코드가
  owner 를 필요로 할 수 있다. 그 밖의 응답은 늘 하던 대로 확인한다(이동이 허용되는 곳의 409 는 실패).
- `@access` 에서 테스트하지 않는 것 - 요약이 세고 support 클래스의 주석에 나열한다: 로그인시킬 principal 이 없음, 역할 필드가
  담을 수 없는 역할, 역할이 둘인 항(`REP&MANAGER` - 세션은 역할 하나를 담는다), `@owner` 가 필드를 가리키지 않는데 `owner` 를 쓴
  곳, 읽을 수 없는 항목(`read=owners`), 어떤 명령 순서로도 새 행이 닿지 못하는 delete 나 명령, 만들 수 없는 호출자의 행, 키를
  받지 않는 검색, 복합 키(create 만), 방문자의 create 가 필수 `@owner` 를 비우는 경우.
- `@Mask` 와 `@encrypt`: support 클래스는 행을 다시 읽고(`read`), 검색하고(`search`), 수정하고(`put`), 저장된 것을 애플리케이션을
  거치지 않고 읽어(`stored`: `JdbcTemplate` - JPA 는 트랜잭션을 먼저 내보낸 뒤; `MongoTemplate`) 복호화한다(`decrypted`, 애플리케이션의
  키로 - 테스트에는 테스트만의 키를 준다, 샘플의 `TestCryptoKeys` 처럼 실행마다 만들어).
  테스트하지 않는 것 - 요약이 세고 support 클래스의 주석에 나열한다: 복합 키, 키 자체, 요청이 쓰지 않는 필드, 생성기가 만드는 값 중
  마스크가 바꾸는 것이 맞지 않는 필드(`EMAIL` 로 가린 `string(2)`)나 두 번째 값이 없는 필드(값이 하나뿐인 `@pattern`), 읽기 없음
  (`@expose methods`; 검색은 키도 그 필드도 받지 않거나 `@searchResult` DTO 로 답하는 곳에서), 필드의 수정 없음(명령이 바꾸는 루트;
  `@editable` 이 `PUT` 에 연다), 돌려보내는 `@pattern` 필드(가린 글자를 거부할 수 있다), 상속한 필드, `@rollup` 엔티티, 평이하게
  쓰지 않은 이름(컬럼을 읽지 않는다), 검색이 받지 않는 `@encrypt @search(eq)` 필드.
  마스크가 그대로 쓰는 값은 테스트를 중단한다. 이 멤버 없이 남은 support 클래스에는 이 테스트를 하나도 쓰지 않는다.
- export: support 클래스는 본문을 보내고(`exportOf`), 검색하고(`searched`), 요청 하나 동안 애플리케이션의 `Environment` 에
  `elasticore.export.max-rows` 를 정한다(`exportAtMost` - export 는 요청마다 그것을 읽으므로 병렬로 실행되는 테스트도 그것을
  본다: 이 테스트는 하나씩 실행한다); 파일의 행은 키 하나로만 구별한다(`columns`, `headers`). 테스트하지 않는 것 - 요약이 세고
  support 클래스의 주석에 나열한다: `POST /export` 가 없는 컨트롤러(규칙 세트가 빼거나, 그것 없이 남긴 프로젝트의 컨트롤러),
  복합 키, 키가 없는 `@searchResult` DTO, API 가 검색을 받지 않는 곳의 순서. 이 멤버 없이 남은 support 클래스에는
  이 테스트를 하나도 쓰지 않는다. 애플리케이션이 내보내는 것보다 많은 행, 또는 검색을 좁히는 것이 없는 곳에서 그사이 쓰인 행
  (두 번째 검색이나 export 가 다르게 답한다)은 테스트를 실패가 아니라 중단으로 만든다.
- support 클래스가 `@SpringBootTest` + `@AutoConfigureMockMvc` (와 `@Transactional`) 를 갖는다: 모든 테스트 클래스가 이것을 상속하므로
  Spring 은 스위트 전체에 애플리케이션을 한 번 띄우고, JPA 와 MyBatis 테스트는 자기 행을 롤백한다. Spring 은 테스트 패키지 위에서
  애플리케이션을 찾는다; 찾지 못하는 곳이면 빌드가 프로젝트의 단 하나뿐인 `@SpringBootApplication` 을 적는다 - 아니면 거기에 직접 적는다.
- JPA 와 MyBatis 테스트는 애플리케이션의 데이터소스가 무엇이든 자기만의 인메모리 H2 에 쓴다: support 클래스의
  `@SpringBootTest` 속성이 URL 과 드라이버를 정하고, JPA 에서는 Hibernate 가 테이블을 만든다(`ddl-auto=create-drop`, Flyway 와
  Liquibase 끔); MyBatis 에서는 스키마가 애플리케이션의 것이다(`spring.sql.init`, Flyway). 다른 데이터베이스는 거기서 바꾼다.
  H2 가 만들 수 없는 테이블 - `@columnDef('jsonb')` 나 `xml` 컬럼 - 은 건너뛴 것으로 센다.
- 각 테스트는 자기 행을 만든다: 모델이 요구하는 것, 참조가 가리키는 행을 먼저(그 행의 API 로), 그리고 유일해야 하는 곳
  (`@unique`, 유일 인덱스, 키)에는 행마다 자기 값: 텍스트, 패턴 값의 변형, 단계별 숫자.
  시드 데이터에 기대지 않고 - 행 수는 export 의 테스트만 세며, 정한 수가 아니라 검색이나 export 자신과 비교한다 - 상태 코드와
  problem 의 `code` (와 필드) 를 확인한다 - 메시지는 보지 않으므로 번역된 API 도 통과한다.
- 생성기가 만들 수 없는 행은 빌드 요약이 센다:
  `contract tests: 70 written, 2 skipped (Receipt: its API takes no create (@expose methods), so no row is made to test; ...)`.
  실행 중 애플리케이션 자신의 규칙에 의한 거부 - 그 코드의 검사, 이미 쓰인 유일 값 - 는 이유와 함께 테스트를 중단한다
  (`Assumptions.abort`, Gradle XML 보고서는 이유를 남기지 않으므로 출력도 함). 모델이 선언한 거부 - 필드(`invalid`), 불변식,
  상태 - 는 실패다: 테스트가 필요로 하는 행이든 확인하는 행이든; 5xx 도 실패다.
- `testCode` 는 정확히 읽는다: `"true"`, `"contract"`, `"false"`; 다른 값(`"Contract"`, `"contracts"`)은 DSL 경고다.
- MongoDB: 테스트는 `ELASTICORE_IT_MONGODB_URI` 가 가리키는 서버(`mongodb://host:port`, 데이터베이스 `elasticore_contract`)에서 실행되고
  없으면 건너뛴다; 행은 남는다(유일한 값).
- 다루는 범위: 필드 제약, `@access`, `@Mask`, `export` 는 모든 모드, 언어, 아키텍처에서(`@encrypt` 는 있는 곳: MongoDB 제외);
  생명주기와 불변식은 그것이 생성되는 곳 - ddd 와 hexagonal, JPA 와 MyBatis, Java 와 Kotlin. 아직: 생명주기의
  `delete:` 상태의 테스트 자체, 멤버 자체의 제약. float 의 소수 경계(`@max(0.1)`)는 건너뛴 것으로 센다:
  float 는 0.1 을 정확히 담지 못하고, 그 검사는 double 로 넓힌 값을 비교한다. `@past` / `@future` 인 time(하루 중 시각 - 테스트가
  실행되는 시각에 따라 과거이기도 미래이기도 하다), 나머지 식이 늘 담는 lookahead(`@pattern('^(?=.*\\d)\\d+$')`: 나머지에 맞으면서
  빠뜨리는 값이 없다), 그 밖의 lookaround - 부정 lookahead, lookbehind, 앞이 아닌 곳의 lookahead - 도 그렇다. DTO 가 쓰지 않는
  표시는 테스트하지 않는다: 서버가 정하는 필드(`@readonly`)의 `@notblank` - 요청이 보낼 수 없다.
- 테스트 의존성은 추가해 주지 않는다: `testImplementation 'org.springframework.boot:spring-boot-starter-test'` 와, JPA 와
  MyBatis 에서는 H2(`testRuntimeOnly 'com.h2database:h2'`); Spring Boot 4 에서는 `spring-boot-starter-webmvc-test` 도.
- 규칙을 일부러 바꾼 곳은 테스트를, 애플리케이션이 모델보다 더 요구하는 곳은 행 빌더(`newPurchaseOrder()`)를 고친다:
  pet store 의 `PurchaseOrderContractTest` 는 배송지 주소를 더한다 - 없으면 `place` 가 주문을 거부한다.
- 예: `elasticore-template-ddd` (Java, hexagonal, JPA; `Subscriber` 의 `@encrypt`, `@Mask`), `-ddd-mybatis` (MyBatis; 가린
  `Customer.phone`), `-kt` (Kotlin; `cancel=owner|LEAD`, `bill=LEAD&owner`; 가린 `Agent.phone` `@encrypt(digits) @s(eq)`), `-mongo` 와
  `-kt-mongo` (가린 `Customer.email`), pet store (Spring Boot 4, 로그인; `read=owner|MANAGER`, `delete=MANAGER&owner`). 내보내기(`export`):
  pet store 의 `Item` 과 `PurchaseOrder`, `-kt` 의 `Ticket`, `-ddd-mybatis`, `-mongo`, `-kt-mongo` 의 `Customer`.

---

## 6-2. 참조 컬럼 이름·관리자 역할 (3.0)
> **동작:** `referenceColumn` 은 ddd, hexagonal; `adminRole` 은 v3, Kotlin · **안 됨:** `referenceColumn` 은 layered (경고); `adminRole` 은 2.x-compatible output (output = 'v2'), 2.x generator (생성 안 됨)

```yaml
config:
  referenceColumn: short   # 다른 종류의 루트를 가리키는 참조 컬럼: customer_id (기본: 2.x 식 customer_customer_id)
  adminRole: ADMIN         # @access 의 admin 수준이 확인하는 역할 이름 (기본 ADMIN)
```

- `referenceColumn: short` - DDD 번들의 식별자 참조(`customerId`)가 쓰는 컬럼 이름을 필드 이름 그대로
  (`customer_id`) 만듭니다. 루트가 자기 종류를 가리키는 참조는 관계의 컬럼을 유지합니다. **새 프로젝트용** 입니다: 이미 있는 DB 의 컬럼 이름이 바뀌므로 2.x 에서
  옮겨오는 프로젝트는 그대로 두거나 마이그레이션과 함께 켭니다.
- `referenceColumn: field` - 식별자 참조마다 컬럼이 관계 필드 이름 + `_id` 입니다: `author: Member` ->
  `author_id`, `editor: Member` -> `editor_id`, 루트가 자기 종류를 가리키는 참조도 (`parent: Post` -> `parent_id`).
  필드에 직접 쓴 `@db(...)` 가 여전히 우선입니다. 바뀌는 것은 테이블뿐이고 id 필드 이름은 그대로(`authorMemberId`). 역시 새 프로젝트용입니다.
- layered 는 `referenceColumn` 을 읽지 않고, 빌드가 그렇게 알립니다: `[shop] referenceColumn: short is read by architecture = 'ddd'
  and 'hexagonal' only - ...` (3.0.261120 부터). DSL 경고이므로 설정을 지울 때까지 `elcoreValidate -Pstrict` 가 실패합니다.
- `adminRole` - `SessionCurrentUser.signIn(request, id, "ADMIN")` 처럼 로그인 때 넣은 역할 중 이 이름이
  있으면 관리자입니다. 엔티티 줄의 `@signin` 으로 생성되는 `signin` 은 그 엔티티의 `role` 필드(또는 `@role` 필드)가
  `@access(admin)` 인 enum·문자열일 때 그 값을 넣습니다.

## 6-3. `--` 라벨의 언어 (`labelLanguage`, 3.0)
> **동작:** 라벨 파일 - API 가 있는 도메인(`@expose`)의 v3 번들, JPA, MyBatis, MongoDB, Java, Kotlin, 모든 아키텍처; 그것을 읽는 거절 - ddd·hexagonal 번들이 쓰는 불변식·생명주기 거절 (JPA, MyBatis, 3.1 부터 MongoDB; Java, Kotlin) · **안 됨:** layered (그런 거절이 없음), 2.x-compatible output (output = 'v2'), 2.x generator

```yaml
config:
  labelLanguage: ko        # 이 도메인의 "--" 라벨은 한국어 (선택; @label 키처럼 언어 태그: ko, pt-BR)
```

- 언어만 적으세요(`ko-KR` 이 아니라 `ko`): `Accept-Language: ko` 인 요청은 `_ko` 를 찾고, `ko-KR` 도 `_ko` 를 찾습니다.
- 거절 문장 안에서는 `--` 문구가 그대로 라벨이 됩니다 - 긴 설명은 어색하게 읽히니 `@label(ko=...)` 로 짧은 것을 주세요.

- DSL 의 `--` 문구가 어느 언어인지 말합니다. 도메인 전체에 적용됩니다. 그러면 라벨 번들에 그 언어의 파일
  (`i18n/<domain>-labels_ko.properties`)이 생기고 모든 라벨이 들어갑니다 - `@label(ko=...)`, 없으면 `--` 문구, enumeration 은
  `label_ko` 컬럼, 없으면 라벨 컬럼 - 그리고 한국어로 답하는 거절 문장이 필드·엔티티·상태를 이것으로 부릅니다
  (`elasticore-rule-guide.md`, "오류 코드와 다국어").
- 없으면 `@label(<언어>=...)` 이 없는 언어는 그 문장에서 필드·엔티티 이름을 받고, `--` 문구는 쓰지 않습니다.
  영어는 늘 `@label(en=...)` 아니면 이름입니다. 언어 태그가 아닌 값(`korean`)은 `DSL_WARN` 이고 무시됩니다.
- 아직 다른 곳은 읽지 않습니다: `--` 문구는 Javadoc, `@Schema(description)`, 컬럼 주석, Ossie description 그대로입니다.
  내보내기의 열 제목(6-4)과 그 `labels` 가 고른 enumeration 도 같은 라벨 파일에서 읽습니다.

## 6-4. 내보내기가 쓰는 최대 행 수 (`elasticore.export.max-rows`, 3.0)
> **동작:** `@expose(methods="...,export")` 의 내보내기(`elasticore-annotation-guide.md`), 모든 모드·언어·아키텍처 · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator (내보내기 없음)

```yaml
# application.yml - env.yml 키가 아니라 애플리케이션의 Spring 속성
elasticore:
  export:
    max-rows: 20000        # 기본값 100000
```

- 내보내기는 먼저 검색의 행 수를 셉니다 - 첫 페이지의 total, 같은 조건·접근 검사·`@owner` 필터 - 그리고 그보다 많으면
  아무것도 쓰기 전에 400(`code: export.too-many-rows`, detail 에 건수)으로 거부합니다.
- 요청마다 읽고, 애플리케이션 전체에 값 하나입니다. .xlsx 통합 문서는 값과 상관없이 1,048,575 행까지 씁니다.
- 본문의 `labels`(3.0, issue 289)는 고른 enumeration 열을 - `"*"` 는 모두 - 코드가 아니라 요청 언어의 라벨로 씁니다:
  `label_<lang>` 컬럼(그 언어의 라벨 파일에서: `labelLanguage`, `label_en`), 없으면 라벨 컬럼, 그것도 없으면 코드.
  설정은 없습니다. 본문은 `elasticore-annotation-guide.md`(export)에 있습니다.
- 예제: 펫스토어의 `ExportLimitTest`(`max-rows=10`: 32 개 품목은 거부되고, 더 좁은 검색은 써집니다).

## 6-5. 보유 엔티티를 읽는 사람에게 싣는 중첩 행 (`nestedRows`, 3.0)
> **동작:** v3 번들 - JPA, MyBatis, MongoDB, Java, Kotlin, layered, ddd, hexagonal, 그리고 TypeScript 타입 · **미지원:** 2.x 호환 출력(output = 'v2'), 2.x 생성기

```yaml
config:
  nestedRows: public       # 3.0 의 기본 동작 유지: 누구나 읽을 수 있는 엔티티의 중첩 DTO 만 (3.1 부터 기본값: readers)
```

- `readers` (3.1 부터의 기본값; 3.0 의 선택 설정, issue 321) - 다른 엔티티의 행 전체(중첩 DTO, `product: Product @dtype(ProductDTO)`)는
  보유 엔티티를 읽을 수 있는 모든 사람이 그 엔티티도 읽을 수 있을 때 실립니다 (`read=MANAGER` 는 `read=MANAGER` 를, `read=user` 는 `read=user` 를 담고, `owner` 는 무엇도 담지 못함).
  읽기 응답(단건 조회, 검색, export)에 실리고 정렬도 되며, 생성·수정·커맨드·`me()`·로그인 응답에서는 `null` 입니다 (CoreService 의
  `withoutCarriedRows`). 요청에 실린 행은 참조 행을 쓰지 않습니다. 3.0 에서 `nestedRows: readers` 를 쓴 프로젝트는 그대로 동작하며, 그 줄은 지워도 됩니다.
- `public` (3.0 의 기본값) - 그 엔티티를 누구나 읽을 수 있을 때만 실리고, 아니면 이 설정 이름을 알려 주는 경고와 함께 빠집니다.
- 도메인 전체에 적용됩니다. 3.0 에서 올라온 프로젝트는 응답에 그 필드가 늘어납니다: 전과 같이 두려면 `public` 을 쓰세요.

## 6-6. `GET /schema/info` 가 답하는 것 (`schemaInfo: model`, 3.1)
> **동작:** v3 번들 - JPA, MyBatis, MongoDB, Java, Kotlin, layered, ddd, hexagonal · **안 됨:** 2.x-compatible output (output = 'v2': `DSL_WARN` 이고 엔드포인트는 전처럼 답함), 2.x generator

```yaml
config:
  schemaInfo: model        # GET .../schema/info 가 모델로 답한다 (선택; 없으면 전과 같음)
```

- 없으면 `GET /api/<domain>/<entity>/schema/info` 는 늘 그랬듯 `DTOUtils.getMetaInfo(XxxDTO.class)` 로 답합니다: DTO 의
  필드마다 `type`(Java 클래스 이름, enum 은 `enumeration`), `description`(`@Schema`), `maxSize`
  (`@Size`), enum 이면 `enums`. 설정하지 않은 프로젝트는 한 바이트도 바뀌지 않습니다.
- 있으면 생성기가 컨트롤러 옆에 `src/main/resources/elasticore/<domain>-schema.json` 을 씁니다 - 모델과 함께 다시 생성되고,
  다른 생성 파일처럼 병합되며, 설정을 빼면 지워집니다. 고치지 말고 DSL 을 바꾸세요 -
  그리고 컨트롤러의 한 줄이 그 파일로 만든 런타임의 답을 돌려줍니다(`io.elasticore.springboot3.schema.SchemaInfo`).
  생성 결과(펫스토어의 `ItemController`):

```java
    @Operation(summary = "Retrieve metadata information for ItemDTO")
    @GetMapping("/schema/info")
    public ResponseEntity<Map<String, Object>> getMetaInfo() {
        return io.elasticore.springboot3.schema.SchemaInfo.answer("petstore", "Item");
    }
```

  Kotlin 은 같은 줄을 `;` 없이 씁니다. 컨트롤러에서 더 쓰는 곳이 없으므로 `DTOUtils` import 는 빠집니다.
- 답(`metaVersion: 1` - 화면이 모양을 믿을 수 있게) - 펫스토어의 Item, `Accept-Language: en`, 줄인 것:

```json
{
  "metaVersion": 1,
  "language": "en",
  "entity": {
    "name": "Item", "domain": "petstore", "label": "Item for sale", "labels": {"en": "Item for sale", "ja": "販売単位"},
    "path": "/api/petstore/item", "key": "itemId", "dto": "ItemDTO", "searchDto": "ItemSrchDTO"
  },
  "fields": {
    "productName": {"type": "String", "description": "productName", "kind": "String", "label": "productName", "labels": {},
                    "required": false, "readOnly": true, "html": false},
    "name": {"type": "String", "description": "name", "maxSize": 30, "kind": "String", "label": "name", "labels": {},
             "required": true, "maxLength": 30, "readOnly": false, "html": false},
    "unitCost": {"type": "Money", "description": "단가", "kind": "Money", "label": "Unit cost",
                 "labels": {"en": "Unit cost", "ja": "単価"}, "required": true, "min": 0.01, "readOnly": false, "html": false},
    "productId": {"type": "Long", "description": "productId", "kind": "Ref", "label": "productId", "labels": {},
                  "required": false, "readOnly": false, "html": false,
                  "ref": {"entity": "Product", "domain": "petstore", "key": "productId",
                          "search": "/api/petstore/product/search", "display": {"field": "productName", "of": "name"}}}
  }
}
```

- `language` - 라벨을 말한 언어. API 오류 메시지와 같은 방식으로 고릅니다(`elasticore-rule-guide.md`, "오류 코드와 다국어").
  아무도 고르지 않았으면 `null`(번들의 기본 문구).
- `entity` - `name`, `domain`, `label`(요청 언어), `labels`(DSL 이 적은 다른 모든 언어), `path`,
  `key`(키 필드; 복합 키는 이름 목록), `dto`, `searchDto`.
- `fields` - DTO 클래스의 모든 필드에 늘 있던 키(`type`, `description`, `maxSize`, `enums` - 값도 전과 같음)가 있고,
  DSL 이 선언한 필드에는 모델이 말하는 것이 더해집니다 - TypeScript 클라이언트의 `XxxFields` 를 쓰는 것과 같은 사실입니다:

| 키 | 뜻 |
|---|---|
| `kind` | 모델이 보는 값의 종류, Ossie 내보내기의 낱말로: `String`, `Integer`, `Decimal`, `Float`, `Boolean`, `Date`, `Time`, `DateTime`, `DateTimeTz`, `Opaque`; 그리고 `Enum`, `Ref`(다른 엔티티의 키를 담음), `Money`, `Html`, `List`, `Object`(값 객체나 그대로 실리는 DTO) |
| `label`, `labels` | 요청 언어의 라벨; DSL 이 적은 다른 모든 언어의 라벨(`@label(en=...)`) |
| `required` | 요청에 반드시 있어야 함(`!`) |
| `maxLength`, `minLength` | 문자열 길이(`string(30)`, `@length(min=2)`), 있을 때만 |
| `min`, `max` | 숫자의 한계(`@min(0.01)`, `@max(999)`), 있을 때만 |
| `readOnly` | 어떤 요청도 쓰지 않음(`@readonly`, `@ref(...)`, 생명주기의 상태, `@compute` ...). 읽기 전용 필드에는 `required`·길이·한계가 없음 |
| `html` | 서버가 정리하는 마크업(`@html`) |
| `options` | enum 의 값: `value`(JSON 이 보내는 값), `name`(상수), `label`(요청 언어), `labels`(`label_ko` ... 컬럼) |
| `ref` | 키가 가리키는 것: `entity`, `domain`, `key`, `search`(그 엔티티의 컨트롤러가 제공할 때 `POST .../search` - 다른 도메인의 엔티티는 그 `@expose` 대로), `display`(`{field, of}`) 는 DTO 에 그 행을 보여 주는 필드가 있을 때만(`productName @ref(product.name)`) - 모델에는 다른 표시 필드가 없습니다 |

- 라벨은 요청 언어로 말합니다: 도메인 라벨 파일의 그 언어 파일(`i18n/<domain>-labels_<lang>`; 언어를 아무도 고르지 않았으면
  영어 파일 `_en`), 없으면 기본 파일, 없으면 DSL 의 `--` 문구, 없으면 필드 이름. enum 의 값은 그 enum 을 선언한
  도메인의 라벨 파일로 말합니다. `labelLanguage`(6-3)는 `--` 문구에 그 언어의 파일을 줍니다.
- 답은 `Cache-Control: private` 입니다: 호출한 사람의 언어로 말한 답입니다.
- **접근은 바뀌지 않습니다.** `/schema/info` 는 서비스를 거치지 않고 컨트롤러가 직접 답하므로 엔티티의 `@access` 가
  적용되지 않습니다 - `read=admin` 인 엔티티도 컨트롤러에 닿는 누구에게나 필드 목록을 보여 줍니다. 이 설정이 있든 없든
  같습니다. 막으려면 규칙을 직접 주세요. Spring Security 라면
  `.requestMatchers(HttpMethod.GET, "/api/*/*/schema/info").hasRole("ADMIN")` (`/api/**/schema/info` 는 Spring 의 경로 패턴이
  거부합니다: `**` 는 처음이나 끝에만), 아니면 `@expose(..., schema=false)` 로 엔드포인트를 끄세요.
  `/v3/api-docs`(springdoc)도 같은 필드 목록을 담으니 같은 규칙이 필요합니다.
- 빌드가 말하는 것(`DSL_WARN`): 2.x 코드를 만드는 도메인의 이 설정; `model` 이 아닌 값; `${schemaInfoAnswer}` 가 없는
  프로젝트 자체 `control.tmpl`(전처럼 답함); 직접 가진 컨트롤러의 `GET /schema/info` 가 `SchemaInfo.answer` 를 부르지
  않을 때 - 빌드가 파일과 써야 할 줄을 알려 주고, 파일을 지우면 새로 생성됩니다.
- `search` - 컨트롤러가 `POST .../search` 를 제공할 때 그 검색이 받는 것(제공하지 않으면 빠집니다) - 펫스토어의 Item:

```json
"search": {
  "pageSize": 50,
  "sortable": ["itemId", "product.name", "name", "description", "imagePath", "unitCost", "productId"],
  "fields": {"itemId": {"field": "itemId", "op": "eq"}, "name": {"field": "name", "op": "like"},
             "description": {"field": "description", "op": "auto"}, "imagePath": {"field": "imagePath", "op": "auto"},
             "unitCost": {"field": "unitCost", "op": "eq"}, "productId": {"field": "productId", "op": "eq"}}
}
```

- `search.pageSize` - 요청이 보내지 않을 때의 한 페이지 크기(요청은 `pageSize` 와 0 부터 세는 `pageNumber` 를 보낼 수 있습니다).
- `search.sortable` - `sortCode` / `sortColumn` 이 이름 댈 수 있는 것; 그 밖은 400 입니다. MyBatis 와 MongoDB 에서는
  쿼리에 열이 있는 것만. JPA 에서 아무것도 정렬을 확인하지 않으면(직접 만든 `interface.sortable`; 응답 DTO 없음) `null`.
- `search.fields` - 검색 DTO 의 각 속성을 요청이 보내는 이름 그대로(`xFrom`/`xTo`, 별칭, `xEmpty`,
  `xItem`, `words`): `field`(검색하는 엔티티 필드; `words` 는 목록), `op`, `end`(범위의 `from` 또는 `to`)
  와 `in: true`(값의 목록).
- `op` - 검색이 실제로 적용하는 것을 DSL 의 말로: `eq`, `ne`, `gt`, `gte`, `lt`, `lte`, `like`(대소문자 무시
  포함; `%__%` 도 이것), `%_%`(포함), `__=`, `_%`, `__%`, `%_`(`%` 하나도 이것), `%__`, `in`, `between`, `isnull`
  (`true`/`false` 를 보냄), `auto`, `words`. 모르는 조건은 적용하는 대로 `eq`. `null`: 아무것으로도 검색하지 않습니다.
- MyBatis 와 MongoDB 에서 다음은 `null` 입니다(빌드가 이유를 말합니다): 필드에 하나도 닿지 않는 `words`, 목록의 한 요소(`xItem`),
  `@formula`, 그리고 (MyBatis) 텍스트 외의 조건으로 검색하는 큰 값. MongoDB 는 숫자나 enum 을 `like` 라도
  `eq` 로 비교합니다.
- `actions` - 이 요청을 한 사람이 할 수 있는 일: `read`, `create`, `update`, `delete` 와 각 명령(ddd, hexagonal;
  layered 에는 명령이 없습니다) 가운데 컨트롤러가 제공하는 것 - 제공하지 않는 것(`@expose(methods)`, `@readonly`,
  `@editable` 필드가 없는 루트의 update)은 빠집니다. 펫스토어의 PurchaseOrder(`read=owner|MANAGER, create=user, cancel=owner,
  delete=MANAGER&owner`, `ship` 은 관리자의 것; 생명주기가 `ship` 과 `cancel` 을 옮기고 `delete: CANCELLED` 라고 말함):

```json
"actions": {"read": ["owner"], "create": true, "delete": false, "ship": false, "cancel": ["owner", "state"]}
```

| 호출한 사람 | `read` | `create` | `delete` | `ship` | `cancel` |
|---|---|---|---|---|---|
| 방문자 | `false` | `false` | `false` | `false` | `false` |
| 고객(USER) - 위의 답 | `["owner"]` | `true` | `false` | `false` | `["owner", "state"]` |
| MANAGER | `true` | `true` | `["owner", "state"]` | `false` | `["owner", "state"]` |
| 관리자 | `true` | `true` | `["state"]` | `["state"]` | `["state"]` |

- 값은 `true`(허용), `false`(거부: 방문자는 401, 그 밖은 403 - 소유자 수준 동작에 비교할 `@owner` 가 없으면 404 나 403), 또는 행이 갖춰야 할 것입니다: `["owner"]` -
  호출한 사람 자신의 행만(`@owner`; 남의 행은 404 이거나 검색에서 빠짐); `["state"]` - 생명주기가 허용하는
  상태에서만(`states:` 가 그 명령을 옮기거나 `delete:` 를 말함; 아니면 409); 둘 다면 `["owner", "state"]`. 한
  행에 대해서는 그 행 자체(`customerId`, `status`)나 TypeScript 클라이언트의 `canX(dto)` 가 알려 줍니다.
- 요청마다 서비스가 하는 바로 그 검사로 정합니다: 서비스 자신의 `AccessPolicy`(생성기가 쓴 인자, `adminRole`
  포함)를 서비스가 쓰는 `CurrentUser` 로 - 여러분의 빈(예: Spring Security 의 것), 없으면
  세션의 사용자. 아무것도 검사하지 않는 서비스(`@access`, `@owner`, `@password`, `@access(admin)` 필드 없음)는 상태를
  빼면 모두 `true`; `@access` 없이 `@owner` 만 있으면 서비스가 하듯 모두 public 입니다. 요청이 주는 키에 붙은 `@owner`
  (`@owner(login)`, 생성되지 않는 키): 방문자의 `create` 는 `false`. `DELETE /{key}` 는 먼저 행을 읽으므로 `read` 도
  필요합니다: 그것만 있으면 `delete` 가 둘 다를, `POST .../delete` 가 함께 있으면 `delete` 만 말합니다. 관리자만 쓰는 필드(`@access(admin)`)는 동작이
  아니므로 여기서 말하지 않습니다.
- 따로 설정은 없고, 엔드포인트의 접근도 여전히 그대로입니다: 답은 묻는 사람 누구에게나 그 사람의 것입니다(방문자는 401 이 아니라 `false`).
- 예제: 펫스토어의 `SchemaInfoTest`(두 언어의 라벨, enum, 참조와 그 표시, 읽기 전용
  필드, 필수와 길이, 검색의 속성과 그 속성 하나로 하는 검색, 그리고 사람마다의 `actions` 와 그것이 허용하는 호출 하나와
  거부하는 호출 하나를 HTTP 로).

## 6-7. 도메인의 검색이 답하는 가장 큰 페이지 (`maxPageSize`, 3.1)
> **동작:** v3 (JPA, MyBatis, MongoDB), Kotlin, layered/ddd/hexagonal · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator (상한 없음)

```yaml
config:
  maxPageSize: 200         # 도메인의 모든 검색이 한 페이지에 200 행까지 답함 (기본 1000)
```

- 도메인에서 스스로 말하지 않는 모든 엔티티의 `@expose(maxPageSize=N)` 입니다(`elasticore-annotation-guide.md`): 검색
  DTO 의 `maxPageSize()` 가 이 값을 돌려주고, `POST /export` 는 이보다 크지 않은 페이지로 읽습니다. 엔티티 자신의 값이 이깁니다(더 작든 크든).
- 엔티티를 지정하지 않은 검색 DTO(`entity=` 없는 `@searchable(pageSize=30)`)도 이 값을 받고, 자신의 `pageSize` 보다 작아지지 않습니다.
- 검색 자신의 기본 페이지 크기보다 작아지지 않습니다: `@expose(pageSize=300)` 인 엔티티는 300 까지 답합니다.
- 도메인의 `env.yml` 에, 또는 폴더의 모든 도메인을 위해 `blueprint/env.yml` 에 씁니다(1-1 절). 도메인 자신의 값이 이깁니다.
- 1 이상의 정수가 아닌 값은 `DSL_WARN`(`env.yml config.maxPageSize=lots: ...`)이고, 검색은 1000 을 유지합니다.
- 예제: `PageSizeBoundTest`(테스트가 생성하는 모드·언어·아키텍처마다 50 과 100 인 엔티티와 엔티티 없는 검색 DTO 옆의 80, 기본 페이지 크기보다 작은 값, `blueprint/env.yml` 의 값, 엔티티 없는 도메인에서도 숫자가 아닌 값).

## 6-8. 이름으로도 읽는 enumeration (`enumInputByName`, 3.0)
> **동작:** 3.0 코드 - JPA, MyBatis, MongoDB, Java, Kotlin, layered, ddd, hexagonal, Spring Boot 3 (Jackson 2)·4 (Jackson 3), 그리고 TypeScript `xxxOf` · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator

```yaml
config:
  enumInputByName: true    # 코드로 주고받는 enumeration 이 상수 이름도 읽는다 (기본값: false)
```

- `@json` 필드가 문자열인 도메인의 모든 enumeration 은 JSON 값 - 요청 본문, 검색과 내보내기도 값을 여기서 받음 - 을
  먼저 코드로, 그다음 상수 이름으로 읽습니다: `APPROVED: 02, approved` 이면 `"02"` 와 `"APPROVED"` 모두
  `APPROVED` 입니다. enum 에 `fromJson(String)` 이 생기고 Jackson 역직렬화기(Boot 4:
  `@JsonCreator`)가 이것을 부릅니다. 생성된 `PropertyEditor` 도 이것을 쓰므로, 그것을 쓰는 코드에도 적용됩니다.
- 쿼리·경로 파라미터(`@RequestParam`, `@PathVariable`)는 이 설정과 상관없이 Spring 이 상수 이름으로
  바인딩합니다.
- 그대로인 것: 출력(`"02"`), DB 컬럼, 그리고 JPA 컨버터·MyBatis 타입 핸들러·MongoDB 컨버터가 읽는 `fromCode`.
  `@Schema` 예시에 `(the constant names are read too)` 가 붙습니다.
- 한 상수의 이름이 다른 상수의 코드이면 그 값이 둘 다를 뜻하므로 거부됩니다:
  `[shop] ApprovalStatus: with enumInputByName the constant APPROVED is also read by its name, which is the code of PENDING`.
- 적용되지 않는 것: 숫자인 `@json` 필드, 그리고 `@json` 이나 `@db` 필드 이름이 `json` 인 enumeration.
- 도메인의 `env.yml` 에, 또는 폴더의 모든 도메인을 위해 `blueprint/env.yml` 에 씁니다(1-1 절). 도메인 자신의 값이 이깁니다. `true`·`false` 가 아닌 값은 `DSL_WARN` 이고 `false` 로 읽습니다.

## 7. apiPath 설정

```yaml
config:
  apiPath: "/api/v1"    # Controller의 기본 API 경로 (기본값: "/api")
```

생성되는 Controller의 `@RequestMapping` 경로에 적용된다:
```java
@RequestMapping("/api/v1/{domainName}/{entityName}")
```

**활용 사례:**
```yaml
# API 버전 관리
apiPath: "/api/v1"
# 결과: /api/v1/user/profile

# 도메인 분리
apiPath: "/api/admin"
# 결과: /api/admin/user/role

# 마이크로서비스 경로
apiPath: "/services/order-api"
# 결과: /services/order-api/order/create
```

**주의사항:**
- 미설정 시 기본값 `/api` 적용
- 슬래시(`/`)로 시작해야 함
- 이미 생성된 Controller에는 영향 없음 (재생성 시 적용)

---

## 7-1. publisher.rules 설정 (3.0)

같은 모델을 어떻게 읽을지 정합니다. **적지 않으면 빌드의 `architecture`·`language` 가 정합니다** (layered Java: 3.0.261028-rc3 부터 `jpa-springboot-v3`).

```yaml
elasticore:
  config:
    publisher:
      rules: [ddd-springboot]
```

### 선택 가능한 번들

| 번들 | 내용 |
|---|---|
| `jpa-springboot` | 2.x 호환 레이어드 구조 (`output = 'v2'`); 설정이 없는 layered Java 는 `jpa-springboot-v3` |
| `ddd-springboot` | 집합체 경계, 불변식, 도메인 이벤트, 값 객체 |
| `hexagonal-springboot` | 위 + 인바운드 포트, 헥사고날 패키지 배치 |
| `jpa-springboot-kt` / `ddd-springboot-kt` / `hexagonal-springboot-kt` | 위 셋의 Kotlin 판 |
| `ts-model` | 브라우저용 DTO, enum, 타입 있는 REST 클라이언트 |
| `mybatis-springboot` | 레이어드 Java 를 MyBatis 로 (`mode: mybatis` 인 도메인이 저절로 받음 - 2.3 절) |
| `ddd-mybatis-springboot` / `hexagonal-mybatis-springboot` | 도메인 모델·헥사고날을 MyBatis 로 (`architecture` 가 ddd·hexagonal 이고 `mode: mybatis` 인 도메인이 저절로 받음 - 2.3 절) |
| `mybatis-springboot-kt` / `ddd-mybatis-springboot-kt` / `hexagonal-mybatis-springboot-kt` | 위 세 MyBatis 번들의 Kotlin 판 (`mode: mybatis` 인 Kotlin 도메인이 저절로 받음 - 2.3 절, 3.1 부터) |
| `mongo-springboot` | 레이어드 Java 를 Spring Data MongoDB 로 (`mode: mongo` 인 도메인이 저절로 받음 - 2.4 절) |
| `mongo-springboot-kt` | `mongo-springboot` 의 Kotlin 판 (`mode: mongo` 인 Kotlin 도메인이 저절로 받음 - 2.4 절) |
| `ddd-mongo-springboot` / `hexagonal-mongo-springboot` (`-kt`) | 도메인 모델·헥사고날을 MongoDB 로, Java (Kotlin) (`architecture` 가 ddd·hexagonal 이고 `mode: mongo` 인 도메인이 저절로 받음 - 2.4 절; 3.1 부터) |

번들은 개별 룰셋의 이름 목록이므로 직접 조합해도 됩니다:

```yaml
      rules: [jpa-springboot-kt, ddd-aggregate, ddd-reference, ddd-value-object-kt]
```

### 우선순위 (4단)

```
1. 도메인    이 env.yml 의 publisher.rules        <- 이 도메인만 예외일 때
2. 루트      blueprint/env.yml 의 publisher.rules  <- 모든 도메인에 (3.1, 1-1절)
3. 프로젝트  -Delasticore.publisher.rules=...      <- 보통 여기서 한 번
4. 내장 기본 architecture·language 에 따라          <- 아무것도 안 적으면 여기 (layered Java: jpa-springboot-v3)
```

도메인은 프로젝트 기본값에서 벗어날 때만 선언합니다. 도메인이 20개여도
`env.yml` 20개를 고칠 필요가 없습니다.

`publisher.suppress` 는 다르게 동작합니다 - 누적됩니다. 프로젝트 수준의
억제 목록에 도메인 수준의 것이 더해집니다.

**팀의 규칙을 더할 때**는 위 목록을 대체하지 않고 **더하는** 빌드 설정을 씁니다.
위에서 어떤 번들이 골라졌든 그 뒤에 붙습니다 (TypeScript 생성에는 붙지 않음):

```gradle
elasticore {
    architecture = 'hexagonal'
    rules = ['com.acme.rules.AcmeDddRules']   // -Delasticore.publisher.rules.add=...
}
dependencies { elasticore project(':acme-rules') }
```

지금 도는 규칙과 순서는 `./gradlew elcore3 -PlistRules` 로 봅니다. 자세한 것은 `elasticore-ddd-customize-guide.md`.

### 선택한 규칙에 DSL 이 선언한 것이 빠졌을 때

도메인이 `@access`, `@owner`, `@password`, `states:`, `@stamp`, `commands:`, `@deleted`, `@snapshot`, `@compute` 를 선언했는데
선택한 규칙에 그것을 맡는 규칙 세트가 없으면 DSL 경고가 나오고, 그 부분은 생성되지 않습니다. 예를 들어
`publisher.rules: [ossie-export]` 인 hexagonal 도메인에 `@access` 엔티티가 있으면:

```text
[shop] Customer declares @access, @owner and @password (jpa-service-access), which the selected rules do not enforce - nothing is checked, derived or hashed. publisher.rules in env.yml replaces the architecture's bundle rather than adding to it, and its list does not name jpa-service-access. To add rule sets to the bundle, leave publisher.rules out and name them in rules = [...] in the elasticore { } block (-Delasticore.publisher.rules.add=...); to keep the list, name jpa-service-access in it.
```

경고의 끝은 선택이 어디서 왔는지에 맞춥니다 (3.0.261124 부터):

| 선택 | 경고가 하라고 하는 것 |
|---|---|
| env.yml 의 `publisher.rules` 목록, 또는 `-Delasticore.publisher.rules` | 목록은 번들을 대신함: 목록에 그 규칙 세트를 적거나, 목록을 빼고 `rules = [...]` 로 규칙 세트를 더함 |
| `jpa-springboot` 을 적은 목록 (3.0.261028-rc3 전의 마법사가 씀) | 목록에서 `jpa-springboot` 을, `elasticore { }` 블록에서 `output = 'v2'` 를 뺌 |
| 2.x 코드 (`output = 'v2'`) | `elasticore { output = 'v3' }` (`elasticore-migration-guide.md`) |
| layered 번들 (`jpa-springboot-v3`) | `Declare architecture = 'ddd' or 'hexagonal', or add the rule set.` 대신 `commands:` (3.0.261125 부터)에는: 명령이 제공되지 않고 TypeScript 클라이언트도 내지 않음. `states:` 와 `@stamp` 는 3.1 부터 순수한 layered 번들(`ddd-*`/`hex-*` 세트를 더하지 않음)에서는 여기서 말하지 않음: 그 번들이 CoreService 에 쓰고(`jpa-service-state`, `elasticore-dsl-guide.md` "생명주기", 9.), `states:` 의 이동은 이 경고가 세는 `commands:` 항목이 아님 |
| MongoDB 의 `commands:` 와 파생 값 | 3.1 부터 JPA·MyBatis 와 같음: `architecture = 'ddd'` 또는 `'hexagonal'` 을 선언 (`ddd-mongo-springboot`, `hexagonal-mongo-springboot`). 생명주기(`states:`)는 3.1 부터 MongoDB 에서도 layered CoreService 에 쓰임 |

경고로 남고 빌드는 계속됩니다. 3.0.261124 전에는 경고가 늘 layered 조언으로 끝났고, `-Delasticore.publisher.rules` 로 준
목록은 아예 검사하지 않았습니다.

### 주의: 이 설정은 규칙엔진이 읽습니다

**`publisher.rules` 는 `@ElastiCore` 애노테이션 프로세서가 읽지 않습니다.**
별도 진입점인 규칙엔진이 읽으므로, 번들을 적어두기만 하면 파일은 설정된 것처럼
보이고 빌드는 그것을 무시하며 아무 경고도 나오지 않습니다.

실행 방법은 `elasticore-rule-guide.md` 의 "내 프로젝트에서 규칙엔진
실행하기" 를 보십시오.

### 언어는 별도 스위치입니다

번들 이름은 *어떤 규칙을 쓸지*만 정합니다. *어느 트리에 어떤 확장자로 쓸지*는
러너의 시스템 프로퍼티가 정합니다:

| 언어 | 스위치 |
|---|---|
| Java (정리 모드 - 3.0.261028-rc3 부터 기본) | 없음, 또는 `elasticore.rules.v3` (선택했다고 밝힐 때) |
| Java (호환 - 2.x 의 코드) | `elasticore.rules.v2` (플러그인에서는 `output = 'v2'`) |
| Kotlin | `elasticore.rules.kt` |
| TypeScript | `elasticore.rules.ts` |

`rules: [jpa-springboot-kt]` 만 적고 스위치를 켜지 않으면 `.kt` 파일이 나오지
않습니다. 도메인 초기화 마법사는 이 둘을 함께 정해주므로 어긋나지 않습니다.

TypeScript 클라이언트(`src/main/ts`)는 서버 코드와 함께 쓰는 두 번째 출력이라 Gradle 플러그인의 `elcore3ts` 태스크가
씁니다. `build` 는 그 태스크를 부르지 않으므로, 빌드마다 함께 쓰려면 `elasticore { typescriptClient = true }` 를 적습니다
(`elasticore-rule-guide.md` "TypeScript 클라이언트"). 적지 않았는데 생성된 클라이언트가 있으면 `elcore3` 가 경고합니다.

---

## 8. Namespace 설정

```yaml
namespace:
  entity: io.example.domain.entity           # JPA Entity 패키지
  dto: io.example.domain.dto                 # DTO 클래스 패키지
  enumeration: io.example.domain.enums       # Enum 클래스 패키지
  repository: io.example.domain.repository   # Repository 패키지
  service: io.example.domain.service         # Service 패키지
  control: io.example.domain.controller      # Controller 패키지
  port: io.example.domain.port              # Transaction Port 패키지
  proto: io.example.proto                    # Protocol Buffer 패키지
  event: io.example.domain.event             # 도메인 이벤트 패키지 (ddd-event 규칙)
  domainService: io.example.domain.service   # 도메인 서비스 패키지 (직접 쓴 것; 아키텍처 테스트가 도메인 코드로 검사)
  inboundPort: io.example.application.port.in          # 인바운드 포트 (UseCase)
  domainRepository: io.example.domain.repository       # 리포지터리 포트 (도메인 소유)
  queryPort: io.example.application.port.out           # 조회 포트 (응용 계층 검색, 기본값 service)
  persistence: io.example.infrastructure.persistence   # 어댑터 + Spring Data
```

`event`는 `@event(...)`를 선언한 애그리거트 루트가 있을 때만 쓰입니다. 선언하지
않으면 이벤트 클래스는 `entity` 패키지에 놓입니다.

`domainService`는 직접 쓰는 도메인 서비스의 패키지입니다: 아키텍처 테스트가 도메인 코드로 검사합니다(`base:`
이면 `base.domain.service`). **`service`(응용 서비스)와 같은 패키지로 두지
마세요** — 도메인 서비스는 도메인의 것이고 응용 서비스는 그 위 계층이라, 같은 자리에
두면 의존 방향이 무너집니다.
`domainService:` 와 `processManager:` 섹션은 3.1 부터 읽지 않습니다(`elasticore-dsl-guide.md` 8장).
`namespace.processManager` 도 읽지 않습니다: 남아 있으면 알림이 나오니(`DSL_WARN` 이 아니라 `-Pstrict` 는 통과) 지우세요.

각 생성 클래스의 `package` 선언과 `import` 문에 사용된다.
`control` 이 없는(그리고 그것을 펼쳐 줄 `base` 도 없는, 8.0) 도메인의 `@expose` 엔티티는 2.x 처럼 REST 컨트롤러를 받지 않고(TypeScript 클라이언트도 그 API 를 받지 않음), 3.0 코드는 DSL 경고로 한 번 알립니다(`[shop] Product is @expose but namespace.control is not set - no controller is generated`). 이때 GraphQL 컨트롤러, `<Domain>ApiErrors` 처리기, 로그인 세션 컨트롤러는 `service` 패키지에 쓰입니다.

**네이밍 권장 패턴:** `{기본패키지}.{도메인}.{타입}`
```
io.company.rental.entity
io.company.rental.dto
io.company.rental.repository
```

### 8.0 한 줄로: `namespace: base`

```yaml
namespace:
  base: com.acme.erp
```

아래 헥사고날 배치를 `com.acme.erp` 아래에 채웁니다. 함께 적은 키는 그 값이 우선합니다. `blueprint/env.yml` 이 있으면 값 없이 적은 키는 대신 루트의 패턴을 씁니다 (1-1절).

| 키 | 패키지 |
|---|---|
| `entity`, `enumeration` | `base.domain.model` |
| `event` / `domainService` / `domainRepository` | `base.domain.event` / `.domain.service` / `.domain.repository` |
| `service` / `dto` | `base.application` / `.application.dto` |
| `inboundPort` / `queryPort`, `port` | `base.application.port.in` / `.application.port.out` |
| `control` | `base.adapter.in.web` |
| `repository`, `persistence` | `base.infrastructure.persistence` |

### 8.1 아키텍처 스타일별 Namespace 프리셋

Namespace는 패키지 배치만 결정하므로, 아키텍처 스타일(레이어드/DDD/헥사고날)은
**룰 변경 없이 설정만으로** 표현할 수 있다.

#### DDD 레이어드 (elasticore-template-ddd 샘플과 동일)

```yaml
namespace:
  entity:      com.acme.shop.domain.model          # 도메인 모델 (Entity, Enum)
  enumeration: com.acme.shop.domain.model
  repository:  com.acme.shop.domain.repository     # 도메인이 요구하는 저장소
  service:     com.acme.shop.application           # 응용 서비스 (트랜잭션 경계)
  dto:         com.acme.shop.application.dto       # 응용 계층의 입출력 형태
  control:     com.acme.shop.interfaces.rest       # 인바운드 어댑터
  port:        com.acme.shop.application.port.out  # 아웃바운드 포트 (아래 참고)
  event:       com.acme.shop.domain.event          # 도메인 이벤트 (도메인의 것)
  domainService: com.acme.shop.domain.service      # 도메인 서비스 (역시 도메인의 것)
  domainRepository: com.acme.shop.domain.repository        # 도메인이 소유한 포트
  queryPort:   com.acme.shop.application.port.out          # 응용 서비스의 검색 포트
  repository:  com.acme.shop.infrastructure.persistence    # Spring Data 는 인프라에
  persistence: com.acme.shop.infrastructure.persistence    # 어댑터도 함께
```

#### 헥사고날 (ports & adapters)

```yaml
namespace:
  entity:           com.acme.shop.domain.model
  enumeration:      com.acme.shop.domain.model
  event:            com.acme.shop.domain.event
  domainService:    com.acme.shop.domain.service
  domainRepository: com.acme.shop.domain.repository            # <Root>RepositoryPort (도메인 소유)
  repository:       com.acme.shop.infrastructure.persistence   # Spring Data 는 인프라에
  persistence:      com.acme.shop.infrastructure.persistence   # 두 포트를 구현하는 어댑터
  service:          com.acme.shop.application
  dto:              com.acme.shop.application.dto
  inboundPort:      com.acme.shop.application.port.in          # <Root>UseCase
  queryPort:        com.acme.shop.application.port.out         # <Root>QueryPort (검색/페이징)
  port:             com.acme.shop.application.port.out         # driven port (port DSL)
  control:          com.acme.shop.adapter.in.web               # driving adapter
```

> 이 프리셋은 build.gradle 의 `elasticore { architecture = 'hexagonal' }` 만으로
> 동작한다 - env.yml 에 `publisher.rules` 를 적지 않아도 `hexagonal-springboot`
> 번들이 적용된다. `domainRepository` 를 빼면 도메인 포트가 Spring Data 와 같은
> 패키지에 놓여 도메인이 인프라에 의존하게 되므로 반드시 분리한다.


#### port가 application 쪽에 놓이는 이유

ElastiCORE의 `port:`로 생성되는 것은 **인터페이스뿐**이다. 구현(어댑터)은
런타임 프록시(`HttpServiceProxyFactory`, `DbmsServiceProxyFactory`)가 만들며
생성 코드가 없다. 헥사고날에서 포트 인터페이스는 application이 소유하고
어댑터가 infrastructure에 속하므로, 생성되는 유일한 파일인 인터페이스는
`infrastructure.port`가 아니라 `application.port.out`에 두는 것이 맞다.

#### 인바운드 포트는 생성된다

아웃바운드 포트가 `port:` DSL이라면, 인바운드 포트는 `hexagonal-springboot`
번들이 만든다: 노출된 애그리거트 루트마다 `<Entity>UseCase` 인터페이스가 생기고,
확장 서비스가 그것을 구현하고, 컨트롤러가 구현 클래스 대신 그것을 주입받는다.
인터페이스는 `service` namespace에 놓이므로, 위 프리셋에서는
`application` / `application.service`가 그 자리다.

DDD 룰셋(`rules: [ddd-springboot]`)과 조합하면 aggregate 경계까지 함께
강제되고, `hexagonal-springboot`는 거기에 인바운드 포트를 더한다. Kotlin은
`ddd-springboot-kt` / `hexagonal-springboot-kt`를 쓴다. 상세는
`elasticore-template-ddd/README.md`와 `elasticore-rule-guide.md` 참고.

### 8.2 Cross-Module Namespace Redirect (멀티 모듈 전용)

멀티 모듈 프로젝트에서 하나의 도메인(env.yml) 내에서 namespace별로 **서로 다른 모듈**에
코드를 생성할 수 있다. `모듈명://패키지명` 형식으로 prefix를 붙여 지정한다.

```yaml
# 예: core-domain 모듈의 blueprint/account/env.yml
namespace:
  # 현재 모듈(core-domain)에 생성
  entity:      com.acme.shop.domain.account.entity
  dto:         com.acme.shop.domain.account.dto
  repository:  com.acme.shop.domain.account.repository
  enumeration: com.acme.shop.domain.account.enums

  # app-admin 모듈에 생성 (cross-module redirect)
  service:     app-admin://com.acme.shop.domain.account.service
  control:     app-admin://com.acme.shop.domain.account.control
  port:        app-admin://com.acme.shop.domain.account.port
```

**동작 방식:**
- Prefix 없는 namespace → 현재 모듈(blueprint가 위치한 모듈)의 `src/main/java/...`에 생성
- `모듈명://` prefix 있는 namespace → 해당 모듈의 `src/main/java/...`에 생성
- 생성된 Java 파일의 `package` 선언에는 순수 패키지명만 사용 (prefix 제거됨)

**사용 조건:**
- `./gradlew elcore` 실행 시 `-Delasticore.modules=...` 시스템 프로퍼티가 설정된
  **멀티 모듈 모드**에서만 동작
- `모듈명`은 `elasticore.modules`에 전달된 경로의 마지막 디렉토리명과 일치해야 함
  (예: `C:/.../app-admin` → 모듈명 `app-admin`)
- 싱글 모듈 프로젝트에서는 prefix가 있어도 현재 모듈에 생성됨 (하위 호환)

**사용 시나리오:**
- Domain 모델(Entity/DTO/Repository)은 공통 모듈(`core-domain`)에 두고,
  비즈니스 로직(Service/Controller)은 애플리케이션 모듈(`app-admin`, `app-batch`)에 분산
- Multi-tenant SaaS에서 공통 스키마는 core에, 애플리케이션별 API는 개별 모듈에 배포

**Gradle 설정 예시 (root build.gradle):**
```groovy
task elcore(type: JavaExec) {
    classpath = project(':core-domain').sourceSets.main.runtimeClasspath
    mainClass = 'io.elasticore.base.extract.ModelExtractor'

    def modules = ['core-domain', 'app-admin', 'app-batch']
    systemProperty 'elasticore.modules', modules.collect { "$projectDir/$it" }.join(',')
    systemProperty 'elasticore.base.path', "$projectDir"

    if (project.hasProperty('mode')) {
        systemProperty 'mode', project.property('mode')
    }
    standardInput = System.in
}
```

---

## 9. Datasource 설정

```yaml
config:
  datasource:
    name: "orderEntityManagerFactory"   # EntityManagerFactory 빈 이름
```

- 다중 데이터소스 환경에서 도메인이 사용할 특정 EntityManagerFactory를 지정
- 풀네임(`orderEntityManagerFactory`) 또는 접미사 제거 약칭(`order`) 모두 사용 가능
- `DbTransactionGateway`가 빈 이름 매핑 시 `EntityManagerFactory` 접미사를 자동으로 제거하여 약칭도 인식

```yaml
# 풀네임 사용
datasource:
  name: "orderEntityManagerFactory"

# 약칭 사용 (동일하게 동작)
datasource:
  name: "order"
```

단일 데이터소스 환경에서는 설정하지 않으면 기본 `primary` EntityManagerFactory를 사용한다.

---

## 9-1. DDL - DB 별 스키마와 마이그레이션 (3.0)

운영 DB 는 `ddl-auto` 로 만들지 않습니다. ElastiCORE 가 **프로젝트의 모든 테이블**(JPA·MyBatis 도메인 모두)을 DB 마다
DDL 로 쓰고, 모델이 바뀌면 **바뀐 만큼을 Flyway 마이그레이션**으로 씁니다. Since: 3.0.261030-rc5

**켜기 - 프로젝트 한 번** (`build.gradle`, 도메인마다가 아님):

```gradle
elasticore {
    ddl {
        databases = ['postgresql', 'oracle']   // h2, postgresql, oracle, sqlserver (postgres, mssql 도 됨)
        migration = 'flyway'                   // 생략·none: 전체 스키마만
        comments = true                        // 각 컬럼의 라벨을 그 주석으로 (기본은 꺼짐)
        oracleVersion = 23                     // 테이블이 도는 Oracle: 23 부터 boolean 은 BOOLEAN (미설정: NUMBER(1))
        erd = 'chartdb'                        // DDL 과 함께 그룹마다 ChartDB 다이어그램 하나 (기본은 꺼짐)
        erdLayout = file('docs/shop.chartdb.json')   // 다이어그램: 테이블 배치를 가져올, ChartDB 에서 내보낸 다이어그램
    }
}
```

**컬럼 주석** (`comments = true`): 각 컬럼의 라벨 - 필드의 `-- 라벨`, 엔티티에는 Hibernate 의 `@Comment` 로 실림 - 을 DB 에 알립니다: H2·PostgreSQL·Oracle 은 `COMMENT ON COLUMN`, SQL Server 는 `MS_Description` 속성. 도메인은 env.yml 의 `ddl.comments` 로 켜고 끕니다. 라벨이 바뀌면 그대로 실행되는 마이그레이션이 됩니다. 기본이 꺼짐인 것은, 주석 없이 쓰인 상태가 처음 켤 때 모든 라벨을 한 마이그레이션으로 받기 때문입니다. Oracle 이 담는 것(UTF-8 로 4000 바이트)이나 SQL Server(7500 바이트)보다 긴 라벨은 실행을 멈춥니다. 끄면 DB 에 이미 있는 주석은 그대로 남습니다 - 지우는 마이그레이션은 없습니다. 컬럼만입니다: 엔티티의 라벨은 쓰지 않습니다.

**Oracle 버전** (`oracleVersion = 23`): Oracle 23 부터 boolean 은 그곳에서 `BOOLEAN` 컬럼입니다 - Hibernate 의 `OracleDialect` 가 그 버전부터 그렇게 매핑합니다. 23 에서 `NUMBER(1)` 이면 `ddl-auto=validate` 가 실패합니다(`found [number (Types#NUMERIC)], but expecting [boolean (Types#BOOLEAN)]`). 23 미만과, 설정하지 않았을 때(기본) boolean 은 `NUMBER(1)` 그대로라, 말하지 않는 프로젝트는 아무것도 바뀌지 않습니다. 테이블이 실제로 도는 Oracle 의 버전을 적습니다: 23 미만에는 `BOOLEAN` 타입이 없습니다. 바뀌는 것은 boolean 하나, Oracle 의 DDL 뿐이고, 프로젝트에 한 값입니다(도메인의 env.yml 은 바꾸지 않습니다). 스키마 파일은 그때 `for Oracle 23 or later` 라고 씁니다. 마이그레이션 상태가 이 값을 기록하므로, Oracle 테이블이 이미 있는 데서 켜면 Oracle 만의 **검토** 마이그레이션이 됩니다: Oracle 은 컬럼이 비어 있을 때만 타입을 바꾸므로(ORA-01439) boolean 컬럼마다 `BOOLEAN` 으로 새로 더하고, 값을 옮기고(1 은 TRUE, 0 은 FALSE, 빈 값은 빈 채로), 옛 컬럼을 지운 뒤 새 컬럼에 그 이름을 줍니다. 그 `NOT NULL`, 그 컬럼이 든 인덱스, 주석도 다시 만듭니다. 이미 있는 행 위에서 실행됩니다: 행을 확인하고 주석을 푸세요. MyBatis 도메인은 boolean 을 `jdbcType=BOOLEAN` 으로 묶고, Oracle 드라이버(ojdbc11 23)는 두 컬럼 어느 쪽에도 그대로 쓰고 읽습니다.

**테이블의 ERD** (`./gradlew elcoreErd`): DDL 을 쓰는 테이블을 [ChartDB](https://chartdb.io) 다이어그램으로 씁니다. `databases` 의 DB 마다 하나씩 - `build/elasticore/erd/{프로젝트}/{db}.json`, `ddl.separate: true` 인 도메인은 `build/elasticore/erd/{도메인}/{db}.json` - ChartDB 의 JSON 가져오기로 엽니다. 각 파일은 그 DB 의 DDL 을 쓰는 스키마에서 그 DB 의 타입으로 쓰므로 테이블·컬럼·키·외래 키가 DDL 과 같고(조인·감사·outbox·블라인드 인덱스 테이블, 테이블 접두어, JOINED 상속의 부모, 임베디드 값의 컬럼 포함), `ddl {}` 와 각 도메인 env.yml 의 `ddl` 을 따르며 자기 설정은 없습니다. DB 를 지정하지 않은 프로젝트는 PostgreSQL 다이어그램 하나를 받습니다. DDL 에 없으므로 enum·composite 타입은 그리지 않습니다. 도메인마다 영역(area) 하나이고, 관계는 ChartDB 의 방향 그대로입니다: 참조되는 테이블에서 키를 가진 테이블로. 코드를 생성한 뒤(`elcore3`) 실행합니다: `elcoreDdl` 처럼 JPA 테이블을 엔티티 소스에서 읽습니다. DDL 과 마이그레이션은 쓰지 않으며, 이 태스크를 실행하지 않는 빌드는 다이어그램을 쓰지 않습니다. 손으로 잡은 배치를 유지하려면 ChartDB 에서 다이어그램을 JSON 으로 내보내 그 파일을 지정합니다 - `erdLayout = file('docs/shop.chartdb.json')`: 이름으로 찾은 테이블은 그 위치·색·영역을 그대로 갖고, 그 파일의 영역과 노트가 유지됩니다. 파일의 다른 내용은 읽지 않으며, 파일에 없는 테이블은 그림 아래에 놓입니다. 다이어그램은 출력입니다 - 모델을 거기서 읽지 않습니다 - 빌드 디렉터리에 있으므로 커밋할 것이 없습니다. Since: 3.1

**DDL 과 함께 쓰는 ERD** (`erd = 'chartdb'`): DDL 을 쓰는 빌드(`elcore3`, 2.x 코드를 유지하는 프로젝트는 `elcoreDdl`)가 그룹마다 테이블을 ChartDB 다이어그램 하나로 함께 씁니다 - `build/elasticore/erd/{프로젝트}.chartdb.json`, `ddl.separate: true` 인 도메인은 `build/elasticore/erd/{도메인}.chartdb.json`. 그룹의 `databases` 중 첫 DB 의 타입으로, `elcoreErd` 와 같은 방식으로 그리며, `erdLayout` 이 파일을 지정하면 그 배치를 따릅니다. DDL 은 그대로 씁니다. 지정하지 않으면(기본) 아무것도 바뀌지 않습니다: 다이어그램이 없고, 생성기에 이 설정이 전달되지도 않습니다. 받는 값은 `chartdb` 하나이고, 다른 값은 실행을 멈춥니다. `elcoreErd` 는 어느 쪽이든 DB 마다 다이어그램을 씁니다. Since: 3.1

**만들어지는 것** (`src/main/resources/`)

| 파일 | 내용 |
|---|---|
| `db/schema-{db}.sql` | 모든 테이블·외래키·인덱스·시퀀스. 매 빌드 다시 생성. 빈 DB 에 `spring.sql.init.schema-locations` 로 실행하거나 DBA 에게 넘깁니다 |
| `db/migration/{db}/V{시각}__init.sql` | 그 DB 이력의 첫 마이그레이션(그때의 전체 스키마) |
| `db/migration/{db}/V{시각}__{무엇}.sql` | 모델이 바뀐 만큼 - `add_customer_email`, `create_visit` ... |
| `db/migration/schema-state.json` | 마이그레이션들이 만든 스키마. 다음 변경은 이것과 비교합니다 |

**마이그레이션 파일과 상태 파일은 커밋합니다** - DB 의 이력입니다. 마이그레이션은 한 번 쓰면 다시 쓰지 않습니다(Flyway 가
checksum 을 봅니다). 손으로 고쳐도 됩니다 - 그 뒤로는 개발자의 파일입니다. `db/schema-*.sql` 은 생성물이라 커밋하지 않아도 됩니다.

```yaml
# application.yml - Spring Boot 가 DB 종류로 폴더를 고릅니다 ({vendor}: h2, postgresql, oracle, sqlserver)
spring:
  flyway:
    locations: classpath:db/migration/{vendor}
```
이미 Spring Boot 의 기본 위치(`db/migration` 바로 아래)에 직접 쓴 이력이 있고 DB 가 하나인 프로젝트는 `locations` 를
바꾸지 않습니다 - Flyway 는 `classpath:db/migration` 아래 폴더까지 읽으므로 `db/migration/{db}/` 의 마이그레이션도 그
이력 뒤에 실행됩니다. `{vendor}` 로 바꾸면 이미 실행한 그 이력을 Flyway 가 찾지 못합니다(아래 표).

의존성: `spring-boot-starter-flyway`(Boot 4; Boot 3 는 `org.flywaydb:flyway-core`)와 DB 별 모듈
(`flyway-database-postgresql`·`flyway-database-oracle`·`flyway-sqlserver`).

**마이그레이션이 쓰는 것**

| 모델의 변화 | 마이그레이션 |
|---|---|
| 엔티티 추가 | `CREATE TABLE` + 외래키 + 인덱스 (다른 스키마의 첫 테이블이면 스키마도) |
| 필드 추가 (선택) | `ADD COLUMN` |
| 필드 추가 (필수 `!`) | 빈 채로 `ADD COLUMN`, `NOT NULL` 은 **검토**로 (있는 행에 값부터) |
| 길이·정밀도 늘림 | `ALTER COLUMN` - DB 마다 문법이 다릅니다 (Oracle `MODIFY`, SQL Server 는 인덱스를 잠시 지웠다 다시) |
| 필수 → 선택 | `DROP NOT NULL` |
| 관계·`@unique`·`@Index` 추가/삭제 | 외래키·인덱스 추가/삭제 |
| 다른 테이블이 이제 가져가는 `@Index` 이름 (테이블 이름 변경, `table.prefix` 추가, 인덱스 이동) | 그 이름의 옛 테이블 인덱스를 먼저 지우고(`drop index uk_coverage_product_code of coverage - jp_coverage takes its name`) 새 테이블에 만듦: PostgreSQL·Oracle·H2 는 한 스키마에 인덱스 이름을 한 번만 둠. 지우는 것은 인덱스이지 행이 아니며, 옛 테이블의 `DROP TABLE` 은 여전히 검토를 기다림 (3.0.261125 부터) |
| 필드·엔티티 삭제, 타입 변경·줄임, 선택 → 필수, 키 변경 | **검토**: 파일 끝에 주석으로 - 데이터를 잃거나 기존 행에서 실패할 수 있는 것 |
| Oracle 테이블이 있는 데서 `oracleVersion` 을 23 이상으로 (또는 다시 해제) | Oracle 만, **검토**: boolean 컬럼마다 다른 타입의 새 컬럼으로 옮겨, 그 컬럼이 자리를 잇습니다 (위) |

검토가 필요한 변경은 빌드 로그에 `REVIEW` 로도 나옵니다. 주석을 풀고(또는 데이터를 옮기는 SQL 을 더해) 커밋하세요.

**이력을 깨는 빌드는 실패합니다** - 그 이력의 마이그레이션과 상태 파일은 쓰지 않고 이유를 말합니다(`db/schema-*.sql` 은 그대로 다시 생성).

| 상황 | 할 일 |
|---|---|
| `schema-state.json` 이 없는데 마이그레이션이 있다 | 버전 관리에서 상태 파일을 되살립니다 |
| 이미 직접 쓴 Flyway 이력이 있는 프로젝트에서 처음 켠다 | DB 가 지금 모델과 같은지 확인하고 한 번 `./gradlew elcore -PddlBaseline` - 첫 마이그레이션 없이 상태만 지금 모델로 씁니다. 이력이 `db/migration/{db}/` 에 있어도, Spring Boot 기본 위치인 `db/migration` 바로 아래에 있어도 같습니다 - baseline 없이 켜면 빌드가 멈춥니다(그 아래 폴더에 쓴 첫 마이그레이션이 모든 테이블을 다시 만들 것이므로) |
| 기본 위치의 이력에 DB 가 둘 이상 | 빌드가 멈춥니다 - `classpath:db/migration` 은 아래 폴더를 모두 읽어 한 DB 에 다른 DB 의 마이그레이션까지 실행합니다. 이력을 DB 마다 `db/migration/{db}/` 로 옮기고 `locations` 를 `classpath:db/migration/{vendor}` 로 한 뒤 `-PddlBaseline` |
| `schema-state.json` 을 읽을 수 없다 (병합 충돌 표시) | 두 브랜치가 각자 마이그레이션을 썼습니다. 마이그레이션은 둘 다 두고, 상태는 나중 것의 것을 택한 뒤 다시 빌드합니다 |
| `databases` 에서 뺐던 DB 를 다시 넣었다 | 그 DB 폴더의 이력을 손으로 지금 모델까지 맞춘 뒤, 상태 파일의 `databases` 에 그 DB 를 더합니다 |
| 이번 빌드의 버전(`V{시각}__`)인 파일이 이미 있다 | 다시 빌드합니다 (시각이 바뀝니다) |

`databases` 에서 뺀 DB 는 경고만 나오고, 그 DB 의 마이그레이션은 거기서 멈춥니다.

**`-PddlBaseline` 으로 넘겨받은 이름** - 상태의 외래키·인덱스 이름은 모델이 붙이는 이름입니다(`fk_{table}_{field}` 등).
직접 쓴 이력으로 만든 DB 는 다른 이름일 수 있습니다 - Hibernate 는 외래키를 해시로 이름 붙이고(`FK` 와 해시)
`@Index(unique)` 를 유일 제약으로 둡니다. 그래서 baseline 이 쓴 상태는 그때의 이름을 `takenOver` 로 적어 두고, 그 이름을 지우거나
지운 뒤 같은 이름으로 다시 만드는 문장은 **검토**로 씁니다 - DB 의 실제 이름으로 바꿔 주석을 푸세요. SQL Server 에서 컬럼을
바꾸며 그 이름을 지웠다 다시 만드는 것은 SQL Server 마이그레이션에서만 검토이고, 다른 DB 에서는 컬럼 변경이 그대로 실행됩니다.
넘겨받은 뒤 마이그레이션이 만든 외래키·인덱스는 이름이 맞으므로 그대로 실행됩니다. baseline 뒤에 `databases` 에 더한
DB 도 `init` 이 모델의 이름으로 만들므로 그 DB 의 마이그레이션은 그대로 실행됩니다(상태의 `takenOverOn` 이 넘겨받은 DB 를 적습니다). 이 기능 전에(3.0.261030-rc6 까지)
`-PddlBaseline` 으로 시작한 상태에는 넘겨받은 이름이 없습니다 - DB 가 지금 모델과 같을 때 `schema-state.json` 을 지우고
`./gradlew elcore -PddlBaseline` 을 한 번 더 돌리면 적힙니다.

**도메인별로 다르게** - 그 도메인의 `env.yml` 에서 필요한 것만 덮어씁니다.

```yaml
config:
  ddl: false                 # 이 도메인은 DDL 에서 뺌 (다른 시스템이 관리하는 테이블을 읽기만 할 때)
```
```yaml
config:
  ddl:
    separate: true           # 별도 DB: db/{domain}/schema-{db}.sql, db/{domain}/migration/... 따로
    databases: [oracle]      # 그 DB 의 종류
    migration: none          # 그 도메인은 스키마만
```
`separate` 가 아니면 모든 도메인이 프로젝트의 DB 하나(파일 하나, 이력 하나)에 들어갑니다. 다른 DB 의 테이블을 가리키는
관계에는 외래키를 걸 수 없어 빼고 경고합니다. 전역 설정 없이 도메인 하나만 `ddl.databases` 로 켤 수도 있습니다.

**JPA 도메인의 테이블** 은 생성된 엔티티 소스(와 `mapping: xml` 의 `orm.xml`)에서 읽습니다 - Hibernate 가 읽는 그대로라
개발자가 고친 엔티티·직접 쓴 엔티티(outbox 등)도 들어갑니다. 이름은 Spring Boot 의 규칙(snake case, 관계 컬럼
`필드_대상키`, 조인 테이블 `소유테이블_속성`), 타입은 Hibernate 의 선택, 길이·NOT NULL 은 `@Size`·`@NotNull` 까지
반영합니다. Envers(`@Audited`) 의 감사 테이블과 `revinfo` 도 쓰며(`rev` 는 Hibernate 처럼 H2·SQL Server 에서 identity 컬럼, PostgreSQL·Oracle 에서 `revinfo_seq`), `application.yml` 의
`audit_table_suffix` 같은 설정을 읽습니다. 2.x 코드를 지키는 프로젝트(`output = 'v2'`)는 `elcoreDdl` 작업이 `elcore` 뒤에 쓰고, 빌드가 컴파일 전에 생성할 때(`generateBeforeCompile`, 기본 켬)만 `processResources` 전에도 씁니다.
테이블을 생성된 소스에서 읽으므로, 코드를 생성하기 전에 `elcoreDdl` 을 돌리면(생성 소스를 git 에서 빼 둔 새 체크아웃) 빌드가
멈추고 소스가 없거나 컬럼을 읽지 못한 엔티티를 알려 줍니다 - `elcore3`(또는 `elcore`)을 먼저 돌리십시오.
타입이 풀리지 않는 필드(`pinnedMemo: PinnedKind` 같은 오타)는 컬럼이 없습니다. 마이그레이션 이력(`schema-state.json`)에 그 컬럼이 있으면 마이그레이션을 쓰지 않고 상태도 그대로 둡니다 - 경고가 필드를 짚어 줍니다. 그래서 지금 컬럼을 지웠다가 타입을 고친 뒤 다시 추가하는 일이 없습니다. `schema-{db}.sql` 은 읽은 모델대로 씁니다.

확인: ElastiCORE 의 JPA 샘플 넷(2.x·헥사고날·Kotlin·펫스토어)이 이 DDL 로 만든 테이블에서 Hibernate
`ddl-auto=validate` 로 기동하는지(H2, 펫스토어는 PostgreSQL·`oracleVersion = 23` 의 Oracle 23·SQL Server 에서도), MyBatis 펫스토어가 Flyway 로
세 DB 에서 도는지, 변경 마이그레이션(ALTER)이 세 DB 에서 실행되는지 CI 가 매번 봅니다.

**한계**: Oracle 에는 `TEXT` 가 없어, JPA 의 `columnDefinition = "TEXT"`(DSL `text`)는 Oracle 에서 CLOB 이 되고 Hibernate
validate 가 거절합니다(`ddl.databases` 에 oracle 이 있으면 경고) - Oracle 이면 `clob` 이나 길이를 쓰세요. 이름에 따옴표를 치지 않으므로 DB 의 예약어인
이름은 쓸 수 없습니다(MyBatis 도메인은 경고).

---

## 9-2. 생성 파일 병합 - 고친 내용을 지키면서 DSL 을 따라가기 (3.0)

생성된 파일을 고쳐도 됩니다. 다음 빌드는 **고친 내용을 남기고 DSL 의 변경도 넣습니다** - git 이 두 브랜치를 병합하듯이.
주석을 달든, 문장을 더하든, 줄을 고치든 종류는 상관없습니다. Since: 3.0.261030-rc5

**대상**: 생성 파일 전부 - Java·Kotlin 소스, MyBatis 매퍼 XML, `orm.xml`(`mapping: xml`), `db/schema-{db}.sql`,
`{domain}-schema.sql`, `*-http-services.properties`, `i18n/*-messages.properties`, `i18n/*-labels*.properties`, gRPC `.proto`, TypeScript 클라이언트(`.ts`).
첫 줄 표시(`//ecd:`)가 붙지 않습니다 - `<!DOCTYPE mapper ...>` 나 `package` 가 그대로 첫 줄입니다. Flyway 마이그레이션은 한
번 쓰면 다시 쓰지 않는 이력이고(9-1), `blueprint/schema.yml` 은 매번 새로 씁니다. 멀티 모듈에서 모듈이 프로젝트 폴더 밖에
있으면 그 모듈의 파일은 첫 줄 표시로 다룹니다(`elasticore-rule-guide.md` 7.5).

**Java·Kotlin 은 소스로 병합합니다**: import 는 줄이 아니라 묶음으로 - DSL 이 넣은 import 와 개발자가 넣은 import 가 둘 다
남고, 개발자가 지운 import 는 지워진 채로. 클래스 안에서 양쪽이 같은 자리에 줄을 **더하기만** 했으면(DSL 의 필드, 개발자의
메서드) 생성된 줄, 개발자의 줄 순으로 둘 다 남기고, 한쪽이 바꾼 줄 바로 옆에 다른 쪽이 더하기만 했으면 바뀐 줄 옆에
더한 줄을 둡니다. 같은 줄을 양쪽이 각자 바꾼 것만 충돌입니다.

**한 번만 생성하는 파일**(`// Initially generated by ElastiCORE;` 표식 - 확장 서비스, 컨트롤러, `@behavior` 엔티티 ...)은
개발자의 코드입니다. 고치기 전에는 DSL 을 따라가고, 고친 뒤에는 DSL 의 변경이 **깔끔하게 합쳐질 때만** 들어옵니다
(`MERGED`) - 예: `@readonly` 를 붙이면 손대지 않은 쓰기 엔드포인트가 개발자 컨트롤러에서도 빠지고, 개발자가 더한 엔드포인트는
남습니다. 개발자가 고친 줄을 DSL 도 바꾸면 **충돌 표시를 남기지 않고** 파일을 그대로 둔 채(`KEPT(yours ...)`) 무엇을 손으로
옮길지 경고합니다 - 개발자 코드가 빌드 중에 깨지는 일은 없습니다. 표식 줄은 그대로 둡니다. 이렇게 남은 컨트롤러가
DSL 이 뺀 엔드포인트(`@expose(methods)`, `@readonly`)를 아직 제공하면 경고가 엔드포인트마다 짚어 줍니다.

**켜기**: 3.0 코드는 기본으로 켜져 있습니다. 끄려면 `elasticore { merge = false }` - 그 뒤로 표시 없는 파일은 개발자의
것으로 보고 건너뜁니다(지우면 표시와 함께 새로 생성). `output = 'v2'`(2.x 코드)는 기본이 꺼짐 - 2.x 가 쓰던 그대로입니다.

**`.elasticore/generated-base.zip` - 생성 파일과 함께 커밋합니다.** 생성기가 마지막에 쓴 그대로(병합 전)를 파일마다 담은 파일 하나입니다
(압축하지 않은 zip). 병합의 기준이라, 클론한 사람(`--depth 1` 도)이 고친 파일도 병합되려면 저장소에 있어야 합니다. 내용이
같으면 바이트도 같아서 생성 결과가 바뀐 만큼만 저장소가 늘어납니다. 옆의 `.elasticore/.gitattributes` 가 binary 로 두고(LFS 도 빼고), `.elasticore/.gitignore` 가 `*.zip` 을 무시하는 프로젝트에서도 다시 넣습니다 - 둘 다 커밋합니다.
**기준 파일과 생성 파일은 같이 다닙니다** - 둘 다 커밋하거나, 생성 파일을 git 에서 빼는 프로젝트라면 `.elasticore/` 도 뺍니다.
기준 파일만 커밋하면 pull 한 뒤 로컬의 옛 생성 파일이 "고친 파일"로 보여 새로 써지지 않습니다.
이전 이름은 `.elasticore/cache` 였습니다. 무언가를 쓰는 첫 빌드가 이름을 바꿉니다(`[elcore3] .elasticore/cache was renamed to .elasticore/generated-base.zip - commit both changes ...`) - 삭제와 새 파일을 커밋하면 되고, 그 밖에 할 일은 없습니다. 둘 다 있으면(브랜치가 옛 파일을 다시 가져옴) 새 파일을 읽고, 옛 파일을 지울 때까지 빌드가 경고합니다.

| 경우 | 빌드가 하는 일 |
|---|---|
| 처음 생성 | 쓰고 캐시에 담음 |
| 고치지 않은 파일, DSL 변경 | 새로 씀 |
| 고친 파일, DSL 그대로 | 그대로 둠 - `UNCHANGED(your edits kept)` |
| 고친 파일, DSL 변경 | 병합 - `MERGED(your edits kept)` |
| 개발자와 DSL 이 같게 바꿈 - 빈 줄, 줄 끝 공백만 다름 | 병합, 개발자의 모양대로 - 충돌 아님 (들여쓰기, 줄 안의 공백은 다름으로 셈) |
| 고친 줄을 DSL 도 바꿈 | **충돌** - 파일에 `<<<<<<< yours` / `=======` / `>>>>>>> elasticore` 를 남기고 빌드 실패. 표시를 정리할 때까지 계속 실패하고, 정리한 내용이 그 뒤의 기준 |
| 파일을 지움 | 다시 생성 - 생성된 그대로 다시 받는 방법 |
| DSL 이 더 만들지 않음 | 고치지 않았으면 지우고, 고쳤으면 남기고 경고(그 뒤로 개발자 파일). 고치지 않았어도 남는 소스가 아직 쓰는 클래스(와 같은 이름의 매퍼 XML)는 남기고 쓰는 파일을 알림(`still uses it - kept`) - 쓰는 곳이 없어진 다음 빌드에서 지움 |
| `language` 를 바꿈 (java <-> kotlin) | 이전 언어의 파일은 위와 같이 정리 - 새 언어의 파일이 같은 클래스를 선언하므로, 고치지 않은 파일은 소스가 그 클래스를 써도 지움. 고친 파일은 남기고 그 새 파일을 알리는 경고 - 고친 내용을 그리로 옮기고 이전 파일을 지움 (그때까지 빌드에는 같은 클래스가 둘) |
| 캐시에 없는 자리에 다른 파일 | 덮어쓰지 않고 알림 (캐시 파일이 없으면 요약이 git 에서 가져오라고 함) |
| 첫 줄 표시로 생성된 파일(이전 버전, 2.x) | 아래 "표시가 있던 프로젝트" |

**표시가 있던 프로젝트** (이전 버전이 첫 줄 `//ecd:` 와 함께 쓴 파일 - 2.x 에서 올라온 프로젝트 포함): 따로 옮기는 명령은
없습니다. 병합하는 빌드가 그 파일을 처음 다룰 때 **파일마다** 표시를 떼고 캐시에 넣습니다 - 단 그 파일의 원래 생성본(기준)을
**표시의 해시로 확인할 수 있을 때만**. 추측한 기준으로 병합하면 엉뚱한 변경이 조용히 섞이기 때문입니다.

| 표시가 있는 파일 | 첫 병합 빌드 |
|---|---|
| 고치지 않음(해시가 내용과 같음) | 그 내용이 기준. 표시를 떼고 DSL 대로 씀. 사용자 블록 `// !----` 은 해시처럼 병합에서도 빠지고 2.x 가 다시 쓸 때의 자리(import 블록은 `package` 줄 아래, 나머지는 닫는 줄 앞)에 들어감 - 다음 빌드부터는 고친 내용과 같음. DSL 이 이 파일을 바꾸지 않았으면 표시만 떼고 블록은 그 자리에 둠 |
| 고침 - 이번 빌드가 만드는 것이 해시와 같음(모델·생성기가 그대로) | 그것이 기준. 표시를 떼고 고친 내용을 남김 |
| 고침 - 2.x 프로젝트를 `output = 'v3'` 로 올리는 첫 빌드 | 빌드가 2.x 코드를 메모리에서만 한 번 더 만들어(`[elcore3] upgrade : ...`) 해시가 같은 것을 기준으로, 고친 내용을 3.0 코드에 병합. 이 빌드는 모든 도메인을 한 번에(`-Pdomain` 이면 멈춤). 무엇을 할지는 아무것도 쓰지 않고 미리 봅니다: `./gradlew elcoreMigrationCheck` (`build/elasticore/migration-check.md`, Java 만; `elasticore-migration-guide.md`) |
| 고침 - 기준을 확인할 수 없음 | 표시를 두고 전처럼 건너뜀(`SKIP(user-modified)`, 한 번만 생성하는 파일은 `SKIP(user-owned)` 과 경고). 지우면 새로 생성 |

고친 파일을 DSL 이 바꾸면(위 세 번째 줄) 그 사용자 블록도 병합에서 빠지고 2.x 의 자리로 들어갑니다 - 고친 줄만 병합됩니다.
DSL 이 바꾸지 않은 파일(두 번째 줄)은 블록까지 그대로 남습니다. 다만 블록을
그 자리로 온전히 돌려놓을 수 없는 파일 - import 블록이 둘 이상이거나, 코드 블록이 import 블록보다 위에 있음 - 은 블록을
고친 내용으로 그 자리에 둔 채 병합합니다(충돌이 날 수 있고, 잃는 것은 없음). 병합이 충돌하면 그 파일도 블록을 그 자리에 둔
채 충돌 표시를 씁니다 - 블록이 충돌 표시의 한쪽에 들어가 해결하며 지워지지 않게.

그래서 한동안 캐시로 다루는 파일과 표시가 남은 파일이 섞여 있을 수 있고, 파일마다 자기 규칙을 따릅니다. 파일마다의
`UNCHANGED(your edits kept)`·`MERGED`·`KEPT`·`SKIP` 과 요약 한 줄이 어디에 있는지 말합니다:
`=== merge: 3 merged with your edits / 1 kept as yours / 0 conflict(s) / 2 still stamped (edited, base not confirmed) ===`
과 그 아래 표시가 남은 파일 목록.

- `-Pforce` 는 병합하는 파일에 적용되지 않습니다. 빌드에 늘 켜 둔 설정이 고친 내용을 지우면 안 되기 때문입니다.
- **git 병합에서 충돌이 나면** (두 브랜치가 각자 모델을 바꿔 생성한 경우):
  1. `.elasticore/generated-base.zip` 는 한쪽을 고릅니다 - `git checkout --ours .elasticore/generated-base.zip`.
  2. 충돌한 생성 파일은 **캐시와 같은 쪽**을 고릅니다 - `git checkout --ours <파일>`. 빌드하면 다른 쪽의 DSL 변경이 다시
     들어옵니다. 캐시와 다른 쪽을 고르면 캐시 쪽 브랜치의 DSL 변경이 "개발자가 지운 것"으로 보여 조용히 빠질 수 있습니다.
  3. **양쪽 브랜치가 같은 생성 파일을 각자 손으로 고쳤다면** 그 파일은 직접 합칩니다 - 양쪽의 생성된 줄과 고친 줄을 모두
     남깁니다. 한쪽만 고르면 다른 쪽이 고친 것이 빠집니다.
  4. **이름이 바뀌기 전의 브랜치**에는 `.elasticore/cache` 가 남아 있습니다(그 파일에 수정/삭제 충돌). 기준은 1 에서 고른 쪽입니다: 그 브랜치 쪽을 골랐다면 `git checkout <브랜치> -- .elasticore/cache` 와 `git mv -f .elasticore/cache .elasticore/generated-base.zip`, 아니면 `git rm .elasticore/cache`.
- 기준 파일을 읽을 수 없으면(깨짐) 아무것도 쓰지 않고 실패합니다. git 에서 다시 받으세요. `generated-base.zip` 파일만 지우면 다음 빌드는 기준 파일에
  없는 파일 중 지금 생성되는 것과 다른 것을 모두 건드리지 않고 알립니다 - 생성된 그대로 받을 파일은 지웁니다. `.elasticore/`
  폴더째 지우면 처음 병합하는 프로젝트로 보아, 늘 덮어쓰던 `orm.xml` 과 메시지 파일은 전처럼 새로 씁니다.
- 줄 단위 병합이라, 양쪽이 **바로 이웃한 줄**을 고쳐도 충돌로 봅니다(git 과 같음).

---

## 10. Resource 설정

```yaml
config:
  resource:
    - "https://example.com/shared-models.yml"
    - "https://example.com/common-entities.yml"
```

- 외부 URL에서 YAML 모델 파일을 다운로드하여 도메인 모델에 포함
- 다운로드된 파일은 `_resource/model-{N}.yml` 형식으로 로컬 캐시
- 바이트 비교를 통해 내용이 동일하면 파일 쓰기를 생략 (불필요한 I/O 방지)
- HTTP 리다이렉트(301, 302, 307, 308) 자동 처리
- 여러 도메인에서 공통 모델을 공유할 때 유용

---

## 11. 완전한 env.yml 예시

```yaml
elasticore:
  enable: true
  config:
    domainName: rental
    framework: springboot3
    mode: jpa
    j2ee: 17
    apiPath: "/api/v1"
    testCode: "true"

    table:
      prefix: rental_
      autoJoin: false

    jpa:
      useQueryMethod: true

    annotations:
      genid: "genid(io.example.util.IdGenerator.newId)"
      stringarray: "@entity:Convert(converter = io.example.util.StringArrayConverter.class)"
      audit: "@entity:EntityListeners(AuditingEntityListener.class)"

    datasource:
      name: "primaryEntityManagerFactory"

    resource:
      - "https://shared.example.com/common-models.yml"

  namespace:
    entity: io.example.rental.entity
    dto: io.example.rental.dto
    enumeration: io.example.rental.enums
    repository: io.example.rental.repository
    service: io.example.rental.service
    control: io.example.rental.controller
    port: io.example.rental.port
```

---

## 12. 도메인 범위 지정 코드 생성 (`-Pdomain`)

특정 도메인만 선택적으로 DSL을 갱신하고 Java 소스를 재생성할 수 있는 기능이다.
이를 통해 대규모 프로젝트에서 하나의 도메인만 수정했을 때 빠르게 재생성하거나,
원격 DSL URL 갱신을 특정 도메인만 대상으로 수행할 수 있다.

### 12.1 Gradle 설정 필수 단계

사용자의 프로젝트 `build.gradle` 파일의 `elcore` 태스크에서 `-Pdomain` 옵션을 전달해야 한다.
기존 `-Pmode` 포워딩과 동일한 패턴으로 다음 3줄을 추가한다:

```groovy
task elcore(type: JavaExec) {
    // ... 기존 설정 ...
    
    if (project.hasProperty('domain')) {
        systemProperty 'elasticore.domain', project.property('domain')
    }
}
```

이 설정이 없으면 `-Pdomain` 옵션이 무시되고 전체 도메인 처리가 실행된다.

### 12.2 사용 예시

**단일 도메인 처리:**
```bash
./gradlew elcore -Pdomain=hr
```
`hr` 도메인만 `env.yml`을 로드하고 DSL을 갱신하며, Java 소스를 재생성한다.

**다중 도메인 처리 (콤마 구분):**
```bash
./gradlew elcore -Pdomain=hr,bbs
```
`hr`과 `bbs` 도메인만 처리한다.

**Validation 모드와 조합:**
```bash
./gradlew elcore -Pmode=valid -Pdomain=hr
```
`hr` 도메인만 DSL 검증을 실행하고, 검증 오류 시 빌드 실패한다.

### 12.3 동작 세부

`-Pdomain` 은 **2단계 필터**로 동작한다. Cross-domain 참조(`@extend`, `@audited`, 공용 템플릿 등) 가 깨지지 않도록, DSL 자체는 모든 도메인을 로드한다.

#### 1단계: DSL 로딩 (모든 도메인)
- 모든 도메인의 `env.yml` 과 DSL 을 로드한다
- 전역 타입 참조 검증 (`validateGlobalTypeReferences`) 이 전체 모델을 대상으로 수행된다
- `schema.yml` 도 전체 엔티티·enum 기준으로 정상 재생성된다

#### 2단계: 필터 적용
- **퍼블리시(소스 생성)**: 지정 도메인만 Java 소스를 재생성한다. 나머지 도메인은 이전 생성물이 그대로 보존된다.
- **원격 URL 새로고침**: 지정 도메인의 `config.resource` HTTP(S) URI 만 새로 다운로드한다. 나머지 도메인은 기존 `_resource/model-N.yml` 캐시를 재사용한다 (네트워크 접근 0회).

#### 캐시가 없는 도메인
필터에서 제외된 도메인이 과거에 한 번도 실행된 적이 없어 `_resource/` 캐시가 비어 있다면, 해당 원격 리소스는 로드되지 않고 다음 경고가 출력된다:
```
[DomainFilter] Skipping remote resource (no cache): <url>
```
필요하면 `-Pdomain` 없이 full elcore 를 한 번 실행해 캐시를 초기화한 뒤 다시 필터 모드로 전환한다.

### 12.4 schema.yml 동작

필터 사용 여부와 무관하게 `schema.yml` 은 **전체 도메인 기준으로 재생성**된다. 모든 도메인 DSL 이 로드되어 `SchemaCodePublisher` 가 완전한 엔티티 집합을 집계하기 때문이다.

### 12.5 유즈케이스

**대형 프로젝트 빠른 개발 사이클:**
- 여러 도메인 중 `hr` 도메인만 수정하고 엔티티 추가
- `./gradlew elcore -Pdomain=hr`로 빠르게 생성
- 다른 도메인의 코드는 건드리지 않음

**원격 DSL 선택적 갱신:**
- 프로젝트가 여러 원격 `config.resource` URL을 참조
- 특정 도메인의 URL만 갱신하고 싶을 때 `-Pdomain` 사용
- 불필요한 네트워크 I/O와 시간 절약

**멀티 모듈 프로젝트:**
- `./gradlew elcore -Pdomain=account,order`로 특정 도메인만 처리
- 결과적으로 여러 모듈에 코드가 생성될 수 있음
- 나머지 모듈의 도메인은 완전히 스킵됨

---

## 12-1. 가이드 언어 (`guides`)

생성할 때마다 이 가이드들이 `src/main/resources/blueprint/` 에 영어로 복사됩니다. 한국어가 편한 팀은 한국어 가이드를
받습니다. 파일 이름은 같고, 옆의 색인도 그 가이드를 따릅니다:

```gradle
elasticore {
    guides = 'ko'                 // en (기본) | ko - 플러그인 없이는 -Delasticore.guides=ko
}
```

3.0.261031-rc7 까지는 가이드가 한국어뿐이었습니다. 가이드가 없는 언어를 적으면 경고를 내고 영어 가이드를
복사합니다. `guides` 가 없으면 blueprint 에 이미 있는 한국어 가이드(글자의 5% 이상이 한글)는 한국어로 남고, 빌드가 그렇게
알립니다 (3.0.261113-rc13 부터. 그 전에는 업그레이드하면 알림 없이 영어판으로 바뀌었습니다).

---

## 13. Best Practices

**Namespace 네이밍 규칙:**
- 도메인별로 독립적인 패키지 구조를 유지한다
- `{기본패키지}.{도메인}.{타입}` 패턴을 일관되게 사용한다
- 도메인 간 패키지 충돌을 방지하기 위해 도메인명을 반드시 포함한다

**Multi-Mode 사용 시 주의사항:**
- `jpa,uml` 등 복수 모드 사용 시 모든 산출물이 동시에 생성됨
- 운영 환경에서는 필요한 모드만 지정하여 불필요한 파일 생성을 방지한다
- `uml` 모드는 개발 시 엔티티 관계 확인용으로 활용하고, 운영 빌드에서는 제외를 권장

**autoJoin 성능 영향:**
- `autoJoin: true`는 모든 연관 엔티티에 JOIN FETCH를 적용하므로, 연관 관계가 많은 엔티티에서는 쿼리가 복잡해질 수 있음
- 대부분의 경우 `autoJoin: false` (기본값)로 두고, 필요한 필드에만 `@fetchjoin`을 개별 적용하는 것이 성능상 유리
- 단순 조회가 많은 도메인에서는 `autoJoin: true`가 N+1 문제를 효과적으로 방지

**테스트 코드 생성:**
- `testCode: "true"` 설정 후 첫 빌드에서 테스트 파일이 생성됨
- 생성된 테스트는 기본 CRUD 검증에 유용하며, 비즈니스 로직 테스트는 별도 작성 권장
- 복합 키 엔티티도 자동으로 올바른 테스트 코드가 생성됨
