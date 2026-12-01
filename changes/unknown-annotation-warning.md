### Bug Fixes (DSL warnings - a misspelled annotation)

#### A word after `@` that ElastiCORE does not read is a DSL warning, with the annotation most likely meant
- Why (issue 399): `name: string(30)! @serch(like)` and `description: string(3000) @requird` were dropped without a
  word, and `elcoreValidate` passed: `name` was no longer a search condition, `description` no longer required (no
  `NOT NULL`, no `@NotNull`), and nothing said so - to a developer or to an agent that takes a passing validation as
  "done".
- Now: while the 3.0 rule engine loads the model (`elcore3`, `elcoreValidate`, `elcoreRulesCheck`), a word after `@` on
  an entity or DTO field line, a command parameter (named `Order.ship(reason)`) or an entity or DTO `meta:` line that no loader, 2.x publisher or
  rule reads is a DSL warning, said once:
  `[petstore] Category.description: @requird is not an annotation ElastiCORE reads - did you mean @required?`. The
  guess is the one known name within one edit (two for a word of five letters or more, never an abbreviation such as
  `srch` for a longer word); with none, or two equally close, the warning ends `; it is ignored`. Being a DSL warning,
  `elcoreValidate -Pstrict` fails on it.
- Never said: every name and alias ElastiCORE reads, for the 3.0 code and the 2.x generator (`AnnotationWords.KNOWN`,
  201 names); a name with `:` or `.` - written through to the code or read as a property (`@jpa:Version`,
  `@dto:...Mask(...)`, `@entity:Convert`, `@env:maskphone`, `@rollup.target`); the names a domain's env.yml
  `annotations:` declares; a word in the `--` text; an `@` inside a word (an e-mail address); and every word of a
  project that adds rule sets of its own (a class name in `publisher.rules` or the build's `rules = [...]`), whose rules
  may read a marker of their own (`@secret`, `@ui`, as the rule-dev guide shows).
- Unchanged: generated output - the check only stores a warning. The 2.x generator (annotation processor, `elcore`,
  `elcoreValidate` of an `output = 'v2'` build) does not say it: it fails the build on any DSL warning, and a project
  that built there yesterday must build today. `elcoreDdl` and `elcoreMigrationCheck` run the rule engine, so they say
  it in such a build too. Enumeration, repository and port lines are not checked.
- Checked: `AnnotationWordsTest` - the warning and its guess for a field and a `meta:` line, no warning for the names
  and aliases of `EntityAnnotation` and `DataTransferAnnotation`, for every literal name a reader in the main sources
  asks for, for a list of the forms a project writes (aliases, Java-style names, prefixed and dotted names, comments,
  e-mail addresses), for env.yml-declared names and in a project with its own rule set; the loader says it under the
  rule engine only, once. `UnknownAnnotationWarningTest` - `elcore3` says each typo once (field, `meta:`, DTO field),
  `elcoreValidate -Pstrict` fails on it and passes without it, a project's own marker read by its own rule set is not
  said; a command parameter is said once, named with its command. The loader and end-to-end tests failed before the change. `elcoreValidate -Pstrict` on every sample module and `elasticore-template` gains
  no warning; `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `AnnotationWords` (new), `AbstractModelLoader`, `EntityModelLoader`, `DataTransferModelLoader`,
  `AnnotationWordsTest`, `UnknownAnnotationWarningTest`, annotation guide (en, ko).
