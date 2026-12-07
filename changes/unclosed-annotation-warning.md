### Bug Fixes (DSL warnings - an annotation without its closing bracket)

#### An annotation whose `(` is not closed is a DSL warning that names the field
- Why (issue 449): `name: string(50)! @length(min=2 -- name` gave no warning and exit code 0, and the DTO got
  `@Size(max=50)` - the minimum was gone. The brackets of an annotation are optional to the loader
  (`AnnotationWords.ANNOTATION`), so with no `)` that closes them the bare `@length` was read and the text after its `(`
  skipped; `length` is a word ElastiCORE reads, so the unknown-annotation warning (issue 399) had nothing to say.
- Now: beside that warning, on the same lines - an entity or DTO field line, a command parameter, an entity or DTO
  `meta:` line - an annotation whose `(` the loader could not close is a DSL warning, said once under the 3.0 rule
  engine: `[shop] Product.name: @length( is not closed - its arguments are not read`. Being a DSL warning,
  `elcoreValidate -Pstrict` fails on it. It is said in a project with rule sets of its own too: the arguments are lost
  whoever reads the word. The check is the loader's own pattern, so a `(` or `)` inside a quoted value the loader reads
  (`@pattern("^(A|B)[0-9]+$")`, issue 267) is not said, nor a bracket in the `--` text.
- Unchanged: generated output - the check only stores a warning. The 2.x generator (annotation processor, `elcore`)
  does not say it: it fails the build on any DSL warning, and a project that built there yesterday must build today.
- Checked: `AnnotationWordsTest` - the warning, the annotation left open among others, quoted brackets and the `--`
  text not said, the loader saying it under the rule engine only, once, with a rule set of the project's own;
  `UnclosedAnnotationWarningTest` - `elcore3` says it once each for an entity field, a `meta:` line and a DTO field, and
  `elcoreValidate -Pstrict` fails on it and passes once the brackets are closed; it failed before the change.
  `elcoreRulesCheck -Pstrict`, `elcoreTreeCheck`.
- Files: `AnnotationWords`, `AbstractModelLoader`, `AnnotationWordsTest`, `UnclosedAnnotationWarningTest`, annotation
  guide (en, ko).
