### New Features (DDL - the tables as ChartDB diagrams)

#### `elcoreErd` writes the tables the DDL is written for as ChartDB diagrams, one for each database
- Why (issue 357): a model is easier to review as an ERD. The first converter (`feature/chartdb`) read the model a
  second time and worked out names, types and keys itself, so its diagram was not the database ElastiCORE generates:
  a table prefix before `@table` left out, no parent table of a JOINED hierarchy, no join, audit or outbox table,
  PostgreSQL enum and composite types the database does not have, and relationships against ChartDB's direction.
- Now: `./gradlew elcoreErd` - an on-demand task, run after `elcore3` - takes `elcoreDdl`'s path and, instead of the
  DDL, writes `build/elasticore/erd/{group}/{db}.json` for each database of each group (the project's by its name, a
  domain's with `ddl.separate: true` by the domain's) from the same `Schema` each `schema-{db}.sql` is written from
  (`ChartDbErd`, in `elasticore-base`), in that database's types (`Database.type`). The model is not read again: the
  tables, columns, keys and foreign keys are the DDL's. It follows `ddl {}` and each domain's `ddl` in env.yml with no
  setting of its own; a project that names no database gets one PostgreSQL diagram. Each domain is an area; a
  relationship's source is the table referenced and its target the table that holds the key, one relationship for
  each column of a key of several; a key that is its table's key or unique is one-to-one. No custom type is written.
  The same schema gives the same file.
- With the DDL: `ddl { erd = 'chartdb' }` has the build that writes the DDL (`elcore3`, or `elcoreDdl` for a project
  that keeps the 2.x code) also write each group's tables as one diagram, `build/elasticore/erd/{group}.chartdb.json`,
  in the types of the first database of the group's `databases`. The DDL is written as ever; `chartdb` is the one
  value taken, another stops the run; `elcoreErd` writes its diagram for each database either way.
- The layout: `ddl { erdLayout = file('docs/shop.chartdb.json') }` names a diagram exported from ChartDB. A table
  found in it by its name (with its schema) keeps its position, colour and area, and its areas and notes are kept -
  each only as a text or a number; nothing else of the file is read, and a table it does not have is set under the
  picture. A file that is missing or no JSON object stops the run and is named.
- Unchanged: a build that neither runs `elcoreErd` nor says `erd` writes no diagram and passes nothing of it to the
  generator; the domains of the tables are worked out only for a diagram -
  `elcoreRulesCheck -Pstrict` and `elcoreTreeCheck` are as they were, and no generated source changes. `elcoreErd`
  writes no DDL and no migration. No DSL word is added, and there is no diagram-to-model import, no sidecar file and
  no verify task: the diagram is an output.
- No code of ChartDB's (AGPL-3.0) is used: the colours and the type ids are data tables (`ChartDbLayout`,
  `ChartDbTypes`), taken from the first converter's lists. The numbering of the elements, the key order of the JSON
  and the automatic placement follow that converter's `ChartDbIo.diagram`, `Json.write` and `Layout`, by the author of
  issue 357.
- Checked: `ChartDbErdTest` writes hand-built schemas (columns and types for the four databases, indexes,
  cardinality, numbering, placement, the layout of an exported diagram, the JSON). `DdlErdTest` runs the task's path:
  nothing without it; a diagram per database of each group and no DDL, with JPA and MyBatis domains, a domain left out
  and one with a database of its own; PostgreSQL when no database is named; the directory and name; the layout; what
  stops the run; with `erd = 'chartdb'`, the DDL and a diagram of each group beside it, and a value it does not take.
  `SampleErdTest` draws each sample with a committed `schema-postgresql.sql` - the pet store, elasticore-template (its
  committed 2.x code), elasticore-template-ddd and elasticore-template-kt: a diagram for each of the four databases,
  with the tables of each committed `schema-{db}.sql`, and the PostgreSQL one with its columns in order and its
  foreign keys, each from the table referenced to the table that holds the key - and the MyBatis pet store, with the
  tables and columns of its migrations' `schema-state.json`. `ElastiCorePluginTest` checks the task's settings, that
  no other task gets them, and that `erd = 'chartdb'` reaches the runs that write the DDL.
- Files: `ChartDbErd`, `ChartDbLayout`, `ChartDbTypes`, `ChartDbJson` (new), `DdlConfig`, `DdlRun`, `RulesGenRunner`,
  `DdlSpec`, `ElastiCorePlugin`, the env guide's section 9-1 (en, ko), `SampleErdTest`, `ChartDbErdTest`, `DdlErdTest`,
  `ElastiCorePluginTest`.
