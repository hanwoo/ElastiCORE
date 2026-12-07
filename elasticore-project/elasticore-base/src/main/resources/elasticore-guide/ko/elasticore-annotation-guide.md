# ElastiCORE Annotation Guide

> **버전 표기 규칙**: 각 어노테이션에 `Since: x.x` 표기가 있는 경우, 해당 버전 이상에서만 사용 가능합니다. 표기가 없는 어노테이션은 ElastiCORE 1.0부터 사용 가능합니다.
**동작:** 표시가 있는 절은 거기서만 동작합니다. **안 됨:** 은 그 밖에서 무엇이 되는지 적습니다 - 빌드 중단, 경고, 또는 생성 안 됨.

필드나 `meta:` 줄에서 `@` 뒤의 단어를 ElastiCORE 가 읽지 않으면 3.0 코드(`elcore3`)에서 DSL 경고이고(`elcoreValidate -Pstrict` 는 실패), 경고는 필드와 가장 가까운 어노테이션을 짚어 줍니다(`[petstore] Category.description: @requird is not an annotation ElastiCORE reads - did you mean @required?`) - 단 `:` 나 `.` 가 든 이름(`@jpa:Version`, `@dto:...Mask(...)`), env.yml `annotations:` 가 선언한 이름, 자체 규칙 세트를 더한 프로젝트의 모든 단어(그 팀의 마커)는 예외입니다. `(` 를 닫지 않은 어노테이션도 DSL 경고입니다 - 그 인자는 읽히지 않습니다(`[shop] Product.name: @length( is not closed - its arguments are not read`). 따옴표 안의 괄호(`@pattern("^(A|B)$")`)는 해당하지 않습니다.

## 1. Entity Meta Annotations

엔티티 선언부(`meta:`)에 사용하는 어노테이션. 복수 조합 가능.

### @expose
DTO, Repository, Service, Controller, SearchDTO 자동 생성. 기본적으로 string 필드는 auto(값에 `%` 가 있으면 like, 아니면 정확 일치), datetime 필드는 between 검색 자동 적용.
```yaml
Product:
  meta: entity @expose(pageSize=30)  # Controller 포함 전체 CRUD 생성, 검색 한 페이지 30 건 (적지 않으면 20)
```
`@expose(30)`(2.x)도 같은 페이지 크기입니다. 다른 값과 함께 쓸 때는 이름을 붙여 씁니다: `@expose(pageSize=30, methods="...")`.

#### @expose(maxPageSize=N) - 검색이 답하는 가장 큰 페이지
> **Since: 3.0** (3.0.261203 다음 3.0 릴리스. 3.0 규칙엔진과 런타임 라이브러리의 `PageableObject`)
> **동작:** v3 (JPA, MyBatis, MongoDB), Kotlin, layered/ddd/hexagonal · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator (상한 없음)

검색은 `pageSize` 를 **1000** 까지 받습니다. 그보다 크면 `pageSize` 가 1 보다 작을 때처럼 400 이고, 메시지는
`pageSize must be at most 1000, not 5000` 입니다. 상한이 없을 때는 `POST /search {"pageSize":100000000}` 한 번으로
테이블 전체를 읽을 수 있었고, 공개 검색은 계정도 필요 없습니다. `maxPageSize` 로 엔티티마다 다른 상한을 정합니다:
```yaml
AuditLog:
  meta: entity @expose(pageSize=50, maxPageSize=200)   # 기본 50 건씩, 최대 200 건
```
- 상한은 검색 자신의 기본 페이지 크기보다 작아지지 않습니다: `@expose(2000)` 은 2000 까지 받으므로, `pageSize` 를
  적지 않은 검색도 그대로 답합니다.
- 검색 DTO 가 `maxPageSize()`(`PageableObject` 의 것을 덮어씀, 1000 이 아닐 때만 생성)로 상한을 말하고
  `getPageable()` 이 검사하므로, JPA·MyBatis·MongoDB 와 검색 DTO 로 페이지를 넘기는 포트까지 모든 검색에 상한이 걸립니다.
- `POST /export`(`methods="...,export"`)는 `maxPageSize` 보다 크지 않은 페이지로 행을 읽습니다. 내보내기 행 수 한도는 그대로입니다.
- 1 이상의 정수가 아닌 값은 DSL 경고이고, 검색은 1000 을 유지합니다.
- 런타임 라이브러리의 `io.elasticore.springboot3.dto.PageableObject`(env.yml 의 `interface.pageable`)를 쓰면 3.0 검색
  DTO 는 모두 `maxPageSize()` 를 씁니다(1000 이어도). 인터페이스 자체에는 상한이 없어서, 그 위의 2.x 코드는 전처럼 페이지를 넘깁니다.
- env.yml 에 자기 pageable 인터페이스를 지정한 프로젝트(`interface.pageable`, 런타임 라이브러리의 것이 아닌 것)는
  그 인터페이스에서 상한을 정합니다. `maxPageSize` 는 생성되지 않습니다.

#### @expose(methods="...") - Controller 가 제공할 엔드포인트
> **Since: 3.0** (3.0.261105-rc10. 3.0 규칙엔진. 2.x 생성기는 읽지 않음)
> **동작:** v3, Kotlin, TypeScript client · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator (생성 안 됨)

Controller 가 제공할 것을 나열합니다. 적지 않은 것은 생성하지 않습니다. 이름은 `create`·`read`·`search`·`update`·
`delete`·`export`(아래) - `update` 는 `PUT /` 와 `PUT /batch`, `delete` 는 `DELETE /{id}` 와 `POST /delete` 입니다. 짝 중 하나만은 `updateOne`(`PUT /`), `updateBatch`(`PUT /batch`), `deleteOne`(`DELETE /{id}`), `deleteBatch`(`POST /delete`) 입니다 (3.0.261117-rc17). `GET /schema/info` 는 남고, `@expose(..., schema=false)` 면 빠집니다. 무엇을 답하는지는 `elasticore-env-guide.md` (6-6, `schemaInfo: model`) 에 있습니다.
TypeScript 클라이언트(`XxxApi.ts`)도 그것만 부르고, 헥사고날/DDD 유스케이스(`XxxUseCase`)도 적은 쓰기만 약속합니다.
Service 는 모든 메서드를 그대로 둡니다 - 도메인에서는 계속 부를 수 있습니다. `methods` 가 없으면 지금처럼 전체 CRUD 이고, `export` 는 적은 곳에만 생깁니다.
```yaml
Country:
  meta: entity @root @expose(pageSize=300, methods="read,search")   # 애플리케이션이 채우는 조회용: 조회·검색만
Notice:
  meta: entity @root @expose(pageSize=20, methods="read,search,create")
```
- 3.0.261116-rc16 까지는 `methods` 옆의 페이지 크기가 빠졌습니다(검색이 20 건씩). 3.0.261117-rc17 부터 `@expose(50, methods="...")` 도 50 건입니다.
- 값은 `@Index(columnList="a,b")` 처럼 따옴표 안의 목록 하나입니다. 쉼표 뒤 공백은 괜찮고, 따옴표가 없으면 첫 이름만 읽힙니다.
- 모르는 이름은 DSL 경고이고 아무것도 제공하지 않습니다(`methods="raed,search"` 는 search 만) - 오타는 엔드포인트를
  줄일 뿐 늘리지 않습니다. `methods=""` 는 여섯 가지 중 아무것도 제공하지 않습니다.
- 나중에 줄이면, 고치지 않았거나 다른 곳만 고친(merge 되는) 생성 Controller 에서 엔드포인트가 빠집니다. 빠질 엔드포인트를
  직접 고친 Controller 는 그대로 남고, 빌드가 아직 제공하는 엔드포인트를 짚어 줍니다.

#### export - 검색 결과를 CSV 파일이나 .xlsx 통합 문서로
> **Since: 3.0** (3.0 규칙엔진. 2.x 생성기는 읽지 않음)
> **동작:** JPA, MyBatis, MongoDB; Java, Kotlin; layered, ddd, hexagonal; TypeScript client · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator (생성 안 됨)

`methods` 에 적은 곳에만 생깁니다 - `methods` 가 없으면 다섯 가지 그대로입니다. `POST .../search` 옆에
`POST /api/<domain>/<entity>/export` 가 생기고, TypeScript 클라이언트에 `exportXxx(body)`(`Blob`)가 생깁니다. 본문은 모두 생략할 수 있습니다:
```json
{ "search": { "name": "Puppy" }, "sortCode": "name+", "columns": ["itemId", "name", "unitCost"], "headers": ["번호", "펫", "가격"], "format": "csv" }
```
- 행: `search`(같은 검색 DTO)로 `POST .../search` 가 하는 검색 - 그 조건, 검색의 `@access`, `@owner` 필터 - 의 모든 페이지를
  `sortCode` 순서로 씁니다(없으면 검색 자신의 순서, `sortColumn` 도. 그 뒤에 키를 붙여, 같은 값의 행이 두 페이지 사이에서 움직이지 않게 합니다).
  페이지는 차례로 읽으므로, 그 사이에 바뀐 행은 들어갈 수도 빠질 수도 있습니다. 순서는 검색처럼 검색의 응답이 보여 주는 것만
  적을 수 있습니다(4.2 "검색이 정렬할 수 있는 것"): 그 밖의 것은 한 바이트도 쓰기 전에 400 `no-such-property` 입니다.
- `columns`: 응답 DTO 의 속성을 그 순서로(`@ref` 는 그 이름으로, `productName`). 없으면 모든 속성을 DTO 의 순서로. `headers`:
  열마다 하나씩 제목. 없으면 열마다 요청 언어(`Accept-Language`)의 라벨 - `i18n/<domain>-labels_<lang>.properties`
  (`@label(en=...)`, `labelLanguage`. 응답 DTO 의 키, 다음에 엔티티의 키) - 이고, 라벨이 없으면 이름입니다.
- `labels`: 코드가 아니라 요청 언어의 라벨로 쓸 enumeration 열 - `["status"]`, 모두는 `"*"`(`"labels": "*"`).
  `label_<lang>` 컬럼(`ko` 는 `label_ko`, 라벨 파일에서), 없으면 라벨 컬럼(라벨 파일의 기본 파일, 없으면 enumeration 의
  `label`, `name`, `desc`, `description`, `title`), 그것도 없으면 코드입니다. 내보내기의 열이 아니거나 enumeration 이 아닌
  이름은 400(`export.labels`)입니다. 통합 문서에서 라벨은 문자열 셀입니다.
- 값은 응답 JSON 이 보여 주는 그대로입니다: `@Mask` 로 가린 값, enum 은 코드(`labels` 가 고르지 않으면), 금액과 날짜도 쓰인 그대로.
  `=`, `+`, `-`, `@`, 탭, 캐리지 리턴으로 시작하는 문자열은 앞에 `'` 를 붙여 스프레드시트가 실행하지 않게 합니다
  (CSV injection). 숫자에는 붙이지 않습니다.
- CSV: BOM 이 붙은 UTF-8, RFC 4180 따옴표, CRLF. `"format": "xlsx"` 나 `Accept:
  application/vnd.openxmlformats-officedocument.spreadsheetml.sheet` 이면 .xlsx 이고, 애플리케이션에 Apache POI 가 있어야
  합니다(`implementation 'org.apache.poi:poi-ooxml:5.5.1'`. 런타임은 가져오지 않습니다) - 없으면 406. 통합 문서에서 숫자는 숫자
  (15자리를 넘으면 문자열), 날짜는 날짜(`@format` 이 일부만 보여 주면 그 문자열), 문자열은 수식이 되지 않습니다. 시트 하나는 1,048,575 행까지입니다.
- `elasticore.export.max-rows`(`application.yml`, 정하지 않으면 100,000. `elasticore-env-guide.md` 6-4)보다 많으면 아무것도
  쓰기 전에 건수와 함께 400 입니다. 응답에 없는 열, 길이가 다른 `headers`, csv·xlsx 가 아닌 `format` 도
  400 입니다. 도중의 실패(데이터베이스 연결이 끊기는 등): CSV 파일은 중간에서 끝나고, .xlsx 는 오류로 응답합니다.
- 예제: 펫스토어의 `Item`, `PurchaseOrder`(`ExportTest`, `ExportLimitTest`), `elasticore-template-mybatis` 의 `Gadget`.

### @service
`@expose`와 동일하나 Controller 생성 제외. 내부 서비스 용도.
```yaml
InternalData:
  meta: entity @service(20)
```

### @repository
> **동작:** v3 (JPA), Kotlin · **안 됨:** MyBatis (mode: mybatis) (경고); 2.x 생성기와 2.x 호환 출력 (거기서는 키가 있는 엔티티마다 이미 리포지토리가 있음)

Repository 와 도메인 helper 의 getter(`CatalogRepositoryHelper.getSupplier()`)만 만들고, Service·Controller·API 는 만들지
않습니다. 직접 쓴 코드가 읽고 쓰는 테이블 - 코드 테이블, 로그 - 에 씁니다: `@expose` 는 API 를 열고, `@service` 는 아무도
부르지 않는 서비스를 만듭니다. 3.0 코드는 `@expose`·`@service`·`@repository` 가 있는 엔티티에만 리포지토리를 만들고,
2.x 는 키가 있는 엔티티마다 만들었습니다. Since: 3.0.261113-rc13
```yaml
Supplier:
  meta: entity @repository
  fields:
    supplierId: string(10) @id
    name: string(50)!
```
옆에 `@expose` 나 `@service` 가 있으면 전과 같이 그것이 정합니다. 키가 없는 엔티티는 아무것도 생기지 않습니다. `elasticore-template-ddd`
에서 확인 (`CatalogApiTest`: helper 로 저장하고 읽음, `/supplier` 엔드포인트 없음).

### @readonly (엔티티)
> **Since: 3.0** (3.0 규칙엔진. 2.x 생성기는 읽지 않음)
> **동작:** v3, Kotlin, TypeScript client · **안 됨:** 2.x generator (생성 안 됨)

조회만 하는 엔티티. Controller 는 조회 엔드포인트(`read`·`search`·`schemaInfo`)만 생성하고 생성·수정·일괄 수정·삭제는
제외. v3 Service - Java, 그리고 3.0.261120 부터 Kotlin (그 전에는 Kotlin 서비스가 쓰기 메서드를 남겼음) - 와 TypeScript 클라이언트도 조회만 남김. 필드의 `@readonly`(서버가 정하는
필드, §2.2)와 다름.
```yaml
CommonCode:
  meta: entity @expose @readonly
```

### @restExclude(메서드, ...) - deprecated
> **Since: 3.0** (3.0 규칙엔진. 2.x 생성기는 읽지 않음). `@expose(methods="...")` 로 대체되어 **deprecated**:
> 계속 적용되고, 빌드가 같은 엔드포인트가 되는 `methods` 목록을 - 그런 목록이 없으면(`batchUpdate` 없는 `update`) 가장 가까운 것과 달라지는 점을 - 알려 줍니다.
> **동작:** v3, Kotlin · **안 됨:** 2.x generator (생성 안 됨)

지정한 메서드만 제외. 이름은 Service 메서드(`save`·`update`·`batchUpdate`·`delete`·`deleteById`·`updateBySpecification`)와
Controller 엔드포인트(`create`·`read`·`search`·`update`·`batchUpdate`·`deleteBatch`·`deleteById`·`schemaInfo`). v3 출력에서는
뺀 메서드를 부르는 메서드도 함께 빠짐(`update` 를 빼면 `batchUpdate` 도). 빠지는 짝과 2.x 호환 번들과의 차이는
`elasticore-rule-guide.md` 의 `@restExclude` 설명 참고.
```yaml
Notice:
  meta: entity @expose @restExclude(batchUpdate, deleteById)
```

> 엔티티의 `@readonly`·`@expose(methods)`·`@restExclude` 는 3.0 규칙엔진(`elcore3`)이 읽습니다. 2.x 생성기(`output = 'v2'` 의 `elcore`)는
> 읽지 않고 모든 메서드를 생성합니다.

### @audited
> **동작:** JPA · **안 됨:** MyBatis (mode: mybatis) (빌드 중단)
JPA Envers `@Audited` 어노테이션 추가. 데이터 변경 이력 추적용 (dependency 설정 필요).
```yaml
Order:
  meta: entity @audited
```

### @pageable
페이징 처리 지원. 기본 pageSize=20.
```yaml
Article:
  meta: entity @pageable(50)
```

### @abstract
추상 엔티티. 테이블 생성 안함, 상속 전용.
```yaml
AuditEntity:
  meta: entity @abstract
```

**`@abstract(entity)` - 계층의 루트.**
> **동작:** v3 (JPA), Kotlin · **안 됨:** MyBatis (mode: mybatis) (빌드 중단); 2.x-compatible output (output = 'v2') 와 2.x generator (일반 `@abstract` 로 읽음)

키가 있는 추상 `@Entity` 입니다. 그 자체로는 저장되지 않고, 하위 클래스들을 리포지토리 하나와 서비스 하나로 함께 읽습니다:
```yaml
Code:
  meta: entity @abstract(entity) @expose(20) @jpa:Inheritance(strategy = InheritanceType.TABLE_PER_CLASS)
  fields:
    code: string(10) @id
    name: string(50)!
StatusCode:
  meta: entity @extend(Code)
```
- `@Entity` 와 `@Table` 이 붙고, 적어 둔 `@jpa:Inheritance` 는 유지됩니다. 리포지토리, Q 클래스, 읽기·검색·수정·삭제를 하는 서비스가 생깁니다.
- 생성은 없습니다. `save`, POST, `toEntity`, TypeScript 클라이언트의 `create`, `hexagonal` 의 생성 유스케이스가 없고, 생성된 Kotlin 서비스 테스트도 인스턴스를 만들지 않습니다. 이 루트를 가리키는 관계는 `em.getReference` 로 쓰고, `EntityManager` 를 받지 않는 매퍼 오버로드는 DTO 에 그 값이 있으면 예외를 던집니다.
- `@jpa:Inheritance` 에는 `TABLE_PER_CLASS` 나 `JOINED` 를 적어야 합니다. 하위 클래스마다 자기 테이블을 전제로 생성하는데, 기본값인 `SINGLE_TABLE` 은 그 테이블을 주지 않기 때문입니다.
- `TABLE_PER_CLASS` 에서는 추상 클래스에 테이블이 없고, 각 하위 클래스의 테이블이 그 컬럼을 갖습니다. 행이 여러 테이블에 있으므로 이 루트를 가리키는 관계에는 외래키가 없습니다. 키는 모든 하위 테이블에 걸쳐 유일해야 하며, 데이터베이스가 이를 강제하지는 않습니다. Hibernate 가 여기서 identity 컬럼을 거부하므로 키를 identity 로 둘 수 없습니다. `IDENTITY` 를 뜻하는 `@sequence` 는 생성을 멈추고, `@sequence(SEQUENCE)` 는 동작합니다.
- 키를 상속받는 하위 클래스에는 리포지토리와 서비스가 생기지 않고, 거기에 `@expose` 나 `@service` 를 적으면 경고가 나옵니다. 그 행은 직접 만든 리포지토리로 씁니다.
- 키가 없는 루트와 `mode: mybatis` 는 생성을 멈춥니다. 2.x 생성기와 `output = 'v2'` 는 일반 `@abstract` 로 읽습니다. Ossie 내보내기에는 일반 `@abstract` 처럼 이 루트의 dataset 이 없습니다.
- Oracle 23 에서는 하위 클래스를 포함해 어떤 엔티티든 boolean 컬럼에 빌드의 `ddl { oracleVersion = 23 }` 이 필요합니다(env 가이드 9-1). 없으면 프로젝트 DDL 은 `NUMBER(1)` 을 쓰는데 Hibernate 는 이 버전부터 `BOOLEAN` 을 기대해서 `ddl-auto=validate` 가 실패합니다.
- 루트(또는 루트가 확장하는 `@abstract` 틀)에 둔 `@deleted` 는 모든 하위 클래스의 행을 남깁니다: [@abstract(entity) 계층의 @deleted](#abstractentity-계층의-deleted) 를 보세요.

### @extend(ParentEntity)
> **동작:** JPA; MyBatis (mode: mybatis) 는 `@abstract` 부모만 · **안 됨:** MyBatis (mode: mybatis) 에서 `@abstract` 가 아닌 부모 (빌드 중단)
부모 엔티티 상속. `extends ParentEntity` 생성.
```yaml
User:
  meta: entity @extend(AuditEntity)
```
어느 도메인의 Entity 나 DTO 도 아닌 부모는 오류가 아니라 DSL 경고입니다 (`unresolved @extend parent 'X' - no matching Entity or DTO found in any domain`, `elcoreValidate -Pstrict` 는 이것으로 실패):
직접 작성한 클래스를 일부러 부모로 둘 수 있습니다. 전체 클래스 이름(`com.acme.support.BaseRecord`)으로 적으세요 - 찾아보지 않습니다. 단순 이름이면 경고합니다. 다른 도메인의 부모(`common` 의 공통 `@abstract` 기반 클래스)는 단순 이름 `@extend(AuditEntity)` 로 적고, 그 도메인에서 import 됩니다 - 3.0 코드가 쓰는 모든 모드, 언어, 아키텍처에서. 부모는 자기 도메인에 그대로 있고 다른 도메인은 복사본을 두지 않습니다: 타입 이름은 모든 도메인에서 하나뿐입니다 (두 도메인이 같은 이름을 선언하면 DSL 경고 - 하나의 이름을 바꾸세요). 2.x 처럼 도메인을 붙여 `common:AuditEntity` 로 적어도 같게 읽습니다.

### @embeddable
> **동작:** JPA, MyBatis (mode: mybatis) · **안 됨:** MyBatis (mode: mybatis) 에서 다른 값 객체, 관계 또는 컬렉션을 담은 값 객체 (빌드 중단)
JPA `@Embeddable` 값 객체. 주소, 좌표 등에 사용.
```yaml
Address:
  meta: entity @embeddable
```

v3 의 DDD·hexagonal 과 layered MyBatis(`mode: mybatis`) 에서는 DTO 가 값 객체를 **클래스 그대로** 담으므로, DTO 필드에 붙는 규칙이
값 객체의 필드에 붙습니다 (`jpa-value-object-boundary`):

```yaml
CreditCard:
  meta: entity @embeddable
  fields:
    creditCardNumber: string(30)! @writeonly   # 응답에 나가지 않음, 요청에 없으면 400
    creditCardExpDate: string(5)!
```

```java
@NotNull
@Size(max=30)
@JsonProperty(access=JsonProperty.Access.WRITE_ONLY)
@Column(name = "credit_card_number", nullable = false, length = 30)
private String creditCardNumber;

// PurchaseOrderDTO
@Valid
private CreditCard creditCard;
```

값 객체의 컬럼은 그것을 담는 엔티티의 테이블에 생깁니다. 그래서 어느 엔티티가 값 객체를 **선택으로**
담으면(`shipTo: Address @Embedded`, `!` 없음) 그 값 객체의 `!` 필드는 컬럼에 `nullable = false` 를 붙이지
않습니다 (3.0.261022-rc1 부터, v3). 값이 오면 DTO 가 필수 필드를 검사하고(400), 값이 없는 행은 그대로 저장됩니다.
전에는 배송지를 보내지 않은 주문이 `NULL not allowed for column "ZIPCODE"` (400 `required`) 로 저장되지 않았습니다.
- 담는 엔티티가 **다른 도메인**에 있어도 같습니다(`common` 의 `Address` 를 `shop` 의 주문이 선택으로 담음).
- 선택으로 담은 값 객체 **안의** 값 객체(`contact: Contact @Embedded` 의 `place: Place! @Embedded`)도 선택입니다 -
  바깥 값이 없으면 안쪽 컬럼도 비기 때문입니다.
- 필수로 담는 표시는 `!`, `@required`, `@nn` 입니다. 늘 필수로만 담는 값 객체(`card: Card! @Embedded`,
  `card: Card @Embedded @required`)는 지금처럼 NOT NULL 입니다.

> **주의**: 값 객체는 통째로 교체됩니다. 응답에 없는 `@writeonly` 필드를 가진 값 객체를 읽어서
> 그대로 다시 저장하면 그 필드는 비어서 옵니다 - 필수면 400, 선택이면 null 로 저장됩니다.
> 카드처럼 **생성할 때만 받는 값**에 쓰고, 수정이 필요하면 값 전체를 다시 받으세요.

v3 매퍼는 `@writeonly` 값을 엔티티 -> DTO 로 복사하지 않습니다(`@password` 와 같음). 서버 코드가
`findById` 한 DTO 를 `update` 에 다시 넘겨도 저장된 해시가 "새 비밀번호"로 들어가지 않습니다.

### @table(name) / @tbl(name)
테이블명 명시적 지정. 미지정시 엔티티명을 snake_case 변환.
```yaml
UserProfile:
  meta: entity @table(user_profile_tbl)
```
env.yml 의 `table.prefix` 는 이 이름 앞에도 붙습니다 (2.x 와 같음): `prefix: jp_` 에서 `@table(PL_QUOT)` 은 테이블 `jp_pl_quot` 입니다. 쓴 그대로의 이름(데이터 사전)을 쓰려면 `table.prefix` 를 빼고 `@table` 마다 전체 이름을 쓰세요.

### @schema(name)
> **Since: 2.1.260409**

DB 스키마 지정. `@Table(schema="name")` 생성. 엔티티별 개별 지정 또는 env.yml `tableSchema`로 도메인 전체 일괄 지정 가능.

**엔티티별 지정** (우선순위 높음):
```yaml
Customer:
  meta: entity @schema(schema_a)
  fields:
    id: long @id @sequence
    name: string(100)
# 생성: @Table(name="customer", schema="schema_a")
```

**도메인 전체 지정** (env.yml):
```yaml
tableSchema: schema_a
# 해당 도메인의 모든 entity에 schema="schema_a" 적용
```

우선순위: 엔티티 `@schema` > env.yml `tableSchema`

### @Index(name, columnList, unique)  / @idx
데이터베이스 인덱스 정의. `@Table(indexes=...)` 생성.
```yaml
Message:
  meta: entity @Index(name="idx_msg_date", columnList="create_date,status")
```

`columnList` 에는 테이블의 컬럼 이름을 씁니다. 참조는 그 이름과 키 이름을 이은 컬럼이라
(layered 에서 키가 `productCode` 인 `product` 는 `product_product_code`) 아키텍처에 따라 달라집니다.
테이블에 없는 이름은 빌드 때 경고가 나고, 있는 컬럼을 함께 알려 줍니다 - 그대로면 테이블 생성이 실패합니다
(JPA; MyBatis 는 도메인이 DDL 을 쓸 때).

### @rollup
> **동작:** JPA · **안 됨:** MyBatis (mode: mybatis) (빌드 중단)
부모 테이블로 컬럼 통합. 자신의 테이블 생성 안함. `@id`가 있는 상위 entity를 `@extend`한 상태에서 사용.
```yaml
Item:
  meta: entity
  fields:
    id: long @id @sequence
    name: string
    dtype: string @formula("dtype")

Album:
  meta: entity @extend(Item) @rollup
  fields:
    artist: string
```
판별값(`@DiscriminatorValue`)은 `@rollup(discriminator=ALB)`(또는 `value=`·`type=`), 없으면 `@rollup(target=...)`(또는
`entity=`), 그것도 없으면 엔티티 이름(`"Album"`)입니다. `@rollup(Item)` 처럼 이름 없이 쓴 값은 판별값이 아닙니다 - 2.x 와
3.0 의 모든 번들이 같습니다.

### @terms(용어, 동의어, …)
업무에서 이 엔티티를 부르는 이름과 동의어. 필드와 `metrics:` 의 지표에도 씁니다. 코드 생성에는 영향이 없고,
Apache Ossie 시맨틱 모델(`ossie-export`)의 `ai_context.synonyms` 로 나갑니다 (DSL 가이드 "업무 지표와 업무 용어").
```yaml
PurchaseOrder:
  meta: entity @root @terms(order, purchase, 구매) -- 주문
Item:
  meta: entity @root @terms(pet, 반려동물) -- 판매 품목
  fields:
    unitCost: money(10.2)! @terms(price, 가격)
```

---

## 2. Field Annotations

### 2.1 기본키

#### @id
JPA Primary Key. `@Id` 생성.
```yaml
userId: long @id
```

#### @sequence
> **동작:** JPA; MyBatis (mode: mybatis) 는 키의 IDENTITY 만 · **안 됨:** MyBatis (mode: mybatis) 에서 다른 전략(`@sequence(SEQUENCE)` ...) 이나 키가 아닌 필드 (빌드 중단)
자동 증가. `@GeneratedValue(strategy = GenerationType.IDENTITY)` 생성.
```yaml
id: long @id @sequence
```
id
#### @genid
저장 직전(`@PrePersist`) 키가 비어 있으면 값을 만들어 넣습니다. 무엇을 만드는지는 길이로 정해집니다.

| DSL | 생성 코드 | 값 |
|---|---|---|
| `string @id @genid` | `java.util.UUID.randomUUID().toString()` | UUID (36자) |
| `string(n) @id @genid` | `IdUtils.newId(n)` | n자 (n ≥ 4): 엔티티 클래스 전체 이름(패키지 포함)에서 딴 3자 + 영숫자 난수 n-3자 (UUID 아님) |
| `string @id @genid(com.acme.Ids.next)` | `com.acme.Ids.next()` | 직접 만든 정적 메서드 |

```yaml
orderId: string(36) @id @genid   # 36자 ElastiCORE ID
id:      string @id @genid       # UUID
```

### 2.2 데이터 제약

#### @length(n) / @len(n) / @size(n)
문자열 길이 제한. `@Column(length=n)` + `@Size` 생성. 타입 괄호 방식 우선 사용 권장.
```yaml
name: string(100)                    # 권장: 타입에 직접 지정
title: string @size(min=5, max=200)  # 복합: min/max 동시 지정
password: string(255)! @length(min=8)   # 타입 길이 + 최소 길이 -> @Size(min=8 , max=255)
```
타입 길이(`string(255)`)와 `@length(min=..)` 를 함께 쓰면 최대는 타입 길이, 최소는 `@length` 의 값입니다.
(2.x 에서는 이 조합에서 최소 길이가 조용히 빠졌습니다.)

#### @default(value)
필드 기본값. 스마트 인용부호 처리: 큰따옴표 유지, 작은따옴표를 큰따옴표 변환, 미지정시 자동 추가.
```yaml
status: string @default("ACTIVE")        # 그대로 유지
category: string @default('GENERAL')     # 큰따옴표로 변환
isActive: boolean @default(true)
processType: ProcessType @default(ProcessType.HANG)
createdAt: datetime @default(now)        # LocalDateTime.now() - date, time, timestamp(Instant) 도 now
```

**서버가 정하는 생성 시각**은 `@readonly` 와 함께 씁니다 - 손으로 `beforeSave` 를 쓰지 않아도 됩니다:

```yaml
orderedAt: datetime @readonly @default(now)   # 만들 때 그 시각, 요청 값은 무시, 수정해도 그대로
joinedOn:  date @readonly @default(now)       # 오늘
```

엔티티 필드의 초기값(`= LocalDateTime.now()`)이라 행이 만들어질 때 정해지고, `@readonly` 라 요청이 보낸 값은
쓰이지 않으며, 수정할 때는 DB 에서 읽은 값이 그대로 남습니다. DTO 에는 기본값이 붙지 않습니다(날짜 기본값은 DTO 에서
뺌). `timestamp` 의 기본값도 `now` 든 다른 값(`@default(java.time.Instant.EPOCH)`)이든 엔티티에만 붙습니다(3.0.261022-rc1
부터 - 전에는 DTO 에도 `@Builder.Default ... = java.time.Instant.EPOCH` 가 붙었습니다). 마지막 수정 시각처럼
**매번 바뀌는** 값은 `@jpa:org.springframework.data.annotation.LastModifiedDate` 와 `@EnableJpaAuditing` 을 씁니다.

#### @notnull / @notblank / @required
NOT NULL 제약. `@Column(nullable = false)` 생성. `@id`와 함께 사용 불필요.
```yaml
email: string(100) @notnull
```

#### @updatable(false)
수정 불가 필드. `@Column(updatable = false)` 생성.
```yaml
createdDate: datetime @updatable(false)
item:        Item @ManyToOne @updatable(false)   # 리뷰는 처음 정한 상품에 남는다
```
DDD·헥사고날 번들에서 다른 루트로 가는 참조는 식별자 필드(`itemId`)로 쓰이므로, 그 식별자 필드가 `@updatable(false)` 를
물려받습니다: `@Column(name = "item_item_id", updatable = false)` 이고, 매퍼는 행에 값이 없을 때(생성)만 씁니다 - 수정
요청이 다른 `itemId` 를 보내도 저장된 값과 응답은 처음 상품 그대로입니다.

#### @readonly / @noinput - 서버가 정하는 필드
> **동작:** v3, Kotlin · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator - JSON 의 `READ_ONLY` 뿐, 매퍼는 그 필드를 그대로 씀 (생성 안 됨)
응답에는 나가고 **요청으로는 받지 않는** 필드입니다. 가입일·등급·처리 번호처럼 서버 코드가 값을 정하는
필드에 씁니다. `@noinput` 은 같은 뜻의 별칭입니다.

```yaml
Member:
  meta: entity @root @editable @expose(20)
  fields:
    memberId: long @id @sequence
    name: string(50)!
    joinedAt: date @readonly          # 서비스의 beforeSave 가 채운다
    grade: string(10)! @noinput       # 필수 컬럼이지만 요청은 보내지 않는다
```

| 생성물 | 2.x 호환 (`jpa-springboot`, `output = 'v2'`) | v3 번들 (`jpa-springboot-v3` - 레이어드 Java 의 기본값, DDD·헥사고날, Kotlin) |
|---|---|---|
| DTO `@JsonProperty(access=READ_ONLY)` | 있음 | 있음 |
| DTO `@Schema(... accessMode = READ_ONLY)` | 없음 | 있음 |
| DTO `@NotNull` / `@NotBlank` (`!`, `@notblank`) | 남음 | **빠짐** - 요청이 보낼 수 없는 값이므로 |
| 매퍼 엔티티 -> DTO (응답) | 씀 | 씀 |
| 매퍼 DTO -> 엔티티 (`toEntity`, `mapping(dto, entity, ...)`, EntityManager 판 포함) | 씀 | **쓰지 않음** |
| 엔티티 컬럼 (`nullable = false` 등) | 그대로 | 그대로 - 서버가 채워야 합니다 |

v3 생성 결과 (Java, 위 `Member`):

```java
// MemberDTO.java
@Schema(description = "grade" , requiredMode=Schema.RequiredMode.REQUIRED, accessMode = Schema.AccessMode.READ_ONLY )
@Size(max=10)
@JsonProperty(access=JsonProperty.Access.READ_ONLY)
private String grade;

// LibraryMapper.java - mapping(MemberDTO from, Member to, boolean isSkipNull, MappingContext c)
setVal(from.getMemberId(), to::setMemberId, isSkipNull);
setVal(from.getName(), to::setName, isSkipNull);
// joinedAt, grade 는 없습니다. 반대 방향 mapping(Member from, MemberDTO to, ...) 에는 있습니다.
```

값은 서버 코드가 넣습니다. 확장 서비스의 `beforeSave` 는 생성·수정·일괄 수정·조건 수정 네 경로가 모두 지나갑니다.

```java
@Override
protected void beforeSave(Member entity) {
    if (entity.getJoinedAt() == null) entity.setJoinedAt(LocalDate.now());
}
```

v3 에서 `string(10)! @readonly` 필드에 클라이언트가 값을 보낸 POST 는 200 이고, 응답에는 `beforeSave` 가
넣은 값이 나갑니다. DTO 에 `@NotNull` 이 남아 있으면 같은 요청은 400 (`must not be null`) 입니다 - Jackson 이
값을 버린 뒤에 검사하기 때문입니다.

주의:
- v3 에서는 **서버 코드가 DTO 에 넣은 값도 매퍼가 버립니다.** `dto.setGrade("A")` 다음 `service.save(dto)` 를
  하던 코드는 값이 저장되지 않습니다. 엔티티에 넣으세요 (`beforeSave`, 루트의 메서드).
- `@id` 에 붙은 `@readonly` (`@id @genid @readonly`) 는 JSON 입력만 막습니다. 매퍼는 식별자를 계속 씁니다.
- 엔티티 필드에 붙이면 그 엔티티의 모든 DTO 에 적용됩니다. `dto.yml` 의 DTO 가 템플릿 필드를 다시 적으며
  `@readonly` 를 붙이면 **그 DTO 의 매핑만** 이 필드를 쓰지 않습니다.
- `@jpa:CreatedDate`·`@jpa:Version` 같은 영속성 필드는 `@readonly` 없이도 v3 매퍼가 쓰지 않습니다 (§2.8).
- springdoc 은 `@JsonProperty(access=READ_ONLY)` 만으로도 OpenAPI 에 `readOnly: true` 를 냅니다. v3 의
  `@Schema(accessMode = READ_ONLY)` 는 같은 사실을 `@Schema` 만 읽는 도구에도 적어 둡니다.

DDD 번들에서 나뉜 루트(`XxxBase`)의 `@readonly` 필드는 여전히 잠긴 필드입니다: setter 는 `protected` 이고
`creation()` 에 setter 가 있습니다. 서버 코드는 새 루트에 `entity.creation().setLoanDate(v)` 로 넣고, 그 뒤에는
루트의 메서드로 바꿉니다. **만든 뒤에 바뀌는 서버 값**(반납일, 상태)은 `@behavior` 가 맞습니다 - 요청으로
받지 않는 것은 같고, `creation()` 에도 없어 루트의 메서드만 바꿉니다 ([@behavior](#behavior--엔티티-행위-ddd-룰셋)).

| | `@readonly` | `@behavior` (필드) |
|---|---|---|
| 적용되는 엔티티 | 모든 엔티티, v3 번들 | DDD 번들의 나뉜 루트만 (`@editable` 루트·멤버에서는 경고만) |
| 요청 (JSON, 매퍼) | 받지 않음 | 받지 않음 |
| 나뉜 루트의 `creation()` | 있음 - 새 루트에 서버 코드가 넣음 | 없음 |
| 바꾸는 쪽 | 서버 코드 (`beforeSave`, 루트의 메서드) | 루트의 메서드 |

`creation().setX(null)` 은 새 루트에서 아무 일도 하지 않습니다 (요청이 보내지 않은 값이 `@default` 를 덮지 않게
하는 장치). 값을 지우는 길이 아니므로, 지우려면 루트의 메서드에서 `protected` setter 를 부릅니다.

#### @min(value) / @max(value) / @min(value, '메시지')
숫자 범위 검증. Bean Validation `@Min`/`@Max`(BigDecimal 은 `@DecimalMin`/`@DecimalMax`) 생성.
두 번째 인자로 메시지를 줄 수 있습니다.
```yaml
age: int @min(18) @max(65)
unitPrice: bigdecimal(12.2)! @min(0.01, '단가는 0보다 커야 한다')
onHand: int! @min(0, '재고는 음수가 될 수 없다')
```

**DDD 번들에서는 루트의 도메인 규칙이기도 합니다.** DTO 는 요청이 들어올 때 검사하고(400, 필드별 메시지),
루트 엔티티의 불변식 리스너는 **저장할 때마다** 같은 조건을 검사합니다(422). 도메인 서비스가 재고를 음수로
만드는 것처럼 요청을 거치지 않는 변경도 막힙니다. 그래서 필드 하나에 대한 규칙은 `@invariant` 대신 필드에
쓰면 됩니다. `@invariant` 는 **두 필드 이상을 비교하는 규칙**에만 씁니다.

#### @minsize(n, '메시지') / @maxsize(n, '메시지') - 컬렉션 개수
> **동작:** v3, Kotlin, TypeScript client · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator - `@maxsize` 와 메시지는 빠지고 `@minsize` 는 `@Size(min=n)` 만 (생성 안 됨)
컬렉션이 담을 멤버 수. DTO 에는 `@Size(min=n, message=...)` (n 이 1 이상이면 `@NotNull` 도 - 목록을 아예 보내지 않아도 400), DDD 루트에는 저장 시점 검사(422)가 됩니다.
최소 개수는 컬렉션이 아예 없을 때(null)도 위반입니다. n 이 1 이상이면 TypeScript 클라이언트의 `validate...()` 도
같은 메시지로 먼저 검사합니다 - `if (!partial && (value.lines == null || value.lines.length < 1)) errors.lines = "..."`
(부분 수정 `partial` 에서는 묻지 않음). `...Fields` 상수에는 컬렉션이 들어가지 않습니다.
검색 DTO 의 목록도 두 표시를 받습니다(3.0.261125 부터; 그 전에는 버려졌음): `postIds: List<Long> @search(in) @maxsize(200)` 은
`@Size(max=200)` 이 되어, 더 긴 목록은 쿼리를 만들기 전에 400 입니다(3.6). Java 와 Kotlin; 거기에는 `@NotNull` 을 더하지 않습니다.
```yaml
lines: List<SalesOrderLine> @OneToMany(mappedBy="order") @minsize(1, '수주에는 품목이 하나 이상 있어야 한다')
```
DTO 를 `dto.yml` 에서 직접 선언하고 같은 필드를 다시 적으면 그 필드는 DSL 선언을 따르므로, 요청 단계(400)
검사를 원하면 DTO 필드에도 적습니다. 저장 시점 검사(422)는 엔티티의 선언만으로 항상 걸립니다.

#### @pattern('정규식', '메시지') / @pattern(regexp="...", message="...")
> **동작:** v3, Kotlin, TypeScript client · **안 됨:** 2.x-compatible output (output = 'v2') - 위치 형식은 무시되고, 메시지가 있는 이름 형식은 컴파일되지 않음 (생성 안 됨)
문자열이 정규식과 **전체가** 맞아야 한다는 규칙. DTO 에 Bean Validation `@Pattern` 이 생기고(요청 검사, 400),
TypeScript 클라이언트의 `validate...()` 도 같은 정규식과 메시지로 검사합니다.
`@min` 처럼 값(정규식) 다음에 메시지를 적습니다. 이름을 붙인 형식도 같습니다.
```yaml
isbn:  string(13)! @id @pattern('^[0-9]{13}$', 'ISBN must be 13 digits') -- ISBN, 13 digits
code:  string(10) @pattern('^[A-Z]{3}[0-9]+$') -- Shelf code          # 메시지 생략
range: string(13) @pattern(regexp="^[0-9]{10,13}$", message="10 to 13 digits")
email: string @pattern(regexp="^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$", message="Invalid email")
```
생성되는 DTO (v3 / Kotlin 번들):
```java
	@Schema(description = "ISBN, 13 digits" , requiredMode=Schema.RequiredMode.REQUIRED )
	@NotNull
	@Pattern(regexp = "^[0-9]{13}$", message = "ISBN must be 13 digits")
	@Size(max=13)
	private String isbn;

	@Schema(description = "Shelf code"  )
	@Pattern(regexp = "^[A-Z]{3}[0-9]+$", message = "Shelf code is not in the expected form")
	@Size(max=10)
	private String code;
```
TypeScript 클라이언트:
```ts
else if (value.isbn && !new RegExp("^(?:^[0-9]{13}$)$").test(String(value.isbn))) errors.isbn = "ISBN must be 13 digits";
```
- **메시지**는 생략할 수 있습니다. 그러면 서버와 클라이언트 모두 `"<라벨> is not in the expected form"` 이라고 합니다
  (라벨은 `--` 주석, 없으면 필드 이름).
- **백슬래시는 두 번** 씁니다. 정규식은 Java 문자열 리터럴의 내용으로 그대로 들어가기 때문입니다: `\\d`, `\\.`.
  `[0-9]` 같은 문자 클래스가 더 쉽습니다. `\d` 처럼 하나만 쓰면 Java 는 컴파일하지 않고(`illegal escape character`)
  TypeScript 는 `d` 로 읽으므로, 생성할 때 DSL 경고가 납니다:
  `Book.digits: @pattern has \d, which a string literal does not read as a backslash. Write it doubled (\\d) or use a class such as [0-9].`
- **Kotlin** 에서는 문자열 템플릿이 되는 `$`(영문자, `_`, `{` 앞의 `$`)를 `\$` 로 바꿔 씁니다. DSL 에는 Java 와 똑같이 적습니다.
  `@pattern('^\\$USD[0-9]+$', 'write it as $USD100')` -> `@Pattern(regexp = "^\\\$USD[0-9]+$", message = "write it as \$USD100")`.
  정규식 끝의 `$` 는 그대로입니다.
- 정규식 안의 **쉼표**는 괜찮습니다(`{10,13}`). 메시지는 따옴표와 괄호 밖의 첫 쉼표 뒤입니다.
  정규식에 `=` 가 들어가면 이름 붙인 형식을 쓰고, 그 값은 큰따옴표로 감쌉니다(작은따옴표 값은 공백에서 끊깁니다).
- **문자열 필드에만** 붙습니다. 날짜 필드의 `@pattern(yyyyMMdd)` 는 지금처럼 날짜 형식(`@DateTimeFormat` / `@JsonFormat`)입니다.
- **DTO 와 TS 클라이언트에만** 들어갑니다. 엔티티(`@Column` 만)와 검색 DTO 에는 없고, `@min` 과 달리 DDD 루트의
  저장 시점 검사(422)도 아닙니다. 정규식은 Swagger `example` 로도 쓰지 않습니다(예시 값이 아니므로).
- 2.x 호환 출력(`jpa-springboot`)은 바뀌지 않았습니다: 이름 붙인 형식에 메시지까지 있을 때만 여러 줄
  `@jakarta.validation.constraints.Pattern( regexp="...", msg="..." )` 를 쓰는데, `msg` 는 Jakarta `@Pattern` 에 없는
  속성이라 컴파일되지 않습니다. 이 수정은 v3 / Kotlin / TypeScript 번들의 출력입니다.

### 2.3 검색 어노테이션
`@search(condition)` - Section 3에서 상세 설명.

### 2.4 참조 및 타입

#### @ref(fieldPath)
DTO에서 다른 엔티티 필드 참조. nested get 생성.
```yaml
boardName: string @ref(board.name)           # r.get("board").get("name")
boardTypeName: string @ref(board.boardType.name)
```

수정(DTO -> 엔티티)에서는 관계 너머의 행에 그 값을 씁니다 (`to.getBoard().setName(from.getBoardName())`). 3.0 규칙
엔진의 v3 번들(`jpa-service-access` 가 든 `jpa-springboot-v3`·`jpa-springboot-kt`)에서는 **누가 쓸 수 있는지 정한
엔티티**(`@access`·`@owner`·`@password`·필드의 `@access(admin)` 이 있는 엔티티)로 가는 `@ref` 는 **읽기 전용**입니다 -
티켓을 고칠 수 있는 사람이 담당자의 로그인이나 비밀번호를 바꾸면 그 엔티티의 검사를 건너뛰기 때문입니다. 관계의 키를
가리키는 `@ref(assignee.memberId)` 는 전처럼 관계가 가리키는 행을 바꿉니다. `@password` 를 읽는 `@ref` 는 DTO 에서 빠지고
DSL 경고가 납니다 (`... is left out: @ref(assignee.password) reads a @password ...`). DDD·헥사고날 번들은 다른 애그리거트로
가는 `@ref` 를 원래 모두 읽기 전용으로 둡니다. 2.x 호환 번들(`jpa-springboot`)은 그대로입니다.

#### @forceupdate - 값 없이 온 필드도 씀
수정(DTO -> 엔티티) 때 매퍼는 값 없이 온 필드를 건너뜁니다. `@forceupdate` 면 그래도 쓰므로 `null` 이 컬럼을 비웁니다. 관계의 키를 가리키는 `@ref` 에서는 관계를 뗍니다:
```yaml
assigneeId: string(20) @ref(assignee.memberId) @forceupdate   # id 가 없으면: 그 티켓은 이제 담당자가 없음
```
- 전체 수정(`isSkipNull = false`)일 때만입니다: PATCH 는 보내지 않은 것을 건너뛰므로 관계가 남습니다. `null` 과 `""` 는 붙일 때처럼 둘 다 id 없음입니다.
- 두 생성기 모두 생성 때 거절: 필수 관계(`!` 또는 `@notnull`), 관계의 단일 키가 아닌 `@ref`, `relation.key` 보다 깊은 경로.
- 비운 것이 행에 닿지 않는 곳에서는 아무 일도 하지 않는다고 알림: cascade 인 관계(통째로 씀), 다른 필드의 컬럼에 읽기 전용으로 조인한 관계(`@joinBy`: 행은 그대로 - 그 필드를 대신 보낼 것), `@updatable(false)` 인 관계(만들 때의 것을 유지), id 필드로 잡은 다른 애그리거트의 DDD 참조(그 id 를 보낼 것), 앞부분이 템플릿의 관계가 아닌 `@ref`.

#### @fk(Target) / @fk(Target.field) / @fk(Target.field, groupName)

**Foreign Key 메타데이터** — Primitive 타입 필드에 FK 관계를 선언. JPA `@ManyToOne`을
생성하지 않고 순수 `@Column`으로 유지하므로 **Legacy DB 마이그레이션, 분석 목적,
N+1/lazy loading 회피** 시나리오에 적합.

**별칭**: `@fk`, `@foreignkey`

**필드 타입 요구사항**: 반드시 primitive 타입 (long, int, string 등). Entity 참조
타입에는 `@manytoone` 등 기존 관계 annotation 사용.

##### 단일 FK — Target Entity 참조
```yaml
Article:
  fields:
    id:       long @id @genid
    boardId:  long! @fk(Board)        # Board의 @id 필드 자동 참조
    title:    string(200)!
```

##### 단일 FK — Target Entity.field 명시
```yaml
Article:
  fields:
    id:       long @id @genid
    boardId:  long! @fk(Board.id)     # Board의 id 필드를 명시적으로 참조
    title:    string(200)!
```

##### 복합 FK — 그룹 이름으로 여러 필드를 하나의 논리적 FK로 묶기
```yaml
ArticleAudit:
  fields:
    id:       long @id @genid
    tenantId: long! @fk(Board.tenantId, boardFk)
    boardSeq: long! @fk(Board.seq, boardFk)
    # 두 필드가 'boardFk' 그룹으로 묶여 하나의 복합 FK로 인식됨
```

##### 같은 Target에 여러 FK (그룹으로 구분)
```yaml
Article:
  fields:
    id:               long @id @genid
    # 작성자 FK (writer 그룹)
    writerTenantId:   long! @fk(User.tenantId, writer)
    writerId:         long! @fk(User.id, writer)
    # 최종 수정자 FK (modifier 그룹)
    modifierTenantId: long! @fk(User.tenantId, modifier)
    modifierId:       long! @fk(User.id, modifier)
```

##### 생성되는 Java 코드
`@fk`는 메타데이터이므로 생성 Java 코드는 일반 `@Column`과 동일:
```java
@Column(name = "board_id", nullable = false)
private Long boardId;
```

##### schema.yml 출력
schema.yml에는 FK 메타데이터가 포함됨:
```yaml
Article:
  fields:
    boardId:
      type: long
      annotations: '@Column(name="board_id") @NotNull @fk(Board.id)'
```

##### DSL Validation
- Target entity가 존재하지 않으면 `DSL_WARN` 경고
- `Target.field` 명시 시 해당 필드가 존재하지 않으면 `DSL_WARN` 경고
- `./gradlew elcore -Pmode=valid` 시 빌드 실패로 보고됨

##### @fk vs @manytoone 비교

| 항목 | `board: Board! @manytoone` | `boardId: long! @fk(Board.id)` |
|------|--------------------------|-------------------------------|
| 필드 타입 | Entity 참조 (Board) | Primitive (Long) |
| JPA annotation | `@ManyToOne @JoinColumn` | `@Column` |
| Lazy loading | JPA proxy 관리 | 없음 (명시적 조회 필요) |
| N+1 위험 | 있음 | 없음 |
| 사용 시나리오 | 신규 객체지향 설계 | Legacy DB 마이그레이션/분석 |

#### @dtype(ClassName)
DTO 전환시 사용할 타입 명시.
```yaml
articles: List<Article> @dtype(List<ArticleDTO>)
```

#### @fetchjoin
> **동작:** JPA · **안 됨:** MyBatis (mode: mybatis) - to-one 관계는 어차피 한 단계 모두 조인됨 (생성 안 됨)
N+1 방지를 위한 JOIN FETCH. Service의 `withJoinFetches()`에서 적용 - 페이지 검색(`findBySearch`)이 씀. count 쿼리에서 자동 제외.
2.x 코드와 v3 번들(3.0.261029-rc4 부터) 모두.
```yaml
postMan: PostMan @fetchjoin
category: Category @fetchjoin
```

#### @formula(expression)
> **동작:** JPA · **안 됨:** MyBatis (mode: mybatis) - 값은 null 이고 검색 조건에서 빠짐 (경고)
읽기 전용 SQL 표현식 매핑. DB 컬럼이 아닌 계산값.
```yaml
dtype: string @formula("dtype")
orderCount: int @formula("(select count(*) from orders o where o.customer_id = id)")
createdByNm: string(100) @formula("coalesce((select u.name from system_user u where u.user_id = created_by), created_by)")
```
- 표현식은 **큰따옴표**로 감싼다. 따옴표 안의 `=`, `,`, 괄호, SQL 문자열 `'Y'`는 표현식의 일부로 그대로
  쓰인다(2.2.261012, 3.0부터). 표현식 안에는 큰따옴표(`"`)를 쓸 수 없다.
  예: `activeCount: long @formula("(select count(*) from member m where m.team_id = team_id and m.use_yn = 'Y')")`
- DB가 조회할 때 계산하는 값이므로 Mapper의 DTO→Entity 방향(`toEntity`, `mapping(dto, entity)`)에서는
  값을 넣지 않는다. Entity→DTO 방향과 검색 조건에는 일반 필드처럼 포함된다(`mode: mybatis` 에서는 검색 조건에서 빠진다). TypeScript 클라이언트의
  `XxxFields`에서는 `readOnly: true`이고 `validateXxx`가 검사하지 않는다.
- `@abstract` 부모 엔티티에 선언하면 부모 클래스에 생성되고, 상속한 엔티티는 그 필드를 물려받는다.
- Entity에는 필드가 생기지만 테이블 컬럼은 생기지 않는다. 필드에는 `@Formula`가 붙고
  `@Column`·`@Comment`는 붙지 않는다(`-- 설명`은 Java 주석으로 남는다). Hibernate는 `@Column`이 있으면
  `@Formula`를 무시하고 실제 컬럼으로 매핑하기 때문이다.
- 이전 버전은 `@Column` 속성이 하나라도 생기면 `@Formula` 옆에 `@Column`을 붙여 컬럼이 생겼다:
  길이(`string(100)`), 이름으로 추정한 길이(길이 없는 `string` 필드 이름에 `Nm`·`Name`·`Code`·`Type`·`Status`·
  `Addr`·`Date`·`Time`·`Zip`·`Tel`이 들어간 경우),
  `!`, `@unique`, `@updatable(false)`, `@text`. `ddl-auto: update`는 그 컬럼을 지우지 않으므로 DB에서 직접 지운다
  (`!`로 NOT NULL 컬럼이 되었다면 업그레이드 후 INSERT가 실패한다).
- 식은 그 Entity를 조회할 때마다(목록 조회 포함) SELECT 안의 서브쿼리로 실행된다.
  DTO로 바꿀 때만 따로 실행되는 것이 아니다.
- `schema.yml`에는 `@Column` 대신 `@Formula`로 표시된다.

### 2.5 JPA 관계
> **동작:** JPA, MyBatis (mode: mybatis) · **안 됨:** MyBatis (mode: mybatis) 에서 `@ManyToMany`, `mappedBy` 없는 컬렉션, 멤버 안의 컬렉션이나 다른 도메인 엔티티의 컬렉션, 그리고 layered 에서 자기 서비스 없이 to-one `@cascade` 로 잡힌 멤버 (빌드 중단)

Entity 타입 필드는 **기본적으로 `@ManyToOne`이 자동 적용**됩니다. `@OneToOne`, `@ManyToMany`를 사용하는 경우에만 명시적으로 지정하면 됩니다.

```yaml
# @ManyToOne (자동 적용 - 아래 두 표현은 동일)
board: Board                    # @ManyToOne 생략 가능
board: Board @ManyToOne         # 명시적 지정 (동일 결과)

# @OneToMany
articles: List<Article> @OneToMany(mappedBy="board")

# @ManyToMany + cascade
roles: List<Role> @ManyToMany @cascade(ALL)

# @OneToOne
profile: UserProfile @OneToOne @cascade(ALL)

# @OneToOne 의 반대쪽(VipProfile 에): 여기엔 컬럼이 없고, 키는 Customer.vipProfile 이 가짐
customer: Customer @OneToOne(mappedBy="vipProfile")

# @Embedded
address: Address @Embedded

# mappedBy 는 관계 어노테이션에 직접 씁니다: 위의 @OneToMany(mappedBy="board"). schema.yml 은
# 이를 @relation(mappedBy="board") 로 보여 주지만, @relation 은 DSL 이 읽는 어노테이션이 아닙니다.
```
cascade 타입: `ALL`, `PERSIST`, `MERGE`, `REMOVE`

`@OneToOne(mappedBy="...")` 는 1:1 관계에서 키를 갖지 않는 쪽을 표시합니다. `mappedBy` 는 키를 가진 상대 엔티티의 필드
(`Customer` 의 `vipProfile: VipProfile @OneToOne`)를 가리키므로, 두 쪽을 합쳐 컬럼은 하나입니다: `vip_profile_profile_id`.
> **동작:** JPA v3 번들(Java·Kotlin, layered·DDD·헥사고날), MyBatis (mode: mybatis), MongoDB (mode: mongo) · **안 됨:** 2.x 호환 번들(`jpa-springboot`) - 지금도 양쪽에 컬럼을 만듭니다

- v3 JPA 코드는 이쪽을 `@cascade` 는 그대로 두고 `@JoinColumn` 없이 `@OneToOne(mappedBy = "vipProfile")` 로 씁니다.
  `vipProfile.getCustomer()` 는 `Customer` 의 컬럼으로 읽힙니다: `Customer.vipProfile` 로 저장하면 다시 읽을 때 customer 가 채워집니다.
  `VipProfile.customer` 에만 넣은 값은 저장되지 않습니다 - 관계는 키를 가진 쪽에 넣으세요. 매퍼는 이쪽의 DTO 키(`customerCustomerId`)를 쓰지 않습니다.
- MyBatis 는 상대 행을 그 컬럼으로 조인해 이쪽을 읽고, MongoDB 와 schema.yml 도 이 줄을 같은 뜻으로 읽습니다.
  DDL 에도 이쪽 컬럼은 없습니다.
- `mappedBy` 는 상대 엔티티의, 이쪽을 가리키며 키를 가진(자신의 `mappedBy`·`@joinBy` 가 없는) to-one 필드여야 합니다.
  아니면 빌드가 DSL 경고를 내고
  `[Shop] VipProfile.customer: @OneToOne(mappedBy="vipProfil") names no field of Customer; the field keeps a column of its own. ...`,
  필드는 `mappedBy` 가 없는 것처럼 만들어집니다. 필수(`!`)인 반대쪽도 DSL 경고입니다: `NOT NULL` 을 걸 컬럼이 없습니다.
- 3.1 전의 v3 JPA 코드는 이쪽에도 자기 컬럼(`customer_customer_id`)을 만들었고, `Customer.vipProfile` 로 저장하면 아무도 채우지
  않았습니다. 그 컬럼은 이제 매핑되지 않습니다. 히스토리의 업그레이드 안내를 보세요.

cascade 가 붙은 관계를 DTO 로 통째로 담으면(`member: QmMember @OneToOne @cascade(merge) @dtype(QmMemberDTO)`, 다른 도메인
엔티티의 `List<...> @OneToMany @cascade`), 수정(DTO -> 엔티티) 때 요청이 보낸 행이 관계에 붙고 저장이 cascade 로 그 행까지
씁니다. 3.0 규칙 엔진의 v3 번들(`jpa-service-access` 가 든 `jpa-springboot-v3`·`jpa-springboot-kt`·DDD·헥사고날)에서는
**누가 쓸 수 있는지 정한 엔티티**(`@access`·`@owner`·`@password`·필드의 `@access(admin)` 이 있는 엔티티, `@signin` 엔티티 포함)로
가는 cascade 관계를 DTO 에서 쓰지 않습니다 - 프로필을 고칠 수 있는 사람이 회원의 로그인이나 비밀번호(해시를 직접 만들어)를
바꿀 수 있었기 때문입니다. 그 행은 자기 서비스(자기 API)로 고치고, DTO 가 함께 보내는 키(`memberMemberId`)는 전처럼 관계를
가리킵니다. 응답에는 그대로 담깁니다. 빌드가 필드를 짚어 알려 줍니다:
`[qmshop] QmProfile.member is not written from the DTO: QmMember says who may write it (@access, @owner, @password), and the
cascade would save the row past those checks. ...`. 생성(`POST`)도 같아서, 요청에 담아 보낸 그 행은 저장되지 않습니다.
검사가 없는 엔티티로 가는 cascade, cascade 가 없는 관계(`@jpa:OneToOne(cascade = ...)` 처럼 직접 쓴 cascade 는 cascade 로
봅니다), 2.x 호환 번들(`jpa-springboot`)은 그대로입니다.

DDD·헥사고날 번들에서 **같은 애그리거트의 멤버**는 루트와 함께 오는 것이 설계라 위 규칙에서 빠지고 루트를 통해 쓰입니다.
다만 멤버에는 자기 서비스가 없어 루트의 서비스가 해시·검사하지 못하므로, 멤버의 `@password` 와 `@access(admin)` 필드는
DTO 에서 쓰지 않고 빌드가 알려 줍니다(`QdAccount.secret is not written from a DTO: QdAccount is a member of QdCustomer's
aggregate and arrives with it, and the root's service hashes a @password of only its own fields. Declare it on QdCustomer.`).
그런 필드는 루트에 둡니다.

#### FK 컬럼명 지정 (@column / @col)

Entity 참조 필드에 `@column` (또는 `@col`)을 사용하면 `@JoinColumn(name=...)`이 생성됩니다. 미지정시 JPA 기본 규칙(필드명 + `_id`)이 적용됩니다.

```yaml
# FK 컬럼명 미지정 - JPA 기본 규칙 적용 (comment_id)
comment: Comment

# FK 컬럼명 지정 - @JoinColumn(name="parent_comment_id") 생성
comment: Comment @column(parent_comment_id)
comment: Comment @col(parent_comment_id)

# NOT NULL + FK 컬럼명 지정 - @JoinColumn(name="parent_comment_id", nullable=false) 생성
comment: Comment! @col(parent_comment_id)
```

#### @onDelete(cascade | restrict | setNull) - 지워지는 행을 가리키는 행들은 어떻게 되는가
> **동작:** v3, Kotlin (JPA), ddd, hexagonal, layered · **안 됨:** MyBatis (mode: mybatis), 2.x-compatible output (output = 'v2') - 빌드 중단; 2.x generator (생성 안 됨)
가리키는 쪽에 씁니다. 지워지는 행의 CoreService 가 삭제(키로, 일괄, 검색으로) 직전에 같은 트랜잭션에서 처리합니다.
```yaml
Comment:
  fields:
    post: Post! @onDelete(cascade)        # 게시글을 지우면 댓글도
    parent: Comment @onDelete(cascade)    # 댓글을 지우면 대댓글도
Report:
  fields:
    post: Post @onDelete(restrict)        # 신고된 게시글은 지우지 않음: 409 "restricted"
Bookmark:
  fields:
    post: Post @onDelete(setNull)         # 북마크는 남고 게시글만 비움
```
- 행마다 순서: 그 행의 `restrict`, `setNull`, `cascade`. cascade 되는 행은 자기 `@onDelete` 를 먼저 처리하고(대댓글이 댓글과 함께) JPA 로 지웁니다: 그 행의 소프트 삭제·삭제 가드 적용. 도중의 거절은 삭제 전체를 취소합니다 - 같은 트랜잭션 안에서 직접 잡지 않는 한.
- `restrict` 는 409 `"code": "restricted"`, `detail` `Post 7 is still pointed to by Report rows (Report.post @onDelete(restrict))`. 서로를 가리키는 행(부모의 부모가 된 대댓글)은 409 `"code": "cycle"`: 행마다 한 번만 방문합니다.
- `setNull` 은 JPQL update 한 문장입니다(도메인 엔티티는 참조를 밖에서 바꾸지 못하게 함): `@Version` 은 올라가고(`update versioned` - 이어서 지울 행은 먼저 다시 읽음), 감사 필드·Envers 리비전은 남지 않습니다. 소프트 삭제된 행은 `restrict`·`cascade` 에서 빠지지만 외래 키는 그대로라, 대상을 진짜로 지우면 DB 가 막습니다(진짜 삭제되는 대상에서 소프트 삭제 엔티티로의 cascade 는 빌드 경고). 소프트 삭제되는 대상은 행이 남지만, 가리키던 것들은 이미 비워지거나 지워집니다.
- 지워지는 루트의 CoreService 에 생성됩니다: `onDeletePost(em, row)` (Java 는 static, Kotlin 은 클래스 멤버 - companion object 와 함께), 참조의 id 로 JPQL(`x.postId`), layered 는 관계를 통해(`x.post.postId`). 행마다 참조마다 쿼리 하나: 수천 행 삭제는 수천 번의 쿼리입니다.
- 잘못 쓰면 빌드가 멈춥니다: 다른 값; 도메인 엔티티 한 행을 가리키는 참조가 아닌 필드; 필수(`!`) 참조의 `setNull`; 일대일의 `mappedBy` 쪽; 복합 키 대상; aggregate 멤버인 대상(루트를 가리키세요) 또는 멤버에서의 `cascade`. cascade 되는 행의 도메인 이벤트는 없고 DDL 의 `ON DELETE` 도 쓰지 않습니다. 고친 적 있는 Kotlin 생성 서비스 테스트는 entity manager 의 `createQuery` 스텁이 필요합니다. `elasticore-template-ddd` `BoardOnDeleteTest`(HTTP)·`CatalogApiTest`(layered, versioned setNull), `elasticore-template-kt` `OnDeleteTest`·`Ticket.agent`(`@access` 대상).

#### @count(Entity.reference[, field == VALUE and ...]) - 이 행을 가리키는 행의 수
> **동작:** v3, Kotlin (JPA), ddd, hexagonal, layered · **안 됨:** MyBatis (mode: mybatis), 2.x-compatible output (output = 'v2') - 빌드 중단; 2.x generator (생성 안 됨)
행에 저장해 두고, 세어지는 행이 쓰일 때마다 그 트랜잭션 안에서 다시 셉니다. 조건은 `==` 로 비교합니다 - 어노테이션 안의 `=` 하나는 key=value 로 읽힙니다.
```yaml
Post:
  fields:
    commentCount: long @count(Comment.post, status == VISIBLE)   # 보이는 댓글
    likeCount:    long @count(PostLike.post)
```
- 세어지는 엔티티(Comment)의 CoreService 가 쓸 때마다 카운트를 표시합니다 - 저장, 수정(전에 가리키던 행과 지금 행), 키로·검색으로 삭제, 조건 수정, 상태를 옮기는 명령 - 그리고 `@onDelete(cascade)` 로 지워지는 행도. 커밋 직전에 표시된 행마다 한 번 다시 셉니다: `update Post x set x.commentCount = (select count(c) from Comment c where c.postId = x.postId and c.status = ...VISIBLE) where x.postId = :id`. 세는 행을 먼저 잠그고(비관적 select) 별도 문장으로 세며, 행은 키 순서로 처리합니다 - 다른 트랜잭션의 잠금을 기다린 카운트는 그 뒤에 시작하는 문장으로 셉니다(부하 시험은 하지 않음).
- 필드는 모델의 것입니다: `@readonly`(요청이 쓰지 않음), `@updatable(false)`(게시글 저장이 덮어쓰지 않음), `@default(0)`. 소프트 삭제(`@deleted`)된 행은 세지 않습니다. 조건은 필드를 enum 상수, `true`, `false`, 숫자, `'text'` 와 비교하고, 여럿이면 `and` 로 잇습니다.
- 생성된 서비스를 거치지 않고 쓴 행(SQL, 직접 만든 리포지토리)은 그 서비스로 쓰는 일이 카운트를 표시할 때까지 세지 않습니다. 세어지는 참조 컬럼(`comment.post_id`)에 인덱스를 두세요: 다시 셀 때마다 그 컬럼으로 셉니다. 이미 있는 테이블에 `@count` 를 붙이면 한 번 채우세요(실제 테이블·컬럼 이름으로) - `update post p set comment_count = (select count(*) from comment c where c.post_id = p.post_id and ...)`. 같은 트랜잭션 안에서 게시글을 읽으면 아직 옛 값입니다(커밋 때 정해짐); 먼저 읽은 DTO 를 게시글에 다시 쓰면 ddd/hexagonal 은 거절(422, `@updatable(false)`), layered 는 무시됩니다; Envers 리비전에는 남지 않습니다. 조건은 같음 비교뿐입니다(`==`, `and` 로 잇기). 잘못 쓰면 빌드가 멈춥니다: `Entity.reference` 가 없음, 이 엔티티를 가리키지 않는 참조, 필드에 없는 값, `long`/`int` 가 아닌 카운트. `elasticore-template-ddd` `BoardCountTest`(HTTP), `elasticore-template-kt` `OnDeleteTest.anArticleCountsItsApprovedComments`.

#### 관계 필드의 자동 DTO 렌더링 (중첩 DTO + FK 필드)
> **Since: 2.2.260703**

`@expose`/`@service` 엔티티가 자동 생성하는 main DTO에서 `@ManyToOne`/`@OneToOne` 관계 필드는
**두 가지 필드로 렌더링**됩니다:

```yaml
# entity
ScheduleInfo:
  meta: entity @expose(20)
  fields:
    scheduleId: string(20) @id
    batch: BatchInfo @ManyToOne @fetchjoin
```
```java
// 자동 생성 ScheduleInfoDTO
@Schema(description = "batch" , accessMode = Schema.AccessMode.READ_ONLY )
private BatchInfoDTO batch;          // 조회 응답용 (중첩 상세)

@Schema(description = "batchBatchId"  )
private String batchBatchId;         // 저장/수정 입력용 (FK id)
```

- **중첩 DTO 필드(`batch`)**: OpenAPI 스키마에 `accessMode = READ_ONLY`로 표시되어
  **Swagger의 저장/수정 request body에서 제외**됩니다 (조회 응답에는 포함).
  문서(스펙) 수준의 표시이며 런타임 직렬화/역직렬화 동작은 변경되지 않습니다. 요청에 중첩 객체를 보내도
  오류는 나지 않지만, 매퍼는 저장/수정할 때 중첩 객체를 읽지 않습니다 — 관계는 FK id 필드로만 연결됩니다.
- **FK id 필드(`batchBatchId`)**: 저장/수정 시 관계를 지정하는 입력 필드입니다
  (`필드명 + 참조엔티티 @id 필드명` 네이밍, 내부적으로 `em.getReference()`로 연결).
  참조 엔티티의 키가 `id`이면 `batchId`가 됩니다.
- 중첩 DTO 자체를 생성에서 제외하려면 `dto.yml`에 `@template`로 DTO를 직접 선언하세요
  (관계 필드는 자동 제외되며, 필요한 필드만 `@ref(관계필드.대상필드)`로 평탄화 선언 —
  blueprint `hr/model/dto.yml`의 `EmployeeDTO` 참고).

##### 필수 관계 (`!`): 저장 요청은 FK id 필드를 보낸다
> **Since: 3.0.261022-rc1** (v3 · Kotlin · TypeScript 생성. 2.x와 `jpa-springboot` 호환 출력은 그대로)

관계에 `!`를 붙이면 컬럼이 NOT NULL이 되고(`@JoinColumn(nullable = false)`), 자동 생성 DTO에서는
**FK id 필드가 필수**, 중첩 DTO는 선택입니다.

```yaml
Post:
  meta: entity @root @expose(20) -- post
  fields:
    postId:    long @id @sequence
Comment:
  meta: entity @root @expose(20) -- comment
  fields:
    commentId: long @id @sequence
    post:      Post! -- parent post
```
```java
// 자동 생성 CommentDTO (v3, Kotlin도 같은 어노테이션)
@Schema(description = "parent post" , accessMode = Schema.AccessMode.READ_ONLY )
private PostDTO post;                // 응답용 - 요청에서는 선택

@Schema(description = "postPostId" , requiredMode=Schema.RequiredMode.REQUIRED )
@NotNull
private Long postPostId;             // 저장 요청에 필수
```
```ts
// TypeScript 클라이언트 CommentDTO.ts
post?: PostDTO;
postPostId: number;
```

- 저장 요청(`POST`, `@Valid @RequestBody`)은 `{"postPostId": 1, ...}`처럼 **FK id 필드를 보냅니다**.
  `postPostId`가 없으면 `@Valid` 검증에서 거절됩니다. 중첩 `post`는 보내지 않아도 됩니다.
- 2.x(`build`/`elcore`)와 `jpa-springboot` 호환 출력은 이전과 같습니다: 중첩 `post`에 `@NotNull`과
  `requiredMode=REQUIRED`가 붙고 `postPostId`에는 붙지 않습니다. 이 출력에서는 검증을 통과하는 데 `post`가,
  관계를 저장하는 데 `postPostId`가 필요하므로 요청은 둘 다 보내야 합니다.
- **3.0.261022-rc1 이전 v3 출력에서 바뀐 점**: 이전에는 v3도 2.x처럼 중첩 `post`를 요구했습니다. 이제 `postPostId`만
  보낸 요청이 통과하고, 중첩 `post`만 보내던 요청은 `@Valid` 검증에서 거절됩니다 (그 요청은 이전에도 관계를
  연결하지 못했습니다 - 매퍼는 `postPostId`만 읽습니다).
- 검색 DTO(`CommentSrchDTO`)의 `postPostId`는 검색 조건이라 필수가 아닙니다. 중첩 `post`는 검색 DTO에 없고,
  매퍼의 검색(`toSpec`, MyBatis 의 `<if>`)도 `postPostId` 만 읽습니다 - 모델이 `CommentDTO @template(Comment)` 를 선언해도 같습니다.
- 다른 애그리거트를 ID로 참조하는 DDD·헥사고날 번들에서는 FK id 필드가 엔티티의 ID 필드(`memberId`)이고,
  같은 규칙으로 그 필드가 필수입니다 - `elasticore-rule-guide.md` "다른 애그리거트는 ID 로 참조".
- `dto.yml`에 직접 선언한 DTO에는 적용되지 않습니다. 직접 선언한 DTO에서는 `postId: long! @ref(post.postId)`처럼
  필드에 `!`를 씁니다.

### 2.6 JPA 컬럼 매핑

#### @Column / @col / @db
데이터베이스 컬럼 매핑. 미지정시 필드명을 snake_case 자동 변환.
```yaml
postNo: string(5) @Column(name="post_no", length=5)
username: string @col(unique=true)
```
매개변수: `name`, `length`, `unique`, `nullable`

#### @columnDef('xxx') / @jdbcType('XXX')
> **Since: 2.2.260421-4**
> **요구사항: Hibernate 6.2 이상**
> **1차 도입 범위: `string` 타입(BaseFieldType.STRING) 기반. Map / POJO / List<POJO> 는 후속 단계.**

JSON / JSONB / XML 등 임의의 DB 컬럼 정의와 Hibernate JdbcTypeCode 를 DSL 에서 직접 지정.
DB 컬럼 정의는 **단일 `@Column` 안의 `columnDefinition` 속성으로 통합 출력**되며 별도 `@Column` 어노테이션이 추가로 생기지 않는다.

| DSL | 매핑되는 JPA / Hibernate 출력 |
|---|---|
| `@columnDef('xxx')` | `@Column(columnDefinition="xxx")` 속성으로 통합 |
| `@jdbcType('XXX')`  | `@JdbcTypeCode(org.hibernate.type.SqlTypes.XXX)` |

**자동 추론 규칙** (`@jdbcType` 미지정 시 `@columnDef` 값으로부터 추정):

| `@columnDef` 값 (대소문자 무시) | 자동 적용되는 `@jdbcType` |
|---|---|
| `json`, `jsonb` | `JSON` |
| `xml` | `SQLXML` |
| (그 외) | 추론 없음 — `@jdbcType` 명시 시에만 출력 |

`@jdbcType` 가 명시되어 있으면 자동 추론보다 **명시값을 우선**.

```yaml
fields:
  # 자동 추론
  metadataRaw: string @columnDef('jsonb')                              # @JdbcTypeCode(SqlTypes.JSON)
  oldPayload:  string @columnDef('json')                               # @JdbcTypeCode(SqlTypes.JSON)
  customXml:   string @columnDef('xml')                                # @JdbcTypeCode(SqlTypes.SQLXML)

  # 명시적 override - 자동 추론(JSON) 대신 LONG32VARCHAR 사용
  forceLong:   string @columnDef('jsonb') @jdbcType('LONG32VARCHAR')

  # 향후 확장 (DSL 측 코드 변경 없이 임의의 SqlTypes 상수 출력 가능)
  geomCol:     string @columnDef('geometry') @jdbcType('GEOMETRY')
```

**생성 코드 예시**:
```java
@Column(name = "metadata_raw", columnDefinition = "jsonb")
@JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
private String metadataRaw;

@Column(name = "old_payload", columnDefinition = "json")
@JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
private String oldPayload;

@Column(name = "custom_xml", columnDefinition = "xml")
@JdbcTypeCode(org.hibernate.type.SqlTypes.SQLXML)
private String customXml;

@Column(name = "force_long", columnDefinition = "jsonb")
@JdbcTypeCode(org.hibernate.type.SqlTypes.LONG32VARCHAR)
private String forceLong;
```

**주의사항**:
- `@JdbcTypeCode` 는 `org.hibernate.annotations.*` 와일드카드 import 로 자동 해결됨 (별도 import 추가 불필요).
- `org.hibernate.type.SqlTypes` 는 FQCN(`org.hibernate.type.SqlTypes.XXX`) 으로 인라인 출력되므로 import 추가 불필요.
- 현재 1차 단계는 **`string` 타입에서만 검증 완료**. `Map<String,Object>`, POJO, `List<POJO>` 매핑은 별도 단계(BaseFieldType.MAP 활성화, TypeInfo / 관계 분기 처리 추가)에서 진행 예정.
- DB 측에서는 PostgreSQL `jsonb` / `json` 컬럼이 가장 흔한 사용처이며, Hibernate 6.2+ 가 별도 라이브러리 없이 매핑 처리.

### 2.7 커스텀 함수
> **동작:** 2.x generator · **안 됨:** v3, Kotlin, TypeScript client (생성 안 됨)

```yaml
fullName: string @function.get("getFullName")       # 커스텀 Getter
password: string @function.set("setEncryptedPassword")  # 커스텀 Setter
```

### 2.8 Spring Data JPA 감사
> **동작:** JPA; MyBatis (mode: mybatis) 는 시간 타입 필드만 · **안 됨:** MyBatis (mode: mybatis) 에서 시간 타입이 아닌 `@jpa:CreatedDate`·`@jpa:LastModifiedDate` (빌드 중단)

```yaml
createDate: datetime @jpa:org.springframework.data.annotation.CreatedDate
createdBy: string(20) @jpa:org.springframework.data.annotation.CreatedBy
lastModifiedDate: datetime @jpa:org.springframework.data.annotation.LastModifiedDate
lastModifiedBy: string(20) @jpa:org.springframework.data.annotation.LastModifiedBy
```

v3 번들에서는 이 네 필드와 `@jpa:Version` 을 매퍼가 DTO 에서 엔티티로 쓰지 않고, DTO 의 `@NotNull` 도
빠집니다 (`jpa-write-guard`). 응답에는 그대로 나갑니다. DTO 와 OpenAPI 에도 읽기 전용으로 적으려면
`@readonly` 를 함께 붙입니다 (§2.2 `@readonly / @noinput`):

```yaml
createdBy: string(20) @jpa:org.springframework.data.annotation.CreatedBy @readonly
```

### 2.9 기타

```yaml
temporaryData: string @notaudited          # Envers 감사 제외
coordinates: int[] @env:integerarray       # env.yml annotations 참조
```

#### @sensitive - Ossie 내보내기에서 뺀다

```yaml
Member:
  fields:
    email: string(100)! @sensitive
    providerAccountId: string(100) @sensitive
```

`@sensitive` 필드는 Apache Ossie 시맨틱 모델(`ossie-export`)에서 빠집니다. `@password`, `@writeonly` 컬럼과 같은 방식으로,
모델을 보고 쿼리를 쓰는 BI·AI 도구에 그 컬럼을 내놓지 않습니다. 컬럼 이름은 dataset 의 `omitted_columns` 에 남습니다.
애플리케이션은 읽지만 그런 도구가 고르면 안 되는 값 - 이메일, 로그인 제공자의 계정 id, API 키 - 에 붙입니다.

- 그 밖에는 바뀌는 것이 없습니다: DTO, 응답, 접근 규칙, DDL, Kotlin/TypeScript 출력은 붙이지 않았을 때와 같습니다. 사용자에게 무엇이
  보이는지는 여전히 DTO 와 접근 규칙이 정합니다. 마스킹이나 삭제는 하지 않습니다.
- `@Embedded` 값 객체에 붙이면 그 값의 컬럼이 모두 빠지고, 참조에 붙이면 조인 컬럼과 그 relationship 이 빠집니다
  (따로 있는 `customerId` 필드는 그 필드의 표시대로). `@sensitive` 필드로 조인하는 참조(`customerId: long @sensitive` 와
  `customer: Customer @ManyToOne`, 또는 `@joinBy(customerId)`)도 relationship 으로 내보내지 않고 경고합니다.
- 그 컬럼이 든 유일 키(`email: string(100)! @unique @sensitive`, 또는 그 컬럼을 적은 `@Index(..., unique="true")`)는
  `unique_keys` 에 통째로 쓰지 않고 경고합니다: 나머지 컬럼만으로는 다른 키이고, 유일하지 않습니다.
- `@id` 에 붙이면 경고하고 무시합니다 (dataset 의 키와 그 키로 오는 relationship 에 컬럼이 필요). 컬렉션도 마찬가지입니다
  (자기 컬럼이 없음 - 상대 엔티티의 필드에 붙이세요).
- `ossie-export` 룰셋을 쓸 때만 의미가 있습니다 (룰 가이드 "Apache Ossie 시맨틱 모델 내보내기"). 2.x 코드(`output = 'v2'`)에
  `ossie-export` 를 쓰는 빌드에서도 똑같이 적용됩니다.

---

## 3. Search Conditions - 완전 참조

### 3.1 개요

`@search(condition)` 또는 `@s(condition)` 또는 `@srch(condition)` 또는 `@filter(condition)` 모두 동일.
조건과 매핑 필드 구분자: `,` (생성기가 쉼표로 나눕니다).
```yaml
customName: string @search(like,comName)   # comName 필드에 like 검색
```

### 3.2 구현된 연산자 전체 목록 (18개)
> **동작:** JPA, MyBatis (mode: mybatis) · **안 됨:** MyBatis (mode: mybatis) 의 큰 값(`text`, `clob`, `blob`, 4000 자 넘는 문자열) - `like`, 앞·뒤 일치만, 다른 조건은 빠짐 (경고)

| DSL 문법 | JPA Criteria | 대소문자 무시 | 설명 |
|----------|-------------|:---:|------|
| `eq`, `=` | `equal` | No | 정확 일치 |
| `like` | `like` (%v%) | **v3: Yes** / 2.x 호환: No | 포함 검색. v3 모드(플러그인의 기본값인 레이어드 Java, 헥사고날·DDD, 모든 Kotlin 빌드)에서는 문자열 필드에 `%__%` 와 같음 - 이름 일부를 대소문자와 관계없이 찾습니다. 2.x 코드를 유지하는 레이어드 Java(`output = 'v2'`)는 그대로 구분 |
| `%_%`, `%%` | `like` (%v%) | No | 대소문자를 구분하는 포함 검색 (모든 모드) |
| `%__%` | `like` (%v%) | Yes | 대소문자 무시 포함 검색 |
| `__=`, `=__` | `equal` | Yes | 대소문자 무시 정확 일치 |
| `%_` | `like` (%v) | No | 접미사 검색 (ends-with) |
| `_%` | `like` (v%) | No | 접두사 검색 (starts-with) |
| `%__` | `like` (%v) | Yes | 대소문자 무시 접미사 검색 |
| `__%` | `like` (v%) | Yes | 대소문자 무시 접두사 검색 |
| `>` (`gt`) | `greaterThan` | No | 초과 |
| `>=` (`gte`, `ge`) | `greaterThanOrEqualTo` | No | 이상 |
| `<` (`lt`) | `lessThan` | No | 미만 |
| `<=` (`lte`, `le`) | `lessThanOrEqualTo` | No | 이하 |
| `!=` (`ne`, `neq`) | `notEqual` | No | 같지 않음 (v3 번들 전용) |
| `in` | `.in()` / `Join.in()` | No | 다중 값 포함 |
| `between`, `~` | `between` | No | 범위 검색 |
| `isnull` | `isNull` / `isNotNull` | No | 비어 있는지 검색. 검색 속성 `<필드>Empty: Boolean` (3.4.1, v3 번들 전용) |
| `auto`, (기본값 - 조건 없는 `@search`) | Runtime 결정 | No | String 전용, %포함시 like 아니면 eq |

- v3 모드에서 대소문자를 무시하는 조건(`like`, `%__%`, `%__`, `__%`)은 값의 앞뒤 공백을 지우고(`like` 처럼),
  값을 로캘과 무관하게 소문자로 바꿉니다 (Java `toLowerCase(Locale.ROOT)`, Kotlin `lowercase()` - Kotlin 2.x 에서
  `toLowerCase()` 는 컴파일 오류). 컬럼은 `lower(...)` 로 비교합니다.
- v3 모드와 MyBatis 에서 포함·앞부분·뒷부분 검색의 값에 호출자가 넣은 `%`·`_` 는 와일드카드가 아니라 문자입니다 (`100%` 는 `100%` 를 찾음, 3.0.261117-rc17 부터, `!` 로 이스케이프). `auto` 는 패턴으로 둡니다(`{"label":"ab%"}`). 2.x 호환 출력은 그대로 와일드카드입니다.
- 인덱스: 포함 검색(`%v%`)은 어느 DB 에서도 B-tree 범위를 쓰지 못하므로 `lower()` 가 비용을 더하지 않습니다. 접두사
  `__%`·정확 일치 `__=` 를 인덱스로 찾으려면 `lower(col)` 식 인덱스가 필요합니다. MySQL·SQL Server 의 기본 CI 콜레이션은
  원래 대소문자를 무시합니다.

**비교 키워드와 `!=`:**
- v3 모드(플러그인의 기본값인 레이어드 Java, 헥사고날·DDD, 모든 Kotlin 빌드)에서는 키워드가 기호와 같습니다: `gt` = `>`, `gte`·`ge` = `>=`,
  `lt` = `<`, `lte`·`le` = `<=`, `ne`·`neq` = `!=` (대소문자 무관). 생성 코드도 기호로 쓴 것과 같습니다 (3.0.261027-rc2 부터).
  `!=` 는 SQL 의 `<>` 라 컬럼이 비어 있는(NULL) 행은 결과에 없습니다 - 빈 값도 찾으려면 `isnull` 필드를 함께 둡니다.
- 레이어드 Java(2.x 호환)와 2.x 에서는 키워드와 `!=` 가 **정확 일치**로 동작합니다 (오류도 경고도 없음). 이 모드에서는
  기호 `>`, `>=`, `<`, `<=` 를 쓰고, 같지 않음 검색은 없습니다.
- `ilike` 는 없습니다 - 대소문자 무시 포함 검색은 `%__%` (v3 모드의 문자열 `like` 도 같음). 모르는 조건은 정확 일치가 되며,
  v3 모드에서는 빌드가 `... @search(ilike) is not a search condition, so it searches by equality ...` DSL 경고를 냅니다
- `%` 하나만 쓴 `@search(%)` 는 끝 일치(`like '%' + 값`, `%_` 와 같음)입니다. v3 모드에서는 빌드가
  `... @search(%) searches by the end of the value (like '%' + value) - say %_ for that, _% for the start or %_% for any part.`
  DSL 경고를 냅니다

### 3.3 auto 조건 동작

`@expose` 엔티티에서 개별 필드에 `@search` 미지정시 타입 기반 자동 할당:
- **String** -> `auto` (런타임에 값에 `%` 포함시 like, 아니면 eq)
- **LocalDate / LocalDateTime / DATE / DATETIME / LocalTime** -> `between`
- **기타 타입** -> `eq`

`auto`의 런타임 로직 (생성되는 `setSpec` 메서드):
```java
if(value.startsWith("%") || value.endsWith("%"))
    return sp.and((r,q,c) -> c.like(r.get(fieldName), value));
else
    return sp.and((r,q,c) -> c.equal(r.get(fieldName), value));
```

### 3.4 between 특수 동작
> **동작:** JPA · **안 됨:** MyBatis (mode: mybatis) - `col >= from AND col <= to`, LocalDate 의 To+1 일 없음 (생성 안 됨)

SearchDTO에 `fieldNameFrom`, `fieldNameTo` 2개 필드 자동 생성.

**LocalDate 특수 처리:**
- From + To 모두 있으면: To에 **+1일** 적용 후 `between(from, to+1)` - 하루 끝까지 포함
- From만 있으면: `greaterThanOrEqualTo(from)`
- To만 있으면: To에 **+1일** 적용 후 `lessThan(to+1)` - 하루 끝 포함

**LocalDate 외 타입:**
- From + To 모두 있으면: `between(from, to)`
- From만 있으면: `greaterThanOrEqualTo(from)`
- To만 있으면: `lessThanOrEqualTo(to)`

```yaml
registDate: localDate @search(between)
# -> SearchDTO: registDateFrom, registDateTo 필드 생성
# -> LocalDate이므로 To+1일 자동 적용
```

### 3.4.1 isnull - 비어 있는지 검색
> **동작:** v3, Kotlin, TypeScript client · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator - 필드의 같은 값 비교 (생성 안 됨)

"아직 반납하지 않은 대출", "아직 입고된 적 없는 상품"처럼 **값이 비어 있는지**로 찾을 때 씁니다.
검색 DTO 에는 필드 값 대신 `<필드>Empty` 라는 `Boolean` 속성 하나가 생기고, 그 값이 조건을 정합니다.

| 요청의 `<필드>Empty` | 조건 |
|---|---|
| 보내지 않음 또는 `null` | 조건 없음 (모두) |
| `true` | `IS NULL` - 비어 있는 행만 |
| `false` | `IS NOT NULL` - 값이 있는 행만 |

```yaml
entity:
  Product:
    meta: entity @expose(20)
    fields:
      lastRestocked: datetime @search(isnull) -- last restocked, empty until the first restock
```

생성되는 `ProductSrchDTO` (날짜 형식 어노테이션과 `example` 은 붙지 않습니다 - 보내는 값이 날짜가 아니므로):
```java
/*
  last restocked, empty until the first restock
*/
@Schema(description = "last restocked, empty until the first restock Field is empty (true) or set (false). field:lastRestocked"  )
private Boolean lastRestockedEmpty;
```

생성되는 Mapper `toSpec(ProductSrchDTO searchDTO, Specification<Product> sp)`:
```java
Boolean lastRestockedEmpty = searchDTO.getLastRestockedEmpty();
if(hasValue(lastRestockedEmpty)){
    if(lastRestockedEmpty){
        sp = sp.and((r,q,c) -> c.isNull(r.get("lastRestocked")));
    }else{
        sp = sp.and((r,q,c) -> c.isNotNull(r.get("lastRestocked")));
    }
}
```

호출: `POST /api/v1/shop/product/search {"name":"kettle","lastRestockedEmpty":true}` -> 이름에 kettle 이 들어가고
아직 입고된 적 없는 상품만. 다른 검색 조건과 AND 로 묶입니다.

Kotlin 과 TypeScript 도 같은 규칙에서 나옵니다:
```kotlin
var endDateEmpty: Boolean? = null                    // ProjectSrchDTO.kt

val endDateEmpty = searchDTO.endDateEmpty            // HrMapper.kt toSpec
if(hasValue(endDateEmpty)){
    if(endDateEmpty!!){
        sp = sp.and(Specification<Project> { r,q,c -> c.isNull(r.get<java.time.LocalDate>("endDate")) })
    }else{
        sp = sp.and(Specification<Project> { r,q,c -> c.isNotNull(r.get<java.time.LocalDate>("endDate")) })
    }
}
```
```typescript
endDateEmpty?: boolean;                              // ProjectSrchDTO.ts
```

- **필드 하나에 조건 하나.** `isnull` 을 적은 필드는 `between` 의 From/To 를 만들지 않습니다. 기간 검색도 필요하면
  지금은 Service 에서 `Q`/`Op` 로 직접 조건을 더합니다 (dev-guide "Op 열거형").
- `@expose` 의 타입별 자동 할당(3.3, 날짜 -> `between`)은 그대로입니다. `@search(isnull)` 을 적은 필드만 바뀝니다.
- `@ref(order.shippedDate)` 와 함께 쓰면 관계 너머의 컬럼을 검사합니다: `c.isNull(r.get("order").get("shippedDate"))`.
- 두 번째 값(쉼표 뒤)은 다른 조건과 같이 **엔티티 필드 이름**입니다: `@search(isnull,returnedDate)` ->
  속성 `returnedDateEmpty`, 조건 `r.get("returnedDate")`.
- `!` / `@notnull` 필드에는 의미가 없습니다 (`true` 는 늘 빈 결과). 경고는 아직 없습니다.
- 3.0 규칙 엔진(`elcore3`)의 v3 번들(`jpa-springboot-v3`, `ddd-springboot`, `hexagonal-springboot`, Kotlin 판,
  `ts-model`)에서 동작합니다. 2.x 생성기(`elcore`)와 2.x 호환 번들(`jpa-springboot`)은 `isnull` 을 모르는 값으로 보고
  예전처럼 필드 타입 그대로의 같은 값 비교(`c.equal`)를 만듭니다 - 2.x 출력은 바뀌지 않습니다.

### 3.5 List 필드 + eq = Join 생성

`List<Entity>` 타입 필드에 `@search(eq)` 적용시:
- SearchDTO에 `fieldNameItem` 필드 생성 (리스트 요소 타입)
- JPA `root.join("field")` + `equal(join, value)` 자동 생성

```yaml
drivers: List<RentDriver> @search(eq)
# -> SearchDTO: driversItem (RentDriver 타입)
# -> Join<Entity, RentDriver> join = root.join("drivers");
#    return criteriaBuilder.equal(join, driversItem);
```

엔티티의 한 컬럼을 값 목록으로 찾는 검색 DTO 필드 - 엔티티의 `status` 가 enum 하나일 때의 `status: List<OrderStatus> @search(eq)` - 도 `statusItem` 을 받고, join 없이 그 컬럼과 비교합니다: `c.equal(r.get("status"),statusItem)` (3.0.261119 까지는 join 으로 만들어져 쿼리가 실패했습니다).

### 3.6 in 연산자와 List 필드

**일반 필드** - 엔티티의 한 컬럼을 값 목록으로 찾는 검색 DTO 필드도 여기에 듭니다. 예: 엔티티의 `status` 가 enum 하나일 때의 `status: List<OrderStatus> @search(in)` (`status in (...)`; 3.0.261119 까지는 join 으로 만들어져 쿼리가 실패했고, 3.0 Java 매퍼는 컴파일되지 않았습니다):
```java
sp.and((r,q,c) -> r.get("status").in(status));
```
빈 목록은 보내지 않은 것과 같이 조건이 없습니다 (JPA, MyBatis, MongoDB 모두 전체 행). "해당 행 없음"이 맞다면
검색 전에 서비스에서 빈 페이지를 돌려주세요. 값의 개수는 검색 DTO 필드에 `@maxsize(n)` 으로 제한합니다
(`postIds: List<Long> @search(in) @maxsize(200)`): `@Size(max=200)` 이 되어, 더 긴 목록은 쿼리를 만들기 전에
400 입니다.

**List<Entity> 필드:**
```java
Join<Entity, ItemType> join = root.join("items");
return join.in(items);
```

### 3.7 @ref와 검색 조건 조합
> **동작:** JPA, MyBatis (mode: mybatis) · **안 됨:** MyBatis (mode: mybatis) 에서 조인한 행보다 먼 경로(`@ref(shop.region.name)`) (빌드 중단)

`@ref(parentEntity.childField)` 사용시 nested get 생성:
```yaml
companyName: string @search(like) @ref(company.name)
# -> r.get("company").get("name")
```

### 3.8 실용 예시

```yaml
entity:
  RentCompany:
    "@": "@expose @pageable @audited"
    fields:
      comId: string @id @search(eq)
      comName: string @search(like) @length(100)
      email: string @search(%__%)
      status: string @search(in)
      registDate: localDate @search(between)
      closeDate: localDate @search(isnull)
      score: int @search(>=)
      drivers: List<RentDriver> @search(eq)
```

생성되는 SearchDTO 필드:
- `comId: String` (eq)
- `comName: String` (like)
- `email: String` (%__% 대소문자 무시)
- `status: String` (in)
- `registDateFrom: LocalDate`, `registDateTo: LocalDate` (between)
- `closeDateEmpty: Boolean` (isnull - `true` 영업 중, `false` 폐업, 생략 모두. v3 번들 전용)
- `score: Integer` (>=)
- `driversItem: RentDriver` (Join eq)
- `sortCode: String`, `pageNumber: int`, `pageSize: int` (자동 생성)
- 요청이 `sortCode` 를 보내지 않을 때의 순서는 엔티티(또는 검색 DTO)의 `@sort` 로 정합니다 (아래)
- `sortCode` 는 검색의 응답이 보여 주는 속성만 적을 수 있고, 그 밖의 것은 400 `no-such-property` 입니다 (4.2 "검색이 정렬할 수 있는 것", v3)

---

## 4. DTO Annotations

### 4.1 @template(EntityName)
엔티티 기반 DTO 생성. 필드 자동 복사. 여러 DTO/Entity 조합 가능.
```yaml
dto:
  UserDTO:
    meta: dto @template(User)
    fields:
      password: --              # 필드 제외
      createDate: --            # 필드 제외

  CarProfileInfoDTO:
    meta: dto @template(CarProfileDTO,CarInfoDTO)  # 다중 템플릿
```

`@template` 사용시 Entity의 `string(n)` 길이가 DTO에 자동 `@Size(max=n)` 반영.

**`@template(Order[...])` - 받을 필드.** 나머지를 `--` 로 하나씩 지우는 대신, 모델 이름 바로 뒤에 DTO 가 받을 필드를 적습니다:
```yaml
dto:
  OrderNoteDTO:
    meta: dto @template(Order[note, deliveryDate], Customer)   # Order 의 두 필드와 Customer 전체
    fields:
      reason: string(100)       # DTO 에 선언한 필드: 항상 남음
```
- 거르는 것은 복사되는 필드뿐입니다. DTO 에 선언한 필드는 항상 남고, 적은 이름이면 복사되는 것을 덮어씁니다. 나중에 엔티티에 추가된 필드는 적기 전까지 DTO 에 없습니다. 다른 도메인의 모델도 단순 이름으로 적습니다: `Order[note]`.
- 모델이 자기 `@extend` 로 물려받은 필드도 적을 수 있습니다. 관계 이름은 그 id 를 담는 필드를 남깁니다. DDD 참조의 `customer` 는 `customerId` 를 남기고, `customerId` 를 직접 적으면 거부됩니다. 목록을 참조 변환 전에 검사하기 때문입니다.
- DTO 에 아무 필드도 만들지 못하는 이름은 거부됩니다. id 를 담는 필드가 없는 관계(대신 id 를 선언합니다. `orderId: long @ref(order.orderId)`), 컬렉션, 그리고 DTO 가 값 객체를 담지 않는 경우의 값 객체입니다(`ddd`·`hexagonal` 과 layered MyBatis 는 값 객체를 통째로 담고, layered JPA·호환 출력·2.x 는 담지 않습니다).
- 모델에 없는 이름, 어느 도메인에도 없는 모델, 같은 모델을 두 번 적은 경우(`Order[note], Order[total]` 또는 `Order, Order[note]`), 같은 필드를 두 번 적은 경우(`Order[note, note]`), 빈 괄호(`Order[]`), 적은 필드에 `--`, `@extend` 와 함께 쓴 목록, 엔티티에 쓴 목록은 생성을 멈춥니다.
- 타입 이름은 모든 도메인에서 하나뿐이므로, 이름은 어느 도메인에 있든 그 모델을 찾습니다. 목록을 쓸 때 두 도메인이 선언한 이름은 빌드를 멈춥니다 (`... both have Order - a type name is unique across domains: rename one`).
- 다른 도메인 엔티티의 키 DTO 는 그 도메인에만 있습니다(3.0.261126 부터): `agency` 의 `@template(Office)` 는 생성 코드가 쓴 적 없는 사본 `agency.dto.OfficeKeyDTO` 를 더 이상 쓰지 않습니다. 올릴 때: 그 사본을 import 하는 직접 쓴 코드는 `common.dto.OfficeKeyDTO` 를 import 하도록 바꿉니다. 그러면 빌드가 고치지 않은 사본을 지우고, 고친 사본은 경고와 함께 남으니 지우세요.
- `@searchable`, `@searchResult` 에는 목록을 쓸 수 없고, 쓰면 생성을 멈춥니다. 검색 DTO 는 이미 검색 조건이 있는 필드만 받습니다.
- 키를 뺀 목록은 먼저 선언해도 엔티티의 서비스와 컨트롤러가 쓰는 DTO 가 되지 않습니다. 키를 포함한 목록은 될 수 있으므로, 서비스가 쓸 DTO 를 먼저 선언합니다.

### 4.2 @searchable
검색 전용 DTO 생성. 매개변수: `entity`(필수), `pageSize`, `pageable`.
```yaml
dto:
  UserSearchDTO:
    meta: dto @searchable(entity=User, pageSize=25)
```
pageSize 지정시 `PageableObject` 인터페이스 구현. 자동 생성 필드: `pageNumber`(기본0), `pageSize`(설정값), `sortCode`.
요청의 `pageSize` 는 엔티티의 `@expose(maxPageSize=N)`, 없으면 1000 까지입니다 (3.0 코드. [@expose(maxPageSize=N)](#exposemaxpagesizen---검색이-답하는-가장-큰-페이지) 참고).
엔티티의 도메인에 선언하세요: 검색 DTO 는 그 도메인에서만 검색됩니다. `entity` 가 다른 도메인에 있는 것은 `toSpec` 을 받지 못하고,
빌드가 그렇게 알립니다(v3): `[search] OrderSearchDTO @searchable(entity=PurchaseOrder): PurchaseOrder is declared in domain 'shop', ... Declare OrderSearchDTO in domain 'shop'.`
검색하는 필드(`@service` 엔티티의 검색 DTO 도 같습니다): 선언한 필드, 엔티티 자신의 필드는 그 필드에 `@search` 가 있을 때만, 엔티티가 `@extend` 로 상속한 필드는 어느 도메인이든 `@expose` 엔티티의 검색 DTO 에 같은 필드가 있을 때입니다 - 그래서 같은 부모를 상속한 다른 엔티티에 `@expose` 를 붙이면 그 필드들이 더해집니다. `@expose` 엔티티의 검색 DTO 는 모든 필드를 검색합니다. 부모의 필드를 빼려면 부모의 그 필드에 `@searchBypass` 를 적습니다. 그러면 `@expose` 의 것을 포함한 모든 검색 DTO 에서 빠집니다.

### 4.2.1 @sort - 기본 정렬
> **동작:** v3, Kotlin · **안 됨:** 2.x generator (생성 안 됨)
요청이 `sortCode` 를 보내지 않을 때의 순서. 엔티티 meta 에 적으면 그 엔티티의 모든 검색 DTO 에, 검색 DTO meta 에 적으면
그 DTO 에만 적용됩니다 (검색 DTO 쪽이 우선). 형식은 `sortCode` 와 같습니다: 속성 + 방향(`+` 오름차순, `-` 내림차순,
생략하면 오름차순), 쉼표로 여러 개.
```yaml
entity:
  Product:
    meta: entity @root @expose(20) @sort(name+)
  PurchaseOrder:
    meta: entity @root @expose(20) @sort(orderDate-, orderId-)
```
생성: `@Builder.Default private String sortCode="name+";` (Kotlin `override var sortCode: String? = "name+"`).
요청이 `sortCode` 를 보내면 그것이 이깁니다. Pet Store 상품 검색이 이름순으로 나오는 것을 `ShopFlowTest` 가 확인합니다.
- 엔티티에 없는 속성을 적으면 DSL 경고(`@sort(...): x is not a field of Product`) 후 그 속성만 빠집니다 (정렬 400 방지).
- `@sort` 가 없으면 예전처럼 정렬 없이 조회합니다.
- 3.0 규칙 엔진(`elcore3`) 기능입니다. 2.x 생성기(`elcore`)는 `@sort` 를 읽지 않습니다.

#### 검색이 정렬할 수 있는 것 - 응답이 보여 주는 것만
> **동작:** v3, Kotlin; JPA, MyBatis (mode: mybatis), MongoDB (mode: mongo); layered, ddd, hexagonal · **안 됨:** 2.x-compatible output (output = 'v2') 와 2.x generator - 예전처럼 어떤 속성으로든 정렬; env.yml 의 `interface.sortable` 이 런타임 것이 아닌 자신만의 인터페이스인 도메인 - 검사 안 함 (경고)

`sortCode`(`"orderDate-,total+"`)와 `sortColumn` + `sortAscending` 은 엔티티 속성을 이름으로 적습니다 - `name`, 내장 값의 부분
`deliveryAddress.city`, 조인한 행의 `customer.name`. 검색은 그 응답이 보여 주는 속성으로만 정렬합니다. 그 밖의 속성은 조회를
만들기 전에 **400**, 코드 `no-such-property` 로 거절합니다:
```json
{ "code": "no-such-property", "title": "Invalid request",
  "detail": "The search cannot be sorted by 'customer.email'; sort by one of [orderId, orderDate, status, deliveryAddress.street1, ...]" }
```
- 이유: 응답이 빼 놓은 값도 그 값으로 정렬하면 순서가 드러납니다. Pet Store 의 MANAGER 는 모든 주문을 검색합니다.
  `customer.email`, `creditCard.creditCardNumber`(`@writeonly`), `customer.password`(해시)로 정렬하면 그 값들의 순서가
  드러났고, 자기 주문을 그 사이에 넣어 보면 값 자체까지 드러났습니다.
- 정렬할 수 있는 것: 검색의 응답 DTO 가 자기 이름으로 보여 주는 값; 응답이 담는 내장 값의 부분(`deliveryAddress.city`);
  `@ref` 필드의 경로(`productName: string @ref(product.name)` -> `product.name`, 평탄화한 키 `customer.customerId`); 응답이
  DTO 째로 담는 조인 행의 값(ProductDTO 에 `category: CategoryDTO` 가 있으면 `category.name` - 누구나 읽을 수 있는 행이고,
  DTO 가 담는 것은 그런 행뿐입니다); 엔티티의 키; `@sort` 기본 정렬(정렬을 적지 않은 검색은 이미 그 순서로 답합니다.
  응답이 보여 주지 않는 값이면 DSL 경고).
- 보여 주지 않으므로 정렬하지 않는 것: `@password`, `@writeonly` / `@nooutput`, `@jsonignore`(또는 네이티브 `@dto:` 의 `JsonIgnore` /
  `WRITE_ONLY`), 가려서 쓰는 값(`@Mask`), 읽기 뷰가 없는 `@view`(jsonview 를 켰을 때), 비밀번호를 읽는 `@ref`, 응답이 담지 않는 조인 행의 모든 값. 목록(List)으로는 정렬하지 않습니다. `@sensitive`,
  `@encrypt` 값은 응답에 보이므로 정렬됩니다(암호화한 컬럼은 암호문 순서).
- 엔티티에 없는 속성도 같은 답을 받으므로, 거절만으로는 숨긴 속성과 없는 속성을 구별할 수 없습니다. JPA 는 전에도 그 경우
  `no-such-property` 로 답했고, MyBatis 와 MongoDB 는 `bad-request` 와 `X cannot be sorted by ...` 로 답했습니다.
- 응답이 보여 주지 않는 조인 값으로 정렬하려면 보여 주십시오: DTO 에 `customerEmail: string @ref(customer.email)` 를 두면
  `customer.email` 로 정렬됩니다. 순서가 말하는 것과 응답이 말하는 것이 같아집니다.
- 검사는 검색 DTO 자신의 `getSort()` 이므로 검색을 부르는 모든 곳에 적용됩니다: `POST .../search`, `POST .../export`(본문의
  `sortCode` 와 검색의 것), 그리고 검색 DTO 로 `findBySearch` 를 부르는 모든 코드 -
  생성된 GraphQL 검색도 그렇게 부릅니다.
- 생성 결과, 검색 DTO 마다 (Pet Store `PurchaseOrderSrchDTO`, 줄임):
```java
/** What a sort may name: the values the search's response shows, its key and its default order. */
private static final java.util.Set<String> SORTABLE_PROPERTIES = java.util.Collections.unmodifiableSet(
        new java.util.LinkedHashSet<String>(java.util.Arrays.asList(
                "orderId",
                "orderDate",
                "status",
                "deliveryAddress.street1",
                // ... PurchaseOrderDTO 가 보여 주는 나머지: deliveryAddress.city, creditCard.creditCardType, total, version ...
                "customerId")));

@Override
public java.util.Set<String> sortableProperties() {
    return SORTABLE_PROPERTIES;
}
```
  Kotlin: `override fun sortableProperties(): Set<String> = setOf("ticketId", "subject", ...)`. 도메인의 `SortableObject` 가 각
  속성을 런타임의 `io.elasticore.springboot3.dto.SortCheck.sortable(...)` 에 넘기고, 목록에 없는 속성은 거기서 거절됩니다.
  `sortableProperties()` 를 재정의하지 않은 DTO(null)는 예전처럼 어떤 속성으로든 정렬합니다.
- 런타임의 `io.elasticore.springboot3.dto.SortableObject`(init 마법사의 env.yml 이 `interface.sortable` 로 적는 것)도
  `sortableProperties()` 를 선언합니다(DTO 가 자기 목록을 내지 않으면 null 이라 2.x 코드는 예전처럼 정렬): 그 위의 3.0 검색 DTO 도
  같은 방식으로 검사됩니다. env.yml 에 자신만의 인터페이스를 둔 도메인은 그 인터페이스를 그대로 씁니다: 그 인터페이스에 없을
  수 있는 메서드를 검색 DTO 가 재정의하지 않고, 실행이 그렇게 알리며(DSL 경고), 정렬은 검사하지 않습니다 - 그 `getSort()` 에서
  `SortCheck.sortable(...)` 을 부르십시오. 응답 DTO 가 도메인 모델에 없는 검색도 검사하지 않습니다(DSL 경고).
- HTTP 로 확인: Pet Store `SortTermTest`(MANAGER, sortCode, sortColumn, export), MyBatis Pet Store
  `ShopFlow.aSortOnWhatTheResponseDoesNotShowIsRefused`(SQL 이 준비되지 않음), `elasticore-template-kt` `SortTermTest`(Kotlin),
  `elasticore-template-mongo` `ClubApi` / `ShopApi` 와 `elasticore-template-kt-mongo` `ClubApi`(MongoDB).

### 4.2.2 @search(words:...) - 여러 필드를 찾는 검색창 하나
> **동작:** v3, Kotlin (JPA), MyBatis, MongoDB (Java, Kotlin) · **안 됨:** 2.x-compatible output (output = 'v2') - 경고 후 속성을 뺌; 2.x generator (생성 안 됨)
검색 DTO 의 필드 하나에 들어온 글을 공백으로 나눕니다: 모든 단어가 찾아져야 하고, 각 단어는 적은 필드 중 어디에 있어도 됩니다.
```yaml
dto:
  ProductSrchDTO:
    meta: dto @searchable(entity=Product, pageSize=20)
    fields:
      keyword: string(50) @search(words:name, description, category.name)
```
`words:` 뒤에 공백을 두지 마세요 - YAML 이 `: ` 를 키로 읽어 파일을 읽지 못합니다. 생성(Kotlin 도 같고 `keyword!!`):
`sp = sp.and((r,q,c) -> io.elasticore.springboot3.mapper.Words.match(r, q, c, keyword, "name", "description", "category.name"));`
- 단어마다 대소문자 무시 포함 검색이고 `%`·`_` 는 문자입니다 (`@search(like)` 와 같음). 앞의 다섯 단어를 찾고, `(50)` 이 글 길이를 막습니다.
- 관계 경로(`category.name`)는 LEFT JOIN 이라 분류 없는 상품도 이름으로 찾아집니다. 컬렉션을 지나는 경로(`products.name`)는 단어마다 EXISTS 로 묻습니다: 단어가 서로 다른 멤버에 있어도 되고, 행은 한 번씩만 나옵니다.
- MyBatis(매퍼 XML)와 MongoDB(리포지토리의 `Criteria`)도 같은 규칙으로 글을 나눕니다. MyBatis 는 단어마다 대략 `AND (LOWER(t.name) LIKE #{w} ESCAPE '!' OR ...)` 를 쓰고, 매퍼에 있는 조인을 지나며 컬렉션은 EXISTS 로 묻습니다; 조인한 행보다 먼 경로는 DSL 경고 후 빠집니다. 남는 경로가 없으면 빌드는 멈추지 않고 DSL 경고입니다(검색창이 아무것도 좁히지 않음). MongoDB 는 저장된 필드, 임베디드 값, 문서가 품은 멤버에 대한 대소문자 무시 정규식의 `$or` 들을 `$and` 로 씁니다; 참조를 지나는 경로(`category.name`)는 DSL 경고 후 빠집니다 - 문서에는 상대의 id 만 저장되기 때문입니다.
- 엔티티의 문자 필드가 아닌 경로(`x is not text`, `Product has no field x`)는 DSL 경고 후 빠지고, 남는 경로가 없으면 빌드가 멈춥니다(모든 행에 맞게 되므로).
- 검색 DTO 를 선언하면 `@expose` 가 만들던 것을 대신합니다: 화면이 보내는 다른 조건도 함께 적으세요. 런타임 클래스는 같은 버전의 `elasticore-springboot3`/`-4` 에 있습니다. Pet Store `WordsSearchCheck`(JPA), H2·PostgreSQL·Oracle·SQL Server 에서; MyBatis 펫스토어의 `ShopFlow` 와 `elasticore-template-ddd-mybatis` `DomainOnDatabase`, H2 와 `dbTest` 에서.

### 4.3 @searchBypass
검색 DTO 생성시 해당 필드를 검색 조건에서 제외.
```yaml
internalId: string @searchBypass
```

### 4.4 JSON 어노테이션

```yaml
userName: string @json("user_name")            # @JsonProperty("user_name")
amount: BigDecimal @jsonSerialize(using=com.example.MoneySerializer)   # 아직 생성 안 됨: 어떤 출력도 @JsonSerialize 를 쓰지 않음
optionalField: string @jsoninclude             # @JsonInclude
```
별칭: `@json` = `@jsonproperty`, `@jsoninclude` = `@includejson`

### 4.5 Bean Validation

```yaml
email: string(100) @email                       # @Email
isbn: string(13) @pattern('^[0-9]{13}$', 'ISBN must be 13 digits')   # @Pattern(regexp = ..., message = ...) - 2.2 참조
birthDate: date @past                           # @Past
eventDate: datetime @future                     # @Future
orderDate: datetime @pastorpresent              # @PastOrPresent
checkInDate: date @futureorpresent              # @FutureOrPresent
address: AddressDTO                             # DTO 타입 -> @Valid 자동 추가
```

메시지 패턴: `"{FieldName} required"`, `"{FieldName} max {n}"`, `"Email format invalid"`, `"Date must be past"` 등 간단한 영어.
`@pattern` 은 메시지를 직접 줄 수 있고, 생략하면 `"<라벨> is not in the expected form"` 입니다(TS 클라이언트와 같은 문장).

---

## 4.6 @jsonview - DTO 필드 가시성 제어 (JsonView)

> **Since: 2.1**

### 개요
Jackson `@JsonView`를 활용하여 REST API 작업별(Create/Update/Read) DTO 필드 가시성을 제어합니다.
하나의 DTO 클래스로 Create, Update, Read 작업에서 서로 다른 필드를 Swagger에 노출할 수 있습니다.

### DTO 메타 어노테이션: @jsonview

| 값 | 설명 |
|---|---|
| `@jsonview` | 수동 모드. 필드에 `@view` 지정 필요 |
| `@jsonview(auto)` | 자동 모드. 기존 어노테이션에서 가시성 자동 추론 |
| `@jsonview(false)` | 명시적 비활성화 |

```yaml
dto:
  ProductDTO:
    meta: dto @template(Product) @jsonview(auto)
```

Entity에서 자동 생성되는 DTO에도 적용 가능:
```yaml
entity:
  Product:
    meta: entity @expose @jsonview(auto)
```

### 필드 어노테이션: @view

> **Since: 2.1**

두 가지 문법을 지원합니다:

**단축 문법** (권장):
```yaml
fields:
  id: long @id @view(r)          # Read만
  name: string @view(cru)        # Create, Read, Update 모두
  status: string @view(ur)       # Update, Read만
```

**전체 이름 문법**:
```yaml
fields:
  id: long @id @view(read)
  name: string @view(create,update,read)
```

| 문자 | 전체 이름 | 의미 | Controller 매핑 |
|------|----------|------|----------------|
| `c` | `create` | 생성 작업에서 표시 | `@PostMapping` |
| `u` | `update` | 수정 작업에서 표시 | `@PutMapping` |
| `r` | `read` | 조회 응답에서 표시 | `@GetMapping`, 모든 응답 |

**규칙**:
- `@view` 없는 필드: 모든 View에서 표시 (기본 동작)
- `@jsonview` 없는 DTO: 기존과 100% 동일한 코드 생성

### 자동 추론 규칙 (@jsonview(auto))

| 기존 어노테이션 | Create | Update | Read | 추론 근거 |
|----------------|:------:|:------:|:----:|----------|
| `@id @genid` | ❌ | ✅ | ✅ | 자동 생성 ID |
| `@id @sequence` | ❌ | ✅ | ✅ | DB 시퀀스 ID |
| `@id` (수동) | ✅ | ✅ | ✅ | 사용자 지정 ID |
| `@updatable(false)` | ✅ | ❌ | ✅ | 수정 불가 필드 |
| `@jpa:CreatedDate` | ❌ | ❌ | ✅ | 자동 주입 필드 |
| `@jpa:LastModifiedDate` | ❌ | ❌ | ✅ | 자동 주입 필드 |
| `@jpa:Version` | ❌ | ❌ | ✅ | 낙관적 잠금 |
| `@formula(...)` | ❌ | ❌ | ✅ | 계산 필드 |
| `@readonly` / `@noinput` | ❌ | ❌ | ✅ | 서버가 정하는 필드 (§2.2) |
| `@writeonly` | ✅ | ✅ | ❌ | 쓰기 전용 |
| 일반 필드 | ✅ | ✅ | ✅ | 기본값 |

### env.yml 설정

> **Since: 2.1**

```yaml
elasticore:
  config:
    jsonview: auto  # false(기본) | true | auto
```

- `false`: 기본값. 개별 entity/dto에 `@jsonview` 설정하기 전까지 비활성화
- `true`: 수동 모드. `@view` 지정 필요
- `auto`: 전체 auto 모드. 모든 DTO에 자동 추론 적용

### 생성 코드 예시

**DSL 입력**:
```yaml
dto:
  ProductDTO:
    meta: dto @template(Product) @jsonview(auto)
    fields:
      id: long @id @view(r)
      name: string(100) @view(cru)
      status: string(20) @view(ur)
      createdAt: datetime @view(r)
```

**생성 결과 (DTO)**:
```java
@JsonView(Views.Read.class)
private Long id;

@JsonView({Views.Create.class, Views.Update.class, Views.Read.class})
private String name;

@JsonView({Views.Update.class, Views.Read.class})
private String status;

@JsonView(Views.Read.class)
private LocalDateTime createdAt;

// @view 없는 필드는 @JsonView 미생성 → 모든 View에서 표시
private BigDecimal price;
```

**생성 결과 (Controller)**:
```java
@JsonView(Views.Read.class)
@PostMapping
public ProductDTO create(@JsonView(Views.Create.class) @Valid @RequestBody ProductDTO inputDto) { ... }

@JsonView(Views.Read.class)
@PutMapping
public ResponseEntity<ProductDTO> update(@JsonView(Views.Update.class) @RequestBody ProductDTO updateDto) { ... }

@JsonView(Views.Read.class)
@GetMapping("/{id}")
public ResponseEntity<ProductDTO> findById(@PathVariable Long id) { ... }
```

### 주의사항
- **ElastiCORE 2.1 이상** 필요 (`@jsonview`, `@view`, env.yml `jsonview` 설정 모두 해당)
- **`spring.jackson.mapper.default-view-inclusion=true`를 application.yml에 반드시 명시 설정해야 함**
  - ⚠️ Spring Boot의 기본값은 **false**입니다 (Spring의 `Jackson2ObjectMapperBuilder`가
    `MapperFeature.DEFAULT_VIEW_INCLUSION`을 비활성화)
  - false 상태에서 컨트롤러에 `@JsonView`가 적용되면 `@JsonView`가 없는 모든 필드가
    요청/응답에서 **통째로 제외**되므로, jsonview 기능 사용 시 이 설정은 필수입니다
  ```yaml
  # application.yml (jsonview 기능 사용 시 필수)
  spring:
    jackson:
      mapper:
        default-view-inclusion: true
  ```
- `@view`와 기존 `@readonly`/`@writeonly`는 독립적으로 동작
- springdoc-openapi v2.0+ (Spring Boot 3) 또는 v1.7+ (Spring Boot 2) 필요

---

## 5. Enumeration Annotations

### @db(field) / @json(field)
DB 저장 필드와 JSON 직렬화 필드 지정.
그 타입 필드의 컬럼 길이는 `@db` 필드의 길이입니다(`code: string(2)` -> `@Column(length = 2)`, `VARCHAR(2)`).
2.x 생성기와 2.x 호환 출력(`output = 'v2'`)은 컬럼에 다른 속성이 하나도 없을 때만 이 길이를 씁니다:
필수(`!`), `@unique`, `@updatable(false)` 필드는 거기서 JPA 기본값 255 가 됩니다. v3 출력은 언제나 길이를 줍니다.
```yaml
enumeration:
  BoardType:
    meta: enum @db(code) @json(code)
    fields:
      code: string(2)
      name: string(20)
    values:
      NOTICE: { code: "NT", name: "Notice" }
      FREE: { code: "FR", name: "Free" }
```

---

## 6. Port Annotations

상세 내용은 `elasticore-dsl-port-guide.md` 참조.

### HTTP Port
```yaml
port:
  ExternalApi:
    meta: http @url("https://api.example.com") @auth(API-KEY)
    methods:
      getUser:
        meta: method @get("/users/{userId}")
      createUser:
        meta: method @post("/users")
```
지원 메서드: `@get`, `@post`, `@put`, `@delete`, `@patch`

### DBMS Port
```yaml
port:
  BoardService:
    meta: dbms @datasource("main")
    methods:
      findByStatus:
        meta: method @query("SELECT b FROM Board b WHERE b.status = :status") @pageable
      deleteOld:
        meta: method @native("DELETE FROM board WHERE created < :date")
```

---

## 7. Best Practices

### 성능
- `@fetchjoin`: 항상 함께 조회하는 연관 엔티티에 사용. count 쿼리에서 자동 제외됨.
- `table.autoJoin=true` (env.yml): 모든 엔티티 참조 필드에 fetchjoin 자동 적용. 개별 지정 불필요.
- `@cascade(ALL)`: 생명주기가 동일한 엔티티에만 사용. 대량 컬렉션에서는 성능 영향 고려.
- `@pageable` / `@expose` pageSize: 과도한 값 설정시 메모리 사용량 증가. 요청은 한 페이지에 1000 건, 또는 `@expose(maxPageSize=N)` 까지만 받습니다 (3.0 코드).

### 검색 조건 선택
- **정확한 코드/ID 검색**: `eq` 또는 `=` (기본값)
- **텍스트 부분 검색**: `like` (v3 모드는 대소문자 무시, 레이어드 Java 는 구분), `%_%` (항상 구분), `%__%` (항상 무시)
- **날짜 범위**: `between` (LocalDate는 자동 +1일 포함)
- **다중 선택 필터**: `in`
- **숫자 비교**: `>=`, `<=`, `>`, `<` (v3 모드에서는 `gte`, `lte`, `gt`, `lt` 도 같음. 2.x 호환 모드는 기호만)
- **같지 않음**: `!=` 또는 `ne` (v3 모드 전용)
- **유연한 검색 UI**: `auto` (사용자가 %를 입력하면 like, 아니면 eq)

### DTO template 활용
- `@template(Entity)` 사용시 Entity의 `string(n)` 길이가 자동으로 `@Size(max=n)` 반영.
- 명시적 `@size` 지정시 우선 적용.
- `--`로 불필요한 필드 제외.
- 여러 DTO/Entity를 조합하여 복합 DTO 생성 가능.

### 인덱스와 검색
- `@search` 사용 필드에는 `@Index` 설정 권장.
- `like` 검색은 접두사(`_%`)만 인덱스 활용 가능. `%_`와 `%_%`는 full scan.
- `between` 검색 대상 컬럼은 인덱스 설정시 범위 스캔 최적화.

### 기본값 활용
- `@table`: 미지정시 엔티티명을 snake_case 자동 변환.
- `@Column`: 미지정시 필드명을 snake_case 자동 변환.
- `@search`: `@expose` 엔티티에서 미지정시 타입별 자동 할당.
- `@pageable`: 기본 pageSize=20.

---

## 8. 주의사항 및 해결방법 (Known Limitations & Workarounds)

### 8.1 소수가 있는 @min/@max
> **동작:** v3, Kotlin · **안 됨:** 2.x 호환 출력(output = 'v2')과 2.x 생성기 (`double`·`float` 의 소수 경계는 컴파일되지 않음)

`@Min`, `@Max` 는 `long` 만 받습니다. 그래서 3.0 코드는 `double`·`float` 에 소수가 있는 경계를 `@DecimalMin` /
`@DecimalMax` 로 씁니다. Hibernate Validator 는 이것을 어떤 숫자 타입에서도 검사합니다. 정수 경계는 `@Min` / `@Max`
그대로이고, `bigdecimal`·`money` 는 항상 `@DecimalMin` / `@DecimalMax` 입니다.

```yaml
fields:
  rating: double @min(0.5) @max(5.0)   # @DecimalMin("0.5") @DecimalMax("5.0")
  temperature: float @min(-273)        # @Min(-273)
  price: bigdecimal(10.2) @min(0.01)   # @DecimalMin("0.01")
```

2.x 호환 출력(`output = 'v2'`)은 2.x 가 늘 그랬듯 `@Min(0.5)` 를 쓰고, 이것은 컴파일되지 않습니다. 그 출력에서는 정수
경계를 쓰거나 3.0 코드로 생성하세요.

### 8.2 DSL 타입이 아닌 단어 주의 (Invalid Field Types)

필드 타입에는 DSL 가이드 "값 타입 한눈에" 표에 있는 타입만 씁니다. 표에 없는 단어는 그대로 Java 타입명이 되어
(`private uuid id;`) 컴파일되지 않습니다.
생성할 때 그런 단어를 경고하고, `uuid`, `short`, `byte`, `char`, `OffsetDateTime`, `ZonedDateTime` 이면 무엇을 쓸지도 알려 줍니다: `unresolved type 'uuid' - ... - write string(36), or string @id @genid for a generated key instead`.

| 쓰고 싶은 것 | 쓰는 법 | 비고 |
|-----------|--------|-----|
| UUID 키 | `string @id @genid` | `uuid` 는 타입이 아닙니다. 길이를 주면(`string(36)`) UUID 가 아니라 ElastiCORE ID 가 만들어집니다 (위 `@genid` 절) |
| JSON 문서 | `json` | `String` + `columnDefinition = "json"` |
| 큰 문자열 | `clob` | `String`, 행 안의 긴 문자열: PostgreSQL text, Oracle clob, SQL Server varchar(max) - 한글은 UTF-8 collation 으로 (3.0 규칙 엔진). 2.x(`build`/`elcore`)는 매핑하지 않으므로 `text` 를 씁니다 |
| 바이너리 | `blob` | `byte[]`, 행 안의 긴 바이트: PostgreSQL bytea, Oracle blob. JSON 에서는 base64 (3.0 규칙 엔진 전용) |

`json`·`blob`·`clob` 은 3.0.260925 부터 지원하는 타입입니다. 그 이전 버전에서는 `private json metadata;` 처럼
DSL 단어 그대로 생성되어 컴파일되지 않았으므로 `text` 로 대신했습니다. 3.0.261115 까지 `clob`·`blob` 은 `@Lob` 이었고,
PostgreSQL 은 이를 따로 저장해 컬럼에 번호만 남깁니다 - 손으로 넣은 `@Lob` 도 같습니다. 타입별 생성 결과는 DSL 가이드의 값 타입 표를 따릅니다.

```yaml
entity:
  Product:
    fields:
      productId:  string @id @genid      # UUID
      metadata:   json
      attachment: blob
```

### 8.3 SQL 예약어, 그리고 복합 키 안의 관계
> **동작:** v3, Kotlin (JPA) · **안 됨:** 2.x 호환 출력(output = 'v2')과 2.x 생성기 (알리지 않음); MyBatis (mode: mybatis) 는 예약어를 따로 알림

Oracle, PostgreSQL, SQL Server 가 예약한 단어로 이름 붙은 테이블·컬럼은 그 DB 에서 만들 수 없습니다. Hibernate 는
기본으로 이름을 따옴표로 감싸지 않기 때문입니다: `order`, `group`, `user`, `date`, `level`, `comment`, `size`,
`number` 등. 엔티티 `Order` 는 테이블 `order` 가 됩니다. 3.0 코드는 생성할 때 엔티티마다 한 번, 이름마다 거절하는 DB 를 - `ddl.databases` 에 적은 DB 중에서 (`level`·`comment` 는 Oracle 만) - 짚어 알리고 계속
진행합니다:

```
[Shop] Order: the table order (Oracle, PostgreSQL, SQL Server and H2), the column group (Oracle, PostgreSQL, SQL Server and H2) are reserved words there and cannot be created unquoted - name it otherwise with @table / @column.
```

DSL 에서 다른 이름을 주세요. Java 이름은 그대로입니다:

```yaml
entity:
  Order:
    meta: entity @table(purchase_order)
    fields:
      orderId: long @id @sequence
      group: string(10) @column(group_code)
```

`@expose` 엔티티에서는 관계가 복합 키의 일부가 될 수 없습니다 (`itemSeq: int @id` 옆의 `order: Order @id @ManyToOne`).
컨트롤러가 키 필드마다 경로 변수로 받는데, 관계는 관련 엔티티 자체라 경로로 받을 수 없어 컨트롤러가 컴파일되지
않았습니다. 3.0 코드는 여기서 빌드를 멈춥니다:

```
[elcore3] Shop.OrderItem: its composite key holds the relation order: Order, and an exposed entity's controller takes each key field in the path, which a relation cannot be - key it by the related key's value (orderId: long @id), or do not expose it
```

키를 값으로 두거나(`orderId: long @id` 와 `itemSeq: int @id`, DSL 가이드의 "복합 키"), 엔티티를 노출하지 마세요.

### 8.4 @audited 엔티티와 연관관계

`@audited` (Hibernate Envers) 엔티티가 감사되지 않는 엔티티와 관계를 가질 때, `@NotAudited` 어노테이션이 필요합니다.

#### 자동 처리
코드 생성기가 다음 경우에 자동으로 `@NotAudited` 추가:
- `@audited` 엔티티의 `@ManyToOne`, `@OneToMany`, `@ManyToMany` 필드
- 참조 대상 엔티티가 `@audited`가 아닌 경우

```yaml
entity:
  Order:
    meta: entity @audited
    fields:
      orderId: long @id @sequence
      customer: Customer @ManyToOne      # Customer is NOT @audited
      items: List<OrderItem> @OneToMany(mappedBy="order")  # OrderItem is NOT @audited

# Generated Java code (automatic):
# @NotAudited
# @ManyToOne
# private Customer customer;
#
# @NotAudited
# @OneToMany(mappedBy = "order")
# private List<OrderItem> items;
```

#### 수동 명시
자동 생성이 누락된 경우 YAML에 명시:
```yaml
fields:
  customer: Customer @ManyToOne @notaudited
  items: List<OrderItem> @OneToMany(mappedBy="order") @notaudited
```

#### 검증 필요 사항
1. 생성된 Java 코드 컴파일 확인
2. `@audited` 엔티티의 모든 관계 필드 검토
3. 비감사 엔티티 참조시 `@NotAudited` 존재 확인
4. 누락 발견시 YAML 재생성 또는 Java 코드 수동 수정

### 8.5 비교 키워드와 같지 않음 (모드에 따라 다름)
> **동작:** v3, Kotlin · **안 됨:** 2.x-compatible output (output = 'v2'), 2.x generator - 같은 값 비교 (생성 안 됨)

Section 3.2 의 연산자 외에는 **사용 불가**합니다. 비교 키워드와 `!=` 는 모드에 따라 다르게 동작합니다.

| 쓴 것 | v3 모드 (기본값인 레이어드 Java, 헥사고날·DDD, Kotlin) | 레이어드 Java (`output = 'v2'`), 2.x |
|---|---|---|
| `gt`, `gte`/`ge`, `lt`, `lte`/`le` | `>`, `>=`, `<`, `<=` 와 같음 (3.0.261027-rc2 부터) | **정확 일치** - 경고 없음 |
| `!=`, `ne`, `neq` | 같지 않음 (`notEqual`) | **정확 일치** - 경고 없음 |

비어 있는지(IS NULL / IS NOT NULL) 검색은 `@search(isnull)` 하나로 합니다 (3.4.1).

```yaml
fields:
  price: int @search(>)      # 모든 모드
  age: int @search(<=)       # 모든 모드
  stock: int @search(gte)    # v3 모드: >= 와 같음. 2.x 호환 모드: 정확 일치
  code: string(10) @search(ne)  # v3 모드 전용
```

어느 모드에서도 같은 결과를 원하면 기호를 쓰세요.

### 8.6 between 검색과 LocalDate +1일 동작
> **동작:** JPA · **안 됨:** MyBatis (mode: mybatis) - `col >= from AND col <= to`, LocalDate 의 To+1 일 없음 (생성 안 됨)

`@search(between)`에서 **LocalDate 타입만** 특수 처리됩니다. To 값에 자동으로 +1일을 적용하여 하루 끝까지 포함합니다.

```yaml
entity:
  Order:
    fields:
      orderDate: date @search(between)       # LocalDate - automatic +1 day to 'To'
      createDateTime: datetime @search(between)  # LocalDateTime - no +1 day
```

생성되는 Specification 로직:
```java
// LocalDate: To+1 applied
if(orderDateFrom != null && orderDateTo != null) {
    LocalDate adjustedTo = orderDateTo.plusDays(1);  // +1 day
    return sp.and((r,q,c) -> c.between(r.get("orderDate"), orderDateFrom, adjustedTo));
}

// LocalDateTime: No adjustment
if(createDateTimeFrom != null && createDateTimeTo != null) {
    return sp.and((r,q,c) -> c.between(r.get("createDateTime"), createDateTimeFrom, createDateTimeTo));
}
```

#### 주의사항
- **LocalDate 타입**: 2024-01-01 ~ 2024-01-31 검색시 자동으로 2024-02-01 00:00:00까지 포함
- **LocalDateTime 타입**: 입력값 그대로 사용, +1일 적용 안됨
- **숫자/기타 타입**: 입력값 그대로 사용

### 8.7 권장사항 요약

1. **@min/@max**: `double`·`float` 의 소수는 3.0 코드에서 `@DecimalMin/@DecimalMax` 가 됩니다. 2.x 호환 출력에서는 정수만 쓰세요
2. **DSL 타입**: DSL 가이드 값 타입 표에 있는 타입만. `uuid` 는 타입이 아님 (UUID 키는 `string @id @genid`)
3. **필드명**: SQL 예약어로 된 테이블·컬럼 이름은 3.0 코드가 생성할 때 알림 - `@table` / `@column` 으로 다른 이름을 줌 (8.3)
4. **검색 연산자**: 3.2 의 연산자만 사용. 비교는 기호(`>`, `<=`)가 모든 모드에서 같음 (키워드·`!=` 는 v3 모드만, 8.5)
5. **between + LocalDate**: +1일 자동 적용 이해 필요
6. **@audited**: 생성 후 관계 필드 `@NotAudited` 검증 필수
7. **코드 생성 후 검증**: 항상 컴파일 후 오류 확인

## @root / @aggregate — 애그리거트 경계 (DDD 룰셋)
> **동작:** ddd, hexagonal · **안 됨:** layered (생성 안 됨)

`ddd-aggregate` 규칙을 쓰는 프로젝트에서, 엔티티가 **애그리거트 루트인지 멤버인지**를
명시합니다. 붙이지 않으면 모델에서 추론합니다.

| 형태 | 의미 |
|---|---|
| `@root` | 이 엔티티는 **애그리거트 루트**입니다 |
| `@aggregate(Order)` | `Order` 애그리거트의 **멤버**입니다 |
| `@aggregate` (값 없음) | `@root`와 같은 말 |
| (없음) | `@root` 엔티티가 `@OneToMany` 목록으로 가졌거나 `@cascade` 로 담았으면 그 루트의 멤버, 아무도 안 가졌으면 루트 |

**대부분 아무것도 안 써도 됩니다.** 규칙은 셋입니다.
1. `@root` 가 있으면 루트.
2. `@root` 인 엔티티가 `List<X> @OneToMany(...)` 로 가진 `X` 는 그 루트의 멤버 (`@aggregate` 불필요).
3. 아무도 목록으로 갖지 않는 엔티티는 혼자 쓰이는 루트.

`@root` 가 **꼭 필요한** 곳: 다른 루트가 목록으로 갖고 있지만 자기도 루트인 엔티티
(`Customer.orders: List<Order>` 의 `Order`). `@aggregate(X)` 가 필요한 곳: 두 루트가 같은 엔티티를
목록으로 가져 소속이 모호할 때.

각 애노테이션이 **한 가지만 말합니다.** 함께 써도 됩니다 —
`@root @aggregate(Order)`처럼 자기가 무엇인지와 어느 애그리거트를 이끄는지를
같이 적을 수 있고, 둘은 모순되지 않습니다(`@root`가 이깁니다).

### 왜 추론만으로는 부족한가

`@cascade`는 **영속성 결정**이지 도메인 결정이 아닙니다. 대개 애그리거트 경계와
일치하지만, 어긋나는 경우가 있습니다.

```yaml
  # 두 애그리거트가 함께 저장되지만 각자 루트인 경우
  CustomerProfile:
    meta: entity @service @root           # cascade로 담겨도 루트

  # JPA cascade 없이 코드로 생명주기를 관리하는 멤버
  OrderNote:
    meta: entity @service @aggregate(Order)
```

### 생성물에 미치는 영향

멤버는 **repository / service / controller / service_test를 받지 않습니다.**
애그리거트는 루트를 통해 적재·저장되고, 멤버는 루트에서 탐색해 도달하기 때문입니다.
`RepositoryHelper`도 루트의 리포지터리만 주입합니다.

값 객체는 별도 애노테이션이 없습니다 — **`@embeddable`이 이미 그 뜻**입니다
(자기 식별자가 없고 소유자에 인라인 저장). 자세한 내용은 `elasticore-rule-guide.md`를
보세요.

## `domainService` - 3.1 에서 제거됨

`domainService:` 섹션은 3.1 부터 읽지 않습니다(issue 370). 이 섹션이 남은 프로젝트도 빌드됩니다: 빌드가
항목마다 알림을 출력하고(`DSL_WARN` 이 아닌 알림이라 `elcoreValidate -Pstrict` 는 세지 않습니다), 3.0 이
생성한 클래스는 당신의 코드가 쓰는 동안 남습니다. 클래스를 직접 쓰세요 - `domain.service` 패키지의
`@Service` 로, 생성자에서 리포지터리 포트를 받습니다 - 그리고 그 항목을 지웁니다:

```java
// domain/service/PricingService.java - 당신의 파일
import com.acme.shop.domain.repository.OrderRepositoryPort;
import com.acme.shop.domain.repository.ProductRepositoryPort;
import org.springframework.stereotype.Service;

@Service
public class PricingService {

    private final OrderRepositoryPort orders;
    private final ProductRepositoryPort products;

    public PricingService(OrderRepositoryPort orders, ProductRepositoryPort products) {
        this.orders = orders;
        this.products = products;
    }

    // 연산은 여기에.
}
```

`env.yml` 의 `namespace.domainService` 는 그대로입니다: 아키텍처 테스트가 그 패키지를 도메인 코드로 검사합니다.

## @behavior — 엔티티 행위 (DDD 룰셋)
> **동작:** ddd, hexagonal · **안 됨:** layered (생성 안 됨)

엔티티에 **업무 메서드를 둘 자리**를 만듭니다. `ddd-behavior` 규칙(`ddd-springboot` /
`hexagonal-springboot` 및 Kotlin 번들에 포함)이 처리합니다. DDD 번들에서 **루트는 적지 않아도
기본으로 나뉩니다** - meta 의 `@behavior` 는 루트가 아닌 엔티티를 나누거나 뜻을 밝힐 때 씁니다.

| 위치 | 파라미터 | 기본값 | 효과 |
|---|---|---|---|
| 엔티티 meta | 없음 | 루트는 분리, `@editable` 이면 분리 안 함 | `XxxBase`(@MappedSuperclass, 재생성) + `Xxx`(@Entity, generate-once) |
| 필드 | 없음 | 잠김(생성 때만 받음) | setter `protected`, 매퍼가 쓰지 않음, DTO `READ_ONLY` |

필드 `@behavior` 는 **나뉜 루트에서만** 효과가 있습니다. `@editable` 루트나 멤버처럼 나뉘지 않는 엔티티에서는
DSL 경고만 남기고 필드는 요청으로 그대로 쓸 수 있습니다. 어느 엔티티에서나 "요청으로 받지 않는 서버 값" 이
필요하면 `@readonly` 를 씁니다 ([§2.2 @readonly / @noinput](#readonly--noinput---서버가-정하는-필드)).

## @editable — 요청으로 고치는 필드·루트 (DDD 룰셋)
> **동작:** ddd, hexagonal · **안 됨:** layered (생성 안 됨)

DDD 번들에서 루트의 필드는 기본으로 **잠깁니다**: 요청은 루트를 만들 때만 값을 주고, 그 뒤로는
루트의 메서드가 바꿉니다 (PUT 이 잠긴 값을 바꾸려 하면 422). `@editable` 은 이를 엽니다.

| 위치 | 파라미터 | 효과 |
|---|---|---|
| 필드 | 없음 | 공개 setter, PUT 으로 고칠 수 있음 |
| 엔티티 meta | 없음 | 루트 전체가 평범한 데이터 - 분리하지 않고 모든 필드에 공개 setter |

```yaml
Item:                                   # 기준정보: 필드 단위 편집이 본래 모습
  meta: entity @root @editable @expose(20)

SalesOrder:
  meta: entity @root @expose(20)
  fields:
    orderNo: string(20)!                # 잠김: 생성 때만, 이후엔 메서드로
    memo: string(500) @editable         # 언제든 PUT 으로
```

사용 사례:
- **기준정보(마스터 데이터)**: 품목·거래처·코드 - meta `@editable`
- **업무 루트의 메모·연락처** 같은 부가 정보 - 필드 `@editable`
- **초안 편집**: 확정 전까지 요청으로 바꾸는 품목 줄 - 컬렉션 `@editable` (+ 서비스에서 상태 검사)

```yaml
SalesOrder:
  meta: entity @root @behavior @event(Confirmed, Cancelled)
  fields:
    status: OrderStatus @behavior
```

생성 결과 (Java):

```java
// SalesOrderBase.java - 재생성
@MappedSuperclass
@EntityListeners({AuditingEntityListener.class, SalesOrderInvariants.class})
public abstract class SalesOrderBase implements java.io.Serializable {
    @Setter(AccessLevel.PROTECTED)
    private OrderStatus status;
    public void raiseConfirmed() { ... }
}

// SalesOrder.java - 첫 생성 후 개발자 소유
@Entity
@Table(name = "erp_sales_order")
@DynamicUpdate
public class SalesOrder extends SalesOrderBase {
    public void confirm() { ... }
}
```

사용 사례:
- 수주·결재·배송처럼 **상태 전이가 있는 루트**: 전이 규칙을 엔티티 메서드로 (`order.confirm()`)
- **계산 필드**: `recalculate()` 로 합계를 루트가 스스로 유지
- **서비스 슬림화**: 애플리케이션 서비스는 조회·저장·트랜잭션만, 규칙은 엔티티에

## @invariant — 불변식 (DDD 룰셋)
> **동작:** ddd, hexagonal, TypeScript client · **안 됨:** layered (생성 안 됨)

> **어디에 쓸까?** 필드 하나에 대한 규칙은 필드에 씁니다 — `unitPrice: money(12.2)! @min(0.01, '단가는 0보다 커야 한다')`,
> 컬렉션 개수는 `lines: ... @minsize(1, '...')`. DDD 번들에서 루트의 필드 규칙은 저장 시점에도 검사되는 불변식이
> 됩니다. `@invariant` 가 꼭 필요한 것은 **여러 필드를 함께 보는 규칙**뿐입니다:
> - 두 필드 비교: `startDate <= endDate`, `discount <= totalAmount`
> - 다른 필드 값에 따라 필수: 상태가 출고면 출고일 필수
> - 멤버를 모아서 보는 규칙: 품목 금액 합 = 합계, 같은 품목 중복 금지
>
> 조건 문법이 지원하지 않는 규칙(두 필드 비교 등)은 행위 클래스의 메서드나 도메인 서비스에 씁니다.

애그리거트 루트가 **항상 참으로 유지하겠다고 약속한 것**을 선언합니다.
`ddd-invariant` 규칙이 있는 프로젝트(`ddd-springboot` / `hexagonal-springboot`
번들에 포함)에서 동작합니다.

```yaml
  Order:
    meta: entity @root @expose(30) @invariant(items.size > 0, 'an order has at least one line')
```

여러 번 쓸 수 있습니다 — 각 선언이 별개의 약속입니다.

| 파라미터 | 필수 | 설명 |
|---|---|---|
| 조건 | O | 아래 조건 문법 |
| 메시지 | X | 어겼을 때의 문장. 홑따옴표. 생략하면 조건을 그대로 씁니다 |

### 생성물

`OrderInvariants` 리스너 클래스가 생기고 루트의 `@EntityListeners` 에 등록됩니다.

```java
@EntityListeners({AuditingEntityListener.class, OrderInvariants.class})
public class Order extends AuditEntity { ... }
```

```java
public class OrderInvariants {
    @PrePersist
    @PreUpdate
    void check(Order order) {
        if (order == null) return;
        if (order.getItems() == null || order.getItems().size() <= 0) {
            throw new IllegalStateException("an order has at least one line");
        }
    }
}
```

**루트의 메서드가 아닌 이유**: JPA 는 클래스당 라이프사이클 콜백을 하나만
허용하는데, `@genid` 를 쓰는 루트는 이미 `@PrePersist` 를 쓰고 있습니다. 두
개면 경고가 아니라 퍼시스턴스 유닛이 아예 뜨지 않습니다.

**멤버를 지울 때도 검사합니다**: 마지막 멤버만 지우면 루트의 행은 바뀌지 않지만, 멤버에 붙는
`OrderItemRemovalCheck` 리스너가 멤버 행이 지워질 때(flush) 루트의 불변식을 남은 상태로 검사합니다 -
마지막 품목을 지우는 저장은 거절됩니다. `replaceItems` 로 전부 바꾸는 것은 flush 때 이미 채워져 있으므로
허용되고, 루트 자체를 지우는 것도 허용됩니다. 멤버에 루트를 가리키는 필드가 없으면(단방향 관계) 이 검사를
만들 수 없어 빌드가 DSL 경고를 냅니다 - 관계를 양방향(`mappedBy`)으로 매핑하세요.

`ts-model` 번들을 쓰면 브라우저에도 `OrderInvariants.ts` 가 생깁니다 - `violations(order)` 와 `isValid(order)`, 강제가 아니라 폼의 사전 확인입니다.

## @factory — 팩토리 (DDD 룰셋)
> **동작:** ddd, hexagonal · **안 됨:** layered (생성 안 됨)

애그리거트를 **만드는 자리**를 선언합니다. 불변식이 있는 루트는 필드를 하나씩
세팅해서 만들 수 없기 때문입니다.

```yaml
  Order:
    meta: entity @root @invariant(items.size > 0, '...') @factory(place)
```

### 생성물

`OrderFactory.place(...)` 스텁이 생기고, 파일은 **generate-once** 입니다 —
본문은 개발자 것이라 고친 내용은 남습니다. 본문을 쓰기 전에는 시그니처가 루트의 필수 필드를 따라가고, 쓴 뒤에 필수 필드가
바뀌면 파일을 그대로 두고 손으로 옮기라고 알립니다(`KEPT(yours ...)`).

```java
public static Order place(LocalDateTime orderDate) {
    throw new UnsupportedOperationException(
            "OrderFactory.place is where a valid Order is made; write it.");
}
```

시그니처는 루트의 필수 필드입니다. 생성되는 식별자(`@genid`)와 컬렉션은 빠집니다 —
만들기 전에 식별자를 건네받는 팩토리는 아무것도 만들지 않은 것이고, 멤버는 루트의
add 메서드로 들어갑니다.

## `@specification` - 3.1 에서 제거됨

`@specification` 은 3.1 부터 읽지 않습니다(issue 370). 이것이 남은 meta 줄도 빌드됩니다: 빌드가 선언마다
알림을 출력하고(`DSL_WARN` 이 아닌 알림이라 `elcoreValidate -Pstrict` 는 세지 않습니다), 3.0 의 `OrderSpecifications`
클래스는 당신의 코드가 쓰는 동안 남으며, 브라우저용 `OrderSpecifications.ts` 는 당신의 프로젝트에 넘겨집니다 -
그대로 남고, 더는 생성되거나 지워지지 않습니다. 조건을 직접 쓰세요 - 당신의 static `Predicate<Order>`
메서드로 - 그리고 `@specification` 을 지웁니다. 화면에 필요하면 TypeScript 함수도 씁니다:

```java
// domain/model/OrderRules.java - 당신의 파일
import java.math.BigDecimal;
import java.util.function.Predicate;

public final class OrderRules {

    private OrderRules() {
    }

    public static Predicate<Order> highValue() {
        return order -> order.getTotalAmount() != null
                && order.getTotalAmount().compareTo(new BigDecimal("100")) > 0;
    }
}
```

```ts
// orderRules.ts - 당신의 파일; Number(...) 는 숫자로 오든 문자열로 오든 소수를 읽습니다
export function highValue(order: OrderDTO | null | undefined): boolean {
    return order != null && order.totalAmount != null && Number(order.totalAmount) > 100;
}
```

## 조건 문법 (`@invariant`)

| 형태 | 뜻 | 예 |
|---|---|---|
| `필드.size > n` | to-many 멤버 수 | `items.size > 0` |
| `필드 > n` / `<` / `>=` / `<=` / `==` / `!=` | 숫자 비교 (`Integer`/`Long`/`Double`/`BigDecimal` 등, `.size` 도) | `totalAmount >= 100` |
| `필드 notNull` | 설정되어 있음 | `notes notNull` |
| `필드 notEmpty` | to-many 가 비어있지 않음 | `items notEmpty` |

필드·비교·리터럴만 받습니다. 임의 표현식 파서를 만들지 않는 것이 의도입니다.

> **`=` 하나는 쓸 수 없습니다** - 같음은 `==` 입니다. `=` 하나는 키/값의 시작으로 읽힙니다(`@count` 도 같음).
> `:` 도 쓸 수 없습니다 — meta 줄은 YAML 스칼라라
> `이름: ` 이 매핑 시작으로 해석되어 파일 로드가 실패합니다.

읽지 못하는 조건은 **조용히 빠집니다**(빌드는 계속). 오타 하나가 도메인 전체의
생성을 막지 않게 하기 위해서입니다 — 생성된 파일에 해당 검사가 없으면 조건을
확인하세요.

## @access / @owner — 누가 무엇을 할 수 있는가 (v3)
> **동작:** v3, Kotlin, TypeScript client · **안 됨:** 2.x-compatible output (output = 'v2') (경고); 2.x generator (생성 안 됨); MyBatis (mode: mybatis) 에서 행의 컬럼이 아닌 `@owner` 필드 (빌드 중단)

엔티티 meta 에 연산별 허용 수준을, 소유자를 담는 필드를 적습니다.

```yaml
PurchaseOrder:
  meta: entity @root @expose @owner(customerId)
        @access(read=owner, create=user, cancel=owner)   # ship·delete 는 적지 않음 -> admin
```

| 수준 | 누가 |
|---|---|
| `public` | 누구나 (로그인 불필요) |
| `user` | 로그인한 사용자 |
| `owner` | 그 행의 주인(`@owner` 필드 = 로그인 ID)과 관리자 |
| `admin` | 관리자 (역할 `ADMIN`, `env.yml` 의 `config: adminRole:` 로 변경) |
| `none` | 아무도 (애플리케이션 자신은 가능) |

연산 이름: `read`(조회·검색), `create`, `update`, `delete`, 그리고 명령 이름(`ship`, `cancel`...).
**적지 않은 연산은 `admin`** 입니다 (`*=user` 로 기본값 지정). `@access` 가 없으면 아무것도 검사하지 않습니다.

**역할 이름, `|` 와 `&`.** 수준 자리에 세션의 역할 - `@signin` 엔티티 역할 필드의 상수(아래 "세션에는 행의 키와 역할이" 참고) - 도
적을 수 있고, 단어를 `|`(어느 하나) 와 `&`(둘 다) 로 묶습니다. `&` 가 `|` 보다 먼저 묶이고, 괄호는 없으며,
`|`·`&` 앞뒤의 공백은 괜찮습니다:

```yaml
Ticket:
  meta: entity @root @expose @owner(memberId)
        @access(read=owner|MANAGER, create=REP|MANAGER, update=REP&owner, close=REP&owner|MANAGER)
```

| 항목 | 누가 |
|---|---|
| `read=owner\|MANAGER` | 그 행의 주인, 또는 모든 행에서 `MANAGER`: MANAGER 의 검색은 좁혀지지 않고, 나머지는 자기 행만 나옴 |
| `create=REP\|MANAGER` | `REP` 또는 `MANAGER` |
| `update=REP&owner` | 자기 행에서 `REP`. `REP` 가 아닌 주인은 거절(403). `REP&owner` 검색은 REP 자기 행만 |
| `close=REP&owner\|MANAGER` | 자기 행의 `REP`, 또는 어느 행이든 `MANAGER` (`&` 먼저) |

- 수준인 단어는 대소문자와 상관없이 그 수준입니다(`USER` 는 `user`). 그 밖의 단어는 역할 이름: 대문자로 시작하고, 세션의 역할과
  적힌 그대로 비교합니다(`CurrentUser.hasRole`). **관리자는 `none` 이 없는 모든 항(term)을 통과**합니다 - `owner` 를 통과하듯이.
- **애플리케이션에 역할 enum 이 있으면 검사합니다** - `@signin` 엔티티의 역할 필드가 enum (이 도메인이든 다른 도메인이든). 그 상수가
  아닌 역할 이름(대문자로 시작)은 빌드를 멈춥니다: `[Shop] Ticket @access(create=REP|MANGER): MANGER is neither a level (public,
  user, owner, admin, none) nor a constant of the role enum UserRole (USER, MANAGER, REP, ADMIN).` 역할 enum 이 없으면 - `@signin` 이
  없거나(Spring Security 등) 역할이 문자열 - 이름을 검사하지 않습니다.
- 이름이 `PUBLIC`, `USER`, `OWNER`, `NONE` 인 역할 상수는 적을 수 없습니다: 그 단어는 수준입니다 - 항목이 역할을 적거나 그 단어를
  상수 그대로(`read=USER`) 적으면 DSL 경고: `UserRole.USER cannot be named in @access` (펫스토어에 있음). `ADMIN` 은 어차피
  관리자입니다. `&` 에 `user`·`public` 은 아무것도 더하지 않고 `none` 은 아무도 들이지 않습니다 - DSL 경고.
- `owner` 를 적은 항목의 `findAll`·조건 삭제·조건 수정은 모든 행에서 통과하는 사람(`owner|MANAGER` 의 MANAGER)과 관리자의 것입니다.
  `@signin` 엔티티 자신의 `update` 는 여전히 본인과 관리자만 들여야 합니다(`update=owner|MANAGER` 면 MANAGER 가 관리자의
  비밀번호를 바꿀 수 있으므로 로그인이 생성되지 않음 - DSL 경고).
- 역할은 엔티티 단위 연산에만 적습니다. 필드의 `@access(admin)` 은 그대로입니다.

생성되는 동작 (CoreService):

| 상황 | 결과 |
|---|---|
| 로그인 안 함 + `user`/`owner`/`admin` | 401 `Sign in first` |
| 권한 없음 | 403 |
| `owner` 조회·수정·삭제·명령에서 남의 행 | 404 (존재 자체를 알리지 않음) |
| `owner` 검색 | 소유자 필드 **동등 조건**(`=`)을 검색에 덧붙임 - 내 것만 나옴 (필드의 `@search` 방식과 무관) |
| `create` | 소유자 필드를 로그인 ID 로 덮어씀 - 방문자가 보낸 값도 지움 (관리자는 요청 값 그대로). 소유자가 기본키이고 자동 생성이 아니면 기본키를 로그인 ID 로. 소유자 필드가 `@readonly`·`@noinput` 이면(요청이 보낼 수 없는 값) 관리자를 포함해 로그인한 사람이 소유자 - `runAsSystem` 안에서는 손대지 않음 |
| `update` | 소유자 필드와 `@access(admin)` 필드는 **행의 현재 값** 으로 (보낸 값 무시, `@dynamicupdate(false)` 에서도 지워지지 않음). `@readonly` 소유자는 관리자의 수정에서도 그대로 |
| `owner` 의 `findAll`·조건 삭제·조건 수정 | 관리자만 (한 건씩 확인할 수 없으므로) - `owner\|MANAGER` 면 MANAGER 도 |
| `owner` 수준인데 `@owner` 가 안 풀림 | 빌드 경고(DSL_WARN) + 실행 시 관리자만 (검색은 403). layered 에서 `customer: Customer @ManyToOne` 의 `@owner(customerId)` 가 그렇습니다 - 식별자를 필드로 두는 것은 ddd·hexagonal 뿐이라, 경고가 적을 줄을 알려 줍니다: `customerId: long @db(customer_customer_id)` + `customer: Customer @ManyToOne @joinBy(customerId)` |
| 로그인 안 한 호출 (요청 밖·WebFlux·gRPC·`@Async` 포함) | **방문자** - fail-closed |
| `CurrentUser.runAsSystem(() -> ...)` 안 | 애플리케이션 자신 - 모두 허용 (시작 시 데이터, 배치) |

```java
// 시작 시 관리자 계정 만들기 - 애플리케이션 자신으로 실행했다고 명시
CurrentUser.runAsSystem(() -> customers.save(admin));
```

다른 엔티티의 **행 전체**(중첩 DTO)는 보유 엔티티를 읽을 수 있는 모든 사람이 그 엔티티도 읽을 수 있을 때 실립니다: `read=user` 는 `read=user` 를, 역할이나 `owner` 는 `user` 를, `read=MANAGER` 는 `read=MANAGER` 를 담고, 어떤 수준도 `owner` 를 담지 못합니다.
그렇지 않으면 빌드가 그 필드를 빼고 경고합니다: `read=user` 인 주문이 `read=owner` 인 고객을 담으면 식별자 `customerId` 만 남습니다.
3.1 부터의 기본 동작입니다 (`config: nestedRows: readers`, 3.0 의 선택 설정). env.yml 에 `config: nestedRows: public` 을 쓰면 도메인 전체가 3.0 의 기본 동작 - 읽기 수준이 `public` 인 엔티티의 행만 실음 - 을 유지하고, 그 때문에 빠지는 행의 경고가 이 설정을 알려 줍니다 (env 가이드 6-5).
모두가 읽을 수는 없는 엔티티의 행은 읽기 응답(단건 조회, 검색, export)에만 실리고, 생성·수정·커맨드·`me()`·로그인 응답에서는 `null` 입니다 - 이들은 다른 수준을 검사하기 때문입니다. `Coverage @access(read=MANAGER, create=user)` 와 `Product @access(read=MANAGER)` 에서 일반 사용자가 coverage 를 생성하면 응답에 product 가 없습니다. 식별자는 남습니다.
중첩 DTO 는 들어오는 방향으로는 쓰이지 않습니다: 생성이나 수정 요청에 실린 행은 cascade 가 있어도 참조 행을 바꾸지 않으며, 식별자는 여전히 관계를 가리킵니다.

`@access` 문법 오류(`read=owners`, `read=owner|`, 엔티티에 `@access(admin)`)는 빌드 경고로 알려 줍니다 - 그대로 두면
애플리케이션이 시작하지 않습니다 (대문자로 시작하는 단어는 역할 이름이라 위처럼 검사함: `read=MANGER`). 규칙 엔진(`elcore3`)에서 `jpa-service-access` 가 없는 번들(2.x 호환 번들 등)로
`@access`·`@owner`·`@password` 를 쓰면 아무것도 검사·해시되지 않으므로 빌드 경고가 납니다.
**2.x 생성기(`elcore`, 어노테이션 프로세서)는 이 어노테이션들을 처리하지 않습니다** - 3.0 규칙 엔진을 쓰세요.

생성되는 서비스 테스트(`testCode: true`, Kotlin - v3 Java 는 쓰지 않음)는 접근 규칙이 있는 엔티티에 `RunAsSystemExtension` 을 붙여
애플리케이션 자신으로 실행합니다. 권한 자체를 시험하는 테스트는 이 확장 없이 사용자로 로그인해서 씁니다.
`testCode: "contract"` 는 그런 테스트를 API 로 씁니다: 각 항목이 들이는 호출자와 거부하는 호출자 (env 가이드 6.2.1).

필드에 `@access(admin)` 을 붙이면 **관리자만 쓰는 필드** 입니다. 다른 사람이 보낸 값은 생성 시 엔티티
기본값(`@default`)으로, 수정 시 행의 현재 값으로 바뀝니다. 이 필드는 DTO 에 기본값을 두지 않아, 관리자가
다른 필드만 고칠 때 기본값이 실려 와 덮어쓰지 않습니다. 소유자 필드도 수정으로 바꿀 수 없습니다.

```yaml
Customer:
  meta: entity @root @editable @expose @owner(customerId) @access(read=owner, create=public, update=owner)
  fields:
    role: UserRole @default(UserRole.USER) @access(admin)   # 가입자가 스스로 관리자가 될 수 없음
```

로그인 API 는 **엔티티 줄에 `@signin` 을 쓰면 생성됩니다** (세션 기본값, 3.0.261022-rc1 부터). `@login` 과
`@password` 가 있고 `@expose` 된 엔티티이며, **그 행의 비밀번호와 로그인은 본인과 관리자만 바꿀 수 있어야** 합니다
(`update=owner` 와 키를 가리키는 `@owner`, 또는 `update=admin`·`none` - 아래 "수정 수준"):

```yaml
Customer:
  meta: entity @root @editable @expose(20) @signin @owner(customerId) @access(read=owner, create=public, update=owner)
```

| 요청 | 답 |
|---|---|
| `POST /api/shop/customer/signin` `{"login": "...", "password": "..."}` (키는 두 필드의 이름) | 200 고객 (비밀번호 없음), 세션 시작. 틀리면 401 `Wrong login or password` |
| `POST /api/shop/customer/signout` | 204, 세션 끝 |
| `GET /api/shop/customer/me` | 200 로그인한 고객, 방문자는 401. 키가 문자열이면 키가 `me` 인 행은 `GET /{id}` 가 아니라 이 엔드포인트(로그인한 사람)가 답합니다 |

CoreService·유스케이스에 `me()` 가, TypeScript 클라이언트에 `signIn(login, password)`, `signOut()`, `me()` (방문자면
null) 가 생깁니다. 쿠키 세션이라 화면과 API 가 같은 출처(origin)일 때 동작합니다. `@signin` 이 없으면 `me()` 도 없고
`authenticate` 만 있습니다 (아래 "@password / @login").

세션에는 행의 키와 **역할**이 들어갑니다. 역할은 `@role` 을 붙인 필드, 없으면 `role` 이라는 필드의 값으로,
**`@access(admin)` 인 enum 이나 문자열 필드만** 씁니다 (enum 이면 상수 이름 - `UserRole.ADMIN` 이면 `ADMIN`,
`adminRole` 과 비교). 관리자만 쓰는 필드가 아니면 가입자가 `"role":"ADMIN"` 을 보내고 로그인해 관리자가 되므로,
빌드가 DSL 경고를 내고 역할 없이 로그인합니다. 역할 필드가 없으면 모두 일반 사용자입니다. enum 역할 필드의
상수가 `@access` 에 적을 수 있는 역할 이름입니다 (`read=owner|MANAGER`, 위 "역할 이름" 참고).

**`@signin(refresh=request)` - 세션이 행을 따라갑니다.** 이것이 없으면 세션은 로그인 때 받은 키와 역할을 세션이 만료될 때까지 그대로 가집니다.
관리자가 바꾼 역할은 새 로그인을 기다리고, 삭제된 회원의 세션도 계속 동작합니다 - 빌드는 `@deleted` 가 있는 `@signin` 엔티티에
경고합니다(`... a member deleted (@deleted) signs in no more, but a session it already has keeps working - an administrator's
role included - until it expires. Say @signin(refresh=request) to end it with its next request.`). 이것을 쓰면 엔티티에 컨트롤러 옆의 필터
`CustomerSessionRefresh` 가 더 생깁니다 (모델과 함께 다시 생성되므로, 컨트롤러를 어떻게 고쳤든 동작합니다). 로그인한 키가 든 세션의
요청마다 먼저 `me()` 로 행을 다시 읽습니다 - `@deleted` 로 남긴 행은 없는 것으로 봅니다. 행이 없으면 세션을 끝내고 요청은 방문자의 것으로
이어집니다 (로그인이 필요한 요청은 401). 역할이 바뀌었으면 이 요청부터 세션이 새 역할을 가지고, 세션 id 는 그대로입니다.
이런 요청마다 행을 한 번 읽는 비용이 듭니다. 로그인한 키가 없는 세션(방문자, 애플리케이션이 직접 만든 `CurrentUser`)은
읽지 않습니다. `@signin` 은 `refresh=request` 와 `refresh=password` 밖의 옵션을 받지 않습니다 - 다른 것은 DSL 경고입니다.

**`@signin(refresh=password)` - 비밀번호가 바뀌기 전에 열린 세션은 끝납니다.** `refresh=request` 가 하는 일을 모두, 로그인한 요청마다
같은 한 번의 행 읽기로 합니다 (`signedInRow()` - CoreService 와 use case 의 `me()` 옆에 생김). 그리고 세션은 비밀번호 해시의
스탬프도 가집니다 - 저장된 해시의 SHA-256 앞 16자리 16진수이고, 해시 자체는 아닙니다. 행의 스탬프가 세션의 것과 다르면
세션을 끝내고 요청은 방문자의 것으로 이어집니다 (쓰기는 401). 자기 비밀번호를 바꾼 세션(비밀번호를 담은 `PUT`)은 새 스탬프로
계속되고, 그 회원의 다른 세션은 끝납니다.
관리자가 회원의 비밀번호를 바꾸면 그 회원의 세션이 끝나고 관리자의 세션은 남습니다.
스탬프가 없는 세션 - 애플리케이션 코드가 로그인시킨 세션(`SessionCurrentUser.signIn`, 아래 재설정처럼)이나 이 옵션 전에 열린
세션 - 은 로그인시킨 요청의 끝에, 또는 첫 요청에 행의 스탬프를 받으므로 애플리케이션 코드는 바꿀 것이 없습니다. 비밀번호가 없던
행(다른 로그인 제공자로 가입한 회원)에 비밀번호가 생기는 것은 변경이 아니고, 비밀번호를 지우는 것은 변경입니다. 2.x 호환 출력
(`output = 'v2'`)에는 생성되는 로그인이 없으므로, 거기서는 `refresh=password` 가 빌드를 멈춥니다.

- **수정 수준.** 행을 쓰는 요청(`PUT`, `PUT /batch`, 조건 수정)은 모두 `update` 수준을 묻습니다 - `update`, 없으면 `*`,
  그것도 없으면 `admin`, `@access` 가 아예 없으면 `public`. 이것이 `admin`·`none` 이거나, `owner` 이면서 `@owner` 가 키일
  때만 로그인 API 를 만듭니다. `public`·`user` 이거나 키가 아닌 필드의 `owner` 이면 남이 관리자의 비밀번호를 바꾸고 관리자로
  로그인할 수 있으므로 만들지 않고, 이유와 고칠 문장(`@access` 가 없으면 `@owner(customerId)
  @access(read=owner, create=public, update=owner)`)을 DSL 경고로 알려 줍니다. `@access` 에 적지 않은 연산은 `admin` 이므로
  `@access` 를 처음 쓸 때는 가입(`create=public`)과 조회도 함께 적습니다. `*` 는 다른 항목과 함께 써도 됩니다
  (`@access(read=public, create=public, *=owner)` 의 수정은 `owner`). 다른 엔티티의 DTO 가 `@ref(member.login)`·
  `@ref(member.password)` 로 이 엔티티를 읽어도 그 길로는 쓰지 못합니다 (위 "@ref" - 비밀번호는 읽지도 않음).
- **키를 요청이 정하면 삭제도 본인과 관리자만.** 키가 생성되지 않으면(`@genid`·`@sequence` 가 아님) 누가 `alice` 행을 지운 뒤
  `alice` 로 다시 가입해 `alice` 가 주인이던 모든 행을 가집니다. 그래서 `delete` 수준(없으면 `*`, 그것도 없으면 `admin`)이
  `admin`·`none` 이거나 키를 가리키는 `@owner` 의 `owner` 일 때만 만들고, 아니면 `delete is user and its key handle is one
  the request chooses ...` DSL 경고를 냅니다. 키를 생성되게 해도 됩니다.
- **로그인은 유일.** 엔티티 줄에 `@signin` 이 있으면 `@login` 컬럼에 `unique = true` 가 붙습니다 - 위 조건에 걸려 로그인
  API 를 만들지 않을 때도 붙어서, `@access` 를 고쳐도 테이블은 바뀌지 않습니다 (이미 `@unique` 이거나, 키이거나,
  그 컬럼 하나만의 unique `@Index` 가 있으면 그대로). 이미 있는 로그인으로 가입하거나 로그인을 바꾸면 다른 제약 위반처럼
  409 입니다. 같은 로그인이 두 행이면 `authenticate` 가 둘 다 거절하므로, 남의 로그인으로 행을 만들어 그 사람을 못 들어오게
  하는 일을 DB 가 막습니다. 이미 운영 중인 DB 는 마이그레이션으로 unique 제약을 더합니다 (중복이 있으면 먼저 정리).
- **애플리케이션에 `@signin` 엔티티는 하나만.** 세션은 맨 키만 들고 있어, 둘이면 판매자 7 이 고객 7 로 읽힙니다. 한 번의
  생성 안에서 컨트롤러가 같은 애플리케이션에 생기는 엔티티끼리 셉니다: 단일 모듈 프로젝트는 모든 도메인이 하나의
  애플리케이션이고, 멀티 모듈(`elasticore.modules`)에서는 컨트롤러가 생기는 모듈(`control` 의 `모듈명://` 이 가리키는 모듈,
  없으면 그 blueprint 가 있는 모듈)마다 하나입니다. 둘 이상이면 그 애플리케이션 어디에도 만들지 않고 DSL 경고를 냅니다.
  두 모듈이 한 애플리케이션으로 함께 실행되는지는 생성기가 알 수 없으니, 그런 두 모듈에는 한쪽에만 `@signin` 을 씁니다.
  둘 이상의 모듈이 각자 `@signin` 엔티티를 가지면 빌드가 `@signin is counted per module: Staff and Customer each sign in
  through their own module - if these modules run as one application, only one of them may say @signin.` 을 한 번 알려 줍니다.
- **같은 애플리케이션의 다른 `@login`·`@password` 엔티티.** 그 엔티티를 손으로 `SessionCurrentUser.signIn` 하면 그 키도
  같은 세션 키라, `me()` 와 모든 소유자 검사가 `@signin` 엔티티의 같은 키 행으로 읽습니다 (직원 7 = 고객 7). 빌드가
  `Customer: the session the generated sign-in starts holds only a bare Customer key, and Staff has @login and @password
  too ...` DSL 경고로 알려 줍니다. 그 엔티티는 자기 `CurrentUser` 빈(Spring Security 등)으로 로그인하거나, 로그인은
  `@signin` 엔티티로만 합니다.
- 키가 둘 이상이거나, `@expose` 가 없거나, `@login`·`@password` 가 모자라도 만들지 않고 DSL 경고를 냅니다.
- 키가 요청이 정하는 문자열이면(`@genid`·`@sequence` 가 아님) 키가 `me` 인 행은 `GET /{id}` 로 읽을 수 없으므로(`GET /me`
  가 로그인한 사람을 답함) 빌드가 경고합니다. `beforeSave` 에서 `me` 를 거절하거나 키를 생성되게 합니다.
- 틀린 비밀번호를 몇 번까지 허용할지, 정지된 계정을 막을지 같은 로그인 규칙은 개발자 소유인 `CustomerService` 에서
  `authenticate(login, password)` 를 override 해 씁니다 - 생성된 `signin` 이 그것을 부릅니다.
- 컨트롤러는 개발자 소유라 **손댄 컨트롤러에는 들어가지 않습니다.** 빌드가 `... is yours and does not serve POST /signin,
  POST /signout, GET /me ...` 를 DSL 경고로 알려 주면, 그 파일을 지우고 빌드해(손댄 내용은 옮겨 두고) 생성된 것을 보거나
  세 메서드를 옮겨 적습니다. 이 비교는 경로 변수 이름(`/{id}` 와 `/{customerId}`), 끝의 `/`, Kotlin 의 배열 형식
  (`@GetMapping(value = ["/me"])`), `@RequestMapping(value = "/me", method = RequestMethod.GET)` 을 같은 엔드포인트로
  읽고, 상수로 쓴 경로(`@GetMapping(ME)`)처럼 읽지 못한 매핑이 있으면 그 HTTP 메서드의 엔드포인트는 묻지 않습니다.
  2.x 호환 번들(`jpa-springboot`)은 TypeScript 클라이언트가 없으므로 이 경고를 하지 않습니다.
  거꾸로 손댄 컨트롤러가 DSL 이 더는 만들지 않는 `POST /signin`·`GET /me` 를 아직 가지고 있거나(`@signin` 을
  지웠거나 위 이유로 거절됨), 관리자만 쓰는 필드가 아닌 역할을 세션에 넣으면 `... is yours and still
  serves POST /signin, GET /me ...` / `... still puts a role in the session ...` 경고가 납니다 - 그 로그인은 생성된 검사가
  믿는 세션을 계속 만들기 때문입니다. 그 메서드를 지우거나 역할 인자를 뺍니다.

손으로 세션을 다룰 때 (가입하고 바로 로그인 같은 것):

```java
SessionCurrentUser.signIn(request, customer.getCustomerId(), customer.getRole().name());
SessionCurrentUser.signOut(request);
```

Spring Security 를 쓰면 `@signin` 은 쓰지 않고 `SpringSecurityCurrentUser` 빈을 등록합니다 (`authenticate` 는 남음) —
아래 "@signin 대신 Spring Security" 를 봅니다.

### 생성된 로그인 곁에서 — 내 코드에서 로그인시키기, 메일로 비밀번호 재설정

둘 다 애플리케이션의 코드로 남습니다. 아래는 pet store 에서 실제로 돕니다 — 클래스는 그 테스트에 있고
(`elasticore-sample-petstore/src/test/java/io/elasticore/sample/guide/signin`), `PasswordResetGuideTest` 가 HTTP 로 부릅니다.

**내 코드가 확인한 사람을 로그인시키는 것** — 가입 직후, 재설정 링크로, 다른 제공자를 거친 뒤 — 은 호출 하나이고,
생성된 `signin` 에 해당하는 것이 그대로 해당합니다:

- 누구인지 내 코드가 확실해진 뒤에 `SessionCurrentUser.signIn(request, key, role)` 을 부릅니다. 요청이 가져온 세션을
  끝내고 새 세션을 시작하므로, 누군가 미리 심어 둔 세션 id (세션 고정) 는 그 뒤로 쓸모가 없습니다. 방문자 세션에
  있던 것 중 남겨야 할 것 (장바구니 같은 것) 은 호출 전에 읽어 두었다가 호출 뒤에 다시 넣습니다.
- 키는 `@signin` 엔티티의 키이고, 그 타입 그대로입니다 (`customerId` 면 `Long`): `me()` 와 모든 `@owner` 검사가
  세션의 키를 그 엔티티의 키로 읽습니다. 제공자의 계정 id 나 다른 엔티티의 키를 넣지 않습니다 (위 참고).
- 역할은 행에서 읽습니다 — 역할 필드의 값, enum 이면 상수 이름, 없으면 `null` — 요청이나 제공자에게서 받지
  않습니다.
- 다른 제공자 (OAuth) 는 ElastiCORE 밖에 둡니다: 그 프로토콜, 그리고 제공자 계정과 고객을 잇는 테이블. 그 콜백이
  이어진 고객을 찾아 로그인시키는 것은 아래 `confirm` 과 같습니다. Spring Security 의 OAuth 클라이언트를 쓰면
  `CurrentUser` 빈을 대신 등록하고 `@signin` 은 쓰지 않습니다.

**메일로 비밀번호 재설정.** 로그인으로 요청하면 메일에 토큰이 실리고, 그 토큰과 새 비밀번호로 확인합니다. 생성된
`CustomerService` 옆에 둔 직접 쓴 애플리케이션 서비스입니다:

```java
public void ask(String login) {
    if (login == null || !firstAskInAWhile(login)) return;
    Specification<Customer> byLogin = (r, q, cb) -> cb.equal(r.get("login"), login);
    for (Customer customer : query.findAll(byLogin)) {
        if (customer.getEmail() != null) {
            mail.send(customer.getEmail(), tokens.issue(customer.getCustomerId(), customer.getPassword()));
        }
    }
}

public Optional<CustomerDTO> confirm(String token, String password) {
    Optional<Customer> customer = tokens.customerOf(token)
            .flatMap(repository::findById)
            .filter(found -> tokens.matches(token, found.getPassword()));
    if (!customer.isPresent()) return Optional.empty();

    CustomerDTO change = new CustomerDTO();
    change.setCustomerId(customer.get().getCustomerId());
    change.setPassword(password);
    // The customer is not signed in yet: the application writes, as itself.
    return Optional.of(CurrentUser.callAsSystem(() -> customers.update(change)));
}
```

- 행은 생성된 포트 (`CustomerQueryPort`, `CustomerRepositoryPort`) 로 읽습니다: 토큰은 비밀번호 해시에 묶이는데,
  해시는 어떤 DTO 에도 없습니다 (`@password` 는 밖으로 복사되지 않음).
- 새 비밀번호는 use case 의 `update` 로, 애플리케이션 자신으로서 씁니다 (`CurrentUser.callAsSystem` — 고객은 아직
  로그인 전). 모든 쓰기에서처럼 거기서 해시되고, 행의 나머지는 그대로입니다.
- 1분 안에 다시 요청하면 아무것도 보내지 않습니다. 이 기록은 인스턴스 하나의 메모리에 있습니다: 인스턴스가 여럿이거나
  클라이언트 주소별로 제한하려면 공유 저장소에 두고, 그러면 기록이 끝없이 커지지도 않습니다. 메일을 요청 스레드 밖에서
  보내면 로그인이 있든 없든 응답 시간도 같아집니다.

토큰은 테이블이 필요 없습니다: 키, 30분 뒤의 만료, 그리고 둘과 해시에 대한 HMAC. 새 비밀번호는 — 이 재설정이든 다른
쓰기든 — 해시를 바꾸므로, 링크는 한 번 쓰이면 더는 통하지 않습니다:

```java
public String issue(Long customerId, String passwordHash) {
    // The entity's hash: a DTO never carries it, and a token bound to null would work forever.
    if (passwordHash == null) throw new IllegalArgumentException("no password hash to bind the token to");
    String payload = customerId + "." + clock.instant().plus(VALID).getEpochSecond();
    return payload + "." + mac(payload, passwordHash);
}

public boolean matches(String token, String passwordHash) {
    if (passwordHash == null) return false;
    int cut = token.lastIndexOf('.');
    byte[] expected = mac(token.substring(0, cut), passwordHash).getBytes(StandardCharsets.US_ASCII);
    return MessageDigest.isEqual(expected, token.substring(cut + 1).getBytes(StandardCharsets.US_ASCII));
}

private String mac(String payload, String passwordHash) {
    try {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        mac.update((payload + "\n" + passwordHash).getBytes(StandardCharsets.UTF_8));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal());
    } catch (GeneralSecurityException e) {
        throw new IllegalStateException(e);
    }
}
```

비밀 키는 저장소가 아닌 설정에서 오는 무작위 32바이트이고, 바꾸면 보낸 링크가 모두 끝납니다:

```java
@Bean
PasswordResetTokens passwordResetTokens(@Value("${shop.password-reset.secret}") String secret) {
    return new PasswordResetTokens(Base64.getDecoder().decode(secret), Clock.systemUTC());
}
```

컨트롤러는 모든 요청에 202 로 답해 누가 계정이 있는지 알려 주지 않고, 확인되면 고객을 로그인시킵니다:

```java
@PostMapping
@ResponseStatus(HttpStatus.ACCEPTED)
public void ask(@RequestBody Map<String, String> body) {
    reset.ask(body.get("login"));
}

@PostMapping("/confirm")
public CustomerDTO confirm(@RequestBody Map<String, String> body, HttpServletRequest request) {
    String password = body.get("password");
    if (password == null || password.length() < 8) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A password has at least 8 characters");
    }
    CustomerDTO customer = reset.confirm(body.get("token"), password)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "The link is invalid or has expired"));
    SessionCurrentUser.signIn(request, customer.getCustomerId(), customer.getRole() == null ? null : customer.getRole().name());
    return customer;
}
```

펫스토어처럼 `@signin(refresh=password)` 이면 재설정 전에 열린 세션은 다음 요청에서 끝나고, 확인 요청이 로그인시킨 세션은
계속됩니다 (위). 이것이 없으면 로그인된 채 남습니다. 그것과 나머지를 `PasswordResetGuideTest` 가 확인합니다: 세션 id 가 바뀌고
이전 것은 쓸모없음, 이전 비밀번호는 실패하고 새 비밀번호로 로그인됨, 같은 링크 두 번, 고객이 직접 비밀번호를 바꾼 뒤의
링크, 변조된 링크, 만료된 링크는 거절, 없는 로그인도 같은 202 에 메일 없음, 1분 안의 두 번째 요청은 아무것도
보내지 않음.

### @signin 대신 Spring Security
> **동작:** v3 Java 와 Kotlin, Spring Boot 3 과 4 (`elasticore-springboot3` / `elasticore-springboot4`) · **안 됨:** 2.x generator

애플리케이션이 이미 Spring Security 로 로그인시키고 있으면 — 자체 로그인 폼, JWT 리소스 서버, OAuth2 나
OIDC 로그인 — `@signin` 은 빼고 누가 묻는지는 Spring Security 가 말하게 합니다. 생성된 `@access` / `@owner` 검사는
그대로입니다: 검사는 `CurrentUser` 에 묻고, `io.elasticore.springboot3.security.SpringSecurityCurrentUser` 가
보안 컨텍스트에서 답합니다. 저절로 등록되지 않습니다 — 빈으로 선언하면 생성된 서비스가 세션의 것 대신 그것을
씁니다. Spring Security 는 애플리케이션이 가져옵니다 (`spring-boot-starter-security`); 라이브러리는 컴파일만 합니다.

- **방문자**는 인증이 없거나, 익명 인증이거나, 아래 매핑이 `null` 을 답하는 인증입니다. `@access` 가 로그인한
  사람을 요구하는 곳에서 방문자는 세션 때와 같이 401 을 받습니다.
- **역할**은 authority 입니다: `hasRole("ADMIN")` 은 `ROLE_ADMIN` (Spring 의 `roles("ADMIN")` 이 주는 것) 에도,
  `ADMIN` 그 자체에도 참이므로 `adminRole` 은 `ADMIN` 그대로입니다. 다른 접두사의 authority 면: `.withRolePrefix("SCOPE_")`.
- **신원**은 애플리케이션이 매핑합니다: 로그인한 사람의 `@owner` 키, 키의 타입 그대로.

**로그인 폼이나 HTTP Basic, 세션과 함께.** 사용자 이름이 `@login` 이므로 키를 찾습니다. pet store 에서 실제로 돕니다
(`elasticore-sample-petstore/src/test/java/io/elasticore/sample/guide/security`, `SpringSecurityGuideTest`):

```java
@Bean
CurrentUser currentUser(CustomerQueryPort customers) {
    return SpringSecurityCurrentUser.of(auth -> customerIdOf(customers, auth.getName()));
}

static Long customerIdOf(CustomerQueryPort customers, String login) {
    Specification<Customer> byLogin = (r, q, cb) -> cb.equal(r.get("login"), login);
    List<Customer> found = customers.findAll(byLogin);
    return found.size() == 1 ? found.get(0).getCustomerId() : null;
}
```

서비스가 아니라 생성된 query port 로 찾습니다: 서비스는 스스로 `CurrentUser` 에 묻기 때문입니다. 찾기는 검사마다
돕니다; 그게 문제가 되면 직접 만든 `UserDetails` 가 키를 들게 하고 `auth -> ((ShopUser) auth.getPrincipal()).customerId()` 로 매핑합니다.

**JWT 리소스 서버.** 토큰이 claim 에 키를 담고 있습니다:

```java
@Bean
CurrentUser currentUser() {
    return SpringSecurityCurrentUser.of(SpringSecurityCurrentUser.claim("customer_id", Long::valueOf));
}
```

`claim` 은 principal 의 `getClaim(name)` 을 읽고 — Spring 의 `Jwt` 와 `OidcUser` 에 있습니다 — 그 텍스트를 주어진
함수로 바꿉니다; 그 claim 이 없는 토큰은 방문자입니다.

**OAuth2 / OIDC 로그인.** 제공자가 토큰에 키를 넣어 주면 위와 같이 `claim`. 아니면 애플리케이션이 제공자의
subject 와 고객을 잇는 테이블을 두고 그것으로 매핑합니다:

```java
@Bean
CurrentUser currentUser(AccountLinks links) {
    return SpringSecurityCurrentUser.of(auth -> links.customerIdOf(auth.getName()));
}
```

함정:

- **신원은 `@owner` 키의 타입이어야 합니다.** 검사는 행의 owner 와 텍스트로 비교하지만, 검색은 그것으로 좁히고
  새 행의 owner 필드에 그것을 넣습니다: 키가 `Long` 인데 사용자 이름을 주면 어느 행도 소유하지 못하고, 검색이나
  생성은 실패합니다. `new SpringSecurityCurrentUser()` (이름이 곧 신원) 는 사용자 이름을 담는 문자열 키일 때만
  맞습니다.
- **`ROLE_` 접두사.** `roles("ADMIN")` 은 `ROLE_ADMIN` 을 주고 `hasRole("ADMIN")` 이 그것을 읽습니다; `authorities("ADMIN")` 도
  읽습니다. JWT 의 scope 는 `SCOPE_...` 로 옵니다: `withRolePrefix("SCOPE_")` 나 `JwtGrantedAuthoritiesConverter` 로 매핑합니다.
- **행이 없는 로그인 사용자** (고객 행이 없는 관리자) 는 방문자입니다: 그 사람도 키에 매핑합니다.

`CurrentUser.runAsSystem(...)` 은 전과 같습니다 — 그 안에서는 누가 로그인했든 모든 검사를 통과합니다. 필터 체인은
판단을 `@access` 에 맡기거나 (`anyRequest().permitAll()`, pet store 의 것처럼) 더 조일 수 있고, 둘 다 적용됩니다.
`SpringSecurityGuideTest` 가 HTTP 로 확인합니다: 고객은 자기 행만 읽고 검색하며 남의 행은 404; 주문은 로그인한
고객의 것으로 생성됨 (`Long` 키); 관리자는 모든 행을 보고 주문을 배송함; 방문자는 401 이고 틀린 비밀번호는
Spring Security 가 거절함.

### 어느 엔티티에도 속하지 않는 작업 - 직접 쓴 클래스의 `AccessPolicy`
> **동작:** v3 Java 와 Kotlin, Spring Boot 3 과 4 (`elasticore-springboot3` / `elasticore-springboot4`); JPA, MyBatis, MongoDB · **안 됨:** 2.x generator

`@access` 는 엔티티의 작업을 지킵니다. 두 버전 비교, 여러 엔티티에 걸친 리포트, "만약 이렇다면" 계산은
어느 엔티티에도 속하지 않아 `@access` 가 닿지 않습니다. 그런 작업은 직접 쓴 클래스에서 런타임의
`io.elasticore.springboot3.security.AccessPolicy` 로 지킵니다. 생성된 검사가 쓰는 바로 그 클래스이므로 역할 이름도,
관리자도, `runAsSystem` 도 같습니다.

```java
@Service
public class RateTools {

    // operation=entry, @access 와 같다. 세 번째 인자는 관리자 역할: env.yml 의
    // config: adminRole, 기본 ADMIN - 생성된 CoreService 가 넘기는 값 (AccessPolicy.parse("Order", "...", "ADMIN")).
    private static final AccessPolicy ACCESS = AccessPolicy.parse(
            "RateTools", "compare=RATING_ADMIN, performance=BRANCH_SALES|ACCOUNTING", "ADMIN");

    private final CurrentUser currentUser;

    // 애플리케이션의 CurrentUser 빈(예: Spring Security 의 것), 없으면 세션의 것 - 생성된 서비스가 고르는 방식 그대로.
    public RateTools(ObjectProvider<CurrentUser> currentUser) {
        this.currentUser = currentUser.getIfAvailable(SessionCurrentUser::new);
    }

    public RateComparison compare(long from, long to) {
        ACCESS.require(currentUser, "compare");   // 무엇을 읽기도 전에 401 또는 403
        ...
    }
}
```

- **선언**은 엔티티의 `@access(...)` 안의 텍스트입니다: 쉼표로 나눈 `operation=entry` 쌍. 항목은 수준
  (`public`, `user`, `admin`, `none`) 이나 역할 이름(대문자로 시작, `CurrentUser.hasRole` 과 쓴 그대로 비교)이고,
  `|` (둘 중 하나) 와 `&` (둘 다, 더 먼저 묶임) 로 잇습니다. 선언이 이름 붙이지 않은 작업은 관리자의 것이고, `*=user` 로 바꿉니다.
  어느 쪽도 아닌 단어(`compare=rating_admin`)면 `parse` 가 `IllegalArgumentException` 을 던져 애플리케이션이 뜨지 않습니다.
  빌드가 엔티티의 `@access` 를 확인하듯 역할 enum 과 대조하지는 않습니다: 철자가 틀린 역할은 관리자만 들여보냅니다.
- **여기서 `owner` 에는 행이 없습니다.** `require` 는 이를 로그인한 누구나로 봅니다. 행은 직접 확인하세요.
- **`require` 가 던지는 것:** 로그인하면 될 방문자에게는 `NotSignedInException` (`Sign in to compare RateTools`),
  나머지에게는 `ForbiddenException` (`compare RateTools is for RATING_ADMIN`; 이름 붙이지 않은 작업이면
  `purge RateTools is for the administrator`). 관리자는 `none` 이 아닌 모든 항목을 통과하고, `CurrentUser.runAsSystem` 안에서는 모두 통과합니다.
  `ACCESS.isAdmin(currentUser)` 는 관리자인지만 묻고, `requireAll` 은 여러 행에 대한 `owner` 규칙만 더합니다.
- **상태 코드.** 생성된 `<Domain>ApiErrors` 가 두 예외를 401 과 403 으로 답합니다 - 그 패키지와 하위 패키지의 컨트롤러에 대해
  (`@RestControllerAdvice(basePackageClasses = ...)`). 작업의 컨트롤러를 거기 두거나, 두 예외를 직접 만든 advice 에서
  답하세요. 다른 곳에서는 클라이언트에 500 으로 갑니다.
- **`CurrentUser` 가 아니라 `ObjectProvider<CurrentUser>` 를 주입하세요.** 애플리케이션이 선언하지 않으면 `CurrentUser` 빈은 없고
  (세션 로그인, `@signin` 은 선언하지 않음), `CurrentUser` 를 요구하는 생성자는 애플리케이션을 멈춥니다.
- `AccessPolicyOwnOperationTest` (`elasticore-springboot3`) 가 이 클래스를 실행합니다: 방문자, 각 역할, 다른 역할, 관리자,
  `runAsSystem`, 행이 없는 `owner`.

## @password / @login — 자격 증명 (v3)
> **동작:** v3, Kotlin, TypeScript client · **안 됨:** 2.x-compatible output (output = 'v2') (경고); 2.x generator (생성 안 됨)

```yaml
login:    string(10)! @login @unique
password: string(255)! @password      # 해시 길이를 담을 만큼 (PBKDF2 약 100자)
```

- 요청으로 받은 비밀번호는 **모든 쓰기 경로에서 해시로만** 저장 (기본 PBKDF2-SHA256, `PasswordHasher` 빈으로 교체).
- 응답·검색·DTO 복사에 나오지 않음 (`@writeonly` 와 같음), TypeScript 에서 optional.
- `@login` 과 `@password` 가 함께 있으면 CoreService·유스케이스에 `authenticate(login, password)` 생성 - 행, 또는
  로그인이 없거나 두 행 이상이거나 비밀번호가 틀리면 비어 있음. 없는 로그인도 같은 해시 비용을 치러 응답 시간으로 계정
  존재를 알 수 없음.
- 로그인은 유일해야 합니다: 같은 로그인이 두 행이면 `authenticate` 가 둘 다 거절하므로, 누가 남의 로그인으로 행을 만들면
  그 사람이 로그인하지 못합니다. `@signin` 없이 쓰는 엔티티의 로그인이 유일하지 않으면(`@unique`, 키, 그 컬럼 하나만의
  unique `@Index` 가 아님) DSL 경고를 냅니다.
- 엔티티 줄에 `@signin` 까지 쓰면 `me()`, 컨트롤러의 `signin`·`signout`·`me` (위 "@access / @owner" 의 로그인 표), 그리고
  로그인 컬럼의 unique (unique 는 로그인 API 가 거절되어도 `@signin` 만으로 붙음).

## @snapshot / @compute — 파생 값 (DDD 룰셋)
> **동작:** ddd, hexagonal · **안 됨:** layered (경고)

```yaml
OrderLine:
  fields:
    item:     Item @ManyToOne
    quantity: quantity! @min(1)
    unitCost: money(10.2) @snapshot(item.unitCost)     # 주문 당시 가격을 한 번 복사
    subTotal: money(12.2) @compute(unitCost * quantity)
PurchaseOrder:
  fields:
    totalWithoutVat: money(12.2) @compute(sum(lines.subTotal))
```

- 둘 다 요청으로 쓸 수 없는 필드입니다 (DTO 에서 읽기 전용, 매퍼가 쓰지 않음 - `@editable` 엔티티에서도).
- `@compute` 가 다른 `@compute` 를 쓰면 그 필드를 먼저 선언하세요 (거꾸로면 빌드 경고).
- `@snapshot` 은 값이 비었을 때만 채웁니다 - 이후 상품 가격이 바뀌어도 주문 줄은 그대로.
  참조한 행이 없으면 404 (`Item 99 does not exist`, 코드 `reference.OrderLine.item`).
- `@compute` 는 저장할 때마다 다시 계산합니다. 피연산자 중 하나가 null 이면 결과도 null.
- **`@formula` 와 다릅니다**: `@formula("...")` 는 DB 가 계산하는 Hibernate SQL 식입니다.

## html / @safe / @plain — 허용 목록으로 거른 마크업 (v3)
> **동작:** v3, Kotlin, MyBatis (mode: mybatis), MongoDB (mode: mongo), TypeScript 클라이언트 (`html: true`) · **미동작:** 2.x 호환 출력 (output = 'v2') (빌드 중단); 2.x 생성기 (빌드 중단)

```yaml
Post:
  meta: entity @root @expose(20)
  fields:
    content:     html! @safe(basic) @plain(contentText)   # from a rich-text editor
    contentText: text @search(like)                       # its text without tags, for the search
```

- `html` 은 `text` 와 같은 긴 문자열(같은 컬럼)이고, HTML 이라고 표시됩니다. CoreService 에 html 필드마다 메서드 한 쌍이 생겨
  `@safe` 와 `@plain` 이 말하는 일을 합니다: `cleanContent` 는 마크업을 jsoup 허용 목록으로 거르고, `plainContent` 는 - `@plain` 이
  필드를 가리킬 때만 - 태그를 뺀 텍스트를 줍니다. 엔티티가 그 반환값으로 필드와 복사본을 직접 씁니다 (ddd, hexagonal 에서는
  복사본의 setter 가 엔티티 자신의 것). `plainContent` 는 `cleanContent` 가 돌려준 것을 받습니다. 서식은 다시 바꾸지 않습니다.

  ```java
  // PostCoreService (generated)
  protected String cleanContent(Post row, String html) { return Html.clean(html, Safelist.basic()); }  // @safe(basic)
  protected String plainContent(Post row, String html) { return Html.plain(html); }                   // @plain(contentText)
  ```
- 요청(또는 command)이 행을 바꾼 뒤, `beforeSave` 보다 먼저, 그리고 필드가 바뀐 경우에만 불립니다: 생성에서는 null 이 아니면;
  수정, 일괄 수정, 조건 수정에서는 요청이 그 필드를 바꿨을 때 (서비스가 읽은 값을 기억해 둡니다); 라이프사이클 command 뒤에는
  command 가 바꿨을 때 - 관리자가 숨기기만 한 글은 다시 거르지 않습니다. 둘 다 null 로는 불리지 않고, null 이 된 필드는
  `@plain` 복사본도 null 로 둡니다. `@plain` 을 선언하기 전에 저장된 행은 다음 쓰기에서 복사본을 얻습니다: html 필드에 값이 있고
  복사본이 null 이면 쌍이 불립니다. 빈 복사본은 결과(이미지만 있는 본문)이므로 그대로 둡니다 - 다만 Oracle 은 빈 문자열을
  NULL 로 저장하므로, 거기서는 그런 행이 다음 쓰기에서 다시 걸러집니다. 필드가 html 이 되기 전에, 또는 더 느슨한
  규칙으로 저장된 값은 바뀔 때까지 다시 걸러지지 않습니다:
  그런 행에는 쌍이나 `cleanHtml()` 을 한 번 돌립니다.
- **자기 규칙은 이 쌍을 오버라이드합니다** - 내 서비스(`PostService extends PostCoreService`, 한 번만 생성되고 내 것)에서. 행에는
  요청의 값이 이미 들어 있습니다 (생성에서는 데이터베이스가 정하는 키가 아직 없을 수 있음). 거기서 던진 거절 -
  내 코드를 단 `BadRequestException`, `beforeSave` 에서처럼 - 은 똑같이 답합니다: 400 과 그 코드와 번역, 그리고
  그 행은 쓰지 않습니다. MongoDB 에서 일괄 수정과 조건 수정은 트랜잭션 없이 문서를 하나씩 쓰므로, 거절된 문서 앞의
  문서들은 쓰인 채로 남습니다. 이 사이트의 이미지만 남기기(다른 호스트의 이미지는 누가 글을 읽는지 그 호스트에
  알립니다), 빈 글 거절, 문단마다 한 줄:

  ```java
  @Override
  protected String cleanContent(Post row, String html) {
      Document doc = Jsoup.parseBodyFragment(Html.clean(html, Safelist.relaxed()));
      for (Element img : doc.select("img")) {
          if (!img.attr("src").startsWith("/api/files/")) img.remove();     // only files uploaded here
      }
      if (doc.body().text().isBlank() && doc.select("img").isEmpty())
          throw new BadRequestException("post.content.required", "A post needs a body");
      doc.outputSettings().prettyPrint(false);
      return doc.body().html();
  }

  @Override
  protected String plainContent(Post row, String html) {
      return Html.plainLines(html);                                          // a line per paragraph
  }
  ```
  Kotlin 에서는 `protected open fun cleanContent(row: Post, html: String?): String?` 이고, 같은 방법으로 오버라이드합니다.
- `Html.plainLines(html)` (런타임) 은 `p`, `h1`-`h6`, `li`, `blockquote`, `pre`, `div`, `tr`, `br`, `hr` 뒤에서 줄을 바꾸고, 목록
  항목 앞에 표시를 붙이지 않으며, 줄 끝의 공백을 지우고, 빈 줄은 하나까지만 두고, 양 끝을 다듬습니다; 겹친 블록은 한 줄만
  끝냅니다: `<blockquote><p>a</p></blockquote><ul><li><p>b</p></li></ul>` 은 `a\nb`. `Html.plain` 은 모두 한 줄로 잇습니다.
- MongoDB 에서 자기 컬렉션이 없는 엔티티(서비스도 `@repository` 도 없는 것 - 주문의 줄)는 그것을 가진 문서 안에 저장되고,
  요청이 그 문서와 함께 씁니다: 가진 쪽의 서비스에 그 멤버의 쌍도 생기고(`cleanNote(OrderLine row, String html)`), 가진 쪽의
  쓰기마다 바뀌었든 아니든 그 멤버를 거릅니다 - 컬렉션의 멤버, 하나뿐인 멤버, 그리고 그들이 가진 멤버까지 - 가진 쪽 자신의
  필드 다음, `beforeSave` 보다 먼저.
  서로를 가지는 멤버(줄의 부품이 다시 줄을 가짐)는 깊이 끝없이 담기는데 생성된 정리는 정해진 깊이까지만 닿으므로, 그 안의
  html 필드는 빌드를 멈춥니다(3.0.261124 부터): `[Shop] HtLine.note: MongoDB keeps HtLine inside the HtOrder document to any
  depth (HtLine -> HtPart -> HtLine), and the service cleans an html field only to a fixed depth - break the cycle, or declare the field text`.
- 기본값 `@safe(basic)` 은 글 서식(문단, 강조, 목록, 인용, 코드)과 링크(http, https, ftp, mailto)를 `rel="nofollow"` 와 함께 남기고,
  이미지는 남기지 않습니다. `@safe(relaxed)` 는 제목, 표, 이미지(http, https)도 남기고 `rel` 은 붙이지 않습니다. 스크립트와 그 내용,
  `on...` 핸들러, `javascript:` 링크, 그 밖의 태그·속성은 모두 지웁니다: jsoup 의 `Safelist.basic()` / `relaxed()`.
- 상대 링크는 쓴 그대로 남습니다: `@safe(relaxed)` 에서 `<img src="/api/files/3">` 은 `src` 를 그대로 두고, `<a href="/posts/7">`,
  `#top`, `?page=2` 는 둘 다에서 남습니다. 프로토콜 상대 링크(`//host/x.png`)도 남는데, 페이지의 프로토콜을 따르므로
  `https://host/x.png` 로도 갈 수 있던 호스트입니다. 이 사이트로 가는 링크에는 `rel` 이 붙지 않고, 다른 호스트로 가는 링크에
  `rel="nofollow"` 가 붙습니다. 여기서는 경로처럼 보여도 브라우저가 다른 호스트로 읽는 링크(`/\host`, `https:host`)는 지웁니다.
- `@safe(relaxed)` 는 어느 http, https 호스트의 이미지든 남기고, 이미지를 불러오면 그 호스트가 누가 페이지를 읽는지 알게 됩니다.
  작성자가 넣어도 되는 이미지(예: 자신이 올린 파일)는 애플리케이션이 자기 `cleanContent` (위) 에서 확인합니다.
- `@plain(field)` 은 같은 엔티티의 긴 문자열 필드(`text`, `longtext`, `clob`)를 가리킵니다. 태그를 뺀 텍스트 - 엔티티를 풀고
  공백을 줄인 것 - 가 html 필드를 거를 때마다 거기에 쓰이고, 요청은 쓰지 못합니다 (DTO 와 TypeScript 에서 읽기 전용). 그 필드에
  `@search` 를 붙이면 검색은 마크업도, 지워진 스크립트의 내용도 아닌 글의 낱말을 읽습니다.
- 애플리케이션이 jsoup 을 추가합니다: `implementation 'org.jsoup:jsoup:1.23.2'`. ElastiCORE 런타임은 jsoup 으로 컴파일만 하고,
  생성된 줄이 `org.jsoup.safety.Safelist` 를 이름으로 쓰므로 jsoup 이 없으면 빌드가 그 줄에서 멈춥니다.
- TypeScript 에서는 필드 메타데이터에 `html: true` 가 붙어, 화면이 그 값을 HTML 로 보여도 된다는 것을 압니다.
- 빌드가 멈추는 경우: `@safe` 에 다른 값; `@plain` 이 없는 필드, 긴 문자열이 아닌 필드, html 필드 자신을 가리킴;
  html 이 아닌 필드의 `@safe`·`@plain`; 애그리거트의 멤버나 값 객체(`@embeddable`)의 html 필드 -
  그것은 루트의 서비스가 저장하고 거르지 않습니다; 2.x 호환 출력; 그리고 요청이 보낸 것을 그대로 저장할
  2.x 생성기(`elcore`).
- 서비스가 행을 거른 뒤에 넣은 값(`beforeSave` 안이나 리포지터리를 통해)은 걸러지지 않습니다: 값을 넣은 뒤에 엔티티에 쌍을
  넘깁니다, `entity.cleanContent(html -> cleanContent(entity, html), html -> plainContent(entity, html))`.
  `entity.cleanHtml()` 은 그것을 부르는 코드를 위해 남아 있습니다: 모든 html 필드에 생성된 기본값(`@safe`, `@plain`)을 적용하고,
  내 오버라이드는 쓰지 않습니다 - 생성된 서비스는 더 이상 부르지 않습니다.

## @encrypt — 암호화해 저장하고 같음으로 찾는 컬럼 (v3)
> **동작:** v3 (JPA: layered, ddd, hexagonal), Kotlin, MyBatis (mode: mybatis) · **미동작:** MongoDB (mode: mongo) (빌드 중단); 2.x 호환 출력 (output = 'v2') (빌드 중단); 2.x 생성기 (빌드 중단)

```yaml
Customer:
  meta: entity @root @expose(20)
  fields:
    phone: string(20) @encrypt(digits) @s(eq)   # v1:... in the column, 010-1234-5678 in the API; found with or without dashes
    ssn:   string(20) @encrypt @s(eq)           # found by the same text only
    email: string(100) @encrypt                 # encrypted, not searched
```

- 값은 행을 쓸 때 암호화되고 읽을 때 복호화됩니다: AES-256-GCM, 쓸 때마다 무작위 12바이트 IV 를 쓰므로 같은 값도
  매번 다르게 저장됩니다. 컬럼에는 `v1:` 과 IV·암호문·태그의 base64 가 들어가고 (버전은 연관 데이터로 묶임), DTO·API·코드 속
  엔티티에는 원래 값이 있습니다. JPA: 엔티티 필드에
  `@Convert(converter = EncryptConverter.class)` 가 붙고; MyBatis: 매퍼가 `EncryptTypeHandler` 로 컬럼을 바인딩하고 읽습니다 (둘 다
  `io.elasticore.springboot3.crypto`). 컨버터는 테이블도 컬럼도 모르므로, 다른 행이나 컬럼에 복사한 암호문도
  그곳에서 복호화됩니다: 테이블에 쓸 수 있는 사람은 값을 행 사이로 옮길 수 있습니다.
- 컬럼 길이는 선언한 길이의 암호문이 될 수 있는 만큼입니다: `ceil((n * 4 + 28) / 3) * 4 + 3` - `string(20)` 은 147,
  `string(100)` 은 575, 길이가 없으면(255) 1403 - 엔티티에도 DDL / Flyway 출력에도. DTO 는 여전히 선언한 길이로
  검사합니다. `text` 필드는 긴 문자열 컬럼 그대로입니다. 키 버전은 v1 ~ v9 입니다: 접두어는 한 자리에 맞춰져 있습니다.
- `@search(eq)`, `@s(eq)` 또는 값 없는 `@search` (대소문자 무관) 는 필드 옆에 블라인드 인덱스를 더합니다: `phoneBidx`, 컬럼
  `phone_bidx` (필드 컬럼 이름 + `_bidx`), 22자, 인덱스 있음 - 일반 `@abstract` 부모를 확장한 엔티티의 테이블에도.
  별도 키의 HMAC-SHA256 을 앞뒤 공백만 뺀 값에 계산해 16바이트로 잘라 base64url 로 씁니다: 다른 두 값은
  다른 두 인덱스입니다. `@encrypt(digits)` 는 숫자와 대시·공백·점만으로 된 값의 구분자도 빼므로, `010-1234-5678` 과
  `01012345678` 이 서로를 찾고 - `123-45-678` 과 `12-345-678` 도 그렇습니다: 구분자가 의미 없는 곳에만 씁니다.
  엔티티의 `indexEncrypted()` 가 행을 쓰기 바로 전에 씁니다: JPA 는 런타임의 `BlindIndexListener`
  (`@PrePersist`, `@PreUpdate`) 가 `beforeSave`, 파생 값, 그 필드를 바꾼 어떤 코드 뒤에; MyBatis 위의 DDD 규칙은
  루트의 `Lifecycle` (`beforeInsert`, `beforeUpdate`); layered MyBatis 서비스는 `beforeSave` 뒤, insert 전과
  `write()` 안에서. 검색은 암호화된 컬럼이 아니라 `phoneBidx` 를 `Bidx.of(value)` (`Bidx.ofDigits`) 와 비교합니다. 어떤 DTO 에도
  인덱스는 없고, Ossie 모델은 암호화 컬럼과 그 인덱스를 둘 다 뺍니다 (비밀번호를 빼듯이).
- 키는 Spring 프로퍼티이고 저장소에 두지 않습니다 (환경 변수나 vault): `elasticore.crypto.key` (32바이트의 base64:
  `openssl rand -base64 32`), `elasticore.crypto.index-key` (또 다른 32바이트, 같으면 안 됨). 암호화 필드가 있는 애플리케이션은
  둘 다 없으면 시작하지 않고, 메시지가 빠진 것의 이름을 말합니다; 32바이트 base64 가 아닌 키, 또는 키와 같은
  인덱스 키는 어떤 시작도 멈춥니다. 키 교체: env 가이드. 샘플은 테스트에서 키를 만들고 따로 실행할
  애플리케이션이 없습니다; 애플리케이션은 시작하는 모든 프로파일에 키를 둡니다.
- **지원하지 않음** (빌드 중단): 같음 외의 검색 - `like`, 앞부분·뒷부분, `>`, `between`, `in`, `!=`, 대소문자 무시
  조건, `words:` - 매번 글자가 다른 컬럼에서는 일부, 범위, 대소문자를 찾을 수 없기 때문; 관계를 거쳐
  암호화 필드에 닿는 검색 (`@ref(customer.phone)`, `words: customer.phone`); 단일 문자열이 아닌 필드,
  키, `@unique` 와 함께, `@formula` 와 함께, 값 객체(`@embeddable`)의 `@encrypt`, 또는 `digits` 외의 값;
  애그리거트 멤버의 검색되는 암호화 필드; Kotlin 에서 클래스와 그 부모 양쪽에 둔 검색되는 암호화 필드
  (`... searched encrypted fields both here and in Person - in Kotlin keep them in one class of the hierarchy`); 암호화 필드를 같음 외로 찾거나
  엔티티의 `@search(eq)` 없이 찾는 선언한 검색 DTO; MongoDB; 값을 보낸 그대로 저장할 2.x 호환 출력과
  2.x 생성기. 암호화 컬럼으로 정렬하면 암호문 순서로 정렬됩니다.
- **이미 있는 행** 은 평문을 담고 있고, 평문은 읽히지 않습니다 (`a stored value without a key version`). 새 코드가 요청을 받기
  전에 한 번 암호화합니다: (1) 컬럼을 넓히고 (`alter table customer alter column phone varchar(147)`) 인덱스와 함께
  `phone_bidx varchar(22)` 를 더합니다 - DDL / Flyway 출력에 둘 다 있습니다; (2) 애플리케이션의 키로, 각 행의 평문을
  일반 JDBC 로 읽어 `FieldCrypto.current().encrypt(v)` 와 `Bidx.of(v)` (`Bidx.ofDigits(v)`) 를 다시 쓰는 일회성
  작업을 돌립니다 (`update customer set phone = ?, phone_bidx = ? where customer_id = ?`); (3) 애플리케이션을 시작합니다.
  애플리케이션 밖의 SQL 로 나중에 쓰는 행도 같은 두 값이 필요합니다; 서비스 없이 layered MyBatis 리포지터리로 쓰는 행도.
- 생성기 없이 쓸 때는 env.yml 에 컨버터를 이름으로 둡니다 (env 가이드, `@entity:`): 암호화만 하고 인덱스는 쓰지 않습니다.
- HTTP 로, DB 는 JDBC 로 읽어 검증: `elasticore-template-ddd` `BoardEncryptTest` (command 가 인덱스를 다시 씀),
  `elasticore-template-mybatis` `ShopApi.anEncryptedColumnHoldsCiphertextAndIsFoundByItsIndex`; Kotlin 은 `elasticore-template-kt`
  `CommentEncryptTest` (부분 수정, PUT /batch, 조건 수정); Hibernate 아래의 리스너는 런타임의
  `EncryptConverterHibernateTest`.

## @deleted — 삭제해도 행을 남김 (v3)
> **동작:** v3 (JPA, MyBatis), Kotlin · **안 됨:** 2.x-compatible output (output = 'v2') - 삭제가 행을 지움 (경고); 2.x generator (생성 안 됨); mapping: xml + Spring Boot 3 (빌드 중단)

삭제가 행을 지우는 대신 **지운 시각**을 쓰고, API 의 어떤 조회도 그 행을 다시 찾지 않습니다. Since: 3.0 (3.0.261106-rc11)

```yaml
Product:
  meta: entity @root @editable @expose(20)
  fields:
    productId:      long @id @sequence
    name:           string(30)!
    discontinuedAt: timestamp @deleted     # 판매 중단: 상품 단위와 주문이 아직 가리키므로 남김
```

생성 결과 (펫스토어, JPA):

```java
@SQLDelete(sql = "UPDATE ps_product SET discontinued_at = CURRENT_TIMESTAMP WHERE product_id = ? AND discontinued_at IS NULL")
public class Product implements java.io.Serializable {
    @Column(name = "discontinued_at", insertable = false, updatable = false)
    private Instant discontinuedAt;
```

```java
public interface ProductRepository extends JpaRepository<Product, Long>, JpaSpecificationExecutor<Product> {
    @Override
    @Query("SELECT e FROM Product e WHERE e.productId = :id AND e.discontinuedAt IS NULL")
    java.util.Optional<Product> findById(@Param("id") Long id);
    // existsById, findAll(), findAll(Sort), findAll(Pageable), count() 도 같은 방식
```

검색의 `toSpec` 은 `sp = sp.and((r,q,c) -> c.isNull(r.get("discontinuedAt")))` 로 끝납니다. `mode: mybatis` 에서는 매퍼가
같은 일을 문장으로 합니다: `deleteById` 가 `UPDATE ... SET discontinued_at = CURRENT_TIMESTAMP WHERE ... AND discontinued_at IS NULL`
이고, `findById`, `countById`, `findAll`, 검색에 `AND t.discontinued_at IS NULL` 이 붙습니다.

| 무엇 | `@deleted` 이면 |
|---|---|
| `DELETE /{id}`, `POST /delete`, 조건 삭제 | 행은 남고 시각이 기록됨 (DB 의 `CURRENT_TIMESTAMP`). 다시 지워도 바뀌지 않음 |
| `GET /{id}`, 검색, 건수 | 찾지 못함 (404, 페이지에 없음) |
| 그 행을 가리키는 행 (`Item.product`) | 여전히 읽음 - 상품 단위는 상품 이름을 계속 보여 줌. 참조 검사(`reference.Item.product`)도 찾으므로 가리키는 행을 다시 저장할 수 있음 |
| 그런 행의 컬렉션 (`Ticket.entries`) | 살아 있는 것만: 티켓에서 뺀 항목은 남지만 다시 나타나지 않음 |
| 삭제 가드 (`states: delete:`), `@PreRemove`, 불변식 | 예전처럼 실행: 삭제는 여전히 JPA 의 remove (Hibernate `@SQLDelete`), 또는 MyBatis 어댑터의 `beforeDelete`; layered 에서는(3.1 부터) 삭제 전에 CoreService 의 `checkDeletable` 이 실행 |
| 로그인 (`@login`, `authenticate`) | 지운 행은 더 이상 로그인하지 못함 |
| 필드 | 읽기 전용: 요청(생성·수정의 `"discontinuedAt": "..."`)으로 쓸 수 없고, TypeScript 필드 메타데이터는 `readOnly: true`, 검색 DTO 에는 없음 |

- **타입**: `timestamp` 또는 `datetime`. 엔티티마다 한 필드. `@abstract` 부모(`@extend`)에서 물려받아도 됩니다.
- **멤버도 남겨야 합니다**: 삭제가 다른 행을 함께 아예 지우게 되면 - 애그리거트의 멤버, `@cascade` 나 `orphanRemoval` 인 관계 -
  그 엔티티도 `@deleted` 여야 합니다. 아니면 빌드가 멈춥니다:
  `Order @deleted keeps its rows, but a delete would remove lines (OrderLine) outright with it - mark that entity @deleted too.`
  그러면 티켓을 지울 때 티켓과 그 항목이 함께 남습니다 (Kotlin 샘플 `ticket.yml`).
- JPA (Java, Kotlin, Spring Boot 3 과 4. 생성하는 `@SQLRestriction` 이 Hibernate 6.3 의 것이라 Spring Boot 3.2 이상 - 빌드가 버전을 확인하지는 않음) 와 MyBatis (layered, DDD, hexagonal). 펫스토어
  (Hibernate 7), `elasticore-template-mybatis`, `elasticore-template-ddd-mybatis` (H2, Oracle, PostgreSQL, SQL Server),
  `elasticore-template-kt` 에서 HTTP 와 테이블로 확인했습니다.

**아직 지원하지 않는 것** (반쯤 되는 대신 알립니다):
- Spring Boot 3 의 JPA 에서 `mapping: xml` - 빌드가 멈춥니다: Hibernate 6 은 orm.xml 의 `<sql-delete>` 를 읽기만 하고 적용하지 않습니다. Spring Boot 4
  (Hibernate 7) 에서는 됩니다: orm.xml 을 Hibernate 스키마(`mapping-7.0`)로 쓰고 `<sql-delete>`, `<sql-restriction>` 을 넣습니다.
- 지운 행 되살리기(복구)는 생성되지 않습니다. `UPDATE <테이블> SET <컬럼> = NULL WHERE <키> = ?` 를 선언 쿼리
  (`repository.yml`)로 두면 됩니다.
- 직접 선언한 쿼리(`repository.yml` 의 `@query` 나 파생 finder, dbms 포트, 네이티브 SQL)는 바뀌지 않습니다: 거기에 `<컬럼> IS NULL` 을 넣으세요.
- unique 컬럼은 지운 행의 값을 그대로 가지므로 새 행이 그 값을 쓸 수 없습니다.
- 복합 키, `@rollup` 엔티티, 단일 테이블 상속(`@discriminator`), `@abstract(entity)` 의 하위 클래스에만 둔 `@deleted`, 테이블을 가진 부모(`@abstract(entity)` 루트 말고)에서 물려받은 `@deleted` 는
  빌드가 멈춥니다. JPA 에서 요청이 키를 주는 엔티티는 버전(`@jpa:Version`)이 있어야 합니다 - 없으면 빌드가 멈춥니다.
- layered MyBatis 서비스는 수정할 때 컬렉션을 갈아 끼웁니다: 이때 `@deleted` 멤버의 예전 살아 있는 행은 아예 지워집니다.

| 쓰임 | YAML |
|---|---|
| 주문이 아직 가리키는 판매 중단 상품 | `discontinuedAt: timestamp @deleted` |
| 기록을 위해 남기는 탈퇴 회원 | `withdrawnAt: datetime @deleted` |
| 상품이 아직 가리키는 폐지된 분류 | `retiredAt: datetime @deleted` |

### @abstract(entity) 계층의 @deleted
> **동작:** v3 (JPA), Kotlin; `@jpa:Inheritance` 가 `JOINED` 또는 `TABLE_PER_CLASS` · **안 됨:** MyBatis (mode: mybatis) (`@abstract(entity)` 가 거기서 빌드를 멈춤); 하위 클래스에만 둔 `@deleted` (빌드 중단)

필드는 루트에, 또는 루트가 확장하는 `@abstract` 틀에 둡니다. 모든 하위 클래스가 물려받고, 계층 전체를 읽는 루트의
리포지토리가 지운 행을 빼고 읽습니다:

```yaml
Party:
  meta: entity @abstract(entity) @expose(20) @jpa:Inheritance(strategy = InheritanceType.JOINED)
  fields:
    partyId: long @id @sequence
    name:    string(50)!
    version: long @jpa:Version
    leftAt:  timestamp @deleted
Person:
  meta: entity @extend(Party)
  fields:
    birthYear: int
```

Hibernate 는 클래스가 매핑된 테이블마다, 그 클래스의 `@SQLDelete` 로 행을 지웁니다. 그래서 문장은 테이블이 있는
곳에 생성됩니다 (펫스토어 `refdata`, 생성된 코드):

```java
// JOINED: 컬럼은 루트 테이블에 있습니다. 루트의 문장이 시각을 쓰고, 하위 클래스의 문장은 자기 행을 그대로 둡니다.
@SQLDelete(sql = "UPDATE ref_party SET left_at = CURRENT_TIMESTAMP WHERE party_id = ? AND version = ? AND left_at IS NULL")
public abstract class Party implements java.io.Serializable {
@SQLDelete(sql = "UPDATE ref_party SET left_at = left_at WHERE party_id = ?")
public class Person extends PersonBase {

// TABLE_PER_CLASS: 루트에는 테이블이 없고, 하위 클래스마다 자기 테이블에 컬럼이 있어 그 문장이 거기에 씁니다.
@SQLDelete(sql = "UPDATE ref_color_tag SET retired_at = CURRENT_TIMESTAMP WHERE tag_id = ? AND retired_at IS NULL")
public class ColorTag extends ColorTagBase {
```

- `DELETE /api/refdata/party/{id}` 는 사람의 두 행을 모두 남깁니다 (`ref_party` 에는 시각, `ref_person` 은 그대로). `GET`,
  검색, `PartyRepository` 의 `findAll` 과 `count` 는 더 이상 그 행을 찾지 않습니다.
- 루트 타입의 컬렉션(`tags: List<Tag> @OneToMany(mappedBy="note")`)에는 `@SQLRestriction("retired_at IS NULL")` 이 붙고,
  함께 아예 지워지는지 보는 검사도 그 행을 남는 것으로 봅니다. JOINED 에서는 루트 타입(`List<Party>`)으로 담으세요:
  Hibernate 는 원소 자신의 테이블에서 조건을 보는데, 하위 클래스 테이블에는 그 컬럼이 없습니다.
  `List<Person>` 은 빌드를 멈추고 그렇게 알립니다.
- hexagonal 과 DDD 는 하위 클래스를 생성되는 base 와 여러분의 클래스로 나눕니다. 생성기가 `@SQLDelete` 줄을 여러분의 클래스에
  병합하지 못하면(`.elasticore/generated-base.zip` 에 기준본이 없거나 ElastiCORE 헤더가 없을 때) 빌드가 멈추고 넣을 줄을 알려 줍니다:
  그 줄이 없으면 삭제가 행을 지웁니다.
- 다른 엔티티에서와 같습니다: 요청이 키를 주면 버전(`@jpa:Version`)이 있어야 하고, 복합 키와
  Spring Boot 3 의 `mapping: xml` 은 빌드를 멈춥니다.
- 하위 클래스에만 둔 `@deleted` 는 빌드를 멈춥니다: `Status @deleted on a subclass of the @abstract(entity) Code is not supported - a read through Code would find kept and removed rows alike; declare it on Code.`
- JOINED 하위 클래스의 문장은 데이터베이스가 바꾼 행이 아니라 맞은 행의 수를 알려 준다고 봅니다(Hibernate 가 모든 update 를
  검사할 때와 같음). `useAffectedRows=true` 인 MySQL, MariaDB 는 바뀐 행만 셉니다.
- 펫스토어(Hibernate 7: 버전이 있는 JOINED, 루트 위 틀에서 물려받은 TABLE_PER_CLASS, 컬렉션)를 H2, Oracle, PostgreSQL,
  SQL Server 에서, `elasticore-template-kt` (Kotlin, Hibernate 6) 에서 확인했습니다.

## @event — 도메인 이벤트 (DDD 룰셋)
> **동작:** ddd, hexagonal · **안 됨:** layered (생성 안 됨)

애그리거트 루트에 **무슨 일이 일어날 수 있는지**를 선언합니다. `ddd-event` 규칙이
있는 프로젝트(`ddd-springboot` / `hexagonal-springboot` 번들에 포함)에서 동작합니다.

```yaml
  Order:
    meta: entity @root @expose(30) @event(Placed, Cancelled)
```

### 생성물

| 생성되는 것 | 내용 |
|---|---|
| `OrderPlacedEvent`, `OrderCancelledEvent` | 루트의 식별자 + 선언한 내용 + `occurredOn`(발생 시각)을 담은 불변 값 (Java: equals/hashCode/toString, Kotlin: data class) |
| `order.raisePlaced()`, `order.raiseCancelled()` | 루트에 생기는 발생 메서드 |
| `@DomainEvents` / `@AfterDomainEventPublication` | Spring Data 가 저장 시점에 읽어가는 접근자 |

```java
// 개발자가 소유한 확장 서비스에서
order.raiseCancelled();
orderRepository.save(order);   // 여기서 발행됩니다
```

- **저장될 때** 발행됩니다. 저장이 실패하면 발행되지 않습니다.
- 발행 후 지워지므로 다음 저장에서 **다시 발행되지 않습니다.**
- 이벤트는 애그리거트가 아니라 **식별자**를 담습니다. 객체를 넘기면 이미 끝난
  트랜잭션을 통해 다른 애그리거트를 쓸 수 있게 되기 때문입니다.
- 이벤트 객체는 발행 시점에 만들어집니다. 새로 삽입되는 행은 발생 시점에 아직
  식별자가 없기 때문입니다.

### 이벤트 내용 (payload)

이벤트 이름 뒤 괄호에 **루트의 필드**를 적으면 이벤트가 그 값을 싣습니다.

```yaml
  SalesOrder:
    meta: entity @root @event(Confirmed(totalAmount), Shipped(orderNo, shipWarehouse, totalAmount), Cancelled)
```

- 값은 `raiseShipped()` 를 **호출한 시점**의 값입니다(저장 시점이 아님). 식별자만 발행 시점에 채워집니다.
- 받는 쪽(리스너, Outbox 소비자)이 수주를 다시 조회하지 않아도 됩니다.
- 실을 수 있는 것: 컬럼, enum, 값 객체. 다른 애그리거트 참조와 컬렉션은 DSL 경고 후 제외됩니다
  (다른 애그리거트는 식별자 컬럼으로 실으세요).

### 밖으로 내보내기 - Outbox

`env.yml` 에 `outbox: true` 를 두면 이벤트가 같은 트랜잭션에서 Outbox 테이블에 기록되고,
생성된 Relay 가 커밋 후 애플리케이션의 `OutboxPublisher`(Kafka 등)로 보냅니다.
자세한 것은 `elasticore-rule-guide.md` 의 `ddd-outbox`.

### 언제 발생하는지는 생성하지 않습니다

주문이 취소될 수 있다는 것은 모델에 있지만 **무엇이 취소인지**는 모델에 없습니다.
추측해서 넣은 발생 호출은 단순히 수정된 행에서도 울립니다. 그래서 루트는
`raiseCancelled()` 를 제공하고, 호출 위치는 도메인이 정합니다.

### 제약

| 항목 | 내용 |
|---|---|
| 대상 | 애그리거트 **루트**만. 멤버의 선언은 무시됩니다 |
| 언어 | Java, Kotlin |
| 위치 | `namespace.event` 로 지정. 없으면 엔티티와 같은 패키지 |
