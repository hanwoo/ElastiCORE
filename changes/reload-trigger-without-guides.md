### Bug Fixes (Gradle plugin - continuous build)

#### A save under `gradle -t` no longer runs a second build for the copied guides
- Why: `elcoreReloadTrigger` took each module's main output - classes and resources - as its inputs, so a continuous
  build watched `build/resources/main`, which `processResources` writes again in the same build, the guides generation
  copies into the blueprint included. After a save, Gradle often reported `blueprint/elasticore-rule-guide.md` or
  `elasticore-rule-dev-guide.md` there as modified and ran a second build (`elcore3` again, about a second, no
  restart) - 5 of 8 saves in the report (issue 450).
- After: the trigger's inputs leave `blueprint/*.md` of the resources output out - the guides and
  `elasticore-guide-index.md`, which the application does not read. Classes, every other resource, and the
  blueprint's model files still touch the trigger.
- Not changed: what any task writes; the trigger file and when DevTools restarts on a class or resource change.
- Checked: `ElastiCorePluginTest.theReloadTriggerLeavesTheCopiedGuidesOut` (TestKit; fails before the change):
  rewritten guides rerun `processResources` and leave `elcoreReloadTrigger` up to date; a changed class and a changed
  model file still run it. `theReloadTriggerFollowsTheBuild` and `theReloadTriggerFollowsEveryModule` pass.
- Files: `ElastiCorePlugin.java` (`reloadTrigger`, `withoutGuides`), `elasticore-rule-guide.md` (en, ko),
  `ElastiCorePluginTest`.
