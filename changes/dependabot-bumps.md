### Changes (build - dependency security updates)

#### The runtime libraries, the base library and the build take the patch releases that fix the open Dependabot alerts
- Why: 28 Dependabot alerts were open against the dependency graph that `.github/workflows/dependency-graph.yml`
  submits (the runtime classpaths of `elasticore-base`, `elasticore-springboot3`, `elasticore-springboot4` and
  the Gradle plugin build): Netty 4.1.135, Jackson 3.1.5, Guava 32.1.2, Gradle 8.8, commons-lang3 3.17.0,
  Log4j API 2.24.3 and Spring Framework 6.2.19.
- What:
  - `elasticore-springboot4`: Spring Boot BOM 4.0.8 -> 4.0.10 (Jackson 3.1.5 -> 3.1.8, Netty 4.2.17 -> 4.2.20,
    Spring Framework 7.0.9 -> 7.0.11).
  - `elasticore-springboot3`: stays on the Spring Boot 3.5.16 BOM, the last 3.x on Maven Central, whose managed
    versions predate the fixes. Netty is raised with `netty-bom` 4.1.141.Final, Log4j with `log4j-bom` 2.25.5, and
    commons-lang3 with a constraint to 3.19.0 (the version Boot 4.0 manages). An application's own Spring Boot BOM
    still decides at run time.
  - `elasticore-base`: Guava 32.1.2-jre -> 33.7.2-jre (`gradle/libs.versions.toml`); still Java 8 bytecode.
  - Gradle wrapper 8.8 -> 8.14.8, which the plugin build shares; CONTRIBUTING.md now says JDK 17 to 24.
  - Not changed: Spring Framework 6.2.19 in `elasticore-springboot3`. No open-source 6.2 release after it exists, and
    Boot 3.5.16 is the last Boot 3; the two spring-webflux alerts stay open. Generated projects and the samples keep
    their versions: no template writes a dependency version, and nothing ElastiCORE generates changes.
- Checked: `dependencies --configuration runtimeClasspath` on the four graph projects shows Netty 4.1.141 (springboot3),
  4.2.20 (springboot4), Jackson 3.1.8, Guava 33.7.2, Log4j API 2.25.5, commons-lang3 3.19.0 and Gradle 8.14.8;
  Guava 33.7.2-jre classes are Java 8 bytecode (major 52). On Gradle 8.14.8: the plugin tests (35, 0 failed),
  `elcoreRulesCheck -Pstrict` 158 MATCH / 0 DIFF / 2 ACCEPTED, `elcoreTreeCheck` 0 differ / 0 missing / 0 extra,
  and a root `test` run of every module (base 2156, springboot3 479, springboot4 480, samples and templates; 0 failed).
- Files: `gradle/wrapper/gradle-wrapper.properties`, `gradle/libs.versions.toml`,
  `elasticore-project/elasticore-springboot3/build.gradle`, `elasticore-project/elasticore-springboot4/build.gradle`,
  `elasticore-project/elasticore-gradle-plugin/build.gradle` (comment), `CONTRIBUTING.md`.
