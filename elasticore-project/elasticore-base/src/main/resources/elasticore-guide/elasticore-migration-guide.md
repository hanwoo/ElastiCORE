# ElastiCORE Migration Guide: 2.x → 3.0, and 3.0 → 3.1

A project 3.0 generated that moves to 3.1 starts at "3.0 → 3.1" just below. A project on 2.x starts at "Summary: there is
nothing to fix" after it: everything from there on is about 2.x → 3.0.

## 3.0 → 3.1

3.1 is numbered `3.1.0`, `3.1.1`, ... (3.0 kept `3.0.YYMMDD`). Moving a project from 3.0 to 3.1 changes what is generated in
the places below. Each says who it affects, what you see, what to do, and how to keep the 3.0 behaviour where a setting or a
DSL form does. They are in the order of how likely they break the build or a client: the most likely first.

### Checklist

1. **Versions.** Raise the plugin and every ElastiCORE library to the same 3.1 version: `id 'io.elasticore' version '3.1.0'`,
   `io.elasticore:elasticore-base`, and `elasticore-springboot3` or `elasticore-springboot4`. The generated code calls runtime
   classes of its own version, so an older runtime does not compile it.
2. **Check.** `./gradlew elcoreMigrationCheck` runs the next build with nothing written and writes
   `build/elasticore/migration-check.md`. For a project 3.0 generated, its section "Changes 3.1 makes in this project" lists
   what the subsections below find in your project, each with its subsection's title; the sections after it list conflicts,
   files kept as yours and files removed, as for 2.x. The check does not run the DDL step or write `orm.xml`
   (`mapping: xml`): the files they write (`db/schema-<db>.sql`, `META-INF/orm.xml`) are listed under "Not checked", not
   as removed. The items come from the model, so a project already built with 3.1
   sees them again; once done, they need nothing more. The check reads a Java project; for a Kotlin project,
   `./gradlew elcoreValidate` lists the files the build would change.
3. **Build.** `./gradlew build`. Fix what does not compile (the first subsection), resolve each `CONFLICT`, and take over what
   a `KEPT` line names. The notices under "DSL no longer read since 3.1" do not fail the build.
4. **Test.** Run your tests and call the API from your clients. Commit the sources with `.elasticore/generated-base.zip`.

### html fields: the clean and plain methods

**Who:** an entity with an `html` field (#217). **What you see:** its CoreService gets a pair per field that does what
`@safe` and `@plain` say - `protected String cleanContent(Post row, String html)` and, where `@plain` names a copy,
`plainContent` (Kotlin: `protected open fun cleanContent(row: Post, html: String?): String?`). The service cleans the field
after the request (or the command) changed the row, and only where the field changed: an unchanged field is no longer
cleaned again. The entity keeps `cleanHtml()` for code of yours that calls it.
**What to do:** your `XxxService` (it extends `XxxCoreService`) may already have a method of that name:
- the same parameters (`Post`, `String`), but another return type, weaker access (package-private, `private`), `static`
  or a checked `throws`: it does not compile - rename it (in Kotlin, `html: String` clashes as `String?` does);
- the same parameters, `protected` or `public`, returning `String`: it becomes the override and now does the cleaning - keep
  it only if that is what it is for; in Kotlin it needs `override`, or it does not compile;
- other parameters: an overload, which compiles; rename it if it reads like the cleaning.
A value stored before the field became `html` is not cleaned again until it changes. Override the pair to keep markup your
way (the annotation guide, "html / @safe / @plain"). **The 3.0 behaviour:** no setting; the pair does what 3.0 did, and
that an unchanged field is not cleaned again has no setting either.

### @OneToOne(mappedBy) under JPA: the inverse column

**Who:** the JPA code (Java or Kotlin, any architecture) with a line such as
`customer: Customer @OneToOne(mappedBy="vipProfile")` (#407). **What you see:** that side is the inverse side -
`@OneToOne(mappedBy = "vipProfile")` with no column of its own. The project DDL (`db/schema-*.sql`) no longer has the inverse
table's column (`shop_vip_profile.customer_customer_id`), its foreign key or its unique index, and the mapper no longer
writes the DTO's key of that side (`VipProfileDTO.customerCustomerId` is read, not written). The relation is the owning
side's column (`shop_customer.vip_profile_profile_id`). 3.0 had two columns, which JPA mapped as two separate relations.
**What to do:** where only the inverse column was filled (a pair linked through `VipProfile.customer` or its DTO key), copy
it to the owning side before you drop it. A generated Flyway migration does not drop it by itself: it lists the
`DROP COLUMN` among the commented changes to review.

```sql
-- H2, PostgreSQL, Oracle
UPDATE shop_customer c SET vip_profile_profile_id = (SELECT v.profile_id FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id) WHERE c.vip_profile_profile_id IS NULL AND EXISTS (SELECT 1 FROM shop_vip_profile v WHERE v.customer_customer_id = c.customer_id);
-- SQL Server
UPDATE c SET vip_profile_profile_id = v.profile_id FROM shop_customer c JOIN shop_vip_profile v ON v.customer_customer_id = c.customer_id WHERE c.vip_profile_profile_id IS NULL;
```

Then drop the column's foreign key, its unique index and the column. A column made `NOT NULL` (the field was required, `!`)
refuses every new row until it is dropped or made nullable. A client that linked the pair through the inverse DTO key sets
the owning side's key instead. **The 3.0 behaviour:** none in the 3.0 code (the 2.x-compatible output, `output = 'v2'`,
keeps both columns). A `mappedBy` that names no to-one field back is a DSL warning, and that field keeps its column.

### Layered states: commands and read-only fields

**Who:** a layered entity (JPA, MyBatis or MongoDB; Java or Kotlin) with `states:` and a service (`@expose` or `@service`)
(#320). 3.0 wrote its initial state only. **What you see:** for each move, the CoreService gets `ship(id)` - the row read
(404), `@access` checked, the state checked (409 `state.<Entity>.<field>.ship`), the move, the `@stamp` times, an empty
`onShip(entity)` your service may override, the save - and the API gets `POST /{id}/ship` (a GraphQL mutation where GraphQL
is on, `canShip`/`ship` in the TypeScript client). `delete:` is checked before a delete (409 `state.<Entity>.<field>.delete`).
The state field and the `@stamp` fields are read-only in requests: an update that sends them changes nothing.
Not written (a warning says so): a move whose command takes parameters, an entity without a service, a `@readonly` one, a
composite key.
**What to do:** a client that changed the state with an update calls the command instead; a delete in a state `delete:`
does not list is refused. **The 3.0 behaviour:** no setting - declaring `states:` is the opt-in; without `states:` the entity
gets no initial state either.

### Nested rows for the holder's readers

**Who:** the 3.0 code (every mode, language and architecture) with a DTO that carries a whole row of another entity
(`product: Product @ManyToOne @dtype(ProductDTO)`) not everyone may read, where every reader of the holder may read it
(#321) - a `Coverage` and its `Product` both read at `read=MANAGER`. **What you see:** read one, search and export answer
the row (3.0 left it out); the TypeScript type and the sortable paths gain it. Create, update, a command, `me()` and sign-in
answer it as `null`, and a row sent in a create or update never writes the referenced entity. The identifier stays.
**What to do:** check that your clients accept the field. **The 3.0 behaviour:** `config: nestedRows: public` in the
domain's `env.yml` (domain-wide). A domain that said `nestedRows: readers` in 3.0 sees no change and may drop the line.

### Search DTO properties

**Who:** a project whose search DTOs depended on the order of the entities or the files (#376): an `@expose` entity and a
`@service` entity on the same `@extend` parent, or a `@searchable(entity=X)` DTO written in the DSL for an `@expose` X.
**What you see:** a search DTO that came before its `@expose` sibling gains the parent's fields (the mapper's `toSpec`, the
TypeScript type); a search DTO written in the DSL and built after X's loses X's own fields that have no `@search` of their
own. A request that still sends a lost property is not refused: the property is ignored, so the search finds more rows.
**What to do / the 3.0 behaviour:** to keep an own field, give it a `@search` on the entity (`price: int @search(eq)`); to
keep a parent's field out, mark it `@searchBypass` on the parent (it then leaves every search DTO of the entities that
extend that parent, `@expose` ones too). The check lists each search DTO whose properties differ from
`.elasticore/generated-base.zip`.

### Words search under MyBatis and MongoDB

**Who:** `mode: mybatis` or `mode: mongo` with `@search(words: ...)` on a search DTO field
(`keyword: string(50) @search(words: name, description, category.name)`) (#410). **What you see:** 3.0 left the condition
out with a warning, so the search box matched every row; 3.1 searches it as the JPA code does - every word in one of the
paths, ignoring case (`LIKE` under MyBatis, a regex under MongoDB). A search that sends the property now narrows.
A path the mode cannot reach (MyBatis: a relation of a joined row or of a collection's row; MongoDB: a path through a
reference) is a DSL warning and is left out; with none left, a DSL warning says the box narrows nothing. Under JPA, a path
through a relation carried with `@dtype` is now searched too. **What to do:** check the screens that use the search box.
**The 3.0 behaviour:** no setting.

### Misspelled annotations and @relation

**Who:** a model with a word after `@` that ElastiCORE does not read (#399), or `@relation(mappedBy=...)` copied from older
guides (#403). **What you see:** a DSL warning - `Category.description: @requird is not an annotation ElastiCORE reads - did
you mean @required?`, and for `@relation` `did you mean @OneToMany(mappedBy=...)?` (or `@OneToOne`). Nothing generated
changes and the build goes on, but `elcoreValidate -Pstrict` fails on it.
**What to do:** fix the spelling - the annotation then applies, so the generated code changes (`@required` is a `NOT NULL`
column and `@NotNull`). `@relation` was never read: write what it meant, which changes the mapping (see the `@OneToOne`
subsection above), or delete it to keep the field as it is generated. **The 3.0 behaviour:** a word of your own (read by a
rule set of yours) is not warned once the domain's `env.yml` declares it under `annotations:`.

### Removed DSL: domainService, processManager, @specification

**Who:** ddd and hexagonal projects with `domainService:`, `processManager:`, `@specification` or
`namespace.processManager` (#370). **What you see:** none of them is generated. The build passes and prints one notice for
each under `[elcore3] DSL no longer read since 3.1 - remove it (a notice: -Pstrict does not count it):`, naming the code to
write. A class 3.0 generated for them that your code still uses or extends is kept (`... still uses it - kept`); one you
edited is yours (`... it is yours now; delete it, or move what you wrote.`, said once); an unused, unedited one is removed.
`src/main/ts/XxxSpecifications.ts` is handed over to you.
**What to do:** write the replacements, then delete the declarations and `namespace.processManager` (keep
`namespace.domainService`); the kept classes go on a later build once nothing uses them. A domain service is a `@Service`
in the `domain.service` package that takes the repository ports in its constructor; a specification is a static
`Predicate<Order> highValue()` in a class of your own. A process manager is a listener - copy what its base did:

```java
@Component
public class LoyaltyListener {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    @Transactional(propagation = Propagation.REQUIRES_NEW)   // where the handler writes
    public void on(OrderPlaced event) { ... }
}
```

Without `fallbackExecution` an event published outside a transaction is dropped; without `REQUIRES_NEW` a write after the
commit joins the finished transaction and is not committed. A plain `@EventListener` runs in the caller's transaction.

### The root blueprint/env.yml

**Who:** a project with `src/main/resources/blueprint/env.yml` (#248), which 3.0 did not read. **What you see:** its keys
apply to every domain of that folder, below each domain's own `env.yml`; the build prints
`[ElastiCORE] blueprint/env.yml: N settings inherited by M domains`, and `-PlistRules` marks those settings with `*`.
`domainName` and `enable` there are warned about and ignored. **What to do:** if the file is a leftover, delete it or move
it. **The 3.0 behaviour:** without the file, every domain is read as before (`elasticore-env-guide.md` 1-1).

### fieldErrors: values and labels

**Who:** every 3.0 application that answers a 400 with `fieldErrors` (#398). **What you see:** each entry gains `values`, what
the constraint declares (`"values": {"max": 50}`); a message of yours written with `{0}` (`Size.keyword={0}: up to {1}
characters`) says the field's label in the response's language instead of the property name; a parameter constraint's
built-in message is said in the request's language. The TypeScript `ApiError` gains `fieldValues`.
`<Domain>ApiErrors` is generate-once: one you never edited is rewritten with the change; an edited one keeps answering
without `values` until you take over the one-line change per handler (`elasticore-rule-guide.md`, 400 field validation).
**The 3.0 behaviour:** a client that reads `field`, `code` and `message` is unaffected. To keep the property name in `{0}`,
name the field in your messages Spring's way (`keyword=keyword`), or set `spring.messages.use-code-as-default-message=true`.

### TypeScript client: XxxColumns

**Who:** the TypeScript client of an enumeration with columns besides its codes and labels (#397). **What you see:** the
enumeration's `.ts` gains `XxxColumns`, those columns by value (`NotificationKindColumns[NotificationKind.COMMENT].mutable`);
nothing already there changes. A value not of its column's type is `null` with a DSL warning. **What to do:** nothing; a
list you keep by hand on a screen can read it instead (`elasticore-dsl-guide.md`, "5. Enumeration definition").

### Smaller changes

- MyBatis and MongoDB: a search condition `@expose` derived that the mode cannot apply is left out without a warning; the
  generated files are the same (#408).
- MongoDB: a model with an inverse one-to-one (`card: Card @OneToOne(mappedBy="holder")`) that stopped the build now builds;
  a search that sends the inverse side's id (`cardCardId`) is refused with 400 (#422).
- Contract tests (`testCode: contract`): a layered lifecycle move gets `@access` cases (#409); a member sent with a new row
  carries a created row of each entity it refers to, and a row made for another entity passes that entity's `@invariant`s
  (#422). Where your application refuses a row made that way, your support class's `new<Entity>Row()` decides how it is made.
- `@Mask` options (`DIGITS(head, tail)`, `PARTS`, `ALL`, `using`, `scope = MaskScope.LIST`, #355 and #392) are new and
  opt-in: a project that writes only `@Mask(MaskType.X)` generates the same files and answers the same JSON. A contract
  support class you keep as your own lacks `assertExportedMasked` for a `LIST` field until you add it from
  `build/elasticore/contract/`; until then the run leaves that entity's export tests out and says so.

---

## Summary: there is nothing to fix

Raise the library version and nothing else. Leave `env.yml`, `build.gradle` and the model files
as they are.

```gradle
- implementation      'io.elasticore:elasticore-base:2.2.260703'
+ implementation      'io.elasticore:elasticore-base:3.0.261203'
```

**The generated source code does not change** - only a few places where a 2.x defect was fixed differ, and the list is in
`elasticore-history.md`. A project that generates with a hand-written `elcore` task or with `@ElastiCore`, as in 2.x, still calls the 2.x generator,
so the new 3.0 features (DDD, hexagonal, Kotlin,
TypeScript) are on only when you declare them.

This holds when you come from 2.2 (2.2.260703 or later). From 2.0.x or 2.1.x, the first build with any later generator -
3.0 with `output = 'v2'`, a hand-written task, or the last 2.2 - rewrites the files listed in "Coming from 2.0 or 2.1" below
once: those are 2.2 changes, recorded in the 2.2 history, not in `elasticore-history.md`. 3.0 adds nothing to that list,
so the diff of that first build is the list and nothing else.

### If you move to the Gradle plugin (`id 'io.elasticore'`): `output = 'v2'`

From 3.0.261028-rc3, if you declare nothing, the plugin **generates 3.0 code** (the v3 bundle of layered Java).
To keep the 2.x code as it is, write one line:

```gradle
elasticore {
    output = 'v2'      // the same code the 2.x generator wrote. The build calls the 2.x generator (elcore)
}
```

If you build without it, the generator looks for sources that 2.x generated (first line `//ecd:..._V2.x`) or for the record of the last run that ran in 2.x-compatible mode
(`build/elasticore/server.mode`), and **stops without writing any source** - this is so that a version bump alone does not rewrite hundreds of sources and change the behavior of search, refusal responses and access checks, which
is what would happen otherwise. As the message says, one of `output = 'v2'` (keep) or `output = 'v3'` (move to 3.0 code) is
all you need to write. For a single run, `-Pv2` / `-Pv3` also work. If the domain's `env.yml` has
`publisher.rules: [jpa-springboot]` (the value that the init wizard before 3.0.261028-rc3 wrote for layered
Java projects), that project also keeps the 2.x code.

The behavior that changes when you move to 3.0 code is in "If you want to use 3.0 features" below and in `elasticore-history.md`, and the code you need to touch is in
"2.x code: what to fix when you move from it" inside it.

The first build that moves with `output = 'v3'` also merges the files that 2.x generated and you **edited by hand** into the 3.0 code: it rebuilds the 2.x original of those files
in memory (`[elcore3] upgrade : ...`) and keeps your edits relative to the one whose hash matches the first line `//ecd:`.
Files you did not edit are rewritten as 3.0 code, and files whose base cannot be verified are skipped and reported, as before. This first build does all
domains at once (with `-Pdomain` it writes nothing and stops) - commit the
`.elasticore/generated-base.zip` that this build creates together with the generated files (`elasticore-env-guide.md` 9-2). Generate-once files (extension services and
controllers) belong to the developer, so if a 3.0 change overlaps your edited lines, the generator leaves the file as it is, with no conflict marker, and warns you to move the change by hand.
Generated files that 3.0 no longer produces are deleted, but a file that the remaining sources still use is kept, and the generator reports which file uses it
(`... is no longer generated, but ... still uses it - kept`) - see "Services and repositories" in the table below.
A project that generated with `@ElastiCore` on the application class removes it when it moves (and elasticore-base in `annotationProcessor` too) - if you leave it, every compile
makes the 2.x generator write 2.x code again, which mixes with the 3.0 code, and the merge takes that
as a developer edit.
The v3 bundle of layered Java (`jpa-springboot-v3`) uses more rules than the 2.x bundle - `@access`/`@owner` access checks
(`jpa-service-access`), refusal responses with an error code (`spring-api-errors`), and write protection for fields the server decides
(`jpa-write-guard`). In search, `like` ignores case, and keywords such as `gt` and `gte` become the same as the symbols. `@fetchjoin` associations are fetched with the root in a page
search, as in 2.x (from 3.0.261029-rc4 - the v3 service before that did not fetch them).

### Evidence

We compared the generated sources of the sample projects over the whole 3.0 development period:

```
2.2.260703 → 3.0.260829   generated domain source changes: 0 files
```

A few files show as modified, but all of them carry the `_V2.2` stamp and come from adding
entities to the sample model before 3.0. Also, regenerating with the current code
shows no difference from the committed tree.

### Coming from 2.0 or 2.1

The 2.2 line changed the output below. 3.0 with `output = 'v2'` writes what the last 2.2 writes, so a project generated
by 2.0.x or 2.1.x sees these changes on its first 3.0 build, once. Only a file whose content changed is rewritten; every
other file stays byte for byte as it is.

| What | 2.0 / 2.1 output | 2.2 and 3.0 (`output = 'v2'`) | Since | What to do |
|---|---|---|---|---|
| Repository with no custom method | `import <dto>.*;` and `import <enums>.*;` | Not imported | 2.2.260415 | Code in the repository's preserved block that names a DTO or an enum: import it in the block |
| `XxxRepositoryHelper` | `import <dto>.*;` | Not imported | 2.2.260415 | The same |
| Entity whose `@extend` parent is in another domain | `extends com.x.common.entity.Parent` | `import com.x.common.entity.Parent;` and `extends Parent` | 2.2.260415 | Nothing |
| The nested relation field added to a DTO automatically (`CustomerDTO customer` next to `customerCustomerId`) | `@Schema(description = "...")` | Also `accessMode = Schema.AccessMode.READ_ONLY` | 2.2.260703 | Nothing: it changes the OpenAPI document only, not the JSON |
| DSL checks: an enum value longer than its field, `!` after an annotation (`@onetomany!`), a relation annotation on a base type, a type or `@fk` target that does not exist | Not checked | `DSL_WARN`, and `elcore` - so the plugin build - **fails** | 2.2.260415 | Fix the model line the message names |
| First line `//ecd:..._V1.0` | `_V1.0` (every generator built before 2026-03-01) | `_V<major.minor>`, written only into a file whose content changed | - | Nothing: a file that keeps `_V1.0` did not change |

---

## What still changes (all bug fixes)

### 1. Location and encoding of `schema.yml`

| | 2.x | 3.0 |
|---|---|---|
| Location | repository root (the module's file was not updated) | next to its own blueprint |
| Encoding | platform default (Korean Windows = MS949) | UTF-8 |

**What to do**: the old `schema.yml` at the repository root is no longer updated, so
delete it. If Korean labels were garbled, they are now correct.

### 2. Generated code goes into the module that holds the model

The problem where, in some setups, generated code leaked into the repository root is fixed.

**What to do**: if the repository root holds a bundle of generated files you cannot identify, that is
this problem. Delete it. It is generated again in the right place.

### 3. `DTOUtils.getMetaInfo(Class)` → `getMetaInfo(Class<T>)`

This was a problem where the IDE showed a raw type warning at the call site in the generated controller.

**What to do**: nothing. The signature descriptor
(`(Ljava/lang/Class;)Ljava/util/Map;`) is the same, so existing
binaries keep working without recompiling.

### 4. The DSL validation 3.0 adds does not react to 2.2 models

The `DSL_WARN` that **3.0 adds**
applies only to the syntax of the DDD bundles (`@root`, `commands:` ...), so a model that passes on 2.2 passes on 3.0, and a `-Pmode=valid` CI does not
suddenly fail. A 2.0/2.1 model meets the checks 2.2.260415 added for the first time, and any one of them fails `elcore` ("Coming from 2.0 or 2.1" above). Moving to the 3.0 code (`elcore3`), an enum value longer than its field stops the build there too from the release after 3.0.261119 (before, a warning).

### 5. `supportAI` is removed

A domain with `supportAI: true` gets its service without Spring AI tools, and the generation prints a warning.
**What to do**: take the line out of `env.yml`, and delete the `@Tool` methods that an `XxxService` written by 2.x still has
(`elasticore-env-guide.md` chapter 3).

---

## 3.0 features, if you want them (optional)

From here on, do it **only when you want to**. With a hand-written 2.x task or with `output = 'v2'`, the behavior stays 2.x.

### What you get

| Bundle | Content |
|---|---|
| `jpa-springboot` | The same code as 2.x (same as `output = 'v2'`) |
| `jpa-springboot-v3` | The 3.0 code of layered Java - the plugin default (from 3.0.261028-rc3) |
| `ddd-springboot` | Aggregate boundaries, invariants, domain events, value objects |
| `hexagonal-springboot` | The above + inbound ports, hexagonal package layout |
| `*-kt` | The Kotlin versions of the three above |
| `ts-model` | DTOs, enums and a typed REST client for the browser |

### How to turn it on

The domain's `env.yml`:

```yaml
elasticore:
  config:
    publisher:
      rules: [ddd-springboot]
```

**Note: the rule engine reads this setting.** The rule engine is a separate entry point from the `@ElastiCore` annotation
processor, and a normal build does not look at this setting. For how to
run it, see "Running the rule engine in your project"
in `elasticore-rule-guide.md`.

**`like` in search ignores case.** In v3 bundles (except layered Java that keeps the 2.x code - the plugin default,
hexagonal and DDD, `-Pv3`, every Kotlin build), `@search(like)` on a string field is a case-insensitive contains search, like `%__%`. To make it
case-sensitive as in 2.x, change it to `@search(%_%)`. The comparison uses `lower(column)`, so if a contains search was
backed by an index such as `pg_trgm`, recreate that index on `lower(column)`.

**`@fetchjoin` and `table.autoJoin` work as in 2.x in v3 bundles too (from 3.0.261029-rc4).** `withJoinFetches()` is generated in the
CoreService, and the page search (`findBySearch`) fetches those associations with the root (LEFT JOIN FETCH, not in the count
query). Code in an extension service that calls `withJoinFetches()` also compiles. In v3 it is generated only for entities that have such an association
(2.x generates it in every CoreService - see the table below), and it does not apply outside the page search (`findAll`, `listBySearch`).
The v3 service up to 3.0.261028-rc3 did not fetch them, so it read the associations row by row (N+1), and only warned at generation time.

### Moving a project 2.x generated to the 3.0 code, step by step

1. **Build as it is.** Keep `elasticore { output = 'v2' }` (or the 2.x task) and run `./gradlew build`: the starting point
   compiles and its tests pass. Commit it - the steps below are judged against it.
2. **Check before you move** (from 3.0.261113-rc13): `./gradlew elcoreMigrationCheck` runs the first 3.0 build with nothing
   written - no source, no delete, no `.elasticore/generated-base.zip` - and writes `build/elasticore/migration-check.md`:
   - generated files the build would remove or no longer write that code of yours uses, a repository's
     `helper.getXxx()` included - give those entities `@repository` (or `@service` / `@expose`) first;
   - files you edited that would conflict, be kept as yours, or stay the 2.x code (base not confirmed);
   - imports a merge would take out of a file you wrote more into.
   Change the DSL and run the check again until nothing in its first section is left.
3. **Move.** `elasticore { output = 'v3' }` and `./gradlew compileJava`. The statuses it prints are the ones the check
   printed. Resolve each `CONFLICT`, take over what a `KEPT` line names, then fix what the table below says.
4. **Test.** Run the tests and call the API: what changes in behaviour is in the table (validation before a save, a
   delete row by row, `like` ignoring case). Commit `.elasticore/generated-base.zip` with the sources - the next build merges against it.

### 2.x code: what to fix when you move from it

If a project that used code generated by 2.x (or `output = 'v2'`) moves to the v3 bundle, the differences below
show up at compile or test time. They are what actually came up when moving a project with 9 domains.

| What | 2.x code | v3 code | What to do |
|---|---|---|---|
| Entities that get a service and repository | `XxxRepository` if it has a key; if it has a `@template` or `@searchable` DTO, also `XxxCoreService`, `XxxService` and the controller (even without `@service` or `@expose`) | Only entities that declare `@expose` (up to the controller), `@service` (without a controller) or `@repository` (the repository and `helper.getXxx()` only, from 3.0.261113-rc13) | Write `@expose` on that entity's line (up to the controller as in 2.x - a controller you did not edit is replaced by the 3.0 one). An entity your code only reads and writes through `helper.getXxx()` takes `@repository` - no service, no API. If you write none of them, that entity's 2.x service and repository are deleted when nothing uses them any more |
| `@table(note)` with `table.prefix: el_` in env.yml | The prefix before the `@table` name: `el_note` (and `@table(el_def)` is `el_el_def`) | The same from 3.0.261116-rc16. v3 up to 3.0.261115-rc15 used the `@table` name alone (`note`): `relation "note" does not exist` at run time | Nothing. If you rewrote `@table` with the prefix for those versions (`@table(el_note)`), write it back (`@table(note)`): `elcoreMigrationCheck` lists each `@table` that starts with the prefix and the table it maps to (`el_el_...`, right for a 2.x database); the build says nothing |
| `clob` / `blob`, or a `@Lob` you added by hand | `clob` was not mapped (use `text`) | From 3.0.261116-rc16, long text / binary in the row (text / bytea on PostgreSQL). Up to 3.0.261115-rc15 a `@Lob`: PostgreSQL keeps the value apart and the column holds its number (oid); `ddl-auto: validate` refuses a `text` column | Remove a `@Lob` you added to a `String` on PostgreSQL, and move the rows it wrote (`lo_get(oid)`) into the text column |
| Entity constructor that takes the key | `new Order(id)` | None (default constructor only) | For a reference to put into an association, use `repository.getReferenceById(id)`; build test data with the default constructor and setters |
| `@abstract` entity with a key | An abstract `@Entity` (only one without a key is a `@MappedSuperclass`); with a service, the mapper's `new X()` does not compile | `@MappedSuperclass`: no table, and a repository for it cannot start ("Not a managed type") | For a root read polymorphically, write `@abstract(entity)`, which keeps `@jpa:Inheritance` and has no create |
| A file you wrote more into (merged), whose code uses a class through a 2.x wildcard import (`import ...dto.*;`) | The wildcard | The generated code imports its classes one by one | Nothing to do from 3.0.261113-rc13: the merge keeps a 2.x wildcard you kept while the generated code still imports from that package. Before, it was dropped and your code did not compile (`cannot find symbol`); add the import by hand there. A class two kept wildcards both have is ambiguous: import it by name |
| Imports used by code inside a preserved block (`// !----` ~ `// ----!`) | Compiled thanks to `*` imports such as `jakarta.persistence.*` and `java.util.*` | Imports only what the generated code uses | Write the imports the block uses in the preserved block under `package` ("Preserved blocks for user code" in `elasticore-dev-guide.md`). From 3.0.261114-rc14, `elcoreMigrationCheck` lists the imports a block may need ("Imports the build would take out of your files") and `elcore3` warns about them |
| `@fetchjoin`, `table.autoJoin` | Fetched with the root in a page search by `withJoinFetches()` | The same - from 3.0.261029-rc4 (v3 up to 3.0.261028-rc3 did not fetch them, see above) | Nothing. A query you wrote with `JoinSpec.fetchJoin()` instead when moving to v3 up to rc3 keeps working |
| `withJoinFetches()` in CoreService | In every CoreService - an empty Specification that adds no condition when there is no association to fetch | Only in entities that have an association to fetch (`@fetchjoin`, `table.autoJoin`) | An extension service of an entity without such an association fails to compile if it calls it. The call did nothing in 2.x either, so remove `.and(withJoinFetches())` |
| `@writeonly`, `@nooutput` values | Copied entity -> DTO (dropped only from the JSON response) | Not copied | If server code needs the value, read it from the entity |
| CoreService `save(dto)` | If the key already exists, overwrites that row | Bean Validation first (`ConstraintViolationException`); if the key already exists, `DuplicateKeyException` | Change calls for existing rows to `update(dto)` |
| CoreService `update(dto)` | No validation | Bean Validation first (by default only the values sent) - a validation error comes before a missing-key error | |
| CoreService `delete(searchDTO)` | Deletes by condition in one statement (bulk DELETE) | Deletes the found rows one by one - entity listeners and cascade work | |
| CoreService `updateBySpecification` | One bulk UPDATE | Reads each row, changes it with the mapper and saves - version, audit fields and `beforeSave` apply | |

The service tests that 2.x generated (`*ServiceTest`) pin with mocks the repository methods that the 2.x CoreService calls.
The v3 CoreService calls other methods (`deleteById` is `findById` then `delete`, `delete(searchDTO)` is `findAll` then
`delete`), so those tests do not fit - fix them to match the new calls, or delete them (`testCode: "true"` does not generate them for v3 Java code).

### How to roll back

Delete the `publisher.rules` line. For a layered Java project that uses the plugin and wants to go back to 2.x code, write
`elasticore { output = 'v2' }`. There is nothing else to roll back - but with merge on, which is the default, the generated files of 3.0 code have no first line `//ecd:`,
so the 2.x generator overwrites those files (controllers and extension services too) with 2.x code. Move the
edits you made in them back from git.

---

## Moving up to Spring Boot 4 (3.0 only)

ElastiCORE 3.0 supports Spring Boot 4.0 (2.2 supports up to Spring Boot 3).
If you change the runtime dependency from `elasticore-springboot3` -> `elasticore-springboot4` and raise the Boot plugin to 4.x,
ElastiCORE reads the Boot version and generates enums and the outbox to fit Jackson 3.
For the detailed steps and what you fix yourself, see chapter 3-1 of `elasticore-env-guide.md`.

---

## Frequently asked questions

**Q. Do I have to change everything at once?**
No. `publisher.rules` is a per-domain setting. You can switch only one domain to DDD
and leave the rest as they are.

**Q. Does it work with multiple modules?**
Yes. The `elasticore.modules` system property is supported by both entry points,
and the `module://` cross-module namespace redirect is unchanged.

**Q. I have files where I edited generated code by hand.**
Your edits stay. `output = 'v2'` is the same as 2.x: it detects edits by content hash and does not touch them,
and a file with the `// Initially generated by ElastiCORE; no longer managed` mark is not rewritten after its first generation.
3.0 code (`output = 'v3'`) keeps edited files following the DSL: it merges DSL changes while keeping your edits, files with the mark
(controllers, extension services ...) are generated again until you touch them, and after you edit them they accept only the changes that do not overlap your edited lines
(if they overlap, the file is left as it is and a warning is given). Files edited under 2.x are taken over by the first build - only files whose original generated version can be
verified by the hash in the first line `//ecd:`, and the rest are skipped as before (see the section "`output = 'v2'`" above, `elasticore-env-guide.md` 9-2).

**Q. How do I roll back?**
A project that has kept 2.x code (`output = 'v2'`, hand-written 2.x task) only needs to put the version back. 3.0 leaves no state
behind - but the old files you deleted in 1 and 2 above are generated again in the wrong place if you go back to 2.x.
A project that moved to 3.0 code (`output = 'v3'`, the plugin default) must not just put the version back. With merge on, which is the default, the files 3.0 wrote
have no first line `//ecd:`, so the 2.x generator does not see them as edited and overwrites them with 2.x code - your edits in them
are lost. The same applies to files with the `// Initially generated by ElastiCORE` mark, such as controllers and extension services (2.x looks for
that mark only below the first line `//ecd:`). Files that only 3.0 created are not deleted and stay, and `.elasticore/generated-base.zip` is not read by 2.x.
Put the sources back to the commit before the move, then lower the version. (A project that generated with `elasticore { merge = false }` has
`//ecd:` in its files, so 2.x also skips the edited files.)

**Q. Do the plugin and the runtime library have to be the same version?**
Yes. Raise `id 'io.elasticore'` and `elasticore-springboot3` (or `-springboot4`) together: the plugin's version is the generator's,
and the code it generates calls runtime classes of that version - `SortCheck` from 3.0.261124, `RefusedWrite` from 3.0.261128. An
older runtime does not compile it.

**Q. Is there an SBOM of ElastiCORE's libraries?**
Yes, from 3.0.261127. Each published artifact - `elasticore-base`, the two runtime libraries and the Gradle plugin - has a CycloneDX
SBOM (its runtime dependencies with versions, purls, hashes, licenses and suppliers), signed like the jar: on Maven Central as
`<artifactId>-<version>-cyclonedx.json` (and `.asc`) next to each jar, and attached to each GitHub release. Give that file to a
customer or a security review; GitHub's own SPDX export has no hashes or suppliers. The generated code and the jars are unchanged.
