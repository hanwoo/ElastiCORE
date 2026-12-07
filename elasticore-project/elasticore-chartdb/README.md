# elasticore-chartdb

[한국어](README.ko.md)

Converts between a [ChartDB](https://github.com/chartdb/chartdb) diagram (the JSON that
"Export > JSON" writes and "Import > JSON" reads) and an ElastiCORE blueprint, in both directions.

```
ChartDB diagram JSON  --to-yaml-->  <blueprint>/<domain>/env.yml
                                    <blueprint>/<domain>/model/*.yml
                                    <blueprint>/chartdb.yml          (sidecar)
ChartDB diagram JSON  <--to-json--  the same blueprint, with or without the sidecar
```

## Use

```bash
# diagram -> blueprint
./gradlew :elasticore-project:elasticore-chartdb:chartdbToYaml \
    -Pjson=shop.chartdb.json -Pblueprint=src/main/resources/blueprint \
    -Pdomain=shop -Ppackage=com.acme.shop [-Pexpose=20] [-Pforce=true]

# blueprint -> diagram
./gradlew :elasticore-project:elasticore-chartdb:chartdbToJson \
    -Pblueprint=src/main/resources/blueprint -Pjson=shop.chartdb.json [-Pname=Shop] \
    [-Pdatabase=postgresql|h2|oracle|sqlserver] [-Parchitecture=hexagonal] [-Poutput=v2] \
    [-Pcomments=true|all] [-Pdefaults=true] [-PoracleVersion=23]

# a diagram written from a hand-written blueprint and edited: only the lines that declare the edits change
./gradlew :elasticore-project:elasticore-chartdb:chartdbSync \
    -Pjson=build/petstore.chartdb.json -Pblueprint=src/main/resources/blueprint \
    [-Parchitecture=hexagonal] [-PdryRun=true]

# there and back; reports anything that did not survive
./gradlew :elasticore-project:elasticore-chartdb:chartdbVerify -Pjson=shop.chartdb.json [-Pwork=build/chartdb-verify]
```

Relative paths are resolved against the repository root. The same commands are available as
`io.elasticore.chartdb.ChartDbConverter to-yaml|to-json|verify --key=value ...`.

## What goes where

The model goes to the DSL; the picture, and what a database knows that the DSL has no word for,
goes to the sidecar `chartdb.yml`. The sidecar holds only the difference between the diagram and
what the blueprint already says, so the model is never described twice.

| ChartDB | Blueprint DSL |
|---|---|
| table, schema | `entity @table(name) @schema(name)`; one `model/<schema>.yml` per schema |
| view, materialized view | `entity @immutable` (materialized: flag in the sidecar) |
| column type, size, precision/scale | DSL type, `string(40)`, `decimal(12.2)` |
| a type the DSL lacks (`jsonb`, `inet`, arrays, ...) | nearest DSL type + `@columnDef('...')` |
| NOT NULL / primary key / auto increment / UNIQUE | `!` / `@id` / `@sequence` / `@unique` |
| default | `@default(...)` (from a blueprint someone wrote, drawn only with `-Pdefaults=true`) |
| column and table comments | `-- comment` |
| foreign key (many-to-one, one-to-one) | entity reference, `@OneToOne` |
| foreign key that is part of a composite key | `@id @fk(Entity.field)` |
| many-to-many | `List<Entity> @ManyToMany` |
| index | `@Index(name=..., columnList=..., unique=...)` |
| check constraint | `@min`/`@max` where it is a range; the constraint itself, which the DSL has no word for, stays in `chartdb.yml` |
| enum custom type | `enum @db(code) @json(code)` in `model/enum.yml` |
| composite custom type | `entity @embeddable`, used with `@Embedded` |

In the sidecar: table position, size, colour, order and area; areas; notes; view dependencies;
index type (btree, gin, ...) and comment; collation; relationship names; and any single value the
DSL form cannot carry exactly (for example the original text of a comment that had to be rewritten).

A blueprint without a sidecar converts too: tables are laid out in columns and each domain
(bounded context) or schema becomes an area.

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
- **Diagram to an existing blueprint** is `chartdbSync`: it changes the lines that declare what was
  edited and no other. Nothing edited, no file written; only the picture edited, only `chartdb.yml`
  written. What no single line declares (a column of an embedded value or of a parent, a table the
  generated code makes, a removed table) is not applied and is reported as `NOT APPLIED`.

## Verified

- `samples/shop/shop_chartdb.json` (online shop: member, catalog, inventory, sales, shipping,
  report; 28 tables, 34 relationships, 12 custom types, 6 areas, 2 notes, 4 view dependencies) goes to
  a blueprint and comes back byte for byte. It is generated by `samples/shop/build_shop_erd.py`.
- ChartDB's 50 bundled template diagrams round-trip with no difference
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

- ids are not kept: ChartDB assigns new ones on every import, so diagrams are compared by name.
- A view's SQL is not part of ChartDB's diagram format, so there is none to convert.
- A view without a primary key gets one column marked `@id` in the DSL (JPA needs one); the diagram
  keeps the column as it was.
