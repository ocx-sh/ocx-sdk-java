# Research: JVM lore compliance checklist for a Gradle-built, zero-dependency Java SDK, Gradle plugin and docs site

## Metadata

**Date:** 2026-12-18
**Kind:** discover
**Domain:** packaging, ci-cd, testing, docs
**Triggered by:** `.agents/discussions/java-sdk-bootstrap.md` (60 settled decisions); one of six Discover workers
**Expires:** 2027-03-18 (lore carries dated "verified 2026-11-27" facts: Gradle 9.9.2 security floor, plugin versions)
**Sources:** `.agents/discussions/java-sdk-bootstrap.md`; `.agents/research/discover_java_sdk_recon.md`; `.claude/rules/{ocx-sdk,java-quality,gradle-build,kotlin-quality,maven-build,docs-quality,code-docs}.md`; `.claude/skills/{gradle-build-reference,java-quality-reference,kotlin-quality-reference,maven-build-reference,jvm-release,jvm-dependency-triage,ocx-sdk-reference,docs-quality-reference,docs-instrument,docs-plan,docs-review,code-docs-reference,code-docs-cleanup}/**` (see per-section "Read" lines)

Conventions in this file. Paths are repo-relative to `ocx-sdk-java`; `R/` = `.claude/rules/`, `GB/` = `.claude/skills/gradle-build-reference/`, `JQ/` = `.claude/skills/java-quality-reference/`, `KQ/` = `.claude/skills/kotlin-quality-reference/`, `JR/` = `.claude/skills/jvm-release/SKILL.md`, `SR/` = `.claude/skills/ocx-sdk-reference/`, `DQ/` = `.claude/skills/docs-quality-reference/`, `DI/` = `.claude/skills/docs-instrument/`, `DP/` = `.claude/skills/docs-plan/`, `CD/` = `.claude/skills/code-docs-reference/`. Severity: MUST blocks, SHOULD warns (say why not in commit body), CONSIDER suggests. "pinned" = an agreed default an adopter overrides once, in one place, never per module or call site; overriding is a recorded decision, ignoring is a violation. Every Gradle/Java grep uses `git ls-files -z --cached --others --exclude-standard -- ':(glob)...' | xargs -0 -r grep ...`; the exact command lives at the cited line (it is long; the check column names the job and cites the line). "Empty = finding" marks inverted checks (JAVA-CORE-03 / GRADLE-CORE-03).

Global rules that apply to every row below:
- GRADLE-CORE-01 / JAVA-CORE-01 (MUST): never reach green by weakening a check (no new `ignoreFailures`, `enabled = false`, `-x`, `@SuppressWarnings`, `@Disabled`, lowered coverage floor, widened exclusion, nor an edit to the gate's own convention plugin inside a functional change). Check: `git diff --stat -- gradle.properties build-logic buildSrc '*.versions.toml' '*.gradle.kts'` plus read added lines (`R/gradle-build.md:113`, `R/java-quality.md:96`).
- GRADLE-CORE-02 / JAVA-CORE-02 (MUST): a verification enters CI or a rule table only after it was watched go red on a planted violation (`R/gradle-build.md:114`, `R/java-quality.md:97`). Consequence for the planner: every gate pipeline needs a "plant a violation, see red" step.
- GRADLE-CORE-03 / JAVA-CORE-03 (SHOULD): state whether empty output is pass or finding (`R/gradle-build.md:115`, `R/java-quality.md:98`).
- "Done" = a command, its exit code and the tree it ran against are named (`R/gradle-build.md:74`, `R/java-quality.md:59`). Always `./gradlew`, never `gradle` on PATH (`R/gradle-build.md:54`).

## 1. Gradle build

Read: `R/gradle-build.md` (whole), `GB/{structure-and-conventions,toolchains-and-compilation,caching-and-correctness,dependencies,plugin-authoring,ci,publishing,distribution}.md`, `GB/SKILL.md`. Rule index gate (`R/gradle-build.md:45-52`): `./gradlew help --configuration-cache` (cheapest), `./gradlew validatePlugins`, `./gradlew check`, `./gradlew build`, `./gradlew buildHealth`, `./gradlew publishToMavenLocal`. One named target: `check`; wire every gate task into it from a convention plugin; switches live in root `gradle.properties`, never CI-only flags (`R/gradle-build.md:66-72`). `validatePlugins` is the one task outside `check` and runs as its own CI step.

### 1.1 Layout, settings, convention plugins, catalog

| ID | Sev | Rule (short) | Check | Cite |
|---|---|---|---|---|
| GRADLE-STRUCT-01 | SHOULD, pinned default | New shared logic in an included build `includeBuild("build-logic")`; greenfield starts with `build-logic`; never call `buildSrc` deprecated | grep `includeBuild|pluginManagement|rootProject.name` in settings; list `build-logic/` `buildSrc/` | GB/structure-and-conventions.md:60 |
| GRADLE-STRUCT-02 | SHOULD | If build-logic holds both Settings plugins (`*.settings.gradle.kts`) and ordinary convention plugins, split Settings plugins into a separate minimal included build reached only via `pluginManagement { includeBuild }` | same grep; read what the `pluginManagement` build contains. Relevant: the Gradle plugin may be a `Plugin<Settings>` (PLUG-23) | :61 |
| GRADLE-STRUCT-03/04/05 | MUST | In precompiled script plugins: no `libs.x` accessor, no `org.gradle.accessors.dm.LibrariesForLibs`, no `alias(libs.plugins.x)`; bind catalog via `extensions.getByType<VersionCatalogsExtension>().named("libs")` + `findLibrary(..).get()`; declare plugin marker artifact in `build-logic/build.gradle.kts` `dependencies {}` and apply by `id("...")` | grep `libs\.`, `org.gradle.accessors.dm`, `alias(libs.plugins` under `build-logic/**/*.gradle.kts` (blocks at :88-99). A hit in `build-logic/build.gradle.kts` itself is correct | :82-84 |
| GRADLE-STRUCT-06 | MUST (only if buildSrc reads catalog) | `buildSrc/settings.gradle.kts` must re-declare the catalog | moot with `build-logic` | :85 |
| GRADLE-STRUCT-07 | MUST | No `allprojects {}` / `subprojects {}` / `project(":x") {}` in root build beyond `group`/`version`; use convention plugins | grep in root `build.gradle.kts` (:120-125) | :129 |
| GRADLE-STRUCT-08 | SHOULD | `rootProject.name` set explicitly | grep; empty = finding | :130 |
| GRADLE-STRUCT-09 | SHOULD | Read how the module list is produced before adding a module; never append literal `include(":x")` beside a generator | read `settings.gradle.kts`; `./gradlew projects` | :131 |
| GRADLE-STRUCT-10 | MUST | No two projects with identical last path segment in a build with uniform explicit `group` | `./gradlew projects ... | uniq -d` AND grep `group =`; MUST fire only if both non-empty | :143 |
| GRADLE-STRUCT-11 | MUST | `org.gradle.*` keys only in a build root's `gradle.properties` (classify directory first: has settings file, is `buildSrc`, or named by `includeBuild`) | `find . -name gradle.properties`; `grep -nE '^\s*org\.gradle\.'` in non-root files; empty = pass. Note `build-logic/gradle.properties` is a build root | :160 |
| GRADLE-STRUCT-12 | MUST | Remote build-cache `isPush` gated on `providers.environmentVariable("X").isPresent` (a write credential), never CI-ness/branch/`System.getenv`. Empty is a pass only if no `remote(` block | grep `isPush|push =` across `settings.gradle*`, `*.settings.gradle.kts` (:169-173) | :166 |
| GRADLE-DEP-08 | MUST | Detect a catalog by content not by `libs.versions.toml` filename | grep `versionCatalogs` in settings; grep `alias(libs.` | GB/dependencies.md:76 |
| GRADLE-DEP-09 | MUST | A catalog is not a pin; a committed lockfile is required before "pinned" is claimed | `find . -name gradle.lockfile -o -name buildscript-gradle.lockfile` | :77 |
| GRADLE-DEP-10 | SHOULD | Repositories once in `dependencyResolutionManagement` with `RepositoriesMode.FAIL_ON_PROJECT_REPOS`; no `^repositories` in module build files | grep `FAIL_ON_PROJECT_REPOS` (hit = pass), grep `^repositories` (hit = finding) | :111 |
| GRADLE-DEP-11 | MUST (only if a non-public repo is declared) | internally-owned groups via `exclusiveContent`, not bare `includeGroup` | grep `includeGroup|exclusiveContent` | :112 |
| GRADLE-TOOL-05 | SHOULD | Add only measured `gradle.properties` keys, each with a measurement comment; adopted set `org.gradle.jvmargs`, `caching`, `parallel`, `configuration-cache`; never `workers.max`, `vfs.*`, `daemon=true` | read the file (grep -v comments) | GB/toolchains-and-compilation.md:134 |
| GRADLE-TOOL-06 | MUST | No `compile(`/`runtime(`/`testCompile(`/`testRuntime(` configurations | grep, read each hit | :143 |
| GRADLE-TOOL-07 | SHOULD | `plugins {}` block, no `apply plugin:` in real build logic | grep `apply plugin:` | :144 |
| GRADLE-TOOL-09 | SHOULD | No new Ant integration or `zipTo`/`unzipTo` in build logic (Gradle 10 removal); use `Copy`/`Sync`/`Zip`/`Exec` or injected `FileSystemOperations`/`ExecOperations` | grep `ant\.|AntBuilder|org.apache.tools.ant|zipTo(|unzipTo(` incl `build-logic/**/*.kt` | :145 |

Kotlin DSL: the lore uses Kotlin DSL as the example language and says Groovy build files are "not a finding" (GB/structure-and-conventions.md:36-38). The mandate picks Kotlin DSL (discussion :93). No rule forbids Groovy build scripts; none requires Kotlin DSL either. Because `**/*.gradle.kts` is deliberately in BOTH `gradle-build` and `kotlin-quality` globs, editing a `.gradle.kts` loads both rule sets (R/gradle-build.md:176-181). See section 5.

### 1.2 Wrapper, toolchain, encoding

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| GRADLE-TOOL-03 | MUST | Every `gradle-wrapper.properties` has `distributionSha256Sum`; regenerate with `./gradlew wrapper --gradle-version "$VERSION" --gradle-distribution-sha256-sum "$SUM"` never by hand; always pass the sum on a version change (Gradle 9.9.0 keeps old property values) | grep `distributionSha256Sum` per wrapper file; version observed on the release list, never from memory | GB/toolchains-and-compilation.md:113 |
| GRADLE-TOOL-04 | SHOULD | `-bin` distribution; URL and checksum change in one hunk; `-all` needs an adjacent reason | grep `distributionUrl` | :114 |
| GRADLE-TOOL-08 | MUST if repo commits `verification-metadata.xml` (it must, see DEP-15), else SHOULD | `distributionUrl` >= Gradle 9.9.2 on 9.x (8.14.8 on 8.x). Re-read https://github.com/gradle/gradle/security/advisories before bump (floor was set 2026-11-27) | read version in each `distributionUrl`. NOTE: this floor interacts with the plugin's Gradle-support floor only through TestKit, not the wrapper | :115 |
| GRADLE-DEP-17 | MUST (committed wrapper jar) | CI validates wrapper jar: `gradle/actions/wrapper-validation` unless `setup-gradle` v4+ already present w/o `validate-wrappers: false` | grep `wrapper-validation|setup-gradle@|validate-wrappers` in `.github/**`; empty while wrapper jar tracked = finding | GB/dependencies.md:181 |
| GRADLE-TOOL-01 | MUST | Compiling JDK pinned with `java { toolchain { languageVersion = JavaLanguageVersion.of(N) } }` in a convention plugin reaching every JVM module; never ambient `JAVA_HOME`; never `sourceCompatibility` as evidence. Requested toolchain version must be supported by the wrapper's Gradle: 25 needs Gradle >= 9.1.0, 26 needs >= 9.4.0, 27 needs >= 9.8.0 | `./gradlew -q javaToolchains`; grep `JavaLanguageVersion.of|jvmToolchain(`. Green `build` is not evidence | :56 |
| GRADLE-TOOL-02 | MUST | JDK acquisition is exactly one of: foojay resolver in the SETTINGS file XOR `org.gradle.java.installations.auto-download=false` with CI-installed JDKs. Never neither, never both | grep `foojay-resolver` in settings + `grep -n auto-download gradle.properties`; exactly one hit = pass. The discussion picks the second route (discussion :113-116) via `org.gradle.java.installations.fromEnv` | :57 |
| JAVA-PLAT-12 | MUST | `options.encoding = "UTF-8"` on every `JavaCompile` via `tasks.withType<JavaCompile>().configureEach` in a convention plugin | grep `options.encoding`; empty = finding | :96 |
| JAVA-PLAT-13 | MUST (Windows runner in scope: yes, `verify-deep` has 3 OSes), else SHOULD | `org.gradle.jvmargs=-Dfile.encoding=UTF-8` in ROOT `gradle.properties` (task-level flag insufficient) | `grep -n file.encoding gradle.properties`; hit must be inside `org.gradle.jvmargs` | :97 |
| JAVA-PLAT-01 | MUST | toolchain JDK and bytecode floor are two explicit numbers; floor = `options.release`, never `sourceCompatibility`/`targetCompatibility` alone. Gradle snippet at GB/toolchains-and-compilation.md:80-84 (`toolchain 25`, `options.release = 17`) | grep `options.release`; absent = finding | R/java-quality.md:73; JQ/platform-and-versions.md (see section 2) |

Toolchain vs floor facts: Gradle 9.0.0 raised the JVM that RUNS Gradle to 17; current line accepts 17..27, 27 from 9.8.0 (GB/toolchains-and-compilation.md:39). A toolchain newer than the wrapper's Gradle fails at configuration time (:40). `ocx.toml` binds Temurin 17/21/25/26 + Corretto (discussion :113): toolchain 26 needs Gradle >= 9.4.0.

### 1.3 Configuration cache, task wiring, build cache, reproducible archives

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| GRADLE-CACHE-01 | MUST | No `Project` access in a task action (`getProject()`, `project.copy/exec/logger`); inject `FileSystemOperations`/`ExecOperations`; bind to `Property<T>` | run `./gradlew build --configuration-cache`; no "N problems" line and no `build/reports/configuration-cache/` = pass; grep prefilter at :78-82 covers `*.java` | GB/caching-and-correctness.md:71 |
| GRADLE-CACHE-02 | MUST | No file read, process spawn or `Configuration` resolve at configuration time; use `providers.fileContents`, `providers.exec()/javaexec()`, a `ValueSource`, or defer into the task. Gradle 9.8.0 deprecates starting a process at configuration time; Gradle 11 errors | same run | :72 |
| GRADLE-CACHE-03 | MUST | Never enumerate `System.getenv()`/`getProperties()`; one named key or `providers.environmentVariablesPrefixedBy` | grep | :73 |
| GRADLE-CACHE-04 | MUST | No `BuildListener`/`TaskExecutionListener`; use a Build Service implementing `OperationCompletionListener` + `BuildEventsListenerRegistry` | grep incl `*.java` | :74 |
| GRADLE-CACHE-05 | MUST | No live-JVM state (`ClassLoader`, `Thread`, `Socket`, `OutputStream`, `Lock`, `Semaphore`...) in a task field; `Gradle`/`Settings`/`SourceSet`/`Configuration` never inputs; a Build Service holds shared live state | the CC run | :75 |
| GRADLE-CACHE-06 | SHOULD, pinned; raised to MUST for any module you publish | `org.gradle.configuration-cache=true` in root `gradle.properties` (not CI flag); `--configuration-cache-problems` stays `fail`; `warn` needs a tracking issue | grep `configuration-cache` in `**/gradle.properties` (empty = finding); grep `configuration-cache-problems=warn` | :120 |
| GRADLE-CACHE-08 | SHOULD | Run identical invocation twice; second must print `Reusing configuration cache.` (Gradle 9 silently disables instead of failing, e.g. literal `credentials {}` in a `maven-publish` repo) | run twice, grep literal line | :121 |
| GRADLE-CACHE-09 | MUST | `org.gradle.isolated-projects`, never `org.gradle.unsafe.isolated-projects` | grep | :144 |
| GRADLE-CACHE-10 | SHOULD | Isolated Projects not a required CI check; diagnostics only | grep key in gradle.properties and `*.yml` | :145 |
| GRADLE-CACHE-11 | MUST | Every task/transform property has exactly one input/output annotation (`@Input @InputFile @InputDirectory @InputFiles @OutputFile @OutputDirectory @Nested @Internal @Console`); `@Optional` is a modifier | `./gradlew validatePlugins` (`missing_annotation`) | :177 |
| GRADLE-CACHE-12 | MUST | File/`RegularFileProperty`/`DirectoryProperty` never `@Input` | `validatePlugins` `incorrect_use_of_input_annotation` | :178 |
| GRADLE-CACHE-13 | MUST | Every cacheable file input declares normalization (`@PathSensitive(NONE)` file, `(RELATIVE)` directory, `@Classpath`/`@CompileClasspath`); never `ABSOLUTE` | `validatePlugins` + grep `PathSensitivity.ABSOLUTE` | :179 |
| GRADLE-CACHE-14 | SHOULD | A JVM compile classpath input is `@CompileClasspath` | grep `compileClasspath|Classpath` -B2; not caught by validatePlugins | :180 |
| GRADLE-CACHE-15 | MUST | Task-to-task wiring through provider chain (`from(task)`, `flatMap`), never bare `File`/`archivePath` | `validatePlugins` `implicit_dependency` | :181 |
| GRADLE-CACHE-17 | MUST | On Gradle >= 9.0.0 do NOT set `reproducibleFileOrder`, `preserveFileTimestamps`, `useFileSystemPermissions()` on archive tasks (defaults already reproducible; setting is dead code or an opt-out needing a comment). Reproducible archives are therefore free on Gradle 9 | grep the three names; hit without justifying comment = finding | :199 |
| GRADLE-TOOL-05 / CI-04 | MUST (CI-04) | Build cache: `org.gradle.caching=true` in root `gradle.properties`, never CI-only `--build-cache`; a flag in a workflow needs a comment | grep `--configuration-cache|--build-cache` in workflows, then `gradle.properties` | GB/ci.md:67 |

Mandate cross-check (discussion :179-180): "second run reports tool tasks UP-TO-DATE, relocated checkout FROM-CACHE, configuration cache reused" maps onto CACHE-08 (second run), CACHE-13 (relocatable = no `ABSOLUTE`), PLUG-09/25 (see 1.4). No lore row tests relocation directly except PLUG-25's "survives clean" leg and CACHE-13's rationale.

### 1.4 Writing a Gradle plugin (java-gradle-plugin, TestKit, marker, compatibility)

Gradle plugin language: lore's pinned floor is keyed on the plugin's implementation language (GRADLE-PLUG-11). A Java plugin (discussion :130-131) is neither the "Kotlin-DSL plugin" nor "Groovy-DSL plugin" the row names; see conflicts section.

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| GRADLE-PLUG-01 | MUST | `./gradlew validatePlugins` as its own CI step whose exit gates the job | grep `validatePlugins` in `.github/workflows/**`; empty with a `gradlePlugin {}` block = finding | GB/plugin-authoring.md:41 |
| GRADLE-PLUG-02 | MUST | In every module applying `com.gradle.plugin-publish`: `validatePlugins { enableStricterValidation = true }` | grep `enableStricterValidation` | :42 |
| GRADLE-PLUG-03 | MUST | No import from `*.internal.*`, no Gradle type ending `Internal`/`Impl` | grep `import org\.gradle\..*\.internal\.` in `src/**/*.java` | :69 |
| GRADLE-PLUG-04 | MUST | Never assume another plugin applied; `pluginManager.apply` or `withPlugin` | grep `extensions.getByType|plugins.hasPlugin|afterEvaluate` | :70 |
| GRADLE-PLUG-05 | MUST | No `afterEvaluate {}` (carve-out: fail-fast validation of own extension); use `convention()`, lazy `Property`/`Provider` | grep | :71 |
| GRADLE-PLUG-06 | CONSIDER | No `Project.getProperties()` / `Project.container(...)`; use `providers.gradleProperty`, `objects.domainObjectContainer` | grep `.getProperties()|project.container(` | :72 |
| GRADLE-PLUG-07 | MUST | No unqualified `System.getenv()`, `ProcessBuilder`, `Runtime.exec`, `ExecOperations.exec` at configuration time; use `providers.exec()` (simple) or a custom `ValueSource` | CC problems run `./gradlew help --configuration-cache --configuration-cache-problems=warn` + grep; hit outside `ValueSource.obtain()` = violation | :94 |
| GRADLE-PLUG-08 | MUST | Read external CLI once inside a `ValueSource` with injected `ExecOperations`; hold the parsed result in a `BuildService` whose parameter is the already-obtained value; NEVER a `BuildService` driving a `ValueSource` | reading heuristic on dependency direction | :95 |
| GRADLE-PLUG-09 | MUST | A task that spawns an external tool builds the child env explicitly from declared annotated inputs (`MapProperty`) and passes `exec { environment(map) }`; never inherit the daemon environment | grep `@TaskAction -A 30`; each `exec{}`/`javaexec{}` carries `environment(...)` | :96 |
| GRADLE-PLUG-22 | MUST | Never implement `JavaToolchainResolver` or add a `toolchainManagement { jvm { javaRepositories } }` entry to provision a non-JDK tool | reading heuristic; grep `JavaToolchainResolver|toolchainManagement` | :97 |
| GRADLE-PLUG-23 | MUST | Provision a pinned external binary from a `BuildService` registered exactly once by `gradle.sharedServices.registerIfAbsent(...)` inside `Plugin<Settings>.apply()`; download in the service's execution-time method, never in `apply()` nor `ValueSource.obtain()` | heuristic on `apply()` + 2 TestKit legs: (a) multi-project fixture, service appends one marker line to a fixed file, one `build()` leaves exactly one entry; (b) `help --configuration-cache` twice, second output has literal `Reusing configuration cache.` No static counter / `withDebug(true)` | :98 |
| GRADLE-PLUG-24 | MUST | sha256 of a provisioned binary enforced by throwing from execution-time code (service or task action), never inside a `ValueSource` | grep `MessageDigest|sha256`; EMPTY = finding on a plugin that provisions a binary; TestKit leg with tampered expected hash must `buildAndFail()` with the consuming task never executed, repeated under `--configuration-cache` | :99 |
| GRADLE-PLUG-25 | MUST | Provisioned binary cached under `GRADLE_USER_HOME` or a dedicated tool home, never `build/`; "already provisioned" keyed on expected sha256, not file presence | 2 TestKit legs: build, `clean`, build again with `forwardOutput()` no re-download marker; pre-placed wrong-content file at expected path must re-fetch or fail | :100 |
| GRADLE-PLUG-26 | MUST | Shared `BuildService` parameters set inline in `registerIfAbsent(...) { parameters {} }`, never mutated after, read back only via `findByName(String)` | grep `sharedServices` | :101 |
| GRADLE-PLUG-27 | SHOULD | Run `help -Dorg.gradle.isolated-projects.diagnostics=true` against the plugin's own functional-test build at least once per release; never put `org.gradle.isolated-projects=true` in a required CI job | TestKit `withArguments("help","-Dorg.gradle.isolated-projects.diagnostics=true")`, assert no violation summary (never assert emptiness) | :102 |
| GRADLE-PLUG-10 | MUST | Dedicated functional-test leg with `--configuration-cache`, separate from the version matrix; declare `compatibility { features { configurationCache = true } }` only when that leg is green | grep `release-candidate|configuration-cache` in workflows + the block | :155 |
| GRADLE-PLUG-11 | MUST, pinned default | Declare a consumer-Gradle floor consistent with the plugin language: Kotlin-DSL plugin on Gradle 9.x requires consumer Gradle >= 8.11 (first with Kotlin metadata 2) and KGP >= 2.0.0; Groovy-DSL one reaches 7.0. Test the floor with `GradleRunner.withGradleVersion(<floor literal>)` | grep `withGradleVersion`; floor stated only in README = violation | :152 |
| GRADLE-PLUG-12 | MUST, pinned default | TestKit matrix >= 2 legs: declared floor (default 8.11) + current stable 9.x, both on the PR job | grep `withGradleVersion`: >= 2 distinct targets | :153 |
| GRADLE-PLUG-13 | SHOULD, pinned scheduled-only | `release-candidate` leg only on `schedule:`/`workflow_dispatch:` jobs, never `pull_request` | grep `release-candidate` in workflows | :154 |
| GRADLE-PLUG-14 | MUST | If plugin has `compileOnly` on another plugin's API, functional tests must not use `withPluginClasspath()`; publish to a local Maven repo and use `pluginManagement { repositories {} }` | grep `compileOnly(` and `withPluginClasspath` | :156 |
| GRADLE-PLUG-15 | SHOULD | Functional tests assert only on `BuildResult`, task outcomes and files; never statics / in-process state; do not import the plugin's impl classes | grep base package in functional-test source set | :157 |
| GRADLE-PLUG-16 | CONSIDER | pin `org.gradle.testkit.dir` / `withTestKitDir` project-relative on reused runners | grep | :158 |
| GRADLE-PLUG-29 | MUST | A `Plugin<Settings>` functional test applies the plugin from the generated project's `settings.gradle(.kts)` `plugins {}` block (with `pluginManagement {}` first), never from a build file; prefer `file://` Maven repo through `pluginManagement` | read generated test project | :159 |
| GRADLE-PLUG-20 | SHOULD | Route "publishes a plugin" on `com.gradle.plugin-publish` in `plugins {}`, not on `validatePlugins` presence | grep `-l com.gradle.plugin-publish` | :210 |
| GRADLE-PLUG-17 | MUST (published) | `gradlePlugin {}` sets top-level `website` and `vcsUrl`; per plugin `id`, `implementationClass`, `displayName`, `description`, `tags`, `compatibility { features { configurationCache = ... } }`; `isolatedProjects = true` only after diagnostics clean; never drop a once-declared feature. Only declarable features: `configurationCache`, `isolatedProjects` | `./gradlew publishPlugins --validate-only` exit 0 + read each plugin entry's seven fields + diff `compatibility` block vs last tag | :211 |
| GRADLE-PLUG-18 | MUST (published) | `publishPlugins --validate-only` on every PR; bare `publishPlugins` only in a tag/release-gated job reading `GRADLE_PUBLISH_KEY`/`GRADLE_PUBLISH_SECRET` from env; no `gradle.publish.key/secret` in tracked files | grep (blocks :222-227) | :212 |
| GRADLE-PLUG-19 | MUST (one-way door) | Plugin id reverse-DNS, lowercase, controlled namespace, chosen before the first `publishPlugins`; ids cannot be renamed. Mandate id `sh.ocx` (discussion :91-92) | reading check vs Plugin Portal search + module `group` | :213 |
| GRADLE-PLUG-21 | SHOULD | Shading a plugin is opt-in; `com.gradleup.shadow`; relocate only for named collision with a comment. Mandate: zero deps, so no shading expected | grep `johnrengelman|relocate(` | :214 |
| GRADLE-PLUG-28 | MUST | Moving `javax.annotation` (JSR-305) to `org.jspecify.annotations` on a plugin's exported types needs a major version + migration note | review half + TestKit fixture. For a NEW plugin: use JSpecify from the first release (see section 3) | :215 |
| GRADLE-DIST-01 | MUST | Classify each module (a) program, (b) loaded into another process e.g. Gradle plugin, (c) dependency; write it beside the packaging block | reading check | GB/distribution.md:43 |
| GRADLE-DIST-02 | MUST | No merged jar under a library's primary coordinates (vendoring needs relocation + real POM deps + written reason) | read | :44 |
| GRADLE-DIST-04 | MUST | A library ships exactly: jar, sources jar, javadoc jar, complete POM + Gradle Module Metadata. No application/bootJar/jlink/jpackage/container, no `-all|-fat|-shaded` classifier | `./gradlew outgoingVariants` / read POM | :45 |
| GRADLE-DIST-03 | MUST | Shading a published plugin opt-in; audit built jar for unrelocated third-party packages | grep | :46 |
| GRADLE-DIST-05..21 | MUST/SHOULD | Only apply if any shading ever happens: exclude `META-INF/*.SF|DSA|RSA|EC` (05), `module-info` multi-release (06), `mergeServiceFiles()` (07), `com.gradleup.shadow` >= 9.6.0 (21), not `johnrengelman` (12). Inert under zero-dep | | :72,:73,:74,:120,:121 |

Plugin-structure facts forced by the lore (not by the mandate): (1) plugin classes must not import Gradle `internal` types (PLUG-03); (2) the plugin may not do ANY process spawn at configuration time except via `providers.exec()` or `ValueSource` (PLUG-07); (3) provisioning/download is in a `BuildService` at execution time, hash enforced there (PLUG-23/24); (4) cache location outside `build/` (PLUG-25); (5) tools reach tasks only through annotated inputs and an explicit child env (PLUG-09). The discussion's "ValueSource for process calls at configuration time, BuildService for shared state, launcher as nested input" (discussion :109-112) is consistent with PLUG-08 only if the BuildService does NOT read from the ValueSource's provider in reverse (see conflicts C-13).

### 1.5 Dependencies: locking, verification, scopes

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| GRADLE-DEP-12 | MUST, pinned (publishes releases) | `dependencyLocking { lockAllConfigurations() }` + committed `gradle.lockfile` (+ `buildscript-gradle.lockfile` when buildscript classpath locked) | `find . -name gradle.lockfile`; `git ls-files --error-unmatch` on each | GB/dependencies.md:153 |
| GRADLE-DEP-13 | MUST given DEP-12 | Never lock a configuration resolving a `-SNAPSHOT`/changing module | grep `-SNAPSHOT|isChanging|changing =` | :154 |
| GRADLE-DEP-14 | SHOULD | `--write-locks` only in a dedicated gated lockfile job; read `git diff --stat -- '*.lockfile'` | grep `write-locks` in `.github/**` | :155 |
| GRADLE-DEP-15 | MUST, pinned (publishes releases) | Bootstrap `gradle/verification-metadata.xml` with `./gradlew --write-verification-metadata sha256,pgp`, commit, human review of EVERY regeneration diff; a CODEOWNERS or branch-protection entry must cover it | `find . -name verification-metadata.xml`; grep `verification-metadata` in `.github/**` (CODEOWNERS entry). NOTE: the run lands on `main` with no PR and no human (discussion :88-90, :58); CODEOWNERS entry is the only statable check | :179 |
| GRADLE-DEP-16 | MUST given DEP-15 | Only `sha256`/`sha512` count; PGP keys by full 40-hex fingerprint; never clear `checksum is missing` by disabling verification or hand-editing; rerun bootstrap | grep `<md5|<sha1|id="[0-9A-Fa-f]{1,39}"`: hit = finding; `grep -c '<sha256'` zero = finding | :180 |
| GRADLE-DEP-18 | MUST | Never write a version string not observed to resolve this session | `./gradlew :<module>:dependencies --refresh-dependencies` in throwaway worktree; bump commit links the run or its log | :204 |
| GRADLE-DEP-07 | MUST | No range, `+`, `latest.release`, `latest.integration`, `-SNAPSHOT` in a build producing a release artifact | grep (:89-92); empty = pass | :75 |
| GRADLE-DEP-01 | MUST | `api` iff a type is in a public signature/superclass/field/annotation, else `implementation` | `./gradlew :<m>:projectHealth` (DAGP); `build` is not evidence | :40 |
| GRADLE-DEP-02 | MUST | Never leave a runtime-reached (reflection/ServiceLoader) dep on `compileOnly` | `dependencies --configuration runtimeClasspath` | :41 |
| GRADLE-DEP-03 | MUST | Annotation processors on `annotationProcessor` (+ `compileOnly` for annotations). Error Prone/NullAway live here | `projectHealth` no `unusedAnnotationProcessors` | :42 |
| GRADLE-DEP-04 | SHOULD, pinned | Wire `com.autonomousapps.dependency-analysis` (or `build-health`) with at least one issue category `severity("fail")`; `fixDependencies` only with `--upgrade` | grep `autonomousapps` | :43 |
| GRADLE-DEP-05 | MUST | No `enforcedPlatform()` in a published/consumed library | grep, read module | :73 |
| GRADLE-DEP-06 | MUST | No `strictly(...)` / `!!` in a published library's `api`/`implementation` | grep | :74 |
| GRADLE-TOOL-08 (see 1.2) | | | | |

Zero-dependency consequence: JAVA-API-15 (section 2) makes runtime-scope dependency lists empty, so DEP-01/05/06 reduce to `compileOnly` JSpecify and test/lint configurations. Locking must nevertheless cover `lockAllConfigurations()` including the Error Prone, Checkstyle, Spotless, JaCoCo, japicmp and TestKit classpaths, and `verification-metadata.xml` must verify the plugin classpath too (DEP-16 `buildscript-gradle.lockfile`).

### 1.6 CI around Gradle (`.github/workflows/**`; no glob loads this; the rule index routes there by hand, R/gradle-build.md:143)

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| GRADLE-CI-01 | MUST | Every Gradle job uses `gradle/actions/setup-gradle` before the first call and `./gradlew`; or `wrapper-validation` instead; never both, never neither | grep `setup-gradle|wrapper-validation` (empty = finding); grep `run: gradle |- gradle ` (hit = finding) | GB/ci.md:64 |
| GRADLE-CI-02 | SHOULD | No hand-rolled `actions/cache` over `~/.gradle` | grep `actions/cache` | :65 |
| GRADLE-CI-03 | SHOULD | `cache-read-only: false` never in `pull_request` jobs | grep | :66 |
| GRADLE-CI-04 | MUST | see 1.3 | | :67 |
| GRADLE-CI-05/06 | MUST / SHOULD | Only if a build-scan/develocity plugin is applied: publishing gated on `authenticated`, obfuscate; `uploadInBackground=false` in CI | grep settings | :114-115 |
| GRADLE-CI-07 | SHOULD, pinned default | three legs (floor, one intermediate, current LTS), each `distribution:` explicit, `temurin` default; `java-version` from a matrix axis of >1 value | grep `setup-java|java-version` | :152 |
| GRADLE-CI-08 | SHOULD | coverage report/floor and format/lint gate run on exactly ONE named matrix leg | grep `jacocoTestReport|spotlessCheck|codecov` | :153 |
| GRADLE-CI-09 | MUST | every `uses:` pinned to a 40-hex SHA with version comment; `./` local actions exempt | grep `uses:` minus 40-hex; any line = finding | :169 |
| GRADLE-CI-10 | MUST | `permissions:` at workflow root, from `contents: read` | `grep -L '^permissions:'`; any file listed = finding | :170 |
| GRADLE-CI-11 | SHOULD | If relying on GitHub alerts for Gradle deps run `gradle/actions/dependency-submission` in own job on default branch; `gradle/actions` >= v6.4.1 for `download-and-submit` | grep | :191 |
| GRADLE-CI-12 | SHOULD | one update bot only (Renovate here via conventions' `renovate.json`; never add Dependabot) | `ls` the three configs | :192 |

Conflict preview: `verify-basic.yml` / `verify-deep.yml` are template-owned (recon `discover_java_sdk_recon.md:104`), so GRADLE-CI-01/09/10 bind files the repository may not hand-edit. A gap goes to `ocx-sh/conventions` (discussion :143-144).

### 1.7 Multi-module facts

No lore row defines a multi-module layout beyond STRUCT-07/09/10 above, TOOL-01 ("convention plugin that reaches every JVM module"), JAVA-TEST-07 `maxParallelForks` (JQ/testing.md, section 4) and GRADLE-PLUG-20/GRADLE-DIST-01 (classify each module: the library is case (c), the Gradle plugin is case (b)). The mandate's two modules (library + plugin, discussion :91-92) plus `build-logic` need: distinct leaf names if a uniform `group` is set (STRUCT-10; `sh.ocx:ocx-sdk` and plugin module must not both be called e.g. `sdk`), `rootProject.name` set (STRUCT-08), `checkstyle`/`spotless`/`japicmp` via convention plugins (CORE-01 note: the convention plugin is the gate, so a functional change must not edit it).

## 2. Java platform and API design

Read: `R/java-quality.md`, `JQ/{api-and-evolution,platform-and-versions,errors-and-resources,concurrency,security-and-untrusted-input,data-and-patterns}.md` (rows; `data-and-patterns` and `errors-and-resources` read as rule rows, not every prose paragraph). Gate (`R/java-quality.md:39-43`): `./gradlew compileJava` (Error Prone + NullAway run inside javac), `./gradlew check` (tests, coverage verification, japicmp, Checkstyle, SpotBugs), `./gradlew :sdk:publish --dry-run` (japicmp listed before every upload task). Examples in the lore use a module named `:sdk`; names are examples only.

### 2.1 Release floor, toolchain, module system

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| JAVA-PLAT-01 | MUST | Toolchain JDK and bytecode floor = two explicit numbers; floor via `options.release`; never `sourceCompatibility`/`targetCompatibility` alone | grep `options.release|maven.compiler.release`: empty = finding; grep `sourceCompatibility|targetCompatibility` then open the owning task | JQ/platform-and-versions.md:46 |
| JAVA-PLAT-02 | MUST, pinned default | floor **17**, toolchain current LTS **25** (as of 2026-11-27), CI matrix **17/21/25**; the 17 leg compiles on the toolchain with `options.release=17` and RUNS tests on a 17 launcher; Error Prone 2.43.0+ does not run on JDK 17, so a leg whose `javac` is JDK 17 caps Error Prone at 2.42.0. Override once, record why | grep `JavaLanguageVersion.of|options.release` and workflow `java-version`; read which JDK runs javac per 17 leg | :47 |
| JAVA-PLAT-03 | MUST | Before `jspecifyMode=true`: toolchain JDK 22+ (any vendor), or 21.0.8+/17.0.19+ OpenJDK-family with `-XDaddTypeAnnotationsToSymbol=true`; never Oracle 17/21 with the flag. Error Prone 2.46.0+ on JDK 21 needs the flag on every compile | grep `distribution:`, `vendor`, `addTypeAnnotationsToSymbol`. Toolchain 25 clears this "for free" | :48 |
| JAVA-PLAT-05 | MUST iff floor < 9 | module-info in separate execution | not applicable (floor 17) | :94 |
| JAVA-PLAT-06 | MUST | No `--illegal-access`; every `--add-opens/--add-exports` per module at point of use with a comment naming the library | `jdeps --jdk-internals -R "$JAR"`; grep `--illegal-access` | :124 |
| JAVA-PLAT-07 | MUST | Before raising a JDK major (floor or matrix), run `jdeps --jdk-internals -R <jar>` and `jdeprscan --for-removal <jar>` against every published artifact; hit = blocking. Check: grep `jdeps|jdeprscan` in workflows; empty = finding (so the CI must contain these invocations) | | :125 |
| JAVA-PLAT-08 | SHOULD | Before crossing JDK 21, check types implementing `List/Deque/Set/Map/Collection` for self-declared `getFirst/getLast/reversed...` | two-stage grep | :126 |
| JAVA-PLAT-09 | MUST | Every claim of an API removal/deprecation in a diff or comment carries its exact JDK number from the table at :142-153 | reading check | :127 |
| JAVA-PLAT-10 | MUST | Explicit `StandardCharsets` at every charset-less overload (highest-value: subprocess stdout) | grep `DefaultCharset|DM_DEFAULT_ENCODING` in build files (empty = finding: neither gate wired) + grep charset-less call sites | :165 |
| JAVA-PLAT-11 | SHOULD | Golden / generated-source output must not depend on `HashMap`/`HashSet` iteration or unsorted `ServiceLoader`; sort at the boundary. **Binds the new `sdkgen` Java backend and its golden** | reading heuristic + grep `new HashMap|new HashSet|ServiceLoader.load` | :166 |
| JAVA-PLAT-14 | MUST | `-Dfile.encoding` only `UTF-8` or `COMPAT` | grep | :200 |
| JAVA-PLAT-15 | SHOULD | A build step writing a `.properties` file into a published artifact must pin `java.properties.date` or write via sorted comment-free subclass; proof = build twice and diff the file bytes | grep `.store(` | :201 |
| JAVA-PLAT-18 | CONSIDER | One CI job under a non-English non-Latin locale | grep `user.language|user.country` | :202 |
| JAVA-PLAT-19 | SHOULD | No `setAccessible(true)` + `set` on a `final` field (JEP 500, JDK 26) incl. tests | grep `setAccessible(true) -A 3`; run suite with `--illegal-final-field-mutation=deny` where a 26+ launcher exists (Temurin 26 is bound) | :128 |
| JAVA-PLAT-12/13 | MUST | build-file encoding rows; see 1.2 | | GB/toolchains-and-compilation.md:96-97 |
| JAVA-API-12 | MUST (SDK, library) | Real `module-info.java` whose `exports` names exactly the public packages; `Automatic-Module-Name` is never a substitute (it is allowed only where the module cannot host a descriptor, with the reason written beside it). Diff the `exports` list against the package list the Javadoc task publishes | `find . -name module-info.java` empty = finding | JQ/api-and-evolution.md:130 |

JPMS gaps in the lore (verified by grep, nothing found): no rule says how a `module-info.java` marks JSpecify `compileOnly` (`requires static org.jspecify;` is the standard idiom, not in lore); no rule on module name vs package root; no rule on `opens`; JAVA-PLAT-05 (multi-release descriptor) not applicable at floor 17. KT-INTEROP-09 (`--patch-module` via `CommandLineArgumentProvider`) applies only if a module has BOTH `module-info.java` and Kotlin sources.

### 2.2 Public API shape, compatibility

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| JAVA-API-01 | MUST | Never change a published method's parameter or return type in place; add an overload | japicmp report (oldVersion = last coordinate published to the registry, not the previous tag); empty finding list = pass | JQ/api-and-evolution.md:73 |
| JAVA-API-02 | MUST, pinned | japicmp bound to `check`/`verify`; EVERY publish task depends on it; accepted breaks in a version-controlled allowlist with a reason string per entry; no bare skip, never `ignoreMissingClasses`. japicmp >= **0.27.0**; set the japicmp version explicitly even with `me.champeau.gradle.japicmp` 0.4.6 (does not state its bundled japicmp). revapi is the named not-chosen alternative | `./gradlew :sdk:publish --dry-run` lists japicmp ahead of every upload task (absence = finding); grep `ignoreMissingClasses|skip>true` with no allowlist file | :74 |
| JAVA-API-03 | MUST | A published interface never gains an abstract method without a `default`; seal it where the implementer set must stay closed | japicmp reports it as binary-compatible: READ the report | :75 |
| JAVA-API-04 | SHOULD | Never change a published `public static final` constant's value | read japicmp field section | :76 |
| JAVA-API-05 | MUST | `@Deprecated` carries `since` and a Javadoc `@deprecated`; `forRemoval` only with removal version in Javadoc | grep `@Deprecated -A 2` | :140 |
| JAVA-API-06 | SHOULD | `Optional` is a return type only; never a field/ctor param/method param; empty collection not `null` for no result | grep `Optional<...> name [;,)]` | :141 |
| JAVA-API-07 | MUST | `switch` over a sealed type this codebase owns carries no `default`/catch-all pattern | grep switches over sealed hierarchies; Error Prone `UnnecessaryDefaultInEnumSwitch` (enum half) | :162 |
| JAVA-API-08 | SHOULD | Classify "adding a permitted subtype" once in a written compatibility policy (minor or major) | diff of `permits` cites the policy. **Needed by the SDK: an open-union decode with an `Unknown` arm interacts with this** | :163 |
| JAVA-DATA-01 | MUST | Record component typed array/`Collection`/`List`/`Set`/`Map`/`Date` is copied in the compact constructor (`List.copyOf` etc.) | list records, read components | JQ/data-and-patterns.md:55 |
| JAVA-DATA-02 | MUST | No record component is an array | grep | :56 |
| JAVA-DATA-03 | MUST | `equals` implies `hashCode` in the same class; state-identity types are `record`s | Error Prone `EqualsHashCode`; grep floor | :90 |
| JAVA-DATA-04/05 | SHOULD | fields read by `equals` final; `compareTo` consistent with `equals` | read | :91-92 |
| JAVA-DATA-06 | SHOULD | Closed alternatives = `sealed interface` + one `record` per variant + pattern `switch`; not a tagged class / `instanceof` cascade / visitor | two greps | :117 |
| JAVA-DATA-07 | MUST | Pattern `switch` carries `case null` or the selector is proven non-null | two greps | :118 |
| JAVA-DATA-08 | MUST | `switch` over an enum THIS repository declares lists every constant, no `default`; keep `default` only over an enum the repo does not own | Error Prone `UnnecessaryDefaultInEnumSwitch:ERROR` | :119 |
| JAVA-DATA-09 | MUST | `Optional`-returning method never returns null; `Optional.of(x)` only for provably non-null | two greps | :157 |

**Builders vs constructors, unknown enum values, Optional**: the Java lore has NO rule on builders (only mentions a "builder" as a seam alternative in JAVA-PLAT-19) and NO rule that names unknown/open enum values. These come only from the SDK family contract: SDK-DEC-01 (keep unknown enum/union values) and SDK-API-01 ("Required arguments are constructor parameters and optional ones are setters", `SR/contract.md:90`). Combined with JAVA-API-06 (no `Optional` params), JAVA-DATA-08 (a repo-declared enum's switch lists every constant, no default) and JAVA-API-07/08 (sealed-union evolution), the shape of "open enum" and "union with Unknown arm" in Java is a design the architect must choose; the lore only forces the following constraints: (a) a Java `enum` cannot carry an unknown wire value, so an open enum needs a non-enum representation or an enum plus a raw-value carrier; (b) if it is a sealed interface, adding a variant is classified once by policy (API-08); (c) generated types are subject to JAVA-API-01..04 and japicmp like hand-written ones.

### 2.3 Pinned contracts quoted in full (JQ/api-and-evolution.md:187-188)

JAVA-API-14 (MUST for SDK and build plugin; **pinned**), verbatim rule text: "Map the process exit status onto a typed exception hierarchy through one enum of 16 sysexit members, and never parse stderr text to decide what failed. **Pinned:** the member set is agreed across sibling SDKs, so an adopter names their own table once and every implementation diffs against it." Rationale: "The value is that the table is agreed, not that it is derivable. A second implementation that invents its own numbering disagrees with the first silently, and in only one direction. Stderr text is not a contract in any tool that localises or reformats its messages." Verification: "Diff the enum's members against the table the sibling implementations ship: any divergence is a finding, an empty diff is the pass. Then [grep `getErrorStream`] and read each hit: stderr text driving control flow is the finding, stderr text logged or attached to an exception message is not. Where the temporary-failure code is retried, the placement of that retry is `JAVA-CONC-14`'s." Severity: MUST (SDK, build plugin). Grep block at :191-194 (`getErrorStream` in `src/**/*.java`); JAVA-CONC-14's grep at JQ/concurrency.md:238-240 (`stderr.*contains|matches|startsWith`).

JAVA-API-15 (MUST for SDK; **pinned**), verbatim rule text: "Hold the zero-runtime-dependency commitment on a published SDK: the JDK's own HTTP client plus a hand-rolled reader over the tool's JSON output. JSpecify is `compileOnly` or `provided` (CLASS retention), so it does not break the commitment. **Pinned.**" Rationale: "It is reachable in Java precisely because the JDK ships `java.net.http`, and it stops being reachable the moment a serialization or coroutines runtime enters the graph, which is the other half of the language decision above. Every runtime dependency is a version the consumer has to reconcile with their own." Verification: "The gate commands: the published POM's runtime-scope dependency list is empty, and any entry is the finding. A compile-only annotation artifact appearing there means its scope was declared wrong." Gate commands at :180-183: `./gradlew :sdk:dependencies --configuration runtimeClasspath   # no module entries is the pass`; Maven: `mvn dependency:list -DincludeScope=runtime`. Related pinned line (:45): "Flipping the surface to Kotlin-first ... ends `JAVA-API-15`."

Facts about these two rows that the architect needs: (1) JAVA-API-14 says the 16-member set is "agreed across sibling SDKs" and the check is "diff against the table the sibling implementations ship" => the sibling is the Rust generated `exit.rs` (recon `discover_java_sdk_recon.md:35-42,117` says 13 members in the contract ADR; discussion :240-242 open question recommends the generated exit table); (2) the HTTP client text is for provision (download of the `ocx` binary): JDK `java.net.http`; **no lore row governs HTTP use itself** (no TLS, redirect, timeout, checksum or https-only row exists in `JQ/`; those come from SDK-PROV-01 only, "verify sha256, use https only"); (3) the gate command uses `runtimeClasspath` only; the published POM check is the stricter one: also read `build/publications/*/pom-default.xml` for any `<scope>runtime|compile</scope>` `<dependency>`; (4) a JSON reader that is hand-rolled is "JAVA-API-15's own text"; JAVA-SEC-11 applies to it (cap allocations from input; `readNBytes(limit+1)`).

### 2.4 Process spawn and I/O (applies to the hand-written session layer, to provisioning, to the plugin launcher, and to the generated spawn template)

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| JAVA-CONC-09 | MUST | Every spawn point takes a launcher interface by constructor injection; `new ProcessBuilder(...).start()` only inside the one real implementation; test double subclasses `java.lang.Process`, no `mock(ProcessBuilder`/`mock(Process.class` | grep `new ProcessBuilder` in `src/main/**`: every hit inside the single launcher impl; grep tests for the mock forms (empty = pass). **The generated `spawn` template must satisfy this; plugin code too** | JQ/concurrency.md:206 |
| JAVA-CONC-10 | MUST | Drain stdout and stderr concurrently (two tasks) or `redirectErrorStream(true)` only where stdout is not a machine payload; never one to EOF before the other | reading check (no lint). JSON on stdout => redirect is wrong => two drain tasks | :207 |
| JAVA-CONC-11 | MUST | Kill ladder `destroy()` -> `waitFor(grace)` -> `destroyForcibly()` -> `waitFor()` from a `finally`/try-with-resources on every spawn path; walk `process.descendants()` if the CLI forks. Windows: both are `TerminateProcess`; `Process.supportsNormalTermination()` detects. `waitFor(Duration)` is JDK 24 sugar: with floor 17 use `waitFor(long, TimeUnit)` | grep `new ProcessBuilder|launch(` and `descendants()` (empty = finding unless a written statement that CLI never forks; `ocx exec` forks children) | :208 |
| JAVA-CONC-12 | MUST | `ProcessBuilder.environment()` `.clear()`-ed before any put; `System.getenv()` read in exactly ONE class (the classified environment table); caller-explicit variables never read from ambient env in any branch incl. fallback. The text says the Gradle-side `ValueSource`/`BuildService` spine and this table "must agree on one table or they will drift" | grep `.environment() -A 3` and `System.getenv` in `src/main/**`, hits outside the one builder class = finding | :209 |
| JAVA-CONC-13 | MUST (explicit `Executor`) / SHOULD (`onExit` over virtual threads), pinned: `onExit()` on floor 17 | async path = `Process.onExit()` CompletableFuture; every blocking stage passes an explicit bounded `Executor`; no `ForkJoinPool.commonPool()` for blocking callbacks (except `ManagedBlocker`); do not adopt virtual threads here as the reason to raise the floor | grep `onExit()` chain `...Async` has `Executor` arg; grep `Thread.ofVirtual|newVirtualThreadPerTaskExecutor` empty unless floor raised | :210 |
| JAVA-CONC-14 | MUST, pinned placement | A retryable exit status is retried INSIDE the spawn/run call, strictly BEFORE any exception object for that attempt is constructed; retryability is a fixed NO-ARGUMENT property of the exception type or the exit-code enum, never a ctor parameter from a retry policy. Two tests: (1) fake launcher raises retryable status, assert retry count == policy before an exception reaches caller; (2) assert `isRetryable()` true for that subtype and false for every other, with no policy object in scope; grep stderr string tests empty | | :211 |
| JAVA-CONC-01/02 | MUST | no fixed-size pool of virtual threads; bound fan-out with `Semaphore` or the resource's capacity | grep `Thread.ofVirtual` factory args; reading check | :60-61 |
| JAVA-CONC-15 | MUST | Size pools by regime: blocking I/O one-virtual-thread-per-task, CPU on `availableProcessors()`; no blocking in no-arg `...Async` on common pool | two greps | :62 |
| JAVA-CONC-03 | MUST | `synchronized` vs `ReentrantLock` advice conditional on the module's floor (floor 17/21: migrate hot synchronized blocks that block on I/O; floor >= 24: default to synchronized) | reading | :103 |
| JAVA-CONC-04 | MUST | no `-Djdk.tracePinnedThreads` | grep | :104 |
| JAVA-CONC-05/06 | MUST | no preview API (`StructuredTaskScope`/`Joiner`) on a published module's main compile path; any sample naming a member carries a JDK number | `compilerArgs` entry on main sourceset = violation; test-task `jvmArgs` is not | :129-130 |
| JAVA-CONC-07/08/16/17 | MUST/SHOULD | `ScopedValue` no `orElse(null)`; audit `static final ThreadLocal`; `@GuardedBy` from `com.google.errorprone.annotations.concurrent` or `javax.annotation.concurrent` (NEVER `net.jcip.annotations`; note this uses a compile dependency; zero-dep: Error Prone annotations would be `compileOnly`); `ReentrantReadWriteLock` ceiling | greps | :149-174 |
| JAVA-SEC-06 | MUST | argv `ProcessBuilder` form; no `Runtime.exec(String)`, no `"sh","-c"` | grep `Runtime.getRuntime().exec(|new ProcessBuilder(`; find-sec-bugs `COMMAND_INJECTION` where wired | JQ/security-and-untrusted-input.md:83 |
| JAVA-SEC-11 | MUST | Cap allocations sized by outside input: read decompressed/streamed outside data (gzip, zip, HTTP body) through a byte ceiling (`readNBytes(limit+1)` then fail), never `readAllBytes()`/unbounded `transferTo`; check declared lengths before sizing a buffer. Hits SDK-SPAWN-01 "bound output" and provision | grep per the block; read each hit | :84 |
| JAVA-SEC-05 | MUST | path containment `base.resolve(seg).normalize().startsWith(base)` before opening any stream; covers archive-entry names (provision unpack) | grep; every extraction loop | :82 |
| JAVA-SEC-01/04 | MUST | no `readObject()` without `ObjectInputFilter`; no `Context.lookup()` of outside strings; Error Prone `BanSerializableRead`, `BanJNDI` at ERROR | grep | :48-49 |
| JAVA-SEC-03 | MUST | XML factories hardened in the same method that builds them | only if XML is parsed (not expected) | :81 |
| JAVA-SEC-07 | MUST | `SecureRandom` for token/key/nonce; no `Random`/`Math.random` | grep | :181 |
| JAVA-SEC-09 | MUST | no Security Manager guidance for JDK 24+ | grep | :182 |
| JAVA-SEC-02 | MUST | Jackson polymorphic typing floor | structurally satisfied (zero dependency) | :158 |
| JAVA-SEC-08/10 | SHOULD pinned / MUST where find-sec-bugs wired | find-sec-bugs 1.14.0 beside any SpotBugs gate; never resolve com.github.spotbugs plugin to exactly 6.4.1/6.4.2; set `spotbugs { toolVersion = "4.9.7" }` or newer; no `ignoreFailures=true` | grep | :85-86 |
| JAVA-ERR-01 | MUST | A caught `InterruptedException` (incl. via `catch (Exception)`/`Throwable`) re-interrupts or propagates; Error Prone `InterruptedExceptionSwallowed:ERROR` | grep + EP | JQ/errors-and-resources.md:69 |
| JAVA-ERR-02 | MUST | No `catch (Throwable|Error)` except one documented top-level boundary; tests never `try{fail();}catch(Throwable)` | `TryFailThrowable` default; grep | :71 |
| JAVA-ERR-03 | MUST | try-with-resources for every `Closeable` incl. `Files.walk/list/lines/find/newDirectoryStream` streams | EP `StreamResourceLeak`, `MustBeClosedChecker` | :117 |
| JAVA-ERR-04 | MUST | An exception built from a caught one passes it as the cause | `UnusedException:ERROR`; grep | :70 |
| JAVA-ERR-05 | MUST | Shut down every `ExecutorService` on every exit path; JDK 19+ `close()` blocks indefinitely | grep pools | :174 |
| JAVA-ERR-06 | MUST | no `finalize()`; `Cleaner` for native handles | `-Xlint:removal -Werror` | :159 |
| JAVA-ERR-07 | MUST (library/SDK/build plugin) | library code never calls `System.exit()` nor `printStackTrace()`; translate a child process's exit code into a typed exception | EP `CatchAndPrintStackTrace`, SpotBugs `DM_EXIT` | :118 |
| JAVA-ERR-08 | SHOULD | `serialVersionUID` on every `Serializable` | SpotBugs `SE_NO_SERIALVERSIONID` | :160 |

HTTP client rules: none in the lore beyond JAVA-API-15's first clause. A gap the architect must fill from SDK-PROV-01 (https only, sha256, `OCX_INSTALL_*` grammar) and JAVA-SEC-05/-11 (extraction containment, byte ceilings). Process/I/O: see 2.4. Exceptions: JAVA-ERR family + JAVA-API-14 + SDK-ERR-01.

## 3. Nullness and static analysis

Read: `JQ/nullness.md`, `JQ/lint-gate.md`, `R/java-quality.md:24-32` (lint-gate-first warning). Pinned gate of record: Error Prone + NullAway inside `javac`; Checkstyle is a style gate never a substitute; PMD out; SpotBugs conditional (JQ/lint-gate.md:27-31). Wiring rows are SHOULD for debt, **MUST for a greenfield module** (:35-38) -> everything here is MUST for this repo.

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| JAVA-LINT-01 | MUST (greenfield) pinned | Wire Error Prone and NullAway on every shipped Java module (Gradle: plugins `net.ltgt.errorprone`, `net.ltgt.nullaway`). Floors: `error_prone_core` 2.36.0, `net.ltgt.errorprone` 5.1.1, `net.ltgt.nullaway` 3.2.0, NullAway 0.12.11, JSpecify 1.0.0. Newest verified 2026-11-27: 2.53.0, 5.2.0, 3.3.0, 0.14.4, JSpecify 1.0.1. Error Prone 2.43.0+ needs a JDK 21+ javac; 2.46.0+ needs `-XDaddTypeAnnotationsToSymbol=true` on every JDK-21 compile. A NullAway bump past 0.13 adds findings: re-baseline in a change with no production edits | grep `net.ltgt.errorprone|net.ltgt.nullaway` | JQ/lint-gate.md:58 |
| JAVA-LINT-02 | MUST | Promote to `ERROR`: `DefaultLocale`, `StringCaseLocaleUsage`, `EqualsMissingNullable`, `FieldMissingNullable`, `VoidMissingNullable`, `CatchingUnchecked`, `UnusedException`, `ConstantPatternCompile`, `UnnecessaryDefaultInEnumSwitch`; plus four from sibling rules: `InterruptedExceptionSwallowed` (ERR-01), `BanSerializableRead`, `BanJNDI` (SEC-01/-04), `DefaultCharset` (PLAT-10). Example Kotlin snippet at :98-111 | grep `CheckSeverity.ERROR|-Xep:|error(` and confirm all 13 names; empty = checks off = finding | :59 |
| JAVA-LINT-03 | SHOULD | every `disable(...)`/`:OFF` carries a one-line reason | grep `disable(|:OFF` | :60 |
| JAVA-LINT-04 | MUST | Exactly ONE of `-XepOpt:NullAway:OnlyNullMarked=true` or `AnnotatedPackages`; prefer `OnlyNullMarked` | grep per module: exactly one hit | :61 |
| JAVA-LINT-05 | MUST | `jspecifyMode=true` only if toolchain meets JAVA-PLAT-03 | greps | :62 |
| JAVA-LINT-06 | MUST (import check) / SHOULD (coexistence note) | no `import javax.annotation.Nullable` in a `jspecifyMode` module | grep | :63 |
| JAVA-LINT-07 | SHOULD | `-Werror` declared in exactly ONE convention plugin, with an enumerated `-Xlint` key list: `this-escape,identity,restricted,removal,missing-explicit-ctor,dangling-doc-comments,output-file-clash,lossy-conversions`; NEVER `-Xlint:all` + `-Werror`; `deprecation` left out on purpose. From JDK 26, `-Xlint:all -Werror:<keys>` is acceptable (toolchain 25 has no such form). CI-08: javac warnings differ per JDK so lint on one leg only | grep `-Werror` (>1 declaring file = finding) and `-Xlint:all` | :122 |
| JAVA-LINT-08 | MUST (committed file) pinned | Checkstyle ruleset is a committed file; never `resources.text.fromArchiveEntry(...)`; never an upstream name with no local file; byte-identical to upstream = SHOULD finding (prune). Checkstyle 14.4.0 newest (targets Java 21 from 13.0.0; 10.x targets 11) | grep `fromArchiveEntry|configLocation` | :160 |
| JAVA-LINT-09 | SHOULD, pinned | NO PMD | grep `maven-pmd-plugin|pmd {` | :161 |
| JAVA-LINT-10 | SHOULD, pinned | SpotBugs only with `find-sec-bugs` AND the module parses/deserialises/executes untrusted input (the SDK decodes `ocx` JSON and spawns processes: plausibly yes), OR needs lock/wait/notify + null-dataflow families. find-sec-bugs 1.14.0 | grep `findsecbugs`; empty beside a SpotBugs gate = finding | :162 |
| JAVA-LINT-11 | SHOULD | Spotless (or chosen formatter) wired into `check`; detach (`isEnforceCheck=false`) only with a comment naming the CI job. Do NOT scaffold a commit-time hook for it (0/29 corpus). CONFLICT: repo template ships `.pre-commit-config.yaml` (template-owned, recon `discover_java_sdk_recon.md:104`); the lore's "do not scaffold" is about hooks the repo adds, not conventions' file | grep `isEnforceCheck` | :163 |
| JAVA-API-09 | MUST (new surface) | JSpecify on the published surface; `@NullMarked` once in `module-info.java`. `grep -c '@NullMarked' src/main/java/module-info.java` = 1 (0 = finding; >1 = copied to package scope) | | JQ/api-and-evolution.md:101 |
| JAVA-API-10 | MUST | no mixed flavours in a file (`javax.annotation`, `org.checkerframework`, `androidx.annotation`, JetBrains) beside `org.jspecify` | grep (:90-97) | :102 |
| JAVA-API-11 | MUST | JSpecify annotations are `TYPE_USE`: `String @Nullable []`, `<T extends @Nullable Object>` | grep `@Nullable +[[:alnum:]_]+(<[^>]*>)?\[\]` | :103 |
| JAVA-NULL-01 | MUST | every package a Kotlin module calls or a published type exposes sits inside `@NullMarked` scope | grep `@NullMarked` | JQ/nullness.md:53 |
| JAVA-NULL-02 | MUST | `@NullMarked` once in `module-info.java`; package scope does NOT cascade to subpackages | | :54 |
| JAVA-NULL-03 | SHOULD | no `@NonNull` in a marked scope except type-parameter bounds | grep `@NonNull` | :55 |
| JAVA-NULL-04 | MUST, pinned | JSpecify is the flavour; exactly one family in build files (jspecify vs jsr305 vs checker-qual vs jetbrains) | build-file grep :88 | :102 |
| JAVA-NULL-05 | MUST | Migrate whole package in one change; never layer new over a package still resolving the old coordinate | | :103 |
| JAVA-NULL-06 | SHOULD | Enable `jspecifyMode` in a change touching no production source; no `@SuppressWarnings("NullAway")` added in the same change | grep | :120 |
| GRADLE-PLUG-28 | MUST | (plugin) JSR-305 -> JSpecify move on exported types needs a major + migration note. Plugin types start JSpecify so no move | | GB/plugin-authoring.md:215 |
| GRADLE-DEP-03 | MUST | processors on `annotationProcessor`, annotations `compileOnly`; includes `errorprone` configuration via plugin | `projectHealth` | GB/dependencies.md:42 |
| JAVA-CORE-01 | MUST | no new `@SuppressWarnings` etc. (see top) | | R/java-quality.md:96 |
| JAVA-PLAT-10 | MUST | `DefaultCharset:ERROR` + SpotBugs `DM_DEFAULT_ENCODING`: the text says "Run both" (JQ/platform-and-versions.md:159-161). SpotBugs is otherwise conditional (LINT-10) so this forces SpotBugs on or a written deviation | | :165 |

Banned / never-add list collected from the lore: PMD (LINT-09); Checkstyle stock ruleset resolved from the jar (LINT-08); `-Xlint:all` with `-Werror` (LINT-07); `javax.annotation.*`/Checker/JetBrains/Spring `@Nullable` beside JSpecify (API-10, NULL-04); `net.jcip.annotations` (CONC-16); `sourceCompatibility`/`targetCompatibility` alone (PLAT-01); `Automatic-Module-Name` as a substitute (API-12); `johnrengelman` shadow (DIST-12/PLUG-21); `oss.sonatype.org`/`s01.oss`/`io.codearte.nexus-staging`/OSSRH shim (PUB-16); `mavenLocal()` in `repositories{}` (PUB-15); `enforcedPlatform` in a library (DEP-05); `strictly`/`!!` in a published library (DEP-06); `org.gradle.unsafe.isolated-projects` (CACHE-09); `buildSrc` called legacy (STRUCT-01); `useGpgCmd` on CI (PUB-07); `--no-daemon`, hand-rolled `actions/cache` over `~/.gradle`, a second update bot, OWASP dependency-check/Snyk "as standard" (CI-02/-12, ci.md:235-237); test retry / timezone pin / mutation testing as MUST/SHOULD (TEST-11, CONSIDER only); `junit-platform-runner` (TEST-02); `jvmToolchain` with no `jvmTarget` (KT-COMP-04); OIDC/trusted-publishing against Central (JR dead paths :341); Maven 4 `bom` packaging (MVN-PUB-02).

## 4. Tests

Read: `JQ/testing.md` (whole), `GB/plugin-authoring.md` TestKit rows, `GB/ci.md` CI-07/-08, `R/ocx-sdk.md` clause checks, `KQ/testing.md` rows.

| ID | Sev | Rule | Check | Cite |
|---|---|---|---|---|
| JAVA-TEST-01 | MUST, pinned | JUnit floor 5 with 6 the dated target; greenfield module with no Vintage takes **6** as floor (6.1.3 newest GA on 2026-11-27; 6.0.0 baseline Java 17 and Kotlin 2.1). Mandate: JUnit 6 (discussion :102-103) | grep `junit-bom|junit-jupiter|junit-platform` in `*.versions.toml`, `*.gradle.kts`; read the pinned MAJOR; empty in a module with tests = finding | JQ/testing.md:34 |
| JAVA-TEST-02 | MUST | grep `junit-platform-runner|JUnitPlatform` before a 6 bump; hit blocks | greps; empty = pass | :35 |
| JAVA-TEST-12 | MUST | Query the registry for the newest version of any plugin before emitting a version; `curl -s https://repo.maven.apache.org/maven2/<group path>/<artifact>/maven-metadata.xml | grep '<version>' | tail -3`; never copy a vendor documentation banner or Central's Solr index. Applies to Gradle plugins too via the Gradle plugin portal metadata (the row names Maven Central); see GRADLE-DEP-18 | | :36 |
| JAVA-TEST-03 | MUST | every key in `junit-platform.properties` prefixed `junit.jupiter.` or `junit.platform.` | `grep -n '^[a-z]'` over each file | :58 |
| JAVA-TEST-04 | MUST | `parallel.enabled=true` paired with `parallel.mode.default=concurrent` (or `mode.classes.default`/`@Execution(CONCURRENT)`) | grep | :59 |
| JAVA-TEST-05 | MUST | tests mutating global state (`System.setProperty|setOut|setErr`, `TimeZone.setDefault`, `Locale.setDefault`) under parallel execution carry `@ResourceLock`/`@Isolated`. **Binds env-sensitive spawn/session tests** | grep restricted to test sources | :60 |
| JAVA-TEST-06 | MUST | every `jvm-test-suite` suite other than `test` (integrationTest, functionalTest) attached to `check`: `tasks.named("check") { dependsOn(...) }`; `./gradlew check --dry-run` must list it | grep `JvmTestSuite -A 3` | :98 |
| JAVA-TEST-07 | SHOULD | set `maxParallelForks` explicitly with the ratio in a comment (multi-module build empty = finding); drop to 1 only for one named suite | grep | :99 |
| JAVA-TEST-08 | MUST | A coverage floor exists only where `jacocoTestCoverageVerification` with `violationRules` is wired into `check`/`build`. Applying plugin or `jacocoTestReport` is never a floor | grep `violationRules|jacocoTestCoverageVerification`; AND confirm `check { dependsOn(...) }`/`finalizedBy` | :120 |
| JAVA-TEST-09 | MUST | Read 5 lines around each verification block for enclosing conditional (`enabled =`, `disable()`, `-P` gate) | grep `-B 5 -A 5 violationRules|koverVerify|jacocoTestCoverageVerification` | :121 |
| JAVA-TEST-10 | MUST (authored library), pinned | Hard floor, **90 % line and branch**, no conditional gate, enforced in CI, number lives in build config never a CI flag; Linux-only OK where platform branches make full coverage unreachable elsewhere. For a Gradle PLUGIN the gate of record is the TestKit cross-version matrix (GRADLE-PLUG-12), not a percentage | JAVA-TEST-08 passes + TEST-09 finds no conditional + grep of `*.yml` for jacoco/kover/coverage prints no threshold number | :122 |
| JAVA-TEST-11 | CONSIDER | do not add test retry, timezone pin, mutation testing as MUST/SHOULD | informational | :159 |
| GRADLE-CI-08 | SHOULD | coverage report/floor and lint/format on exactly ONE named matrix leg (conflict with 90% floor "Linux-only" statement: same direction) | grep | GB/ci.md:153 |
| GRADLE-PLUG-12/10/11/15/29 | MUST/SHOULD | TestKit rules, see 1.4 | | |
| JAVA-CONC-09 | MUST | test double for process spawn = subclass of `java.lang.Process`, not mock library | | JQ/concurrency.md:206 |
| JAVA-CONC-14 | MUST | two named retry tests | | :211 |
| SDK-DEC-01 / SDK-SPAWN-01 / SDK-ERR-01 / SDK-VER-01 / SDK-SURF-01 / SDK-PROV-01 / SDK-RETRY-01 | MUST | conformance and integration tests named by the family contract (section 9) | | R/ocx-sdk.md:23-31 |

Test naming, assertion library: **no rule**. The Java lore sets no test naming convention, no assertion library (AssertJ/Hamcrest not mentioned; JUnit `Assertions` implicit) and no integration-test directory layout; the only rule is JAVA-TEST-06 (extra suites wired into `check`) and, for Kotlin, KT-TEST-04 (`kotlin.test` assertions on the JUnit Platform, SHOULD, pinned). `code-docs` governs test names as documentation (section 8). Flaky tests: JAVA-TEST-11 (retry only for infrastructure flakiness, CONSIDER), JAVA-TEST-05 (shared global state = flake source), CORE-02 (watch red). Coverage tool: JaCoCo for Java (Kover only for Kotlin modules, KT-TEST-01).

Wiring facts the planner needs: (1) JUnit 6 floor is Java 17 so the 17 leg is feasible; (2) Error Prone cannot run on a JDK 17 javac but tests may RUN on a 17 launcher (PLAT-02); (3) CI legs: 17/21/25 per CI-07 (pinned) -- the mandate also binds Temurin 26 and Corretto, which are extra legs beyond the pinned default, not a conflict; (4) coverage/lint on one leg only (CI-08).

## 5. Kotlin and Groovy

Read: `R/kotlin-quality.md` (whole), `KQ/{java-interop,compiler-and-toolchain,lint-gate,testing,api-and-abi}.md` rule rows. `kotlin-quality` loads on `**/*.kt`, `**/*.kts`, `**/detekt*.yml` (R/kotlin-quality.md:2-6). The mandate has NO Kotlin library or plugin source (Java only, discussion :47, :130-131); Kotlin appears as (a) `*.gradle.kts` build scripts and `build-logic` precompiled script plugins, (b) a Kotlin consumer build/test and (c) Kotlin-DSL TestKit fixtures.

Which rows bind a `*.gradle.kts` edit (stated in `R/kotlin-quality.md:36-39`): rows 1, 4, 5, 6 and 15 of the non-negotiables. Mapping to this repo:

| # | Row | Binds this repo? | Check | Cite |
|---|---|---|---|---|
| 1 | detekt `config.setFrom(...)` + four coroutine rules `active: true` + `.editorconfig` `ktlint_code_style` | Only if detekt/ktlint run. A Java-only repo with Kotlin-DSL scripts has Kotlin sources (`*.kts`, `build-logic/**/*.kt` if any). The lore does NOT say whether detekt/ktlint must lint build scripts; KT-LINT-04 (`.editorconfig` with `ktlint_code_style`, MUST pinned) is required "before wiring any ktlint gate". **Open: decide whether to wire detekt/ktlint over build-logic.** If not wired, KT-LINT rows are inert | grep `config.setFrom`, `ktlint_code_style` | R/kotlin-quality.md:80; KQ/lint-gate.md:61,:108 |
| 4 | `jvmTarget` set wherever `jvmToolchain(N)` is; equals `options.release`; floor 17 | Only if build-logic applies the Kotlin plugin with `jvmToolchain`. Using Java `java { toolchain {} }` (GRADLE-TOOL-01 spelling) in Kotlin DSL does not trigger. `kotlin-dsl` precompiled plugins DO compile Kotlin; their `jvmTarget` is a `kotlin-dsl` concern: read the first grep of KT-COMP-04 and the "Kotlin compile task and no `jvmTarget` anywhere is the finding" text | grep `jvmToolchain|jvmTarget` | KQ/compiler-and-toolchain.md:90 |
| 5 | no `-Xjvm-default` string; `jvmDefault` explicit for a lib publishing Kotlin interfaces | only a Kotlin library; N/A | | :47-48 |
| 6 | KSP over kapt | N/A unless Kotlin processors | | :144-145 |
| 15 | explicit `StandardCharsets` + explicit `Locale` at charset-less/case/format calls | binds any `.kts`/`.kt` in `build-logic` (JAVA-PLAT-10, JAVA-LINT-02) | grep | R/kotlin-quality.md:94 |

Also loaded with `*.kts` (not marked build-script rows, but "scoped to the source shape they govern"): KT-COMP-14 (MUST) "Pin the Kotlin Gradle plugin at **2.4.20** or newer on every build" (KQ/compiler-and-toolchain.md:94; cross-cited by GRADLE-STRUCT-12 rationale GB/structure-and-conventions.md:166). Applies to any build whose build-logic applies `org.jetbrains.kotlin.*`/`kotlin-dsl` (a version-less `kotlin-dsl` plugin brings Gradle's embedded Kotlin: check whether Gradle 9.9.2 embeds >= 2.4.20 -- not in lore). Check: grep for KGP version, empty = look in convention plugin dependency.

Kotlin consumer test/fixture rules (a Kotlin file that CALLS the Java SDK):
- KT-INTEROP-01 (MUST): a public Kotlin declaration whose value comes from a Java call declares its Kotlin type explicitly from the Java annotation; unannotated Java yields a nullable Kotlin type. With `@NullMarked` on the SDK, Kotlin sees non-null types. (KQ/java-interop.md:60)
- KT-INTEROP-02 (MUST): never lower a nullability flag to `warn`/`ignore`; JSpecify strict by default from Kotlin 2.1.0; leave `-Xjspecify-annotations` unset. (:61)
- KT-INTEROP-03 (SHOULD): other flavours named in `-Xnullability-annotations` at strict. (:62)
- JAVA-NULL-01/02 (MUST): every package Kotlin calls is `@NullMarked`, else Kotlin sees platform types and NPEs surface later. (JQ/nullness.md:53-54)
- JAVA-API-06 / pinned constraint (JQ/api-and-evolution.md:38-45): published surface is "Java-first and Kotlin-friendly": no `Optional` in parameter position, **no generic varargs parameter** (no rule; read in the diff, "a Kotlin caller cannot pass one without a spread and a cast"), no `data`-shaped public value type (KT-API-05 for Kotlin authors), JSpecify-annotated.
- GRADLE-PLUG-28: JSR-305 -> JSpecify flip is breaking for Kotlin consumers of a plugin API (warn -> error).
- KT-TEST-04 (SHOULD, pinned): a Kotlin module's test stack defaults to JUnit Platform + `kotlin.test` assertions; one framework per module. (KQ/testing.md:68). KT-TEST-05: `runTest` not `runBlocking` for suspend (N/A, no coroutines in a blocking Java SDK). KT-TEST-01: Kover not JaCoCo for Kotlin main sources; a test-only Kotlin consumer module is not "main sources".
- Overloads/functional interfaces: the lore has no rule about "no overloads that differ only in functional-interface type" (discussion :132-133 states this decision; the lore row nearest is KT-INTEROP-07 and the generic-varargs line). **Gap.** No rule on `@FunctionalInterface`, SAM conversion, `Action<T>` or `Closure` (Groovy). **No Groovy rule exists in the whole lore** (grep for Groovy: only "a Groovy build is not a finding", GB/structure-and-conventions.md:36-38, GRADLE-TOOL-07 `apply plugin:` carve-out, GRADLE-PLUG-11 Groovy-DSL floor 7.0, GRADLE-PLUG-14 `src/**/*.groovy` greps).
- Java APIs consumed from Groovy: no lore row. Groovy fixtures in TestKit are Gradle-DSL fixtures, not code.

## 6. Publishing (jvm-release runbook, Gradle spellings)

Read: `JR` (whole, 440 lines), `GB/publishing.md`, `GB/plugin-authoring.md` Portal rows, `MP/publishing.md` MVN-PUB rows (`.claude/skills/maven-build-reference/publishing.md`; only the rows jvm-release says also bind a Gradle build), `jvm-dependency-triage/SKILL.md` (headings, Gradle commands). Binding text first: "**Central is immutable**; there is no fix-the-release path; every gate runs before the artifact leaves the machine" (JR:12-27). Step order is the product (JR:67).

### 6.1 Ordered runbook (Gradle)

| Step | Gate | Requirement | Runnable check | Cite |
|---|---|---|---|---|
| 0 | pinned defaults | Gradle publishing plugin `com.gradleup.nmcp` OR `com.vanniktech.maven.publish` (pinned; raw `maven-publish` is the override); japicmp upstream of every publish task (pinned) | read plugin ids | JR:53-58; GRADLE-PUB-14 GB/publishing.md:174 |
| 1 | Namespace verified | `sh.ocx` is a reverse-domain namespace: DNS TXT record carrying the Portal's Verification Key on `ocx.sh`, or... (`io.github.<user>` is not the case). Record in the runbook which method and where the Portal token lives. A first upload 401/403 naming namespace ownership = gate skipped; never retry. **Owner act** (discussion :169-171). **Not verifiable by a dry-run** | reading check, "no command" | JR:70-81; GRADLE-PUB-01 GB/publishing.md:47 |
| 2 | Tag vs declared version | in a step BEFORE any build/sign/publish: `TAG_VERSION="${GITHUB_REF_NAME#v}"; DECLARED=$(grep -E '^version=' gradle.properties | cut -d= -f2); [ "$TAG_VERSION" = "$DECLARED" ] || exit 1`. KEEP a literal `version=` in `gradle.properties`; do NOT introduce axion-release/nebula-release/reckon/gradle-git-version | `grep GITHUB_REF_NAME|github.ref_name` in `.github/workflows/**` empty = finding; read job top to bottom; a step after the build is the same finding | JR:83-105; GRADLE-PUB-02 GB/publishing.md:48 |
| 3 | Compatibility gate | japicmp bound to `check`; `oldVersion` = last Central-published coordinate; allowlist JSON with member, change type, reason; dependency `tasks.withType<PublishToMavenRepository>().configureEach { dependsOn(tasks.named("japicmp")) }`. No Kotlin ABI gate (no Kotlin library) | `./gradlew :module:publish --dry-run` lists gate before upload; grep `ignoreMissingClasses|skip>true` with no allowlist file | JR:107-145 |
| 4 | Per-file set | every published artifact (incl. plugin impl jar, plugin marker artifact `sh.ocx.gradle.plugin`, any BOM): main jar; `-sources.jar`; `-javadoc.jar` (placeholder README jar is Central's documented fallback); complete POM with `name, description, url, licenses, developers, scm{connection,developerConnection,url}`; `.asc`, `.md5`, `.sha1` per deployed file (`.sha256/.sha512` optional). READ THE GENERATED POM `build/publications/*/pom-default.xml` via `./gradlew generatePomFileForMavenJavaPublication` (substitute publication name), never the build file; GMM `.module` is additive, Maven/Bazel/Coursier never read it | the two shell loops at JR:183-207 (any output = finding); `xmllint` loop at GB/publishing.md:96; `withSourcesJar|withJavadocJar` grep | JR:147-207; GRADLE-PUB-04/-05/-06/-09/-10/-11 |
| 5 | Sign every publication | `signing { sign(publishing.publications) }` or vanniktech `signAllPublications()`; key in memory via `useInMemoryPgpKeys` or env `ORG_GRADLE_PROJECT_signingInMemoryKey`, `...KeyId`, `...KeyPassword`; never `useGpgCmd` (SHOULD). Sigstore bundle only BESIDE the `.asc` (SHOULD, ahead of ecosystem, say so in PR) | grep `useGpgCmd`; `.sigstore.json` w/o `.asc` = finding | JR:209-236; GRADLE-PUB-06/-07/-17 |
| 6 | Exit semantics | nmcp `publishingType = "AUTOMATIC"`; vanniktech `publishToMavenCentral(automaticRelease = true, validateDeployment = DeploymentValidation.PUBLISHED)` or `mavenCentralDeploymentValidation=PUBLISHED` in `gradle.properties` (required from 0.36.0). State machine PENDING->VALIDATING->VALIDATED->PUBLISHING->PUBLISHED|FAILED; a job that deliberately stops at `VALIDATED` must say "validated, not published" in its summary. Credentials via `providers.gradleProperty/environmentVariable`, never string literals (PUB-08; second run must print `Reusing configuration cache.`) | greps at JR:257 and JR:270 | JR:238-274; GRADLE-PUB-14, -08 |
| 7 | Consumability probe | small `maven-consumability` module: standalone `pom.xml` (no `<parent>` to the Gradle reactor) + one smoke test resolving runtime classpath, run after `publishToMavenLocal` or against the staged repo; `mavenLocal()` never in committed `repositories{}`; the probe reading `~/.m2` is the carve-out | `find . -maxdepth 3 -iname pom.xml | xargs -r dirname`; grep `mavenLocal()` | JR:276-303; GRADLE-PUB-13 (SHOULD) /-15 (MUST) |
| 8 | Upload, read terminal state, stop | done only at `PUBLISHED`; failed at `FAILED`; treat version as spent from `VALIDATED`; check Portal Usage Center for monthly limits (rate limiting began 2026-10-01) and Publisher Pro for commercial-nature artifacts (discussion :246-248 open question) | Portal UI | JR:305-328 |

Dead paths to grep before release (JR:330-350): `oss.sonatype.org`, `s01.oss.sonatype`, `nexus-staging`, `codearte` -- empty output is the pass (GRADLE-PUB-16 MUST). OIDC against the Portal does not exist; Portal token in CI secrets is the only documented path (JR:341; GB/publishing.md:239-245).

JR restated MUST rows (JR:390-407): 16 findings. The Maven-only rows (MVN-PUB-01/-02/-11, MVN-BUILD-10) do not bind a Gradle-only repository; MVN-BUILD-10 (explicit `project.build.outputTimestamp`) is replaced on Gradle by GRADLE-CACHE-17's "do nothing, defaults are reproducible on 9.x" and by JAVA-PLAT-15 (`.properties` date line).

Required bundle for the DRY RUN (discussion :272-274): "produces the jars, sources, javadoc, POM metadata, Gradle Module Metadata and the plugin marker in a local repository, validates them against the Central Portal's requirements, and uploads nothing."

### 6.2 What a dry-run can verify without credentials

Derivable from the checks above (the lore does not state a "dry-run" list, so this is a mapping, not a quote):
- Verifiable locally: steps 2 (tag vs version script run with a fake `GITHUB_REF_NAME`; but a `workflow_dispatch` with a `version` input has no tag: the rule's grep for `GITHUB_REF_NAME` passes only if the step builds `v<version>` itself), 3 (japicmp wired; `publish --dry-run` lists it first; with no release yet it must "print a loud skip line" per discussion :260), 4 (every file in the set, via `publishToMavenLocal` plus the two shell loops), 5 only partially (signing needs a key: an in-memory test key can sign into the local repo and prove `.asc`/`.md5`/`.sha1` presence; GRADLE-PUB-06 check is the staged listing), 6 only as a read of the config (`DeploymentValidation.PUBLISHED`, no literal credentials, second-run `Reusing configuration cache.`), 7 (probe module against the local repo).
- NOT verifiable without credentials/owner act: step 1 (namespace), step 8 (Portal state, limits, Pro tier), actual `PUBLISHED`, `GRADLE_PUBLISH_KEY/SECRET`, Plugin Portal acceptance (only `./gradlew publishPlugins --validate-only`, exit 0 = pass, needs no credential per GRADLE-PLUG-18 text "no credential exposure").
- Plugin Portal (GRADLE-PLUG-17/-18/-19): not in `jvm-release` ("Not for Gradle Plugin Portal publishing"), covered only by GRADLE-PLUG: `publishPlugins --validate-only` on EVERY PR; bare `publishPlugins` only in a tag/release-gated job reading `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET` from env. The mandate's "no publish to the Plugin Portal" (discussion :23-24) means the validate-only PR step may still exist; the bare step must exist as dead-armed workflow or be omitted (a decision, not forced).
- Central-specific tooling choice: pinned nmcp or vanniktech (GRADLE-PUB-14). Raw `maven-publish` is an override that "needs a bespoke Publisher API polling step before it can claim this row" (GB/publishing.md:174).

## 7. Documentation (site, pages, tested examples)

Read: `R/docs-quality.md` (whole), `DQ/{examples,checks}.md` (whole), row extraction of `page-types`, `plain-english`, `navigation`, `observability`, `machine-readers`; `DI/SKILL.md`, `DI/references/{tested-examples-by-language,wiring-by-generator,rollout}.md`; `DP/SKILL.md`, `DP/references/{tiers-and-types,discovery-artifact}.md`; `docs-review/SKILL.md`. `DQ/` = `.claude/skills/docs-quality-reference/`, `DI/` = `.claude/skills/docs-instrument/`, `DP/` = `.claude/skills/docs-plan/`. `R/docs-quality.md` and `DQ/*.md` carry 43 MUST rows; the index lists 18. Not read in full: `plain-english`, `navigation`, `observability`, `machine-readers`, `reader-signals`, `friction-log`, `ia-plan`, `user-needs` (only MUST rows extracted for the first five). Binding scope: markup files only, never `.agents`, `.claude`, `.serena`, build output (R/docs-quality.md:7-12; DOC-TYPE-31, DOC-PLAIN-23 at DQ/page-types.md:115, DQ/plain-english.md:113).

### 7.1 The 18 non-negotiables (R/docs-quality.md:85-104)

| # | Rule | IDs | Check |
|---|---|---|---|
| 1 | Declare type and tier in comment lines in the first 12 lines | DOC-TYPE-01, DOC-DISC-13 (MUST pinned) | `python3 checks/doc_declaration.py --root .` (`--seed` proposes a retrofit) |
| 2 | Never YAML front matter; never above front matter; `{/* */}` in MDX | DOC-TYPE-28/29/30 | same script; Docusaurus `markdown.format` grep |
| 3 | Type from declaration, never path | DOC-TYPE-02 | `doc_declaration.py --self-test` |
| 4 | Published docs only | DOC-TYPE-31, DOC-PLAIN-23 | file list = `git ls-files` under generator-config dir + root `README.md`, `CHANGELOG.md`; assert it excludes `.agents .claude .serena .worktrees node_modules dist target` and build output (DI/SKILL.md:56-67; DI/references/rollout.md:15-32) |
| 5 | No page carries another type's content; no branch on a tutorial | DOC-TYPE-03, DOC-DISC-17 | `page_type.py` |
| 6 | How-to states goal before first `##`; reference prose is description only | DOC-TYPE-22, DOC-TYPE-04 | `page_type.py` |
| 7 | No placeholder text; no adoption claim without a source link | DOC-TYPE-14, DOC-TYPE-15 | `landing_check.py` |
| 8 | No prose sentence over 25 words | DOC-PLAIN-02 | `prose.py` |
| 9 | Real headings, one H1, no skipped levels | DOC-PLAIN-13 | `markdownlint-cli2 --config checks/markdownlint.jsonc` (MD001, MD025, MD036) |
| 10 | No chatbot artifact or AI badge | DOC-PLAIN-08 | `prose.py` |
| 11 | No claim about who or what wrote a page | DOC-PLAIN-09 | grep block |
| 12 | AI-assistance disclosure in the PR body (`AI assistance: yes|no|partial`); never name a tool as author | DOC-PLAIN-22 (MUST pinned) | grep co-author trailers. **Interaction**: CLAUDE.md `Co-Authored-By` trailers (system-level attribution lines) vs. "grep ... fails on any co-author trailer naming a model" (DI/references/rollout.md:120-122). See C-17 |
| 13 | Stripped-prose counting | DOC-PLAIN-04 | `prose.py --self-test` |
| 14 | Every runnable example has a test in the required gate, bound by declared key | DOC-EX-01, DOC-EX-02 | `doc_examples.py --root . --changed-only`; `--bindings`; `--tests DIR` |
| 15 | Fence tier suffix one hyphen token; no-run paired marker with reason | DOC-EX-20, DOC-EX-06 | `doc_examples.py` (marker syntax `<!-- doc-norun: reason -->` ... `<!-- /doc-norun -->`, `DQ/checks/doc_examples.py:39-40`) |
| 16 | Recording = real run; recorder out of gate; cast committed only if nothing regenerates it | DOC-EX-11/12/13 | read; `git ls-files <recordings dir>` |
| 17 | Player no autoplay, controls on, tooltip Escape-dismissible, sandbox never the only view | DOC-EX-15/16/34/27 | greps (DQ/examples.md:73-98) |
| 18 | Explicit `{#kebab-id}` on cross-linked headings; fail build on a dead internal link in built output | DOC-NAV-07, DOC-OBS-01 | `links_raw.py --root docs docs`; generator strict build or `lychee --root-dir "$PWD/<build>" --include-fragments --config checks/lychee.toml <build>` |

Further MUST rows (conditional): DOC-TYPE-18 (reference page needs a `# doc:` test that derives the set from the code's own enumeration: **binds a Javadoc-adjacent reference page for the exit-code/enum tables**, DQ/page-types.md:134), DOC-TYPE-20 (generated-reference directive needs framing prose), DOC-TYPE-11 (landing: command or link menu before word 150), DOC-TYPE-32 (README: description before non-metadata content), DOC-TYPE-40 (never gate on `## [Unreleased]`), DOC-NAV-01 (nav family only with a generator config), DOC-NAV-02 (sidebar max 3 levels), DOC-NAV-11 (no synonym keys), DOC-OBS-02 (raw link pass needs source root + exclusions or no raw pass), DOC-AGENT-08 (static-file mechanisms only; Markdown twin via `curl -s -o /dev/null -w '%{http_code}' <page-url>.md` = 200). Cites in 7.1 rows: `DQ/page-types.md:110-205`, `DQ/plain-english.md:48-113`, `DQ/navigation.md:30-85`, `DQ/observability.md:50-51`, `DQ/machine-readers.md:25`.

Severity: MUST blocks, SHOULD warns, CONSIDER suggests (R/docs-quality.md:140-145). Pinned rows (thirteen, R/docs-quality.md:156-163): enums, scope list, punctuation ban, AI disclosure, DOC-EX-12/13, DOC-NAV-03/06/10, DOC-OBS-04/05/10. Override once, in one place.

### 7.2 Declaration (pinned enums)

Two comment lines, first 12 lines, never front matter: `<!-- doc_type: how-to -->`, `<!-- doc_tier: everyday -->`. `doc_type` in `tutorial how-to reference explanation troubleshooting runbook landing readme changelog`; `doc_tier` in `first-steps everyday integration`, required only on `tutorial`, `how-to`, `landing`. Optional `doc_surface` in `pitch home offer` (R/docs-quality.md:21-48). Carrier by generator (DI/references/wiring-by-generator.md:33-51): MkDocs Material/VitePress/mdBook `<!-- -->`; Docusaurus and Starlight-MDX `{/* */}`; Sphinx MyST `% ...`, rST `.. ...`. The `.java` Javadoc is not a doc page: no declaration.

### 7.3 Gate commands, order and rollout (R/docs-quality.md:106-139)

```
python3 checks/doc_declaration.py --root .
python3 checks/prose.py           --root .
python3 checks/page_type.py       --root .
python3 checks/landing_check.py   --root .
python3 checks/doc_examples.py    --root . --changed-only
python3 checks/nav_depth.py       --root .
python3 checks/links_raw.py       --root docs docs
npx markdownlint-cli2 --config checks/markdownlint.jsonc 'docs/**/*.md'
```

Order matters (declaration first). Python 3.11+, stdlib only; exit 0/1/2. All eight scripts must exit 0 under `--self-test` (DQ/checks.md "Run every self-test"). Tier 0 (these + grep) mandatory; tier 1 Vale optional, never a rule's only check (R/docs-quality.md:132-135). `checks/` here lives at `.claude/skills/docs-quality-reference/checks/` (and a duplicate `.agents/skills/...`, per the codebase map) -- **neither is on a root-relative `checks/` path**: the runner needs a variable or copy (not decided in lore; gap).

**Rollout rule**: two severities always. Diff scope at error (`git diff --name-only` intersected with the file list); whole tree at warning until the backfill lands; a check may start at error whole-tree only at zero standing violations; record each whole-tree warning count as the ratchet baseline in one file beside the runner, one line per check ID; gate fails on a rise; lower, never raise; at zero promote to error (DI/references/rollout.md:54-87). Structural/drift checks red from start; readability/tell density as warnings (:85-87). A new repo with zero pages has zero violations, so every check can launch at error whole-tree (a consequence, not stated in lore). Blocking split: general docs drift does not block (merge + tracked issue, DOC-OBS-04); `doc_type: runbook` drift blocks (DOC-OBS-05) (rollout.md:89-105). Runner targets: `docs:check` (error on diff), `docs:audit` (warning whole-tree) (DI/SKILL.md:122). Use the repo's existing task runner, add no second one (DI/SKILL.md:101-103). The wiring commands "Run these before you call it done" are at DI/SKILL.md:268-289; stop condition 5 items at :22-31 (self-tests exit 0; each wired check seen red once on a planted violation reverted; every path named resolves; signal manifest names every signal incl. deferred; whole-tree warning counts recorded).

PR template keys checked by CI: `Added:`, `Removed:` (non-empty, literal `none` passes, DOC-OBS-09), `AI assistance: yes|no|partial` (DI/references/rollout.md:107-122). The run commits straight to `main` with no PR (mandate :58), so DOC-OBS-09 and DOC-PLAIN-22 have no PR body to read: **gap** (C-17).

### 7.4 Tested-example harness: Java / Kotlin / Groovy (the lore has none)

`DI/references/tested-examples-by-language.md:33-44` table has rows for shell, Python, Rust, TypeScript, Go and "Anything else -> generic harness". **No Java, Kotlin or Groovy row exists, and no JVM doctest tool is named** (verified by grep for `java|kotlin|groovy` across `docs-*` skills: only unrelated JavaScript hits). Applicable rows from the decision order (:12-29):
1. Language doctest runner? None named for the JVM -> skip.
2. Example needs a real external system (here: an `ocx` binary, a registry, a Gradle build)? Yes -> "subprocess harness".
3. Then the generic harness: one file, globs the example tree, runs each file as a subprocess, asserts the exit code, floor about 55 lines (`DOC-EX-04`, SHOULD). Shipped as the harness mode of `checks/doc_examples.py`: `python3 checks/doc_examples.py --harness DIR`. `RUNNERS` table dispatches by suffix: `.sh .bash -> bash`, `.py -> python3`, `.ts .mts .js .mjs -> node` (DQ/checks/doc_examples.py:41-49). **`.java`, `.kt`, `.kts`, `.groovy`, `.gradle`, `.gradle.kts` are not in the table**; "Add a language by adding one row" (`:41`). A `.java` row would be `["java"]` (single-file source launch, JDK 11+, bypasses a Gradle build) -- not stated in lore, a design option.
4. Bind each page to its test by header key `# doc: <slug>` (slug unique, cited by exactly one page; `# cast: true` opt-in). The regex accepts `#`, `//`, `<!--`, `/*` comment openers (`BINDING_RE`, doc_examples.py:54), so a `// doc: slug` first line of a `.java`/`.kt` file binds. `# expect_exit: N` regex accepts `#` or `//` (doc_examples.py:217). Slugs and fences gate: set-diff of runnable-tagged fences against binding keys, both directions must be empty (DOC-EX-01/02).
5. Fence tags: from the project's declared tier list (DOC-EX-05, SHOULD; markdownlint MD040 `allowed_languages`), written `java-run`, `kotlin-run`, `groovy-no-run`, never with a space (DOC-EX-20 MUST). `RUNNABLE_TIERS = ("run","runnable","tested")`, `TIER_WORDS` adds `norun no-run ignore skip` (doc_examples.py:37-38). The tier list itself is the adopter's choice (not defined in lore).
6. A no-run snippet is wrapped in `<!-- doc-norun: <reason> -->` ... `<!-- /doc-norun -->` (DOC-EX-06 MUST).
7. Harness-substituted values (temp dirs, ports) must be named, never "identical" (DOC-EX-08, SHOULD); grep `exactly|identical|verbatim|byte-for-byte` over harness docs.
8. A failing test must name the page (binding key + human title) (DOC-EX-07, SHOULD).
9. The example tests belong in "the same required gate as the unit tests" (DOC-EX-01) -> wire into `check`; Java example sources must compile against the real SDK jar (an "extra test suite" under GRADLE/JAVA-TEST-06, attached to `check`).
10. Never let a rewrite-in-place tool be the only check (DOC-EX-23, CONSIDER). Never add a JS doctest dead tool.
Gap/decision: how Javadoc `{@snippet}` or Kotlin/Groovy build snippets are tested is not covered. Gradle DSL snippets (the plugin docs) are executable only through TestKit fixtures, which the harness cannot run by suffix: a TestKit-backed `.kts` row would be a custom runner (not specified).
Dead tools list: DQ/examples.md:134-138 (JS only).

### 7.5 Recording layer (optional; keeps out of gate)

DOC-EX-11 MUST (disable recorder, rerun required gate, result must not change). DOC-EX-12 MUST pinned (real command only; delete a mockup mode). DOC-EX-13 MUST pinned (commit a cast only if no build regenerates it). DOC-EX-14 SHOULD (state cast version, pin player, verify parser: `head -c 40 <cast>`). DOC-EX-15/16 MUST (no autoplay when source set; controls on), DOC-EX-17 SHOULD (`prefers-reduced-motion`), DOC-EX-18 SHOULD (no VHS `.tape` beside a page-bound script tree). The public worked example is `ocx` itself: 66 acceptance-tested scripts bound by `# doc:` key, 35 opt in to a cast with `# cast: true`, cast pipeline only in the site build (DQ/examples.md:208-212; DI/references/tested-examples-by-language.md:133-137). A zero-page repo may omit the whole layer (nothing mandates casts).

### 7.6 Generator wiring (DI/references/wiring-by-generator.md)

The lore does not choose a generator. **Detection table** (:24-31): MkDocs Material `mkdocs.yml` -> `site/`; VitePress `.vitepress/config.*` (also `docs/.vitepress/`, `website/.vitepress/`) -> `.vitepress/dist/`; mdBook `book.toml` -> `book/`; Docusaurus `docusaurus.config.*` -> `build/`; Starlight `astro.config.*` -> `dist/`; Sphinx `docs/conf.py` -> `_build/html/` (verify once). Confidence: MkDocs/VitePress/mdBook measured on real builds; Docusaurus/Starlight vendor docs only; "verify once" rows never run (:6-10). The conventions template (recon `discover_java_sdk_recon.md`, `deploy-site` workflow is template-owned) decides the generator in practice; the architect must read what the template renders (not repeated here).
Per generator (strict link build): MkDocs `mkdocs build --strict`; VitePress `vitepress build` (keep `ignoreDeadLinks` false); mdBook `mdbook-linkcheck2` (verify once); Docusaurus `onBrokenLinks: 'throw'` (default) with `onBrokenAnchors` raised from warn; all fall back to lychee with absolute `--root-dir` (:58-72). Fence tokens: one hyphen-joined token; MkDocs breaks on spaces (:74-89). Nav shape parse traps (:91-105): MkDocs `!ENV` tags; VitePress sidebar is JS (parse as text); mdBook `SUMMARY.md`. Search: never add synonym keys (DOC-NAV-11); keep title boost >= body (:107-117). Zero-result beacon wiring per generator (:119-138; DOC-NAV-10, pinned): one named event, listener + `fetch(`/`sendBeacon(` in the same file, event name survives into the build. Copy button: MkDocs needs `content.code.copy` and `content.code.annotate` (DOC-EX-24 SHOULD); VitePress/mdBook ship one, add none (DOC-EX-25). Rust-only rows (mdBook playground, `html_playground_url`, DOC-EX-29/30) are inert for Java. Sphinx: no measured fixture (:154-160).
Lighthouse ratchet only where a site is built (DI/SKILL.md:241-251; rollout.md:124-145): shipped floors a11y 0.97, best-practices 0.93, SEO 0.97 (error), performance 0.85 (warn), "replace with your own site's measured medians"; prove red once and record a comment beside the config.
Reader signals (DI/SKILL.md:208-238; DOC-OBS-*): docs issue template with a `docs` label (DOC-OBS-11), dated hand-measured time-to-first-result (DOC-OBS-07), trigger matrix source globs -> docs (DOC-OBS-03), zero-result beacon and sink (DOC-NAV-10), `docs/.meta/observability.md` manifest naming every signal with status, trigger and bias disclosure (DOC-OBS-10, pinned), defer analytics/feedback with preconditions named (DOC-OBS-12/16/17). Review trigger = count or release boundary, never a bare cadence word (DOC-NAV-15). No freshness interval, no date gate (DOC-OBS-13). `reader-signals.md` not read; schema there.

### 7.7 docs-plan outputs expected before pages are written (DP/SKILL.md:22-173)

Stop condition: artifact file exists; every top-level subcommand or exported entry point is a task or an out-of-scope row; every task has user need, tier, ranking signal, mapped page or literal `missing`, action; every existing page carries a `doc_type`; delete list only for pages failing both signals. Do not write pages, do not apply the delete list unattended (:22-35). Evidence rule: nothing from existing docs page titles, no unmeasured numbers (:37-43). Steps and outputs: (1) one product shape from `cli|library|hosted-service|framework`, recorded in the header; for this repo **library, sub-shape "Wrapper over a CLI" (needs the `ocx` binary): the quickstart "cannot reach a zero-setup result"; state the precondition sentence above the fence** (tiers-and-types.md:43-62); (2) candidate longlist with `source`; (3) shortlist + out-of-scope list; (4) friction logs per task (Context / Pros and cons / Detailed stream of consciousness, verbatim output of a real run, a named first-time persona, no fix section; DOC-DISC-04/05/06), delegated to a subagent with no repo access where possible; (5) ranking by one of four signals (`issue-pr-frequency`, `invocation-telemetry`, `zero-result-logs`, `friction-log-severity`; zero-traffic repo lands on `friction-log-severity`, say so); (6) user need per task "As a X, I need to Y, so that Z", rejecting needs naming a page, command or flag (DOC-DISC-02/03); (7) typed inventory with prose word count (use `strip_prose.py`); (8) coverage table; (9) tier per task, first-steps `depends_on: []`; (10) delete list with both signals; (11) IA plan: first-steps entry point in a different top-level nav group from the everyday hub; (12) seeded declaration lines as a diff/patch; (13) one artifact, default `docs/discovery/use-cases.yaml` (pinned; `.agents/discovery/` if it must stay off the published surface; page-declaration check excludes `.agents`), friction logs beside it in `docs/discovery/friction-logs/` (discovery-artifact.md:11-24). Rules DOC-DISC-01..12 (discovery-artifact.md:130-146); DOC-DISC-12: re-run discovery on every feature merge and the coverage audit on every tagged release (rerun trigger, lists as SHOULD). First-steps thresholds counted by fenced code blocks for libraries: above 4 blocks is the flag; 0 of 9 library quickstarts use numbered lists (tiers-and-types.md:85-91).
Exit condition of a first-steps page: one concrete observable value (printed value, returned object, asserted value) -- not a status message or silence (tiers-and-types.md:64-70). DOC-DISC-08: every exported entry point is a candidate task (for this SDK: the session/provision/exec API surface and each Gradle plugin extension/task).

`docs-review` (`docs-review/SKILL.md:16-60`): on-demand grader; report only, never fix; each finding as `path:line: DOC-XXX-nn: message`, unscripted ones marked `unverified: reading heuristic`; `.rst`/MyST/`.adoc` get only `doc_declaration.py`.

## 8. Code comments and Javadoc (code-docs)

Read: `R/code-docs.md` (whole, 237 lines); `CD/{surfaces,length}.md` rows and `guards/linkage/routing` MUST rows; `CD/checks/comment_census.py` header and constants; `code-docs-cleanup/SKILL.md` NOT read. `CD/` = `.claude/skills/code-docs-reference/`. Loaded for `**/*.java`, `**/*.kt`, `**/*.kts`, `**/*.gradle`, `**/*.groovy`, `**/*.sh` etc. (R/code-docs.md:2-58). Java Javadoc rule owner: `java-quality` defers comments, Javadoc, decision-record pointers and test names to `code-docs` (R/java-quality.md:155).

### 8.1 Gate (R/code-docs.md:69-90; copy of commands)

```
python3 checks/comment_census.py --root . --check .code-docs-length.json           # LEN-03
python3 checks/linkage_check.py ids --root . --check .code-docs-linkage.json       # LNK-01
python3 checks/linkage_check.py pointers --root . --check .code-docs-linkage.json  # LNK-02
python3 checks/linkage_check.py records --root . --base origin/main                # LNK-06
CLI=mytool; python3 checks/interface_leak.py --help-walk "$CLI"                    # SRF-03, every --help
SCHEMAS=schemas; python3 checks/interface_leak.py "$SCHEMAS"                       # SRF-03, emitted schemas
```

Adopting: run `linkage_check.py ids --root . --discover` and give every ID prefix a verdict (LNK-14); write each baseline once with `--update FILE --allow-regression`, commit both files, then run `--check` in CI; later `--update` only lowers keys; a raised key needs `--allow-regression` and a reviewer. Config files: `.code-docs.json` (caps, library packages, `interface_files`), `.code-docs-linkage-config.json` (repo-minted ID families, record globs), baselines `.code-docs-length.json`, `.code-docs-linkage.json` (R/code-docs.md:75-90). The census reads **tracked files only**, so `git add` a new file before a local `--check` (CD/length.md:70-74). The checks skip installed agent rules and skills (`.claude/rules/`, `.opencode/skills/`).

### 8.2 The 15 non-negotiables (R/code-docs.md:96-114; every row blocks a merge)

| # | Rule | ID |
|---|---|---|
| 1 | Guard = constraint + concrete consequence; no edit removes either half; one sentence per breaking edit; no marker prefix (`GUARD:`, `IMPORTANT`); covers mandated comments (`SAFETY:`, discarded-result rationale, lint-suppression reason) | GRD-01, GRD-02 |
| 2 | Route a block over 3 lines clause by clause | RTE-01 |
| 3 | Credit a test/lint/type as guard owner only after planting the breaking edit and watching it fail | GRD-07, RTE-03 |
| 4 | Never auto-cut a recogniser-flagged block, `SAFETY:`, the repo's deferred-shortcut marker (e.g. `ponytail:` / `shortcut:`), or a mandated comment | GRD-06 |
| 5 | Keep reasons in the tracked tree; no SHA, branch, backup ref or gitignored path as the reason's store | RTE-02 |
| 6 | No bare plan/process ID from a banned family in any comment, prod or test | LNK-01, LNK-05 |
| 7 | Every record pointer `[repo:]path.md[#anchor]` resolves | LNK-02 |
| 8 | A rewrite may drop a bare ID, never a file-qualified pointer unless it reappears | GRD-11 |
| 9 | A branch deleting/renaming a path repairs every citing line in decision records and path-scoped rules | LNK-06 |
| 10 | Generator-copied text (CLI help, JSON Schema descriptions, MCP tool text, **a published package's API docs**) states the user contract only: no process ID, record or source filename, ISO date; where the generator copies raw, no code path or intra-doc link | SRF-01, LNK-04 |
| 11 | Move maintainer rationale out of interface text verbatim, same edit, to a plain comment at the line | SRF-02 |
| 12 | Each generated surface has a test walking the generator's own model that fails on row 10's tokens | SRF-03 |
| 13 | Plain comment block <= 5 lines, doc block <= 10 (15 on a public item in a library-kind package); a block runs across blank lines; a guard gets no exemption and is never truncated | LEN-01, LEN-02, LEN-05, LEN-08 |
| 14 | Lines in over-cap blocks per file in prod code never rise above the checked-in baseline | LEN-03 |
| 15 | No comment-to-code ratio target; never copy the surrounding density | LEN-04 |

Severity labels in depth rows (the index says every row blocks): LEN-01/02/08 "MUST for new and grown blocks", LEN-05 "MUST for never truncating or exempting; SHOULD for the split order", GRD-09/10 SHOULD, LNK-03/07 SHOULD (CD/length.md:117-128; CD/guards.md:204-205; CD/linkage.md:134-135). Rows I did not read in full: GRD-03/04/05/08, RTE-04..11, LNK-08..14, LEN-06/07, SRF-04.. (names only from the index).

Caps table (R/code-docs.md:140-148): plain comment 5; doc comment 10; doc comment on a public item in a library-kind package 15. "Library-kind" must be declared under `library` in `.code-docs.json`; undeclared is app-kind (**this SDK is a library: declare it, or the 10-line cap applies to public Javadoc**). Signature sections (`@param`, `@return`, `@throws`, fenced code) do not count toward a doc cap (LEN-07; the Java header regex is `@(param|return|throws|see)`, `CD/checks/comment_census.py:834`). `NOTE:`/`WARNING` text counts.

### 8.3 Javadoc specifics

- Javadoc blocks are doc blocks (10/15-line cap). Java is lexed by `comment_census.py` (`.java` -> `java`, `.kt`/`.kts` -> `kotlin`, `CD/checks/comment_census.py:115-117`). `.gradle`, `.groovy` are not in `EXT_LANG` per the note at R/code-docs.md:219-224 ("the census and the checks read only the extensions in EXT_LANG... every row holds there in review"): `build.gradle(.kts)` appears in the census' path list (`:190-191`) as a config filename, but `.gradle`/`.groovy` hold in review only.
- **Published API docs are an interface surface**: SRF-01 forbids process IDs, record or source filenames, ISO dates in Javadoc of the public API; intra-doc links `{@link ...}` are allowed there ("Published API docs keep their rendering links", CD/surfaces.md:100-101 sentence cut: `Published API docs keep their ren...`; read the full row before relying on it). SRF-03 requires a test that walks the generator's model: the surface table (CD/surfaces.md:141-153) has **no Java/Javadoc row** (clap, commander, argparse, JSON Schema, MCP, Python API ref via griffe, GitHub Action, VS Code, built CLI). **Gap**: the architect must define the Javadoc walk (e.g. reading the javadoc doclet model or the HTML) and feed text to `interface_leak.py` via stdin (`--lang` choices: `rust`, `python`, `ts` only per R/code-docs.md:78-79, no `java`).
- SRF-04: a doc comment longer than one sentence opens with a one-sentence summary (<= 200 rendered characters) then a blank doc line (surfaces.md:226).
- SRF-02 verification command mentions `'*.java' '*.kt'` (surfaces.md:106) and a grep over `^\+[[:space:]]*\*` (Javadoc continuation lines).
- JAVA-LINT-03: every Error Prone `disable(...)` carries a reason; the lint-gate.md:108 example uses `disable("MissingSummary") // JAVA-LINT-03: javadoc for this module is generated` -- generated sources may suppress Javadoc checks with a stated reason.
- JAVA-API-05: `@Deprecated` needs `since` plus a Javadoc `@deprecated` tag (JQ/api-and-evolution.md:140). GRADLE-DIST-04: a Javadoc jar ships (placeholder README jar is Central's documented fallback when no Javadoc can be built, GRADLE-PUB-05, GB/publishing.md:152).
- Test names as documentation are in scope of code-docs (R/java-quality.md:155; code-docs header: "test names ... as documentation"): RTE rows on "naming a test after its guard" (CD/routing.md, name only).

### 8.4 GENERATED sources

- The census skips files whose **first 7 lines** match `@generated|Code generated .* DO NOT EDIT|auto-generated|autogenerated by|DO NOT EDIT` (`CD/checks/comment_census.py:193-195, :786`; CD/length.md:70). A generated header therefore removes the file from the cap and ratchet: **so `sdkgen`-emitted Java under `src/main/java/**` is exempt if it carries `// Code generated ... DO NOT EDIT`** (the Rust SDK's generated files already carry such a header; not verified here).
- Escape hatch warning: LEN-03 failure mode 7 says adding a generated header to escape the census "fails as an unmeasured key" when the file was previously baselined (CD/length.md:205). New files never baselined: no key, no failure.
- Hand-written files must NOT claim a generated header (that would be the escape). Lint/format of generated files: not governed by code-docs; JAVA-CORE-01 forbids weakening a check, so Error Prone/NullAway/Checkstyle/Spotless cover generated sources unless the build excludes the generated source set with a stated reason (JAVA-LINT-03 pattern). **The lore has no rule on whether generated Java must pass Error Prone/NullAway/Checkstyle**: gap (C-9).
- Generated text that reaches users: SRF-01/SRF-03 apply (an emitted Javadoc copied from the contract schema descriptions: no ISO dates, source filenames, process IDs).
- `.code-docs.json` `interface_files` lists "sources an unrecognised generator renders" (R/code-docs.md:86-90): the generated `*.java` files that render to Javadoc may need listing.
- Never point a comment at a gitignored path (RTE-02): generated output under `build/` or gitignored dirs must not be cited from hand-written comments (e.g. "see build/generated/..." = finding). **Decision for the generated-source location**: committed golden (`src/generated/...`) versus build-time (`build/generated/sources/...`) interacts with RTE-02 and with SDK-GEN-01's regenerate-and-diff (section 9).

## 9. SDK family contract rows for Java

Read: `R/ocx-sdk.md` (whole), `SR/{SKILL,contract,languages,gates}.md` (whole). `SR/` = `.claude/skills/ocx-sdk-reference/`. Row text, IDs and severities from `R/ocx-sdk.md:21-33`. "Rust only"/"Java: ..." columns from `SR/gates.md` and `SR/languages.md`; line numbers in `languages.md` § Java and `gates.md` § Java were not re-read in this pass (they were read before compaction; recon file `discover_java_sdk_recon.md` repeats the family contract). Cites below point at the rule index; depth cites are section names.

| ID | Sev | Java obligation | Check named by lore for Java | Status |
|---|---|---|---|---|
| SDK-WRAP-01 | MUST | no OCX logic in the SDK: no reference/slug/digest parsing, no `ocx` state merging | unverified: reading heuristic | reviewer greps hand-written code for `Pattern`/`split` on references, digests, paths. Generated layer carries the wire types |
| SDK-GEN-01 | MUST | never hand-edit generated wire and process layer: types, commands, exit tables, spawn, handshake | regenerate-and-diff task red on any edit (`sdkgen:check` in Rust). **Java backend of `sdkgen` does not exist yet** (mandate :20-25; recon). The first Java step must name this task and wire it into `check` (GRADLE rule: a gate wired into `check`, no conditional, JAVA-TEST-08/09 analogue) | open |
| SDK-DEC-01 | MUST | decode by the corpus: keep unknown enum/union values, ignore unknown properties, optional fields unset, integers exact to 2^53-1, refuse schema-version mismatch | decode conformance tests over the shared corpus | Java needs a **corpus runner** (first-step choice, languages.md § Java) |
| SDK-SPAWN-01 | MUST | no shell; build env as the spawn cases say; secrets on stdin; bound output; cancellation | spawn conformance tests over the shared spawn cases | Java needs the spawn-case runner; JAVA-CONC-01..17 and JAVA-SEC apply (section 2.4) |
| SDK-VER-01 | MUST | refuse before spawn when contract version differs or binary below generated minimum | integration test against an older binary expecting refusal. **Rust only today** | Java gap: none yet; "the integration run against every pinned binary" is a named gate (R/ocx-sdk.md:60-62) |
| SDK-SURF-01 | MUST | two surfaces: provision and session config as separate APIs; session settings typed at name level over generated name constants, values passed unparsed | a test: every session name is a public variable of the generated environment manifest; provision reads only its own variables | Java needs the test |
| SDK-PROV-01 | MUST | provision adopts an existing binary first, downloads only on explicit call; verify sha256; https only; honour `OCX_INSTALL_*` grammar; never `ocx self setup`; never edit PATH or a profile | provision tests, parity test against the `www-setup` knob list | Java needs both. Same obligations as GRADLE-PLUG-23/24/25 |
| SDK-ERR-01 | MUST | branch on exit code and detail slug, never message; tolerate unknown codes and slugs | corpus error cases + grep for reads of the message field outside the generated layer | Java: grep `getMessage\(\)` outside generated code; JAVA-ERR rows |
| SDK-RETRY-01 | MUST | retry only wire-marked `retryable`; never mutating by default; never a child run through exec/spawn; classify on the error's own command against the generated command classes; share default schedule | none yet for the shared cases; each SDK's own retry unit tests; shared schedule unverified | Java: JAVA-CONC-14 names two retry tests; conflict C-3 |
| SDK-IDIOM-01 | MUST | thin idiom layer; no third-party runtime dependency beyond the language's serialization libraries "listed in the SDK repository's own deviation rule" | the dependency gate on the default-features build | Java: zero deps (JAVA-API-15) so the deviation rule lists none, but the rule file still must exist (C-1) |
| SDK-API-01 | MUST | stable API; additive contract change = non-breaking release, ledgered break = major; required args are constructor parameters, optional ones are setters | API-diff gate against last release (Rust). **unverified: reading heuristic where no tool is chosen (Python, Java)** | Java picks japicmp (JAVA-API-02); that makes the gate runnable. A pre-1.0 line has no previous release to diff, so the first-release path needs the loud-skip step (mandate :260) |

Where the depth is (R/ocx-sdk.md:67-73): `contract.md` when changing/adding a clause; `languages.md` when working in a language; `gates.md` when running or wiring a check. The gate list (R/ocx-sdk.md:44-52): regenerate-and-diff (GEN-01); conformance tests (DEC-01, SPAWN-01, ERR-01); integration run against every pinned binary (VER-01); dependency gate and API-diff gate (IDIOM-01, API-01). "A gate that cannot run in your language says so in the repository's own rule. It does not drop the clause" (R/ocx-sdk.md:54-55). Severity: MUST blocks; an `unverified: reading heuristic` row never blocks; SDK-RETRY-01 and SDK-VER-01 gain a gate when a shared check ships upstream (R/ocx-sdk.md:77-80).

What the **first Java step must pick** (languages.md § Java; stated before compaction, restated in recon): build tool (decided: Gradle Kotlin DSL), corpus runner, dependency gate, API-diff tool (decided in lore: japicmp). Then it **replaces the languages.md § Java section with a table like the Rust one**. Table columns the Rust section carries (for the replacement): the same rows as above plus path, command, owner. Not re-read for column names: the architect should open `SR/languages.md` Rust table before drafting the replacement. The repo-own deviation rule for SDK-IDIOM-01: the Rust analogue is `agentic/rules/rust-library.md` in `../ocx-sdk-rust` (a rule file the SDK repo owns; the Java analogue does not exist and is not listed in the discovery, see recon).

## 10. Conflicts, gaps and pinned defaults

### 10.1 Conflicts and gaps (C-n)

| # | Conflict or gap | Facts | What decides it |
|---|---|---|---|
| C-1 | JAVA-API-15 (zero runtime deps) vs the ocx interface contract "shaded, relocated JSON library" | `../ocx/.agents/adrs/adr_ocx_interface_contract.md:439`; SDK-IDIOM-01 allows serialization libs only "listed in the SDK repository's own deviation rule"; mandate chose hand-rolled reader (`sdkgen` template) | Mandate overrides. Needed: a repo-owned deviation rule file (Rust analogue `agentic/rules/rust-library.md`) stating the SDK takes no runtime dependency; JAVA-API-15's check covers `runtimeClasspath` only, so also read the published POM and GMM |
| C-2 | JAVA-API-14 (16 sysexit members "agreed across sibling SDKs", diff against the sibling table) vs the contract ADR (13 `ExitCode` variants, `../ocx/.agents/adrs/adr_ocx_interface_contract.md:52`) | Section 2.3 quotes the row verbatim | Mandate: use the generated table. The lore row would need a grimoire-lore PR (lore is not editable here) |
| C-3 | JAVA-CONC-14 (retryability a fixed no-arg property of the exception type or enum; retry before any exception is constructed) vs SDK-RETRY-01 (retry only errors the wire marks `retryable`; classify on the error's command against the generated command classes) | per-error runtime flag vs static type property | Architect decides representation; two named retry tests required by CONC-14 either way |
| C-4 | JAVA-DATA-08 / JAVA-API-07/08 (closed enums, exhaustive switch no `default`, sealed permits) vs SDK-DEC-01 (keep unknown enum/union values) | closed Java enums cannot carry an unknown wire value; no lore row for open enums | design open: sealed union with an Unknown arm, or a class-with-constants. UnnecessaryDefaultInEnumSwitch is ERROR (JAVA-LINT-02), so a `default` on a closed enum switch is a finding |
| C-5 | GRADLE-PLUG-11/12 (floor rows keyed on Kotlin-DSL plugin: consumer Gradle 8.11+ with KGP 2.0+; Groovy-DSL: 7.0) vs a plugin written in Java | a Java plugin is neither | mandate leaves the supported range open (discussion :118: TestKit matrix from floor to newest). Pinned default matrix: floor 8.11 plus current 9.x; PLUG-13 RC leg scheduled only; PLUG-10 separate `--configuration-cache` leg |
| C-6 | GRADLE-PLUG-08 (ValueSource reads; BuildService holds and enforces; never the reverse) vs PLUG-23/24 (download + hash enforcement in the BuildService, never in `ValueSource.obtain()`) vs the mandate sentence "ValueSource for process calls, BuildService for shared state" | consistent only if data flows ValueSource -> task/BuildService parameters, never BuildService -> ValueSource | architect: define the direction. JAVA-CONC-12 says the Java process-env table and the Gradle spine "must agree on one table or they will drift" -> a shared source of truth (the generated spawn table) |
| C-7 | GRADLE-PLUG-22: no `JavaToolchainResolver` for non-JDK tools | `ocx` toolchain loading must not be modelled as a toolchain resolver | settled by lore |
| C-8 | GRADLE-DEP-15 (human reviews verification-metadata diffs via CODEOWNERS or branch protection) vs mandate :58/:88 (straight to `main`, no PR) | no reviewer on the lock/verification diff | owner decision; lore has no waiver text beyond "override once, in one place, recorded" |
| C-9 | Lint/format coverage of generated Java: JAVA-CORE-01 forbids weakening a check; JAVA-LINT-03 requires a reason per suppression; no row says generated sources are exempt | `sdkgen` output under `src/main/java` or `build/generated` | decide: generated code passes the gate (emitter fixed) or the source set is excluded with a recorded reason. Spotless on generated code interacts with SDK-GEN-01 byte-for-byte regenerate-and-diff (formatter must be idempotent on the emitter's output, or emitter pre-formats) |
| C-10 | GRADLE-PUB-02's check greps `GITHUB_REF_NAME|github.ref_name`; empty output is the finding; a `workflow_dispatch` release with `version` and `dry_run` inputs has no tag | mandate: release workflow takes `version` and `dry_run` (discussion :272-274) | the workflow must still run the tag-vs-`version=` comparison (JR step 2), building `v<version>` itself; reconcile or the grep false-positives |
| C-11 | GRADLE-PUB-13 consumability probe needs a standalone `pom.xml` module; loads `maven-build` rule set for a throwaway | JR step 7 | SHOULD only; decide whether to adopt, or probe with Gradle against the local repo and record why (pinned override once) |
| C-12 | Template-owned workflows (`verify-basic.yml`, `verify-deep.yml`, `deploy-site`) cannot be hand-edited (`baseline:check`) but GRADLE-CI-01/09/10 bind CI content; conventions v0.3.8 renders only the `jvm-essentials` line in `grimoire.toml` and no gradle renovate group (GRADLE-CI-12 wants one update bot) | recon | gaps go to `ocx-sh/conventions` |
| C-13 | See C-6 (BuildService/ValueSource direction): forward reference from section 1.4 | | |
| C-14 | KT-COMP-14 (KGP 2.4.20+ "every build") applicability to a Java-only repo whose `build-logic` uses `kotlin-dsl`; KT-LINT rows (detekt, ktlint) apply to `*.kts`? | `R/kotlin-quality.md:36-39` says rows 1, 4, 5, 6, 15 bind `*.gradle.kts` | open: wire or declare out of scope with the reason; checks are greps |
| C-15 | HTTP client rules: none beyond JAVA-API-15's first clause | provision downloads must use `java.net.http.HttpClient` (JDK, zero-dep) | fill from SDK-PROV-01 + JAVA-SEC-05/-11 |
| C-16 | Test naming, assertion library, integration-test layout: no rule | JUnit 6 is pinned; assertion library not mentioned for Java; KT-TEST-04 names `kotlin.test` for Kotlin only | architect decides; zero-dep applies to test classpath? JAVA-API-15's check covers `runtimeClasspath` only, so a test-scope assertion library is allowed by the lore text (not stated) |
| C-17 | DOC-PLAIN-22 / DOC-OBS-09 need a PR body and a trailer grep, while the run commits straight to `main`; also "fail on any co-author trailer naming a model" vs the system's attribution trailer instruction | rollout.md:107-122 | owner decision whether docs gate omits PR-body checks; the trailer grep is a commit-trailer check on pushed commits |
| C-18 | Docs harness has no JVM runner (RUNNERS table lacks `.java .kt .kts .groovy`) and no JVM row in the language table | 7.4 | add a RUNNERS row or write a project-owned runner; lore says "Add a language by adding one row" |
| C-19 | `checks/` of docs-quality and code-docs live under `.claude/skills/<x>-reference/checks/` (plus `.agents/skills/` copies), not at a root `checks/` path; `.code-docs.json`, `.code-docs-length.json`, `.code-docs-linkage*.json` must exist | R/code-docs.md:75-90 | CI command lines must set the path; baselines created at adoption (`--update --allow-regression`) |
| C-20 | `ocx-sdk-reference` Java is "Not yet built" (languages.md § Java, gates.md § Java); VER-01 Rust only; API-01 unverified until a tool chosen; RETRY-01 no shared cases | | first Java step replaces the section |
| C-21 | Javadoc: SRF-03 has no Java row; `interface_leak.py --lang` has no `java` | 8.3 | define the Javadoc walk or declare Javadoc published API text as "scanned by source scan only" and say so |
| C-22 | Error Prone on JDK 17 javac impossible (2.43.0+); Gradle toolchain 25 compiles the 17 leg with `options.release=17` (JAVA-PLAT-02); Corretto/Temurin 17/21/26 test legs run on launchers only | `ocx.toml` binds Temurin 17/21/25/26 + one Corretto | consistent, but any `javac` lint (`-Werror` enumerated keys) runs on one leg only (LINT-07, CI-08) |
| C-23 | Gradle floor: toolchain 25 needs Gradle 9.1.0+; 26 needs 9.4.0+; 27 needs 9.8.0+; 9.9.2 is the security floor on 9.x; plugin consumer floor 8.11 means the PLUGIN builds with 9.x and tests against 8.11 via TestKit, but `java-gradle-plugin` compiled against Gradle 9 API: GRADLE-PLUG rows on compile-API floor (not re-quoted) | | architect picks `gradleApi()` floor; the mandate leaves the Gradle floor open |

### 10.2 Pinned defaults and where each may be overridden

Every pinned row is "a default the adopter overrides once, in one place, and the row says where". For a repo-owned override the lore points at the build or convention plugin and a recorded reason; none of the lore rows names a repo-owned deviation file except SDK-IDIOM-01. Table of pinned rows seen:

| Default | Row | Override location |
|---|---|---|
| Release 17, toolchain 25, CI 17/21/25 | JAVA-PLAT-02 | the convention plugin; mandate already pins 17/25 and 17/21/25 (+26) |
| japicmp for binary compat | JAVA-API-02 | build convention plugin |
| 16-member sysexit enum | JAVA-API-14 | C-2 |
| zero runtime dependencies | JAVA-API-15 | C-1: repo deviation rule |
| Error Prone + NullAway wired | JAVA-LINT-01 | convention plugin |
| Checkstyle ruleset committed | JAVA-LINT-08 | committed config file |
| no PMD | JAVA-LINT-09 | |
| SpotBugs + find-sec-bugs conditional | JAVA-LINT-10 | |
| JSpecify | JAVA-NULL-04 | |
| JUnit 6 for greenfield | JAVA-TEST-01 | |
| 90% line and branch coverage | JAVA-TEST-10 | the build file; plugin = TestKit matrix |
| build-logic over buildSrc | GRADLE-STRUCT-01 | |
| configuration cache MUST for published modules | GRADLE-CACHE-06 | |
| dependency locking, verification metadata, reviewed lock diffs | GRADLE-DEP-04/12/15 | |
| plugin consumer floor 8.11 (Kotlin DSL) / 7.0 (Groovy) | GRADLE-PLUG-11/12/13 | |
| nmcp or vanniktech publishing plugin | GRADLE-PUB-14 | |
| CI matrix | GRADLE-CI-07 | |
| docs enums (type, tier), scope list, punctuation ban, AI disclosure | DOC-TYPE-01, DOC-DISC-13, DOC-TYPE-31, DOC-PLAIN-01, DOC-PLAIN-22 | docs config / runner |
| recording rules, nav grouping, search beacon, blocking split, manifest | DOC-EX-12/13, DOC-NAV-03/06/10, DOC-OBS-04/05/10 | |
| code-docs caps, library packages, linkage families | R/code-docs.md:240-245 | `.code-docs.json`, `.code-docs-linkage-config.json`, once, reason recorded, never per file; the ten built-in ID families never come off |
| `jvm-release` four defaults | JR pinned table :53-58 | release workflow and convention plugin |
| discovery artifact path | `docs/discovery/use-cases.yaml` | docs config (or `.agents/discovery/`) |

Section-1 forward references: "section 5" for the double load of `**/*.gradle.kts` (gradle-build + kotlin-quality + code-docs) is resolved in section 5 and 8 above; "C-13" resolves to C-6 above.

## 11. Not checked

- Not read in full (only MUST-row extractions or names): `docs-quality-reference/{plain-english,navigation,observability,machine-readers}.md`, `docs-instrument/references/reader-signals.md`, `docs-plan/references/{friction-log,ia-plan,user-needs}.md`, `code-docs-cleanup/SKILL.md`, `code-docs-reference/{guards,routing,linkage}.md` beyond MUST rows, `maven-build.md` beyond the head, the remaining Kotlin depth files (coroutines etc.), `gradle-build-reference/distribution.md` prose, `jvm-dependency-triage` beyond headings.
- No check was run. Every command is transcribed from the lore; none was executed, and none was watched going red (CORE-02).
- Line cites in section 9 for `languages.md` and `gates.md` are by section name; they were read before the context cut and not re-read.
- Section 6.2 and section 7.4 contain derived mappings (dry-run capability; JVM harness options) that the lore does not state; they are labelled as such.

## 12. Addendum to section 9: the Rust table the Java replacement must mirror

Re-read after the context cut. `SR/languages.md:46-48` says verbatim: the Java SDK "is not built. No clause has a command, and none is named here. Every clause is unverified: reading heuristic until the repository exists. The first Java step picks its build tool, corpus runner, dependency gate and API-diff tool. It then replaces this section with a table like the Rust one." `SR/gates.md:49-51`: "Not yet built. No Java command is named here." Python is the same shape (`languages.md:34-45`, `gates.md:45-48`).

The Rust table (`SR/languages.md:7-33`) has three columns, **Clause | Mechanism in the crate | Runnable check**, one row per SDK-* ID (11 rows), followed by a "surface for these clauses" bullet list (Session, Surface, Retry, Provision) and a pointer to the repo-owned deviation rule `agentic/rules/rust-library.md` ("not part of this contract"). The `gates.md` Rust block (`:7-44`) lists the commands per clause; a replacement Java block must do the same. Rust spellings for reference:

| Clause | Rust mechanism | Rust check | Java gap the first step must fill |
|---|---|---|---|
| SDK-WRAP-01 | hand code calls `Ocx` methods only; bootstrap runs only `ocx --format json version` | `task family:check`; signal `grep -rn 'Command::new' src --exclude-dir=generated ...` empty | a `family:check` equivalent and a grep for `ProcessBuilder`/`Runtime.exec` outside the generated spawn layer and test sources |
| SDK-GEN-01 | `src/generated/` committed byte for byte | `task sdkgen:check` | regenerate-and-diff task for the Java backend; **committed vs build-time generated sources is open** (C-9) |
| SDK-DEC-01 | in-crate harness runs the corpus | `cargo nextest run -E 'test(conformance::decode)'` | corpus runner under JUnit; "a run that selects no test is a failure, not a pass" (`gates.md:44`): Java needs a guard that the filter selected >0 tests |
| SDK-SPAWN-01 | in-crate harness runs `spawn/cases.json` | `test(conformance::spawn)` | spawn-case runner |
| SDK-VER-01 | generated handshake; older-binary binding expects refusal | `task test:integration` (sets `OCX_SDK_TEST_EXPECT` per binding) | integration suite wired into `check` (JAVA-TEST-06) over every pinned binary; the Java CI legs use the `ocx.toml` binary |
| SDK-SURF-01 | `session` writes only generated manifest names; `bootstrap` reads only its own variables | tests `session_names_are_public_env_vars`, `bootstrap_reads_only_its_variables` | the two tests, by name |
| SDK-PROV-01 | `bootstrap` feature | `binary(~bootstrap)` plus the `www-setup` knob parity test | provision tests and the parity test; Java has no cargo feature, so the "default build vs provision" split is a package/module split (see JAVA-API-12 exports) |
| SDK-ERR-01 | `Error::Ocx` carries exit code and detail; hand code never reads `message` | corpus error cases; `task family:check`; signal grep `'\.message'` empty | grep `getMessage\(\)` outside generated layer and tests |
| SDK-RETRY-01 | classified on the error's command against the generated command classes | `retry_mutating_needs_opt_in`; shared cases none yet | named unit tests incl. the two JAVA-CONC-14 tests |
| SDK-IDIOM-01 | default build has two direct deps (`serde`, `serde_json`) | `cargo tree -e normal --no-default-features --depth 1`; `task rust:deny` | Java: zero direct deps; `./gradlew dependencies --configuration runtimeClasspath` empty plus POM check; Gradle dependency-verification as the `deny` analogue |
| SDK-API-01 | required args in `new`; optional are setters | `task rust:semver`; `task sdkgen:additive-proof` | japicmp (JAVA-API-02) plus an additive-proof task; required-args-in-constructor and optional-as-setter is the same builder-vs-constructor decision (no lore builder rule, see 2.2) |

Rust surface facts the Java API must keep in parity (`languages.md:24-30`): session config `Session::new().var(env::NAME, value).secret(env::NAME, value)` then `apply`; a secret is redacted in the session's `Debug` and the applied `Ocx`'s, **not** in stderr of `Error::Exited`; every generated item has one public path; enums are `#[non_exhaustive]` and `Unknowns` and `contract::Decoded` are sealed (Java analogue: sealed unions, see C-4); retry via `retry::run(&policy, || call)` with `RetryPolicy`, `with_mutating(true)` opts in to retrying mutating commands; provision via `bootstrap::discover` and `bootstrap::ensure` behind a feature.
