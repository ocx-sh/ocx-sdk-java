# Research: Java CLI-wrapper SDK stack prior art

## Metadata

**Date:** 2026-12-17
**Domain:** packaging
**Triggered by:** Choosing build tool, Java baseline, JSON approach, compatibility gate and publishing route for a new published Java library that wraps a native CLI binary (spawn, decode JSON, mostly generated, optional download and verify, Maven Central).
**Expires:** 2027-06-17 (Central Portal policy, Jackson 3.x, japicmp and Gradle plugin landscape move fast; re-verify sooner for axis 9)

Scope note: evidence only, no recommendation. Web fetch tool summarises pages with a small model; items marked "(unverified)" were not confirmed on a primary page. Sources older than ~18 months (before mid-2025) are flagged `[OLD]`.

## Direct Answer

No winner picked, per brief. The facts that most constrain the choices:

- JDK 17 is the floor for the current ecosystem: Jackson 3, JUnit 6, Spring Boot 4, Gradle 9 (to run), vanniktech plugin 0.36+ and Maven 4 all require 17. Gson, Playwright for Java and Maven 3.9 still run or target Java 8.
- Datadog (Dec 2026): Java 21 40%, 17 31%, 25 9%, 11 9%, 8 7% of customer services.
- Central Portal has no official Gradle plugin; Maven has an official one (0.12.0). New in 2026: publisher tiers that treat "service-dependent SDKs, generated clients" shipped with a commercial offering as commercial-nature artifacts (see axis 9). Directly relevant to this library.
- Maven 4.0.0 is still not GA (rc-7, 2026-09-24).

## 1. Build tool: Gradle (Kotlin DSL) vs Maven (3.9 / 4.x)

| Fact | Gradle | Maven | URL |
|---|---|---|---|
| Current versions | 9.7.1 (2026-08-19) seen in release notes; docs for 9.9.0 exist | 3.10.3 (2026-12-07), 3.9.16 (2026-05-13), 4.0.0-rc-7 (2026-09-24), 4.x not GA | https://docs.gradle.org/9.7.1/release-notes.html ; https://maven.apache.org/docs/history.html |
| Runtime Java | Gradle 9 daemon needs JVM 17+ (can still compile for older targets via toolchains) | 3.x needs Java 8; 4.x needs Java 17 | https://docs.gradle.org/9.0.0/release-notes ; https://maven.apache.org/docs/history.html |
| Config cache | Preferred mode in 9.0, not default; goal default in Gradle 10 | n/a | https://docs.gradle.org/9.0.0/release-notes |
| Reproducible builds | Docs say locking needed for reproducible builds | Reproducible mode active by default from Maven 3.10.0 / 4.0.0-beta-5; set `project.build.outputTimestamp` | https://docs.gradle.org/current/userguide/dependency_locking.html ; https://maven.apache.org/guides/mini/guide-reproducible-builds.html |
| Dependency integrity | `gradle/verification-metadata.xml` checksum verification, build fails on mismatch; separate lockfiles | Enforcer rules (see axis 7); no built-in verification file in the results | https://docs.gradle.org/current/userguide/dependency_verification.html |
| Central Portal | No official plugin (Sonatype) ; community: vanniktech, nmcp, JReleaser | Official `central-publishing-maven-plugin` 0.12.0 (2026-10-13) | https://central.sonatype.org/publish/publish-portal-gradle/ ; https://central.sonatype.org/publish/publish-portal-maven/ |
| API compat plugin | japicmp Gradle plugin `me.champeau.gradle.japicmp` 0.4.6, created 2025-02-14 (no newer found) | japicmp has a first-party Maven plugin, kept current with core (0.28.0) | https://plugins.gradle.org/plugin/me.champeau.gradle.japicmp ; https://github.com/siom79/japicmp/releases |

Comparable SDK usage (build tool):
- Maven: Playwright for Java (https://raw.githubusercontent.com/microsoft/playwright-java/main/pom.xml), Dagger Java SDK with `./mvnw` (https://github.com/dagger/dagger/tree/main/sdk/java), docker-java with mvnw (https://github.com/docker-java/docker-java), Pulumi Java recommends Maven (https://github.com/pulumi/pulumi-java).
- Gradle: Testcontainers (build.gradle, buildSrc, Develocity badge) (https://github.com/testcontainers/testcontainers-java); jbang repo shows Gradle files (unconfirmed on page) (https://github.com/jbangdev/jbang).

For Gradle: strengths are toolchains, verification-metadata and Kotlin DSL typing; evidence against is no official Central plugin and the vanniktech plugin raised its floor to Gradle 9.0.0 / JDK 17 and had a breaking 0.36.0 in Jan 2026 (https://vanniktech.github.io/gradle-maven-publish-plugin/changelog). For Maven: strengths are the official Central plugin and wrapper practice at Playwright/Dagger/docker-java; evidence against is that Maven 4 is still RC after a long cycle (rc-7), so users choose between 3.9/3.10 and an RC. Maven plugin versions pinned heavily at Playwright (compiler 3.16.0, surefire 3.6.1, gpg 3.2.8) shows the maintenance surface (same pom URL).

Gaps: no CI-speed benchmark found; Gradle toolchain handling and Maven wrapper bootstrap evidence not fetched. Maven Compiler Plugin 4.x multi-release doc exists: https://maven.apache.org/plugins/maven-compiler-plugin-4.x/multirelease.html

## 2. Java baseline

- Oracle: Java 25 is LTS (GA 2025-09-16), Premier Support to Sep 2030, Extended to Sep 2033; Java 21 Premier to Sep 2028; next LTS Java 29 (Sep 2027); free permissive-licence Java 21 updates end Sep 2026, after that OTN licence (Oracle builds only). https://www.oracle.com/java/technologies/java-se-support-roadmap.html ; https://blogs.oracle.com/java/post/jdk-21-approaches-end-of-permissive-license (search-snippet level; cached copies differ).
- Production share, Datadog customers (selection bias noted by source): 8 = 7%, 11 = 9%, 17 = 31%, 21 = 40%, 25 = 9%; 80% on 17+. https://www.infoq.com/news/2026/12/datadog-java-report-2026
- What requires what:
  - Jackson 3.x: JDK 17. https://github.com/FasterXML/jackson/wiki/Jackson-Release-3.1
  - JUnit 6.0 (GA 2025-09-30): Java 17. https://docs.junit.org/6.0.0/release-notes/
  - Spring Boot 4 / Framework 7: Java 17 minimum, up to 25 (26 for 4.2 milestone). https://docs.spring.io/spring-boot/4.0/system-requirements.html
  - Gson 2.12+: Java 8 (build needs JDK 17). https://github.com/google/gson
  - Playwright for Java: source/target 8, javadoc on 11. https://raw.githubusercontent.com/microsoft/playwright-java/main/pom.xml
  - Dagger Java SDK: Java 17+. https://github.com/dagger/dagger/tree/main/sdk/java
  - Pulumi Java: JDK 11+ (page may be old, tested with Maven 3.8.4, Gradle 7.4). https://github.com/pulumi/pulumi-java
  - google-java-format: JDK 17 to run since 1.25.0. https://newreleases.io/project/github/google/google-java-format/release/v1.25.0
  - vanniktech publish plugin 0.36+: JDK 17, Gradle 9. https://vanniktech.github.io/gradle-maven-publish-plugin/changelog
- Language features per level (general JDK knowledge, no URL fetched; verify): records (16), sealed classes (17), pattern-matching switch final (21), virtual threads final (21). `Process.waitFor(Duration)` added JDK 25 (https://bugs.openjdk.org/browse/JDK-8336479, test present in OpenJDK 25.0.1: https://sources.debian.org/src/openjdk-25/25.0.1%2B8-1/test/jdk/java/lang/Process/WaitForDuration.java). `ProcessHandle` is Java 9.
- For 8/11 targets: records and sealed interfaces unavailable, so generated wire types fall back to classes; Jackson 3 and JUnit 6 not usable in tests/runtime. Counter-evidence for lower baseline: Playwright for Java still targets 8 in Dec 2026.
- Multi-release jar is the usual way to give a higher-level API to a lower baseline, but Maven's own docs warn "think twice" (https://maven.apache.org/plugins/maven-compiler-plugin-4.x/multirelease.html).

## 3. JSON decoding

| Option | Status | Footprint / conflict risk | Records | Tolerant decode | Native image | URL |
|---|---|---|---|---|---|---|
| Jackson 2.x | Parallel line; 2.21 is LTS to ~2028-01-31 per trackers (3rd-party); 2.18 closing end of 2026 per vendor blog; fixes flow 2.x to 3.x | Ubiquitous on consumer classpaths (conflict risk is version skew, not absence); Java 8 baseline | Supported (2.12+, general knowledge) | `FAIL_ON_UNKNOWN_PROPERTIES` default true in 2.x; enum unknown to null / default via features | Reflection config needed | https://raw.githubusercontent.com/FasterXML/jackson/master/VERSIONING.md ; https://www.herodevs.com/blog-posts/jackson-versions-eol-dates-latest-releases |
| Jackson 3.x | 3.0 GA, 3.1 LTS (2026-02-23, 2 years min); package `tools.jackson`, annotations stay `com.fasterxml.jackson.annotation` (2.21) | New group id so coexists with 2.x on one classpath; JDK 17; unchecked exceptions; immutable mappers; java.time built in | Records supported, 3.1 adds fixes | Unknown properties tolerated by default; `FAIL_ON_TRAILING_TOKENS` now on; `FAIL_ON_NULL_FOR_PRIMITIVES` now on; unknown enum keys in Map skippable (3.1) | Not found for Jackson 3 specifically (unverified) | https://raw.githubusercontent.com/FasterXML/jackson/master/jackson3/MIGRATING_TO_JACKSON_3.md ; https://github.com/FasterXML/jackson/wiki/Jackson-Release-3.1 |
| Gson | Maintenance mode; 2.15.0 latest seen; Java 8; 2.14.0 added java.time adapters | Small; Playwright manages Gson 2.15.0 | README does not mention records (unverified) | Ignores unknown fields by default (general knowledge); no unknown-enum fallback built in (unverified) | Reflection-based | https://github.com/google/gson ; https://google.github.io/gson/CHANGELOG.html |
| Moshi | 1.15.2 listed; 2.0.0-alpha.1 in Gradle snippet; maintenance status not stated on page | Kotlin-centred, okio dependency (unverified); reflection adapter pulls kotlin-reflect 2.5 MiB for Kotlin | Third-party extension for records (MoshiX) | Not researched | Codegen route exists for Kotlin | https://github.com/square/moshi/ |
| Jakarta JSON-B / JSON-P | Not researched in depth | Needs an implementation (Yasson/Parsson) at runtime | n/a | n/a | n/a | no source fetched |
| Zero-dependency vendored/hand-written parser | No ecosystem evidence found | No transitive risk; owns parser bugs, big-integer exactness and fuzzing burden | n/a | Full control | Friendly (no reflection) | none; Selenium Manager uses its own `JsonException` layer (below) |

Comparable use: Playwright manages Gson 2.15.0 (https://raw.githubusercontent.com/microsoft/playwright-java/main/pom.xml); Selenium parses Selenium Manager output into `SeleniumManagerOutput` with its own JSON layer (https://github.com/SeleniumHQ/selenium/blob/trunk/java/src/org/openqa/selenium/manager/SeleniumManager.java); Testcontainers shades docker-java-core, Guava and OkHttp under `org.testcontainers.shaded` to avoid conflicts (https://java.testcontainers.org/).

Exact 64-bit integers: no source fetched for any library; Jackson and Gson read `long` exactly, JSON numbers above 2^53 lose exactness only via double paths (general knowledge, verify per library).

## 4. Comparable SDKs

| SDK | Build / baseline | JSON | Binary location / download / verify | Output bounded / cancellation | Version compat | URL |
|---|---|---|---|---|---|---|
| Playwright for Java | Maven; target 8 | Gson (managed in dependencyManagement) | Driver (Node + package) bundled in separate `driver-bundle` jar; extracted to `playwright-java-` temp dir; `PLAYWRIGHT_NODEJS_PATH`, `playwright.driver.tmpdir`, `PLAYWRIGHT_DRIVER_DIR`; `DRIVER_VERSION` file pins; `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD` | Install subprocess waits 10 min, destroys on timeout; inherits IO | Driver version pinned in repo, lock-step with library | https://raw.githubusercontent.com/microsoft/playwright-java/main/driver/src/main/java/com/microsoft/playwright/impl/driver/jar/DriverJar.java ; https://github.com/microsoft/playwright-java |
| Selenium Manager (Java binding) | Bazel in repo (build detail not fetched) | Own JSON layer | `SE_MANAGER_PATH`, else platform binary bundled in jar, cached under `~/.cache/selenium/manager/<releaseLabel>/`; atomic move from UUID temp file | `bufferSize(-1)` (unlimited); 1 h wait, then shutdown; errors map to `WebDriverException`; args `--output json` | Cache keyed by release label | https://github.com/SeleniumHQ/selenium/blob/trunk/java/src/org/openqa/selenium/manager/SeleniumManager.java |
| Dagger Java SDK | Maven + wrapper; Java 17+; experimental label | not stated | CLI path via `_EXPERIMENTAL_DAGGER_CLI_BIN` or `-Ddagger.bin`; engine provisioning not explained on page | not stated | Generated from introspection schema pinned by `daggerengine.version`; mismatch fails codegen; SDK needs Dagger >= 0.9.0 | https://github.com/dagger/dagger/tree/main/sdk/java |
| Pulumi Java / Automation API | Maven recommended, Gradle supported; JDK 11+ [OLD page snapshot] | not stated | Drives the pulumi CLI; Automation API in Java announced with 1.0, lacks resource import | not found | not found | https://github.com/pulumi/pulumi-java ; https://www.pulumi.com/blog/java-1-0/ (date not confirmed; may be [OLD]) |
| Testcontainers | Gradle; 2.0.x (2.0.1 on 2026-02-19 via mirror); JUnit 4 dropped in 2.0 | docker-java (Jackson, shaded/relocated except API parts) | Talks to Docker API via docker-java; Compose module detail not confirmed | n/a | n/a | https://java.testcontainers.org/ ; https://central.sonatype.com/artifact/org.testcontainers/testcontainers/2.0.0 |
| docker-java | Maven + wrapper; pluggable transports (httpclient5, Jersey, Netty, OkHttp, zerodep) | Jackson (not on page; general knowledge) | API client over socket, not CLI | n/a | n/a | https://github.com/docker-java/docker-java |
| jbang | Gradle files in repo; downloads JDKs | not stated | Checksum verification not stated on page | n/a | n/a | https://github.com/jbangdev/jbang |

Pattern across them: bundle-in-jar with temp/cache extraction (Playwright, Selenium) or env-var path override (Dagger, Selenium, Playwright). None of the pages fetched show sha256 verification of a downloaded binary; Selenium's Java binding bundles instead of downloading (above). Absence of evidence, not evidence of absence.

Not covered: Jackson use inside Dagger SDK and docker-java baseline were not on the pages; Gradle/Maven for Selenium's Java artifacts is Bazel in-repo (general knowledge).

## 5. Generated Java source

Evidence collected is thin.
- google-java-format requires JDK 17 to run since 1.25.0 and was tested on JDK 25 at 1.28.0 (mirror commit, not a support statement). https://newreleases.io/project/github/google/google-java-format/release/v1.25.0 ; https://android.googlesource.com/platform/external/google-java-format/+/a33b174
- palantir-java-format and Spotless: not searched or found.
- Dagger's SDK generates from a committed schema JSON via a Maven codegen plugin into `target/generated-sources` (build-time generation, not committed). https://github.com/dagger/dagger/tree/main/sdk/java
- OpenAPI Generator offers `enumUnknownDefaultCase`, adding an extra enum constant so unknown server values decode to a fallback instead of failing. https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/java.md
- Jackson 3 migration doc: `READ_UNKNOWN_ENUM_VALUES_AS_NULL` moved to `EnumFeature`; unknown enum keys in Map can be skipped (3.1). https://raw.githubusercontent.com/FasterXML/jackson/master/jackson3/MIGRATING_TO_JACKSON_3.md ; https://github.com/FasterXML/jackson/wiki/Jackson-Release-3.1
- Sealed unknown-variant idioms (Jackson `@JsonTypeInfo(defaultImpl=...)`, a permitted `Unknown` record): no sources found. Gap.
- `@Generated` (javax vs jakarta vs `javax.annotation.processing.Generated` from JDK 9): not searched. Gap.

## 6. API / binary compatibility gates

| Tool | Evidence | URL |
|---|---|---|
| japicmp | Very active: 0.28.0 (27 Nov), base-1.0.0 (17 Dec; year not shown on page, assumed 2026), 0.27.0 detects added type bounds and new super interfaces; has CLI, Maven plugin; "reproducible reports" in 0.26.5; no release note mentions Java 25 class files (unverified) | https://github.com/siom79/japicmp/releases |
| japicmp Gradle plugin (melix) | 0.4.6, 2025-02-14, no newer found; wraps japicmp | https://plugins.gradle.org/plugin/me.champeau.gradle.japicmp |
| Revapi | Low activity: OpenHub shows 1 commit in last 12 months; GitHub releases page showed none; gradle-revapi is a Palantir fork | https://openhub.net/p/revapi ; https://github.com/revapi/revapi/releases |
| Roseau | Mentioned as a newer breaking-change detector; maturity not checked | https://awesome.ecosyste.ms/projects/github.com%2Falien-tools%2Froseau |
| Metalava / Kotlin BCV | Not researched; both Kotlin/Android oriented | none |

Gradle 9.1 supports Java 25 on the Gradle side only. https://docs.gradle.org/9.1.0/release-notes.html . Wiring "against the last release" practice not fetched. Gap.

## 7. Dependency and supply-chain gates

- Gradle: dependency verification (checksums) and dependency locking, built in. https://docs.gradle.org/current/userguide/dependency_verification.html ; https://docs.gradle.org/current/userguide/dependency_locking.html
- Maven Enforcer 3.6.3 (2026-05) is the consistent latest; 3.7.0 listed on mvnrepository only (unverified). 3.6.3 notes: `bannedDependencies` reports root and transitive when both present. Rule list (dependencyConvergence, requireUpperBoundDeps, bannedDependencies) not confirmed on a rule page. https://maven.apache.org/components/enforcer/maven-enforcer-plugin/plugin-info.html ; https://central.sonatype.com/artifact/org.apache.maven.enforcer/enforcer
- Maven 3.10 / 4 reproducible mode default. https://maven.apache.org/guides/mini/guide-reproducible-builds.html
- SBOM: not required by Central (2025 paper); JReleaser uploads SBOMs from 1.6.0. https://arxiv.org/html/2501.13832v1 . CycloneDX plugins, licence-report plugins: not found. Gap.
- Claim of Sigstore validation on Central in Jan 2025 came from one secondary blog; not verified: https://safeguard.sh/resources/blog/maven-central-sigstore-validation-2026

## 8. Subprocess handling in Java

- Pipe-buffer deadlock when stdout/stderr not drained: JDK bug JDK-6523983; fix is concurrent drain or `redirectErrorStream(true)`. https://bugs.openjdk.org/browse/JDK-6523983 ; https://www.cleverence.com/articles/oracle-documentation/processbuilder-java-platform-se-8-4273/ (date unknown)
- Drain-helper writeups (DZone, gitconnected) are secondary and undated: https://dzone.com/articles/java-processbuilder-deadlocks-zombies
- Possible lost trailing output on macOS: https://bugs.openjdk.org/browse/JDK-8330773
- Windows child hang if `System.out` closed (OpenJDK RFR 8366736): https://mail.openjdk.org/archives/list/core-libs-dev@openjdk.org/thread/RFM36ZTTPRA3YCMKBEMEZMHWMKQ5COGQ
- `Process.waitFor(Duration)` in JDK 25 (see axis 2).
- Selenium: unlimited buffer, 1 h timeout; Playwright: 10 min wait then destroy. URLs in axis 4.
- Windows `.cmd`/`.bat` quoting: BatBadBut (April 2024) [OLD]; a Japanese write-up lists Java as "won't fix". Single secondary source. https://atmarkit.itmedia.co.jp/ait/articles/2404/16/news042.html ; https://flatt.tech/research/posts/batbadbut-you-cant-securely-execute-commands-on-windows/ ; CERT/CC https://kb.cert.org/vuls/id/123335
- NuProcess (non-JDK alternative): https://github.com/atlassian/NuProcess (not researched further).
- `destroy`/`destroyForcibly`/`ProcessHandle.descendants()` behaviour on Windows, secrets on stdin, environment construction: no sources found. Gap.

## 9. Publishing to Maven Central in 2026

- Central requirements: sources and javadoc jars for every non-pom jar (placeholders allowed), .md5/.sha1 (sha256/512 optional), .asc for every file, full POM (name, description, url, licence, developer, SCM), no `-SNAPSHOT`. https://central.sonatype.org/publish/requirements/
- Official Maven plugin: `central-publishing-maven-plugin` 0.12.0 (2026-10-13); `autoPublish` default false; `waitUntil` default `validated`; does not sign or create javadoc/sources jars. https://central.sonatype.org/publish/publish-portal-maven/
- Gradle: Sonatype: "no official Gradle plugin" (page date unknown; Gradle cookbook and May 2025 newsletter agree, [OLD]). https://central.sonatype.org/publish/publish-portal-gradle/ ; https://cookbook.gradle.org/integrations/maven-central/publishing ; https://newsletter.gradle.org/2025/05
  - vanniktech 0.37.0 (2026-06-21), JDK 17 / Gradle 9.0.0 minimum, drops sha256/sha512 checksums by default, 0.36.0 breaking (Jan 2026). https://vanniktech.github.io/gradle-maven-publish-plugin/changelog
  - nmcp (GradleUp): MIT, publishes existing publications, config-cache friendly; latest version not confirmed. https://github.com/GradleUp/nmcp
  - JReleaser: deployer for Central Portal for both Maven and Gradle; staging step required; applies Central rules and signs. https://jreleaser.org/guide/latest/examples/maven/maven-central.html
  - Many other community plugins listed by Sonatype. https://central.sonatype.org/publish/publish-portal-gradle/
- OSSRH sunset: https://central.sonatype.org/news/20250326_ossrh_sunset/ (title seen; page not fetched; [OLD] ~21 months).
- New tiers: Free for ordinary community OSS; Publisher Pro (paid) required from 2026-10-01 for volume above thresholds, and for any "commercial-nature artifacts" regardless of volume; examples named include "service-dependent SDKs, generated clients, drivers, agents, integrations... developer tools distributed with a commercial offering". Maintained-by-a-company does not itself make a project commercial. Numeric limits on a separate docs page, not fetched. https://central.sonatype.org/news/20260908_publisher_tiers_commercial_use/
- Namespace verification and signing key practice: only through the requirements page above; namespace page not fetched. Gap.
- javadoc.io: free, serves Javadoc jars of Central artifacts; ingestion mechanics not on page. https://www.javadoc.io/

## 10. Nullness and modules

- JSpecify 1.0 released July 2024; Spring Framework 7 / Boot 4 (GA Nov 2025) use it throughout and deprecate Spring's own annotations; NullAway checks it; IntelliJ 2025.3 aligned analysis with NullAway. https://docs.spring.io/spring-framework/reference/7.0/core/null-safety.html ; https://spring.io/blog/2025/11/12/null-safe-applications-with-spring-boot-4/ ; https://blog.jetbrains.com/idea/2025/11/one-could-simply-add-nullability-check-support-without-even-noticing-it/
- JUnit 6 adopts JSpecify in every module; Playwright manages jspecify 1.0.1. https://docs.junit.org/6.0.0/release-notes/ ; Playwright pom URL above.
- JPMS: Playwright pom sets only `Automatic-Module-Name`, no module-info seen. Central guideline: do not release a modular jar depending on automatic modules lacking `Automatic-Module-Name`. Guava puts `module-info.class` under `META-INF/versions/9`. Guidance sources are mostly old [OLD]. https://dzone.com/articles/automatic-module-name-calling-all-java-library-maintainers ; https://github.com/google/guava/issues/2970 ; https://www.github.com/gradlex-org/extra-java-module-info

## 11. Testing and docs

- JUnit 6.0.0 (2025-09-30), 6.1.0 (2026-05-19), 6.1.2 (2026-07-12); release pages also point to a 6.1.3 as latest; Java 17 baseline. Projects on Java 8 to 16 stay on JUnit 5 (5.14.4 exists). https://docs.junit.org/6.1.0/release-notes/ ; https://docs.junit.org/5.14.4/release-notes/
- AssertJ: no source found. Gap.
- JEP 413 `@snippet` (Java 18+, [OLD], 2021 JEP): inline or external snippet files, doclet renders without validating inline code; external files are the form tooling can check. https://openjdk.org/jeps/413 ; https://docs.oracle.com/en/java/javase/21/javadoc/snippets.html
- Tested documentation examples for Java: no dedicated tool found. Gap.
- javadoc.io: see axis 9.

## Technology Landscape

### Trending (gaining momentum)

| Tool/Pattern | Adoption Signal | Key Benefit | Relevance |
|--------------|------------------|-------------|-----------|
| Java 21 and 25 in production | Datadog: 21 = 40%, 25 = 9% > Java 8 at 7% | LTS with records, sealed, pattern switch | Baseline choice |
| Jackson 3.x | 3.1 LTS Feb 2026; Spring 7 era | Tolerant defaults, immutable mapper | JSON option |
| JSpecify | Spring 7, JUnit 6, Playwright | Standard nullness | Annotations |
| japicmp | Releases through Dec | Active Maven/CLI | Compat gate |

### Established (proven, widely accepted)

| Tool/Pattern | Status | Notes |
|--------------|--------|-------|
| Maven 3.9 / 3.10 | Mature | Official Central plugin; Playwright, Dagger, docker-java use Maven |
| Gradle 9 | Mature | Testcontainers; community Central plugins |
| Jackson 2.x | Mature, LTS 2.21 | Dependency-skew risk on consumer classpaths |
| Bundle-in-jar + temp/cache extraction | Playwright, Selenium | Env-var override convention |
| Gson | Mature, maintenance mode | Java 8 |

### Emerging (early but promising)

| Tool/Pattern | Signal | Worth Watching Because |
|--------------|--------|-------------------------|
| Maven 4 | rc-7, Java 17 | GA still pending |
| Roseau | mentioned alongside japicmp/Revapi | Compat detector alternative |
| Publisher Pro tiers | Effective 2026-10-01 | May apply to SDKs shipped with a commercial offering |

### Declining (losing mindshare)

| Tool/Pattern | Signal | Avoid Because |
|--------------|--------|-----------------|
| Revapi | 1 commit in 12 months (OpenHub) | Low activity |
| Java 8 / 11 targets | 7% and 9% share | Newer libraries (Jackson 3, JUnit 6) drop them |
| OSSRH staging | Sunset 2025 | Replaced by Central Portal |
| JUnit 4 | Dropped by Testcontainers 2.0 | Rules unsupported |

## Design Patterns Worth Considering

- **Bundled-binary extraction to cache with env override.** Selenium Manager and Playwright. Atomic move from UUID temp file in Selenium. URLs in axis 4.
- **Schema-pinned generated client.** Dagger pins engine version to the schema; mismatch fails codegen. https://github.com/dagger/dagger/tree/main/sdk/java
- **Shade-and-relocate internals.** Testcontainers. https://java.testcontainers.org/
- **Enum unknown-default constant.** OpenAPI Generator. https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/java.md

## Key Findings

1. Datadog Dec 2026 shows 80% of services on 17+, 21 largest. https://www.infoq.com/news/2026/12/datadog-java-report-2026
2. Maven 4.0.0 not GA; Gradle has no official Central plugin. Sources in axes 1 and 9.
3. New Central tiers can classify generated, service-dependent SDKs as commercial-nature. https://central.sonatype.org/news/20260908_publisher_tiers_commercial_use/
4. Jackson 3 tolerates unknown properties by default; Gson is in maintenance mode. Axis 3 URLs.
5. Playwright (Java 8, Gson, Maven) is the closest binary-wrapping comparison and is on the lowest baseline. Axis 4.

## Recommendation

None, by instruction. The caller decides.

## Sources

| Source | Type | Date | Relevance |
|--------|------|------|-----------|
| https://www.infoq.com/news/2026/12/datadog-java-report-2026 | News | 2026-12 | JDK share |
| https://maven.apache.org/docs/history.html | Docs | 2026-12-17 | Maven versions |
| https://central.sonatype.org/publish/publish-portal-maven/ | Docs | 2026-10 | Official Maven plugin |
| https://central.sonatype.org/publish/publish-portal-gradle/ | Docs | undated | No official Gradle plugin |
| https://central.sonatype.org/news/20260908_publisher_tiers_commercial_use/ | Announcement | 2026-09-08 | Publisher tiers |
| https://central.sonatype.org/publish/requirements/ | Docs | undated | Central file requirements |
| https://vanniktech.github.io/gradle-maven-publish-plugin/changelog | Changelog | 2026-06 | Gradle publishing |
| https://jreleaser.org/guide/latest/examples/maven/maven-central.html | Docs | undated | JReleaser |
| https://github.com/GradleUp/nmcp | Repo | undated | nmcp |
| https://github.com/siom79/japicmp/releases | Repo | 2026 | japicmp status |
| https://plugins.gradle.org/plugin/me.champeau.gradle.japicmp | Registry | 2025-02 | Gradle japicmp plugin |
| https://github.com/FasterXML/jackson/wiki/Jackson-Release-3.1 | Wiki | 2026-02 | Jackson 3.1 LTS |
| https://raw.githubusercontent.com/FasterXML/jackson/master/jackson3/MIGRATING_TO_JACKSON_3.md | Docs | undated | Jackson 3 defaults |
| https://github.com/google/gson | Repo | 2026 | Gson maintenance mode |
| https://github.com/square/moshi/ | Repo | undated | Moshi |
| https://docs.junit.org/6.0.0/release-notes/ | Docs | 2025-09 | JUnit 6 |
| https://docs.spring.io/spring-boot/4.0/system-requirements.html | Docs | 2025-11 | Spring baseline |
| https://www.oracle.com/java/technologies/java-se-support-roadmap.html | Docs | undated | LTS dates |
| https://raw.githubusercontent.com/microsoft/playwright-java/main/pom.xml | Repo | 2026 | Playwright build |
| https://raw.githubusercontent.com/microsoft/playwright-java/main/driver/src/main/java/com/microsoft/playwright/impl/driver/jar/DriverJar.java | Repo | 2026 | Driver handling |
| https://github.com/SeleniumHQ/selenium/blob/trunk/java/src/org/openqa/selenium/manager/SeleniumManager.java | Repo | 2026 | Selenium Manager |
| https://github.com/dagger/dagger/tree/main/sdk/java | Repo | 2026 | Dagger Java SDK |
| https://github.com/pulumi/pulumi-java | Repo | undated | Pulumi Java |
| https://java.testcontainers.org/ | Docs | 2026 | Testcontainers |
| https://docs.gradle.org/current/userguide/dependency_verification.html | Docs | undated | Gradle verification |
| https://maven.apache.org/guides/mini/guide-reproducible-builds.html | Docs | undated | Maven reproducibility |
| https://bugs.openjdk.org/browse/JDK-8336479 | Bug | 2024-07 | Process.waitFor(Duration) |
| https://bugs.openjdk.org/browse/JDK-6523983 | Bug | old [OLD] | Pipe deadlock |
| https://flatt.tech/research/posts/batbadbut-you-cant-securely-execute-commands-on-windows/ | Blog | 2024-04 [OLD] | Windows batch quoting |
| https://blog.jetbrains.com/idea/2025/11/one-could-simply-add-nullability-check-support-without-even-noticing-it/ | Blog | 2025-11 | JSpecify tooling |
| https://github.com/OpenAPITools/openapi-generator/blob/master/docs/generators/java.md | Docs | undated | Unknown enum fallback |
| https://openjdk.org/jeps/413 | JEP | 2021 [OLD] | Javadoc snippets |
