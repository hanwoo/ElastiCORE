### Improvements (DSL warnings - `@relation`, issue 399 follow-up)

#### `@relation(mappedBy=...)` copied from the old guides is a DSL warning that says what to write
- Why: the annotation and DSL guides showed `@relation(mappedBy=...)` as a DSL annotation. Nothing reads it: it is how
  `schema.yml` describes a relation. The guides are fixed (`onetoone-relation-name.md`), but a project that copied the
  example still believes it set `mappedBy`, and issue 399 kept `relation` among the known words so that it was not
  warned about.
- Now: in the 3.0 rule engine, `posts: List<Post> @relation(mappedBy="board")` warns
  `[d] Board.posts: @relation is not an annotation ElastiCORE reads - did you mean @OneToMany(mappedBy=...)?`, and a
  field of one entity (`customer: Customer @relation(mappedBy="vipProfile")`, the form of the old guide example) is
  pointed to `@OneToOne(mappedBy=...)`. Nothing generated changes, and the build goes on - except under
  `validate -Pstrict`, which fails on any DSL warning, this one too. `schema.yml`, which holds `@relation`, is not a
  domain file and is not loaded. `onttoone` is no longer a known word either: it was there because of the misspelled
  `RelationType.ONE_TO_ONE` name, which nothing reads now, and `@ontToOne` gets `did you mean @onetoone?`.
- Checked: `AnnotationWordsTest` - the `@relation` warning for a collection and for one entity, and the `@ontToOne`
  one (fail without the change), the readers in the main sources all known. `UnknownAnnotationWarningTest` - a
  second run over a project whose first run wrote `@relation(mappedBy="board")` into `schema.yml` says no warning,
  and `@relation` in the model is said once. `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED,
  `elcoreTreeCheck` 0 differ / 0 missing / 0 extra.
- Files: `AnnotationWords.java`, `AnnotationWordsTest.java`, `UnknownAnnotationWarningTest.java`.
