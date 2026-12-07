# ElastiCORE branches and releases

This repository holds the 3.x line. The 2.x line (2.2) is maintained outside it;
3.x still generates the 2.x output, apart from the bug fixes the history lists (see the compatibility checks in
`CONTRIBUTING.md`).

| Branch | Line | What goes in |
|---|---|---|
| `main` | 3.x mainline, released as 3.1 | Features and fixes through pull requests whose CI passes; tags `v3.1.0`, `v3.1.1`, ... |
| `release/3.0` | 3.0 maintenance | Cut from `main` at the first stable 3.0 release, 3.0.261119. Bug and security fixes, and from 3.0.261121 the features too: a change goes to both lines; tags `v3.0.YYMMDD` |
| `feature/*`, `fix/*` | - | Branched from the line they change; a 3.0 fix branches from `release/3.0` |
| `version/*` | - | One release's version commit, or the next `-SNAPSHOT`, merged into the line it is for (`RELEASING.md`) |

## Support

**3.0 is supported for three years from its first stable release, 3.0.261119: until 2029-11-19**: bug and security fixes to `elasticore-base`,
the Gradle plugin (`io.elasticore`), `elasticore-springboot3` and `elasticore-springboot4`, released from
`release/3.0` as `3.0.YYMMDD` versions. A fix is built and tested on a Spring Boot 4 version the Spring team
still supports as open source when the fix is made, and `elasticore-springboot3` on 3.5.16 - the last open-source
Spring Boot 3 release, since open-source support for 3.5 ended on 2026-06-30. Supported versions and how to report a
vulnerability: [SECURITY.md](SECURITY.md).

## Rules

1. **Fix the oldest supported line first, then carry the fix forward**
   (here: `release/3.0` first, then `main`).
   `git cherry-pick -x <commit>` onto the newer line, so the commit records
   where it came from. Write the entry in `elasticore-history.md` of both
   lines.
2. **Spring Boot versions are not branches.** 3.x supports Spring Boot 3 and
   4 from one branch: `elasticore-springboot3` / `elasticore-springboot4`
   and the `elasticore.springBoot` switch. A branch per Boot version would be
   a second generator to keep in step.
3. **A release is a version that does not change.** Tagged releases go out
   without `-SNAPSHOT`, and Maven Central never lets a released version change;
   `-SNAPSHOT` is for work in progress only. A snapshot can be cached as "missing"
   or replaced under a user, which is what makes builds on other machines disagree.
4. **Before a release:** `./gradlew build`, which must leave the 2.x reference
   tree (`elasticore-project/elasticore-template/src/main/java`) as committed,
   `elcoreTreeCheck` (every 2.x generated file, 0 differ / 0 missing / 0 extra)
   and `elcoreRulesCheck -Pstrict` pass on the release branch.
5. **`main` and `release/**` change only through pull requests** whose CI check
   ("Build, test and compatibility checks") passes - the version commits of a
   release included. They are never pushed to directly, force-pushed or
   deleted.

## Versions

The version is `elasticoreVersion` in `gradle.properties`; the Gradle plugin build reads it too.

- **3.0** keeps its date versions: `3.0.YYMMDD`, the day of the release (`3.0.261127`).
- **3.1 on** follows semantic versioning: the line starts at `3.1.0`, and each later release of it is the next patch -
  `3.1.1`, `3.1.2`, ... Between releases `main` is the next one's `-SNAPSHOT` (`3.1.0-SNAPSHOT`, then `3.1.1-SNAPSHOT`).
- Either may be preceded by `-alpha{n}`, `-beta{n}` or `-rc{n}` pre-releases (`3.1.0-rc1`).

Maven and Gradle compare each part as a number, so every 3.1 version sorts after every 3.0 one (`3.0.261203` <
`3.1.0`). The release workflow accepts both forms (`RELEASING.md`).
