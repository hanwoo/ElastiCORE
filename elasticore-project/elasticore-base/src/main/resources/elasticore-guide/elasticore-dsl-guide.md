# ElastiCORE YAML DSL Guide

## 1. YAML DSL Overview

The ElastiCORE DSL is a YAML-based domain model definition language.
You declare Entity, DTO, Enumeration, Repository and Transaction Port,
and Java or Kotlin code is generated at build time.
A section marked **Works in:** works only there; **Not in:** says what happens elsewhere - the build stops, a warning, or nothing is generated.

| Top-level key | Meaning | Chapter in this document |
|---|---|---|
| `entity:` | Entity | Chapter 2 |
| `dto:` | DTO | Chapter 4 |
| `enumeration:` | Enum | Chapter 5 |
| `repository:` | Repository query | Chapter 6 |
| `port:` | Transaction port | Chapter 7 |
| `domainService:` | Removed in 3.1 - a `@Service` of your own | Chapter 8 |
| `processManager:` | Removed in 3.1 - a listener of your own | Chapter 8 |
| `metrics:` | Business metrics (revenue = total excluding cancelled ...) | Chapter 2, "Business metrics" |

Inside an entity, `commands:` (business commands) and `states:` (lifecycle) sit at the same indentation as `fields:` (Chapter 2).

### 1.1 The syntax is six principles, and nothing else

It is a format that developers write by hand and reviewers read. When a new feature arrives, no shape outside the principles below is introduced.

| # | Principle | Example |
|---|---|---|
| 1 | **One line is one field** - that line decides storage, validation, search and exposure | `name: string(30)! @search(like)` |
| 2 | **Common things are symbols next to the type** | `(30)` length, `!` required, `(10.2)` precision |
| 3 | **Entity-level rules are one `meta:` line** | `meta: entity @root @editable @expose(20) @access(read=public)` |
| 4 | **There are defaults** - you write only what differs | `@expose(20)` alone gives create, read, search, paging and REST (update only on `@editable` roots and fields in the DDD bundle) |
| 5 | **A YAML section is a concept** | `entity`, `dto`, `enumeration`, `states`, `metrics`, `port` |
| 6 | **Text after `--` is a description** - the model is the documentation | `-- Sales unit (Large, Male Puppy ...)` |

Taking one line apart (`Item` of the pet store):

```yaml
unitCost:  money(10.2)!  @min(0.01, 'price must be positive')  @terms(price, 가격)
```

| Piece | Meaning |
|---|---|
| `unitCost` | Name |
| `money(10.2)` | Type and precision (10 digits in total, 2 after the decimal point) |
| `!` | Required |
| `@min(0.01, 'price must be positive')` | A rule and its message |
| `@terms(price, 가격)` | The words people use for this value (synonyms that BI and AI look for) |

What this one line generated (the actual generated output):

| Where | Generated |
|---|---|
| JPA entity | `@Column(name = "unit_cost", nullable = false, precision = 10, scale = 2)` + `Money` converter |
| Request DTO (400 validation) | `@NotNull` `@DecimalMin(value = "0.01", message = "price must be positive")` |
| TypeScript validation | `else if (value.unitCost != null && Number(value.unitCost) < 0.01) errors.unitCost = "price must be positive";` |
| Semantic model (Apache Ossie) | `unit_cost` field, `synonyms: ["price", "가격"]` |

Written by hand, the same fact is written four times in four places, and the build succeeds even if you miss one. Here, changing one line changes all four places together.

**New features have the same shape.** The syntax you have to learn does not grow with each feature.

| Feature | Shape | Example (pet store) |
|---|---|---|
| Lifecycle | One line `command: from -> to` | `ship: PLACED -> SHIPPED` |
| A state that can be deleted | One line in the same `states:` | `delete: CANCELLED` |
| Business metric | One line `name: expression @mark -- description` | `revenue: sum(PurchaseOrder.total) where status != CANCELLED @terms(sales, 매출액) -- Revenue ...` |
| Access and ownership | A mark on the `meta:` line | `@owner(customerId) @access(read=owner, create=user, cancel=owner)` |
| Event of another context | `context:RootEvent` | `on: [shop:OrderPlaced]` (a type of another domain is named simply: `Product`) |

When the DSL is wrong, the generator says **in one sentence** what is wrong and how to fix it
(`... names SHIPED, which OrderStatus does not have (it has PLACED, SHIPPED, CANCELLED)`). A person or an AI reads that sentence
and fixes it right away.

- File location: `src/main/resources/blueprint/{domain}/`
- File extension: `.yml`
- File layout: splitting by model type is recommended (entity.yml, dto.yml and so on)
- Build command: `./gradlew build` or `./gradlew elcore`
- Settings: `env.yml` (see elasticore-env-guide.md for details)

---

## 2. Defining an Entity

### Basic structure
```yaml
entity:
  EntityName:
    meta: entity [@annotations]
    fields:
      fieldName: fieldType [@annotations] -- comment
      fieldName: fieldType [@annotations] -- label | description  # extended form: "|" separates label and description
```

**How the `--` comment parser works**
- Simple form (`-- text`) -> generates an `@label(text)` annotation
- Extended form (`-- label | desc`) -> generates two annotations, `@label(label)` + `@desc(desc)`
- The text is taken as written, whatever it holds: `=`, `,` and parentheses are part of it, never parameters.
  `-- term in months (1 = to the same day of the next month, or its last day)` is that whole label.
- **YAML reads the line before the DSL does.** Two things in a label break it unless the whole value is quoted:
  - `": "` (a colon and a space) starts a mapping: the file does not load - `LOAD ERROR`, `mapping values are not allowed here`,
    and `the label of versionNo contains ': ' - quote the whole value or reword it`.
  - `" #"` (a space and a hash) starts a YAML comment: the label ends before it, silently (`-- price #2` is the label `price`).

  Quote the whole value, type and marks included: `versionNo: "int -- version: raised when the same kind is uploaded again"`.
  In single quotes an apostrophe is written twice: `owner: 'string(30)! -- owner''s name: as signed'`.

**Reading the comment string at runtime**
- `field.getDescription()` -> returns the `--` comment text (label first, falls back to desc if there is no label). Supported from `v2.2.260421-2+`
- `field.getAnnotationValue("label")`, `field.getAnnotationValue("desc")` -> read each annotation value directly (the existing way, still valid)

### A label in other languages (`@label(en=...)`)

> **Works in:** every mode, language and architecture the generator writes (JPA, MyBatis, MongoDB; Java, Kotlin) - it is model information.
> The label bundle is written by the v3 bundles for a domain that has an API (`@expose`); the `labels`, `XxxMeta` and
> `XxxLabels` of the TypeScript client by `ts-model`; the synonyms by `ossie-export` (an enumeration's codes: below).

The `--` text is the label in the domain's own language. Write the same label in other languages as `language=text`
in `@label` on the same line - on a field line and on a `meta:` line (entity, DTO, enumeration):

```yaml
entity:
  Item:
    meta: entity @root @expose(50) @label(en=Item for sale, ja=販売単位) -- 판매 단위
    fields:
      name:     string(30)!   @label(en=Name) -- 이름
      unitCost: money(10.2)!  @label(en=Unit cost, ja=単価, zh-TW=單價) -- 단가 | VAT 포함 판매가
```

- The key is a language tag: `en`, `ja`, `pt-BR`, `zh-TW`. It is read in one form - `pt_BR` and `PT-br` are `pt-BR`,
  the TypeScript key; the bundle file takes it with `_` (`_pt_BR`), the name a `ResourceBundle` looks for.
- A value runs to the next comma, spaces and apostrophes included (`en=Owner's name`); quote it when it holds a comma
  (`en="Cost, per unit"`). Several `@label(...)` on one line are one label.
- Only a `@label` you write is read this way, never the `--` text: `-- sum = price * qty` is the label
  `sum = price * qty`. A
  `@label(...)` with a key that is not a language tag (`@label(en=Unit cost, note=x)`) is read as in 2.x, and the build
  warns (`DSL_WARN`).
- Write only the languages you have. A field without `@label(...)` keeps its `--` label in every language.
- The `--` label and `| description` are read as before; `field.getAnnotationValue("label")` is still `단가`, and
  `field.getAnnotationValue("label.en")` is `Unit cost`. A rule reads all of them with `FieldSpec.labelTranslations()`
  and `EntitySpec.labelTranslations()` (language -> text).
- A domain with no translation generates exactly what it did before.

What it generates:

1. **The label bundle** - beside the message bundle (`i18n/<domain>-messages.properties`):
   ```properties
   # src/main/resources/i18n/petstore-labels.properties - every label, as the "--" text says it
   Item=판매 단위
   Item.name=이름
   Item.unitCost=단가
   # petstore-labels_en.properties, _ja, _zh_TW - the labels written in that language
   Item=Item for sale
   Item.name=Name
   Item.unitCost=Unit cost
   ```
   Keys: `Type` for a type's label, `Type.field` for a field's (entities, DTOs; an enumeration's own label),
   `Enum.CONSTANT` for an enumeration's constants when it has `label_en` columns (below). A label
   with no translation falls back to the default file, as a `ResourceBundle` does. Both are generated: change the DSL,
   not the files. Spring reads them as any bundle - add the basename to `spring.messages.basename`
   (`messages,i18n/petstore-labels`) and ask `MessageSource` for `Item.unitCost` in the request's `Locale`, for example
   for a server-rendered page or an export's column headers. Set `spring.messages.fallback-to-system-locale: false`
   too: with Spring Boot's default (`true`), a language with no file of its own gets the file of the server machine's
   language (English on an English server), not the `--` label.
2. **The TypeScript client** - each field's entry in `XxxFields` gets `labels`:
   ```ts
   unitCost: { label: "단가", labels: { en: "Unit cost", ja: "単価", "zh-TW": "單價" }, required: true },
   ```
   A screen shows `ItemFields.unitCost.labels.en`, and `label` for a language the field has no translation in.
   The type's own label is `XxxMeta` (the same `Xxx` as `XxxFields`), written only when the type has a `meta:` label - a
   DTO without one of its own takes its entity's; `labels` is `{}` when the label has no translation:
   ```ts
   export const ItemMeta: { label: string; labels: Record<string, string> } = { label: "판매 단위", labels: { en: "Item for sale", ja: "販売単位" } };
   ```
   It is not written when the file already imports or declares that name (a field of a type called `ItemMeta`).
3. **The Apache Ossie semantic model** - the translations are the field's (and the dataset's) `ai_context.synonyms`,
   after the `@terms` words, so a question in that language finds the same field. The `description` stays the `--` label.

Not translated, they stay in the domain's language: Javadoc, `@Schema(description)`, `@Comment`, the database column
comments and a check's default sentence (`"<label> is not in the expected form"`) - translate a response's sentences with
the message bundle (`elasticore-rule-guide.md`, "Error codes and languages"), whose lifecycle and invariant refusals name the
field, entity and state by these labels in the response's language; a screen in its own words reads `validateXxxCodes` (same section).

#### An enumeration's labels in other languages (`label_en` columns)

The constants of an enumeration (`SHIPPED: SHP, Shipped`) take no `@label`: the label in another language is a column
of the enumeration, named after its label column - `<label column>_<language>`:

```yaml
enumeration:
  OrderStatus:
    meta: enum @db(code) @json(code)
    fields:
      code:       string(3) @code
      name:       string(30)
      name_en:    string(30)
      name_zh_TW: string(30)
    enum:
      PENDING: PEN, 대기, Pending, 待處理
      SHIPPED: SHP, 배송, Shipped
```

- The label column is the one `XxxLabel` of the TypeScript client shows: the field marked `@label` (a `--` comment on
  an enumeration field is one), else the first named `label`, `name`, `desc`, `description` or `title`.
- A text column in snake form whose suffix starts with a two-letter ISO 639-1 language: `name_en`, `name_ja`,
  `name_pt_BR` (`pt-BR`). `nameEn`, `name_kor`, `name_old` and a number column (`name_no: int`) are ordinary columns.
  A text `name_id` is Indonesian and `name_no` Norwegian - name such a column otherwise. Beside a translation column, a
  text column whose suffix is not a language (`name_kor` beside `name_en`) is ordinary, and the build warns (`DSL_WARN`).
- A line that leaves a column out (`SHIPPED` has no `zh-TW` above) has no label in that language: show the label column.
  The columns stay columns of the enumeration - the Java and Kotlin enums get them as properties.
- The TypeScript client gets `OrderStatusLabels` beside `OrderStatusLabel`, which is unchanged, by the same keys:
  ```ts
  export const OrderStatusLabels: Record<OrderStatus, Record<string, string>> = {
      [OrderStatus.PENDING]: { en: "Pending", "zh-TW": "待處理" },
      [OrderStatus.SHIPPED]: { en: "Shipped" },
  };
  ```
- The label bundle gets `OrderStatus.PENDING` - the constant's name, not the stored code `PEN` - with the label column in
  the default file and each translation in its language's file. Such columns alone are reason to write the bundle.
- The Apache Ossie export (`ossie-export`) gives each code its labels, in language name order after the label:
  `ai_context: "Codes: PEN = 대기 (en: Pending, zh-TW: 待處理), SHP = 배송 (en: Shipped)"` (the `instructions` with
  `@terms`), and beside `codes` in the field's `ELASTICORE` extension, as data:
  `"code_labels": {"PEN": {"en": "Pending", "zh-TW": "待處理"}, "SHP": {"en": "Shipped"}}`. Its label column is the
  first field named `label`, `name` or `desc`, as for `codes`.
- The lifecycle refusals name a state by these columns (`elasticore-rule-guide.md`).
- An enumeration without such a column generates exactly what it did before.

### Meta annotations
| Annotation | Description |
|-----------|------|
| `@abstract` | Abstract entity (for inheritance only, no table is created) |
| `@abstract(entity)` | Abstract `@Entity`, the root of a hierarchy: one repository and one service read its subclasses together, with no create |
| `@extend(Parent)` | Inherits a parent entity |
| `@expose(n)` | Generates REST Controller + Service + SearchDTO. n = page size |
| `@service(n)` | Generates Service + SearchDTO (no Controller). n = page size |
| `@repository` | Generates only the Repository and the domain helper's getter (`helper.getXxx()`), no Service and no API - for a table code of your own reads and writes (3.0 JPA, from 3.0.261113-rc13) |
| `@pageable` | Paging support |
| `@audited` | Subject to JPA Envers auditing |
| `@dto` | Marks that a DTO can be generated |
| `@embeddable` | JPA Embeddable type |
| `@table(name)` | Sets the table name directly |
| `@schema(name)` | Sets the DB schema. Generates `@Table(schema="name")`. Since: 2.1.260409 |
| `@java(fullClass)` | Sets the FQCN of the generated Java class |
| `@Index(name="idx", columnList="col1,col2")` | Defines a table index |

#### Meta annotations of the DDD rule sets

The annotations below work only in projects that select a `ddd-springboot` / `hexagonal-springboot` family bundle.
For parameters and examples of generated output, see `elasticore-annotation-guide.md`.

| Annotation | One-line meaning |
|-----------|---------|
| `@root` | This entity is an aggregate root (required only on a root that is held in the list of another root) |
| `@aggregate(Root)` | This entity is a member of that root (usually unnecessary - inferred from the `@OneToMany` list of the `@root`) |
| `@event(A, B)` | What can happen to the root. Generates the event classes + the methods that raise them |
| `@invariant(condition, 'message')` | What the root always keeps true. Checked when a row is written |
| `@factory(name)` | The place that creates a valid aggregate (generate-once) |
| `@behavior` | On a field, it cannot be sent in a request and changes only through business methods. (A root is split into `XxxBase` + `Xxx` even if you do not write it. On an `@editable` root or member that is not split, it only warns - use `@readonly` there) |
| `@specification` | Removed in 3.1 - write a static `Predicate` of your own (annotation guide, `@specification`) |

The condition syntax of `@invariant` is limited to **fields, comparisons and literals**
(`items.size > 0`, `totalAmount > 100`, `notes notNull`, `items notEmpty`).
`>=`, `<=`, `==` and `!=` compare; a single `=` and `:` cannot be used - the DSL annotation parser and
YAML read each of them differently. The annotation guide explains the reasons in detail.

### Field annotations
| Annotation | Description |
|-----------|------|
| `@id` | Primary key |
| `@sequence` | Auto-increment sequence |
| `@genid` | Custom ID generator |
| `@GeneratedValue` | JPA generated value |
| `@length(n)` | Maximum string length |
| `@default(value)` | Default value |
| `@search(like\|eq\|between\|in\|isnull)` | Search condition (see annotation-guide). `isnull` searches for empty values - search property `<field>Empty: Boolean` (v3 bundles). `words:a, b.c` (no space after the colon) - one search box over several fields (annotation-guide 4.2.2) |
| `@updatable(false)` | Field that cannot be updated |
| `@readonly` / `@noinput` | Field decided by the server: it goes out in the response and is not accepted from the request. v3 bundles also do not write it from DTO -> entity in the mapper and drop `@NotNull`/`@NotBlank` from the DTO (annotation-guide §2.2) |
| `@ref(path)` | Refers to another field |
| `@dtype(type)` | Sets the DTO conversion type |
| `@cascade(ALL\|PERSIST\|MERGE\|REMOVE)` | Relation cascade |
| `@OneToMany(mappedBy="field")` | The other side's field that holds the key. schema.yml shows it as `@relation(mappedBy="field")`, which the DSL does not read |
| `@fetchjoin` | Applies JOIN FETCH automatically (prevents N+1) |
| `@notaudited` | Excluded from auditing |
| `@Column(name="col", length=n)` | JPA column mapping |
| `@env:annotationName` | Refers to an annotation defined in env.yml |

### Relation annotations

A field of an Entity type gets **`@ManyToOne` applied automatically by default**. You specify `@OneToOne` and `@ManyToMany` explicitly only when you use them.

```yaml
fields:
  parent: ParentEntity                          # @ManyToOne applied automatically (can be omitted)
  parent: ParentEntity @ManyToOne               # same as above (explicit)
  children: List<Child> @OneToMany(mappedBy="parent")
  profile: Profile @OneToOne
  tags: List<Tag> @ManyToMany
```

#### Setting the FK column name

Using `@column` (or `@col`) on an entity reference field generates `@JoinColumn(name=...)`. If you do not set it, the JPA default rule (field name + `_id`) applies.

```yaml
fields:
  comment: Comment                              # JPA default: comment_id
  comment: Comment @column(parent_comment_id)   # @JoinColumn(name="parent_comment_id")
  comment: Comment! @col(parent_comment_id)     # @JoinColumn(name="parent_comment_id", nullable=false)
```

For a relation marked `!`, the **FK id field is required** in the automatically generated DTOs (`@expose`/`@service`). A save request sends this field.
The name is `field name + target @id` (`post: Post!`, key `postId` -> `postPostId`; if the key is `id`, `topic: Topic!` -> `topicId`).
The nested DTO for responses (`post`) is optional in the request. This applies to v3, Kotlin and TypeScript output (from 3.0.261022-rc1); 2.x and
the `jpa-springboot` compatible output still put `@NotNull` on the nested DTO as before -
`elasticore-annotation-guide.md` "Required relation (`!`): a save request sends the FK id field".

### Entity example
```yaml
entity:
  AuditEntity:
    meta: entity @abstract
    fields:
      createdBy: string(20) @updatable(false) @jpa:org.springframework.data.annotation.CreatedBy
      createDate: datetime @updatable(false) @jpa:org.springframework.data.annotation.CreatedDate
      lastModifiedBy: string(20) @jpa:org.springframework.data.annotation.LastModifiedBy
      lastModifiedDate: datetime @jpa:org.springframework.data.annotation.LastModifiedDate

  Board:
    meta: entity @expose(50) @extend(AuditEntity) @Index(name="idx_board_type", columnList="board_type")
    fields:
      bid: long @id @sequence -- Board ID
      name: string(100)! @search(like) -- Board name
      boardType: BoardType -- Board type enum
      articles: List<Article> @dtype(List<ArticleDTO>) @OneToMany(mappedBy="board")

  Article:
    meta: entity @expose(50) @extend(AuditEntity)
    fields:
      aid: string @id @genid -- Article ID
      title: string(200)! @search(like) -- Title
      content: text -- Body
      price: bigdecimal(10.2) @search(between) -- Price (precision 10, scale 2)
      board: Board @fetchjoin -- Parent board (@ManyToOne applied automatically)
```

### Business commands (`commands:`) - DDD bundle
> **Works in:** ddd, hexagonal · **Not in:** layered (warning, not generated)

CRUD is "change these fields"; a domain is asked "confirm this sales order". On an entity,
if you write `commands:`, each command is generated as **one path, from the endpoint to the rule**.

```yaml
SalesOrder:
  meta: entity @root @expose(20)
  fields:
    orderId: string(36) @id @genid
    status: OrderStatus @behavior
  commands:
    confirm:                     # no parameters
    ship:                        # parameters are written like fields (validation annotations too)
      warehouse: string(20)!
    cancel:
```

| Generated | Content | Kind of file |
|---|---|---|
| `POST /api/erp/salesOrder/{orderId}/ship` | Controller method (a camelCase command becomes a kebab-case path: `shipPartially` -> `/ship-partially`) | Generated in a new controller |
| `SalesOrderShipCommand` | Request DTO of a command that has parameters (`@NotNull`, `@Size` and so on) | Regenerated |
| `SalesOrderUseCase.ship(orderId, command)` | Inbound port | Regenerated |
| `SalesOrderCoreService.ship(...)` | Load -> `entity.ship(warehouse)` -> save, transaction | Regenerated |
| `SalesOrderBase`: `abstract void ship(String warehouse)` | The promise, kept by the behavior class | Regenerated |
| `SalesOrder.ship(String)` | The rule - a skeleton that throws an exception (500) until you write it; a command added later gets one too, merged into an edited class (a class the merge does not reach gets none: a compile error) | Developer-owned |

- The rule is not generated. You write the state check, the value change and the event raising directly in `SalesOrder`.
- If a command needs something outside the aggregate (a domain service or another port, such as deducting stock), override `ship(orderId, command)` in the extension service
  (`SalesOrderService`).
- Parameters are **values**. Take another aggregate by its identifier (`itemCode: string(20)`) and load it in the service
  - an entity-type parameter is a DSL warning.
- A command is generated only on a root that has a behavior class (= a single-key root that is not `@editable`). Anywhere else it is ignored after a DSL warning.
  In layered too, from 3.0.261125 (before, without a word): `... declares commands: (ddd-command), which the selected rules do not enforce ...
  The commands are not served, and the TypeScript client offers none.` The TypeScript client writes a command's function only where the
  server serves it (before, a layered or `@editable` root's client called an endpoint that does not exist: 404).
  Since 3.1 a layered entity's **moves of `states:`** are commands of its CoreService ("Lifecycle", 9. In layered); a command that
  is no move, or a move `commands:` gives parameters, is still said and not served.
- A **root with no `@editable` field at all** does not get PUT (`update`, `batchUpdate`): its API is
  create, read, delete and commands.

### Lifecycle (`states:`)
> **Works in:** ddd, hexagonal (in the behavior class); layered since 3.1 (in the CoreService, the moves only - 9.); JPA, MyBatis,
> MongoDB (layered); Java, Kotlin · **Not in:** an `@editable` root under ddd or hexagonal (warning)

A **rule that a state changes only from
here to there** - "an order starts as PLACED, becomes SHIPPED when shipped and CANCELLED when cancelled" - is written in the DSL instead of in code. The bodies of the command methods (`ship()`, `cancel()`) are generated too, so
there is nothing to write by hand in the behavior class.

In layered (since 3.1) the same `states:` is written in the entity's CoreService rather than in a behavior class: the entity stays
plain data, and each move is a command with a hook of its own - see 9. Under ddd or hexagonal, a lifecycle on an `@editable` root
(no behavior class) is said (since 3.0.261125):
`[Product] Device states.status: the commands approve, reject, revoke are written only for a root with a behaviour class (a root that is
not @editable, with architecture = 'ddd' or 'hexagonal'); Device gets its initial state only.`

#### 1. How the three places connect

```yaml
enumeration:
  OrderStatus:                         # (1) list of states = the constant names of the enum
    meta: enum @db(code) @json(code)
    fields:
      code:  string(3) @code
      label: string(20)
    enum:
      PLACED:    PLC, Placed
      SHIPPED:   SHP, Shipped
      CANCELLED: CAN, Cancelled

entity:
  PurchaseOrder:
    meta: entity @root @expose(20) @event(Placed(total), Shipped, Cancelled)
    fields:
      orderId: string(36) @id @genid
      status:  OrderStatus             # (2) the field that holds the state. Its type is the enum of (1)
    states:
      status:                          # (3) key = the "field name" of (2)
        initial: PLACED                #     the starting state of a new order (reserved word initial)
        ship:    PLACED -> SHIPPED     #     command name: start state -> end state
        cancel:  PLACED -> CANCELLED
```

- **Which field's lifecycle**: the key directly under `states:` (`status`) is the **field name**.
  It is not the type name (`OrderStatus`). So there is no confusion even when two fields use the same enum.
- **Where state names come from**: they are the **constant names** (`PLACED`) of the enum that is the type of that field.
  They are not the DB/JSON code values (`PLC`). If you use a name the enum does not have, the build warns and the whole lifecycle is dropped
  (see the "Build warnings" table below).
- **Every key other than `initial` is a command.** If you write `ship:`, you get a `ship()` command and
  `POST /api/.../{id}/ship`. You do not need to list it in `commands:`
  (write the same name in `commands:` only when the command needs parameters).

#### 2. As a picture

```
          ship
  PLACED ------> SHIPPED      (end)
     |
     |  cancel
     +---------> CANCELLED    (end)
```

- **A state with no outgoing arrow is an end (final) state.** In the example above, `SHIPPED` and `CANCELLED` accept
  no command. For example, sending `cancel` to a shipped order returns 409 (conflict with the current state):
  `PurchaseOrder cannot cancel when status is SHIPPED; it must be [PLACED]` (Kotlin: `... it must be PLACED`)
- If you need a step after SHIPPED, add a state to the enum and one more command line:

```yaml
    enum:
      PLACED:    PLC, Placed
      SHIPPED:   SHP, Shipped
      DELIVERED: DLV, Delivered      # added
      CANCELLED: CAN, Cancelled
  ...
    states:
      status:
        initial: PLACED
        ship:    PLACED -> SHIPPED
        deliver: SHIPPED -> DELIVERED          # the way out of SHIPPED
        cancel:  PLACED, SHIPPED -> CANCELLED  # several start states are separated by commas
```

- The comment of the generated `XxxBase` class keeps this picture as text too (so you can read it without opening the DSL):

```java
/**
 * Moves status to the next state, or refuses: the command was given in a state it does not start in.
 *
 * Lifecycle of status (OrderStatus), from the DSL's states:
 *   start:  PLACED
 *   ship:   PLACED -> SHIPPED
 *   cancel: PLACED -> CANCELLED
 *   end:    SHIPPED, CANCELLED - no command leaves them
 */
```

  If the enum has a state that no command can reach, an `unused: ... - no command moves a row there`
  line is added (check whether it is a state that is entered only by, for example, a data migration).

#### 3. What is generated

| Generated | Content |
|---|---|
| `private OrderStatus status = OrderStatus.PLACED` | The start state. Without `initial`, the state of a new row is empty (null) and no command can pass |
| `PurchaseOrderBase.ship()` | Check the current state -> move -> `raiseShipped()` (when there is an `@event` with the same name as the end state). If the state is not a start state, **409** |
| `PurchaseOrderBase.canShip()` | Whether this command can be done now (`status == PLACED`) |
| `commands:` entry, endpoint, use case, service | Same as `commands:` (`POST /{id}/ship`) |
| TypeScript `PurchaseOrderApi.canShip(dto)` | To decide whether the screen shows a "Ship" button |
| `status` of the DTO | **Read-only**. Putting `"status": "SHP"` in a create or update request is ignored - the state changes only through commands |

#### 4. When the move needs more work

The generated code does the move itself; you override extra work (such as recording a shipping number) in the behavior class. A command parameter named as a field of the entity, of the same type (`reject: rejectReason: string(500)!` beside the field `rejectReason`), is stored by the move itself, from 3.0.261117-rc17 - except a `@password`, `@writeonly` or `@nooutput` field: a parameter named as one (the `password` a withdrawal asks for to confirm) is never stored by the move, so a password is not saved as it came, unhashed; a command that sets a new password hashes it through `PasswordHasher` and stores it in your own code. For any other parameter, and for these, the build warns that the move does not keep it:

```java
public class PurchaseOrder extends PurchaseOrderBase {
    @Override
    public void ship() {
        // checks to make before the move go here
        super.ship();               // state check + move + event
        // work to do after the move
    }
}
```

#### 5. When there are several state fields (one command changes several lifecycles)

When there are **two or more enum fields**, such as an order state and a payment state, write a separate lifecycle for each field under `states:`.
Each lifecycle moves independently, and **if the same command name is in two lifecycles, that command changes both together.**

```yaml
enumeration:
  ShipmentStatus:
    enum:
      READY:     RDY, Ready
      SENT:      SNT, Sent
      CANCELLED: CAN, Cancelled
  FeeStatus:
    enum:
      DUE:      DUE, Due
      PAID:     PAD, Paid
      REFUNDED: REF, Refunded

entity:
  Shipment:
    meta: entity @root @expose(20) @event(Sent, Cancelled, Refunded)
    fields:
      shipmentId: string(36) @id @genid
      status:     ShipmentStatus
      fee:        FeeStatus
    states:
      status:                       # lifecycle 1: shipment
        initial: READY
        send:    READY -> SENT
        cancel:  READY -> CANCELLED
      fee:                          # lifecycle 2: shipping fee
        initial: DUE
        pay:     DUE -> PAID
        cancel:  PAID -> REFUNDED   # the same command cancel: changes both lifecycles together
```

| Command | Fields it changes | When it can be done (`canX()`) |
|---|---|---|
| `send()` | `status` only | `status == READY` |
| `pay()` | `fee` only | `fee == DUE` |
| `cancel()` | `status` **and** `fee` | `status == READY` **and** `fee == PAID` |

The generated `cancel()`:

```java
public void cancel() {
    requireStatus("cancel", ShipmentStatus.READY);   // 1) check all lifecycles first
    requireFee("cancel", FeeStatus.PAID);
    this.status = ShipmentStatus.CANCELLED;          // 2) move together only if all pass
    this.fee = FeeStatus.REFUNDED;
    raiseCancelled();                                // 3) publish the @event with the same name for each end state
    raiseRefunded();
}
```

- **All or nothing**: if any one is not in a start state, the command is refused (409) and **no field changes.**
  Example: cancelling a shipment whose fee is unpaid (`DUE`) gives `Shipment cannot cancel when fee is DUE; it must be [PAID]`,
  and `status` stays `READY`.
- TypeScript `ShipmentApi.canCancel(dto)` also checks both conditions.
- The lifecycle comment of the generated class marks the fields that change together, as in `cancel: READY -> CANCELLED  (with fee)`.
- If either of the two lifecycles is wrong (for example, a state the enum does not have), that command is not generated and stays an abstract method.

**What this syntax cannot do** (write it as an override in the behavior class):
- A case where **the end state differs by state within one lifecycle**, such as "refund if the fee was paid, leave it as is and cancel if not"
  (`PAID -> REFUNDED` and `DUE -> DUE` in one command). In this case, remove `cancel` from the `fee` side, override
  `cancel()` in `Shipment`, and handle `fee` yourself after `super.cancel()`.
- Changing the state of another aggregate together (for example, restoring stock when an order is cancelled) - you write only the rules inside one aggregate.
  Handle such flows by receiving the domain event (`@event`).

#### 6. Deletable states (`delete:`)

If you write `delete:` in a lifecycle, a row can be deleted **only in that state**. `delete` is not a command but a list of states
(no endpoint such as `POST /{id}/delete` is created).

```yaml
    states:
      status:
        initial: PLACED
        ship:    PLACED -> SHIPPED
        cancel:  PLACED -> CANCELLED
        delete:  CANCELLED          # only a cancelled order can be deleted (for several: CANCELLED, LOST or [CANCELLED, LOST])
```

| Generated | Content |
|---|---|
| `PurchaseOrderBase.canDelete()` | Whether it can be deleted now (`status == CANCELLED`) |
| `PurchaseOrderBase.checkDeletable()` | In any other state, **409** (`state.PurchaseOrder.status.delete`), and the row stays. It is called by JPA `@PreRemove`, so it applies to **every delete path**: delete by id, conditional delete, cascade and so on |
| TypeScript `canDelete(dto)` | For showing the delete button, same condition |

In the Pet Store (`ShopFlowTest.onlyACancelledOrderIsDeleted`):

```http
DELETE /api/petstore/purchaseOrder/{shipped order}
HTTP/1.1 409
{ "code": "state.PurchaseOrder.status.delete",
  "detail": "PurchaseOrder cannot be deleted when Order status is SHIPPED; it must be [CANCELLED]" }
```

- With several state fields, the row is deleted only if **all** of them are in an allowed state (`canDelete()` is an AND). Example: a ticket only when `status: CLOSED` and
  `billing: UNBILLED, VOID` (Kotlin sample `ticket.yml`).
- Without `delete:`, deletion is unrelated to the lifecycle (as before). `delete: []` means it cannot be deleted in any state.
  Who may delete is decided by `@access(delete=admin)`.
- `delete` is now a reserved word of the lifecycle (a model that used `delete: A -> B` as a command before must rename it - a warning is shown).
- It is generated on a root that has a behavior class (a split root), and in layered in the CoreService (9.). An `@editable` root
  under ddd or hexagonal is not split: there is a DSL warning and no check.
- Because it is a JPA callback, it is not applied to JPQL bulk delete (`DELETE FROM ...`), native SQL or the DB's `ON DELETE CASCADE`.
- If the root has invariants (`@invariant`, `@min` and so on), JPA allows only one `@PreRemove` per class, so the check is
  called first inside the invariant side's `markBeingRemoved()`. The behavior is the same.

#### 7. When a state was entered (`@stamp`)
> **Works in:** ddd, hexagonal; layered since 3.1 (the CoreService's command writes it - 9.) · **Not in:** an `@editable` root
> under ddd or hexagonal (warning)

"When was it sent?", "when was it cancelled?" - write the state on a time field, and the command that moves the row into that
state records the time. Since: 3.0 (3.0.261106-rc11)

```yaml
    fields:
      status:      ShipmentStatus
      fee:         FeeStatus
      sentAt:      timestamp @stamp(SENT)          # send records it
      cancelledAt: datetime @stamp(CANCELLED)
      refundedOn:  date @stamp(fee.REFUNDED)       # the lifecycle's field, then the state
    states:
      status:
        initial: READY
        send:    READY -> SENT
        cancel:  READY -> CANCELLED
      fee:
        initial: DUE
        pay:     DUE -> PAID
        cancel:  PAID -> REFUNDED
```

Generated (`ShipmentBase`, from `elasticore-template-ddd`):

```java
public void send() {
    moveStatus("send", ShipmentStatus.SENT, ShipmentStatus.READY);
    this.sentAt = java.time.Instant.now();
    raiseSent();
}

public void cancel() {
    requireStatus("cancel", ShipmentStatus.READY);
    requireFee("cancel", FeeStatus.PAID);
    this.status = ShipmentStatus.CANCELLED;
    this.cancelledAt = java.time.LocalDateTime.now();
    this.fee = FeeStatus.REFUNDED;
    this.refundedOn = java.time.LocalDate.now();
    raiseCancelled();
    raiseRefunded();
}
```

- **The state, not the command**: whichever command moves the row there records it (a ticket closed by `close` or by `cancel` -
  Kotlin sample `ticket.yml`). A row that enters the state again gets the new time: the field holds the last entry.
- **Which lifecycle**: a state name alone is enough when one lifecycle has it. When two have it (both enums have `CANCELLED`),
  write the field first: `@stamp(status.CANCELLED)`.
- **Several states**: `@stamp(CANCELLED, LOST)` records whichever of them the row enters.
- **The type**: `timestamp` -> `Instant.now()`, `datetime` -> `LocalDateTime.now()`, `date` -> `LocalDate.now()`.
- **Read only**: like the state field, a request cannot write it - `"sentAt": "2000-01-01T00:00:00Z"` in a create or update is ignored,
  and the TypeScript field metadata says `readOnly: true`.
- **A refused command records nothing**: the time is written after every check passed, together with the move.
- JPA and MyBatis alike (`ddd-mybatis-springboot`, `hexagonal-mybatis-springboot`): the line is in the entity's command, and the
  adapter's UPDATE stores it. Java and Kotlin.
- The time a row is made is not a stamp: the initial state is entered by no command. Use `createdAt: timestamp @default(now)`.
- Generated where the rest of the lifecycle is: on a root with a behavior class (a split root), and in layered by the CoreService's
  command (9.). On an `@editable` root under ddd or hexagonal there is a warning, and the field stays an ordinary writable one.
- **Inherited fields**: a `@stamp` on an `@abstract` parent is stamped by each split root that `@extend`s it, with that root's lifecycle.
- **A `@stamp` that cannot be written stops the build** on a split root (the table below), with the reason: the field is the
  lifecycle's, so left out it would be a column nothing ever writes.

| Use case | YAML |
|---|---|
| Shipping and delivery times | `shippedAt: timestamp @stamp(SHIPPED)`, `deliveredAt: timestamp @stamp(DELIVERED)` |
| Approval date of a document | `approvedOn: date @stamp(APPROVED)` |
| When a ticket was closed, however it was closed | `closedAt: timestamp @stamp(CLOSED, CANCELLED)` |

#### 8. Build warnings (when a lifecycle is dropped)

| Warning | Cause | Result |
|---|---|---|
| `states.status names SHIPED, which OrderStatus does not have (it has PLACED, SHIPPED, CANCELLED)` | A state name the enum does not have (a typo, using the code value `SHP` and so on) | Lifecycle omitted. The command stays an abstract method |
| `states names status, which PurchaseOrder has no field for` | A key under `states:` is not a field name (such as when you wrote the type name) | Lifecycle omitted |
| `states names status, which is not an enum of the model` | The field type is not an enum (`string` and so on) | Lifecycle omitted |
| `states.status.ship: '...' is not FROM -> TO` | There is no `->` | Only that move is omitted |
| `states.status.delete: '...' is not a list of states` | `delete:` has `->` or is empty | Delete check omitted |
| `has @default and states.status.initial` | The state field also has `@default` | `initial` wins |
| `still has the stub that throws` | A behavior class made earlier still has the skeleton that throws an exception, and it overrides the move | Delete the skeleton |
| `@stamp names SENTT, which no lifecycle of Shipment has` | A state no lifecycle of the entity has (a typo, the code value) | **Build fails** |
| `@stamp names CANCELLED, which status and fee both have` | Two lifecycles have the state | **Build fails** - write `@stamp(status.CANCELLED)` |
| `@stamp names READY, which no move of states.status enters` | Only the initial state, or a state no command reaches | **Build fails** - for when a row is made, `@default(now)` |
| `@stamp is String, not a time` | The field is not a `date`, `datetime` or `timestamp` | **Build fails** |
| `@stamp: written only for a root with a behaviour class` | `@editable` root (ddd, hexagonal) | Not stamped; the field stays writable |
| `commands: gives it parameters - a command with parameters is written for architecture = 'ddd' or 'hexagonal' only` | Layered: `commands:` gives a move parameters | That move is not written (no endpoint, no check); the others are |
| `has no service to write them in (@expose or @service)` | Layered: the entity has no CoreService | Initial state only |
| `is @readonly, and no command changes it` | Layered: a `@readonly` entity | Initial state only |
| `a command names its row by a single key` | Layered: a composite key | Initial state only |
| `has no states:; it is stamped only by an entity that extends` | Layered: a `@stamp` on an entity without `states:` | Stamped only by an entity that `@extend`s it and moves into the state |

Warnings are collected under `[elcore3] DSL validation warnings:` at the end of the `elcore3` output. The build does not stop, so
be sure to check this list after generation. If a lifecycle is dropped, the command goes back to an abstract method, and the behavior class gets the
skeleton that throws again (merged into an edited one): the project builds, and the command answers 500 until you fix the lifecycle or write the rule.
A behavior class the merge does not reach (`KEPT(yours ...)`, `SKIP(user-owned)`, `merge = false`) gets no skeleton, and the compiler names the missing method.

#### 9. In layered: the lifecycle in the CoreService
> **Works in:** layered since 3.1 - JPA, MyBatis, MongoDB; Java, Kotlin · **Not in:** a move `commands:` gives parameters (warning)

Many teams keep layered on purpose: controller, service, repository, and the entity plain data. The same `states:` is written
there in the **CoreService**, where such a team looks for the rule - no behavior class, no new DSL word. Declaring `states:`
is the opt-in: a layered entity without it generates what it did.

```yaml
Device:
  meta: entity @root @expose(20) @access(read=user, create=user, update=user, approve=admin)
  fields:
    deviceId:   long @id @sequence
    status:     DeviceStatus
    approvedAt: timestamp @stamp(APPROVED)
  states:
    status:
      initial: REQUESTED
      approve: REQUESTED -> APPROVED
      revoke:  REQUESTED, APPROVED -> REVOKED
      delete:  REVOKED
```

| Generated | Content |
|---|---|
| `private DeviceStatus status = DeviceStatus.REQUESTED` | The start state, on the entity |
| `DeviceCoreService.approve(deviceId)` | Load (404) -> `accessWrite(entity, "approve")` -> `requireStatus(...)` (409 `state.Device.status.approve`) -> move -> `@stamp` times -> `onApprove(entity)` -> save, in one transaction |
| `protected void onApprove(Device entity)` | Empty. Override it in `DeviceService` (yours) for more work: it runs after the move and before the save, and what it throws refuses the command - nothing is saved |
| `POST /api/{domain}/device/{deviceId}/approve` | The controller method (added to a controller you edited, as any new endpoint is) |
| `checkDeletable(entity)` | `delete:` - 409 `state.Device.status.delete` before a delete by id, by key (`POST /delete`) and by search: every row a search found is checked before any is deleted |
| DTO `status`, `approvedAt` | **Read-only**: a create or update that sends them leaves them as they are (`@JsonProperty(READ_ONLY)`, the mapper does not write them), so no update skips a move |
| TypeScript `canApprove(dto)`, `approve(deviceId)`, `canDelete(dto)` | As for ddd; the stamp and the state are `readOnly: true` in `DeviceFields` |
| `GET /schema/info` (`schemaInfo: model`) | `actions.operations` lists `approve` and `delete` with `["state"]`, as for ddd |

Generated (`DeviceCoreService`, JPA Java):

```java
@Transactional
public DeviceDTO approve(Long deviceId) {
    Device entity = helper.getDevice().findById(deviceId)
            .orElseThrow(() -> new EntityNotFoundException("Device " + deviceId + " not found"));
    accessWrite(entity, "approve");
    try {
        requireStatus(entity, "approve", DeviceStatus.REQUESTED);
        entity.setStatus(DeviceStatus.APPROVED);
        entity.setApprovedAt(java.time.Instant.now());
        onApprove(entity);
        return PetMapper.toDTO(helper.getDevice().save(entity));
    } catch (RuntimeException refused) {
        throw io.elasticore.springboot3.entity.RefusedWrite.discard(helper.getEntityManager(), entity, refused);
    }
}

/** Called by approve once the Device has moved, before it is saved. Empty; override it in DeviceService. */
protected void onApprove(Device entity) {
}
```

MyBatis saves with the service's `write(entity)` and reads the row back; MongoDB writes the document (no transaction: the hook
runs before the write, so a refusal leaves the document as it was). Kotlin writes the same as `open fun approve(deviceId: Long)`.

- **Who may give it**: `@access(approve=admin)`; an operation `@access` does not name takes `*`, else the administrator - as in ddd
  (and as `AccessPolicy` reads every operation). Without `@access` there is no check. The row's owner is compared as for an update (404).
- **Every form ddd takes**: several start states (`REQUESTED, APPROVED -> REVOKED`), one command of two lifecycles (each is checked
  before either moves), `@stamp(field.STATE)`, `@stamp(A, B)`, and an inherited `@stamp`, which the entity that extends the parent
  writes.
- **Moves only**: a move whose command `commands:` gives parameters is not written - the build says so; drop the parameters, or write
  the command in `DeviceService`. A command of `commands:` that is no move is said as before ("Business commands").
- **Said, initial state only**: an entity without a service (`@expose` or `@service`), a `@readonly` one, a composite key (the table
  in 8.).
- The update path does not check the state: it cannot change it.
- Only a plain layered bundle: one with a `ddd-*` or `hex-*` rule set added (`rules = ['ddd-state']`, `[jpa-springboot-kt, ddd-aggregate, ...]`) generates what it did before 3.1 - the initial state only (with `ddd-state`), and the warnings.
- Under ddd and hexagonal nothing changes: a root's lifecycle stays in its behavior class, and an `@editable` root keeps its warning.

---

### Business metrics (`metrics:`) and business terms (`@terms`)

"What is revenue?" and "Do cancelled orders count in the order count?" are core domain information, but if code, SQL and BI tools each define them separately, you get different
numbers. You write them in the DSL **once**, and when you export them as the `metrics` of the [Apache Ossie](https://github.com/apache/ossie) semantic model (`ossie-export`),
BI and AI tools use the same definition. No application code is generated (there is no query API).

```yaml
# model/metrics.yml (anywhere in the model files, top-level metrics:)
metrics:
  revenue:         sum(PurchaseOrder.total) where status != CANCELLED @terms(sales, 매출액) -- Revenue (excluding cancelled)
  orderCount:      count(PurchaseOrder) where status != CANCELLED -- Order count
  averageOrder:    revenue / orderCount @terms(AOV, 객단가) -- Average amount per order
  shippedOrders:   count(PurchaseOrder) where status = SHIPPED -- Shipped order count
  customerCount:   count(Customer) where role = USER -- Customer count (administrators excluded)
  liveOrders:      count(PurchaseOrder) where status in (PLACED, SHIPPED) -- Orders in a listed status: one added later is not counted until it is listed
  otherOrders:     count(PurchaseOrder) where status not in (CANCELLED) -- Orders in any other status
  finishedOrders:  count(PurchaseOrder) where status = SHIPPED or status = CANCELLED -- Finished orders
  bigFinished:     count(PurchaseOrder) where (status = SHIPPED or status = CANCELLED) and total > 100 -- Finished orders over 100
  unfinished:      count(PurchaseOrder) where not (status = SHIPPED or status = CANCELLED) -- Orders not finished
  buyers:          count(distinct PurchaseOrder.customerId) -- Customers who ordered
  keptBuyers:      count(distinct PurchaseOrder.customerId) where status != CANCELLED -- Customers with an order not cancelled
```

| How to write | Meaning | Ossie SQL |
|---|---|---|
| `sum(Entity.field)` / `avg` / `min` / `max` | Aggregate a field of one entity | `SUM(total)` |
| `count(Entity)` / `count(Entity.field)` | Number of rows / number of rows with a value | `COUNT(order_id)` (the key column, never null - in a metric of two entities it still says which dataset is counted) / `COUNT(total)` |
| `count(distinct Entity.field)` | Number of different values, nulls not counted. `distinct` goes only with `count` and needs a field; `sum(distinct …)` is refused | `COUNT(DISTINCT customer_id)`, with `where` `COUNT(DISTINCT CASE WHEN … THEN customer_id END)` |
| `… where field != value and field >= value` | Conditions (`=`, `!=`, `<`, `<=`, `>`, `>=`), joined with `and` | `SUM(CASE WHEN … THEN … END)` |
| `… where field in (A, B)` / `not in (A, B)` | A list of values, each read as a single value is | `status IN ('PLC', 'SHP')` |
| `… where a = 1 or b = 2`, `(a = 1 or b = 2) and c = 3`, `not (a = 1)` | `or`, with `and` binding tighter as in SQL. Parentheses group, and `not` goes before a parenthesis | `(… OR …) AND …`, `NOT (…)` |
| Value | A number, `'text'` (a `'` inside is `''`), `true`/`false`, **an enum constant name** (converted to the stored value: the `@db` code `'CAN'`, the name if `@jpa:Enumerated(STRING)`, the ordinal `2` if neither) | |
| `metricA / metricB` (`+ - * /`) | Calculate between metrics declared earlier. Division never divides by 0, and count / count gives a decimal | `(…) / NULLIF((…), 0)` |
| `@terms(sales, 매출액)` | Business terms and synonyms | `ai_context.synonyms` |
| `-- Revenue` | Description | `description` |

- Data types: `count` is `Integer`, `sum`, `min` and `max` take the type of that field, `avg` and division are `Decimal` (`Float` for a `Float` field),
  `+ - *` is `Integer` if both are `Integer`, otherwise `Decimal`. `sum` and `avg` work only on numeric fields.
- As in SQL, `!=`, `not in` and `not (…)` do not count a row whose field is null: where `status` may be null, `unfinished` above is not what `finishedOrders` leaves.
- If a line contains ` #` or `: `, YAML cuts the line or cannot read the file, so wrap the whole line in quotes:
  `ratio: "shippedOrders / orderCount -- Shipped ratio: shipped / total"`.
- A metric over one entity, also arithmetic over that entity's metrics, goes in that entity's dataset and names its columns alone, as the table shows:
  a BI or AI tool names it `PurchaseOrder.revenue`. Arithmetic over the metrics of two entities (`orderCount / customerCount`) goes in the model's
  `metrics`, on columns named with their dataset (`PurchaseOrder.order_id`). See "Where a metric goes" in the rule guide.
- A line that cannot be read (an entity or field that does not exist, a constant the enum does not have, a metric declared later, an unquoted value on a field that is not an enum, parentheses that do not balance, an empty `in ()`, an `or` or `and` with nothing on one side, `sum(distinct …)`) is dropped at generation
  with the warning `[ossie] [domain] metric name: … ; it is left out.` - it does not guess and export. So is a metric over one entity named like
  a column of that entity, in any case (`total`, `Status`): rename the metric.
- It counts **within one entity only**. A metric that needs a condition on another entity, such as "the quantity sold in orders that are not cancelled" (order line -> order status), cannot be
  written yet - if you force it, cancelled lines would be counted too, so do not add it.
- A period (monthly revenue) is not put in a metric. The time axis is split by the BI tool on a date field (`orderDate`, the time dimension of Ossie).

`@terms` goes on an entity meta, a field or a metric, and lists the names and synonyms used in the business. It has no effect on code generation and goes out as Ossie's
`ai_context.synonyms` - so that when asked "last month's purchase amount", the AI finds `PurchaseOrder` and `revenue`:

```yaml
PurchaseOrder:
  meta: entity @root @expose(20) @terms(order, purchase, 구매) -- Order
Item:
  meta: entity @root @editable @terms(pet, 반려동물) -- Sales item
  fields:
    unitCost: money(10.2)! @terms(price, 가격)
```

Verification: the Pet Store `MetricsTest` places, ships and cancels orders, and then checks that the values from running the exported metric SQL on a real DB equal the values calculated directly from the entities
(revenue, order count, average order, shipped, cancelled, customer count).

### Access, ownership, credentials and derived values - annotation summary

| Where | Annotation | Meaning |
|---|---|---|
| Entity meta | `@access(read=owner, create=user, ship=admin)` | Allowed level per operation (public/user/owner/admin/none, or a role name; `\|` either, `&` both - `read=owner\|MANAGER`; admin if not written) |
| Entity meta | `@owner(customerId)` | The field that holds the owner of the row |
| Entity meta | `@signin` | Sign-in API: `me()`, the controller's `signin`, `signout` and `me`, TypeScript `signIn`, `signOut` and `me`. Needs `@login`, `@password` and `@expose`, one key, update by the owner or an administrator only (`update=owner` + `@owner` on the key, or `update=admin`), delete also by the owner or an administrator only if the request decides the key, only when there is one in the application - otherwise a DSL warning. The login column is unique with `@signin` alone (even if rejected) |
| Entity meta | `@signin(refresh=request)` | The session follows the row: before each signed-in request the row is read again through `me()` - gone (or `@deleted`) ends the session, a changed role is the session's |
| Entity meta | `@signin(refresh=password)` | All of `refresh=request`, and a session opened before a password change ends: the session holds a stamp of the hash, checked in the same one read. The session that changed its own password keeps going. Not in the 2.x-compatible output (the build stops) |
| Field | `@access(admin)` | A field only administrators use |
| Field | `@password` | Stored only as a hash, absent from responses and search |
| Field | `@safe(basic)` / `@safe(relaxed)` | On an `html` field: the jsoup safelist it is kept to before every write (basic when unsaid) |
| Field | `@plain(contentText)` | On an `html` field: the long text field that keeps its text without tags; no request writes it |
| Field | `@encrypt` / `@encrypt(digits)` | A string kept encrypted in its column (AES-256-GCM, `v1:...`), the value in the API; with `@search(eq)` found by a blind index (`phone_bidx`) of the trimmed value - of its digits with `(digits)`. Equality only - like, range and in stop the build. Keys: `elasticore.crypto.*` (annotation guide, env guide). JPA, Kotlin, MyBatis; not MongoDB |
| Field | `@login` | With `@password`, generates `authenticate(login, password)`. Must be unique (automatic with `@signin`, otherwise `@unique` - a DSL warning if missing) |
| Field | `@role` | The role that the sign-in of `@signin` puts in the session (the `role` field if absent). Only an enum or string with `@access(admin)` - otherwise it signs in without a role and gives a DSL warning |
| Field | `@snapshot(item.unitCost)` | Copies the value of the referenced row once |
| Field | `@compute(unitCost * quantity)`, `@compute(sum(lines.subTotal))` | Calculated on every save |
| Field | `@stamp(SHIPPED)` | The time the lifecycle last entered that state ("When a state was entered" under `states:`) |
| Field | `@deleted` | A delete keeps the row and writes the time here; no read finds it again ("@deleted" in `elasticore-annotation-guide.md`) |
| Reference | `@onDelete(cascade\|restrict\|setNull)` | What becomes of the rows that point to a row when it is deleted through its service: deleted with it, the delete refused (409 `restricted`), the reference cleared ("@onDelete" in `elasticore-annotation-guide.md`) |
| Field | `@count(Comment.post[, status == VISIBLE])` | A count of the rows of another entity that point to this one, kept by their service at each write ("@count" in `elasticore-annotation-guide.md`) |

Details: "@access / @owner", "@password / @login" and "@snapshot / @compute" in `elasticore-annotation-guide.md`.

## 3. Field Types

### Value types at a glance (DSL -> Java -> JSON -> TypeScript -> Apache Ossie)

These are all the value types you can use as a field type. For each type, the generated Java field type, the shape in request and response JSON,
the TypeScript type, and the **DataType** when exporting to the [Apache Ossie](https://github.com/apache/ossie/blob/main/core-spec/spec.md) semantic model are fixed
(`ossie-export`, see the rule guide).
Ossie has only 10 DataTypes: `String`, `Integer`, `Decimal`, `Float`, `Boolean`, `Date`, `Time`,
`DateTime` (no time zone), `DateTimeTz` (one instant - with time zone/offset) and `Opaque` (outside the vocabulary).

| DSL type | Java type | JSON | TS | Ossie DataType | Note |
|---|---|---|---|---|---|
| `string` / `string(n)` | `String` | `"text"` | `string` | `String` | n = maximum length, `!` = NOT NULL |
| `text` / `longtext` | `String` | `"text"` | `string` | `String` | `columnDefinition = "TEXT"` / `"LONGTEXT"` |
| `clob` | `String` | `"text"` | `string` | `String` | long text in the row (`@JdbcTypeCode(LONG32VARCHAR)`) |
| `html` | `String` | `"<p>text</p>"` | `string` | `String` | 3.0: a long text (as `text`) kept to an allow-list before every write, `@safe`, `@plain` (annotation guide). TypeScript metadata `html: true` |
| `json` | `String` | `"{...}"` (string) | `string` | `Opaque` | `columnDefinition = "json"` + `@JdbcTypeCode(SqlTypes.JSON)` |
| `int` / `Integer` | `Integer` | `42` | `number` | `Integer` | |
| `long` / `Long` | `Long` | `42` | `number` | `Integer` | |
| `biginteger` | `BigInteger` | `123456789012345678901` | `number` | `Integer` | |
| `quantity` | `Quantity` | `5` | `number` | `Integer` | 3.0 value type: a count that is never negative (below) |
| `decimal` / `decimal(p.s)` | `BigDecimal` | `12.34` | `number` | `Decimal` | Same as `bigdecimal`. `(p.s)` = precision, scale |
| `bigdecimal` / `bigdecimal(p.s)` | `BigDecimal` | `12.34` | `number` | `Decimal` | |
| `money` / `money(p.s)` | `Money` | `99.95` | `number` | `Decimal` | 3.0 value type: an amount (below), default (19,2) |
| `float` / `double` | `Float` / `Double` | `1.5` | `number` | `Float` | Approximate value - do not use for amounts |
| `boolean` | `Boolean` | `true` | `boolean` | `Boolean` | |
| `date` / `LocalDate` | `LocalDate` | `"2026-10-03"` | `string` | `Date` | `@JsonFormat("yyyy-MM-dd")` on the DTO |
| `time` / `LocalTime` | `LocalTime` | `"09:30:00"` | `string` | `Time` | |
| `datetime` / `LocalDateTime` | `LocalDateTime` | `"2026-10-03 09:30:00"` | `string` | `DateTime` | No time zone. `@JsonFormat("yyyy-MM-dd HH:mm:ss")` on the DTO |
| `timestamp` | `java.time.Instant` | `"2026-10-03T00:30:00Z"` | `string` | `DateTimeTz` | One instant. Even if sent with `+09:00`, it is stored as the same instant and returned in UTC |
| `blob` | `byte[]` | `"AQID/w=="` (base64) | `string` | `Opaque` | long binary in the row (`@JdbcTypeCode(LONG32VARBINARY)`) |
| `EnumName` | That enum | Code (`"PLC"`) | enum | `String` | The value of `@db(code)` is stored. In Ossie, the code and the label (and its `label_en` columns) go in `ai_context` |
| `EntityName` | Entity reference | (identifier field) | - | Relationship | `@ManyToOne` automatically. Goes to Ossie `relationships` |

- **Which time type to use**: for dates and times that people look at (business day, reservation time), use `date` and `datetime`; for "when did it happen"
  (payment approval time, event occurrence, audit), use `timestamp`. Even if the time zones of the server and the DB differ, a `timestamp` is the same instant.
- The JSON of `datetime` is `yyyy-MM-dd HH:mm:ss`, not the ISO format (`T`) (the ElastiCORE DTO convention).
- **Do not use types that are not in the table.** A type in the table already says the same thing: `short` and `byte` are `int`, `char` is `string(1)`,
  `OffsetDateTime` and `ZonedDateTime` are `timestamp`, and a UUID key is `string @id @genid` (without a length it is `UUID.randomUUID()`).
- Every type in the table above is verified by generation, storage and an HTTP round trip in `catalog/model/reading.yml` of `elasticore-template-ddd`
  (`TypeRoundTripTest`; `html`, which a write cleans, and `text` - its `contentText` - by `board`'s `BoardHtmlTest`:
  the module lists Oracle, which has no TEXT, so `reading.yml` holds no `text` field). In earlier versions, `timestamp`, `clob`, `json`, `blob` and `decimal` (without a size) were
  written into the entity as the DSL word itself (`private timestamp at;`) and did not compile - fixed in 3.0.260925.
- The table is based on the 3.0 rule engine (`elcore3`). The output of the 2.x generator (`elcore`) has not changed
  (`timestamp` is `Instant` in 2.x too). `clob` / `blob` are text / bytea on PostgreSQL, clob / blob on Oracle - in the row, not a `@Lob` (before 3.0.261116-rc16; PostgreSQL kept only its number).

### Value types (Value) - 3.0

You use **value objects** for amounts and quantities instead of primitive types. The column and the JSON shape stay the same (decimal and integer, a number),
and the code in between handles `Money` and `Quantity`. They are in the runtime `io.elasticore.springboot3.domain`.

| DSL type | Java type | Column | Note |
|---------|----------|------|------|
| `money` / `money(p.s)` | `Money` | `decimal(p,s)` (default 19,2) | `plus`, `minus`, `times(Quantity/long/BigDecimal)`, `rounded`, `isNegative` … 10 and 10.00 are the same amount |
| `quantity` | `Quantity` | `integer` | Never negative. If `minus` runs short, 422 (`not enough`). `plus`, `covers` |

```yaml
SalesOrderLine:
  fields:
    qty: quantity! @min(1)
    unitPrice: money(12.2)! @min(0.01, 'unit price must be greater than 0')
    amount: money(14.2)
```

```java
// in the behavior class
line.setAmount(line.getUnitPrice().times(line.getQty()));
total = total.plus(line.getAmount());
stock.setOnHand(stock.getOnHand().minus(qty));   // 422 if it runs short
```

- The entity gets `@Convert(converter = Money.JpaConverter.class)` and `@Column(precision, scale)`.
- `@min`/`@max` are put on the DTO as the same `@DecimalMin`/`@Min` as for BigDecimal, and the runtime registers the validator for value types
  as a service loader (no extra setting). On a DDD root, the check at save time is the same.
- `@default(0)` becomes `Money.of("0")` / `Quantity.of(0)`.
- A signed change (+ for receiving, - for shipping out) is not a quantity, so keep it as `int`.
- It is only for the 3.0 rule engine (elcore3). The 2.x generator (elcore) does not attach the converters.

### Collection/array types
> **Works in:** JPA, MyBatis (mode: mybatis) · **Not in:** MyBatis (mode: mybatis) for a collection of values (`List<String>`, `int[]`, `string[]`), `Map` and `HashMap` - only an entity collection with `mappedBy` (stops the build)

| DSL type | Java type | Note |
|---------|----------|------|
| `List<T>` | `List<T>` | Collection |
| `Set<T>` | `Set<T>` | Collection |
| `Map<K,V>` | `Map<K,V>` | Map |
| `HashMap` | `java.util.HashMap` | Use HashMap directly |
| `int[]` / `string[]` | Array | Array type (`Integer[]`, `String[]`); `long[]`, `double[]`, `boolean[]` from 3.0.261117-rc17 (3.0 rule engine) |

A DTO field that is a list of values - `List<Long>`, `List<String>`, or with the DSL's words `List<long>`, `List<string>` - is a `List` of the value's type in the 3.0 code (Java, Kotlin; `number[]`, `string[]` in TypeScript), from 3.0.261117-rc17. 2.x and the 2.x-compatible output leave it out of the DTO, and the build says so; a list of a type nobody knows (`List<Strng>`) is a warning too.

### Reference and other types
> **Works in:** JPA, MyBatis (mode: mybatis) · **Not in:** MyBatis (mode: mybatis) for `Object`, which has no JDBC type (stops the build)

| DSL type | Java type | Note |
|---------|----------|------|
| `Object` | `Object` | General object type (Ossie: `Opaque`) |
| `EntityName` | Entity reference | `@ManyToOne` is applied automatically (can be omitted) |
| `EnumName` | Enum reference | Enum reference |

---

## 4. DTO definition

### Basic structure
```yaml
dto:
  EntityNameDTO:
    meta: dto @template(EntityName)
    fields:
      additionalField: string -- extra field
      excludedField: -- -- removes from template

  EntityNameSrchDTO:
    meta: dto @searchable(entity=EntityName, pageSize=20)
    fields:
      name: string @search(like)
      status: List<Status> @search(in)

  CustomDTO:
    meta: dto
    fields:
      field1: string
      field2: int
```

### Meta annotations
| Annotation | Description |
|-----------|------|
| `@template(Entity)` | Inherits the entity's fields. Several are allowed: `@template(A,B)` |
| `@template(Entity[a, b])` | Takes only these fields of the entity; the DTO's own fields stay. With several: `@template(A[a, b], B)` |
| `@searchable(entity=E, pageSize=n)` | Generates a search DTO (converted to a Specification automatically) |
| `@jsonview` / `@jsonview(auto)` | Turns on JsonView-based field visibility control |

### Field annotations
| Annotation | Description |
|-----------|------|
| `@ref(field.path)` | References a field of a nested entity |
| `@view(cru)` | Sets JsonView field visibility (c=create, u=update, r=read) |
| `--` (value) | Excludes the field from the template |

### DTO example
```yaml
dto:
  ArticleDTO:
    meta: dto @template(Article)
    fields:
      boardName: string @ref(board.name) -- Board name via ref
      boardType: BoardType @ref(board.boardType) -- Board type via ref
      createDate: -- -- Excluded from template

  ArticleSrchDTO:
    meta: dto @searchable(entity=Article, pageSize=50)
    fields:
      title: string @search(like)
      boardType: List<BoardType> @search(in) @ref(board.boardType)
      createDateFrom: date @search(between)
      createDateTo: date @search(between)
```

---

## 5. Enumeration definition

### Basic structure
```yaml
enumeration:
  EnumName:
    meta: enum @db(field) @json(field)
    fields:
      field1: type [@annotations]
      field2: type
    enum:
      VALUE1: val1,val2
      VALUE2: val1,val2
```

### Meta annotations
| Annotation | Description |
|-----------|------|
| `@db(field)` | The field used when saving to the DB |
| `@json(field)` | The field used for JSON serialization |

### Field annotations
| Annotation | Description |
|-----------|------|
| `@code` | A field used for both DB storage and JSON serialization (sets db and json at once) |
| `@length(n)` | String length |

### Enumeration example
```yaml
enumeration:
  BoardType:
    meta: enum @db(code) @json(code)
    fields:
      code: string(2) @length(3)
      name: string(50)
    enum:
      PUBLIC: PB,Public
      PRIVATE: PV,Private
      NOTICE: NT,Notice

  UserStatus:
    meta: enum
    fields:
      status: string(1) @code
      description: string(20)
    enum:
      ACTIVE: A,Active
      INACTIVE: I,Inactive
      SUSPENDED: S,Suspended
```

> **A value must fit its field.** `CANCELLED: CXL,Cancelled` with `code: string(2)` stops the build. `elcore` (2.x code) says
> `[shop] enum OrderStatus.CANCELLED: field 'code' value 'CXL' (length 3) exceeds max length 2`; `elcore3` (3.0 code; up to 3.0.261119 only a warning)
> says the same with `Make field 'code' at least 3 characters long or shorten the value.` after it. A value the line leaves out is filled with the constant's name, and said so: `field 'code' has no value on the line, so the constant's name 'CANCELLED' (length 9) stands in ...`.

### In the TypeScript client
> **Works in:** TypeScript client (`elcore3ts`) · **Not in:** 2.x generator (no TypeScript client)

`elcore3ts` writes one `.ts` per enumeration: the constants (the `@json` value, else the constant's name), `xxxOf(value)`,
`XxxLabel` (the label column) and, with `label_<language>` columns, `XxxLabels` (above). Every other column - not the
`@json` code, not the `@db` code, not the label column or its translations - is in `XxxColumns`, by value:

```yaml
NotificationKind:
  meta: enum @db(code) @json(code)
  fields:
    code:     string(3) @code
    label:    string(30)
    label_en: string(40)
    mutable:  boolean
  enum:
    COMMENT:  CMT, 내 글에 댓글, Comments on my posts, true
    VERIFIED: VOK, 인증 승인, Verification approved, false
```
```ts
/** The enumeration's other columns, by value. */
export const NotificationKindColumns: Record<NotificationKind, { mutable: boolean }> = {
    [NotificationKind.COMMENT]: { mutable: true },
    [NotificationKind.VERIFIED]: { mutable: false },
};
```

- A screen reads `NotificationKindColumns[value].mutable` - the same column the server reads with `getMutable()`.
- The type follows the column: `boolean`; `number` for `int`, `long`, `double`, `decimal`; `string` for text, dates
  and every other type. A value is the one the Java enum receives: `10L`, `1_000` and `0x10` are numbers, a text is what
  its quotes hold (`"say \"hi\""`), and a text column's `null` is the text `"null"`, as in Java.
- `null`, a value not of the column's type (`TRUE`; a Java constant such as `Integer.MAX_VALUE` or `Boolean.TRUE`; for a date
  or an enumeration column anything unquoted) and a number or boolean value the line leaves out are `null`, the type takes
  `| null` (`number | null`), and all but `null` warn (`DSL_WARN`). A text the line leaves out is the constant's name, as in Java.
- A text with a comma is quoted with no space after the comma before it: `true,'a, b'` - `true, 'a, b'` is two values.
- An enumeration with no such column gets no `XxxColumns`: its `.ts` is as before.

---

## 6. Repository definition
> **Works in:** JPA, MyBatis (mode: mybatis) · **Not in:** MyBatis (mode: mybatis) for JPQL, a `Stream` return, a name that does not read as a query, `deleteBy...` on a layered root with members (stops the build)

Adds query methods to an entity's Spring Data repository. **The key is the entity name**, and
you write the methods as a `methods` **list**.

### Basic structure
```yaml
repository:
  EntityName:                 # entity name (not EntityNameRepository)
    methods:
      - id: methodName        # method name
        params:               # parameters (name: DSL type)
          paramName: string
        return: ReturnType    # List<Entity>, Optional<Entity>, Entity, Page<Entity>, long ...
        query: "JPQL"         # if omitted, a Spring Data derived query (read from the method name)
        nativeQuery: false    # true for native SQL
        pageable: false       # true adds Pageable as the last parameter
```

> **A derived query without `return:`** answers by its name: `find`/`read`/`get`/`query`/`search`/`stream`...`By` a `List<Entity>` (a `Page<Entity>` with `pageable: true`), `countBy` a `long`, `existsBy` a `boolean`; `deleteBy`/`removeBy` and any other name stay `void` (up to 3.0.261119 every one was `void`).

> **Warning**: An entry without a `methods` list (for example, the form that writes methods as keys under `ProductRepository:`)
> is not read. The generator prints a warning and skips that entry.

### Repository example
```yaml
repository:
  Stock:
    methods:
      # derived query - by name only, no query
      - id: findByItemItemCodeAndWarehouse
        params:
          itemCode: string
          warehouse: string
        return: Optional<Stock>

      # JPQL
      - id: findLowStock
        params:
          threshold: int
        return: List<Stock>
        query: "SELECT s FROM Stock s WHERE s.onHand < :threshold ORDER BY s.onHand"

      # paging
      - id: findByWarehouse
        params:
          warehouse: string
        return: Page<Stock>
        pageable: true
```

### In DDD / hexagonal bundles (exposed as ports)

In a bundle that has `ddd-repository-port`, the methods you declare also appear on the port,
and the adapter delegates them to the Spring Data methods.

| Declaration | Goes to | Why |
|---|---|---|
| A lookup that returns `Root` / `Optional<Root>` / `List<Root>` and is not paged | `RootRepositoryPort` (domain) | The question a domain service asks to find the aggregate |
| Anything else (`Page`, DTO projection, count, update query) | `RootQueryPort` (application) | For screens and lookups, or a bulk write that does not go through the aggregate |

```java
// StockRepositoryPort (generated)
Optional<Stock> findByItemItemCodeAndWarehouse(String itemCode, String warehouse);

// ShippingService (yours)
Stock stock = stockRepositoryPort.findByItemItemCodeAndWarehouse(code, "MAIN").orElseThrow(...);
```

---

## 7. Port definition overview

A transaction port is an interface definition for integrating with an external system.

### Basic structure
```yaml
port:
  ServiceName:
    methodName:
      "@": "@native @pageable"
      param1: type
      "->": ReturnType
      "--": |
        SQL or URL definition
```

### Port types
| Type | Description |
|------|------|
| `dbms` | Direct database integration (native SQL) |
| `http` | HTTP REST API integration |
| `grpc` | gRPC service integration |

For the detailed syntax and examples, see `elasticore-dsl-port-guide.md`.

---

## 8. Domain service and process manager - Removed in 3.1

The `domainService:` and `processManager:` sections are no longer read since 3.1 (issue 370). A project that still has
them builds: the build prints a notice for each entry (a notice, not a `DSL_WARN`: `elcoreValidate -Pstrict` does not
count it), and a class 3.0 generated for one stays while your code still uses it. Each is a few lines of plain Spring
code; write it yourself and remove the entry.

A domain service - an operation of no single aggregate - is a `@Service` in the `domain.service` package
(`namespace.domainService`, which the architecture test checks as domain code) that takes the repository ports of what
it spans in its constructor:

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

A process manager - what reacts to an event and takes the next step - is a method of a `@Component` with the two
annotations below: it runs after the transaction that raised the event has committed, in a transaction of its own. When
the step must run in the caller's transaction (and roll back with it), put a plain `@EventListener` on the method
instead. An event of another context is imported like any of its classes; `config.context` checks the types the DSL
takes across, not the classes your code imports.

```java
// application/BillingListener.java - yours
import com.acme.erp.domain.event.SalesOrderShippedEvent;
import com.acme.erp.domain.repository.InvoiceRepositoryPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class BillingListener {

    private final InvoiceRepositoryPort invoices;

    public BillingListener(InvoiceRepositoryPort invoices) {
        this.invoices = invoices;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void on(SalesOrderShippedEvent event) {
        // The next step goes here.
    }
}
```

Example: `elasticore-template-ddd` - `PricingService`, `LoyaltyListener`, and `billing`'s `ReceiptingListener`, which
`CrossContextEventTest` checks hears shop's order once shop has committed it, and not when shop rolls back.

## 9. Advanced features

### Composite key
> **Works in:** JPA · **Not in:** MyBatis (mode: mybatis) (stops the build)
When you define several `@id` fields, a KeyDTO class is generated automatically.
```yaml
entity:
  OrderItem:
    meta: entity
    fields:
      orderId: string @id
      itemSeq: int @id
      quantity: int
```

### Embedded entity
> **Works in:** JPA, MyBatis (mode: mybatis) · **Not in:** MyBatis (mode: mybatis) for a value object that holds another value object, a relation or a collection (stops the build)
```yaml
entity:
  Address:
    meta: entity @embeddable
    fields:
      postNo: string(5) @Column(name="post_no", length=5)
      baseAddr: string(200) @Column(name="base_addr", length=200)

  User:
    meta: entity
    fields:
      userId: long @id @sequence
      address: Address -- Embedded address
```

### Inheritance
> **Works in:** JPA; MyBatis (mode: mybatis) with an `@abstract` parent · **Not in:** MyBatis (mode: mybatis) with a parent that is not `@abstract`, `@rollup` or `@discriminator` (stops the build)
```yaml
entity:
  Vehicle:
    meta: entity @abstract
    fields:
      id: string @id
      brand: string(50)

  Car:
    meta: entity @extend(Vehicle)
    fields:
      doors: int
      fuelType: FuelType
```

### Multiple template inheritance
```yaml
dto:
  MergedDTO:
    meta: dto @template(EntityA, EntityB)
    fields:
      extraField: string
```

---

## 10. Known limitations and workarounds

### 10.1 Invalid DSL types

Use only the field types in the table in "3. Field types". A word that is not in the table is written into the entity as it is (`private uuid id;`) and does not compile.
The run warns of such a word, and for `uuid`, `short`, `byte`, `char`, `OffsetDateTime` and `ZonedDateTime` it says what to write instead: `unresolved type 'uuid' - ... - write string(36), or string @id @genid for a generated key instead`.

| Invalid type | Use instead |
|-----------|------|
| `uuid` | `string(36)` - for a key, `string @id @genid` (generates a UUID) |
| `short`, `byte` | `int` |
| `char` | `string(1)` |
| `OffsetDateTime`, `ZonedDateTime` | `timestamp` |

From 3.0.260925, `json`, `clob`, `blob`, `timestamp` and `decimal` without a size are generated as the table says (before that they did not compile).

```yaml
entity:
  Product:
    fields:
      productId: string @id @genid       # UUID key (UUID.randomUUID())
      metadata:  json                    # String + JSON column
      document:  clob                    # String, long text in the row
      createdAt: timestamp               # Instant (a single moment)
```

### 10.2 @min/@max with a fraction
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

### 10.3 SQL reserved words, and a relation in a composite key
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

### 10.4 @audited and relationships (Relationships with Audited Entities)

When an entity is `@audited` (Hibernate Envers), every relationship field to a non-audited entity needs the `@org.hibernate.envers.NotAudited` annotation.

#### Example
```yaml
# Entity with @audited
entity:
  Order:
    meta: entity @audited
    fields:
      orderId: long @id @sequence
      customer: Customer @ManyToOne      # Customer is NOT @audited
      orderItems: List<OrderItem> @OneToMany(mappedBy="order")  # OrderItem is NOT @audited

# Code generator automatically adds @NotAudited for relationships to non-audited entities
# Generated Java code:
# @NotAudited
# @ManyToOne
# private Customer customer;
#
# @NotAudited
# @OneToMany(mappedBy = "order")
# private List<OrderItem> orderItems;
```

#### Notes
- In most cases the code generator adds `@NotAudited` automatically
- Check after generation: confirm `@NotAudited` on relationships to non-audited entities
- If it is missing, add it by hand or state `@notaudited` in the YAML

```yaml
# Explicitly mark in YAML if needed
fields:
  customer: Customer @ManyToOne @notaudited
```

### 10.5 Summary of recommendations

1. **Choose types**: Use only the types in the "3. Field types" table. Use `string(36)` instead of `uuid`, and `string @id @genid` for a UUID key
2. **Validation range**: A fraction in `@min/@max` on a `double` or `float` is a `@DecimalMin/@DecimalMax` in the 3.0 code; in the 2.x-compatible output use whole numbers there
3. **Field names**: A table or column named with an SQL reserved word is said when the 3.0 code generates - name it with `@table` / `@column` (10.3)
4. **Audit setting**: After generation, check the relationship fields of `@audited` entities for `@NotAudited`
5. **Code review**: Compile the generated Java code and check for errors
