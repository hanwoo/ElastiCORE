# ElastiCORE Annotation Guide

> **Version notation**: An annotation marked `Since: x.x` is available only from that version on. An annotation without a mark is available from ElastiCORE 1.0.
A section marked **Works in:** works only there; **Not in:** says what happens elsewhere - the build stops, a warning, or nothing is generated.

A word after `@` on a field or `meta:` line that ElastiCORE does not read is a DSL warning in the 3.0 code (`elcore3`; `elcoreValidate -Pstrict` fails on it) that names the field and the annotation most likely meant (`[petstore] Category.description: @requird is not an annotation ElastiCORE reads - did you mean @required?`) - except a name with `:` or `.` (`@jpa:Version`, `@dto:...Mask(...)`), a name env.yml `annotations:` declares, and every word of a project that adds rule sets of its own (its own markers). An annotation whose `(` is not closed is a DSL warning too - its arguments are not read (`[shop] Product.name: @length( is not closed - its arguments are not read`); a bracket inside a quoted value (`@pattern("^(A|B)$")`) is not.

## 1. Entity Meta Annotations

Annotations used in the entity declaration (`meta:`). They can be combined.

### @expose
Generates DTO, Repository, Service, Controller and SearchDTO automatically. By default, string fields use auto search (like if the value contains `%`, otherwise exact match) and datetime fields use between search.
```yaml
Product:
  meta: entity @expose(pageSize=30)  # generates full CRUD including the Controller; a search page holds 30 (20 if left out)
```
`@expose(30)` (2.x) is the same page size. With other values, name each: `@expose(pageSize=30, methods="...")`.

#### @expose(maxPageSize=N) - the largest page a search answers
> **Since: 3.0** (the 3.0 release after 3.0.261203. 3.0 rule engine and the runtime library's `PageableObject`)
> **Works in:** v3 (JPA, MyBatis, MongoDB), Kotlin, layered/ddd/hexagonal · **Not in:** 2.x-compatible output (output = 'v2'), 2.x generator (no upper bound)

A search answers a `pageSize` of at most **1000**; a larger one is a 400 with `pageSize must be at most 1000, not 5000`,
as a `pageSize` below 1 is. Without it, `POST /search {"pageSize":100000000}` read the whole table in one request - and a
public search needs no account. `maxPageSize` sets another maximum for one entity:
```yaml
AuditLog:
  meta: entity @expose(pageSize=50, maxPageSize=200)   # pages of 50 by default, 200 at most
```
- The maximum is never below the search's own default page size: `@expose(2000)` answers up to 2000, so a search that
  names no `pageSize` still answers.
- The search DTO says it in `maxPageSize()` (an override of `PageableObject`'s, written only when it is not 1000);
  `getPageable()` checks it, so every search - JPA, MyBatis, MongoDB, the ports that page with a search DTO - is bounded.
- `POST /export` (`methods="...,export"`) reads the rows in pages no larger than `maxPageSize`; its own row limit is unchanged.
- A value that is not a whole number 1 or more is a DSL warning, and the search keeps 1000.
- On the runtime library's `io.elasticore.springboot3.dto.PageableObject` (`interface.pageable` in env.yml) every 3.0
  search DTO writes its `maxPageSize()`, 1000 included; the interface's own has no bound, so 2.x code on it pages as before.
- A project that names its own pageable interface in env.yml (`interface.pageable`, not the runtime library's)
  bounds its pages in that interface; `maxPageSize` is not written there.

#### @expose(methods="...") - the endpoints the Controller serves
> **Since: 3.0** (3.0.261105-rc10. 3.0 rule engine. The 2.x generator does not read it)
> **Works in:** v3, Kotlin, TypeScript client · **Not in:** 2.x-compatible output (output = 'v2'), 2.x generator (not generated)

Lists what the Controller serves; anything not listed is not generated. The names are `create`, `read`, `search`, `update`,
`delete` and `export` (below) - `update` is `PUT /` and `PUT /batch`, `delete` is `DELETE /{id}` and `POST /delete`; one of each pair is `updateOne` (`PUT /`), `updateBatch` (`PUT /batch`), `deleteOne` (`DELETE /{id}`), `deleteBatch` (`POST /delete`) (3.0.261117-rc17). `GET /schema/info` stays, unless `@expose(..., schema=false)`; what it answers is in `elasticore-env-guide.md` (6-6, `schemaInfo: model`).
The TypeScript client (`XxxApi.ts`) calls only those, and the hexagonal/DDD use case (`XxxUseCase`) promises only the writes listed.
The Service keeps every method - the domain can still call them. Without `methods` the entity gets full CRUD, as before - and no `export`, which comes only where it is listed.
```yaml
Country:
  meta: entity @root @expose(pageSize=300, methods="read,search")   # a lookup the application seeds: read and search only
Notice:
  meta: entity @root @expose(pageSize=20, methods="read,search,create")
```
- Up to 3.0.261116-rc16 a page size beside `methods` was lost (the search paged by 20): `@expose(50, methods="...")` pages by 50 from 3.0.261117-rc17.
- The value is one quoted list, as in `@Index(columnList="a,b")`. Spaces after the commas are fine; unquoted, only the first name is read.
- A name it does not know is a DSL warning and serves nothing (`methods="raed,search"` serves search only) - a typo gives fewer
  endpoints, never more. `methods=""` serves none of the six.
- Narrowing it later takes the endpoints out of a generated Controller you have not edited, or edited elsewhere (merged). A Controller
  edited in an endpoint that goes is kept as it is, and the build names the endpoints it still serves.

#### export - the search as a CSV file or an .xlsx workbook
> **Since: 3.0** (3.0 rule engine. The 2.x generator does not read it)
> **Works in:** JPA, MyBatis, MongoDB; Java, Kotlin; layered, ddd, hexagonal; TypeScript client · **Not in:** 2.x-compatible output (output = 'v2'), 2.x generator (not generated)

Listed in `methods` - and only there: without `methods` an entity keeps the five - it adds `POST /api/<domain>/<entity>/export` beside
`POST .../search`, and `exportXxx(body)` (a `Blob`) to the TypeScript client. Every part of the body is optional:
```json
{ "search": { "name": "Puppy" }, "sortCode": "name+", "columns": ["itemId", "name", "unitCost"], "headers": ["No.", "Pet", "Price"], "format": "csv" }
```
- The rows: the search `POST .../search` makes with `search` (the same search DTO) - its conditions, the search's `@access` and the
  `@owner` filter - every page of it, in `sortCode`'s order (absent: the search's own, `sortColumn` too; the key goes after it, so a row does not move
  between two pages). The pages are read one after another: a row changed meanwhile may be in or out. The order names only what the
  search's response shows, as the search's does (4.2 "What a search may sort by"): any other is 400 `no-such-property` before a byte is written.
- `columns`: properties of the response DTO, in that order (a `@ref` one by its name, `productName`); absent: all of them, in the
  DTO's order. `headers`: the titles, one a column; absent: each column's label in the request's language (`Accept-Language`) from
  `i18n/<domain>-labels_<lang>.properties` (`@label(en=...)`, `labelLanguage`; the response DTO's key, then the entity's), else its name.
- `labels`: the enumeration columns written by their label in the request's language, not their code - `["status"]`, or `"*"`
  for every one (`"labels": "*"`): its `label_<lang>` column (`label_ko` for `ko`, from the label file), else its label column
  (the label file's default, else the enumeration's `label`, `name`, `desc`, `description` or `title`), else the code. A name
  that is not a column of the export or not an enumeration: 400 (`export.labels`). In a workbook a label is a text cell.
- A value is what the response's JSON shows: masked by `@Mask`, an enumeration by its code (unless `labels` names it), money and a date as
  written. A text that starts with `=`, `+`, `-`, `@`, a tab or a carriage return gets a `'` before it, so that a spreadsheet does
  not run it (CSV injection); a number does not.
- CSV: UTF-8 with a BOM, fields quoted as RFC 4180, CRLF. An `.xlsx` workbook for `"format": "xlsx"` or `Accept:
  application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`, where the application has Apache POI
  (`implementation 'org.apache.poi:poi-ooxml:5.5.1'`; the runtime does not bring it) - else 406. In a workbook a number is a number
  (one of more than 15 digits is text), a date a date (one a `@format` shows in part keeps its text), a text never a formula; a sheet holds 1,048,575 rows.
- More rows than `elasticore.export.max-rows` (`application.yml`, 100,000 unless set; `elasticore-env-guide.md` 6-4) is 400
  with the count, before anything is written. A column the response does not have, `headers` of another length, a `format`
  other than csv or xlsx: 400. A failure on the way (the database goes away): a CSV file is cut short, an .xlsx answers the error.
- Example: `Item` and `PurchaseOrder` of the pet store (`ExportTest`, `ExportLimitTest`), `Gadget` of `elasticore-template-mybatis`.

### @service
Same as `@expose`, but no Controller is generated. For internal services.
```yaml
InternalData:
  meta: entity @service(20)
```

### @repository
> **Works in:** v3 (JPA), Kotlin · **Not in:** MyBatis (mode: mybatis) (warning); 2.x generator and 2.x-compatible output (every entity with a key has a repository there already)

The Repository and the domain helper's getter (`CatalogRepositoryHelper.getSupplier()`), and nothing else: no Service, no
Controller, no API. For a table that code of your own reads and writes - a lookup table, a log - where `@expose` would open an
API and `@service` would write a service nobody calls. The 3.0 code writes a repository only for an entity with `@expose`,
`@service` or `@repository`; 2.x wrote one for every entity with a key. Since: 3.0.261113-rc13
```yaml
Supplier:
  meta: entity @repository
  fields:
    supplierId: string(10) @id
    name: string(50)!
```
`@expose` or `@service` beside it decides as before. An entity without a key gets nothing. Checked in `elasticore-template-ddd`
(`CatalogApiTest`: saved and read through the helper, and no `/supplier` endpoint).

### @readonly (entity)
> **Since: 3.0** (3.0 rule engine. The 2.x generator does not read it)
> **Works in:** v3, Kotlin, TypeScript client · **Not in:** 2.x generator (not generated)

An entity that is only read. The Controller gets only the read endpoints (`read`, `search`, `schemaInfo`); create, update, batch update and delete are left out.
The v3 Service - Java, and Kotlin from 3.0.261120 (before, the Kotlin service kept its write methods) - and the TypeScript client also keep only reads.
Not the same as the field `@readonly` (a field the server decides, §2.2).
```yaml
CommonCode:
  meta: entity @expose @readonly
```

### @restExclude(method, ...) - deprecated
> **Since: 3.0** (3.0 rule engine. The 2.x generator does not read it). **Deprecated** in favour of `@expose(methods="...")`:
> it still applies, and the build names the `methods` list with the same endpoints - or, where none has them (`update` without `batchUpdate`), the nearest and what it changes.
> **Works in:** v3, Kotlin · **Not in:** 2.x generator (not generated)

Excludes only the methods you name. The names are Service methods (`save`, `update`, `batchUpdate`, `delete`, `deleteById`, `updateBySpecification`) and
Controller endpoints (`create`, `read`, `search`, `update`, `batchUpdate`, `deleteBatch`, `deleteById`, `schemaInfo`). In v3 output, the
methods that call an excluded method are left out too (leave out `update` and `batchUpdate` goes with it). For the pairs that drop out and the difference from the 2.x-compatible bundle, see
the `@restExclude` description in `elasticore-rule-guide.md`.
```yaml
Notice:
  meta: entity @expose @restExclude(batchUpdate, deleteById)
```

> The entity `@readonly`, `@expose(methods)` and `@restExclude` are read by the 3.0 rule engine (`elcore3`). The 2.x generator (`elcore` with `output = 'v2'`) does not
> read them and generates every method.

### @audited
> **Works in:** JPA · **Not in:** MyBatis (mode: mybatis) (stops the build)
Adds the JPA Envers `@Audited` annotation. For tracking data change history (a dependency setting is required).
```yaml
Order:
  meta: entity @audited
```

### @pageable
Supports paging. Default pageSize=20.
```yaml
Article:
  meta: entity @pageable(50)
```

### @abstract
Abstract entity. No table is created; for inheritance only.
```yaml
AuditEntity:
  meta: entity @abstract
```

**`@abstract(entity)` - the root of a hierarchy.**
> **Works in:** v3 (JPA), Kotlin · **Not in:** MyBatis (mode: mybatis) (stops the build); 2.x-compatible output (output = 'v2') and 2.x generator (read as plain `@abstract`)

An abstract `@Entity` with a key, never stored as itself, whose subclasses one repository and one service read together:
```yaml
Code:
  meta: entity @abstract(entity) @expose(20) @jpa:Inheritance(strategy = InheritanceType.TABLE_PER_CLASS)
  fields:
    code: string(10) @id
    name: string(50)!
StatusCode:
  meta: entity @extend(Code)
```
- It gets `@Entity` and `@Table`, keeps the `@jpa:Inheritance` you write, and has a repository, a Q class and a service that reads, searches, updates and deletes.
- There is no create: no `save`, no POST, no `toEntity`, no `create` in the TypeScript client, no create use case under `hexagonal`, and the generated Kotlin service test makes no instance. A relation to it is written with `em.getReference`, and the mapper's overloads without an `EntityManager` throw when the DTO names one.
- `@jpa:Inheritance` must say `TABLE_PER_CLASS` or `JOINED`. Each subclass is written with a table of its own, which `SINGLE_TABLE`, the default, does not give it.
- Under `TABLE_PER_CLASS` the abstract class has no table, each subclass's table has its columns, and a relation to it has no foreign key, as its rows are in several tables. A key must be unique across all the subclass tables, and nothing in the database enforces that. Hibernate refuses an identity column there, so the key cannot be an identity: a plain `@sequence`, which means `IDENTITY`, stops generation, and `@sequence(SEQUENCE)` works.
- A subclass, whose key is inherited, gets no repository or service of its own, and `@expose` or `@service` on it gets a warning: write its rows through a repository of your own.
- Generation stops on a root without a key, and on `mode: mybatis`. The 2.x generator and `output = 'v2'` read it as plain `@abstract`. The Ossie export has no dataset for it, as for plain `@abstract`.
- On Oracle 23 a boolean column, of a subclass as of any entity, needs `ddl { oracleVersion = 23 }` in the build (env guide, 9-1): without it the project DDL writes `NUMBER(1)`, Hibernate expects `BOOLEAN` from that version, and `ddl-auto=validate` fails.
- `@deleted` on the root (or on an `@abstract` frame it extends) keeps the rows of every subclass: see [@deleted in an `@abstract(entity)` hierarchy](#deleted-in-an-abstractentity-hierarchy).

### @extend(ParentEntity)
> **Works in:** JPA; MyBatis (mode: mybatis) with an `@abstract` parent · **Not in:** MyBatis (mode: mybatis) with a parent that is not `@abstract` (stops the build)
Inherits a parent entity. Generates `extends ParentEntity`.
```yaml
User:
  meta: entity @extend(AuditEntity)
```
A parent that is no Entity or DTO of any domain is a DSL warning (`unresolved @extend parent 'X' - no matching Entity or DTO found in any domain`, which `elcoreValidate -Pstrict` fails on), not an error:
a class you wrote by hand can be the parent on purpose. Name it by its full class name (`com.acme.support.BaseRecord`), which is not looked up - by its simple name it warns. A parent of another domain (a shared `@abstract` base in `common`) is named simply, `@extend(AuditEntity)`, and imported from its domain, in every mode, language and architecture the 3.0 code writes. It stays in that domain, and no other domain keeps a copy of it: a type name is unique across all domains (a name two domains declare is a DSL warning - rename one). Written with its domain, `common:AuditEntity`, as 2.x accepted, it is read the same.

### @embeddable
> **Works in:** JPA, MyBatis (mode: mybatis) · **Not in:** MyBatis (mode: mybatis) for a value object that holds another value object, a relation or a collection (stops the build)
JPA `@Embeddable` value object. Used for addresses, coordinates and so on.
```yaml
Address:
  meta: entity @embeddable
```

In v3 DDD and hexagonal, and in layered MyBatis (`mode: mybatis`), the DTO holds the value object **as a class**, so the rules that apply to a DTO field
apply to the fields of the value object (`jpa-value-object-boundary`):

```yaml
CreditCard:
  meta: entity @embeddable
  fields:
    creditCardNumber: string(30)! @writeonly   # not sent in the response; 400 if missing from the request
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

The columns of a value object are created in the table of the entity that holds it. So when an entity holds a value object **optionally**
(`shipTo: Address @Embedded`, no `!`), the `!` fields of that value object do not get `nullable = false` on the column
(from 3.0.261022-rc1, v3). If a value arrives, the DTO checks the required fields (400); a row without a value is saved as it is.
Before, an order sent without a shipping address was not saved, failing with `NULL not allowed for column "ZIPCODE"` (400 `required`).
- The same applies when the holding entity is in a **different domain** (an order in `shop` holds `Address` from `common` optionally).
- A value object **inside** an optionally held value object (`place: Place! @Embedded` in `contact: Contact @Embedded`) is optional too -
  if the outer value is missing, the inner columns are empty as well.
- The marks for holding it as required are `!`, `@required` and `@nn`. A value object that is always held as required (`card: Card! @Embedded`,
  `card: Card @Embedded @required`) is NOT NULL as before.

> **Note**: A value object is replaced as a whole. If you read a value object that has a `@writeonly` field that is not in the response and
> save it back unchanged, that field comes back empty - 400 if it is required, saved as null if it is optional.
> Use it for **values that are received only on creation**, such as a card, and if you need to change it, receive the whole value again.

The v3 mapper does not copy `@writeonly` values from entity -> DTO (same as `@password`). Even if server code passes a DTO
from `findById` back to `update`, the stored hash does not go in as the "new password".

### @table(name) / @tbl(name)
Sets the table name explicitly. If not set, the entity name is converted to snake_case.
```yaml
UserProfile:
  meta: entity @table(user_profile_tbl)
```
`table.prefix` of env.yml goes before this name too, as in 2.x: `@table(PL_QUOT)` with `prefix: jp_` is the table `jp_pl_quot`. For names used exactly as written (a data dictionary), leave `table.prefix` out and write the whole name in each `@table`.

### @schema(name)
> **Since: 2.1.260409**

Sets the DB schema. Generates `@Table(schema="name")`. You can set it per entity, or for the whole domain at once with `tableSchema` in env.yml.

**Per entity** (higher priority):
```yaml
Customer:
  meta: entity @schema(schema_a)
  fields:
    id: long @id @sequence
    name: string(100)
# generates: @Table(name="customer", schema="schema_a")
```

**Whole domain** (env.yml):
```yaml
tableSchema: schema_a
# applies schema="schema_a" to all entities of that domain
```

Priority: entity `@schema` > env.yml `tableSchema`

### @Index(name, columnList, unique)  / @idx
Defines a database index. Generates `@Table(indexes=...)`.
```yaml
Message:
  meta: entity @Index(name="idx_msg_date", columnList="create_date,status")
```

`columnList` names the table's columns. A reference is the column of its name and the key's (`product` with the key
`productCode` is `product_product_code` in layered), so its column depends on the architecture. A name the table does
not have is a warning at build time, with the columns there are - creating the table would fail on it (JPA; MyBatis when
the domain writes a DDL).

### @rollup
> **Works in:** JPA · **Not in:** MyBatis (mode: mybatis) (stops the build)
Merges columns into the parent table. Creates no table of its own. Use it with `@extend` of a parent entity that has an `@id`.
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
The discriminator value (`@DiscriminatorValue`) is `@rollup(discriminator=ALB)` (or `value=`, `type=`); if absent, `@rollup(target=...)` (or
`entity=`); if that is absent too, the entity name (`"Album"`). A value written without a name, as in `@rollup(Item)`, is not the discriminator value - the 2.x and
all 3.0 bundles behave the same.

### @terms(term, synonym, ...)
The names the business uses for this entity, and their synonyms. Also used on fields and on the metrics in `metrics:`. It has no effect on code generation;
it goes out as `ai_context.synonyms` in the Apache Ossie semantic model (`ossie-export`) (DSL guide "Business metrics and business terms").
```yaml
PurchaseOrder:
  meta: entity @root @terms(order, purchase, buy) -- order
Item:
  meta: entity @root @terms(pet, companion animal) -- item for sale
  fields:
    unitCost: money(10.2)! @terms(price, cost)
```

---

## 2. Field Annotations

### 2.1 Primary key

#### @id
JPA Primary Key. Generates `@Id`.
```yaml
userId: long @id
```

#### @sequence
> **Works in:** JPA; MyBatis (mode: mybatis) with IDENTITY on the key · **Not in:** MyBatis (mode: mybatis) with another strategy (`@sequence(SEQUENCE)` ...) or on a field that is not the key (stops the build)
Auto increment. Generates `@GeneratedValue(strategy = GenerationType.IDENTITY)`.
```yaml
id: long @id @sequence
```
id
#### @genid
Just before saving (`@PrePersist`), if the key is empty, it creates a value and puts it in. What it creates depends on the length.

| DSL | Generated code | Value |
|---|---|---|
| `string @id @genid` | `java.util.UUID.randomUUID().toString()` | UUID (36 characters) |
| `string(n) @id @genid` | `IdUtils.newId(n)` | n characters (n >= 4): 3 characters taken from the full entity class name (including the package) + n-3 random alphanumeric characters (not a UUID) |
| `string @id @genid(com.acme.Ids.next)` | `com.acme.Ids.next()` | a static method you write yourself |

```yaml
orderId: string(36) @id @genid   # 36-character ElastiCORE ID
id:      string @id @genid       # UUID
```

### 2.2 Data constraints

#### @length(n) / @len(n) / @size(n)
Limits the string length. Generates `@Column(length=n)` + `@Size`. Prefer the type-parenthesis form.
```yaml
name: string(100)                    # recommended: set it directly on the type
title: string @size(min=5, max=200)  # combined: set min and max together
password: string(255)! @length(min=8)   # type length + minimum length -> @Size(min=8 , max=255)
```
When you use the type length (`string(255)`) together with `@length(min=..)`, the maximum is the type length and the minimum is the value of `@length`.
(In 2.x the minimum length was silently dropped in this combination.)

#### @default(value)
Field default value. Smart quote handling: double quotes are kept, single quotes are converted to double quotes, and quotes are added if missing.
```yaml
status: string @default("ACTIVE")        # kept as it is
category: string @default('GENERAL')     # converted to double quotes
isActive: boolean @default(true)
processType: ProcessType @default(ProcessType.HANG)
createdAt: datetime @default(now)        # LocalDateTime.now() - date, time and timestamp(Instant) also take now
```

**A creation time decided by the server** is written together with `@readonly` - you do not need to hand-write `beforeSave`:

```yaml
orderedAt: datetime @readonly @default(now)   # the time it was created; the request value is ignored; stays as it is on update
joinedOn:  date @readonly @default(now)       # today
```

It is the initial value of the entity field (`= LocalDateTime.now()`), so it is set when the row is created. Because of `@readonly`, a value sent by the request is
not used, and on update the value read from the DB stays as it is. The DTO gets no default (date defaults are
left out of the DTO). The default of a `timestamp`, whether `now` or another value (`@default(java.time.Instant.EPOCH)`), is put only on the entity (from 3.0.261022-rc1
- before, the DTO also got `@Builder.Default ... = java.time.Instant.EPOCH`). For a value that
**changes every time**, such as the last modified time, use `@jpa:org.springframework.data.annotation.LastModifiedDate` and `@EnableJpaAuditing`.

#### @notnull / @notblank / @required
NOT NULL constraint. Generates `@Column(nullable = false)`. Not needed together with `@id`.
```yaml
email: string(100) @notnull
```

#### @updatable(false)
A field that cannot be changed. Generates `@Column(updatable = false)`.
```yaml
createdDate: datetime @updatable(false)
item:        Item @ManyToOne @updatable(false)   # a review stays with the item it was first set to
```
In the DDD and hexagonal bundles, a reference to another root is written as an identifier field (`itemId`), so that identifier field inherits
`@updatable(false)`: it is `@Column(name = "item_item_id", updatable = false)`, and the mapper writes it only when the row has no value (creation) - even if an update
request sends a different `itemId`, the stored value and the response stay with the first item.

#### @readonly / @noinput - a field the server decides
> **Works in:** v3, Kotlin · **Not in:** 2.x-compatible output (output = 'v2'), 2.x generator - only `READ_ONLY` in the JSON; the mapper still writes the field (not generated)
A field that goes out in the response and is **not received from the request**. Use it for fields whose value server code decides, such as a join date, a grade or a processing number.
`@noinput` is an alias with the same meaning.

```yaml
Member:
  meta: entity @root @editable @expose(20)
  fields:
    memberId: long @id @sequence
    name: string(50)!
    joinedAt: date @readonly          # filled in by the service's beforeSave
    grade: string(10)! @noinput       # a required column, but the request does not send it
```

| Output | 2.x compatible (`jpa-springboot`, `output = 'v2'`) | v3 bundles (`jpa-springboot-v3` - the default of layered Java, DDD, hexagonal, Kotlin) |
|---|---|---|
| DTO `@JsonProperty(access=READ_ONLY)` | yes | yes |
| DTO `@Schema(... accessMode = READ_ONLY)` | no | yes |
| DTO `@NotNull` / `@NotBlank` (`!`, `@notblank`) | kept | **dropped** - because the request cannot send the value |
| Mapper entity -> DTO (response) | writes | writes |
| Mapper DTO -> entity (`toEntity`, `mapping(dto, entity, ...)`, including the EntityManager version) | writes | **does not write** |
| Entity column (`nullable = false` and so on) | as it is | as it is - the server must fill it |

v3 generated result (Java, `Member` above):

```java
// MemberDTO.java
@Schema(description = "grade" , requiredMode=Schema.RequiredMode.REQUIRED, accessMode = Schema.AccessMode.READ_ONLY )
@Size(max=10)
@JsonProperty(access=JsonProperty.Access.READ_ONLY)
private String grade;

// LibraryMapper.java - mapping(MemberDTO from, Member to, boolean isSkipNull, MappingContext c)
setVal(from.getMemberId(), to::setMemberId, isSkipNull);
setVal(from.getName(), to::setName, isSkipNull);
// joinedAt and grade are not there. They are in the opposite direction, mapping(Member from, MemberDTO to, ...).
```

Server code puts the value in. The `beforeSave` of the extension service runs on all four paths: create, update, batch update and conditional update.

```java
@Override
protected void beforeSave(Member entity) {
    if (entity.getJoinedAt() == null) entity.setJoinedAt(LocalDate.now());
}
```

In v3, a POST where the client sends a value for a `string(10)! @readonly` field returns 200, and the response carries the value that `beforeSave`
put in. If `@NotNull` stayed on the DTO, the same request would return 400 (`must not be null`) - because Jackson
checks after it has discarded the value.

Notes:
- In v3, **the mapper also discards a value that server code put in the DTO.** Code that did `dto.setGrade("A")` and then `service.save(dto)`
  no longer saves the value. Put it in the entity (`beforeSave`, a method of the root).
- `@readonly` on an `@id` (`@id @genid @readonly`) blocks JSON input only. The mapper keeps writing the identifier.
- Put on an entity field, it applies to all DTOs of that entity. When a DTO in `dto.yml` re-declares a template field and adds
  `@readonly`, **only the mapping of that DTO** does not write this field.
- Persistence fields such as `@jpa:CreatedDate` and `@jpa:Version` are not written by the v3 mapper even without `@readonly` (§2.8).
- springdoc emits `readOnly: true` in OpenAPI from `@JsonProperty(access=READ_ONLY)` alone. The v3
  `@Schema(accessMode = READ_ONLY)` records the same fact for tools that read only `@Schema`.

In the DDD bundle, a `@readonly` field of a split root (`XxxBase`) is still a locked field: the setter is `protected` and
`creation()` has the setter. Server code puts the value in a new root with `entity.creation().setLoanDate(v)`, and after that
changes it through a method of the root. For a **server value that changes after creation** (return date, status), `@behavior` is the right choice - it is the same in that the request does not
receive it, and it is not in `creation()` either, so only a method of the root changes it ([@behavior](#behavior---entity-behavior-ddd-rule-set)).

| | `@readonly` | `@behavior` (field) |
|---|---|---|
| Entities it applies to | all entities, v3 bundles | only split roots of the DDD bundle (only a warning on an `@editable` root or member) |
| Request (JSON, mapper) | not received | not received |
| `creation()` of a split root | present - server code puts the value in a new root | absent |
| Who changes it | server code (`beforeSave`, a method of the root) | a method of the root |

`creation().setX(null)` does nothing on a new root (a device so that a value the request did not send does not overwrite `@default`).
It is not a way to clear a value; to clear it, call the `protected` setter from a method of the root.

#### @min(value) / @max(value) / @min(value, 'message')
Numeric range validation. Generates Bean Validation `@Min`/`@Max` (`@DecimalMin`/`@DecimalMax` for BigDecimal).
You can give a message as the second argument.
```yaml
age: int @min(18) @max(65)
unitPrice: bigdecimal(12.2)! @min(0.01, 'The unit price must be greater than 0')
onHand: int! @min(0, 'Stock cannot be negative')
```

**In the DDD bundle, it is also a domain rule of the root.** The DTO checks it when the request comes in (400, a message per field),
and the invariant listener of the root entity checks the same condition **on every save** (422). A change that does not go through a request, such as a domain service
making the stock negative, is blocked too. So for a rule about a single field, write it on the field instead of `@invariant`. Use `@invariant` only for
**rules that compare two or more fields**.

#### @minsize(n, 'message') / @maxsize(n, 'message') - number of collection elements
> **Works in:** v3, Kotlin, TypeScript client · **Not in:** 2.x-compatible output (output = 'v2'), 2.x generator - `@maxsize` and the messages are dropped, `@minsize` is a bare `@Size(min=n)` (not generated)
The number of members a collection holds. On the DTO it becomes `@Size(min=n, message=...)` (and `@NotNull` too if n is 1 or more - 400 even if the list is not sent at all), and on the DDD root a check at save time (422).
A minimum count is violated also when the collection is absent (null). If n is 1 or more, the `validate...()` of the TypeScript client
also checks first with the same message - `if (!partial && (value.lines == null || value.lines.length < 1)) errors.lines = "..."`
(not asked on a partial update, `partial`). The collection does not go into the `...Fields` constants.
A search DTO's list takes both marks too (since 3.0.261125; before, they were dropped): `postIds: List<Long> @search(in) @maxsize(200)`
becomes `@Size(max=200)`, so a longer list is a 400 before the query is built (3.6). Java and Kotlin; it adds no `@NotNull` there.
```yaml
lines: List<SalesOrderLine> @OneToMany(mappedBy="order") @minsize(1, 'A sales order must have at least one item')
```
If you declare the DTO directly in `dto.yml` and re-declare the same field, that field follows the DSL declaration, so if you want the request-stage (400)
check, write it on the DTO field too. The save-time check (422) always applies from the entity's declaration alone.

#### @pattern('regex', 'message') / @pattern(regexp="...", message="...")
> **Works in:** v3, Kotlin, TypeScript client · **Not in:** 2.x-compatible output (output = 'v2') - the positional form is ignored, and the named form with a message does not compile (not generated)
A rule that the string must match the regex **in full**. The DTO gets Bean Validation `@Pattern` (request check, 400),
and the `validate...()` of the TypeScript client checks with the same regex and message.
As with `@min`, write the message after the value (the regex). The named form works the same way.
```yaml
isbn:  string(13)! @id @pattern('^[0-9]{13}$', 'ISBN must be 13 digits') -- ISBN, 13 digits
code:  string(10) @pattern('^[A-Z]{3}[0-9]+$') -- Shelf code          # message omitted
range: string(13) @pattern(regexp="^[0-9]{10,13}$", message="10 to 13 digits")
email: string @pattern(regexp="^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\\.[a-zA-Z]{2,}$", message="Invalid email")
```
Generated DTO (v3 / Kotlin bundles):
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
TypeScript client:
```ts
else if (value.isbn && !new RegExp("^(?:^[0-9]{13}$)$").test(String(value.isbn))) errors.isbn = "ISBN must be 13 digits";
```
- The **message** can be omitted. Then both server and client say `"<label> is not in the expected form"`
  (the label is the `--` comment, or the field name if there is none).
- Write **backslashes twice**. The regex goes in as the content of a Java string literal as it is: `\\d`, `\\.`.
  A character class such as `[0-9]` is easier. If you write only one, as in `\d`, Java does not compile it (`illegal escape character`)
  and TypeScript reads it as `d`, so the DSL gives a warning at generation time:
  `Book.digits: @pattern has \d, which a string literal does not read as a backslash. Write it doubled (\\d) or use a class such as [0-9].`
- In **Kotlin**, a `$` that would become a string template (a `$` before a letter, `_` or `{`) is written as `\$`. In the DSL, write it exactly as in Java.
  `@pattern('^\\$USD[0-9]+$', 'write it as $USD100')` -> `@Pattern(regexp = "^\\\$USD[0-9]+$", message = "write it as \$USD100")`.
  A `$` at the end of the regex stays as it is.
- A **comma** inside the regex is fine (`{10,13}`). The message is what follows the first comma outside quotes and parentheses.
  If the regex contains `=`, use the named form and wrap its value in double quotes (a single-quoted value is cut at a space).
- It applies to **string fields only**. `@pattern(yyyyMMdd)` on a date field is, as before, a date format (`@DateTimeFormat` / `@JsonFormat`).
- It goes into **the DTO and the TS client only**. It is not on the entity (only `@Column`) or the search DTO, and unlike `@min` it is not a save-time check (422) of the DDD root either.
  The regex is not used as the Swagger `example` either (it is not an example value).
- The 2.x-compatible output (`jpa-springboot`) is unchanged: only when a named form also has a message does it use a multi-line
  `@jakarta.validation.constraints.Pattern( regexp="...", msg="..." )`, and `msg` is not an attribute of Jakarta `@Pattern`,
  so it does not compile. This fix is in the output of the v3 / Kotlin / TypeScript bundles.

### 2.3 Search annotations
`@search(condition)` - described in detail in Section 3.

### 2.4 References and types

#### @ref(fieldPath)
References a field of another entity in the DTO. Generates a nested get.
```yaml
boardName: string @ref(board.name)           # r.get("board").get("name")
boardTypeName: string @ref(board.boardType.name)
```

On update (DTO -> entity), the value is written to the row beyond the relation (`to.getBoard().setName(from.getBoardName())`). In the v3 bundles of the 3.0 rule
engine (`jpa-springboot-v3` and `jpa-springboot-kt`, which contain `jpa-service-access`), a `@ref` to an **entity that decides who may write**
(an entity with `@access`, `@owner`, `@password` or a field `@access(admin)`) is **read-only** -
because someone who may edit a ticket could change the assignee's login or password and skip that entity's checks. A `@ref(assignee.memberId)`
that points to the key of the relation still changes the row the relation points to, as before. A `@ref` that reads a `@password` is left out of the DTO and
the DSL gives a warning (`... is left out: @ref(assignee.password) reads a @password ...`). The DDD and hexagonal bundles already keep every `@ref` to
another aggregate read-only. The 2.x-compatible bundle (`jpa-springboot`) is unchanged.

#### @forceupdate - write a field that comes without a value
On update (DTO -> entity), the mapper skips a field that comes without a value. With `@forceupdate` it writes it anyway, so `null` empties the column. On a `@ref` onto the relation's key, it takes the relation away:
```yaml
assigneeId: string(20) @ref(assignee.memberId) @forceupdate   # no id: the ticket has no assignee any more
```
- Only on a full update (`isSkipNull = false`): a PATCH skips what it does not send, so the relation stays. `null` and `""` are both no id, as when attaching.
- Refused at generation, in both generators: a required relation (`!` or `@notnull`), a `@ref` that is not the relation's single key, and a path past `relation.key`.
- Said to do nothing where the clear does not reach the row: a relation that cascades (written whole), one joined read-only on another field's column (`@joinBy`: the row keeps it - send that field instead), one with `@updatable(false)` (it keeps the one it was created with), a DDD reference to another aggregate, held by its id field (send that id), and a `@ref` whose head is no relation of the template.

#### @fk(Target) / @fk(Target.field) / @fk(Target.field, groupName)

**Foreign Key metadata** - declares an FK relation on a primitive field. It does not generate JPA `@ManyToOne` and
keeps a plain `@Column`, so it suits **legacy DB migration, analysis, and avoiding
N+1 / lazy loading**.

**Aliases**: `@fk`, `@foreignkey`

**Field type requirement**: it must be a primitive type (long, int, string and so on). For an entity reference
type, use the existing relation annotations such as `@manytoone`.

##### Single FK - referencing the target entity
```yaml
Article:
  fields:
    id:       long @id @genid
    boardId:  long! @fk(Board)        # automatically references the @id field of Board
    title:    string(200)!
```

##### Single FK - naming Target Entity.field
```yaml
Article:
  fields:
    id:       long @id @genid
    boardId:  long! @fk(Board.id)     # explicitly references the id field of Board
    title:    string(200)!
```

##### Composite FK - grouping several fields into one logical FK by group name
```yaml
ArticleAudit:
  fields:
    id:       long @id @genid
    tenantId: long! @fk(Board.tenantId, boardFk)
    boardSeq: long! @fk(Board.seq, boardFk)
    # the two fields are grouped as 'boardFk' and recognized as one composite FK
```

##### Several FKs to the same target (told apart by group)
```yaml
Article:
  fields:
    id:               long @id @genid
    # author FK (writer group)
    writerTenantId:   long! @fk(User.tenantId, writer)
    writerId:         long! @fk(User.id, writer)
    # last modifier FK (modifier group)
    modifierTenantId: long! @fk(User.tenantId, modifier)
    modifierId:       long! @fk(User.id, modifier)
```

##### Generated Java code
`@fk` is metadata, so the generated Java code is the same as a plain `@Column`:
```java
@Column(name = "board_id", nullable = false)
private Long boardId;
```

##### schema.yml output
schema.yml contains the FK metadata:
```yaml
Article:
  fields:
    boardId:
      type: long
      annotations: '@Column(name="board_id") @NotNull @fk(Board.id)'
```

##### DSL Validation
- If the target entity does not exist, a `DSL_WARN` warning is given
- If `Target.field` is written and that field does not exist, a `DSL_WARN` warning is given
- With `./gradlew elcore -Pmode=valid`, it is reported as a build failure

##### @fk vs @manytoone comparison

| Item | `board: Board! @manytoone` | `boardId: long! @fk(Board.id)` |
|------|--------------------------|-------------------------------|
| Field type | Entity reference (Board) | Primitive (Long) |
| JPA annotation | `@ManyToOne @JoinColumn` | `@Column` |
| Lazy loading | managed by the JPA proxy | none (explicit lookup needed) |
| N+1 risk | yes | no |
| Use case | new object-oriented design | legacy DB migration / analysis |

#### @dtype(ClassName)
Names the type to use when converting to a DTO.
```yaml
articles: List<Article> @dtype(List<ArticleDTO>)
```

#### @fetchjoin
> **Works in:** JPA · **Not in:** MyBatis (mode: mybatis) - every to-one relation is joined one level anyway (not generated)
JOIN FETCH to avoid N+1. Applied in the Service's `withJoinFetches()` - used by the page search (`findBySearch`). Automatically excluded from the count query.
Both 2.x code and the v3 bundles (from 3.0.261029-rc4).
```yaml
postMan: PostMan @fetchjoin
category: Category @fetchjoin
```

#### @formula(expression)
> **Works in:** JPA · **Not in:** MyBatis (mode: mybatis) - the value is null and the field is left out of the search (warning)
Read-only SQL expression mapping. A computed value, not a DB column.
```yaml
dtype: string @formula("dtype")
orderCount: int @formula("(select count(*) from orders o where o.customer_id = id)")
createdByNm: string(100) @formula("coalesce((select u.name from system_user u where u.user_id = created_by), created_by)")
```
- Wrap the expression in **double quotes**. Inside the quotes, `=`, `,`, parentheses and the SQL string `'Y'` are used
  as part of the expression as they are (from 2.2.261012 and 3.0). You cannot use a double quote (`"`) inside the expression.
  Example: `activeCount: long @formula("(select count(*) from member m where m.team_id = team_id and m.use_yn = 'Y')")`
- The DB computes the value when it reads, so the Mapper does not put the value in the DTO->Entity direction (`toEntity`, `mapping(dto, entity)`).
  It is included like a normal field in the Entity->DTO direction and in search conditions (under `mode: mybatis`, not in search conditions). In the TypeScript client's
  `XxxFields` it is `readOnly: true` and `validateXxx` does not check it.
- If you declare it on an `@abstract` parent entity, it is generated in the parent class, and an inheriting entity inherits the field.
- The Entity gets a field but no table column. The field gets `@Formula` and
  not `@Column` or `@Comment` (`-- description` stays as a Java comment). This is because Hibernate ignores
  `@Formula` and maps to a real column if `@Column` is present.
- Earlier versions put `@Column` next to `@Formula`, and so created a column, as soon as any `@Column` attribute arose:
  a length (`string(100)`), a length guessed from the name (a `string` field without a length whose name contains `Nm`, `Name`, `Code`, `Type`, `Status`,
  `Addr`, `Date`, `Time`, `Zip` or `Tel`),
  `!`, `@unique`, `@updatable(false)`, `@text`. `ddl-auto: update` does not drop that column, so drop it in the DB yourself
  (if `!` made it a NOT NULL column, INSERT fails after the upgrade).
- The expression runs as a subquery inside the SELECT every time that Entity is read (including list reads).
  It is not run separately only when converting to a DTO.
- In `schema.yml` it is shown as `@Formula` instead of `@Column`.

### 2.5 JPA relations
> **Works in:** JPA, MyBatis (mode: mybatis) · **Not in:** MyBatis (mode: mybatis) for `@ManyToMany`, a collection without `mappedBy`, a collection inside a member or of another domain's entity, and, in layered, a member held by a to-one `@cascade` without a service of its own (stops the build)

An Entity-typed field gets **`@ManyToOne` applied automatically by default**. You only need to specify it explicitly when you use `@OneToOne` or `@ManyToMany`.

```yaml
# @ManyToOne (applied automatically - the two forms below are the same)
board: Board                    # @ManyToOne can be omitted
board: Board @ManyToOne         # explicit (same result)

# @OneToMany
articles: List<Article> @OneToMany(mappedBy="board")

# @ManyToMany + cascade
roles: List<Role> @ManyToMany @cascade(ALL)

# @OneToOne
profile: UserProfile @OneToOne @cascade(ALL)

# @OneToOne, the other side (on VipProfile): no column here; Customer.vipProfile holds the key
customer: Customer @OneToOne(mappedBy="vipProfile")

# @Embedded
address: Address @Embedded

# mappedBy is written on the relation itself: @OneToMany(mappedBy="board") above. schema.yml
# shows it as @relation(mappedBy="board"), but @relation is not an annotation the DSL reads.
```
cascade types: `ALL`, `PERSIST`, `MERGE`, `REMOVE`

`@OneToOne(mappedBy="...")` marks the side of a one-to-one that does not hold the key. `mappedBy` names the field of the
other entity that holds it (`vipProfile: VipProfile @OneToOne` on `Customer`), so the pair has one column: `vip_profile_profile_id`.
> **Works in:** JPA v3 bundles (Java and Kotlin; layered, DDD, hexagonal), MyBatis (mode: mybatis), MongoDB (mode: mongo) · **Not in:** the 2.x-compatible bundle (`jpa-springboot`), which still gives both sides a column

- The v3 JPA code writes that side `@OneToOne(mappedBy = "vipProfile")`, with its `@cascade` and with no `@JoinColumn`.
  `vipProfile.getCustomer()` is read through `Customer`'s column: save the pair through `Customer.vipProfile`, and a reload finds the customer.
  A value set only on `VipProfile.customer` is not saved - set the relation on the side that holds the key. The mapper does not write the DTO's key of that side (`customerCustomerId`).
- MyBatis reads that side by joining the other row on its column, and MongoDB and schema.yml read the line the same
  way; the DDL has no column on that side.
- `mappedBy` must name a to-one field of the other entity that points back and holds the key (no `mappedBy` or `@joinBy`
  of its own). Otherwise the build says a DSL warning,
  `[Shop] VipProfile.customer: @OneToOne(mappedBy="vipProfil") names no field of Customer; the field keeps a column of its own. ...`,
  and the field is written as without `mappedBy`. A required (`!`) inverse side is a DSL warning too: it has no column to be `NOT NULL`.
- Before 3.1 the v3 JPA code gave this side a column of its own (`customer_customer_id`) that nothing filled
  when the pair was saved through `Customer.vipProfile`. That column is no longer mapped; see the upgrade note in the history.

When a relation with cascade is carried whole in the DTO (`member: QmMember @OneToOne @cascade(merge) @dtype(QmMemberDTO)`, a `List<...> @OneToMany @cascade` of an entity in another
domain), on update (DTO -> entity) the row the request sent is attached to the relation, and the save writes that row too through the cascade.
In the v3 bundles of the 3.0 rule engine (`jpa-springboot-v3`, `jpa-springboot-kt`, DDD and hexagonal, which contain `jpa-service-access`), a cascade relation to an
**entity that decides who may write** (an entity with `@access`, `@owner`, `@password` or a field `@access(admin)`, including a `@signin` entity) is not written from the DTO - someone who could edit the profile
could change the member's login or password (by building the hash directly).
Edit that row through its own service (its own API); the key the DTO sends along (`memberMemberId`) still
points to the relation, as before. The response carries it as it is. The build points out the field:
`[qmshop] QmProfile.member is not written from the DTO: QmMember says who may write it (@access, @owner, @password), and the
cascade would save the row past those checks. ...`. Create (`POST`) is the same, so the row carried in the request is not saved.
A cascade to an entity with no such checks, a relation without cascade (a hand-written cascade such as `@jpa:OneToOne(cascade = ...)` counts as a
cascade), and the 2.x-compatible bundle (`jpa-springboot`) are unchanged.

In the DDD and hexagonal bundles, a **member of the same aggregate** comes together with the root by design, so it is outside the rule above and is written through the root.
But a member has no service of its own, and the root's service cannot hash or check for it, so the `@password` and `@access(admin)` fields of a member are
not written from the DTO, and the build tells you (`QdAccount.secret is not written from a DTO: QdAccount is a member of QdCustomer's
aggregate and arrives with it, and the root's service hashes a @password of only its own fields. Declare it on QdCustomer.`).
Put such a field on the root.

#### FK column name (@column / @col)

Using `@column` (or `@col`) on an Entity reference field generates `@JoinColumn(name=...)`. If not set, the JPA default rule (field name + `_id`) applies.

```yaml
# FK column name not set - the JPA default rule applies (comment_id)
comment: Comment

# FK column name set - generates @JoinColumn(name="parent_comment_id")
comment: Comment @column(parent_comment_id)
comment: Comment @col(parent_comment_id)

# NOT NULL + FK column name set - generates @JoinColumn(name="parent_comment_id", nullable=false)
comment: Comment! @col(parent_comment_id)
```

#### @onDelete(cascade | restrict | setNull) - what becomes of the rows that point to a deleted row
> **Works in:** v3, Kotlin (JPA), ddd, hexagonal, layered · **Not in:** MyBatis (mode: mybatis), 2.x-compatible output (output = 'v2') - the build stops; 2.x generator (not generated)
Written on the side that points; carried out by the CoreService of the deleted row, before each delete (by its key, a batch, a search), in the same transaction.
```yaml
Comment:
  fields:
    post: Post! @onDelete(cascade)        # deleting a post deletes its comments
    parent: Comment @onDelete(cascade)    # and a comment its replies
Report:
  fields:
    post: Post @onDelete(restrict)        # a reported post is not deleted: 409 "restricted"
Bookmark:
  fields:
    post: Post @onDelete(setNull)         # the bookmark stays, without its post
```
- Order per row: its `restrict`s, its `setNull`s, its `cascade`s. A cascaded row's own `@onDelete` comes first (a reply goes with its comment), then it is removed through JPA: its soft delete and delete guards apply. Any refusal on the way undoes the whole delete - unless code of yours catches it inside the same transaction.
- `restrict` answers 409 `"code": "restricted"`, `detail` `Post 7 is still pointed to by Report rows (Report.post @onDelete(restrict))`. Rows that point to each other (a reply made its parent's parent) answer 409 `"code": "cycle"`: each row is visited once.
- `setNull` is one JPQL update (a domain entity does not let its reference be set from outside): a `@Version` moves (`update versioned`) - a row this delete then removes is read again first - audit fields and Envers revisions do not. A soft-deleted row is left out of `restrict` and `cascade`, but still holds its foreign key: deleting the target outright then meets it in the database (a cascade into a soft-deleting entity from one deleted outright is a build warning). A soft-deleting target keeps its row, while what pointed to it is already cleared or removed.
- Generated in the deleted root's CoreService: `onDeletePost(em, row)` (static in Java; a member in Kotlin, beside the class's companion object), JPQL over the reference's id (`x.postId`) or through the relation in layered (`x.post.postId`). One query per reference per row: deleting thousands of rows is thousands of queries.
- Misuse stops the build: another value; a field that is no single reference to an entity of the domain; `setNull` on a required (`!`) reference; the `mappedBy` side of a one-to-one; a target with a composite key; a target that is a member of an aggregate (point to its root), or a `cascade` from one. Not the cascaded rows' domain events, no `ON DELETE` in the DDL. A generated Kotlin service test you edited needs its entity manager's `createQuery` stubbed. `elasticore-template-ddd` `BoardOnDeleteTest` (HTTP), `CatalogApiTest` (layered, versioned setNull), `elasticore-template-kt` `OnDeleteTest`, `Ticket.agent` (`@access` target).

#### @count(Entity.reference[, field == VALUE and ...]) - a count of the rows that point to this one
> **Works in:** v3, Kotlin (JPA), ddd, hexagonal, layered · **Not in:** MyBatis (mode: mybatis), 2.x-compatible output (output = 'v2') - the build stops; 2.x generator (not generated)
Kept on the row, counted again in the transaction of every write of a counted row. The condition compares with `==` - a single `=` in an annotation reads as a key=value pair.
```yaml
Post:
  fields:
    commentCount: long @count(Comment.post, status == VISIBLE)   # the visible comments
    likeCount:    long @count(PostLike.post)
```
- The counted entity's CoreService (Comment) touches the counts at each write - a save, an update (the row it pointed to before and now), a delete by key, by search, an update by condition, a command that moves its state - and a row an `@onDelete(cascade)` removes. Just before the commit, each touched row is counted again once: `update Post x set x.commentCount = (select count(c) from Comment c where c.postId = x.postId and c.status = ...VISIBLE) where x.postId = :id`. The counting row is locked first (a pessimistic select) and then counted by a statement of its own, rows in key order - so a count waiting for another transaction's lock counts in a statement that starts after it (not load-tested).
- The field is the model's: `@readonly` (no request writes it), `@updatable(false)` (a save of the post does not write it back), `@default(0)`. A soft-deleted (`@deleted`) row is not counted. A condition compares a field with an enum constant, `true`, `false`, a number or `'text'`, several joined by `and`.
- A row written around the generated service (SQL, a repository of your own) is not counted until a write through it touches the count. Index the counted reference column (`comment.post_id`): each recount is a count over it. Adding `@count` to an existing table: fill the column once (with your table and column names) - `update post p set comment_count = (select count(*) from comment c where c.post_id = p.post_id and ...)`. In the same transaction a read of the post still shows the old count (it is set at the commit); a DTO read earlier and written back onto the post is refused in ddd/hexagonal (422, `@updatable(false)`) and ignored in layered; Envers revisions do not see it. The condition is equality only (`==`, joined by `and`). Misuse stops the build: no `Entity.reference`, a reference that does not point to this entity, a value the field has not, a count that is no `long`/`int`. `elasticore-template-ddd` `BoardCountTest` (HTTP), `elasticore-template-kt` `OnDeleteTest.anArticleCountsItsApprovedComments`.

#### Automatic DTO rendering of relationship fields (nested DTO + FK field)
> **Since: 2.2.260703**

In the main DTO that an `@expose`/`@service` entity generates automatically, a `@ManyToOne`/`@OneToOne` relationship field is
**rendered as two fields**:

```yaml
# entity
ScheduleInfo:
  meta: entity @expose(20)
  fields:
    scheduleId: string(20) @id
    batch: BatchInfo @ManyToOne @fetchjoin
```
```java
// Generated ScheduleInfoDTO
@Schema(description = "batch" , accessMode = Schema.AccessMode.READ_ONLY )
private BatchInfoDTO batch;          // for query responses (nested detail)

@Schema(description = "batchBatchId"  )
private String batchBatchId;         // for save/update input (FK id)
```

- **Nested DTO field (`batch`)**: It is marked `accessMode = READ_ONLY` in the OpenAPI schema, so it is
  **excluded from the save/update request body in Swagger** (it stays in query responses).
  This is a documentation (spec) level mark; runtime serialization/deserialization does not change. A request that sends the nested object
  does not fail, but the mapper does not read the nested object on save/update - the relationship is linked only through the FK id field.
- **FK id field (`batchBatchId`)**: The input field that sets the relationship on save/update
  (named `field name + referenced entity @id field name`, linked internally with `em.getReference()`).
  If the key of the referenced entity is `id`, the name is `batchId`.
- To exclude the nested DTO from generation, declare the DTO yourself in `dto.yml` with `@template`
  (relationship fields are excluded automatically; declare only the fields you need, flattened with `@ref(relationField.targetField)` -
  see `EmployeeDTO` in blueprint `hr/model/dto.yml`).

##### Required relationship (`!`): the save request sends the FK id field
> **Since: 3.0.261022-rc1** (v3, Kotlin and TypeScript generation. 2.x and the `jpa-springboot` compatible output stay as they are)

If you add `!` to a relationship, the column becomes NOT NULL (`@JoinColumn(nullable = false)`), and in the automatically generated DTO the
**FK id field is required** and the nested DTO is optional.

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
// Generated CommentDTO (v3; Kotlin has the same annotations)
@Schema(description = "parent post" , accessMode = Schema.AccessMode.READ_ONLY )
private PostDTO post;                // for responses - optional in requests

@Schema(description = "postPostId" , requiredMode=Schema.RequiredMode.REQUIRED )
@NotNull
private Long postPostId;             // required in the save request
```
```ts
// TypeScript client CommentDTO.ts
post?: PostDTO;
postPostId: number;
```

- The save request (`POST`, `@Valid @RequestBody`) **sends the FK id field**, as in `{"postPostId": 1, ...}`.
  Without `postPostId`, `@Valid` validation refuses the request. You do not need to send the nested `post`.
- The 2.x (`build`/`elcore`) and `jpa-springboot` compatible output is the same as before: the nested `post` gets `@NotNull` and
  `requiredMode=REQUIRED`, and `postPostId` does not. In this output `post` is needed to pass validation and `postPostId` is needed to
  save the relationship, so the request must send both.
- **What changed in v3 output before 3.0.261022-rc1**: Before, v3 also required the nested `post`, as 2.x does. Now a request that sends only `postPostId`
  passes, and a request that sends only the nested `post` is refused by `@Valid` validation (that request could not link the relationship before either -
  the mapper reads only `postPostId`).
- `postPostId` in the search DTO (`CommentSrchDTO`) is a search condition, so it is not required. The nested `post` is not in the search DTO,
  and the mapper's search (`toSpec`, MyBatis's `<if>`) reads `postPostId` alone - also when the model declares `CommentDTO @template(Comment)`.
- In DDD and hexagonal bundles that refer to another aggregate by ID, the FK id field is the entity's ID field (`memberId`),
  and by the same rule that field is required - see `elasticore-rule-guide.md` "Refer to another aggregate by ID".
- This does not apply to a DTO you declare yourself in `dto.yml`. In a DTO you declare yourself, write `!` on the
  field, as in `postId: long! @ref(post.postId)`.

### 2.6 JPA column mapping

#### @Column / @col / @db
Database column mapping. If not set, the field name is converted to snake_case automatically.
```yaml
postNo: string(5) @Column(name="post_no", length=5)
username: string @col(unique=true)
```
Parameters: `name`, `length`, `unique`, `nullable`

#### @columnDef('xxx') / @jdbcType('XXX')
> **Since: 2.2.260421-4**
> **Requirement: Hibernate 6.2 or later**
> **First-stage scope: based on the `string` type (BaseFieldType.STRING). Map / POJO / List<POJO> come in a later stage.**

Set any DB column definition (JSON / JSONB / XML and so on) and the Hibernate JdbcTypeCode directly in the DSL.
The DB column definition is **emitted together as the `columnDefinition` attribute inside a single `@Column`**; no separate `@Column` annotation is added.

| DSL | Mapped JPA / Hibernate output |
|---|---|
| `@columnDef('xxx')` | merged as the `@Column(columnDefinition="xxx")` attribute |
| `@jdbcType('XXX')`  | `@JdbcTypeCode(org.hibernate.type.SqlTypes.XXX)` |

**Automatic inference rule** (when `@jdbcType` is not set, it is inferred from the `@columnDef` value):

| `@columnDef` value (case-insensitive) | `@jdbcType` applied automatically |
|---|---|
| `json`, `jsonb` | `JSON` |
| `xml` | `SQLXML` |
| (others) | no inference - emitted only when `@jdbcType` is set |

If `@jdbcType` is set, **the explicit value wins** over the automatic inference.

```yaml
fields:
  # automatic inference
  metadataRaw: string @columnDef('jsonb')                              # @JdbcTypeCode(SqlTypes.JSON)
  oldPayload:  string @columnDef('json')                               # @JdbcTypeCode(SqlTypes.JSON)
  customXml:   string @columnDef('xml')                                # @JdbcTypeCode(SqlTypes.SQLXML)

  # explicit override - use LONG32VARCHAR instead of the inferred JSON
  forceLong:   string @columnDef('jsonb') @jdbcType('LONG32VARCHAR')

  # future extension (any SqlTypes constant can be emitted without a DSL-side code change)
  geomCol:     string @columnDef('geometry') @jdbcType('GEOMETRY')
```

**Generated code example**:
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

**Notes**:
- `@JdbcTypeCode` is resolved by the `org.hibernate.annotations.*` wildcard import (no extra import needed).
- `org.hibernate.type.SqlTypes` is emitted inline as an FQCN (`org.hibernate.type.SqlTypes.XXX`), so no extra import is needed.
- The first stage is verified **only for the `string` type**. Mapping of `Map<String,Object>`, POJO and `List<POJO>` is planned for a separate stage (enabling BaseFieldType.MAP, adding TypeInfo / relationship branch handling).
- On the DB side, PostgreSQL `jsonb` / `json` columns are the most common use, and Hibernate 6.2+ handles the mapping without a separate library.

### 2.7 Custom functions
> **Works in:** 2.x generator · **Not in:** v3, Kotlin, TypeScript client (not generated)

```yaml
fullName: string @function.get("getFullName")       # custom getter
password: string @function.set("setEncryptedPassword")  # custom setter
```

### 2.8 Spring Data JPA auditing
> **Works in:** JPA; MyBatis (mode: mybatis) on time fields · **Not in:** MyBatis (mode: mybatis) for a `@jpa:CreatedDate` or `@jpa:LastModifiedDate` that is not a time type (stops the build)

```yaml
createDate: datetime @jpa:org.springframework.data.annotation.CreatedDate
createdBy: string(20) @jpa:org.springframework.data.annotation.CreatedBy
lastModifiedDate: datetime @jpa:org.springframework.data.annotation.LastModifiedDate
lastModifiedBy: string(20) @jpa:org.springframework.data.annotation.LastModifiedBy
```

In v3 bundles, the mapper does not write these four fields and `@jpa:Version` from the DTO to the entity, and the DTO's `@NotNull` is
dropped too (`jpa-write-guard`). They still go out in the response. To also mark them read-only in the DTO and OpenAPI, add
`@readonly` (§2.2 `@readonly / @noinput`):

```yaml
createdBy: string(20) @jpa:org.springframework.data.annotation.CreatedBy @readonly
```

### 2.9 Others

```yaml
temporaryData: string @notaudited          # excluded from Envers auditing
coordinates: int[] @env:integerarray       # see env.yml annotations
```

#### @sensitive - left out of the Ossie export

```yaml
Member:
  fields:
    email: string(100)! @sensitive
    providerAccountId: string(100) @sensitive
```

A `@sensitive` field is left out of the Apache Ossie semantic model (`ossie-export`), the way `@password` and `@writeonly`
columns are: a BI or AI tool that writes its queries from the model is not offered the column. Its column is listed in the dataset's
`omitted_columns`. Use it for a value the application reads but such a tool should not select - an email, a provider's id, an API key.

- It changes nothing else: DTOs, responses, access rules, DDL and the Kotlin/TypeScript output are as without it. What a user sees
  is still decided by the DTO and the access rules. Nothing is masked or erased.
- On an `@Embedded` value it leaves out all of that value's columns; on a reference, its join column and its relationship
  (a separate `customerId` field keeps its own marks). A reference that joins on a `@sensitive` field (`customerId: long @sensitive`
  with `customer: Customer @ManyToOne`, or `@joinBy(customerId)`) is not exported as a relationship either, with a warning.
- A unique key that holds its column (`email: string(100)! @unique @sensitive`, or an `@Index(..., unique="true")` that names
  it) is not written to `unique_keys` at all, with a warning: the other columns alone are another key, which is not unique.
- On an `@id` it is ignored with a warning (the dataset's key and the relationships to it need the column), and on a collection too
  (it has no column of its own - mark the fields of the other entity).
- It only matters with the `ossie-export` rule set (rule guide "Apache Ossie semantic model export"); 2.x code
  (`output = 'v2'`) with `ossie-export` honours it the same way.

---

## 3. Search Conditions - Full Reference

### 3.1 Overview

`@search(condition)`, `@s(condition)`, `@srch(condition)` and `@filter(condition)` are all the same.
The separator between the condition and the mapped field is `,` (the generator splits on the comma).
```yaml
customName: string @search(like,comName)   # like search on the comName field
```

### 3.2 Full list of implemented operators (18)
> **Works in:** JPA, MyBatis (mode: mybatis) · **Not in:** MyBatis (mode: mybatis) on a large value (`text`, `clob`, `blob`, a string over 4000) - only `like`, prefix and suffix; any other condition is left out (warning)

| DSL syntax | JPA Criteria | Ignore case | Description |
|----------|-------------|:---:|------|
| `eq`, `=` | `equal` | No | exact match |
| `like` | `like` (%v%) | **v3: Yes** / 2.x compatible: No | contains search. In v3 mode (layered Java, the plugin default; hexagonal and DDD; all Kotlin builds) it is the same as `%__%` on a string field - it finds part of a name regardless of case. Layered Java that keeps 2.x code (`output = 'v2'`) still distinguishes case |
| `%_%`, `%%` | `like` (%v%) | No | case-sensitive contains search (all modes) |
| `%__%` | `like` (%v%) | Yes | case-insensitive contains search |
| `__=`, `=__` | `equal` | Yes | case-insensitive exact match |
| `%_` | `like` (%v) | No | suffix search (ends-with) |
| `_%` | `like` (v%) | No | prefix search (starts-with) |
| `%__` | `like` (%v) | Yes | case-insensitive suffix search |
| `__%` | `like` (v%) | Yes | case-insensitive prefix search |
| `>` (`gt`) | `greaterThan` | No | greater than |
| `>=` (`gte`, `ge`) | `greaterThanOrEqualTo` | No | greater than or equal |
| `<` (`lt`) | `lessThan` | No | less than |
| `<=` (`lte`, `le`) | `lessThanOrEqualTo` | No | less than or equal |
| `!=` (`ne`, `neq`) | `notEqual` | No | not equal (v3 bundles only) |
| `in` | `.in()` / `Join.in()` | No | contains any of several values |
| `between`, `~` | `between` | No | range search |
| `isnull` | `isNull` / `isNotNull` | No | checks whether the value is empty. Search property `<field>Empty: Boolean` (3.4.1, v3 bundles only) |
| `auto`, (default - `@search` without a condition) | decided at runtime | No | String only; like if it contains %, otherwise eq |

- In v3 mode, the case-insensitive conditions (`like`, `%__%`, `%__`, `__%`) trim the leading and trailing spaces of the value (as `like` does)
  and lower-case it regardless of locale (Java `toLowerCase(Locale.ROOT)`, Kotlin `lowercase()` - in Kotlin 2.x
  `toLowerCase()` is a compile error). The column is compared with `lower(...)`.
- In v3 mode and MyBatis, a `%` or `_` the caller puts in the value of a contains, prefix or suffix search is a character, not a wildcard (`100%` finds `100%`, from 3.0.261117-rc17; escaped with `!`). `auto` keeps it a pattern (`{"label":"ab%"}`); 2.x compatible output keeps it a wildcard.
- Index: a contains search (`%v%`) cannot use a B-tree range on any DB, so `lower()` adds no cost. To find the prefix
  `__%` and the exact match `__=` through an index, you need a `lower(col)` expression index. The default CI collation of MySQL and SQL Server
  already ignores case.

**Comparison keywords and `!=`:**
- In v3 mode (layered Java, the plugin default; hexagonal and DDD; all Kotlin builds) the keywords are the same as the symbols: `gt` = `>`, `gte`/`ge` = `>=`,
  `lt` = `<`, `lte`/`le` = `<=`, `ne`/`neq` = `!=` (case-insensitive). The generated code is the same as when you write the symbol (from 3.0.261027-rc2).
  `!=` is SQL `<>`, so rows where the column is empty (NULL) are not in the result - to find empty values too, add an `isnull` field.
- In layered Java (2.x compatible) and in 2.x, the keywords and `!=` work as an **exact match** (no error and no warning). In this mode,
  use the symbols `>`, `>=`, `<`, `<=`; there is no not-equal search.
- There is no `ilike` - for a case-insensitive contains search use `%__%` (string `like` in v3 mode does the same). An unknown condition becomes an exact match,
  and in v3 mode the build prints the DSL warning `... @search(ilike) is not a search condition, so it searches by equality ...`
- `@search(%)` with a single `%` is an end match (`like '%' + value`, the same as `%_`). In v3 mode the build prints the
  `... @search(%) searches by the end of the value (like '%' + value) - say %_ for that, _% for the start or %_% for any part.`
  DSL warning.

### 3.3 auto condition behavior

In an `@expose` entity, a field without `@search` gets a type-based automatic assignment:
- **String** -> `auto` (at runtime, like if the value contains `%`, otherwise eq)
- **LocalDate / LocalDateTime / DATE / DATETIME / LocalTime** -> `between`
- **Other types** -> `eq`

The runtime logic of `auto` (the generated `setSpec` method):
```java
if(value.startsWith("%") || value.endsWith("%"))
    return sp.and((r,q,c) -> c.like(r.get(fieldName), value));
else
    return sp.and((r,q,c) -> c.equal(r.get(fieldName), value));
```

### 3.4 between special behavior
> **Works in:** JPA · **Not in:** MyBatis (mode: mybatis) - `col >= from AND col <= to`, no To+1 day on a LocalDate (not generated)

Two fields, `fieldNameFrom` and `fieldNameTo`, are generated in the SearchDTO automatically.

**LocalDate special handling:**
- If both From and To are set: apply **+1 day** to To, then `between(from, to+1)` - includes the whole last day
- If only From is set: `greaterThanOrEqualTo(from)`
- If only To is set: apply **+1 day** to To, then `lessThan(to+1)` - includes the whole last day

**Types other than LocalDate:**
- If both From and To are set: `between(from, to)`
- If only From is set: `greaterThanOrEqualTo(from)`
- If only To is set: `lessThanOrEqualTo(to)`

```yaml
registDate: localDate @search(between)
# -> SearchDTO: registDateFrom, registDateTo fields are generated
# -> it is a LocalDate, so To+1 day is applied automatically
```

### 3.4.1 isnull - search by empty value
> **Works in:** v3, Kotlin, TypeScript client · **Not in:** 2.x-compatible output (output = 'v2'), 2.x generator - an exact match on the field (not generated)

Use it to search by **whether a value is empty**, as in "loans not yet returned" or "products never received into stock".
The search DTO gets one `Boolean` property named `<field>Empty` instead of a field value, and that value decides the condition.

| `<field>Empty` in the request | Condition |
|---|---|
| not sent or `null` | no condition (all) |
| `true` | `IS NULL` - only empty rows |
| `false` | `IS NOT NULL` - only rows with a value |

```yaml
entity:
  Product:
    meta: entity @expose(20)
    fields:
      lastRestocked: datetime @search(isnull) -- last restocked, empty until the first restock
```

The generated `ProductSrchDTO` (no date format annotation and no `example` - the value you send is not a date):
```java
/*
  last restocked, empty until the first restock
*/
@Schema(description = "last restocked, empty until the first restock Field is empty (true) or set (false). field:lastRestocked"  )
private Boolean lastRestockedEmpty;
```

The generated Mapper `toSpec(ProductSrchDTO searchDTO, Specification<Product> sp)`:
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

Call: `POST /api/v1/shop/product/search {"name":"kettle","lastRestockedEmpty":true}` -> only products whose name contains kettle and
that have never been received into stock. It is combined with the other search conditions by AND.

Kotlin and TypeScript come from the same rule:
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

- **One condition per field.** A field marked `isnull` does not get the From/To of `between`. If you also need a period search,
  for now add the condition yourself in the Service with `Q`/`Op` (dev-guide "Op enum").
- The type-based automatic assignment of `@expose` (3.3, date -> `between`) stays as it is. Only the field marked `@search(isnull)` changes.
- Used with `@ref(order.shippedDate)`, it checks the column across the relationship: `c.isNull(r.get("order").get("shippedDate"))`.
- The second value (after the comma) is the **entity field name**, as in the other conditions: `@search(isnull,returnedDate)` ->
  property `returnedDateEmpty`, condition `r.get("returnedDate")`.
- It makes no sense on a `!` / `@notnull` field (`true` always gives an empty result). There is no warning yet.
- It works in the v3 bundles of the 3.0 rule engine (`elcore3`) (`jpa-springboot-v3`, `ddd-springboot`, `hexagonal-springboot`, the Kotlin versions,
  `ts-model`). The 2.x generator (`elcore`) and the 2.x compatible bundle (`jpa-springboot`) treat `isnull` as an unknown value
  and produce the same-value comparison (`c.equal`) on the field type as before - 2.x output does not change.

### 3.5 List field + eq = Join generation

When you apply `@search(eq)` to a `List<Entity>` type field:
- The SearchDTO gets a `fieldNameItem` field (the list element type)
- JPA `root.join("field")` + `equal(join, value)` are generated automatically

```yaml
drivers: List<RentDriver> @search(eq)
# -> SearchDTO: driversItem (RentDriver type)
# -> Join<Entity, RentDriver> join = root.join("drivers");
#    return criteriaBuilder.equal(join, driversItem);
```

A search DTO's list of values for one column of the entity - `status: List<OrderStatus> @search(eq)` where the entity's `status` is one enum - also gets `statusItem`, and compares the column with it, no join: `c.equal(r.get("status"),statusItem)` (up to 3.0.261119 it was joined, so the query failed).

### 3.6 The in operator and List fields

**Plain field** - also a search DTO's list of values for one column of the entity, such as `status: List<OrderStatus> @search(in)` where the entity's `status` is one enum (`status in (...)`; up to 3.0.261119 it was joined, so the query failed and the 3.0 Java mapper did not compile):
```java
sp.and((r,q,c) -> r.get("status").in(status));
```
An empty list, like one not sent, is no condition (every row, in JPA, MyBatis and MongoDB); for "none of the rows",
return an empty page in your service before the search. Bound the number of values with `@maxsize(n)` on the search
DTO's field (`postIds: List<Long> @search(in) @maxsize(200)`): it becomes `@Size(max=200)`, so a longer list is a 400
before the query is built.

**List<Entity> field:**
```java
Join<Entity, ItemType> join = root.join("items");
return join.in(items);
```

### 3.7 @ref combined with a search condition
> **Works in:** JPA, MyBatis (mode: mybatis) · **Not in:** MyBatis (mode: mybatis) for a path farther than a joined row (`@ref(shop.region.name)`) (stops the build)

With `@ref(parentEntity.childField)`, a nested get is generated:
```yaml
companyName: string @search(like) @ref(company.name)
# -> r.get("company").get("name")
```

### 3.8 Practical example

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

Generated SearchDTO fields:
- `comId: String` (eq)
- `comName: String` (like)
- `email: String` (%__% case-insensitive)
- `status: String` (in)
- `registDateFrom: LocalDate`, `registDateTo: LocalDate` (between)
- `closeDateEmpty: Boolean` (isnull - `true` in business, `false` closed, omitted all. v3 bundles only)
- `score: Integer` (>=)
- `driversItem: RentDriver` (Join eq)
- `sortCode: String`, `pageNumber: int`, `pageSize: int` (generated automatically)
- When the request does not send `sortCode`, the order is set by `@sort` on the entity (or the search DTO) (below)
- `sortCode` names only properties the search's response shows; any other is 400 `no-such-property` (4.2 "What a search may sort by", v3)

---

## 4. DTO Annotations

### 4.1 @template(EntityName)
Generates a DTO based on an entity. Fields are copied automatically. You can combine several DTOs/entities.
```yaml
dto:
  UserDTO:
    meta: dto @template(User)
    fields:
      password: --              # exclude field
      createDate: --            # exclude field

  CarProfileInfoDTO:
    meta: dto @template(CarProfileDTO,CarInfoDTO)  # multiple templates
```

With `@template`, the `string(n)` length of the entity is applied to the DTO as `@Size(max=n)` automatically.

**`@template(Order[...])` - the fields it takes.** Instead of removing the others one by one with `--`, list the fields the DTO takes right after the model they come from:
```yaml
dto:
  OrderNoteDTO:
    meta: dto @template(Order[note, deliveryDate], Customer)   # two fields of Order, all of Customer
    fields:
      reason: string(100)       # declared in the DTO: always kept
```
- Only the copied fields are filtered. A field declared in the DTO is always kept, and with a listed name it overrides the copied one. A field added to the entity later is not in the DTO until it is listed. A model of another domain is named simply too: `Order[note]`.
- A field the model inherits through its own `@extend` can be listed. A relation's name keeps the field that holds its id: `customer` keeps the `customerId` of a DDD reference, and `customerId` itself is refused, as the list is checked before the reference is rewritten.
- A name that would give the DTO nothing is refused: a relation with no field that holds its id (declare the id instead, `orderId: long @ref(order.orderId)`), a collection, and a value object where the DTO does not carry one (it carries one whole in `ddd` and `hexagonal`, and in layered MyBatis; not in layered JPA, the compatible output or 2.x).
- Generation stops on a name the model does not have, a model no domain has, the same model twice (`Order[note], Order[total]` or `Order, Order[note]`), the same field twice (`Order[note, note]`), empty brackets (`Order[]`), `--` on a listed field, a list together with `@extend`, and a list on an entity.
- A type name is unique across all domains, so the name finds its model wherever it is. Beside a list, a name two domains declare stops the build (`... both have Order - a type name is unique across domains: rename one`).
- The key DTO of another domain's entity is that domain's alone (since 3.0.261126): `@template(Office)` in `agency` no longer writes a copy `agency.dto.OfficeKeyDTO`, which the generated code never used. Upgrading: code of yours that imports the copy imports `common.dto.OfficeKeyDTO` instead; the build then deletes an unedited copy, and an edited one stays with a warning - delete it.
- `@searchable` and `@searchResult` take no list, and generation stops on one: a search DTO already takes only the fields with a search condition.
- A list without the key is not used as the DTO of the entity's service and controller, even if it is declared first. A list with the key can be, so declare the DTO they should use first.

### 4.2 @searchable
Generates a DTO only for search. Parameters: `entity` (required), `pageSize`, `pageable`.
```yaml
dto:
  UserSearchDTO:
    meta: dto @searchable(entity=User, pageSize=25)
```
With pageSize set, it implements the `PageableObject` interface. Generated fields: `pageNumber` (default 0), `pageSize` (the set value), `sortCode`.
A request's `pageSize` is at most the entity's `@expose(maxPageSize=N)`, 1000 without it (3.0 code; see [@expose(maxPageSize=N)](#exposemaxpagesizen---the-largest-page-a-search-answers)).
Declare it in the domain of its entity: a search DTO is searched only there. One whose `entity` is in another domain gets no `toSpec`, and
the build says so (v3): `[search] OrderSearchDTO @searchable(entity=PurchaseOrder): PurchaseOrder is declared in domain 'shop', ... Declare OrderSearchDTO in domain 'shop'.`
Which fields it searches (as the search DTO of a `@service` entity does): the fields it declares, its entity's own fields only when they have a `@search` of their own, and the fields the entity inherits through `@extend` when the search DTO of some `@expose` entity, in any domain, has the same field - so `@expose` on another entity with the same parent adds them; the search DTO of an `@expose` entity searches every field. To keep a parent's field out, mark it `@searchBypass` on the parent: it then leaves every search DTO, the `@expose` one's too.

### 4.2.1 @sort - default order
> **Works in:** v3, Kotlin · **Not in:** 2.x generator (not generated)
The order when the request does not send `sortCode`. Written in the entity meta, it applies to all search DTOs of that entity; written in a search DTO meta,
it applies only to that DTO (the search DTO side wins). The format is the same as `sortCode`: property + direction (`+` ascending, `-` descending,
ascending if omitted), several separated by commas.
```yaml
entity:
  Product:
    meta: entity @root @expose(20) @sort(name+)
  PurchaseOrder:
    meta: entity @root @expose(20) @sort(orderDate-, orderId-)
```
Generated: `@Builder.Default private String sortCode="name+";` (Kotlin `override var sortCode: String? = "name+"`).
If the request sends `sortCode`, that wins. `ShopFlowTest` checks that the Pet Store product search comes out in name order.
- If you write a property that the entity does not have, a DSL warning (`@sort(...): x is not a field of Product`) is printed and only that property is dropped (this prevents a sort 400).
- Without `@sort`, the query runs with no ordering, as before.
- It is a 3.0 rule engine (`elcore3`) feature. The 2.x generator (`elcore`) does not read `@sort`.

#### What a search may sort by - only what its response shows
> **Works in:** v3, Kotlin; JPA, MyBatis (mode: mybatis), MongoDB (mode: mongo); layered, ddd, hexagonal · **Not in:** 2.x-compatible output (output = 'v2') and the 2.x generator - any property sorts, as before; a domain whose `interface.sortable` (env.yml) is its own, not the runtime's - not checked (warning)

`sortCode` (`"orderDate-,total+"`) and `sortColumn` + `sortAscending` name entity properties - `name`, an embedded value's part
`deliveryAddress.city`, a joined row's `customer.name`. A search sorts only by a property its response shows; any other is refused
with **400**, code `no-such-property`, before the query is built:
```json
{ "code": "no-such-property", "title": "Invalid request",
  "detail": "The search cannot be sorted by 'customer.email'; sort by one of [orderId, orderDate, status, deliveryAddress.street1, ...]" }
```
- Why: a sort on a value the response leaves out still tells its order. A pet store MANAGER searches every order; sorted by
  `customer.email`, `creditCard.creditCardNumber` (`@writeonly`) or `customer.password` (the hash), the answer gave those values'
  order away - and with orders of one's own placed among them, the values themselves.
- What a sort may name: a value the search's response DTO shows under its own name; a part of an embedded value it carries
  (`deliveryAddress.city`); a `@ref` field's path (`productName: string @ref(product.name)` -> `product.name`, a flattened key
  `customer.customerId`); the values of a joined row whose DTO the response carries whole (`category.name` where ProductDTO has
  `category: CategoryDTO` - a row anyone may read, the only kind a DTO nests); the entity's key; the `@sort` default order
  (every search without a sort answers in it already; on a value no response shows it gets a DSL warning).
- Not shown, so never sorted by: `@password`, `@writeonly` / `@nooutput`, `@jsonignore` (or a native `@dto:` `JsonIgnore` /
  `WRITE_ONLY`), a value written masked (`@Mask`), a `@view` without the read view (with jsonview on), a `@ref` to a password, and every value of a joined row the response does not carry. A list is
  never sorted by. A `@sensitive` or `@encrypt` value is shown, so it sorts (an encrypted column by its ciphertext).
- A property the entity does not have gets the same answer, so the refusal does not tell a hidden property from a missing one.
  JPA answered `no-such-property` for it before; MyBatis and MongoDB answered `bad-request` with `X cannot be sorted by ...`.
- To sort by a joined value the response does not show, show it: `customerEmail: string @ref(customer.email)` in the DTO - then
  `customer.email` sorts. The order is what the response says, and so is the value.
- Every caller of the search is held to it, since the check is the search DTO's own `getSort()`: `POST .../search`,
  `POST .../export` (its `sortCode` and the search's), and any code that calls `findBySearch` with a search DTO - the generated
  GraphQL search does.
- Generated, in each search DTO (pet store `PurchaseOrderSrchDTO`, shortened):
```java
/** What a sort may name: the values the search's response shows, its key and its default order. */
private static final java.util.Set<String> SORTABLE_PROPERTIES = java.util.Collections.unmodifiableSet(
        new java.util.LinkedHashSet<String>(java.util.Arrays.asList(
                "orderId",
                "orderDate",
                "status",
                "deliveryAddress.street1",
                // ... the rest PurchaseOrderDTO shows: deliveryAddress.city, creditCard.creditCardType, total, version ...
                "customerId")));

@Override
public java.util.Set<String> sortableProperties() {
    return SORTABLE_PROPERTIES;
}
```
  Kotlin: `override fun sortableProperties(): Set<String> = setOf("ticketId", "subject", ...)`. The domain's `SortableObject`
  hands each property through the runtime's `io.elasticore.springboot3.dto.SortCheck.sortable(...)`, which refuses one not listed.
  A DTO that does not override `sortableProperties()` (null) sorts by any property, as before.
- The runtime's `io.elasticore.springboot3.dto.SortableObject` - what the init wizard's env.yml names as `interface.sortable` -
  declares `sortableProperties()` too (null unless a DTO lists its own, so 2.x code sorts as it did): a 3.0 search DTO on it is
  checked the same way. A domain whose env.yml names an interface of its own keeps it: the search DTO does not override what that
  interface may not declare, the run says so (a DSL warning), and the sort is not checked - call `SortCheck.sortable(...)` in its
  `getSort()`. A search whose response DTO is not in the domain's model is not checked either (a DSL warning).
- Verified over HTTP: pet store `SortTermTest` (a MANAGER, sortCode, sortColumn and the export), MyBatis pet store
  `ShopFlow.aSortOnWhatTheResponseDoesNotShowIsRefused` (no SQL prepared), `elasticore-template-kt` `SortTermTest` (Kotlin),
  `elasticore-template-mongo` `ClubApi` / `ShopApi` and `elasticore-template-kt-mongo` `ClubApi` (MongoDB).

### 4.2.2 @search(words:...) - one search box over several fields
> **Works in:** v3, Kotlin (JPA), MyBatis, MongoDB (Java, Kotlin) · **Not in:** 2.x-compatible output (output = 'v2') - a warning, the property is left out; 2.x generator (not generated)
A field of a search DTO whose text is split on white space: every word has to be found, and each word may be in any of the fields.
```yaml
dto:
  ProductSrchDTO:
    meta: dto @searchable(entity=Product, pageSize=20)
    fields:
      keyword: string(50) @search(words:name, description, category.name)
```
Write no space after `words:` - YAML reads `: ` as a key and the file does not load. Generated (Kotlin the same, `keyword!!`):
`sp = sp.and((r,q,c) -> io.elasticore.springboot3.mapper.Words.match(r, q, c, keyword, "name", "description", "category.name"));`
- Each word is a contains ignoring case, its `%` and `_` characters (as `@search(like)`). The first five words are searched; `(50)` bounds the text.
- A relation path (`category.name`) is joined LEFT, so a product without a category is still found by its name. Through a collection (`products.name`) each word is asked with EXISTS: it may be in another member, and each row comes once.
- MyBatis (mapper XML) and MongoDB (the repository's `Criteria`) split the text by the same rules. MyBatis writes per word, in outline, `AND (LOWER(t.name) LIKE #{w} ESCAPE '!' OR ...)`, through the joins the mapper has and EXISTS for a collection; a path further than the joined row is a DSL warning and left out. With no path left it is a DSL warning (the search box narrows nothing), not a stop. MongoDB writes an `$and` of `$or`s of case-insensitive regexes over the stored fields, embedded values and members the document holds; a path through a reference (`category.name`) is a DSL warning and left out - the document stores only the other one's id.
- A path that is not a text field of the entity (`x is not text`, `Product has no field x`) is said by a DSL warning and left out; when no path is left, the build stops (the field would match every row).
- Declaring the search DTO replaces the one `@expose` derives: declare the other conditions the screen sends too. The runtime class is in `elasticore-springboot3`/`-4` of the same version. Pet Store `WordsSearchCheck` (JPA), on H2, PostgreSQL, Oracle and SQL Server; the MyBatis pet store's `ShopFlow` and `elasticore-template-ddd-mybatis` `DomainOnDatabase`, on H2 and in `dbTest`.

### 4.3 @searchBypass
When a search DTO is generated, excludes the field from the search conditions.
```yaml
internalId: string @searchBypass
```

### 4.4 JSON annotations

```yaml
userName: string @json("user_name")            # @JsonProperty("user_name")
amount: BigDecimal @jsonSerialize(using=com.example.MoneySerializer)   # not generated yet: no output writes @JsonSerialize
optionalField: string @jsoninclude             # @JsonInclude
```
Aliases: `@json` = `@jsonproperty`, `@jsoninclude` = `@includejson`

### 4.5 Bean Validation

```yaml
email: string(100) @email                       # @Email
isbn: string(13) @pattern('^[0-9]{13}$', 'ISBN must be 13 digits')   # @Pattern(regexp = ..., message = ...) - see 2.2
birthDate: date @past                           # @Past
eventDate: datetime @future                     # @Future
orderDate: datetime @pastorpresent              # @PastOrPresent
checkInDate: date @futureorpresent              # @FutureOrPresent
address: AddressDTO                             # DTO type -> @Valid is added automatically
```

Message patterns: simple English such as `"{FieldName} required"`, `"{FieldName} max {n}"`, `"Email format invalid"`, `"Date must be past"`.
`@pattern` can take a message directly; if omitted, it is `"<label> is not in the expected form"` (the same sentence as the TS client).

---

## 4.6 @jsonview - DTO field visibility control (JsonView)

> **Since: 2.1**

### Overview
It uses Jackson `@JsonView` to control DTO field visibility per REST API operation (Create/Update/Read).
One DTO class can expose different fields in Swagger for the Create, Update and Read operations.

### DTO meta annotation: @jsonview

| Value | Description |
|---|---|
| `@jsonview` | Manual mode. You must set `@view` on fields |
| `@jsonview(auto)` | Automatic mode. Visibility is inferred from existing annotations |
| `@jsonview(false)` | Explicitly disabled |

```yaml
dto:
  ProductDTO:
    meta: dto @template(Product) @jsonview(auto)
```

It can also be applied to a DTO that is generated automatically from an entity:
```yaml
entity:
  Product:
    meta: entity @expose @jsonview(auto)
```

### Field annotation: @view

> **Since: 2.1**

Two syntaxes are supported:

**Short syntax** (recommended):
```yaml
fields:
  id: long @id @view(r)          # Read only
  name: string @view(cru)        # Create, Read and Update
  status: string @view(ur)       # Update and Read only
```

**Full name syntax**:
```yaml
fields:
  id: long @id @view(read)
  name: string @view(create,update,read)
```

| Character | Full name | Meaning | Controller mapping |
|------|----------|------|----------------|
| `c` | `create` | shown in the create operation | `@PostMapping` |
| `u` | `update` | shown in the update operation | `@PutMapping` |
| `r` | `read` | shown in query responses | `@GetMapping`, all responses |

**Rules**:
- A field without `@view`: shown in all Views (default behavior)
- A DTO without `@jsonview`: generates code 100% identical to before

### Automatic inference rules (@jsonview(auto))

| Existing annotation | Create | Update | Read | Basis of inference |
|----------------|:------:|:------:|:----:|----------|
| `@id @genid` | ❌ | ✅ | ✅ | auto-generated ID |
| `@id @sequence` | ❌ | ✅ | ✅ | DB sequence ID |
| `@id` (manual) | ✅ | ✅ | ✅ | user-assigned ID |
| `@updatable(false)` | ✅ | ❌ | ✅ | non-updatable field |
| `@jpa:CreatedDate` | ❌ | ❌ | ✅ | auto-injected field |
| `@jpa:LastModifiedDate` | ❌ | ❌ | ✅ | auto-injected field |
| `@jpa:Version` | ❌ | ❌ | ✅ | optimistic locking |
| `@formula(...)` | ❌ | ❌ | ✅ | calculated field |
| `@readonly` / `@noinput` | ❌ | ❌ | ✅ | field set by the server (§2.2) |
| `@writeonly` | ✅ | ✅ | ❌ | write only |
| plain field | ✅ | ✅ | ✅ | default |

### env.yml setting

> **Since: 2.1**

```yaml
elasticore:
  config:
    jsonview: auto  # false(default) | true | auto
```

- `false`: default. Disabled until you set `@jsonview` on an individual entity/dto
- `true`: manual mode. You must set `@view`
- `auto`: automatic mode for everything. Automatic inference is applied to all DTOs

### Generated code example

**DSL input**:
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

**Generated result (DTO)**:
```java
@JsonView(Views.Read.class)
private Long id;

@JsonView({Views.Create.class, Views.Update.class, Views.Read.class})
private String name;

@JsonView({Views.Update.class, Views.Read.class})
private String status;

@JsonView(Views.Read.class)
private LocalDateTime createdAt;

// a field without @view gets no @JsonView → shown in all Views
private BigDecimal price;
```

**Generated result (Controller)**:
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

### Notes
- **ElastiCORE 2.1 or later** is required (this covers `@jsonview`, `@view` and the env.yml `jsonview` setting)
- **You must set `spring.jackson.mapper.default-view-inclusion=true` explicitly in application.yml**
  - ⚠️ The Spring Boot default is **false** (Spring's `Jackson2ObjectMapperBuilder`
    disables `MapperFeature.DEFAULT_VIEW_INCLUSION`)
  - When this is false and `@JsonView` is applied to a controller, every field without `@JsonView` is
    **dropped entirely** from the request/response, so this setting is required when you use the jsonview feature
  ```yaml
  # application.yml (required when you use the jsonview feature)
  spring:
    jackson:
      mapper:
        default-view-inclusion: true
  ```
- `@view` and the existing `@readonly`/`@writeonly` work independently
- springdoc-openapi v2.0+ (Spring Boot 3) or v1.7+ (Spring Boot 2) is required

---

## 5. Enumeration Annotations

### @db(field) / @json(field)
Sets the field stored in the DB and the field used for JSON serialization.
The column of a field of that type is as long as the `@db` field (`code: string(2)` -> `@Column(length = 2)`, `VARCHAR(2)`).
The 2.x generator and the 2.x-compatible output (`output = 'v2'`) write that length only when nothing else is said about the column:
a required (`!`), `@unique` or `@updatable(false)` field gets the JPA default 255 there. The v3 output gives it the length in every case.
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

For details, see `elasticore-dsl-port-guide.md`.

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
Supported methods: `@get`, `@post`, `@put`, `@delete`, `@patch`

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

### Performance
- `@fetchjoin`: Use it on related entities that you always load together. It is excluded from count queries automatically.
- `table.autoJoin=true` (env.yml): Applies fetchjoin to every entity reference field automatically. No per-field setting is needed.
- `@cascade(ALL)`: Use it only for entities with the same lifecycle. For large collections, consider the performance impact.
- `@pageable` / `@expose` pageSize: An excessive value increases memory use. A request asks for at most 1000 rows a page, or `@expose(maxPageSize=N)` (3.0 code).

### Choosing a search condition
- **Exact code/ID search**: `eq` or `=` (default)
- **Partial text search**: `like` (v3 mode ignores case, layered Java is case-sensitive), `%_%` (always case-sensitive), `%__%` (always case-insensitive)
- **Date range**: `between` (LocalDate automatically includes +1 day)
- **Multi-select filter**: `in`
- **Number comparison**: `>=`, `<=`, `>`, `<` (in v3 mode, `gte`, `lte`, `gt`, `lt` mean the same. 2.x compatibility mode accepts the symbols only)
- **Not equal**: `!=` or `ne` (v3 mode only)
- **Flexible search UI**: `auto` (like if the user types %, otherwise eq)

### Using DTO template
- With `@template(Entity)`, the entity's `string(n)` length is applied automatically as `@Size(max=n)`.
- An explicit `@size` takes precedence.
- Use `--` to exclude unneeded fields.
- You can combine several DTOs/entities to build a composite DTO.

### Indexes and search
- Set an `@Index` on fields that use `@search`.
- Only a prefix `like` (`_%`) can use an index. `%_` and `%_%` do a full scan.
- If a column used in `between` search has an index, the range scan is optimized.

### Using defaults
- `@table`: If not set, the entity name is converted to snake_case.
- `@Column`: If not set, the field name is converted to snake_case.
- `@search`: On an `@expose` entity, it is assigned automatically by type if not set.
- `@pageable`: Default pageSize=20.

---

## 8. Known Limitations & Workarounds

### 8.1 @min/@max with a fraction
> **Works in:** v3, Kotlin · **Not in:** 2.x-compatible output (output = 'v2') and 2.x generator (a fraction on a `double` or `float` does not compile)

`@Min` and `@Max` take a `long`. So the 3.0 code writes a bound with a fraction on a `double` or a `float` as
`@DecimalMin` / `@DecimalMax`, which Hibernate Validator checks on any number. A whole bound stays `@Min` / `@Max`, and
`bigdecimal` and `money` always get `@DecimalMin` / `@DecimalMax`.

```yaml
fields:
  rating: double @min(0.5) @max(5.0)   # @DecimalMin("0.5") @DecimalMax("5.0")
  temperature: float @min(-273)        # @Min(-273)
  price: bigdecimal(10.2) @min(0.01)   # @DecimalMin("0.01")
```

The 2.x-compatible output (`output = 'v2'`) writes `@Min(0.5)` there, as 2.x always did, and it does not compile: write a
whole bound there, or generate the 3.0 code.

### 8.2 Words that are not DSL types (Invalid Field Types)

For a field type, use only the types in the "Value types at a glance" table of the DSL guide. A word that is not in the table
becomes a Java type name as it is (`private uuid id;`) and does not compile.
The run warns of such a word, and for `uuid`, `short`, `byte`, `char`, `OffsetDateTime` and `ZonedDateTime` it says what to write instead: `unresolved type 'uuid' - ... - write string(36), or string @id @genid for a generated key instead`.

| What you want | How to write it | Note |
|-----------|--------|-----|
| UUID key | `string @id @genid` | `uuid` is not a type. If you give a length (`string(36)`), an ElastiCORE ID is made, not a UUID (see the `@genid` section above) |
| JSON document | `json` | `String` + `columnDefinition = "json"` |
| Large string | `clob` | `String`, long text in the row: text on PostgreSQL, clob on Oracle, varchar(max) on SQL Server - a UTF-8 collation there for any language (3.0 rule engine). The 2.x (`build`/`elcore`) does not map it, so use `text` |
| Binary | `blob` | `byte[]`, long binary in the row: bytea on PostgreSQL, blob on Oracle; base64 in JSON (3.0 rule engine only) |

`json`, `blob` and `clob` are supported from 3.0.260925. In earlier versions, `private json metadata;` was generated
with the DSL word as it is and did not compile, so `text` was used instead. Up to 3.0.261115 `clob`/`blob` were `@Lob`, which PostgreSQL keeps apart (the column holds a number) - a hand-written `@Lob` there does the same.
The generated result for each type follows the value types table in the DSL guide.

```yaml
entity:
  Product:
    fields:
      productId:  string @id @genid      # UUID
      metadata:   json
      attachment: blob
```

### 8.3 SQL reserved words, and a relation in a composite key
> **Works in:** v3, Kotlin (JPA) · **Not in:** 2.x-compatible output (output = 'v2') and 2.x generator (nothing is said); MyBatis (mode: mybatis) says reserved names itself

A table or a column named with a word Oracle, PostgreSQL or SQL Server reserves cannot be created there, since
Hibernate quotes nothing by default: `order`, `group`, `user`, `date`, `level`, `comment`, `size`, `number` and so on.
An entity `Order` is the table `order`. The 3.0 code says so when it generates, once per entity, naming the databases that refuse each name - of those `ddl.databases` writes for (`level` and `comment` are Oracle's alone) - and goes on:

```
[Shop] Order: the table order (Oracle, PostgreSQL, SQL Server and H2), the column group (Oracle, PostgreSQL, SQL Server and H2) are reserved words there and cannot be created unquoted - name it otherwise with @table / @column.
```

Name them otherwise in the DSL; the Java names stay as they are:

```yaml
entity:
  Order:
    meta: entity @table(purchase_order)
    fields:
      orderId: long @id @sequence
      group: string(10) @column(group_code)
```

In an entity with `@expose`, a relation cannot be part of the composite key (`order: Order @id @ManyToOne` beside
`itemSeq: int @id`): the controller takes each key field in the path, a relation there is the related entity itself,
and the controller did not compile. The 3.0 code stops the build there:

```
[elcore3] Shop.OrderItem: its composite key holds the relation order: Order, and an exposed entity's controller takes each key field in the path, which a relation cannot be - key it by the related key's value (orderId: long @id), or do not expose it
```

Key it by the value (`orderId: long @id` and `itemSeq: int @id`, a composite key as in the DSL guide's "Composite key"),
or leave the entity unexposed.

### 8.4 @audited entities and relationships

When an `@audited` (Hibernate Envers) entity has a relationship with an entity that is not audited, the `@NotAudited` annotation is needed.

#### Automatic handling
The code generator adds `@NotAudited` automatically in these cases:
- `@ManyToOne`, `@OneToMany` and `@ManyToMany` fields of an `@audited` entity
- The referenced entity is not `@audited`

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

#### Manual declaration
If the automatic generation misses it, declare it in the YAML:
```yaml
fields:
  customer: Customer @ManyToOne @notaudited
  items: List<OrderItem> @OneToMany(mappedBy="order") @notaudited
```

#### What to verify
1. Check that the generated Java code compiles
2. Review all relationship fields of the `@audited` entity
3. Check that `@NotAudited` is present when a non-audited entity is referenced
4. If one is missing, regenerate from the YAML or edit the Java code by hand

### 8.5 Comparison keywords and not equal (depend on the mode)
> **Works in:** v3, Kotlin · **Not in:** 2.x-compatible output (output = 'v2'), 2.x generator - an exact match (not generated)

**Only** the operators in section 3.2 are available. The comparison keywords and `!=` behave differently depending on the mode.

| What you wrote | v3 mode (layered Java by default, hexagonal, DDD, Kotlin) | Layered Java (`output = 'v2'`), 2.x |
|---|---|---|
| `gt`, `gte`/`ge`, `lt`, `lte`/`le` | Same as `>`, `>=`, `<`, `<=` (from 3.0.261027-rc2) | **Exact match** - no warning |
| `!=`, `ne`, `neq` | Not equal (`notEqual`) | **Exact match** - no warning |

To search for empty values (IS NULL / IS NOT NULL), use `@search(isnull)` alone (3.4.1).

```yaml
fields:
  price: int @search(>)      # all modes
  age: int @search(<=)       # all modes
  stock: int @search(gte)    # v3 mode: same as >=. 2.x compatibility mode: exact match
  code: string(10) @search(ne)  # v3 mode only
```

If you want the same result in every mode, use the symbols.

### 8.6 between search and the LocalDate +1 day behavior
> **Works in:** JPA · **Not in:** MyBatis (mode: mybatis) - `col >= from AND col <= to`, no To+1 day on a LocalDate (not generated)

In `@search(between)`, **only the LocalDate type** is handled specially. It adds +1 day to the To value automatically, so the whole last day is included.

```yaml
entity:
  Order:
    fields:
      orderDate: date @search(between)       # LocalDate - automatic +1 day to 'To'
      createDateTime: datetime @search(between)  # LocalDateTime - no +1 day
```

Generated Specification logic:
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

#### Notes
- **LocalDate type**: A search from 2024-01-01 to 2024-01-31 automatically includes up to 2024-02-01 00:00:00
- **LocalDateTime type**: The input value is used as it is, with no +1 day
- **Number/other types**: The input value is used as it is

### 8.7 Summary of recommendations

1. **@min/@max**: A fraction on a `double` or `float` is a `@DecimalMin/@DecimalMax` in the 3.0 code; in the 2.x-compatible output use whole numbers
2. **DSL types**: Use only the types in the DSL guide's value types table. `uuid` is not a type (a UUID key is `string @id @genid`)
3. **Field names**: A table or column named with an SQL reserved word is said when the 3.0 code generates - name it with `@table` / `@column` (8.3)
4. **Search operators**: Use only the operators in 3.2. The symbols (`>`, `<=`) mean the same in every mode (the keywords and `!=` work in v3 mode only, 8.5)
5. **between + LocalDate**: Know that +1 day is applied automatically
6. **@audited**: After generation, you must verify `@NotAudited` on relationship fields
7. **Verify after generation**: Always compile and check for errors

## @root / @aggregate - aggregate boundary (DDD rule set)
> **Works in:** ddd, hexagonal · **Not in:** layered (not generated)

In a project that uses the `ddd-aggregate` rule, you state whether an entity is an **aggregate root or a member**.
If you add neither, it is inferred from the model.

| Form | Meaning |
|---|---|
| `@root` | This entity is an **aggregate root** |
| `@aggregate(Order)` | It is a **member** of the `Order` aggregate |
| `@aggregate` (no value) | Same as `@root` |
| (none) | A member of the `@root` entity that holds it as a `@OneToMany` list or through `@cascade`; a root if nobody holds it |

**Most of the time you need to write nothing.** There are three rules.
1. If `@root` is present, it is a root.
2. An `X` that a `@root` entity holds as `List<X> @OneToMany(...)` is a member of that root (`@aggregate` is not needed).
3. An entity that nobody holds in a list is a root that stands alone.

Where `@root` is **required**: an entity that another root holds in a list but that is also a root itself
(`Order` in `Customer.orders: List<Order>`). Where `@aggregate(X)` is required: when two roots hold the same entity in a
list and the ownership is ambiguous.

Each annotation **says only one thing.** You can use them together -
as in `@root @aggregate(Order)`, you can write what the entity is and which aggregate it leads
at the same time, and the two do not contradict each other (`@root` wins).

### Why inference alone is not enough

`@cascade` is a **persistence decision**, not a domain decision. It usually matches
the aggregate boundary, but sometimes it does not.

```yaml
  # Two aggregates saved together, but each is its own root
  CustomerProfile:
    meta: entity @service @root           # a root even if held by cascade

  # A member whose lifecycle is managed in code, without JPA cascade
  OrderNote:
    meta: entity @service @aggregate(Order)
```

### Effect on generated output

A member **does not get a repository / service / controller / service_test.**
An aggregate is loaded and saved through its root, and you reach a member by navigating from the root.
`RepositoryHelper` also injects only the repositories of roots.

A value object has no separate annotation - **`@embeddable` already means that**
(it has no identifier of its own and is stored inline in its owner). For details,
see `elasticore-rule-guide.md`.

## `domainService` - Removed in 3.1

The `domainService:` section is no longer read since 3.1 (issue 370). A project that still has one builds: the build
prints a notice for each entry (a notice, not a `DSL_WARN`: `elcoreValidate -Pstrict` does not count it), and a class
3.0 generated for it stays while your code still uses it. Write the class yourself - a `@Service` in the
`domain.service` package that takes the repository ports in its constructor - and remove the entry:

```java
// domain/service/PricingService.java - yours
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

    // The operation goes here.
}
```

`namespace.domainService` in `env.yml` stays: the architecture test checks that package as domain code.

## @behavior - entity behavior (DDD rule set)
> **Works in:** ddd, hexagonal · **Not in:** layered (not generated)

Creates **a place for business methods** on an entity. The `ddd-behavior` rule (included in the `ddd-springboot` /
`hexagonal-springboot` and Kotlin bundles) handles it. In the DDD bundles, **a root is split by default
without writing anything** - use `@behavior` in meta to split an entity that is not a root or to make the intent explicit.

| Where | Parameters | Default | Effect |
|---|---|---|---|
| Entity meta | none | A root is split; with `@editable` it is not split | `XxxBase` (@MappedSuperclass, regenerated) + `Xxx` (@Entity, generate-once) |
| Field | none | Locked (accepted only at creation) | setter `protected`, the mapper does not use it, DTO `READ_ONLY` |

A field `@behavior` has an effect **only on a root that is split**. On an entity that is not split, such as an `@editable` root or a member,
it leaves only a DSL warning and the field can still be used as is in a request. To get a "server value that is not accepted from a request"
on any entity, use `@readonly` ([§2.2 @readonly / @noinput](#readonly--noinput---a-field-the-server-decides)).

## @editable - fields and roots edited by a request (DDD rule set)
> **Works in:** ddd, hexagonal · **Not in:** layered (not generated)

In the DDD bundles, the fields of a root are **locked** by default: a request gives values only when it creates the root, and after that
the root's methods change them (a PUT that tries to change a locked value gets 422). `@editable` opens this.

| Where | Parameters | Effect |
|---|---|---|
| Field | none | Public setter, can be changed by PUT |
| Entity meta | none | The whole root is plain data - not split, and every field gets a public setter |

```yaml
Item:                                   # master data: field-level editing is its natural form
  meta: entity @root @editable @expose(20)

SalesOrder:
  meta: entity @root @expose(20)
  fields:
    orderNo: string(20)!                # locked: only at creation, then by methods
    memo: string(500) @editable         # by PUT at any time
```

Use cases:
- **Master data**: items, customers, codes - meta `@editable`
- **Supplementary information such as memos and contacts on a business root** - field `@editable`
- **Draft editing**: order lines changed by requests until confirmed - collection `@editable` (+ a state check in the service)

```yaml
SalesOrder:
  meta: entity @root @behavior @event(Confirmed, Cancelled)
  fields:
    status: OrderStatus @behavior
```

Generated result (Java):

```java
// SalesOrderBase.java - regenerated
@MappedSuperclass
@EntityListeners({AuditingEntityListener.class, SalesOrderInvariants.class})
public abstract class SalesOrderBase implements java.io.Serializable {
    @Setter(AccessLevel.PROTECTED)
    private OrderStatus status;
    public void raiseConfirmed() { ... }
}

// SalesOrder.java - owned by the developer after the first generation
@Entity
@Table(name = "erp_sales_order")
@DynamicUpdate
public class SalesOrder extends SalesOrderBase {
    public void confirm() { ... }
}
```

Use cases:
- **A root with state transitions**, such as orders, approvals and deliveries: put the transition rules in entity methods (`order.confirm()`)
- **Calculated fields**: the root keeps its own total up to date with `recalculate()`
- **A slimmer service**: the application service only reads, saves and handles transactions, and the rules live in the entity

## @invariant - invariant (DDD rule set)
> **Works in:** ddd, hexagonal, TypeScript client · **Not in:** layered (not generated)

> **Where to use it?** Write a rule about a single field on the field - `unitPrice: money(12.2)! @min(0.01, 'unit price must be greater than 0')`,
> and a collection size as `lines: ... @minsize(1, '...')`. In the DDD bundles, the field rules of a root become invariants that are also checked at save time.
> You need `@invariant` only for a **rule that looks at several fields together**:
> - Comparing two fields: `startDate <= endDate`, `discount <= totalAmount`
> - Required depending on another field's value: if the status is shipped, the ship date is required
> - A rule that looks at the members as a whole: the sum of line amounts = the total, no duplicate items
>
> Put a rule that the condition syntax does not support (such as comparing two fields) in a method of the behavior class or in a domain service.

Declares what the aggregate root has **promised to keep always true**.
It works in a project that has the `ddd-invariant` rule (included in the `ddd-springboot` / `hexagonal-springboot`
bundles).

```yaml
  Order:
    meta: entity @root @expose(30) @invariant(items.size > 0, 'an order has at least one line')
```

You can write it several times - each declaration is a separate promise.

| Parameter | Required | Description |
|---|---|---|
| Condition | Yes | The condition syntax below |
| Message | No | The sentence used when it is violated. Single quotes. If omitted, the condition is used as it is |

### Generated output

An `OrderInvariants` listener class is created and registered in the root's `@EntityListeners`.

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

**Why not a method of the root**: JPA allows only one lifecycle callback per class,
and a root that uses `@genid` already uses `@PrePersist`. With two,
it is not a warning - the persistence unit does not start at all.

**Deleting a member is checked too**: If you delete only the last member, the root's row does not change, but the `OrderItemRemovalCheck` listener attached to the member
checks the root's invariants against the remaining state when the member row is deleted (flush) -
a save that deletes the last item is refused. Replacing everything with `replaceItems` is
allowed because it is already filled at flush time, and deleting the root itself is also allowed. If the member has no field that points to the root (a one-way relationship), this check
cannot be made and the build raises a DSL warning - map the relationship as two-way (`mappedBy`).

With the `ts-model` bundle the browser gets `OrderInvariants.ts` too - `violations(order)` and `isValid(order)`, a pre-check for a form, not enforcement.

## @factory - factory (DDD rule set)
> **Works in:** ddd, hexagonal · **Not in:** layered (not generated)

Declares **the place that creates** an aggregate. A root with invariants
cannot be created by setting its fields one by one.

```yaml
  Order:
    meta: entity @root @invariant(items.size > 0, '...') @factory(place)
```

### Generated output

An `OrderFactory.place(...)` stub is created, and the file is **generate-once** -
the body belongs to the developer, so your edits stay. Until you write the body, the signature follows the root's required fields; if the required fields
change after you have written it, the file is left as it is and you are told to move the change by hand (`KEPT(yours ...)`).

```java
public static Order place(LocalDateTime orderDate) {
    throw new UnsupportedOperationException(
            "OrderFactory.place is where a valid Order is made; write it.");
}
```

The signature holds the root's required fields. The generated identifier (`@genid`) and collections are left out -
a factory that is handed the identifier before creating anything has created nothing, and members go in
through the root's add method.

## `@specification` - Removed in 3.1

`@specification` is no longer read since 3.1 (issue 370). A meta line that still has one builds: the build prints a
notice for each (a notice, not a `DSL_WARN`: `elcoreValidate -Pstrict` does not count it), a 3.0 `OrderSpecifications`
class stays while your code still uses it, and the browser's `OrderSpecifications.ts` is handed over to your project -
kept as it is, no longer generated or removed. Write the predicate yourself - a static `Predicate<Order>` method of
your own - and remove the `@specification`. If a screen needs it, write the TypeScript function too:

```java
// domain/model/OrderRules.java - yours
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
// orderRules.ts - yours; Number(...) reads a decimal sent as a number or as a string
export function highValue(order: OrderDTO | null | undefined): boolean {
    return order != null && order.totalAmount != null && Number(order.totalAmount) > 100;
}
```

## Condition syntax (`@invariant`)

| Form | Meaning | Example |
|---|---|---|
| `field.size > n` | Number of to-many members | `items.size > 0` |
| `field > n` / `<` / `>=` / `<=` / `==` / `!=` | Number comparison (`Integer`/`Long`/`Double`/`BigDecimal` and so on, `.size` too) | `totalAmount >= 100` |
| `field notNull` | Is set | `notes notNull` |
| `field notEmpty` | A to-many is not empty | `items notEmpty` |

It accepts only fields, comparisons and literals. The intent is not to build an arbitrary expression parser.

> **A single `=` is not available** - equality is `==`. A single `=` reads as the start of a key/value pair (in `@count` too).
> `:` is not available either - the meta line is a YAML scalar, so
> `name: ` is read as the start of a mapping and the file fails to load.

A condition that cannot be read is **dropped silently** (the build continues). This is so that
one typo does not block the generation of the whole domain - if the generated file lacks the check,
check your condition.

## @access / @owner - who can do what (v3)
> **Works in:** v3, Kotlin, TypeScript client · **Not in:** 2.x-compatible output (output = 'v2') (warning); 2.x generator (not generated); MyBatis (mode: mybatis) with an `@owner` field that is not a column of the row (stops the build)

In the entity meta, write the allowed level per operation and the field that holds the owner.

```yaml
PurchaseOrder:
  meta: entity @root @expose @owner(customerId)
        @access(read=owner, create=user, cancel=owner)   # ship and delete are not listed -> admin
```

| Level | Who |
|---|---|
| `public` | Anyone (no sign-in needed) |
| `user` | A signed-in user |
| `owner` | The owner of the row (`@owner` field = login ID) and the admin |
| `admin` | The admin (role `ADMIN`, change it with `config: adminRole:` in `env.yml`) |
| `none` | Nobody (the application itself can) |

Operation names: `read` (get and search), `create`, `update`, `delete`, and command names (`ship`, `cancel`...).
**An operation that is not listed is `admin`** (set a default with `*=user`). Without `@access`, nothing is checked.

**Role names, `|` and `&`.** A level may also name a role of the session - a constant of the `@signin` entity's role field (see "The
session holds the row's key and the role" below) - and words combine with `|` (either) and `&` (both). `&` binds tighter than `|`, there
are no parentheses, and spaces around `|` and `&` are allowed:

```yaml
Ticket:
  meta: entity @root @expose @owner(memberId)
        @access(read=owner|MANAGER, create=REP|MANAGER, update=REP&owner, close=REP&owner|MANAGER)
```

| Entry | Who |
|---|---|
| `read=owner\|MANAGER` | The row's owner, or a `MANAGER` on every row: a MANAGER's search is not narrowed, anyone else's has their own rows only |
| `create=REP\|MANAGER` | A `REP` or a `MANAGER` |
| `update=REP&owner` | A `REP`, on a row of their own; an owner who is no `REP` is refused (403). A search at `REP&owner` has a REP's own rows |
| `close=REP&owner\|MANAGER` | A `REP` on their own row, or a `MANAGER` on any (`&` first) |

- A word that is a level is the level, in any case (`USER` is `user`). Any other word is a role name: it starts with a capital letter and is
  compared with the session's role as written (`CurrentUser.hasRole`). **The admin passes every term without `none`**, as it passes `owner`.
- **Checked where the application has a role enum** - the `@signin` entity's role field is an enum, in this domain or another. A role name (capital
  first) that is not one of its constants stops the build: `[Shop] Ticket @access(create=REP|MANGER): MANGER is neither a level (public,
  user, owner, admin, none) nor a constant of the role enum UserRole (USER, MANAGER, REP, ADMIN).` Without one - no `@signin` (Spring
  Security, say), or a string role - a name is not checked.
- A role constant named `PUBLIC`, `USER`, `OWNER` or `NONE` cannot be named: the word is the level - a DSL warning once an entry names a role
  or writes the word as the constant (`read=USER`): `UserRole.USER cannot be named in @access` (the pet store has it). `ADMIN` is the admin
  anyway. `&` with `user` or `public` adds nothing and with `none` lets nobody in - DSL warnings.
- `findAll` and a conditional delete or update of an entry that names `owner` are for whoever passes it on every row (a MANAGER under
  `owner|MANAGER`) and the admin. The `@signin` entity's own `update` must still let in only the row's own user and the admin
  (`update=owner|MANAGER` would let a MANAGER set the admin's password, so no sign-in is generated - a DSL warning).
- Only entity-level operations take roles; a field's `@access(admin)` stays as it is.

Generated behavior (CoreService):

| Situation | Result |
|---|---|
| Not signed in + `user`/`owner`/`admin` | 401 `Sign in first` |
| No permission | 403 |
| Someone else's row in an `owner` get, update, delete or command | 404 (does not reveal that the row exists) |
| `owner` search | Adds an **equality condition** (`=`) on the owner field to the search - only your own rows come back (regardless of the field's `@search` mode) |
| `create` | Overwrites the owner field with the login ID - a value sent by the visitor is erased too (the admin's request value is kept as it is). If the owner is the primary key and it is not generated, the primary key becomes the login ID. If the owner field is `@readonly` or `@noinput` (a value the request cannot send), the signed-in person is the owner, the admin included - inside `runAsSystem` it is left alone |
| `update` | The owner field and `@access(admin)` fields take the **row's current value** (the sent value is ignored, and they are not erased even with `@dynamicupdate(false)`). A `@readonly` owner stays as it is even when the admin updates |
| `findAll`, conditional delete and conditional update at `owner` | Admin only (rows cannot be checked one by one) - and, at `owner\|MANAGER`, a MANAGER |
| `owner` level but `@owner` does not resolve | Build warning (DSL_WARN) + admin only at run time (search is 403). So in layered for `@owner(customerId)` with `customer: Customer @ManyToOne` - only ddd and hexagonal hold the identity as a field, and the warning says what to write: `customerId: long @db(customer_customer_id)` + `customer: Customer @ManyToOne @joinBy(customerId)` |
| A call that is not signed in (including outside a request, WebFlux, gRPC, `@Async`) | **Visitor** - fail-closed |
| Inside `CurrentUser.runAsSystem(() -> ...)` | The application itself - everything is allowed (start-up data, batches) |

```java
// Create the admin account at start-up - state explicitly that it runs as the application itself
CurrentUser.runAsSystem(() -> customers.save(admin));
```

The **whole row** of another entity (a nested DTO) is carried when everyone who may read the holder may also read that entity: `read=user` carries `read=user`, a role or `owner` carries `user`, `read=MANAGER` carries `read=MANAGER`, and nothing carries `owner`.
Otherwise the build drops the field and warns: an order with `read=user` carrying a customer with `read=owner` keeps only the identifier `customerId`.
This is the default from 3.1 (`config: nestedRows: readers`, 3.0's opt-in). `config: nestedRows: public` in env.yml keeps 3.0's default for the whole domain - a row only when its entity's read level is `public` - and the warning of a row it keeps out names it (env guide 6-5).
A carried row of an entity not everyone may read is in what a read answers (read one, search, export); create, update, a command, `me()` and sign-in answer it as `null`, because they check other levels - with `Coverage @access(read=MANAGER, create=user)` and `Product @access(read=MANAGER)`, a plain user who creates a coverage gets no product back. The identifier stays.
A nested DTO is never written on the way in: a row sent in a create or update does not change the referenced one, cascade included; its identifier still points the relation.

The build reports `@access` syntax errors (`read=owners`, `read=owner|`, `@access(admin)` on an entity) as warnings - if you leave them,
the application does not start (a word with a capital first is a role name and is checked as above: `read=MANGER`). In the rule engine (`elcore3`), with a bundle that has no `jpa-service-access` (such as the 2.x-compatible bundle),
using `@access`, `@owner` or `@password` checks and hashes nothing, so the build warns.
**The 2.x generator (`elcore`, the annotation processor) does not handle these annotations** - use the 3.0 rule engine.

The generated service test (`testCode: true`, Kotlin - v3 Java writes none) adds `RunAsSystemExtension` to an entity that has access rules, so it runs
as the application itself. A test that checks the permissions themselves signs in as a user and does not use this extension.
`testCode: "contract"` writes those tests over the API: each entry's callers let in and refused (env guide 6.2.1).

Put `@access(admin)` on a field and it is a **field only the admin writes**. A value sent by anyone else is replaced by the entity
default (`@default`) on create and by the row's current value on update. This field has no default in the DTO, so when the admin edits only
other fields, a default does not come along and overwrite it. An owner field cannot be changed by an update either.

```yaml
Customer:
  meta: entity @root @editable @expose @owner(customerId) @access(read=owner, create=public, update=owner)
  fields:
    role: UserRole @default(UserRole.USER) @access(admin)   # a new user cannot make themselves admin
```

The sign-in API is **generated when you write `@signin` on the entity line** (session by default, from 3.0.261022-rc1). The entity has `@login` and
`@password` and is `@expose`d, and **the password and login of that row must be changeable only by the person themselves and the admin**
(`update=owner` with an `@owner` that points to the key, or `update=admin` or `none` - see "Update level" below):

```yaml
Customer:
  meta: entity @root @editable @expose(20) @signin @owner(customerId) @access(read=owner, create=public, update=owner)
```

| Request | Response |
|---|---|
| `POST /api/shop/customer/signin` `{"login": "...", "password": "..."}` (the keys are the names of the two fields) | 200 the customer (without the password), the session starts. If wrong, 401 `Wrong login or password` |
| `POST /api/shop/customer/signout` | 204, the session ends |
| `GET /api/shop/customer/me` | 200 the signed-in customer, 401 for a visitor. If the key is a string, a row whose key is `me` is answered by this endpoint (the signed-in person), not by `GET /{id}` |

`me()` is added to the CoreService and the use case, and `signIn(login, password)`, `signOut()` and `me()` (null for a
visitor) are added to the TypeScript client. It is a cookie session, so it works when the screen and the API have the same origin. Without `@signin` there is no `me()` either,
only `authenticate` (see "@password / @login" below).

The session holds the row's key and the **role**. The role is the value of the field marked `@role`, or, if there is none, of the field named `role`,
and **only an enum or string field with `@access(admin)`** is used (for an enum it is the constant name - `ADMIN` for `UserRole.ADMIN`, compared with
`adminRole`). If it is not an admin-only field, a new user could send `"role":"ADMIN"`, sign in and become the admin,
so the build gives a DSL warning and signs in without a role. Without a role field, everyone is an ordinary user. The constants of an enum
role field are the role names `@access` may use (`read=owner|MANAGER`, see "Role names" above).

**`@signin(refresh=request)` - the session follows the row.** Without it, the session keeps the key and the role from sign-in until it
expires: a role the admin changes waits for a new sign-in, and a deleted member keeps a working session - the build warns about a `@signin`
entity with `@deleted` (`... a member deleted (@deleted) signs in no more, but a session it already has keeps working - an administrator's
role included - until it expires. Say @signin(refresh=request) to end it with its next request.`). With it, the entity also gets
`CustomerSessionRefresh`, a filter beside the controller (regenerated with the model, so it works whatever you did to the controller). Before each
request whose session holds a signed-in key, it reads the row again through `me()` - a row kept under `@deleted` counts as gone. No row: the session
ends and the request goes on as a visitor's (what needs a signed-in user answers 401). A changed role: the session takes it from this request on and
keeps its id. It costs one read of the row per such request. A session with no signed-in key (a visitor, or a `CurrentUser` of the application's
own) is not read. `@signin` takes no option but `refresh=request` and `refresh=password` - another is a DSL warning.

**`@signin(refresh=password)` - a session opened before a password change ends.** It does everything `refresh=request` does, in the
same one read of the row per signed-in request (`signedInRow()`, added to the CoreService and the use case beside `me()`), and the
session also holds a stamp of the password hash - the first 16 hex characters of the SHA-256 of the stored hash, never the hash. When
the row's stamp is no longer the session's, the session ends and the request goes on as a visitor's (a write answers 401). The session
that changes its own password (`PUT` with the password) keeps going with the new stamp, and the member's other sessions end; when an
administrator changes a member's password, that member's sessions end and the administrator's is kept. A session without a stamp -
signed in by your own code (`SessionCurrentUser.signIn`, as the reset below does) or before the option was on - takes the row's at the
end of the request that signed it in, or on its first request, so your code needs no change. A row that had no password (a member from
another provider) and gets one is not a change; a password removed is. The 2.x-compatible output (`output = 'v2'`) has no generated
sign-in, so there `refresh=password` stops the build.

- **Update level.** Every request that writes a row (`PUT`, `PUT /batch`, conditional update) asks for the `update` level - `update`, else `*`,
  else `admin`, and `public` if there is no `@access` at all. The sign-in API is generated only when this is `admin` or `none`, or `owner` with `@owner` being the key.
  If it is `public` or `user`, or `owner` on a field that is not the key, someone else could change the admin's password and sign in as the admin,
  so it is not generated, and a DSL warning gives the reason and the sentence to fix it (if there is no `@access`: `@owner(customerId)
  @access(read=owner, create=public, update=owner)`). An operation that is not listed in `@access` is `admin`, so
  when you first write `@access`, write sign-up (`create=public`) and read as well. `*` may be used together with other entries
  (the update in `@access(read=public, create=public, *=owner)` is `owner`). Even if another entity's DTO reads this entity with `@ref(member.login)` or
  `@ref(member.password)`, it cannot write through that path (see "@ref" above - the password is not even read).
- **If the request chooses the key, delete is also for the person themselves and the admin only.** If the key is not generated (not `@genid` or `@sequence`), someone could delete the `alice` row and
  sign up again as `alice`, and so own every row that `alice` owned. So it is generated only when the `delete` level (else `*`, else `admin`)
  is `admin` or `none`, or `owner` with an `@owner` that points to the key; otherwise it gives the `delete is user and its key handle is one
  the request chooses ...` DSL warning. You can also make the key generated.
- **The login is unique.** If the entity line has `@signin`, `unique = true` is put on the `@login` column - it is put on even when the conditions above stop the sign-in
  API from being generated, so fixing `@access` does not change the table (if it is already `@unique`, or the key, or
  has a unique `@Index` on that one column alone, it stays as it is). Signing up with an existing login or changing the login gives
  409, like any other constraint violation. If two rows have the same login, `authenticate` refuses both, so the database prevents
  someone from creating a row with another person's login to lock that person out. For a database already in operation, add the unique constraint with a migration (clean up duplicates first).
- **Only one `@signin` entity per application.** The session holds only the bare key, so with two, seller 7 would be read as customer 7. Within one
  generation, entities whose controllers are created in the same application are counted together: in a single-module project all domains are one
  application, and in multi-module (`elasticore.modules`) it is one per module where controllers are created (the module that the `module-name://` of `control` points to,
  else the module that holds the blueprint). If there are two or more, it is not generated anywhere in that application and a DSL warning is given.
  The generator cannot know whether two modules run together as one application, so for such modules write `@signin` on only one of them.
  If two or more modules each have a `@signin` entity, the build reports once `@signin is counted per module: Staff and Customer each sign in
  through their own module - if these modules run as one application, only one of them may say @signin.`
- **Another `@login`/`@password` entity in the same application.** If you sign in that entity by hand with `SessionCurrentUser.signIn`, its key is also
  the same session key, so `me()` and every owner check read it as the row with the same key in the `@signin` entity (staff 7 = customer 7). The build
  reports it with the `Customer: the session the generated sign-in starts holds only a bare Customer key, and Staff has @login and @password
  too ...` DSL warning. That entity signs in with its own `CurrentUser` bean (Spring Security etc.), or sign-in is done
  only with the `@signin` entity.
- If there is more than one key, or no `@expose`, or `@login` or `@password` is missing, it is not generated and a DSL warning is given.
- If the key is a string that the request chooses (not `@genid` or `@sequence`), a row whose key is `me` cannot be read with `GET /{id}` (`GET /me`
  answers with the signed-in person), so the build warns. Refuse `me` in `beforeSave`, or make the key generated.
- Sign-in rules such as how many wrong passwords to allow and whether to block a suspended account are written by overriding
  `authenticate(login, password)` in `CustomerService`, which the developer owns - the generated `signin` calls it.
- The controller is developer-owned, so **it is not added to a controller you edited.** When the build reports `... is yours and does not serve POST /signin,
  POST /signout, GET /me ...` as a DSL warning, delete that file and build (move your edits aside) to see the generated one, or
  copy in the three methods. This comparison reads the path variable name (`/{id}` and `/{customerId}`), a trailing `/`, the Kotlin array form
  (`@GetMapping(value = ["/me"])`), and `@RequestMapping(value = "/me", method = RequestMethod.GET)` as the same endpoint,
  and if there is a mapping it could not read, such as a path written as a constant (`@GetMapping(ME)`), it does not ask about the endpoints of that HTTP method.
  The 2.x-compatible bundle (`jpa-springboot`) has no TypeScript client, so it does not give this warning.
  Conversely, if an edited controller still has `POST /signin` or `GET /me`, which the DSL no longer generates (you removed `@signin`
  or it was refused for the reasons above), or puts a role into the session that is not from an admin-only field, the `... is yours and still
  serves POST /signin, GET /me ...` / `... still puts a role in the session ...` warning appears - because that sign-in keeps creating a session that the generated checks
  trust. Delete those methods or remove the role argument.

When you handle the session by hand (such as signing in right after sign-up):

```java
SessionCurrentUser.signIn(request, customer.getCustomerId(), customer.getRole().name());
SessionCurrentUser.signOut(request);
```

If you use Spring Security, do not use `@signin` and register a `SpringSecurityCurrentUser` bean (`authenticate` stays) -
see "Spring Security instead of @signin" below.

### Around the generated sign-in: signing in from your own code, and a password reset by mail

Both stay the application's code. What follows runs on the pet store: the classes are in its tests
(`elasticore-sample-petstore/src/test/java/io/elasticore/sample/guide/signin`), and `PasswordResetGuideTest` calls them over HTTP.

**Signing in someone your code has identified** - right after sign-up, from a reset link, after another provider - is one
call, and what holds for the generated `signin` holds for it:

- Call `SessionCurrentUser.signIn(request, key, role)` once your code is sure who it is. It ends the session the request came
  with and starts a new one, so a session id someone fixed before (session fixation) is worthless after it. What the visitor's
  session held and should keep (a cart, say) is read before the call and put back after it.
- The key is the `@signin` entity's key, of its type (`Long` for `customerId`): `me()` and every `@owner` check read the
  session's key as that entity's. Never a provider's account id, nor another entity's key (above).
- The role comes from the row - the role field's value, an enum's constant name, `null` for none - never from the request or
  from the provider.
- Another provider (OAuth) stays outside ElastiCORE: its protocol, and a table linking its accounts to customers. Its callback
  finds the linked customer and signs them in, as `confirm` below does. With Spring Security's OAuth client, register a
  `CurrentUser` bean instead and leave `@signin` out.

**A password reset by mail.** Ask with the login, and a mail carries a token; confirm with the token and a new password. An
application service of your own, beside the generated `CustomerService`:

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

- The rows are read through the generated ports (`CustomerQueryPort`, `CustomerRepositoryPort`): the token is bound to the
  password hash, and no DTO carries it (`@password` is never copied out).
- The new password goes through the use case's `update`, as the application itself (`CurrentUser.callAsSystem` - the customer
  is not signed in yet). It is hashed there, as on every write, and the rest of the row stays as it was.
- Asking again within a minute sends nothing. The count is in memory, on one instance: several instances, or a limit per client
  address, keep it in a shared store, which also keeps it from growing. Sending the mail off the request thread keeps the
  answer's time the same whether the login exists or not.

The token needs no table: the key, an expiry 30 minutes ahead and an HMAC over both and the hash. A new password - from this
reset or any other write - changes the hash, so a link stops working once it has been used:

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

The secret is 32 random bytes from the configuration, not from the repository; changing it ends every link sent:

```java
@Bean
PasswordResetTokens passwordResetTokens(@Value("${shop.password-reset.secret}") String secret) {
    return new PasswordResetTokens(Base64.getDecoder().decode(secret), Clock.systemUTC());
}
```

The controller answers 202 to every ask, so the answer tells nobody who has an account, and signs the customer in on confirm:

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

With `@signin(refresh=password)`, which the pet store says, the sessions opened before a reset end with their next request, and the
one the confirm signs in keeps going (above); without it they stay signed in. `PasswordResetGuideTest` checks that and the rest: the session id changes and the one before is worthless; the
old password fails and the new one signs in; the same link twice, a link after the customer changed the password themselves,
an altered link and an expired one are refused; an unknown login gets the same 202 and no mail; a second ask within a minute
sends nothing.

### Spring Security instead of @signin
> **Works in:** v3 Java and Kotlin, Spring Boot 3 and 4 (`elasticore-springboot3` / `elasticore-springboot4`) · **Not in:** 2.x generator

When the application already signs people in with Spring Security - its own login form, a JWT resource server, an OAuth2 or
OIDC login - leave `@signin` out and let Spring Security say who is asking. The generated `@access` / `@owner` checks stay as
they are: they ask a `CurrentUser`, and `io.elasticore.springboot3.security.SpringSecurityCurrentUser` answers from the
security context. It is not registered by itself - declare it as a bean, and the generated services take it in place of the
session's. The application brings Spring Security (`spring-boot-starter-security`); the library only compiles against it.

- **A visitor** is no authentication, an anonymous one, or one the mapping below answers `null` for. Where `@access` asks for
  someone signed in, a visitor gets 401, as with the session.
- **Roles** are the authorities: `hasRole("ADMIN")` holds for `ROLE_ADMIN` (what Spring's `roles("ADMIN")` grants) and for
  `ADMIN` itself, so `adminRole` stays `ADMIN`. For authorities under another prefix: `.withRolePrefix("SCOPE_")`.
- **The identity** is the application's to map: the `@owner` key of the person signed in, of the key's type.

**A login form or HTTP Basic, with a session.** The username is the `@login`; look the key up. The pet store runs this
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

Look it up through the generated query port, not the service: the service asks `CurrentUser` itself. The lookup runs on each
check; if that shows, let your own `UserDetails` carry the key and map `auth -> ((ShopUser) auth.getPrincipal()).customerId()`.

**A JWT resource server.** The token carries the key in a claim:

```java
@Bean
CurrentUser currentUser() {
    return SpringSecurityCurrentUser.of(SpringSecurityCurrentUser.claim("customer_id", Long::valueOf));
}
```

`claim` reads the principal's `getClaim(name)` - Spring's `Jwt` and `OidcUser` have it - and converts its text with the
function given; a token without the claim is a visitor.

**An OAuth2 / OIDC login.** If your provider puts the key in the token, `claim` as above. Otherwise the application keeps a
table linking the provider's subject to a customer, and maps through it:

```java
@Bean
CurrentUser currentUser(AccountLinks links) {
    return SpringSecurityCurrentUser.of(auth -> links.customerIdOf(auth.getName()));
}
```

Pitfalls:

- **The identity must be of the `@owner` key's type.** The checks compare it with a row's owner as text, but a search is
  narrowed by it and a new row's owner field is set to it: a username where the key is a `Long` owns no row, and a search or a
  create with it fails. `new SpringSecurityCurrentUser()` (the name as the identity) is right only for a string key
  that holds the username.
- **The `ROLE_` prefix.** `roles("ADMIN")` grants `ROLE_ADMIN`, which `hasRole("ADMIN")` reads; `authorities("ADMIN")` is read
  too. A JWT's scopes arrive as `SCOPE_...`: map them with `withRolePrefix("SCOPE_")` or a `JwtGrantedAuthoritiesConverter`.
- **Someone signed in without a row** (an administrator with no customer row) is a visitor: map them to a key as well.

`CurrentUser.runAsSystem(...)` works as before - inside it every check passes, whoever is signed in. The filter chain can
leave the decisions to `@access` (`anyRequest().permitAll()`, as the pet store's does) or tighten them; both apply.
`SpringSecurityGuideTest` checks it over HTTP: a customer reads and searches only their own rows and someone else's is 404; an
order is created for the customer signed in (the `Long` key); the administrator sees every row and ships the order; a visitor
gets 401 and a wrong password is refused by Spring Security.

### An operation of no entity - `AccessPolicy` in your own class
> **Works in:** v3 Java and Kotlin, Spring Boot 3 and 4 (`elasticore-springboot3` / `elasticore-springboot4`); JPA, MyBatis, MongoDB · **Not in:** 2.x generator

`@access` guards the operations of an entity. A compare of two versions, a report across entities or a "what if" calculation
belongs to no entity, so no `@access` reaches it. Guard such an operation in a class of your own with the runtime's
`io.elasticore.springboot3.security.AccessPolicy`, the class the generated checks are made of: the same role names, the same
administrator, the same `runAsSystem`.

```java
@Service
public class RateTools {

    // operation=entry, as in @access. The third argument is the administrator's role: env.yml's
    // config: adminRole, ADMIN by default - what the generated CoreService passes (AccessPolicy.parse("Order", "...", "ADMIN")).
    private static final AccessPolicy ACCESS = AccessPolicy.parse(
            "RateTools", "compare=RATING_ADMIN, performance=BRANCH_SALES|ACCOUNTING", "ADMIN");

    private final CurrentUser currentUser;

    // The application's CurrentUser bean (Spring Security's, say), or the session's - as the generated services take it.
    public RateTools(ObjectProvider<CurrentUser> currentUser) {
        this.currentUser = currentUser.getIfAvailable(SessionCurrentUser::new);
    }

    public RateComparison compare(long from, long to) {
        ACCESS.require(currentUser, "compare");   // 401 or 403 before anything is read
        ...
    }
}
```

- **The declaration** is the text of an entity's `@access(...)`: `operation=entry` pairs, separated by commas. An entry is a level
  (`public`, `user`, `admin`, `none`) or a role name (a capital first, compared with `CurrentUser.hasRole` as written), combined with
  `|` (either) and `&` (both, binds tighter). An operation it does not name is the administrator's; `*=user` changes that. A word that
  is neither (`compare=rating_admin`) makes `parse` throw `IllegalArgumentException`, so the application does not start. The
  role enum is not checked here, as the build checks an entity's `@access`: a misspelt role lets in only the administrator.
- **`owner` has no row here.** `require` takes it as anyone signed in; check the row yourself.
- **What `require` throws:** `NotSignedInException` to a visitor where signing in could help (`Sign in to compare RateTools`), and
  `ForbiddenException` to the rest (`compare RateTools is for RATING_ADMIN`; `purge RateTools is for the administrator` for an
  operation not named). The administrator passes every entry but `none`, and inside `CurrentUser.runAsSystem` everything passes.
  `ACCESS.isAdmin(currentUser)` asks for the administrator alone; `requireAll` adds only the rule of `owner` over many rows.
- **The status.** The generated `<Domain>ApiErrors` answers the two 401 and 403 - for the controllers in its package and below
  (`@RestControllerAdvice(basePackageClasses = ...)`). Put the controller of the operation there, or answer the two exceptions in
  an advice of your own; anywhere else they reach the client as a 500.
- **Inject `ObjectProvider<CurrentUser>`, not `CurrentUser`.** There is no `CurrentUser` bean unless the application declares one
  (the session's sign-in, `@signin`, declares none), so a constructor that asks for `CurrentUser` stops the application.
- `AccessPolicyOwnOperationTest` (`elasticore-springboot3`) runs this class: a visitor, each role, another role, the administrator,
  `runAsSystem` and `owner` without a row.

## @password / @login - credentials (v3)
> **Works in:** v3, Kotlin, TypeScript client · **Not in:** 2.x-compatible output (output = 'v2') (warning); 2.x generator (not generated)

```yaml
login:    string(10)! @login @unique
password: string(255)! @password      # long enough for the hash (PBKDF2 is about 100 characters)
```

- A password received in a request is stored **only as a hash, on every write path** (PBKDF2-SHA256 by default, replace it with a `PasswordHasher` bean).
- It does not appear in responses, searches or DTO copies (same as `@writeonly`), and is optional in TypeScript.
- If `@login` and `@password` are together, `authenticate(login, password)` is generated in the CoreService and the use case - it returns the row, or
  empty if there is no such login, two or more rows, or the password is wrong. A login that does not exist pays the same hash cost, so the response time does not reveal whether an account
  exists.
- The login must be unique: if two rows have the same login, `authenticate` refuses both, so if someone creates a row with another person's login,
  that person cannot sign in. If the login of an entity used without `@signin` is not unique (not `@unique`, the key, or a
  unique `@Index` on that one column alone), a DSL warning is given.
- If the entity line also has `@signin`, you get `me()`, the controller's `signin`, `signout` and `me` (the sign-in table in "@access / @owner" above), and
  the unique constraint on the login column (the unique constraint is added by `@signin` alone, even if the sign-in API is refused).

## @snapshot / @compute - derived values (DDD rule set)
> **Works in:** ddd, hexagonal · **Not in:** layered (warning)

```yaml
OrderLine:
  fields:
    item:     Item @ManyToOne
    quantity: quantity! @min(1)
    unitCost: money(10.2) @snapshot(item.unitCost)     # copy the price at the time of the order, once
    subTotal: money(12.2) @compute(unitCost * quantity)
PurchaseOrder:
  fields:
    totalWithoutVat: money(12.2) @compute(sum(lines.subTotal))
```

- Both are fields that a request cannot write (read-only in the DTO, the mapper does not write them - even in an `@editable` entity).
- If a `@compute` uses another `@compute`, declare that field first (the other way round gives a build warning).
- `@snapshot` fills the value only when it is empty - even if the product price changes later, the order line stays as it is.
  If the referenced row does not exist, 404 (`Item 99 does not exist`, code `reference.OrderLine.item`).
- `@compute` is recalculated on every save. If one of the operands is null, the result is null too.
- **It is different from `@formula`**: `@formula("...")` is a Hibernate SQL expression that the database calculates.

## html / @safe / @plain - markup kept to an allow-list (v3)
> **Works in:** v3, Kotlin, MyBatis (mode: mybatis), MongoDB (mode: mongo), TypeScript client (`html: true`) · **Not in:** 2.x-compatible output (output = 'v2') (build stops); 2.x generator (build stops)

```yaml
Post:
  meta: entity @root @expose(20)
  fields:
    content:     html! @safe(basic) @plain(contentText)   # from a rich-text editor
    contentText: text @search(like)                       # its text without tags, for the search
```

- `html` is a long text, as `text` is (the same column), marked as HTML. The CoreService gets a pair of methods per html field that
  do what `@safe` and `@plain` say: `cleanContent` keeps the markup to a jsoup safelist, and `plainContent` - only where `@plain`
  names a field - gives its text without tags. The entity sets the field and its copy from what they return (under ddd and
  hexagonal the copy's setter is the entity's own); `plainContent` gets what `cleanContent` returned. Nothing is reformatted.

  ```java
  // PostCoreService (generated)
  protected String cleanContent(Post row, String html) { return Html.clean(html, Safelist.basic()); }  // @safe(basic)
  protected String plainContent(Post row, String html) { return Html.plain(html); }                   // @plain(contentText)
  ```
- They run after the request (or the command) has changed the row, before `beforeSave`, and only where the field changed: on a
  create unless it is null; on an update, a batch update and an update by condition where the request changed it (the service
  keeps the value it read); after a lifecycle command where the command changed it - a post an administrator hides is not cleaned
  again. Neither is called with null, and a field set to null leaves its `@plain` copy null. A row saved before `@plain` was
  declared gets its copy on its next write: the pair also runs when the copy is null and the html field has a value. An empty
  copy is a result (a body of images only) and is left alone - but Oracle stores an empty text as NULL, so there such a row is
  cleaned again on its next write. A value stored before the field became html, or under a looser rule, is not cleaned again
  until it changes: run the pair, or `cleanHtml()`, once over such rows.
- **Your own rule: override the pair** in your service (`PostService extends PostCoreService`, generated once and yours). The row
  has the request's values on it (on a create, a key the database draws may not be there yet). A refusal thrown there -
  `BadRequestException` with your code, as in `beforeSave` - is answered the same way: 400 with the code and its translation, and
  the row is not written. Under MongoDB a batch update and an update by condition write document by document, without a
  transaction: the documents before the refused one stay written. Keeping only this site's images (another host's image tells that
  host who reads the post), refusing an empty post, and a line per paragraph:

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
  In Kotlin the pair is `protected open fun cleanContent(row: Post, html: String?): String?`; override it the same way.
- `Html.plainLines(html)` (runtime) ends a line after `p`, `h1`-`h6`, `li`, `blockquote`, `pre`, `div`, `tr`, `br` and `hr`, puts no
  marker before a list item, drops the spaces before a line's end, keeps at most one blank line and strips both ends; blocks inside
  each other end one line: `<blockquote><p>a</p></blockquote><ul><li><p>b</p></li></ul>` is `a\nb`. `Html.plain` joins it all.
- Under MongoDB an entity without a collection of its own (no service, no `@repository` - an order's line) is kept inside the
  document that holds it, and a request writes it with that document: the holder's service has the member's pair too
  (`cleanNote(OrderLine row, String html)`) and cleans the member on every write of the holder, changed or not - a collection's
  members, a single one, and the members they hold - after the holder's own fields, before `beforeSave`.
  Members that hold each other (a line's parts holding lines) are kept to any depth, which the generated clean cannot reach, so an
  html field among them stops the build (since 3.0.261124): `[Shop] HtLine.note: MongoDB keeps HtLine inside the HtOrder document to any
  depth (HtLine -> HtPart -> HtLine), and the service cleans an html field only to a fixed depth - break the cycle, or declare the field text`.
- `@safe(basic)`, the default, keeps text markup (paragraphs, emphasis, lists, quotes, code) and links (http, https, ftp, mailto) with
  `rel="nofollow"`, and no images. `@safe(relaxed)` also keeps headings, tables and images (http, https), and adds no `rel`. A script and
  its text, `on...` handlers, `javascript:` links and every other tag and attribute are removed: jsoup's `Safelist.basic()` / `relaxed()`.
- A relative link is kept as written: `<img src="/api/files/3">` keeps its `src` under `@safe(relaxed)`, and `<a href="/posts/7">`,
  `#top` and `?page=2` keep theirs under both. So does a protocol-relative one (`//host/x.png`), which takes the page's protocol - a
  host that `https://host/x.png` would reach anyway. A link to this site gets no `rel`; `rel="nofollow"` is put on a link to another
  host. A link a browser reads as another host's while it looks like a path here (`/\host`, `https:host`) is removed.
- `@safe(relaxed)` keeps an image of any http or https host, and loading one tells that host who reads the page. Which images a writer
  may embed (a file they uploaded, say) is the application's to check, in its `cleanContent` (above).
- `@plain(field)` names a long text field of the same entity (`text`, `longtext` or `clob`). The text without tags - entities read,
  white space collapsed - is written there whenever the html field is cleaned, and no request writes it (read-only in the DTO and in
  TypeScript). Put `@search` on that field: a search then reads the words, not the markup and not a removed script's text.
- The application adds jsoup: `implementation 'org.jsoup:jsoup:1.23.2'`. ElastiCORE's runtime is only compiled against it, and the
  generated line names `org.jsoup.safety.Safelist`, so without jsoup the build stops at that line.
- In TypeScript the field's metadata says `html: true`, so a screen knows it may show the value as HTML.
- The build stops on `@safe` with another value; `@plain` naming no field, a field that is not a long text, or the html field itself;
  `@safe` or `@plain` on a field that is not html; an html field on a member of an aggregate or on a value object (`@embeddable`) -
  the root's service saves those and would not clean them; the 2.x-compatible output; and the 2.x generator (`elcore`), which would
  store what a request sends.
- A value set after the service has cleaned the row (in `beforeSave`, or through the repository) is not cleaned: hand the entity
  the pair after setting one, `entity.cleanContent(html -> cleanContent(entity, html), html -> plainContent(entity, html))`.
  `entity.cleanHtml()` is still there for code that calls it: it applies the generated defaults (`@safe`, `@plain`) to every
  html field, not your overrides - the generated service no longer calls it.

## @encrypt - a column kept encrypted, searched by equality (v3)
> **Works in:** v3 (JPA: layered, ddd, hexagonal), Kotlin, MyBatis (mode: mybatis) · **Not in:** MongoDB (mode: mongo) (build stops); 2.x-compatible output (output = 'v2') (build stops); 2.x generator (build stops)

```yaml
Customer:
  meta: entity @root @expose(20)
  fields:
    phone: string(20) @encrypt(digits) @s(eq)   # v1:... in the column, 010-1234-5678 in the API; found with or without dashes
    ssn:   string(20) @encrypt @s(eq)           # found by the same text only
    email: string(100) @encrypt                 # encrypted, not searched
```

- The value is encrypted when the row is written and decrypted when it is read: AES-256-GCM with a random 12-byte IV per write, so
  the same value is stored differently each time. The column holds `v1:` and the base64 of IV, ciphertext and tag (the version is
  bound to it as associated data); the DTO, the API and the entity in your code hold the value. JPA: the entity field gets
  `@Convert(converter = EncryptConverter.class)`; MyBatis: the mapper binds and reads the column through `EncryptTypeHandler` (both
  in `io.elasticore.springboot3.crypto`). A converter knows no table or column, so a ciphertext copied into another row or column
  decrypts there too: whoever can write the table can move a value between rows.
- The column is as long as the ciphertext of the declared length can be: `ceil((n * 4 + 28) / 3) * 4 + 3` - 147 for `string(20)`,
  575 for `string(100)`, 1403 without a length (255) - in the entity and in the DDL / Flyway output. The DTO still checks the
  declared length. A `text` field keeps its long-text column. A key version is v1 to v9: the prefix is sized for one digit.
- `@search(eq)`, `@s(eq)` or a bare `@search` (any case) adds a blind index beside the field: `phoneBidx`, column `phone_bidx`
  (the field's column name with `_bidx`), 22 characters, indexed - on the table of the entity that extends a plain `@abstract`
  parent too. It is HMAC-SHA256 with a separate key over the value trimmed, cut to 16 bytes, in base64url: two values that differ
  are two indexes. `@encrypt(digits)` also drops the dashes, spaces and dots of a value made of digits and those, so `010-1234-5678`
  and `01012345678` find each other - and so would `123-45-678` and `12-345-678`: use it only where the separators mean nothing.
  The entity's `indexEncrypted()` writes it just before the row is written: under JPA the runtime's `BlindIndexListener`
  (`@PrePersist`, `@PreUpdate`), after `beforeSave`, the derived values and any code that set the field; under the DDD rules over
  MyBatis the root's `Lifecycle` (`beforeInsert`, `beforeUpdate`); the layered MyBatis service after `beforeSave`, before its insert
  and in `write()`. The search compares `phoneBidx` with `Bidx.of(value)` (`Bidx.ofDigits`), never the encrypted column. No DTO
  carries the index, and the Ossie model leaves out both the encrypted column and its index (as it leaves out a password).
- Keys are Spring properties, never in the repository (an environment variable or a vault): `elasticore.crypto.key` (base64 of 32
  bytes: `openssl rand -base64 32`) and `elasticore.crypto.index-key` (another 32 bytes, not the same). An application with an
  encrypted field does not start without both, and the message names the missing one; a key that is no base64 of 32 bytes, or an
  index key equal to the key, stops any start. Rotation: env guide. The samples make their keys in their tests and have no
  application of their own to run; an application sets them for every profile it starts with.
- **Not supported** (the build stops): a search other than equality - `like`, a prefix or a suffix, `>`, `between`, `in`, `!=`, the
  ignore-case conditions, `words:` - since a part, a range or a case cannot be found in a column whose text differs each time; a
  search through a relation that reaches an encrypted field (`@ref(customer.phone)`, `words: customer.phone`); `@encrypt` on a field
  that is not a single string, on a key, with `@unique`, with `@formula`, on a value object (`@embeddable`), or with a value other
  than `digits`; a searched encrypted field on a member of an aggregate; in Kotlin, searched encrypted fields both in a class and in
  its parent (`... searched encrypted fields both here and in Person - in Kotlin keep them in one class of the hierarchy`); a declared search DTO that searches an encrypted field other
  than by equality, or one without the entity's `@search(eq)`; MongoDB; the 2.x-compatible output and the 2.x generator, which
  would store the value as sent. Sorting by an encrypted column sorts its ciphertext.
- **Rows that are already there** hold the plain value, which is not read (`a stored value without a key version`). Encrypt them once,
  before the new code serves requests: (1) widen the column (`alter table customer alter column phone varchar(147)`) and add
  `phone_bidx varchar(22)` with its index - the DDL / Flyway output has both; (2) with the application's keys, run a one-off job that
  reads each row's plain value with plain JDBC and writes `FieldCrypto.current().encrypt(v)` and `Bidx.of(v)` (`Bidx.ofDigits(v)`)
  back (`update customer set phone = ?, phone_bidx = ? where customer_id = ?`); (3) start the application. A row written later by
  SQL around the application needs the same two values; so does one a layered MyBatis repository writes without the service.
- Without the generator, name the converter in env.yml (env guide, `@entity:`): that encrypts, and writes no index.
- Verified over HTTP with the database read by JDBC: `elasticore-template-ddd` `BoardEncryptTest` (a command re-indexes),
  `elasticore-template-mybatis` `ShopApi.anEncryptedColumnHoldsCiphertextAndIsFoundByItsIndex`; Kotlin by `elasticore-template-kt`
  `CommentEncryptTest` (a partial update, PUT /batch, an update by condition); the listener under Hibernate by the runtime's
  `EncryptConverterHibernateTest`.

## @deleted - a delete keeps the row (v3)
> **Works in:** v3 (JPA, MyBatis), Kotlin · **Not in:** 2.x-compatible output (output = 'v2') - a delete removes the row (warning); 2.x generator (not generated); mapping: xml on Spring Boot 3 (stops the build)

A delete writes **when the row was deleted** instead of removing it, and no read of the API finds the row again. Since: 3.0 (3.0.261106-rc11)

```yaml
Product:
  meta: entity @root @editable @expose(20)
  fields:
    productId:      long @id @sequence
    name:           string(30)!
    discontinuedAt: timestamp @deleted     # taken off the catalog: kept, since items and orders still name it
```

Generated (pet store, JPA):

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
    // existsById, findAll(), findAll(Sort), findAll(Pageable), count() the same way
```

The search's `toSpec` ends with `sp = sp.and((r,q,c) -> c.isNull(r.get("discontinuedAt")))`. Under `mode: mybatis` the mapper says
the same in its statements: `deleteById` is `UPDATE ... SET discontinued_at = CURRENT_TIMESTAMP WHERE ... AND discontinued_at IS NULL`,
and `findById`, `countById`, `findAll` and the search have `AND t.discontinued_at IS NULL`.

| What | With `@deleted` |
|---|---|
| `DELETE /{id}`, `POST /delete`, a delete by search | The row stays, with the time (`CURRENT_TIMESTAMP` of the database). Deleting it again changes nothing |
| `GET /{id}`, search, count | Do not find it (404, not in the page) |
| A row that names it (`Item.product`) | Still reads it - the item still shows its product's name. The reference check (`reference.Item.product`) still finds it, so a row that names it can be saved again |
| A collection of such rows (`Ticket.entries`) | Holds the live ones: an entry taken out of its ticket is kept and does not come back |
| The delete guard (`states: delete:`), `@PreRemove`, the invariants | Run as before: the delete is still JPA's remove (Hibernate `@SQLDelete`), or the MyBatis adapter's `beforeDelete`; in layered (since 3.1) the CoreService's `checkDeletable` runs before the delete |
| Sign-in (`@login`, `authenticate`) | A deleted row signs in no more |
| The field | Read-only: a request (`"discontinuedAt": "..."` in a create or update) never writes it, the TypeScript field metadata says `readOnly: true`, the search DTO does not have it |

- **The type**: `timestamp` or `datetime`. One field per entity; it may be inherited from an `@abstract` parent (`@extend`).
- **Members are kept too**: when a delete would remove other rows outright with it - the members of its aggregate, a relation with
  `@cascade` or `orphanRemoval` - those entities must be `@deleted` as well. Otherwise the build stops:
  `Order @deleted keeps its rows, but a delete would remove lines (OrderLine) outright with it - mark that entity @deleted too.`
  A delete of a ticket then keeps the ticket and its entries (Kotlin sample `ticket.yml`).
- JPA (Java, Kotlin, Spring Boot 3 and 4; the `@SQLRestriction` it writes is Hibernate 6.3's, so Spring Boot 3.2 or later - the build does not check the version) and MyBatis (layered, DDD, hexagonal). Checked over HTTP and in the table on the pet store
  (Hibernate 7), `elasticore-template-mybatis`, `elasticore-template-ddd-mybatis` (H2, Oracle, PostgreSQL, SQL Server) and
  `elasticore-template-kt`.

**Not supported yet** (stated rather than half done):
- `mapping: xml` with JPA on Spring Boot 3 - the build stops: Hibernate 6 reads `<sql-delete>` in orm.xml and does not apply it. On Spring Boot 4
  (Hibernate 7) it works: orm.xml is then written in Hibernate's schema (`mapping-7.0`), with `<sql-delete>` and `<sql-restriction>`.
- Taking a deleted row back (restore) is not generated. `UPDATE <table> SET <column> = NULL WHERE <key> = ?` in a declared query
  (`repository.yml`) does it.
- A query you declare yourself (`repository.yml` `@query` or a derived finder, a dbms port, native SQL) is not changed: add `<column> IS NULL` there.
- A unique column keeps the deleted row's value, so a new row cannot take it.
- A composite key, a `@rollup` entity, a single-table hierarchy (`@discriminator`), `@deleted` on a subclass of an `@abstract(entity)` only and a `@deleted` inherited from a parent with a table
  of its own (other than an `@abstract(entity)` root) stop the build. Under JPA, an entity whose key the request gives needs a version (`@jpa:Version`) - otherwise the build stops.
- The layered MyBatis service replaces a collection on update: the old live rows of `@deleted` members are removed outright then.

| Use case | YAML |
|---|---|
| A product taken off the catalog that orders still name | `discontinuedAt: timestamp @deleted` |
| A member who left, kept for the records | `withdrawnAt: datetime @deleted` |
| A category retired while products still point at it | `retiredAt: datetime @deleted` |

### @deleted in an @abstract(entity) hierarchy
> **Works in:** v3 (JPA), Kotlin; `@jpa:Inheritance` `JOINED` or `TABLE_PER_CLASS` · **Not in:** MyBatis (mode: mybatis) (an `@abstract(entity)` stops the build there); `@deleted` on a subclass only (stops the build)

Write the field on the root, or on an `@abstract` frame the root extends. Every subclass inherits it, and the root's
repository - the one that reads the whole hierarchy - leaves the deleted rows out:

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

Hibernate deletes a row from each table a class maps to, each with that class's own `@SQLDelete`, so the statements
are written where the tables are (pet store `refdata`, generated):

```java
// JOINED: the column is in the root's table. The root's statement writes the time; a subclass's leaves its own row as it is.
@SQLDelete(sql = "UPDATE ref_party SET left_at = CURRENT_TIMESTAMP WHERE party_id = ? AND version = ? AND left_at IS NULL")
public abstract class Party implements java.io.Serializable {
@SQLDelete(sql = "UPDATE ref_party SET left_at = left_at WHERE party_id = ?")
public class Person extends PersonBase {

// TABLE_PER_CLASS: the root has no table; each subclass's table has the column, and its statement writes it there.
@SQLDelete(sql = "UPDATE ref_color_tag SET retired_at = CURRENT_TIMESTAMP WHERE tag_id = ? AND retired_at IS NULL")
public class ColorTag extends ColorTagBase {
```

- `DELETE /api/refdata/party/{id}` keeps both rows of a person (`ref_party` with the time, `ref_person` as it was); `GET`,
  the search, `findAll` and `count` of `PartyRepository` no longer find it.
- A collection of the root's type (`tags: List<Tag> @OneToMany(mappedBy="note")`) gets `@SQLRestriction("retired_at IS NULL")`,
  and a delete that would remove such rows outright with it sees them as kept. Under JOINED hold the root's type
  (`List<Party>`): Hibernate tests the restriction on the element's own table, and a subclass's has no column - a
  `List<Person>` stops the build and says so.
- Hexagonal and DDD split a subclass into a generated base and a class that is yours. When the generator cannot merge
  the `@SQLDelete` line into your class (no base in `.elasticore/generated-base.zip`, or no ElastiCORE header), the build stops and
  names the line to add: without it a delete would remove the row.
- What holds for any entity holds here: a key the request gives needs a version (`@jpa:Version`), a composite key and
  `mapping: xml` on Spring Boot 3 stop the build.
- `@deleted` on a subclass only stops the build: `Status @deleted on a subclass of the @abstract(entity) Code is not supported - a read through Code would find kept and removed rows alike; declare it on Code.`
- A JOINED subclass's statement counts on the database reporting the rows it matched, as Hibernate's check of every
  update does; MySQL and MariaDB with `useAffectedRows=true` report changed rows only.
- Checked on the pet store (Hibernate 7: JOINED with a version, TABLE_PER_CLASS from a frame above the root, a collection)
  on H2, Oracle, PostgreSQL and SQL Server, and on `elasticore-template-kt` (Kotlin, Hibernate 6).

## @event - domain events (DDD rule set)
> **Works in:** ddd, hexagonal · **Not in:** layered (not generated)

It declares **what can happen** to an aggregate root. It works in a project that has the `ddd-event` rule
(included in the `ddd-springboot` / `hexagonal-springboot` bundles).

```yaml
  Order:
    meta: entity @root @expose(30) @event(Placed, Cancelled)
```

### What is generated

| Generated | Content |
|---|---|
| `OrderPlacedEvent`, `OrderCancelledEvent` | An immutable value that holds the root's identifier + the declared content + `occurredOn` (the time it happened) (Java: equals/hashCode/toString, Kotlin: data class) |
| `order.raisePlaced()`, `order.raiseCancelled()` | Raise methods added to the root |
| `@DomainEvents` / `@AfterDomainEventPublication` | Accessors that Spring Data reads at save time |

```java
// In the extension service that the developer owns
order.raiseCancelled();
orderRepository.save(order);   // it is published here
```

- It is published **when saved**. If the save fails, nothing is published.
- It is cleared after publishing, so it is **not published again** on the next save.
- An event holds the **identifier**, not the aggregate. If you passed the object, you could write another aggregate through a transaction that has
  already ended.
- The event object is created at publish time. This is because a newly inserted row has no
  identifier yet when the event is raised.

### Event content (payload)

Write **fields of the root** in the parentheses after the event name, and the event carries those values.

```yaml
  SalesOrder:
    meta: entity @root @event(Confirmed(totalAmount), Shipped(orderNo, shipWarehouse, totalAmount), Cancelled)
```

- The value is the value at the time you **called** `raiseShipped()` (not at save time). Only the identifier is filled at publish time.
- The receiver (a listener, an Outbox consumer) does not need to read the sales order again.
- What it can carry: columns, enums, value objects. References to other aggregates and collections are dropped after a DSL warning
  (carry another aggregate by its identifier column).

### Sending outside - Outbox

If you put `outbox: true` in `env.yml`, the event is written to the Outbox table in the same transaction,
and the generated Relay sends it after commit to the application's `OutboxPublisher` (Kafka etc.).
For details, see `ddd-outbox` in `elasticore-rule-guide.md`.

### When it happens is not generated

That an order can be cancelled is in the model, but **what counts as a cancellation** is not in the model.
A raise call put in by guesswork would fire even on a row that was simply edited. So the root
provides `raiseCancelled()`, and the domain decides where to call it.

### Constraints

| Item | Content |
|---|---|
| Target | Aggregate **roots** only. Declarations on members are ignored |
| Language | Java, Kotlin |
| Location | Set with `namespace.event`. If absent, the same package as the entity |
