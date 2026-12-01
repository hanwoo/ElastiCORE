### Changes (contributing - CI time and the mutation gate)

#### elasticore-base's tests start first on two JVMs, a large change's mutation is a sample, and a nightly run mutates it all
- Why: in the parallel build `elasticore-base:test` is the critical path, and it started late: Gradle runs one task of
  a project at a time, and base's Error Prone compile and javadoc held the project while its test classes waited
  (compileTestJava started at 228 s, compileJava ended at 50 s). Then it ran about 8 min next to the samples' tests in
  one JVM. The mutation job still took 23.5 min for PR 388's 946 changed library lines.
- What (`build.gradle`, `elasticore-project/elasticore-base/build.gradle`, `gradle/quality.gradle`,
  `.github/workflows/ci.yml`, `CONTRIBUTING.md`, `ValidateTest`, `SortablePathsTest`):
  - elasticore-base's `errorprone` and `javadoc` run after its `test`. Every other module's tests run after every
    module's compiles (`compileJava`, `compileKotlin`, `compileTestJava`, `compileTestKotlin`): taken in project
    order, the first samples' tests held the workers while the last samples' compiles waited. The ordering of step
    1 (base's tests after the samples' generation) stays.
  - elasticore-base's tests run on two JVMs on CI (`maxParallelForks = CI ? 2 : 1`); a workstation keeps one.
    Each JVM takes whole classes, so a class meets other classes before it than in one JVM. Two tests depended on
    that:
    - `SortablePathsTest` read `SpecFactory.valueObjectsInDto`, process-wide, which a generation run in an earlier
      class left on; it reset the switch after each test, not before. It now sets it before each test.
    - `ValidateTest` checked that a validation leaves no overlay directory behind by comparing the whole temporary
      directory before and after, which another test JVM changes meanwhile; it now waits a few seconds for a new
      directory to go and fails only on one that stays.
  - `diffMutation`: above 400 changed library lines (`mutationLines`, a gate setting; 0 = no limit) it mutates the
    lines whose `(file:line).hashCode()` is 0 mod k, k = ceil(lines / 400): the same lines on every run, every k-th
    line of every file. It logs `sampled N of M changed lines`. The 70% and the 10% timeout rule are unchanged.
  - A nightly run (`schedule`, on main; or a dispatch with `full`) runs only the mutation job, with
    `mutationLines=0` and `mutationsPerLine=0`, against the commit of the last successful nightly run (else the last
    commit older than a day, else `HEAD~20`). Its report is the `mutation-report` artifact; a failure turns the
    run red.
- Checked on CI with `workflow_dispatch`:
  - The build: elasticore-base's tests now run from about 120 s to 330 s (before: 166-537 s and 227-654 s in
    two runs of main started at the same time). The build step took 8.6, 9.2, 9.5, 9.9, 12.8, 12.9 and 13.4 min
    (median 9.9) against 8.9 and 11.1 for main next to it and 10.7 and 12.6 in step 1 (median 10.9). Runners come
    fast (about 9 min) and slow (about 13 min, every task 1.5x longer), so the saving is about a minute, within
    that spread; the samples' Spring Boot tests are now the end of the build. 4556 tests in each run.
    `--max-workers=6` did not help (13.4 and 10.4 min against 9.9 and 12.8 min next to it).
  - Coverage with two test JVMs equals one: PR 388's change gives 98.8% of 492 changed library lines with the
    same 50 lines annotated either way.
  - PR 388's change (944 changed library lines): `sampled 319 of 944 changed lines`, 53 mutations, KILLED 50,
    SURVIVED 3, NO_COVERAGE 2, 94.3%. The mutation step took 14.9 and 13.6 min, against 23.5 for all 944 lines in
    step 1. One PIT unit of RulesGenRunner's 7 mutations ran 733 tests, most of the analysis; one mutation to a
    unit took 29.0 min (a minion JVM per unit costs more than the split saves), four to a unit 13.2.
  - The nightly mode (a dispatch with `full` on a branch with PR 388): no scheduled run yet, so the base was the
    last commit older than a day, `0e8df4fd`. 944 lines, every mutation of each: 263 mutations, KILLED 240,
    SURVIVED 15, NO_COVERAGE 8, 94.1%, passed in 47.2 min; the other jobs were skipped.
- Files: `build.gradle`, `elasticore-project/elasticore-base/build.gradle`, `gradle/quality.gradle`,
  `.github/workflows/ci.yml`, `CONTRIBUTING.md`, `ValidateTest.java`, `SortablePathsTest.java`.
