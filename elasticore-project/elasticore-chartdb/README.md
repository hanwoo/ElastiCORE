# elasticore-chartdb

[한국어](README.ko.md)

Converts between a [ChartDB](https://github.com/chartdb/chartdb) diagram (the JSON that
"Export > JSON" writes and "Import > JSON" reads) and an ElastiCORE blueprint, in both directions.

```
ChartDB diagram JSON  --to-yaml-->  <blueprint>/<domain>/env.yml
                                    <blueprint>/<domain>/model/*.yml
ChartDB diagram JSON  <--to-json--  the same blueprint
```

Neither side gets what only the other has: no position, colour, note or index type goes into the YAML,
and no `@access`, `@search`, DTO or port into the JSON - nor is either kept in a file beside the other.
Instead, given the other side's file there is (`-Pbase`), a conversion compares with it and changes in
it only what was added, removed or changed; the rest of that file stays as it is.

## Use

```bash
# diagram -> a new blueprint
./gradlew :elasticore-project:elasticore-chartdb:chartdbToYaml \
    -Pjson=shop.chartdb.json -Pblueprint=src/main/resources/blueprint \
    -Pdomain=shop -Ppackage=com.acme.shop [-Pexpose=20] [-Pforce=true]

# diagram -> the blueprint there is: only the lines that declare the edits change
./gradlew :elasticore-project:elasticore-chartdb:chartdbToYaml \
    -Pjson=shop.chartdb.json -Pbase=src/main/resources/blueprint [-Parchitecture=hexagonal] [-PdryRun=true]

# blueprint -> a new diagram
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=src/main/resources/blueprint -Pjson=shop.chartdb.json [-Pname=Shop] \
    [-Pdatabase=postgresql|h2|oracle|sqlserver] [-Parchitecture=hexagonal] [-Poutput=v2] \
    [-Pcomments=true|all] [-Pdefaults=true] [-PoracleVersion=23]

# blueprint -> the diagram there is: only the tables, columns, indexes and relationships the blueprint changed
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=src/main/resources/blueprint -Pbase        # -Pjson unsaid: docs/<domain>.chartdb.json

# chartdbSync -Pjson=... -Pblueprint=... is chartdbToYaml -Pbase

# there and back; reports anything that did not survive
./gradlew :elasticore-project:elasticore-chartdb:chartdbVerify -Pjson=shop.chartdb.json [-Pwork=build/chartdb-verify]
```

Relative paths are resolved against the repository root. The same commands are available as
`io.elasticore.chartdb.ChartDbConverter to-yaml|to-json|verify --key=value ...`.

## What goes where

The model goes to the DSL. The picture, and what a database knows that the DSL has no word for, stays
in the diagram file.

| ChartDB | Blueprint DSL |
|---|---|
| table, schema | `entity @table(name) @schema(name)`; one `model/<schema>.yml` per schema |
| view, materialized view | `entity @immutable` (materialized: in the diagram only) |
| column type, size, precision/scale | DSL type, `string(40)`, `decimal(12.2)` |
| a type the DSL lacks (`jsonb`, `inet`, arrays, ...) | nearest DSL type + `@columnDef('...')` |
| NOT NULL / primary key / auto increment / UNIQUE | `!` / `@id` / `@sequence` / `@unique` |
| default | `@default(...)` (from a blueprint someone wrote, drawn only with `-Pdefaults=true`) |
| column and table comments | `-- comment` |
| foreign key (many-to-one, one-to-one) | entity reference, `@OneToOne` |
| foreign key that is part of a composite key | `@id @fk(Entity.field)` |
| many-to-many | `List<Entity> @ManyToMany` |
| index | `@Index(name=..., columnList=..., unique=...)` |
| check constraint | `@min`/`@max` where it is a range; the constraint itself, which the DSL has no word for, stays in the diagram |
| enum custom type | `enum @db(code) @json(code)` in `model/enum.yml` |
| composite custom type | `entity @embeddable`, used with `@Embedded` |

In the diagram only: table position, size, colour, order and area; areas; notes; view dependencies;
the ids; index type (btree, gin, ...) and comment; collation; check constraints; relationship names; and
any value the DSL form cannot carry exactly (for example the original text of a comment that had to be
rewritten). to-yaml lists them by kind (`not carried into the blueprint`).

Without `-Pbase`, to-json lays the tables out in columns and makes each domain (bounded context) or
schema an area. With it, the file's own layout, ids and everything the blueprint does not hold stay.

**What is a change.** The two sides say some facts in words of their own (ChartDB's
`timestamp_with_time_zone` and the blueprint's `timestamptz`, a many-to-many relationship and a join
table, `serial` and an `int` with identity). So the file given as `-Pbase` is also read as
a blueprint would hold it - written as a blueprint and read back - and an element is changed only where the
blueprint now says it otherwise than it would say the file's. An element the blueprint cannot hold at all
is the file's alone and stays. The same holds for to-yaml `-Pbase`: ChartDB's words alone, or what the
blueprint does not hold, change no line.

## Round trips with a blueprint someone wrote

- **Blueprint to diagram** reads the blueprint alone and draws the tables of the generator's DDL: an
  enumeration is the `varchar` of its stored code, an `@Embedded` value its holder's columns, and the
  join, audit and outbox tables are drawn too. `-Parchitecture` (`layered`, `ddd`, `hexagonal`, with
  `/kotlin` for Kotlin) is the value of the project's `build.gradle`. `SchemaSqlTest` holds the diagram
  to the committed `db/schema-postgresql.sql` of the pet store and the three JPA templates: tables,
  columns in order, keys, foreign keys, indexes.
- **A diagram for each database of the DDL**: `-Pdatabase` (`postgresql` by default; `h2`, `oracle`,
  `sqlserver`) says the columns in the words of the project's DDL for that database (env guide 9-1,
  `db/schema-{db}.sql`), by the generator's own `Database.type()`, so the SQL ChartDB exports declares the
  tables that DDL declares. As in the DDL there is no comment and no `DEFAULT` unless asked for
  (`-Pcomments`, `-Pdefaults`); `-PoracleVersion=23` makes Oracle's boolean a `BOOLEAN`. H2 is a `generic`
  diagram, and a size ChartDB's export would drop is in the type's name (`varchar2(30 char)`,
  `datetime2(6)`). Held to all four DDLs of the four samples by `SchemaSqlTest` and
  `tools/chartdb-check-samples.sh`. ChartDB's SQL has no sequence, and quotes every name: on Oracle and H2
  remove the quotes before running it.
- **Diagram to an existing blueprint** is `chartdbToYaml -Pbase` (or `chartdbSync`): it changes the lines
  that declare what was edited and no other. Nothing edited - or only the picture - no file written.
  What no single line declares (a column of an embedded value or of a parent, a table the
  generated code makes, a removed table) is not applied and is reported as `NOT APPLIED`.

## Verified

- `samples/shop/shop_chartdb.json` (online shop: member, catalog, inventory, sales, shipping,
  report; 28 tables, 34 relationships, 12 custom types, 6 areas, 2 notes, 4 view dependencies) goes to
  a blueprint and, back into itself (`-Pbase`), comes back byte for byte. It is generated by
  `samples/shop/build_shop_erd.py`. A column and a table added in the blueprint change only those in it.
- ChartDB's 50 bundled template diagrams round-trip with no difference, and to-yaml `-Pbase` of each
  into the blueprint written from it changes no line
  (`./gradlew :elasticore-project:elasticore-chartdb:test -Dchartdb.extra=<dir of json>`).
- The diagrams of the pet store's and the three JPA templates' blueprints, for each of `postgresql`,
  `h2`, `oracle` and `sqlserver` (16 in all): ChartDB's own import accepts them, what it exports again
  changes nothing in the blueprint, and its SQL export has the tables, columns, keys, foreign keys and
  indexes of `db/schema-{db}.sql` (ChartDB 1.21.0, `tools/chartdb-check-samples.sh`).
- The blueprint written from the shop diagram is accepted by `elcore3`, and the generated code
  compiles (hexagonal and ddd on Spring Boot 4; layered on Spring Boot 3). This one was checked in
  2026-11 and has not been run again since upstream main was merged and the converter changed.

## Checking against ChartDB itself

```bash
bash elasticore-project/elasticore-chartdb/tools/chartdb-check.sh elasticore-project/elasticore-sample-petstore hexagonal
```

Clones ChartDB (once), reads the blueprint's diagram with ChartDB's own import, checks that what
ChartDB exports again changes nothing in the blueprint, and compares ChartDB's SQL export with the
project's `db/schema-{db}.sql` (the database is the third argument, `postgresql` by default): tables, columns, keys, foreign keys, indexes. Needs git, Node.js
and Python 3. Constraint names are ChartDB's own and are not compared; a sequence, which a diagram
cannot hold, is reported and is no failure.

## Limits

- Elements are matched by name as written, case and all, not by id: ChartDB assigns new ids on every
  import. With `-Pbase` the file's ids are kept; without it they are numbered anew.
- A rename is found before: a table removed and one added whose names are alike and whose columns are
  mostly the same, a column removed and one added of the same type whose names are alike or that sit in
  the same place. In the diagram the element is renamed and keeps its id, place and relationships; in the
  blueprint the entity or field is renamed - or, where something else names it, keeps its name and gets
  `@table(...)` / `@Column(name=...)`. Two candidates as good as each other: no guess, removed and added.
- The diagram file is the project's `docs/<domain>.chartdb.json` where `-Pjson` is not given, committed
  with the blueprint.
- A view's SQL is not part of ChartDB's diagram format, so there is none to convert.
- A view without a primary key gets one column marked `@id` in the DSL (JPA needs one); the diagram
  keeps the column as it was.
