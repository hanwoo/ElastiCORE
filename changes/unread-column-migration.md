### Bug Fixes (DDL - a column whose type does not resolve)

#### A column the schema reader leaves out is no longer migrated as a drop
- Why (issue 447): a field whose type does not resolve - a typo such as `pinnedMemo: PinnedKind!` for `boolean` - is
  generated as a plain field with no column type, and the reader of the entity sources left its column out with a
  warning. With `migration = 'flyway'` the run then wrote a migration whose only statement was the commented
  `-- ALTER TABLE board DROP COLUMN pinned_memo;` and took the column out of `schema-state.json`; once the type was fixed,
  the next run wrote `ALTER TABLE board ADD COLUMN pinned_memo BOOLEAN;` again, which PostgreSQL refuses
  (`column "pinned_memo" of relation "board" already exists`) and which stops Flyway. Under `./gradlew -t classes` a typo
  saved for a moment is enough.
- Now: when a column left out for that reason is one the migration history's `schema-state.json` holds, the run writes
  no migration for that group and leaves the state as it is, as it already does for a table it cannot read, and says
  why: `[elcore3] ddl: Board.pinnedMemo (board.pinned_memo) has no column type, so its column was not read, and
  src/main/resources/db/migration/schema-state.json holds it - a migration now would drop it; no migration was written
  for the project and the state is as it was. Fix the type and build again`. It is a warning, not a failure: the code
  does not compile with the unresolved type anyway. The run after the fix finds nothing changed and writes nothing.
- Unchanged: a column left out that the history never held (a type the reader has no column type for, from the
  start) holds nothing back, so a project whose history never had such a column writes its migrations as before.
  `schema-{db}.sql`, written again on every run, is the model as it is read - without the column while the type does
  not resolve, as before. Without `migration`, nothing else changes. Generated code is not touched.
- Not in this change: writing no migration at all in a continuous build (the issue's second suggestion).
- Checked: `DdlMigrationTest.aColumnNotReadIsNotMigratedAsADrop` (H2 and PostgreSQL, Flyway): the first run writes
  the history, the typo writes no migration and leaves `schema-state.json` byte for byte, the fix writes no `ADD
  COLUMN`; it failed before the change. `withoutMigrationsAColumnNotReadIsLeftOutOfTheSchemaUntilItsTypeIsFixed`: the
  plain DDL path as before. `DdlMigrationTest`, `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `JpaSchemaReader`, `DdlRun`, `DdlMigrationTest`, environment guide (en, ko).
