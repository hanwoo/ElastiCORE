### Bug Fixes (model - the relation of a `@OneToOne` field)

#### `RelationType.ONE_TO_ONE` is named `oneToOne`, so the relation model finds `@OneToOne`
- Why: `RelationType.ONE_TO_ONE` was named `ontToOne`. `AbstractDataModel.setRelationship` asks a field for the
  annotation of that name, so it never found `@OneToOne` (the loader stores `onetoone`). The field fell through to the
  branch for any field of an entity type, which records the same one-to-one edge - so for a valid relation nothing
  generated was wrong, and nothing generated changes. Only combinations that are no valid relation take another branch
  now (`X @OneToOne @embedded`, `List<X> @OneToOne`); no blueprint in the repository has one. Every other reader (the 2.x publishers, the rules, Ossie, MyBatis) asks for `onetoone`.
- Checked: `OneToOneRelationTest` - the name of each relation type is the word the loader stores (fails without the
  change), and an entity with `@OneToOne` has one `ONE_TO_ONE` edge. `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF /
  2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `RelationType.java`, `OneToOneRelationTest.java` (new).

### Documentation (annotation and DSL guides - `mappedBy`)

#### The guides no longer show `@relation(mappedBy=...)` as a DSL annotation
- Why: the annotation guide's relation examples ended with `address: Address @relation(mappedBy="market_post_id")`,
  and the DSL guide's field table listed `@relation(mappedBy="field")`. No code reads `@relation`: it is how
  `schema.yml` describes the other side of a relation. A project that copied it had the annotation dropped
  without a word: the field stayed what it is without it (a reference to an entity is a `@ManyToOne` with a join
  column), not the other side of a relation.
- Now: the example says `mappedBy` is written on the relation itself - `@OneToMany(mappedBy="board")`, as the example
  above it shows - and the table lists `@OneToMany(mappedBy="field")`. English and Korean, line for line.
- Checked: the readers of `mappedBy` in the main sources (`dslProperty("onetomany", "mappedBy")` and the same for
  `onetoone` and `manytomany` in the 3.0 rules; the 2.x `jpa-springboot` publisher reads a standalone `@mappedBy` or
  finds the field of the item type that points back, so `@OneToMany(mappedBy="board")` gives the same there when one field points back; no
  reader of `relation`), `SchemaCodePublisher` writing `@relation(mappedBy=...)` into `schema.yml`. The guide tests (`--tests "*Guide*"`).
- Files: `elasticore-annotation-guide.md`, `elasticore-dsl-guide.md` and their `ko/` copies.
