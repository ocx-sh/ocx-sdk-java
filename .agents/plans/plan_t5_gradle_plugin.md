# Plan: T5 The Gradle plugin sh.ocx, its API, its tests and its matrix

## Status

- State:   executing
- Tier:    xhigh
- Tier-grammar: 5
- Updated: 2026-12-18
- Next:    /hex-execute .agents/plans/plan_t5_gradle_plugin.md
- Program: .agents/plans/program_java_sdk_bootstrap.md · Track: T5
- Feature-branch: hex/plan-t5-gradle-plugin

---

## Overview

**Status:** Draft
**Author:** hex-plan planning worker
**Date:** 2026-12-18
**Issue/Ticket:** N/A (track T5 of the program plan)
**Related PRD:** N/A
**Related ADR:** [adr_0003_gradle_plugin.md](../adrs/adr_0003_gradle_plugin.md), Accepted. Its decision, contracts C-301 to C-325 and scenarios S-301 to S-331 are final and carried unchanged. Its open questions proceed on their recommendations.
**Related Spec:** [design_gradle_plugin.md](../adrs/design_gradle_plugin.md), the working specification a builder implements from. The library it calls is [adr_0001_generated_java_layer.md](../adrs/adr_0001_generated_java_layer.md) (amended 2026-12-18: C-128 to C-135) and [adr_0002_library_hand_layer.md](../adrs/adr_0002_library_hand_layer.md). [plan_t1_foundation.md](plan_t1_foundation.md) and [plan_t3_generated_layer.md](plan_t3_generated_layer.md) are the tracks this one builds on.

Scope: this repository only, `ocx-sh/ocx-sdk-java`, module `ocx-gradle-plugin`. T5 runs after T4 has landed on the feature branch: the generated client (`Ocx`, `GlobalOptions`, `ExecArgs`, `Stdio`, `Streamed`, the exception family, `Contract`, `PublicEnv`), the hand layer (`Session`, `RetryPolicy`, `Provision`, `ProvisionOptions`, `Found`, `Source`) and the T3 scripts (`scripts/binding_plan.py`, `scripts/run_bindings.py`, task `test:binary`, convention plugin `ocx.api-compat`) exist. Reversibility: two-way until a release; the plugin module is unreleased. Nothing is published, tagged or pushed by a builder. The upstream asks U1 to U4 of the design are issues that the orchestrator files in `ocx-sh/ocx`, not builders.

Path shorthand used below: `PL` is `ocx-gradle-plugin`. `MAIN` is `ocx-gradle-plugin/src/main/java/sh/ocx/gradle`. `INT` is `MAIN/internal`. `FT` is `ocx-gradle-plugin/src/functionalTest`. `FINDINGS` is `.agents/plans/t5_generator_findings`. The generated layer is `ocx-sdk/src/generated/java`.

## Objective

Deliver the module `ocx-gradle-plugin` in full: the plugin class, the `ocx` extension, `OcxLauncher`, the `OcxExec` task, the action API on `OcxService`, the two value sources for configuration-time capture and environment, the four root lifecycle tasks, the plugin marker and metadata, and every test the design names (design section 12). "Done" is `ocx exec -- task verify` green, `ocx exec -- task ci:deep` green on this machine, every `FINDINGS` file free of open findings, and the owner's requirements proven by named tests:

| Owner requirement | Proven by |
|---|---|
| Up to date on a second run | `CacheTest.secondRunIsUpToDate` (S-305) |
| Cache hit after clean | `CacheTest.secondRunIsUpToDate` adds a `clean` leg (P6.1) |
| Relocation between two checkouts | `CacheTest.relocatedCheckoutHitsCache` (S-306) |
| Invalidation on `ocx.toml` or `ocx.lock` change | `CacheTest.declarationEditsRerun` (S-308) |
| Configuration cache store and reuse | `ConfigurationCacheTest.lockAndAmbientEditsKeepTheEntry` (S-312), `CaptureTest` (S-321) |
| Exec-style API in custom tasks | `OcxExec` in `CacheTest`, `ArgvTest`, `EnvironmentTest` |
| Action-style API in custom tasks | `CustomTaskTest.launcherInCustomTask` (S-320) |
| Load and run a tool during configuration | `CaptureTest.captureFingerprintsTheOutput` (S-321), `EnvironmentReportTest` (S-323) |
| Kotlin DSL and Groovy DSL | every fixture class runs `kts-*` and `groovy-*`; snippets verbatim (S-305, S-320) |

### Where a test gets a package without the internet

There are three sources. Each test names its source in its tag; the plan marks the rest deep-only with the reason.

1. **The warm store (every OS, basic and deep).** The repository `ocx.toml` gains the tool `jq` in `[group.test.tools]` (exact `X.Y.Z` tag, no digest; the gate `task baseline:check` accepts no other form) and reuses the T1 tool `task` as the second small tool. `scripts/plugin_fixtures.py warm` reads the digest of `jq` and `task` for the host platform from `ocx.lock` (never from `ocx.toml`) and runs `ocx package pull -p <os/arch> <repository>@<digest>` once per tool into the store `build/plugin-ocx-home`, by explicit reference and not by group (the five JDKs of the `test` group cannot compose, and nothing here runs `ocx pull -g test`) (a short path on Windows, overridable by `OCX_PLUGIN_HOME`); that one pull needs the network and is skipped when the store is warm. Every fixture project carries its own committed `ocx.toml` and `ocx.lock` (four platforms) naming the same digests, and every TestKit build runs with Gradle `--offline`, which the plugin turns into `ocx --offline`. The tests themselves touch no network and no registry. `plugin_fixtures.py check` fails when a fixture lock names a digest the repository lock does not.
2. **A local registry (Linux, basic and deep, tag `registry`).** `scripts/plugin_fixtures.py registry-run` starts `registry:2` through docker, pinned by the digest the Rust and Python SDKs already pin, and the test builds one `sh`-calling package with `ocx package create` and `ocx package push` (the Python SDK seeds its docs fixture the same way). It serves `EnvironmentTest.passedPathAppends` (S-330) only, because that scenario needs a tool that runs `sh` by name and no catalog package does that. The one-time pull of the `registry:2` image from a public registry is the only network use of the basic tier besides the two one-time downloads below, and is listed under Service Dependencies. macOS and Windows runners have no Linux docker, so there that one test is skipped with the message "registry fixtures need docker on Linux". On Linux without docker the driver fails when the environment variable `CI` is set, and otherwise behaves as `--no-registry` and prints one line "registry tests skipped: docker not found", so `task verify` stays green for a developer without docker and never red-for-nothing on CI (C-355).
3. **Loopback servers started by the test (Linux, deep, tag `deep`).** `ProvisionTest` (S-317) starts a JDK `HttpsServer` with a certificate that the test generates at run time with the JDK `keytool`, and a CONNECT proxy; `FloorTest` (S-304) needs a Temurin 11 daemon, which only the leg `--legs 11` resolves and only the deep tier runs; `IsolatedProjectsDiagnostics` costs a second Gradle run per release. Each is deep-only for the stated reason.

Gradle itself needs two downloads that no fixture can avoid: the Gradle distributions of the matrix and the plugin's own jars. The distributions come from `scripts/plugin_matrix.py fetch`, which downloads each pinned zip once into `build/gradle-dists`, checks its sha256 against `ocx-gradle-plugin/gradle-matrix.json` and reuses it on the next run. This plan edits no workflow (`verify-*.yml` are template-owned, `AGENTS.md`), so a cold CI runner downloads the zips of its rows again; open question 3 asks upstream for a cache path. The plugin and the library reach the fixtures from a `file://` Maven repository, `build/plugin-repo`, that a Gradle task fills before the tests run, so no fixture resolves anything from the internet.

## Scope

### In Scope

- The module `ocx-gradle-plugin` end to end: apply, extension, launcher, `OcxExec`, `OcxService` and its action API, capture and environment value sources, lifecycle tasks, failure mapping, the hint table, exceptions, setting classes, and the plugin marker and Gradle module metadata.
- The `functionalTest` source set, its support classes, fixtures and snippets, the tools `jq` and `temurin-11` in the existing `test` group (no new group), the pinned Gradle matrix and its scripts, the driver `scripts/plugin_run.py` and the tasks `plugin:*`.
- Every test of design section 12 and every scenario S-301 to S-331, plus the new contracts C-350 to C-360.
- Wiring into `ci:lint`, `ci:test`, `ci:deep` and `verify`; the dependency-gate allowance for the one project dependency; the deviation rows of the ADR.
- The R1 spike on cancellation (recorded by `CancelTest`), R6 configuration-cache legs and R7 isolated-projects diagnostics.

### Out of Scope

- The library, the generator and the hand layer (T2 to T4). A need for a generated-layer change is a finding (rule G below).
- Publishing, signing, `com.gradle.plugin-publish`, the `compatibility { features { configurationCache = true } }` declaration and the Plugin Portal block: T7. The declaration waits for S-312 green on 8.14.9 and 9.9.4 (R6), which this track proves; T7 picks it up.
- The usage guides, recordings and the doc-example binding of the snippets into pages: T6. This track writes the snippets and their index (C-356) and tests them verbatim.
- The `ocx-sh/ocx` issues U1 to U4: the orchestrator files them.
- The scheduled release-candidate row of design section 11 (GRADLE-PLUG-13): it needs a workflow that runs only on a schedule or a dispatch with the next 9.x release candidate, and `verify-deep.yml` is template-owned (`AGENTS.md`); the matrix file pins released patches whose sha256 the version service gives, and `refresh` filters pre-releases (GRADLE-DEP-18). Named deviation, hand-off in Notes.
- A settings plugin `sh.ocx.settings`, a third-party-plugin-facing executable path (U1) and per-tool keys (U2): the ADR defers them.

## Research

**Research artifact:** `.agents/research/research_gradle_tool_provisioning_prior_art.md`, `.agents/research/research_gradle_plugin_community_reports.md`, `.agents/research/discover_gradle_precedent_ocx_cli.md`, `.agents/research/discover_jvm_lore_checklist.md`. The lore rows are in `.claude/skills/gradle-build-reference/plugin-authoring.md` (GRADLE-PLUG-01 to -29); steps look each rule up there and do not cite it from memory.

Facts that bind this plan, verified while planning:

1. The existing module is T1's: `ocx-gradle-plugin/build.gradle.kts` applies `java-gradle-plugin` and `ocx.java-conventions`, declares the plugin id `sh.ocx` with `implementationClass` `sh.ocx.gradle.OcxPlugin`, and holds a placeholder `OcxPlugin` and `OcxPluginTest`. `ocx.java-conventions` gives every module Error Prone, NullAway, Checkstyle, `-Werror`, JaCoCo with a 90 percent line and branch floor, the legs `testJdk17`, `testJdk21`, `testJdk26`, `testCorretto21` and `ocx.dependency-gate`.
2. `ocx.dependency-gate` fails on any `api`, `implementation` or `runtimeOnly` project or module dependency, on any dependency it cannot classify (the working tree makes `files(...)` and `gradleApi()` fail too) and on any resolved runtime component. `java-gradle-plugin` adds `gradleApi()` to `api`, and the plugin must depend on `:ocx-sdk`, so the gate needs two named allowances. That is hub work (C-350).
3. The deviation row JAVA-TEST-10 says the plugin's TestKit gate replaces the 90 percent coverage floor. The working tree already moves the floor out of `ocx.java-conventions` into `ocx.coverage-floor`, applied by `:ocx-sdk` only; the wave only confirms that the plugin module does not apply it (C-350).
4. TestKit's `withPluginClasspath()` cannot carry `plugins { id("sh.ocx") version "0.1.0" }` (a plugin already on the classpath must not name a version), and the snippets of design section 3 do. Every fixture therefore resolves the plugin from the `file://` repository, which also makes S-303 (a version in each subproject, two classloaders) possible.
5. A Test task launches TestKit's daemon on the test JVM unless `org.gradle.java.home` says otherwise. The JDK dimension of the matrix is therefore the launcher of the Gradle `Test` task, and the Gradle dimension is a system property the task passes (C-352).
6. `scripts/gradle_run.py` resolves JDKs from `[group.test.tools]` of `ocx.toml` and exports `JDK_TEMURIN_17`, `JDK_TEMURIN_21`, `JDK_TEMURIN_25`, `JDK_TEMURIN_26` and `JDK_CORRETTO_21`. `--legs 25` pulls only Temurin 25. Temurin 11, the floor refusal's daemon, is in no group yet; it joins `[group.test.tools]` as the leg key `temurin-11` and stays out of `--legs all` (C-354).
7. A recording wrapper around the real `ocx` answers the handshake truthfully and records argv. It replaces the design's "script around the library's `FakeOcx`", because that class lives in the library's test sources and is not visible to this module (C-356).
8. Gradle 8.14 runs on Java 8 to 24, 9.0 on 17 to 24, 9.9.4 on 17 to 27. No row of the matrix pairs 8.14.9 with JDK 25 or 26.
9. `ProjectBuilder` supports `registerIfAbsent` and `.get()` of a build service, so unit tests can reach `OcxService` without TestKit where the real binary is not needed.
10. `ocx` exits 65 `lock_stale` after an `ocx.toml` change that alters the declared tools, but an `[env]` edit leaves the lock current; so `CacheTest.declarationEditsRerun` edits the lock with an appended comment line (bytes change, the lock stays valid) and the `[env]` entry without relocking.

## Technical Approach

### Architecture Changes

```
ocx-gradle-plugin/
  build.gradle.kts                         wave: api(project(":ocx-sdk")), functionalTest, test repo, gate allowance
  gradle-matrix.json                       wave: pinned Gradle lines, sha256, JDK legs per OS
  src/main/java/sh/ocx/gradle/             public API, @NullMarked          (wave stubs, pipelines P1 to P4 fill)
  src/main/java/sh/ocx/gradle/internal/    plumbing, excluded from japicmp
  src/test/java/sh/ocx/gradle/**           unit tests, ProjectBuilder, no binary
  src/functionalTest/java/sh/ocx/gradle/support/   wave: FunctionalSupport, FixtureProject, RecordingOcx, LocalRegistry, SnippetLibrary
  src/functionalTest/java/sh/ocx/gradle/<area>/    TestKit and real-binary tests, one area per pipeline
  src/functionalTest/fixtures/<name>/      generated-project templates (kts-basic, groovy-basic, ...)
  src/functionalTest/snippets/             the guide snippets and index.json (C-356)
build-logic/.../ocx.plugin-functional.gradle.kts, ocx.test-repo.gradle.kts    wave: new convention plugins
scripts/{plugin_matrix,plugin_fixtures,plugin_run}.py + scripts/tests/         wave
taskfiles/plugin.taskfile.yml                                                  wave creates, P8 wires
.agents/plans/t5_generator_findings/<pipeline>.md                              one file per pipeline
```

```mermaid
flowchart LR
  accTitle: How a functional test reaches the plugin and the tool
  accDescr: The driver warms the store and fetches the pinned Gradle distribution, Gradle publishes the plugin and the library to a file repository, and a TestKit build resolves the plugin from there and runs the real ocx binary offline against the warm store.
  D["plugin_run.py<br/>[driver]"] -->|"ocx package pull ref@digest from ocx.lock"| S["build/plugin-ocx-home<br/>[warm store]"]
  D -->|"fetch, sha256"| G["build/gradle-dists<br/>[pinned zips]"]
  D -->|"gradle_run.py --legs 17 functionalTest"| T["Test task<br/>[JDK leg, Gradle row]"]
  P["publishPluginToTestRepo"] --> R["build/plugin-repo<br/>[file:// Maven repo]"]
  T --> K["TestKit build<br/>[fixture project, --offline]"]
  R --> K
  G --> K
  K -->|"sh.ocx.binary, OCX_HOME"| X["ocx binding<br/>[real binary]"]
  S --> X
```

**The generator feedback rule (rule G).** A builder never edits a file under `ocx-sdk/src/generated`, never regenerates it and never works around a generated defect in plugin code or a test. A need for a generated-layer change, or a library defect that the plugin cannot absorb, is a finding file `FINDINGS/<pipeline>.md` with one block per defect:

```
## Finding F-<n>: <short title>
- Test: <Class.method> and the command that reruns it
- Library: <path under ocx-sdk/src>:<line>
- Contract: <C-1xx or C-2xx id the library breaks, or the design section>
- Evidence: <failing assertion or compiler message, 10 lines at most>
- Expected: <what the contract says the library does>
```

The step then returns `blocked` for that part only and finishes the rest. A findings file with no `## Finding` heading is clear; a pipeline's last step leaves the file with the single line `No findings.` when it is clear. Check: `git diff --name-only <start>..HEAD -- ocx-sdk` prints nothing for every pipeline.

### Key Decisions

| Decision | Rationale |
|----------|-----------|
| A contract wave `CW` adds every build change, convention plugin, dependency-gate allowance, lock and verification-metadata change, the stubs of every type, the functional support classes, the shared fixtures, the snippets, the scripts and `ocx.toml` and `ocx.lock` changes, before any pipeline starts. | Locks, `gradle/verification-metadata.xml`, `ocx.toml`, `ocx.lock`, build files and taskfiles are hubs; seven parallel pipelines cannot touch them. |
| Three pipelines of wave 1 (P1 launcher model, P2 run engine and service, P3 apply, tasks and `OcxExec`) own disjoint main-source files, and cut along the stub signatures the wave freezes. Four pipelines of wave 2 (P4 configuration-time values, P5 apply, floor, lifecycle, provision and publication tests, P6 caching tests, P7 run tests) own disjoint test classes and fixtures. P8 integrates. | The seams are Java signatures. TestKit tests need the plugin applied and a launcher, so they cannot start before wave 1; the wave-2 pipelines then touch only their own test packages. |
| Every fixture resolves `sh.ocx` and `sh.ocx:ocx-sdk` from `build/plugin-repo`. Unit tests use `ProjectBuilder`. | A snippet with `version "0.1.0"` compiles verbatim (S-305), S-303 needs two classloaders, and the published metadata is what the tests load. |
| The JDK leg is the Test task's launcher, chosen by the Gradle property `ocx.plugin.jdk`. The Gradle version of the row is the system property `ocx.plugin.gradle`. One task `functionalTest` serves every row. | One task, no per-leg task list to drift, and `python3 scripts/plugin_run.py` composes rows from the matrix file. |
| The matrix file `gradle-matrix.json` pins each Gradle line's newest patch and its sha256. `plugin_matrix.py refresh` rewrites it from `https://services.gradle.org/versions/all` with pre-release filtering; `check` runs offline in `ci:lint`. | C-325 says every minor line; a committed, hashed list keeps the job reproducible and the download verified. The nightly refresh is a person's or the orchestrator's act, never a job. |
| `OcxService` has exactly one public member that names an internal type, `internalState()`, documented as not API (C-358). Open question 1. | The lifecycle tasks live in `internal` and need the discovery and handshake state the service owns. The alternative adds `lock` and `pull` to the public surface, a one-way door. |
| The design's `fake-ocx` is `RecordingOcx`: a `sh` script that appends its argv to a file, then `exec`s the real binary. Linux only. | It answers the handshake truthfully with no contract data copied into this module, and the recorded argv is what the plugin really sent. |
| Basic tier (design section 11, pull-request rows): Gradle 8.14.9 (floor) and 9.9.4 (current) on Temurin 17, Linux, whole suite, plus the configuration-cache legs `8.14.9 21` and `9.9.4 21` (tests tagged `configuration-cache` only). Deep tier: the rows of design section 11 per OS from the matrix file (macOS `8.14.9 17`, `9.9.4 21`; Windows those and the configuration-cache leg `8.14.9 21`; no macOS configuration-cache leg); the middle 9.x lines run the whole suite too. The scheduled release-candidate row is not built (Out of Scope). | The owner asked for the full matrix; the cost is a risk (open question 2), not a reason to narrow C-325. |
| Test tasks are untracked (`doNotTrackState`). | Their result depends on the binary, the store, the registry and the machine, none of which Gradle snapshots. |
| `ci:lint` runs only offline, fast checks of this track: the script tests, `plugin:matrix-check`, `plugin:check-publication` and the module's `lint` (which includes `validatePlugins`). `ci:test` runs `plugin:functional`; `ci:deep` runs `plugin:functional-deep`. | The existing split: lint has no network and no daemon forks. |
| Version look-ups follow T1's rule: newest release in `maven-metadata.xml` or the Gradle version service with no `-M`, `-RC`, `-alpha`, `-beta`, `-SNAPSHOT`, `-ea` or `-milestone` qualifier, recorded in the commit body ending in "pre-release filtered". The plan names no version except 8.14.9 and 9.9.4, which the ADR fixes. | GRADLE-DEP-18. |

## Component Contracts

Contracts C-301 to C-325 are the ADR's, carried unchanged; each is proven by the scenarios of the table in the next section. Contracts C-350 and up are this track's own. Every id appears in a pipeline's Scope cell and in at least one step's tests.

Carried from ADR 0003 (one line each; the ADR holds the full text)

- **C-301** Inert apply: no process, root-only lifecycle tasks, no per-tool task. Proof: `ApplyTest.applyIsInert` (S-301, P5.1), `OcxPluginTest` (P3.1).
- **C-302** One service: registered once from build-wide parameters; one `using ocx` line; two classloaders fail with the root `plugins` hint. Proof: `ApplyTest.serviceRegisteredOnce`, `ApplyTest.separateClassloaders` (P5.1), `ServiceRegistration` unit test (P3.1).
- **C-303** Floor: 8.14.9 on a Java 17 daemon passes; a Java 11 daemon is refused naming Java 17. Proof: the whole matrix on the floor row, `FloorTest.java11DaemonIsRefused` (P5.2).
- **C-304** Launcher key: mode, bindings, groups, identifier, declaration bytes (name-only, line endings normalised), host unless `hostIndependent`, snapshot content, result-class settings; no absolute path or transport setting. Proof: `LauncherKeyTest` (P1.2), `CacheTest` (P6.1, P6.2).
- **C-305** Invalidation: reruns on lock bytes, `[env]`, groups, bindings, snapshot, host, result-class settings; stays up to date on `OCX_MIRRORS`, `OCX_HOME`, `sh.ocx.binary`, CRLF. Proof: `CacheTest.declarationEditsRerun`, `transportChangesStayUpToDate`, `lineEndingsDoNotMiss` (P6).
- **C-306** Ad-hoc pin shape check at call time, no process. Proof: `LauncherFactoryTest` (P1.2), `AdHocTest.unpinnedIdentifierIsRefused` (P6.3).
- **C-307** Up to date and relocatable cache hit. Proof: `CacheTest.secondRunIsUpToDate`, `relocatedCheckoutHitsCache` (P6), `CustomTaskTest` (P6.4).
- **C-308** `OcxExec` caching is opt-in. Proof: `OcxExecTest` (P3.3), `CacheTest.execIsNotCacheableByDefault` (P6.1).
- **C-309** Configuration cache reuse, also after a lock edit and an ambient `OCX_*` change, on 8.14.9 and 9.9.4. Proof: `ConfigurationCacheTest` (P6.3), `CaptureTest` (P4.2).
- **C-310** Argv of project and ad-hoc runs. Proof: `ExecArgvTest` (P2.2), `ArgvTest.projectAndPackageArgv` (P7.1).
- **C-311** Clean environment, `PATH` append, no secret in argv. Proof: `ChildEnvironmentTest` (P2.2), `OcxExecTest` (P3.3), `EnvironmentTest` (P7.2).
- **C-312** Failure split between `OcxToolException` and `OcxCommandException`. Proof: `ServiceRunTest` (P2.4), `FailureTest.toolAndOcxFailuresDiffer` (P7.3).
- **C-313** Offline: cold store exit 79 with a hint naming `ocxPull`; warm store succeeds. Proof: `ServiceRunTest` (P2.4), `OfflineTest` (P7.3).
- **C-314** Binary source order, download only on `ocxProvision`, sha256, proxy hint. Proof: `BinarySourceTest` (P2.3), `ProvisionTest.binarySourceAndHash` (P5.4).
- **C-315** Version refusal names source, subject, expected and found. Proof: `BinarySourceTest` (P2.3), `VersionTest.olderBinaryIsRefused` (P7.3).
- **C-316** Session typing: secrets, `OCX_BINARY_PIN`, `OCX_PROJECT`, `OCX_NO_PROJECT` refused. Proof: `ExtensionTest` (P1.3), `SessionTest.reservedNamesAreRefused` (P7.3).
- **C-317** Service API from a task action and a `noIsolation` worker in Java, Kotlin and Groovy; `OcxExec` without the plugin names `sh.ocx`. Proof: `CustomTaskTest` (P6.4), `ApplyTest.execWithoutPluginNamesIt` (P5.1).
- **C-318** `ocx.capture { }`: one value source per part read, no download, configuration cache reuse. Proof: `CaptureTest` (P4.2).
- **C-319** `ocx.environment(launcher)` rows verbatim. Proof: `EnvironmentValue` unit test (P4.1), `EnvironmentReportTest` (P4.3).
- **C-320** `ocxVerify` outcomes. Proof: `LifecycleTasksTest` (P3.2), `VerifyTest.lockCheckOutcomes` (P5.3).
- **C-321** `ocxLock`, `ocxPull`, `ocxProvision` untracked and implicit in nothing; `build` never writes the lock. Proof: `LifecycleTasksTest` (P3.2), `LifecycleTest.buildNeverWritesTheLock` (P5.3).
- **C-322** Cancellation as the R1 spike recorded. Proof: `CancelTest.cancelKillsTheTool` (P7.4).
- **C-323** Hints: slug first, category second; no decision on the message. Proof: `HintTableTest` (P2.1) and the SDK-ERR-01 grep (P8.1).
- **C-324** Public surface: only `sh.ocx.gradle`; japicmp clean; `Action<T>` blocks; no `Optional`; no overloads that differ only in a functional type. Proof: `ApiShapeTest` (CW.2 first, P8.1 final), `apiCompat`.
- **C-325** Coverage of the matrix. Proof: the deep tier of P8.3 and the scripts of the wave.

New in this track

- **C-350** Module build and dependency gate. `:ocx-gradle-plugin` declares `api(project(":ocx-sdk"))` and JSpecify as `compileOnly`; `verifyNoRuntimeDependencies` takes a named allowance input `allowedProjects` (default empty) and the plugin module allows exactly `:ocx-sdk`; any other module or project dependency, in `api`, `implementation` or `runtimeOnly`, still fails and is named. `validatePlugins` with `enableStricterValidation` stays green; `Automatic-Module-Name` stays `sh.ocx.gradle`; the jar and the Javadoc of the module cover both packages; this module has no coverage floor (the convention `ocx.coverage-floor` is applied by the library module only; JAVA-TEST-10, existing deviation row); `ocx.api-compat` is applied and compares `sh.ocx:ocx-gradle-plugin` against the key `ocx-gradle-plugin.api-baseline` of `gradle.properties` (empty today: the loud skip line), excluding the package `sh.ocx.gradle.internal` and the member of C-358. Check: `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:verifyNoRuntimeDependencies :ocx-gradle-plugin:validatePlugins :ocx-gradle-plugin:apiCompat` exits 0. Red: add `implementation(libs.jspecify)` or a second project dependency in a scratch copy; the gate names it. `gate_proof.py` replays the red (P8.2).
- **C-351** Published artifacts. `publishPluginToTestRepo` writes the plugin, its marker `sh.ocx:sh.ocx.gradle.plugin` and `sh.ocx:ocx-sdk` to `build/plugin-repo`. The Gradle module metadata of the plugin and of `ocx-sdk` has `org.gradle.jvm.version` 17 on `apiElements` and `runtimeElements` (the fixtures resolve `sh.ocx:ocx-sdk` on a Java 17 daemon, so a 25 there fails every fixture), and the plugin's lists exactly one dependency, `sh.ocx:ocx-sdk` at the plugin's version, in `apiElements` and `runtimeElements`; the POM lists it in compile scope and nothing else; the marker POM depends on the plugin; `ocx-sdk` has a `mavenJava` publication with group `sh.ocx`. `PublicationTest` reads those files. Check: `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:checkPublication` exits 0. Red: remove `java.targetCompatibility` from `ocx.java-conventions` in a scratch copy so the attribute reads 25; the test names the attribute and the module (`ocx-sdk` or the plugin).
- **C-352** Functional-test wiring. The source set `functionalTest` (Java, JUnit 6 through the BOM of the convention, `gradleTestKit()`, the module's main classes) exists; one Gradle `Test` task `functionalTest` runs it on the JDK named by the Gradle property `ocx.plugin.jdk` (17 default; 21, 25, 26 or `corretto-21`), excludes tag `deep` unless the property `ocx.plugin.tier` is `deep`, runs only the JUnit tag named by the property `ocx.plugin.tags` when it is set, is untracked, depends on `publishPluginToTestRepo`, and passes system properties `ocx.plugin.gradle`, `ocx.plugin.dist`, `ocx.test.repo`, `ocx.fixtures.dir`, `ocx.snippets.dir`, `ocx.testkit.dir` (under `build/`, a short path on Windows) and the environment variables `OCX_SDK_TEST_BINARY`, `OCX_SDK_TEST_PREVIOUS_BINARY`, `OCX_SDK_TEST_OCX_HOME` and `OCX_SDK_TEST_REGISTRY` when set. A functional test that needs a missing variable fails with a message naming it; it never falls back. `FunctionalSupport` is the one class that builds a `GradleRunner`. Check: `SupportSmokeTest` (CW.4). Red: unset `ocx.plugin.gradle`; the smoke test fails naming it.
- **C-353** Gradle matrix. `ocx-gradle-plugin/gradle-matrix.json` holds the floor `8.14.9`, the current `9.9.4` (equal to the wrapper), the newest patch of every 9.x minor from 9.0 to 9.8 with the JDK it runs on, the sha256 of every distribution zip, the highest JDK each line supports, and the rows per OS of design section 11 (Linux, macOS, Windows; each row is `<gradle> <jdk>` with optional markers `+11` and `tags=<tag>`; basic is the four pull-request rows including the configuration-cache legs on JDK 21; the scheduled release-candidate row is not built, see Out of Scope). `scripts/plugin_matrix.py` has `check` (offline: structure, floor and current, no 8.x line above the floor, no row pairing a line with a JDK above its maximum, current equals `gradle/wrapper/gradle-wrapper.properties`), `rows --os <name> --tier basic|deep` (prints one `<gradle> <jdk> [+11] [tags=<tag>]` row per line), `fetch` (takes the same selectors, downloads the zips named by the rows into `build/gradle-dists`, verifies sha256, idempotent, parallel-safe through a temp file and atomic move) and `refresh` (network; rewrites the file). Check: `python3 -m unittest scripts.tests.test_plugin_matrix`. Red: lower one JDK maximum so a row exceeds it; `check` names the row.
- **C-354** Package sources. `ocx.toml` gains no group: `jq` and `temurin-11` join `[group.test.tools]`, each with an exact `X.Y.Z` tag and no digest, and `task` stays in the default group of T1; `ocx.lock` is regenerated and records the digests (per platform, `[tool.platforms]`). The gate `task baseline:check` (C-005 of ocx-sh/conventions: group names are only `lint`, `test`, `build`, `docs`, `release`; every reference matches `^[^:\s]+:\d+\.\d+\.\d+([-+_][\w.+-]*)?$`) stays green after every step that edits `ocx.toml`; a script that needs a digest reads it from `ocx.lock`, never from `ocx.toml`. Nothing in this repository runs `ocx pull -g test` or `ocx exec -g test` (the five JDKs cannot compose); `scripts/gradle_run.py` accepts `--legs 11` (key `temurin-11` of `[group.test.tools]`, variable `JDK_TEMURIN_11`) and `--legs all` never includes it. `scripts/plugin_fixtures.py` has `warm` (for `jq` and `task`, read the host-platform digest from `ocx.lock` and run `ocx package pull -p <os/arch> <repository>@<digest>` into the plugin store; idempotent), `check` (every digest of every fixture `ocx.lock` is a platform digest of the `jq` or `task` entry of the repository `ocx.lock`) and `registry-run -- <cmd>` (starts the pinned `registry:2`, waits for `/v2/`, exports `OCX_SDK_TEST_REGISTRY` and `OCX_INSECURE_REGISTRIES`, removes the container on exit; a missing docker daemon fails with one line naming the docker install page). Check: `python3 -m unittest scripts.tests.test_plugin_fixtures scripts.tests.test_gradle_run`, and `ocx exec -- task baseline:check` exits 0 on the tree of the wave. Red: change one digest in a fixture lock; `check` names the fixture and the digest; write `jq = "ocx.sh/jqlang/jq:1.8.2@sha256:<hex>"` or a group `plugin-floor` into a scratch copy of `ocx.toml`; `baseline:check` names the line.
- **C-355** Driver and tasks. `scripts/plugin_run.py [--tier basic|deep] [--os linux|macos|windows (default: the host)] [--rows floor|current|<gradle version>|all] [--jdk <leg>] [--tests <pattern>]... [--shard i/n] [--no-registry] [--no-fetch]`: runs `fetch` and `warm` (unless `--no-fetch`), resolves the accepted binary and the refused one with `task test:binary BINDING=ocx` and `BINDING=ocx-previous` (T3 C-167), starts the registry on Linux when docker is present; when docker is absent it fails loudly if the environment variable `CI` is set and otherwise behaves as `--no-registry` and prints one line `registry tests skipped: docker not found`; then runs `python3 scripts/gradle_run.py --legs <jdk>[,11] :ocx-gradle-plugin:functionalTest -Pocx.plugin.gradle=<v> -Pocx.plugin.dist=<uri> -Pocx.plugin.jdk=<leg> -Pocx.plugin.tier=<tier> [-Pocx.plugin.tags=<tag>]` once per row of `plugin_matrix.py rows --os <os> --tier <tier>`, serially, and `scripts/junit_collect.py` at the end through a `defer`. The accepted-binary run takes the whole suite; the refused binary only sets `OCX_SDK_TEST_PREVIOUS_BINARY`, read by `VersionTest`. `taskfiles/plugin.taskfile.yml` has `plugin:dists`, `plugin:warm`, `plugin:matrix-check`, `plugin:matrix-refresh`, `plugin:functional` (basic), `plugin:functional-deep` and `plugin:check-publication`; bodies use `{{.PYTHON}}`. Check: `python3 -m unittest scripts.tests.test_plugin_run` (row composition, shard split, command lines, binding resolution over fake `task`). Red: `--rows 7.0` (not in the matrix) exits 1 with one line.
- **C-356** Fixtures, snippets and support. `FT/snippets/index.json` maps a key to a file and a language for every snippet of design sections 3 and 4 (`apply`, `binary-properties`, `project-mode`, `adhoc`, `session`, `exec-task`, `host-independent`, `capture`, `environment`, `custom-task`, `worker`, each in Kotlin and Groovy where the design shows both, and `custom-task` also in Java). `SnippetLibrary` reads the index and returns the text; `FixtureProject` copies a template from `FT/fixtures/<name>`, splices snippets verbatim into the build script (hoisting `import` lines to the top, deduplicated), renders `settings` with the `file://` repository and the local build cache directory, and returns a directory under `ocx.testkit.dir`. `SnippetKeysTest` fails on an index key with no file, a file with no key, and a `version "x"` literal that differs from the `version` of `gradle.properties`. `RecordingOcx` writes the recording script. `LocalRegistry` wraps `OCX_SDK_TEST_REGISTRY` and seeds a package. Check: `SnippetKeysTest`, `SupportSmokeTest`. Red: rename one snippet file; `SnippetKeysTest` names the key.
- **C-357** Cancellation record. `FT/resources/cancel/branch.properties` holds `interrupts=true` or `interrupts=false`, written by the R1 spike step P7.4 from an observed Tooling API run, never guessed; `CancelTest` asserts the branch of C-322 that the file names and fails when the file is absent. Red: flip the value; the test fails on the other branch.
- **C-358** Internal seam. `OcxService` has exactly one public member that names an internal type, `public OcxServiceState internalState()`, documented "Internal: for the plugin's own lifecycle tasks; not API". `ApiShapeTest.publicSurfaceRules` allows that one member and no other public member whose signature names a type of `sh.ocx.gradle.internal`; japicmp excludes it by name. Red: make a second member public in a scratch copy; the test names it.
- **C-359** Task wiring and records. `ci:lint` runs `plugin:matrix-check` and `plugin:check-publication` after its existing content; `ci:test` runs `plugin:functional` after `test:basic` (and after T3's `test:integration`); `ci:deep` runs `plugin:functional-deep` before `gates:prove`; `AGENTS.md` lists every task and script of this track with one line, and every backticked task name in it exists in `task --list-all`; `agentic/rules/java-library.md` carries one row per ADR deviation of this track, and `grimoire.lock` and the installed client copies follow it (`task grim:check` and `task lock:check` green); `CHANGELOG.md` has an Unreleased entry. Check: `python3 -m unittest scripts.tests.test_task_surface scripts.tests.test_agents_md scripts.tests.test_deviation_rule`; `ocx exec -- task verify` exits 0. Red: rename `plugin:functional`; `test_agents_md` fails.
- **C-360** Gate proofs. `scripts/gate_proof.py` gains two planted violations, replayed in a scratch copy: a second runtime dependency in `:ocx-gradle-plugin` (the dependency gate must name it) and a matrix row above a JDK maximum (`plugin:matrix-check` must fail). Check: `python3 -m unittest scripts.tests.test_gate_proof`; `ocx exec -- task gates:prove` exits 0 on Linux. Red: neutralise one gate; the proof fails naming it.

Library requirements traced (design section 13; each row names the step that uses it and the test that proves it; ADR 0001 and ADR 0002 own the library side)

| Id | Used by | Proven by |
|---|---|---|
| L-1 adopt-only discovery | P2.3 `BinarySource.adopt`; P4.2, P4.3 call it from a `ValueSource` | `BinarySourceTest` (P2.3), `CaptureTest` (P4.2) |
| L-2 explicit provision | P2.3 `provision()`; P3.2 `OcxProvisionTask` | `ProvisionTest.binarySourceAndHash` (P5.4) |
| L-3 handshake and refusal | P2.3 | `BinarySourceTest` (P2.3), `VersionTest.olderBinaryIsRefused` (P7.3) |
| L-4 global options | P2.2 | `ExecArgvTest` (P2.2), `ArgvTest` (P7.1) |
| L-5 session over generated names | P1.1, P1.3, P2.2 | `SettingClassesTest` (P1.1), `ExtensionTest` (P1.3), `ChildEnvironmentTest` (P2.2), `SessionTest` (P7.3), `EnvironmentTest` (P7.2) |
| L-6 argument objects | P2.2, P2.3, P4.3 | `ExecArgvTest` (P2.2), `EnvironmentReportTest` (P4.3), `VerifyTest` (P5.3) |
| L-7 streaming passthrough | P2.4 | `ServiceRunTest` (P2.4), `FailureTest` (P7.3) |
| L-8 typed decode and exit 88 | P2.3, P4.1, P4.3 | `VerifyTest.lockCheckOutcomes` (P5.3), `EnvironmentReportTest` (P4.3) |
| L-9 cancellation | P2.3 token, P2.4 | `ServiceRunTest` (P2.4), `CancelTest` (P7.4) |
| L-10 error model | P2.1, P2.2 | `HintTableTest` (P2.1), `FailureTest` (P7.3) |
| L-11 retry | P2.3 `RetryPolicy`, P2.4 | `ServiceRunTest.execIsNeverRetried` (P2.4); the retry schedule is the library's (ADR 0002) |
| L-12 stderr hook | P2.4 `withStderrHandler` | unverified: reading heuristic; a reviewer looks for the handler on every buffered call in `OcxServiceState` |
| L-13 one client from parallel tasks, no console writes | P2.4, P3.1 | `CustomTaskTest.parallelTasksShareOneService` (P6.4), the empty `System.out` and `System.err` assertion of `ServiceRunTest` (P2.4) |
| L-14 redacted argv rendering | P2.4 | `ExecArgvTest` (P2.2), the `--info` assertion of `ArgvTest` (P7.1) |
| L-15 packaging, plain plugin classpath | CW.1 | every TestKit run (the plugin loads from the file repository without `withPluginClasspath`), `PublicationTest` (P5.5), `ApiShapeTest` (no `Optional`) |

## User-Experience Scenarios

The ADR's scenarios S-301 to S-331 are carried unchanged. The test column is the test the ADR names; the step column says which step writes it.

| ID | Action | Expected outcome | Error cases |
|---|---|---|---|
| S-301 | `ApplyTest.applyIsInert`: `help --configuration-cache` on `kts-basic` with no ocx reachable (P5.1). | Success; no per-tool task; no process. | A started process or a per-tool task fails the test. |
| S-302 | `ApplyTest.serviceRegisteredOnce`: `build --info` on `kts-multi` (P5.1). | One `using ocx` line; lifecycle tasks only in the root. | A second line or a subproject lifecycle task fails the test. |
| S-303 | `ApplyTest.separateClassloaders`: a version in each subproject (P5.1). | Configuration fails naming the root `plugins` line. | A green build fails the test. |
| S-304 | `FloorTest.java11DaemonIsRefused`: 8.14.9 with a Temurin 11 daemon, `file://` repo (P5.2). | Resolution fails naming Java 17. | Deep only: needs Temurin 11, which the basic job does not install. |
| S-305 | `CacheTest.secondRunIsUpToDate`: the guide snippets verbatim, `pretty` twice, then clean and a third run (P6.1). | Compiles; second run `UP-TO-DATE`; after `clean` a `FROM-CACHE`. | A rerun on unchanged inputs fails the test. |
| S-306 | `CacheTest.relocatedCheckoutHitsCache`: copies at two paths, two `OCX_HOME`, one local cache (P6.2). | B is `FROM-CACHE`. | `SUCCESS` in B names the key part that differs. |
| S-307 | `CacheTest.lineEndingsDoNotMiss`: CRLF copy of `ocx.lock` (P6.1). | `FROM-CACHE`. | A rerun fails the test. |
| S-308 | `CacheTest.declarationEditsRerun`: lock, `[env]`, groups, `OCX_PATCHES`, snapshot content, `src/data.json` in turn (P6.2). | Each reruns. | An `UP-TO-DATE` after an edit names the edit. |
| S-309 | `CacheTest.transportChangesStayUpToDate`: `OCX_MIRRORS`, `OCX_HOME`, binary (P6.2). | `UP-TO-DATE`. | A rerun names the input. |
| S-310 | `AdHocTest.unpinnedIdentifierIsRefused` (P6.3). | Configuration fails naming the identifier and `ocx package inspect --resolve`. | A process started at configuration fails the test. |
| S-311 | `CacheTest.execIsNotCacheableByDefault` (P6.1). | B is not `FROM-CACHE` without `cacheIf`. | None beyond the assertion. |
| S-312 | `ConfigurationCacheTest.lockAndAmbientEditsKeepTheEntry`: four runs, lock edit before the third, `OCX_PATCHES` before the fourth, 8.14.9 and 9.9.4 (P6.3). | Reuse each time; rerun on the third and fourth. | A cache miss names the run. |
| S-313 | `ArgvTest.projectAndPackageArgv`: the recording ocx (P7.1). | Argv equals C-310. | A diff of the two argv lists names the first differing token. |
| S-314 | `EnvironmentTest.toolSeesOnlyDeclaredVariables` (P7.2). | Extra daemon variable absent; keys minus `OCX_BINARY_PIN` and `__OCX_*` equal the declared set. | The extra key is named. |
| S-315 | `FailureTest.toolAndOcxFailuresDiffer` (P7.3). | `OcxToolException` 3; `OcxCommandException` `command_not_found`; the output file clean. | A document in the output file fails the test. |
| S-316 | `OfflineTest.offlineReachesOcx` (P7.3). | Cold store: exit 79 and a hint naming `ocxPull`; warm store: success. | A missing hint fails the test. |
| S-317 | `ProvisionTest.binarySourceAndHash` (P5.4, Linux, deep). | Precedence holds; one download through the proxy; a mismatch fails first; bad proxy credentials name both knobs. | Skipped on macOS and Windows with a stated assumption. |
| S-318 | `VersionTest.olderBinaryIsRefused` (P7.3). | Fails before the tool; names source, subject, expected and found. | A tool that started fails the test. |
| S-319 | `SessionTest.reservedNamesAreRefused` (P7.3). | Configuration fails naming the setting. | A green build fails the test. |
| S-320 | `CustomTaskTest.launcherInCustomTask`: Java, Kotlin, Groovy and a worker variant (P6.4). | Success, then `UP-TO-DATE`. | A variant that fails names itself. |
| S-321 | `CaptureTest.captureFingerprintsTheOutput` (P4.2). | Reuse, reuse, then a miss; download mode names `ocxProvision`. | A miss on a stderr change fails the test. |
| S-322 | `CancelTest.cancelKillsTheTool` (P7.4). | The branch the spike recorded holds. | A missing record fails the test. |
| S-323 | `EnvironmentReportTest.rowsAreVerbatim` (P4.3). | Rows in report order; the `[env]` row has no package; no path field. | A reordered row names its key. |
| S-324 | `VerifyTest.lockCheckOutcomes` (P5.3). | Stale: 88 and a hint; missing: `lock_missing` hint; no `ocx.toml`: `NO-SOURCE`; green run twice: second `UP-TO-DATE`. | A wrong outcome names the variant. |
| S-325 | `LifecycleTest.buildNeverWritesTheLock` (P5.3). | Lock and mtime unchanged by `build`; `ocxPull` runs every time. | A changed mtime fails the test. |
| S-326 | `HintTableTest.slugThenCategory` (P2.1). | Slug hint; category fallback. | An unknown slug yields the category hint. |
| S-327 | `ApiShapeTest.publicSurfaceRules` (P8.1). | No break; no `Optional`; `Action` blocks; every value-source result type overrides `equals`. | The offending member is named. |
| S-328 | `LauncherKeyTest.hostIsAnInputUnlessOptedOut` (P1.2). | Host input present, then absent. | None beyond the assertion. |
| S-329 | The deep tier of P8.3, the job `verify-deep`. | Every leg of C-325 green. | A red leg names the row. |
| S-330 | `EnvironmentTest.passedPathAppends` (P7.2, Linux). | Fails, then succeeds; `environment("PATH", ...)` fails the configuration naming `passEnvironment`. | Skipped on macOS and Windows with a stated assumption. |
| S-331 | `ApplyTest.execWithoutPluginNamesIt` (P5.1). | Fails naming `sh.ocx`. | A generic validation message fails the test. |

## Interface changes

The Gradle DSL, the `sh.ocx.*` Gradle properties and the Java API for custom tasks are ADR 0003's `ic-dsl`, `ic-props` and `ic-java`; they are not restated. This plan adds the repository's task names, scripts and Gradle properties as new surfaces. No `ocx` command and no wire format changes.

::::interface-change[T5 task names]{#ic-t5-tasks surface=repo-tasks kind=added compat=compatible}
| Task | Meaning |
|---|---|
| `plugin:dists`, `plugin:warm` | Fetch the pinned Gradle distributions, pull the fixture tools into the plugin store |
| `plugin:matrix-check`, `plugin:matrix-refresh` | Offline matrix check, network refresh of the pinned lines |
| `plugin:functional`, `plugin:functional-deep` | Basic tier (8.14.9 and 9.9.4 on Temurin 17) and the deep matrix of the OS |
| `plugin:check-publication` | Published marker, POM and module metadata of the plugin |

:::example[Run one functional test class on the current Gradle]{#ex-t5-run mode=pseudo shape=cli}
```console
$ python3 scripts/plugin_run.py --tier basic --rows current --tests 'sh.ocx.gradle.cache.CacheTest'
<fetches 9.9.4 once, warms the fixture store once, runs the class on Temurin 17; exit 0>
```
:::
::::

:::evidence[Task surface is checked by the task-surface test]{#ev-t5-tasks level=black-box source=planned result=not-run covers=ic-t5-tasks step=P8.1}
Test: task_list_all_names_every_t5_task
Step P8.1 extends T1's `scripts/tests/test_task_surface.py` and `test_agents_md.py`.
:::

::::interface-change[T5 Gradle properties and environment]{#ic-t5-props surface=repo-config kind=added compat=compatible}
| Name | Where | Meaning |
|---|---|---|
| `ocx.plugin.jdk`, `ocx.plugin.gradle`, `ocx.plugin.dist`, `ocx.plugin.tier`, `ocx.plugin.tags` | Gradle properties set by `plugin_run.py` | JDK leg, Gradle version, distribution URI, `basic` or `deep`, optional JUnit tag that restricts the run |
| `ocx-gradle-plugin.api-baseline` | `gradle.properties` | Release baseline for japicmp; empty until the first release |
| `OCX_SDK_TEST_BINARY`, `OCX_SDK_TEST_PREVIOUS_BINARY`, `OCX_SDK_TEST_OCX_HOME`, `OCX_SDK_TEST_REGISTRY` | environment, set by the driver | Accepted binary, refused binary, warm store, local registry |
| `OCX_PLUGIN_HOME` | environment | Overrides the store `build/plugin-ocx-home` (a short path on Windows) |

:::example[Matrix rows of the Linux deep tier]{#ex-t5-rows mode=pseudo shape=cli}
```console
$ python3 scripts/plugin_matrix.py rows --os linux --tier deep
8.14.9 17
8.14.9 21
9.0.x 17
...
9.9.4 17
9.9.4 21
9.9.4 25
9.9.4 26
9.9.4 corretto-21
8.14.9 17 +11 tags=floor
```
:::
::::

:::evidence[Matrix rows are covered by script tests]{#ev-t5-rows level=unit source=planned result=not-run covers=ic-t5-props step=CW.3}
Test: rows_for_linux_deep_match_design_section_11
Step CW.3 writes it over a fixture `gradle-matrix.json`; it also pins the basic rows and the macOS and Windows rows.
:::

:::not-verified{#nv-1}
- No plugin code exists yet beyond T1's placeholder; every example in ADR 0003 is a sketch until CW.2 compiles the stubs, CW.4 resolves the plugin from the file repository and P5.1 applies it.
- Whether Gradle interrupts a task thread on build cancellation is undocumented; step P7.4 records it and C-357 pins it.
- The mapped launcher provider keeps the configuration cache when an ambient `OCX_*` changes: S-312 proves it on 8.14.9 and 9.9.4, because the launcher provider reads no environment.
- The exact generated method names of `Ocx` for `env`, `package env`, `lock`, `pull`, `exec` and `packageExec` are read from the committed tree by the builder; this plan names them by the design, not by compilation.
- The Windows legs of the deep tier and the macOS legs run only on CI or, for Windows, through step P8.3's local Windows run. If no Windows host is available, P8.3 records the leg as not run.
:::

## Parallelization

The contract wave runs first and every pipeline runs after it. P1 to P3 are disjoint main-source pipelines in wave 1. P4 to P7 are disjoint test pipelines in wave 2: they need the plugin applied, a launcher and the service. P8 owns every composing file and runs in wave 3. A pipeline never edits a contract-wave file outside its declared set, never a generated file, and never a dependency declaration, lock file or verification file.

| Pipeline | Scope | Expected Files | Wave | Depends on | Marks | Status |
|----------|-------|----------------|------|------------|-------|--------|
| P1 | Covers C-304, C-306, C-316, S-328 | `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxExtension.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/LauncherImpl.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/LauncherFactory.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/SettingClasses.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/DefaultSession.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/ExtensionTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/LauncherKeyTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/LauncherFactoryTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/SettingClassesTest.java`, `.agents/plans/t5_generator_findings/p1.md` | 1 | — | | merged |
| P2 | Covers C-310, C-311, C-312, C-313, C-314, C-315, C-322, C-323, S-326 | `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxService.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxToolException.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxCommandException.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxServiceState.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/BinarySource.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ExecRunner.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/HintTable.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/DefaultExecSpec.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ExecResultValue.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/HintTableTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/ExecArgvTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/ChildEnvironmentTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/ExecResultValueTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/service/**`, `.agents/plans/t5_generator_findings/p2.md` | 1 | — | hard | merged |
| P3 | Covers C-301, C-302, C-308, C-311, C-317, C-320, C-321 | `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxPlugin.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxExec.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ServiceRegistration.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxVerifyTask.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxLockTask.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxPullTask.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxProvisionTask.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/OcxPluginTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/OcxExecTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/LifecycleTasksTest.java`, `.agents/plans/t5_generator_findings/p3.md` | 1 | — | | merged |
| P4 | Covers C-309, C-318, C-319, S-321, S-323 | `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/CaptureValueSource.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/EnvironmentValueSource.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/CapturedBytes.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/EnvironmentValue.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ConfigTime.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/ValueResultEqualsTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/capture/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-capture/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/groovy-capture/**`, `.agents/plans/t5_generator_findings/p4.md` | 2 | P1, P2, P3 | hard | merged |
| P5 | Covers C-301, C-302, C-303, C-314, C-317, C-320, C-321, C-351, S-301, S-302, S-303, S-304, S-317, S-324, S-325, S-331 | `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/apply/**`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/lifecycle/**`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/provision/**`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/publication/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-convention/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-lifecycle/**`, `.agents/plans/t5_generator_findings/p5.md` | 2 | P1, P2, P3 | | merged |
| P6 | Covers C-304, C-305, C-306, C-307, C-308, C-309, C-317, S-305, S-306, S-307, S-308, S-309, S-310, S-311, S-312, S-320 | `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/cache/**`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/custom/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-custom/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/groovy-custom/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/java-custom/**`, `.agents/plans/t5_generator_findings/p6.md` | 2 | P1, P2, P3 | | merged |
| P7 | Covers C-310, C-311, C-312, C-313, C-315, C-316, C-322, S-313, S-314, S-315, S-316, S-318, S-319, S-322, S-330 | `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/**`, `ocx-gradle-plugin/src/functionalTest/resources/cancel/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/sh-tool/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-cancel/**`, `.agents/plans/t5_generator_findings/p7.md` | 2 | P1, P2, P3 | | merged |
| P8 | Covers C-323, C-324, C-325, C-350, C-351, C-352, C-353, C-354, C-355, C-356, C-357, C-358, C-359, C-360, S-327, S-329 | `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/ApiShapeTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/diagnostics/**`, `taskfile.yml`, `taskfiles/plugin.taskfile.yml`, `AGENTS.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `grimoire.lock`, `.claude/rules/java-library.md`, `.opencode/rules/java-library.md`, `scripts/gate_proof.py`, `scripts/tests/test_gate_proof.py`, `scripts/tests/test_task_surface.py`, `scripts/tests/test_agents_md.py`, `build-logic/src/main/kotlin/ocx.plugin-functional.gradle.kts`, `.agents/plans/t5_generator_findings/p8.md` | 3 | P4, P5, P6, P7 | | merged |

The contract wave builds C-350 to C-358 and the stubs, helpers and fixtures every pipeline needs; P8 re-verifies them in its integration steps, which is why they sit in P8's Scope. The ADR contracts C-304 to C-322 appear in the Scope of the pipeline that implements them and in the pipelines whose tests prove them through Gradle.

```mermaid
graph TD
    accTitle: Pipeline waves of T5
    accDescr: The contract wave runs first. Pipelines P1 to P3 run in parallel in wave 1. Pipelines P4 to P7 run in parallel in wave 2 once the plugin applies. P8 integrates in wave 3.
    CW["Contract wave CW: build wiring, stubs, support, fixtures, scripts, locks"]
    subgraph W1["Wave 1 - parallel"]
        P1["P1 launcher model and extension"]
        P2["P2 run engine and service"]
        P3["P3 apply, lifecycle tasks, OcxExec"]
    end
    subgraph W2["Wave 2 - parallel"]
        P4["P4 capture and environment"]
        P5["P5 apply, floor, lifecycle, provision, publication tests"]
        P6["P6 cache and custom task tests"]
        P7["P7 run, failure, cancel tests"]
    end
    subgraph W3["Wave 3"]
        P8["P8 integration"]
    end
    CW --> P1
    CW --> P2
    CW --> P3
    P1 --> P4
    P2 --> P4
    P3 --> P4
    P1 --> P5
    P2 --> P5
    P3 --> P5
    P1 --> P6
    P2 --> P6
    P3 --> P6
    P1 --> P7
    P2 --> P7
    P3 --> P7
    P4 --> P8
    P5 --> P8
    P6 --> P8
    P7 --> P8
```

**Declared ownership of wave-created files.** The wave creates every main-source file as a stub, so a pipeline starts from a compiling tree. Each stub body is `throw new UnsupportedOperationException("not implemented: P<n>")`. The wave completes and freezes the public interfaces that carry no body (`OcxLauncher`, `OcxToolSpec`, `OcxSession`, `OcxExecSpec`, `OcxExecResult`, `OcxCaptureSpec`, `OcxCapture`, `OcxEnvironment`) and the two helpers `EnvRules` and `LineLogStream`; a defect in a frozen file returns `blocked: wave` and the orchestrator reopens the wave step. A wave-2 pipeline that finds a defect in a file of P1 to P3 returns `blocked: <owner pipeline> <file>` for that part and finishes the rest; the orchestrator reopens the owner, and the defect is never a finding file entry (those are for `ocx-sdk`) and is never patched in the finder's own files. The two delegating methods `capture` and `environment` of `OcxExtension` call `ConfigTime` and belong to P1's file but not to P1's work: P1 keeps them byte for byte.

**Critical path:** CW, P2, P7, P8. P2 is the widest pipeline; P7 holds the cancellation spike and the registry test (S-330); P8 runs the full deep tier.

**Shippable after wave:** 3. After wave 1 the plugin applies, runs a tool and fails correctly but has no functional proof; after wave 2 every scenario is proven on the basic tier; P8 adds the deep matrix and the gates.

**Parallelization justification:** none needed; the splits are the file-disjoint ones the stub signatures allow. TestKit forks daemons and the deep tier forks many; the orchestrator keeps the width of wave 2 at most three and starts P7 and P6 first.

## Implementation Steps

> **Contract-first TDD:** the contract wave commits stubs, support classes, scripts and wiring that the pipelines share. Inside each step the work is Specify then Implement: write the tests the step covers from the design, watch the named red once, then implement. A step runs the tests it wrote or touched once, with the narrowest command, never `task verify`. Unit tests: `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:test --tests '<class>'`. Functional tests: `python3 scripts/plugin_run.py --tier basic --rows current --tests '<class>'` (add `--rows floor` once where a step says so). A "red proof" means: change one expected value or one input, see the named failure, revert. The run's two full gates are the integration gate (P8.3) and the release gate (`/hex-finalize`).
>
> **Rule G, in every step:** the builder never edits, regenerates or works around a file under `ocx-sdk/src/generated`, and edits no file of `ocx-sdk` at all. A library defect is recorded in the pipeline's findings file (block format in Technical Approach), and the step returns `blocked` for that part only.
>
> **Dependencies in every step:** a builder never edits a dependency declaration, a lock file, `gradle/verification-metadata.xml`, `ocx.toml` or `ocx.lock`. A step that needs one the wave did not add returns `infeasible`. The one exception is P8.2, which regenerates `grimoire.lock` and the installed client copies after it edits `agentic/rules/java-library.md` (a path source of `grimoire.toml`).
>
> **No step pushes, opens a pull request, publishes or tags.** Builders commit locally. Names of generated library types follow `design_generated_java_layer.md`; the exact method names are read from `ocx-sdk/src/generated/java`.

### Contract wave

One serial chain, because the build wiring, the stubs and the support classes are the seams every pipeline needs. Findings of the wave go to `FINDINGS/contract_wave.md`.

- [ ] **CW.1 Build wiring, convention plugins, gate allowance, locks**
  - Goal: the module compiles with its library dependency and has every Gradle task the pipelines call.
  - Files: `ocx-gradle-plugin/build.gradle.kts`, `ocx-sdk/build.gradle.kts` (add the `ocx.test-repo` convention only), `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts` (the `targetCompatibility` line only), `build-logic/src/main/kotlin/ocx.dependency-gate.gradle.kts`, `build-logic/src/main/kotlin/ocx.plugin-functional.gradle.kts`, `build-logic/src/main/kotlin/ocx.test-repo.gradle.kts`, `build-logic/src/main/kotlin/ocx.api-compat.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `ocx-gradle-plugin/gradle.lockfile`, `ocx-sdk/gradle.lockfile`, `gradle/verification-metadata.xml`, `gradle/verification-keyring.keys`, `.agents/plans/t5_generator_findings/contract_wave.md`
  - Covers: C-350, C-351, C-352
  - Details: (1) `api(project(":ocx-sdk"))`; keep `compileOnly(libs.jspecify)`. Read `ocx.dependency-gate.gradle.kts` as it stands when the wave runs (another change may have touched it). Give `verifyNoRuntimeDependencies` two inputs, `allowedProjects` (a `SetProperty<String>` of project paths, default empty) and `allowedUnclassified` (a `SetProperty<String>` of the gate's own `unclassified <type>` names, default empty), that remove the named entries from the declared and resolved sets, and set them in the plugin build only: `:ocx-sdk`, and exactly the unclassified entries that `java-gradle-plugin` adds (`gradleApi()` and `localGroovy()`), found by running the gate once, listed in the commit body. (2) `java.targetCompatibility` 17 set once in `ocx.java-conventions` (the `java { }` block, next to the toolchain), so both `:ocx-sdk` and the plugin publish `org.gradle.jvm.version` 17 (`options.release` alone leaves the attribute at the toolchain's 25); `PublicationTest` of P5.5 asserts it for both modules, so state the choice in the commit body. The file is under `build-logic/`, which needs the owner's review (`.github/CODEOWNERS`). (3) Convention `ocx.test-repo` applies `maven-publish`, adds a Maven repository named `testRepo` at `<root>/build/plugin-repo`, and, in a project that does not apply `java-gradle-plugin`, registers a `mavenJava` publication from `components["java"]` with group `sh.ocx` and the project name as artifact id (`java-gradle-plugin` supplies the plugin's own publications and markers). The task `publishAllPublicationsToTestRepoRepository` then exists on both modules; apply the convention to `:ocx-sdk` (one line) and to the plugin. T7 reuses the `ocx-sdk` publication for Maven Central. `ocx-sdk` has no publishing today (`maven-publish` appears in no build file). (4) Convention `ocx.plugin-functional` (applied by the plugin build) creates the source set `functionalTest` with `gradlePlugin.testSourceSets`, the JUnit BOM and launcher dependencies as the java convention does (read the catalog by name), the Test task `functionalTest`, the task `checkPublication` (a Test task over tag `publication` and no TestKit or binary), the task `publishPluginToTestRepo` (depends on `publishAllPublicationsToTestRepoRepository` of both modules by path string), and every property of C-352. The JDK launcher comes from the property `ocx.plugin.jdk` through a vendor map (`17`, `21`, `25`, `26` Temurin; `corretto-21` Amazon), decided at configuration time, with no `onlyIf`, `enabled = false` or `ignoreFailures`. `doNotTrackState` with a reason. JaCoCo is off for the functional task. (5) Confirm that the plugin build does not apply `ocx.coverage-floor` and that `check` of the module has no coverage task; if the convention still sits in `ocx.java-conventions`, move it as the library module's own, with a comment naming JAVA-TEST-10. (6) `ocx.api-compat` (T3): if it is not already keyed by the project name, read the baseline key as `<project.name>.api-baseline`, take the coordinate as `<group>:<project.name>`, and add an `excludes` list; `:ocx-sdk` behaviour stays byte-identical. Apply it to the plugin, exclude `sh.ocx.gradle.internal` and the `internalState` member. Add the empty key `ocx-gradle-plugin.api-baseline=` to `gradle.properties`. (7) Root `build.gradle.kts`: exclude `**/src/functionalTest/fixtures/**` from the Spotless Java target (fixtures hold verbatim snippets and a Java `build-logic`); the `kotlinGradle` target names locations and does not reach the fixtures, which a check in the step confirms. (8) Run `task gradle:lock`, review every new `origin="Generated by Gradle"` and `ignored-key` entry and justify each in the commit body as T1 does, rerun and see no lock file change.
  - Acceptance: `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:compileJava :ocx-gradle-plugin:verifyNoRuntimeDependencies :ocx-gradle-plugin:validatePlugins :ocx-gradle-plugin:apiCompat :ocx-sdk:publishAllPublicationsToTestRepoRepository :ocx-gradle-plugin:publishPluginToTestRepo` exits 0 (`apiCompat` prints the loud skip line), and `build/plugin-repo` holds `sh/ocx/ocx-sdk/<version>/ocx-sdk-<version>.module` naming `org.gradle.jvm.version` 17; other `ocx-sdk` tasks unchanged. Red: add `implementation(libs.jspecify)` in a scratch copy of the plugin build and see the gate name `implementation:org.jspecify:jspecify`; add `api(project(":ocx-gradle-plugin"))` to `:ocx-sdk` scratch and see a name; discard both.
- [ ] **CW.2 Stubs, frozen interfaces and shared helpers**
  - Goal: every public and internal type of design section 2 exists with its final signature, so the pipelines compile against each other.
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/**` (all types of design sections 2.1 to 2.8, `package-info.java` with `@NullMarked` in `sh.ocx.gradle` and `sh.ocx.gradle.internal`), `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/ApiShapeTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/EnvRulesTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/LineLogStreamTest.java`, `.agents/plans/t5_generator_findings/contract_wave.md`
  - Covers: C-324, C-358
  - Details: copy the signatures of design sections 2.1 to 2.8 exactly; the one addition is the C-358 member `public OcxServiceState internalState()` on `OcxService`. Public interfaces and helpers are complete and frozen (see the Parallelization note); classes with behaviour are stubs that throw `UnsupportedOperationException("not implemented: P<n>")`, `<n>` naming the owner of the file. Internal signatures fixed here: `OcxServiceState` has `Ocx client(OcxLauncherView)`, `OcxExecResult exec(OcxLauncher, Action<? super OcxExecSpec>, @Nullable String taskPath)`, `OcxEnvironment environment(OcxLauncher)`, `void lockCheck(File projectFile)`, `void lock(File projectFile)`, `void pull(File projectFile, List<String> groups)`, `Path provision()`, `void cancelAll()`; `LauncherFactory` has `OcxLauncher viewOf(Provider<OcxLauncher>)` for the ambient-free view and refuses a provider the extension did not create; `ConfigTime` has `static OcxCapture capture(OcxExtension, Action<? super OcxCaptureSpec>)` and `static Provider<OcxEnvironment> environment(OcxExtension, Provider<OcxLauncher>)`; `OcxExtension.capture` and `environment` are one-line delegations to them. The P2 to P4 seam is frozen here too: `OcxService.NAME` (the service name constant) and `OcxService.Parameters` (an abstract interface with `Property<String> getBinary()`, `Property<Boolean> getDownload()`, `Property<Boolean> getOffline()` and `DirectoryProperty getCacheDir()`; P3 registers the service from it); `BinarySource` has `static Found adopt(@Nullable String explicitPath, @Nullable String pinEnv, @Nullable Path cacheDir)` (adopt-only: no network, no hashing, no service, callable from a `ValueSource`; it reads `PATH` itself through the library) and `static Ocx clientFor(Found)`; `ExecRunner` has `static BufferedRun buffered(Ocx client, OcxLauncherView launcher, ExecInputs inputs)` returning `BufferedRun` (stdout bytes, stderr bytes, exit value; the buffered `exec` or `packageExec`, used by `capture`) and `static ExecResultValue streamed(Ocx client, OcxLauncherView launcher, DefaultExecSpec spec, CancelToken token)` (used by the service), with `ExecInputs` the immutable argv, environment and pass-name carrier both are built from; `ExecResultValue` is a final `Serializable` value class with `int exitValue()` (its `equals` and `hashCode` bodies are P2's, tested in `ExecResultValueTest`). `EnvRules` is complete: refuses a name that starts with `OCX_`, refuses `PATH` in an `environment` map, and returns the Windows base set `TEMP`, `TMP`, `PATHEXT`, `USERPROFILE`, `ComSpec`; `LineLogStream` is a line-buffering `OutputStream` over a Gradle `Logger` and a `LogLevel`. `ApiShapeTest.publicSurfaceRules` is written now over the compiled classes of `sh.ocx.gradle` and runs green on the stubs: no `Optional` in any public signature, every DSL block parameter is `Action<? super T>`, no two public methods of one name and arity that differ only in functional-interface types, no public member naming a type of `sh.ocx.gradle.internal` except C-358, every public class either final, abstract (Gradle managed types) or an interface. P8.1 extends it with the value-result `equals` rule.
  - Acceptance: `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:lint :ocx-gradle-plugin:test --tests 'sh.ocx.gradle.ApiShapeTest' --tests 'sh.ocx.gradle.internal.EnvRulesTest' --tests 'sh.ocx.gradle.internal.LineLogStreamTest'` exits 0 (`OcxPluginTest` of T1 still passes: the stub `OcxPlugin.apply` keeps T1's empty body until P3, which is why the wave's `SupportSmokeTest` applies the extension-free `kts-smoke` fixture). Red: add a public method with an `Optional` parameter to a scratch copy; `ApiShapeTest` names it.
- [ ] **CW.3 Matrix, tool groups, scripts, tasks**
  - Goal: the matrix, the package sources, the driver and the tasks exist and are tested, before any fixture needs them (CW.4 consumes the `jq` and `task` digests of `ocx.lock` and runs the driver).
  - Files: `ocx-gradle-plugin/gradle-matrix.json`, `scripts/plugin_matrix.py`, `scripts/plugin_fixtures.py`, `scripts/plugin_run.py`, `scripts/gradle_run.py`, `scripts/tests/test_plugin_matrix.py`, `scripts/tests/test_plugin_fixtures.py`, `scripts/tests/test_plugin_run.py`, `scripts/tests/test_gradle_run.py`, `scripts/tests/fixtures/plugin/**`, `taskfiles/plugin.taskfile.yml`, `taskfile.yml` (add the include only), `ocx.toml`, `ocx.lock`, `.agents/plans/t5_generator_findings/contract_wave.md`
  - Covers: C-353, C-354, C-355
  - Details: `ocx.toml` gains two tools in the existing `[group.test.tools]` and no group: `jq = "ocx.sh/jqlang/jq:<newest 1.8.x, exact X.Y.Z>"` and `temurin-11 = "ocx.sh/adoptium/temurin:<newest 11.0.x>"`, with no digest; `task` stays as T1 put it. Run `ocx lock`; `ocx.lock` then holds the digests (the `jq` entry's `[tool.platforms]` table), and `ocx exec -- task baseline:check` must exit 0 (C-354). `gradle_run.py` resolves `temurin-11` from the test group like the other legs, only when `--legs` names `11` (one `ocx --format json package env <ref>` call, variable `JDK_TEMURIN_11`), and `--legs all` excludes that key explicitly; extend its tests. `plugin_fixtures.py warm` takes the host-platform digest of `jq` and `task` from `ocx.lock` and runs `ocx package pull -p <os/arch> <repository>@<digest>` with the plugin store as `OCX_HOME`; it never reads a digest from `ocx.toml` and never runs `ocx pull -g test`. `gradle-matrix.json` is written by `plugin_matrix.py refresh` (network): the newest patch of 8.14 (8.14.9 as the ADR fixes) and of every 9.x minor 9.0 to 9.8, 9.9.4, with sha256 from the version service, the highest JDK per line from the Gradle compatibility page of that version (looked up per line, not guessed), and the rows per OS of design section 11. The rows are those of design section 11, each a Gradle version, a JDK leg and optional markers `+11` (the Temurin 11 leg) and `tags=<tag>` (the driver passes `-Pocx.plugin.tags=<tag>`, which restricts the run to that JUnit tag): basic (the pull-request job, Linux) is `8.14.9 17`, `9.9.4 17`, `8.14.9 21 tags=configuration-cache` and `9.9.4 21 tags=configuration-cache`; Linux deep is every row of the table (`8.14.9` on 17 and 21, the newest patch of each 9.0 to 9.8 on 17, `9.9.4` on 17, 21, 25, 26, `9.9.4 corretto-21`, and `8.14.9 17+11 tags=floor` for `FloorTest`); macOS deep is `8.14.9 17` and `9.9.4 21`; Windows deep is `8.14.9 17`, `9.9.4 21` and `8.14.9 21 tags=configuration-cache`. No macOS configuration-cache row exists (the table says no). The scheduled release-candidate row of the table (GRADLE-PLUG-13) is not built: see Out of Scope. `plugin_matrix.py rows --os <name> --tier basic|deep` prints those rows, and `fetch` takes the same two selectors. `plugin_fixtures.py` and `plugin_run.py` follow C-354 and C-355; `plugin_run.py` parses its arguments and builds its command lines in pure functions that the tests cover, detects the host OS for `--os` when it is not given, resolves bindings by calling `task test:binary BINDING=<name>`, and never starts a registry itself except through `plugin_fixtures.py registry-run`. Task bodies use `{{.PYTHON}}`, never a `python3` literal (T1 C-033). Tests use fixtures and temp trees only: matrix `check` red cases (row above a JDK maximum, floor missing, current not the wrapper's), `rows` for each OS and tier (this is the evidence `ev-t5-rows`), shard splitting, fetch with a local `http.server` and a hash mismatch, fixture-lock check, `registry-run` with a fake `docker` on `PATH`, the docker policy (absent docker: fail under `CI`, degrade to `--no-registry` otherwise), the one-line failures.
  - Acceptance: `python3 -m unittest scripts.tests.test_plugin_matrix scripts.tests.test_plugin_fixtures scripts.tests.test_plugin_run scripts.tests.test_gradle_run` exits 0; `ocx exec -- task baseline:check` exits 0 after the edit of `ocx.toml`; `task plugin:matrix-check` exits 0; `python3 scripts/plugin_matrix.py fetch --os linux --tier basic` and `python3 scripts/plugin_fixtures.py warm` exit 0 (the first network use of the track). The end-to-end driver run is CW.4's acceptance. Red proofs of C-353 and C-354 in the commit body.
- [ ] **CW.4 Functional support, shared fixtures, snippets, smoke test**
  - Goal: a test can generate a fixture project, resolve the plugin from the file repository and run a Gradle version row.
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/support/**`, `ocx-gradle-plugin/src/functionalTest/resources/junit-platform.properties`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-smoke/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-basic/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/groovy-basic/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-multi/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/groovy-multi/**`, `ocx-gradle-plugin/src/functionalTest/snippets/**`, `.agents/plans/t5_generator_findings/contract_wave.md`
  - Covers: C-352, C-356
  - Details: `FunctionalSupport` is the one place that builds a `GradleRunner`: `withGradleDistribution(URI of ocx.plugin.dist)`, `withTestKitDir` under `ocx.testkit.dir`, the environment map (`OCX_HOME` from `OCX_SDK_TEST_OCX_HOME`, plus the caller's additions), always `--offline`, `-Psh.ocx.binary=<OCX_SDK_TEST_BINARY>`, `-Dorg.gradle.caching.local.directory`-free (the fixture settings own the cache directory), and a missing required variable fails naming it. It exposes `build()`, `buildAndFail()`, outcome helpers (`outcomeOf(task)`, `assertUpToDate`, `assertFromCache`, `assertExecuted`) and a `tier` guard. Assertions use only `BuildResult`, outcomes and files (GRADLE-PLUG-15). `FixtureProject` copies `FT/fixtures/<name>` into a directory under `ocx.testkit.dir`, splices the snippets named in a template marker `//@snippet <key>` (hoisting imports), writes `settings.gradle(.kts)` with `pluginManagement { repositories { maven { url = uri(<ocx.test.repo>) } } }`, the local build cache directory and `include` lines. `kts-smoke` is the minimal fixture of the wave: `settings` and a build script that holds only the `apply` snippet (the plugins block with the plugin id and version), no `ocx { }` block and no `OcxExec`, because the wave's `OcxPlugin.apply` is still T1's empty body (CW.2) and has no extension. `kts-basic` and `groovy-basic` hold `settings`, a build script built from snippets `apply`, `project-mode`, `exec-task` and `adhoc`, plus tasks `pretty`, `prettyAdHoc`, `printEnv`, an `ocx.toml` with `jq` by digest in the default group, `task` by digest as a second tool in the group `extra` (so P6.2 can edit the groups and the bindings of a launcher) and one `[env]` row, a committed `ocx.lock` for linux/amd64, linux/arm64, darwin/arm64 and windows/amd64 (generated once with `ocx lock`; the digests are the platform digests of the `jq` and `task` entries that CW.3 recorded in the repository `ocx.lock`), and `src/data.json`. `kts-basic` runs only after P3 has landed: it compiles against the extension. `kts-multi` and `groovy-multi` hold a root plus `a` and `b`, all applying `sh.ocx`, the version in the root only. `SnippetLibrary` and `FT/snippets/index.json` hold the snippets of design sections 3 and 4 verbatim, with `//` or `#` free headers (the index carries the metadata, never the file). `RecordingOcx` writes a `sh` script that appends `"$@"` as one line to a log file and then `exec`s the real binary. `LocalRegistry` reads `OCX_SDK_TEST_REGISTRY`, builds one `sh`-calling package with `ocx package create -p any` and pushes it (`ocx package push`), returning the identifier. `SnippetKeysTest` (no Gradle run: it also renders `kts-basic` and `groovy-basic` with `FixtureProject` and asserts that each script text contains each of its snippets verbatim) and `SupportSmokeTest` (applies `kts-smoke` from the file repository on the current row and runs `help`; this passes with T1's empty `OcxPlugin.apply`) are green in the wave. No `FloorTest`, no registry call and no tool run is in the wave.
  - Acceptance: `python3 scripts/plugin_run.py --tier basic --rows floor --tests 'sh.ocx.gradle.support.*'` and the same with `--rows current` exit 0 (CW.3 has landed: the first run fetches 8.14.9, warms the store and runs the support tests). Red: rename one snippet file; `SnippetKeysTest` names the key; revert.
- [ ] **CW.5 Contract-wave check**
  - Goal: the wave is a clean base.
  - Files: `.agents/plans/t5_generator_findings/contract_wave.md`
  - Covers: C-350, C-352
  - Details: run, once, `ocx exec -- task scripts:test`, `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:lint :ocx-sdk:lint`, and `git status --porcelain` (empty). Confirm that no lock file changes when `task gradle:lock` is rerun. Time one basic row (`python3 scripts/plugin_run.py --tier basic --rows current --tests 'sh.ocx.gradle.support.*'`, warm) and write the wall-clock seconds in the commit body as the first data point of the basic-tier budget (P8.3). The findings file holds `No findings.` or the open blocks. This step returns `blocked` only for a finding that a library change must close.

Check: the contract wave ends with `git status --porcelain` empty, `ocx exec -- task ci:lint` green apart from the tasks that P8 wires, and `FINDINGS/contract_wave.md` free of `## Finding` headings.

### Pipeline steps

Every pipeline starts from the wave's tip (wave 2 from the tips of its dependencies). Every step ends with its tests run once, the findings file updated, and `git diff --name-only <start>..HEAD -- ocx-sdk` empty.

#### P1 Launcher model and extension

Findings file: `FINDINGS/p1.md`. Implements design sections 2.2, 2.3 and 7. All tests are unit tests (`ProjectBuilder`, reflection); no binary and no process.

- [ ] **Step P1.1:** Setting classes
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/SettingClasses.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/SettingClassesTest.java`, `.agents/plans/t5_generator_findings/p1.md`
  - Covers: C-304
  - Details: first write `SettingClassesTest.everyPublicNameHasOneClass` from design section 7: over `PublicEnv.all()` (57 rows today) every public name outside the Result list matches exactly one explicit row of Secret, Owned or Transport; the Result list holds only `OCX_PATCHES`, `OCX_CONFIG`, `OCX_NO_CONFIG`, `OCX_MANAGED_CONFIG`, `OCX_NO_CONFIG_REFRESH`, `OCX_ALLOW_YANKED`, `OCX_NO_CODESIGN`, `OCX_LAZY_REPORT`; `OCX_PATCH_SNAPSHOT` is the Result-file class; a filled pattern name classifies by `PublicEnv.isSecret(String)` first (`OCX_AUTH_GHCR_IO_TOKEN` secret, `OCX_AUTH_GHCR_IO_USER` and `OCX_AUTH_GHCR_IO_TYPE` transport); every `OCX_INSTALL_*` name is transport; an unknown `OCX_*` name is a result setting. Derive the secret set from the generated `isSecret()`, never a hand list. Then `SettingClasses` keyed by the generated `EnvName` constants, with `classify(String)` returning an enum. Red: move one name between classes in the test; it names the name.
- [ ] **Step P1.2:** Launcher value, factory, key
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/LauncherImpl.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/LauncherFactory.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/LauncherKeyTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/LauncherFactoryTest.java`, `.agents/plans/t5_generator_findings/p1.md`
  - Covers: C-304, C-306, S-328
  - Details: `LauncherImpl` is an immutable, `Serializable`, final class implementing `OcxLauncher` with the annotations of design 6.1 (`@Input`, `@InputFiles @PathSensitive(NAME_ONLY) @NormalizeLineEndings` on `declarationFiles`, `@InputFiles @PathSensitive(NONE)` on `patchSnapshot`, `@Internal` on the rest). `LauncherFactory` builds launchers from `projectFile`, groups, bindings and `hostIndependent`; derives `declarationFiles` as `ocx.toml` and the sibling `ocx.lock`; `host` from `os.name` and `os.arch` through `providers.systemProperty` unless `hostIndependent`; keeps the session values in the launcher; `getSettings()`, `getTransportSettings()` and `getPatchSnapshot()` read the process environment when called, lay the session values over it, and split it by `SettingClasses` into `settings` (Result), `transportSettings` (Transport, `@Internal`) and `patchSnapshot` (the file named by `OCX_PATCH_SNAPSHOT`, empty when unset), dropping Secret and Owned names; builds the mapped provider from declared providers only (project file, groups, host, session providers) through named static `Transformer` and `BiFunction` classes (no lambda, no `Project`), so the value holds no ambient `OCX_*`; the launcher is its own ambient-free view, and `viewOf(Provider)` returns it or fails with "pass a launcher of ocx.launcherFor(...)". `LauncherKeyTest`: (a) reflection over the `@Input*` getters of two launchers built at different absolute paths with different `OCX_HOME`, `OCX_MIRRORS` and binary yields equal key values (C-304 negative); (b) `hostIsAnInputUnlessOptedOut` (S-328): the `host` is `<os.name>/<os.arch>`, and `""` when `hostIndependent`; (c) a result-class change (`OCX_PATCHES`) changes `settings`; (d) the snapshot file's content, not its path, is the input; (e) `LauncherImpl` round-trips through Java serialization and `equals` holds on content; (f) no `@Input` getter returns a `File` outside `declarationFiles` and `patchSnapshot`. `LauncherFactoryTest`: the shape check of C-306 (identifier must end `@sha256:` plus 64 lowercase hex; `...@sha256:ABC`, a short hex and a missing digest each fail; the message names the identifier and `ocx package inspect --resolve`; no process starts, asserted by building with no `ocx` reachable). Red: assert the host is present under `hostIndependent`; revert.
- [ ] **Step P1.3:** Extension, tool spec, session
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxExtension.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/DefaultSession.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/ExtensionTest.java`, `.agents/plans/t5_generator_findings/p1.md`
  - Covers: C-306, C-316, C-304
  - Details: `OcxExtension` is the abstract managed class of design 2.2 with conventions `projectFile` = `layout.settingsDirectory.file("ocx.toml")`, `groups` empty, `hostIndependent` false; `launcherFor(String...)`, `launcherFor(Action<? super OcxToolSpec>)` (`objects.newInstance(OcxToolSpec.class)`, at least one binding or the configuration fails naming `bindings`, groups and `hostIndependent` conventions from the extension), `launcherForPackage(String)` (shape check before the provider exists), `session(Action)`. Keep `capture` and `environment` as the wave wrote them. `DefaultSession` implements `put(EnvName, String)` and `put(EnvName, Provider<String>)`, refusing every name whose generated `isSecret()` holds and `OCX_BINARY_PIN`, `OCX_PROJECT`, `OCX_NO_PROJECT` with a message naming the setting. `ExtensionTest` (`ProjectBuilder`): conventions; both `launcherFor` overloads; `launcherForPackage` returns without a process; each refused session name fails with the name in the message; `put` with a provider is lazy (the provider is not queried until the launcher is read); two projects apply the extension without sharing state. Red: remove the `OCX_PROJECT` refusal in a scratch copy; the test names it; revert.
  - Rule G: a missing generated name (`EnvName`, `PublicEnv`) is a finding naming the file and the design section.
- [ ] **Step P1.4:** Findings file
  - Files: `.agents/plans/t5_generator_findings/p1.md`
  - Covers: C-316
  - Details: run the three P1 test classes together once; write `No findings.` when clear; list open blocks otherwise. Check `grep -c '^## Finding' .agents/plans/t5_generator_findings/p1.md`.

#### P2 Run engine and service

Findings file: `FINDINGS/p2.md`. Implements design sections 2.4 (service side), 2.5, 2.7, 5, 9 and 10. The binary-dependent tests live in `FT/java/sh/ocx/gradle/service` (plain JUnit, real binary, warm store; no TestKit) and run through `plugin_run.py`.

- [ ] **Step P2.1:** Hint table and exceptions
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/HintTable.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxToolException.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxCommandException.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/HintTableTest.java`, `.agents/plans/t5_generator_findings/p2.md`
  - Covers: C-323, C-312, S-326
  - Details: `HintTableTest.slugThenCategory` first: for each row of design section 10 (`lock_stale`, `lock_missing`, `package_not_found` under offline, `offline_mode`, `offline_manifest_missing`, `command_not_found`, `binding_not_selected`, `registry_unreachable`, auth 80, `project_locked`, exit 88 for `ocxVerify`) the hint equals the table's text; an unknown slug and an unknown exit code yield the hint of the exit category; a null slug yields the category hint; the mapper takes `(String slug, int exitCode, String category, boolean offline)` and never a message. The exceptions are `Serializable`, carry only data getters (design 2.7), keep the library `OcxException` as `getCause()`, and `OcxCommandException.getMessage()` follows the three-line layout of design section 10 (`Could not run ocx tool '<display>' for task '<path>': <slug> (ocx exit <n>, <category>).`, the hint, then the `ocx` message verbatim). Red: change a hint in the table; revert.
- [ ] **Step P2.2:** Argv, environment and classification
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ExecRunner.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/DefaultExecSpec.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/ExecArgvTest.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/ChildEnvironmentTest.java`, `.agents/plans/t5_generator_findings/p2.md`
  - Covers: C-310, C-311, C-312
  - Details: `ExecRunner` implements the two entry points frozen in CW.2 (`buffered` for `capture`, `streamed` for the service) and builds `GlobalOptions` (`--project`, `--log-level=warn`, `--color=never`, `--offline` exactly when Gradle runs offline; `--format` is the library's) and `ExecArgs` or `PackageExecArgs` per C-310: project mode `exec --pinned --clean --no-consent --lazy-mode=never`, one `--group=<g>` per group, `--env` tokens, bindings, `--`, the command; ad-hoc `package exec --clean --lazy-mode=never`, the same `--env` tokens, the identifier. Order of `--env` tokens (fixed here, consumed by P7.1): keys of `environment` sorted, then `passEnvironment` names other than `PATH` sorted, then the Windows base names not already present, then `--env=PATH:list=<daemon PATH>` last when `PATH` is passed. Values of `environment` reach `ocx` through its process environment (`Ocx.withEnv`), never argv. `ExecArgvTest` renders the call with `GlobalOptions.toString() + " " + args.toString()` (ADR 0001 C-132) and compares the token list with C-310 for a project run, a group run, a multi-binding run, an ad-hoc run and a `PATH` pass; an `environment` value never appears in the rendering. `ChildEnvironmentTest` (pure function over a map): the child gets the session values through `Session.empty().withVar(...)`, `OCX_PROJECT` and `OCX_NO_PROJECT` are removed through `withoutEnv`, secrets and owned names are never set, the Windows base set is passed by name on Windows only, `EnvRules` violations throw. Classification (design section 10): `OcxFailedException` becomes `OcxCommandException` with exit, slug, category, command, retryability; a `Streamed` non-zero exit becomes `OcxToolException` unless `ignoreExitValue`; contract and version refusals, provision failures and no-binary become `OcxCommandException` with the setup hints; `OcxCancelledException` is rethrown as Gradle's `BuildCancelledException`; the plugin reads no `getMessage()` (SDK-ERR-01). Red: swap two tokens in the expected argv; the test names the first differing token.
- [ ] **Step P2.3:** Binary source and service state
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/BinarySource.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxServiceState.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/service/BinarySourceTest.java`, `.agents/plans/t5_generator_findings/p2.md`
  - Covers: C-314, C-315, C-322
  - Details: `BinarySource` implements the adopt order with `Provision.discover(ProvisionOptions)`: `sh.ocx.binary` (`withBinary`), then `OCX_BINARY_PIN`, then `PATH`, then a binary an earlier `ocxProvision` placed under `<gradleUserHome>/caches/sh.ocx/` (`withCacheDir`), taking the library's `Found.getSource()`; it adopts only (no network, no hashing, no service), and its static `adopt` and `clientFor` entry points are the frozen ones of CW.2, so a value source can call it. `OcxServiceState` builds one client per build on first use (`Found.toOcx()`), runs the handshake once through the library, logs `sh.ocx: using ocx <version> from <source>` at INFO exactly once per build, holds one `CancelToken`, and `provision()` runs `Provision.download` into the cache directory only when `sh.ocx.download` is true (no binary and download off: the "No ocx found" hint naming `sh.ocx.binary` and `sh.ocx.download`; Gradle offline with no binary: the `ocxProvision` hint; sha256 mismatch and a 407 map to the hints of design section 10 by the `OcxProvisionException` kind, never its message). Version refusal (`OcxContractMismatchException`, `OcxUnsupportedException`) is mapped with the data the exceptions carry; the plugin never prints "needs 0.7". `lockCheck`, `lock`, `pull` run the matching generated commands through `RetryPolicy.defaults().withCancel(token)` (the commands are retryable by the shared schedule, SDK-RETRY-01); `lockCheck` branches on `OcxExitedException.getStatus() == 88` and on `lock_missing`; `cancelAll()` cancels the token. `BinarySourceTest` (real binaries; `OCX_SDK_TEST_BINARY`, `OCX_SDK_TEST_PREVIOUS_BINARY`): the order `sh.ocx.binary` over `OCX_BINARY_PIN` over `PATH`, using copies of the real binary in temp directories and the reported source; the older binary is refused before any command with the data of the exception; a missing binary names both knobs. Red: reorder the precedence in a scratch copy; the test names the winning source; revert.
- [ ] **Step P2.4:** The service
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxService.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ExecResultValue.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/ExecResultValueTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/service/ServiceRunTest.java`, `.agents/plans/t5_generator_findings/p2.md`
  - Covers: C-312, C-313, C-322, C-323, C-314
  - Details: `OcxService.exec(launcher, spec)` is thread-safe: it builds `DefaultExecSpec`, applies the environment rules, derives the client per call (`withEnv`, `withoutEnv`, `withCancel(token)`, `withStderrHandler` for report commands), calls the stream overload `Ocx.exec(ExecArgs, Stdio)` or `packageExec`, passes the spec's streams (default: `LineLogStream` at QUIET and ERROR over the service's logger), logs the argv at INFO as `GlobalOptions.toString() + " " + args.toString()` and never `Ocx.toString()`, and returns an `ExecResultValue` (content-equal, `Serializable`). `environment(launcher)` calls the generated `env --pinned` or `package env` and returns `EnvironmentValue.fromReport(EnvVars)` (P4 fills that method; until then this method is covered only by P4's tests). `internalState()` returns the state (C-358). `close()` calls `cancelAll()`. A service used from a `noIsolation` worker is the same instance. `ServiceRunTest` (real binary, warm store, one jq tool from `kts-basic`'s declaration files, no Gradle): `exec` runs jq and forwards stdout; `halt_error(3)` raises `OcxToolException` with 3 and the ocx error document never reaches the stream; an unknown executable raises `OcxCommandException` with slug `command_not_found` and the stream stays clean; a cold store under `--offline` raises exit 79 with a hint naming `ocxPull` and a warm store succeeds; an exec is never retried (`execIsNeverRetried`, the recording ocx shows one call; this case carries `@EnabledOnOs(LINUX)` with the stated assumption "RecordingOcx is a sh script", every other case of the class runs on all three OS); cancelling the token from another thread ends a busy tool (the jq filter `last(range(1e12))`, which needs no sleep command) and leaves no process whose executable lies in the test's `OCX_HOME` (C-322 library half, on every OS); the whole class captures `System.out` and `System.err` and asserts both stay empty (L-13). `ExecResultValueTest` (unit): `ExecResultValue` compares and hashes by exit value, is `Serializable` and survives a round trip. Red: make the held-head classification forward the document in a scratch copy; the stream-clean assertion fails; revert.
  - Rule G: a stream-overload defect (document forwarded, no cancel, a retry of a passthrough command) is a finding with the library file and line.
- [ ] **Step P2.5:** Findings file
  - Files: `.agents/plans/t5_generator_findings/p2.md`
  - Covers: C-312
  - Details: run the P2 unit tests and `python3 scripts/plugin_run.py --tier basic --rows current --tests 'sh.ocx.gradle.service.*'` once; write `No findings.` or the open blocks.

#### P3 Apply, lifecycle tasks, OcxExec

Findings file: `FINDINGS/p3.md`. Implements design sections 2.1, 2.4 (task side) and 6.2 to 6.4. Unit tests only (`ProjectBuilder`); the functional proof is P5 and P6.

- [ ] **Step P3.1:** The plugin and the service registration
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxPlugin.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ServiceRegistration.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/OcxPluginTest.java`, `.agents/plans/t5_generator_findings/p3.md`
  - Covers: C-301, C-302
  - Details: `OcxPlugin.apply` does exactly design 2.1: create the extension; the classloader guard (an existing registration whose `getParameters()` is not an instance of this classloader's `OcxService.Parameters` fails with "sh.ocx is loaded by more than one classloader. Declare it once in the root project: plugins { id("sh.ocx") version "…" }"); `registerIfAbsent(OcxService.NAME, OcxService.class, ...)` with inline parameters from `providers.gradleProperty("sh.ocx.binary")`, `providers.gradleProperty("sh.ocx.download")`, `gradle.startParameter.isOffline()` and `<gradleUserHome>/caches/sh.ocx`, never mutated (GRADLE-PLUG-26); in the root project only, register `ocxVerify`, `ocxLock`, `ocxPull`, `ocxProvision` lazily by name, make every `OcxExec` of the root project `mustRunAfter` `ocxLock` and `ocxPull`, and when `lifecycle-base` is applied make `check` depend on `ocxVerify`. No file read, no process, no `afterEvaluate`, no `Project` in a lambda that outlives configuration. `OcxPluginTest` (extend T1's): applying twice is safe; a subproject has the extension and no lifecycle task; the root has four tasks and none is realised by `help`; no task named after a tool; `check` depends on `ocxVerify` only with `lifecycle-base`; the guard is covered by a unit test over `ServiceRegistration.guard(...)` with a stub registration. Red: register a lifecycle task in a subproject in a scratch copy; the test names it.
- [ ] **Step P3.2:** Lifecycle tasks
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxVerifyTask.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxLockTask.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxPullTask.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/OcxProvisionTask.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/LifecycleTasksTest.java`, `.agents/plans/t5_generator_findings/p3.md`
  - Covers: C-320, C-321
  - Details: design 6.3. `OcxVerifyTask` has `@InputFiles @SkipWhenEmpty @PathSensitive(NAME_ONLY) @NormalizeLineEndings` over `ocx.toml` and its sibling `ocx.lock`, the output marker `build/ocx/verify.ok`, `@DisableCachingByDefault`, a `@ServiceReference(OcxService.NAME)` property, and an action that calls `service.internalState().lockCheck(projectFile)`; exit 88 becomes `OcxCommandException` with the hint naming `ocxLock`, `lock_missing` the "No ocx.lock" hint; no `ocx.toml` leaves the input empty so Gradle reports `NO-SOURCE`. `OcxLockTask`, `OcxPullTask` and `OcxProvisionTask` are `@UntrackedTask`, take the extension's `projectFile` and `groups` as `@Internal`, and call `lock`, `pull` and `provision` of the state. Nothing depends on them (C-321). `LifecycleTasksTest`: the annotations (`@UntrackedTask` on three, up-to-date inputs and the marker on `ocxVerify`), no task of the project has a dependency on the three, `ocxVerify` outputs under `build/ocx`, `validatePlugins` (run in the step) is green with `enableStricterValidation`. Red: drop `@UntrackedTask` from `OcxLockTask`; the test names it; revert.
- [ ] **Step P3.3:** The OcxExec task
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxExec.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/OcxExecTest.java`, `.agents/plans/t5_generator_findings/p3.md`
  - Covers: C-308, C-311, C-317
  - Details: the class of design 2.4 with the annotations of 6.2: `@DisableCachingByDefault(because = ...)`, `@Nested Property<OcxLauncher> launcher`, `@Input executable` with the convention `launcher.defaultExecutable`, `@Input args`, `args(Object...)` and `args(Iterable<?>)` (`String.valueOf`, `File` to its path), nested `argumentProviders`, `@Input environment`, `@Input passEnvironment` (names only), `@Internal workingDir`, `@InputFile @Optional @PathSensitive(NONE) standardInputFile`, `@OutputFile @Optional` for the two output files, `@Input ignoreExitValue`, `@Internal executionResult`, `@ServiceReference(OcxService.NAME) @Optional ocxService`. Configuration-time rules through `EnvRules`: an `environment` or `passEnvironment` name starting `OCX_` fails, `PATH` in `environment` fails naming `passEnvironment`. The action: no service fails with "OcxExec needs the sh.ocx plugin. Apply it with pluginManager.apply(\"sh.ocx\")."; otherwise it calls `service.exec(launcher, spec -> ...)` with files or `LineLogStream` streams, creates parent directories of the output files, closes the streams it opened, and stores the result. `OcxExecTest` (`ProjectBuilder`): conventions, `args` conversions, both refusals at configuration, `@DisableCachingByDefault` present and `outputs.cacheIf` absent, a task with no declared output is never up to date as Gradle defines it, the property names (`ocxService`, never `ocx`, so the project extension is not shadowed). The failing action is proven by S-331 in P5. Red: allow `OCX_FOO` in `environment`; the test names it; revert.
- [ ] **Step P3.4:** Findings file
  - Files: `.agents/plans/t5_generator_findings/p3.md`
  - Covers: C-301
  - Details: run `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:validatePlugins :ocx-gradle-plugin:test --tests 'sh.ocx.gradle.*'` once; write `No findings.` or the open blocks.

#### P4 Configuration-time values

Findings file: `FINDINGS/p4.md`. Implements design 2.6. Starts after P1 to P3.

- [ ] **Step P4.1:** Value result types
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/CapturedBytes.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/EnvironmentValue.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/ValueResultEqualsTest.java`, `.agents/plans/t5_generator_findings/p4.md`
  - Covers: C-319, C-318
  - Details: `ValueResultEqualsTest` first: `CapturedBytes` compares by `Arrays.equals` and hashes by content; `EnvironmentValue` and its nested `Entry` list compare by content in order (`ExecResultValue`'s own equality test is P2.4's `ExecResultValueTest`); each is `Serializable` and survives a round trip; `getAsBytes()` maps a fresh copy; the tests also assert, by reflection over every `ValueSource` result type of `sh.ocx.gradle.internal`, `ExecResultValue` included, that `equals` and `hashCode` are overridden (the rule P8.1 reuses in `ApiShapeTest`); a defect this finds in `ExecResultValue` returns `blocked: P2 ExecResultValue.java` (wave rule). `EnvironmentValue.fromReport(EnvVars)` copies `items[]` in report order with key, value, kind, separator and optional package, and the `binaries[]` and `entrypoints[]` names; it copies no path field, no merged map, no `integrations` (C-319). Red: reverse two entries in the expected list; the test names the key; revert.
- [ ] **Step P4.2:** Capture
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/CaptureValueSource.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ConfigTime.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/capture/CaptureTest.java`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-capture/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/groovy-capture/**`, `.agents/plans/t5_generator_findings/p4.md`
  - Covers: C-318, C-309, S-321
  - Details: P4.2 and P4.3 both edit `ConfigTime.java`: P4.2 writes `capture`, P4.3 then writes `environment` in the same file, in that order, inside one pipeline. `ConfigTime.capture` builds an `OcxCapture` of three providers (`standardOutput`, `standardError`, `result`), each a separate `CaptureValueSource` with a `part` parameter (`STDOUT`, `STDERR`, `RESULT`), the launcher's ambient-free view from `LauncherFactory.viewOf`, executable (convention: the launcher default), args, environment, pass names and the ignore flag. `obtain()` adopts a binary through the frozen `BinarySource.adopt` and `clientFor` (adopt-only: with download allowed and no adopted binary it fails naming `ocxProvision`), handshakes, runs the frozen `ExecRunner.buffered` and returns only its part as `CapturedBytes` or `ExecResultValue`; it reads no `OcxService` and downloads and hashes nothing (GRADLE-PLUG-07, -08, -23, -24). `CaptureTest.captureFingerprintsTheOutput` (tag `configuration-cache`, so the basic job's JDK 21 legs run it) on `kts-capture` and `groovy-capture` (`version = ocx.capture { ... }.standardOutput.asText.map { it.trim() }.get()` from the snippet `capture`): a tool whose stderr differs per run (`jq -n '"out", (now | tostring | debug)'` prints a fixed stdout and a changing stderr), then `help --configuration-cache` three times with `OCX_AUTH_<REG>_TOKEN` changed before the third, then stdout changed: reuse, reuse, miss, as S-321; a changed part that is not read keeps the entry; download mode with no adopted binary fails naming `ocxProvision`. Run on the floor row once. Red: read `standardError` in the fixture where the test expects reuse; the test fails on the stderr change; revert.
- [ ] **Step P4.3:** Environment report
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/EnvironmentValueSource.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/ConfigTime.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/capture/EnvironmentReportTest.java`, `.agents/plans/t5_generator_findings/p4.md`
  - Covers: C-319, S-323
  - Details: `EnvironmentValueSource` runs `env --pinned [--group=G]...` or `package env <identifier>` through the adopt-only client and returns `EnvironmentValue`; `ConfigTime.environment` wraps it and refuses a provider the extension did not create. `EnvironmentReportTest.rowsAreVerbatim` on `kts-basic`: a task `printEnv` prints the rows from `ocx.environment(launcher)` (wired, not read at configuration); the output lists the rows in report order with key, value, kind, separator and package, the `[env]` row of `ocx.toml` has no package, and no path field appears; the report is compared with the output of `ocx --format json env --pinned` run by the test on the same project (the real binary is the oracle). Red: sort the printed rows in the test; the order assertion fails; revert.
- [ ] **Step P4.4:** Findings file
  - Files: `.agents/plans/t5_generator_findings/p4.md`
  - Covers: C-309
  - Details: run `ValueResultEqualsTest` and `python3 scripts/plugin_run.py --tier basic --rows current --tests 'sh.ocx.gradle.capture.*'` once; write `No findings.` or the open blocks.

#### P5 Apply, floor, lifecycle, provision and publication tests

Findings file: `FINDINGS/p5.md`. All tests are in `FT/java/sh/ocx/gradle`.

- [ ] **Step P5.1:** Apply tests
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/apply/ApplyTest.java`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-convention/**`, `.agents/plans/t5_generator_findings/p5.md`
  - Covers: C-301, C-302, C-317, S-301, S-302, S-303, S-331
  - Details: `applyIsInert` (`kts-basic` and `groovy-basic`, no `ocx` on `PATH`, `OCX_BINARY_PIN` naming a missing file, `help --configuration-cache` twice: success, the second run reuses the entry, `tasks --all` lists no per-tool task, the output holds no `using ocx` line, because nothing started a process); `serviceRegisteredOnce` (`kts-multi` and `groovy-multi`, `build --info` over a task that touches the service: exactly one `sh.ocx: using ocx` line; `:ocxVerify` exists, `:a:ocxVerify` does not); `separateClassloaders` (a version in each subproject: configuration fails and the message names the root `plugins` line); `execWithoutPluginNamesIt` (`kts-convention`: a `build-logic` convention plugin registers `OcxExec` and never applies `sh.ocx`; `pretty` fails with "OcxExec needs the sh.ocx plugin", not a generic validation message). Run on floor and current once each. Red: apply `sh.ocx` in the convention in a scratch copy; the S-331 test fails; revert.
- [ ] **Step P5.2:** Floor refusal
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/apply/FloorTest.java`, `.agents/plans/t5_generator_findings/p5.md`
  - Covers: C-303, S-304
  - Details: tags `deep` and `floor` (the matrix row `8.14.9 17 +11 tags=floor` runs only this tag), reason in the Javadoc: needs a Temurin 11 daemon, which only `--legs 11` resolves and only the deep tier runs. `java11DaemonIsRefused`: Gradle 8.14.9, the daemon on `JDK_TEMURIN_11` through `-Dorg.gradle.java.home`, the plugin from the `file://` repository: resolution fails and the output names Java 17. A missing `JDK_TEMURIN_11` fails the test naming the variable and the command that sets it (`--legs 17,11`). Check: `python3 scripts/plugin_run.py --tier deep --rows floor --jdk 17 --tests 'sh.ocx.gradle.apply.FloorTest'` (the driver adds the leg `11` on the floor row, as the matrix row `+11` says). Red: point the daemon at Temurin 17; the test fails because resolution succeeds; revert.
- [ ] **Step P5.3:** Lifecycle tasks, functional
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/lifecycle/VerifyTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/lifecycle/LifecycleTest.java`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-lifecycle/**`, `.agents/plans/t5_generator_findings/p5.md`
  - Covers: C-320, C-321, S-324, S-325
  - Details: `kts-lifecycle` has variants stale (an `ocx.toml` tool added, lock not rewritten), missing (no `ocx.lock`) and none (no `ocx.toml`). `lockCheckOutcomes`: `check` on stale fails with exit 88 and a hint naming `ocxLock`; on missing fails with the `lock_missing` hint; on none `:ocxVerify` is `NO-SOURCE`; on a green project the second run is `UP-TO-DATE`. `buildNeverWritesTheLock` (`kts-basic`, lock mtime recorded): `build` leaves the lock byte-identical with an unchanged mtime and runs no `ocxLock`; `ocxPull` runs on every request (never `UP-TO-DATE`); `ocxLock` on a stale variant rewrites the lock and a second `ocxLock` leaves its bytes unchanged. Run floor and current. Red: make `build` depend on `ocxLock` in a scratch copy; the mtime assertion fails; revert.
- [ ] **Step P5.4:** Provision and binary source
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/provision/ProvisionTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/provision/LoopbackDist.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/provision/ConnectProxy.java`, `.agents/plans/t5_generator_findings/p5.md`
  - Covers: C-314, S-317
  - Details: tags `deep` and `provision`, Linux only (stated assumption on other OS), reason: needs a loopback HTTPS server, a CONNECT proxy and a generated certificate, minutes of setup the basic job should not pay; the library's own provision tests (ADR 0002 C-215 to C-222) cover the download mechanics. `LoopbackDist` serves a `dist.json` and an archive of the real binary under test on `127.0.0.1` with a certificate that the test makes at run time (`keytool -genkeypair` with `-ext san=ip:127.0.0.1`, export as PEM, handed to the build as `OCX_INSTALL_CA_BUNDLE`). `ConnectProxy` is a `ServerSocket` that tunnels CONNECT and can demand `Proxy-Authorization`. `binarySourceAndHash`: `sh.ocx.binary` over `OCX_BINARY_PIN` over `PATH` by a build that prints the `using ocx` line; with none and `sh.ocx.download` unset the first tool task fails naming both properties; with download allowed `ocxProvision` downloads once into a Gradle user home of the test through the proxy (`systemProp.https.proxyHost` and port in the fixture `gradle.properties`) and a second build downloads nothing (the server's request count); a wrong sha256 in the manifest fails `ocxProvision` before any tool task runs; wrong proxy credentials name `sh.ocx.binary` and `OCX_INSTALL_MIRROR_URL`. A step finding about the JDK disabling Basic authentication for tunnelling goes to the findings file with the property name. Red: serve the matching hash in the manifest; the mismatch assertion fails because the download succeeds; revert.
- [ ] **Step P5.5:** Publication
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/publication/PublicationTest.java`, `.agents/plans/t5_generator_findings/p5.md`
  - Covers: C-351
  - Details: tag `publication` (the task `checkPublication` runs only this tag). It reads `ocx.test.repo`: the `.module` metadata of both the plugin and `sh.ocx:ocx-sdk` has `org.gradle.jvm.version` 17 on `apiElements` and `runtimeElements` (a failure names the module), and the plugin's has one dependency `sh.ocx:ocx-sdk` at the plugin's `version` in both, no other dependency; the POM lists `sh.ocx:ocx-sdk` in compile scope only; the marker `sh.ocx:sh.ocx.gradle.plugin` exists and its POM depends on `sh.ocx:ocx-gradle-plugin`; the `ocx-sdk` publication is present and carries no dependency on a plugin-module type. Run through `gradle_run.py --legs 25 :ocx-gradle-plugin:checkPublication`. Red: expect the attribute value 25 for `ocx-sdk` in the test; the failure names the module; revert.
- [ ] **Step P5.6:** Findings file
  - Files: `.agents/plans/t5_generator_findings/p5.md`
  - Covers: C-303
  - Details: run the P5 classes once on `--rows floor` and once on `--rows current`; write `No findings.` or the open blocks.

#### P6 Incremental build, build cache, configuration cache, custom tasks

Findings file: `FINDINGS/p6.md`. Every test runs `kts-basic` and `groovy-basic` unless noted. The cache directory is a local directory the fixture settings configure and the test shares between two project copies.

- [ ] **Step P6.1:** Up to date, cache after clean, line endings, opt-in caching
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/cache/CacheTest.java`, `.agents/plans/t5_generator_findings/p6.md`
  - Covers: C-307, C-308, C-304, C-305, S-305, S-307, S-311
  - Details: `secondRunIsUpToDate`: the fixtures are generated from the guide snippets verbatim (`SnippetKeysTest` of the wave guards the text); `pretty` with `outputs.cacheIf { true }` runs `SUCCESS`, then `UP-TO-DATE`, then after `clean` `FROM-CACHE`, with `--build-cache`. `lineEndingsDoNotMiss`: a copy of the project with `ocx.lock` in CRLF is `FROM-CACHE` against the cache of the LF project. `execIsNotCacheableByDefault`: the same task without `cacheIf` is never `FROM-CACHE` in the second project. Tool output is read from files and outcomes only. Red: add a `FileCollection` over an absolute path as an input in a scratch fixture; the relocation tests of P6.2 fail, and here a rerun appears; revert.
- [ ] **Step P6.2:** Relocation, declaration edits, transport changes
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/cache/CacheTest.java`, `.agents/plans/t5_generator_findings/p6.md`
  - Covers: C-304, C-305, C-307, S-306, S-308, S-309
  - Details: `relocatedCheckoutHitsCache`: copy A and copy B at different absolute paths, `OCX_HOME` A warm and `OCX_HOME` B cold, one local build cache: A `SUCCESS`, B `FROM-CACHE` (B never runs the tool, so its store may be cold). `declarationEditsRerun`: built once, then in turn an appended comment line in `ocx.lock` (the bytes change, the lock stays valid), the `[env]` entry of `ocx.toml` (lock stays current), the groups of the launcher (the test appends `ocx.groups.add("extra")` to the script; `kts-basic` pins `task` in the group `extra`, CW.4), the bindings (the test replaces the first `launcherFor("jq")` by `launcherFor("jq", "task")` through an exact-string replace and fails naming the missing text if the snippet no longer holds it), `OCX_PATCHES` through the session, the content of a snapshot file named by `OCX_PATCH_SNAPSHOT`, and `src/data.json`: each run reruns; the failure names the edit that stayed `UP-TO-DATE`. `transportChangesStayUpToDate`: change `OCX_MIRRORS`, `OCX_HOME` (a cold store: the task is up to date, so nothing runs) and `sh.ocx.binary` (a copy of the same binary at another path): `UP-TO-DATE`. Red: include `OCX_HOME` in the key in a scratch copy of P1's code; the transport test fails; revert (the red is run against a scratch copy, never committed).
- [ ] **Step P6.3:** Configuration cache and ad-hoc pin
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/cache/ConfigurationCacheTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/cache/AdHocTest.java`, `.agents/plans/t5_generator_findings/p6.md`
  - Covers: C-309, C-306, S-312, S-310
  - Details: `lockAndAmbientEditsKeepTheEntry` (tag `configuration-cache`, `kts-basic` and `groovy-basic`): `pretty --configuration-cache` four times; the second run says "Reusing configuration cache"; before the third the lock gets an appended comment line; before the fourth `OCX_PATCHES` changes in the runner environment; runs two to four all reuse the entry, the third and the fourth rerun `pretty`; no "problems" report line (`Configuration cache problems`) appears. It runs on whichever Gradle row the driver names; the basic matrix runs it on 8.14.9 and 9.9.4 with JDK 17 (whole suite) and 21 (the rows with `tags=configuration-cache`, design section 11 row 3), and the deep matrix adds the Windows leg `8.14.9 21`. `unpinnedIdentifierIsRefused`: `launcherForPackage("ocx.sh/jqlang/jq:1.8.2")` and a short digest fail the configuration, the message names the identifier and `ocx package inspect --resolve`, and no process started (a `PATH` with no `ocx`). A digest-pinned `prettyAdHoc` runs and is `UP-TO-DATE` on the second run. Red: use `--no-configuration-cache` in the second run; the reuse assertion fails; revert.
- [ ] **Step P6.4:** Custom tasks in three languages and a worker
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/custom/CustomTaskTest.java`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-custom/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/groovy-custom/**`, `ocx-gradle-plugin/src/functionalTest/fixtures/java-custom/**`, `.agents/plans/t5_generator_findings/p6.md`
  - Covers: C-317, C-307, S-320, L-13
  - Details: `launcherInCustomTask`: `FormatJson` from the design's section 4 as a Kotlin class in the build script (`kts-custom`), a Groovy class (`groovy-custom`), a Java class in an included `build-logic` (`java-custom`, the convention plugin applies `sh.ocx` itself with `pluginManager.apply("sh.ocx")`), and the `noIsolation` worker variant in Java; each runs `formatJson` successfully, then `UP-TO-DATE`, and the output file equals `jq -S .` of the input. `parallelTasksShareOneService` (L-13, design section 9; `kts-custom` also declares `formatJsonA` and `formatJsonB`, two instances of the custom task over distinct outputs, plus one `OcxExec`): `formatJsonA formatJsonB prettyExec --parallel --info` succeeds, both outputs are correct, and the output holds exactly one `sh.ocx: using ocx` line (one client for parallel tasks). The snippets come from `FT/snippets` (`custom-task`, `worker`). Run on floor and current once each; the Groovy fixtures use no Groovy-4-only syntax (8.14 embeds Groovy 3.0.25). Red: remove `@Nested` from the Kotlin task's launcher; the second run is no longer `UP-TO-DATE`; revert.
- [ ] **Step P6.5:** Findings file
  - Files: `.agents/plans/t5_generator_findings/p6.md`
  - Covers: C-305
  - Details: run the P6 classes once on `--rows floor` and once on `--rows current`; write `No findings.` or the open blocks.

#### P7 Running a tool, failure, offline, version, session, cancellation

Findings file: `FINDINGS/p7.md`.

- [ ] **Step P7.1:** Argv through the recording ocx
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/ArgvTest.java`, `.agents/plans/t5_generator_findings/p7.md`
  - Covers: C-310, S-313
  - Details: Linux only (stated assumption elsewhere: the recorder is a `sh` script). `projectAndPackageArgv`: `sh.ocx.binary` names a `RecordingOcx` around the real binary; `pretty`, `prettyAdHoc` and a task that passes `PATH` run; the recorded lines of the `exec` and `package exec` calls equal the tokens of C-310 (`--format=json`, `--project=<ocx.toml>`, `--log-level=warn`, `--color=never`, `--offline` when Gradle runs offline, then the command words and flags in the order P2.2 fixed). Handshake and report calls are recognised by command and skipped. The `environment` values never appear in argv, and the same build run with `--info` prints the argv line without any `environment` value (L-14, the INFO line is `GlobalOptions.toString() + " " + args.toString()`). Red: expect one extra flag; the test names the first differing token; revert.
- [ ] **Step P7.2:** Environment
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/EnvironmentTest.java`, `ocx-gradle-plugin/src/functionalTest/fixtures/sh-tool/**`, `.agents/plans/t5_generator_findings/p7.md`
  - Covers: C-311, S-314, S-330
  - Details: `toolSeesOnlyDeclaredVariables`: a task runs `jq -n 'env | keys'` with one `passEnvironment` name; the runner environment carries an extra variable; the output keys minus `OCX_BINARY_PIN` and `__OCX_*` equal the declared set (composed variables, `environment` entries, the passed name; plus the Windows base set on Windows) and the extra variable is absent. `passedPathAppends` (Linux, tag `registry`): `LocalRegistry` builds a package whose entry runs `sh` by name, `ocx.toml` and `ocx.lock` for it come from `fixtures/sh-tool` with the registry host rendered in and `ocx lock` run by the test; without `passEnvironment("PATH")` the task fails (no `sh`), with it the task succeeds and the child's `PATH` ends with the daemon's `PATH`; `environment("PATH", "x")` fails the configuration naming `passEnvironment`. On macOS and Windows the registry test is skipped with the message "registry fixtures need docker on Linux". Red: pass `PATH` through `environment` in the fixture where the test expects the append; the configuration failure test fails by passing; revert.
- [ ] **Step P7.3:** Failure, offline, version, session
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/FailureTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/OfflineTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/VersionTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/SessionTest.java`, `.agents/plans/t5_generator_findings/p7.md`
  - Covers: C-312, C-313, C-315, C-316, S-315, S-316, S-318, S-319
  - Details: `toolAndOcxFailuresDiffer`: `jq -n 'halt_error(3)'` fails with `OcxToolException` exit 3 and the message "finished with non-zero exit value 3", and with `ignoreExitValue` the build passes; an unknown executable fails with `OcxCommandException`, slug `command_not_found` and the hint naming `executable`; the `standardOutputFile` of that task holds no error document. `offlineReachesOcx`: `pretty --offline` with a cold `OCX_HOME` fails with exit 79 and a hint naming `ocxPull`; with a warm store it succeeds (the registry is not needed: nothing resolves online). `olderBinaryIsRefused`: `sh.ocx.binary` names `OCX_SDK_TEST_PREVIOUS_BINARY`; every tool task fails before the tool starts, with the binary source, the refused subject, expected and found in the message, and the tool's output file does not exist; a missing variable fails naming it. `reservedNamesAreRefused`: a session that puts a secret name, then `OCX_PROJECT`, fails the configuration naming the setting. Red: assert the older binary's task creates its output; revert.
- [ ] **Step P7.4:** Cancellation spike and test
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/CancelTest.java`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/run/CancelSpike.java`, `ocx-gradle-plugin/src/functionalTest/resources/cancel/branch.properties`, `ocx-gradle-plugin/src/functionalTest/fixtures/kts-cancel/**`, `.agents/plans/t5_generator_findings/p7.md`
  - Covers: C-322, C-357, S-322
  - Details: first the R1 spike (`CancelSpike`, run once by hand through `plugin_run.py --tests` and not part of the suite): through the Gradle Tooling API (`GradleConnector`, a `CancellationTokenSource`; TestKit's `GradleRunner` has no cancel API, and the Tooling API classes come with `gradleTestKit()`), run a plain task that starts a long-lived child (a JDK `ProcessBuilder` on a portable child: the test JVM's own `java` running a class that sleeps) and cancel it; record whether the task thread was interrupted and the child ended, on the floor and the current Gradle, and write `interrupts=true` or `interrupts=false` to `cancel/branch.properties` with one comment line naming both versions and the date. If the two versions differ, write `interrupts=false` (the weaker contract) and say so in the commit body. Then `cancelKillsTheTool` on `kts-cancel`, which uses the warm-store `jq` and no registry, so it runs on Linux, macOS and Windows (C-322 says "Linux and Windows"): the tool is `jq -n 'last(range(1e12))'` (a filter that computes for hours and needs no sleep command), run through an `OcxExec` task. The test snapshots the process ids whose `ProcessHandle.info().command()` lies under the test's `OCX_HOME` before the build, starts the build through the Tooling API, waits until a new such process exists, cancels, and then looks for new such processes. With `interrupts=true` the build returns within 10 s with the default 5 s grace and no new such process is alive afterwards (a process-gone check that needs no pid file and works on Windows); with `interrupts=false` the build returns when the tool exits or the test stops the daemon, and the test asserts that the plugin neither hangs after the tool exits nor leaves the process behind once the daemon is stopped, and records the limitation. The test fails when `branch.properties` is absent. The docs statement of the weaker branch is a T6 hand-off (see Notes). The Windows run is part of P8.3 (5). Red: flip the recorded value; the test fails on the other branch; revert.
- [ ] **Step P7.5:** Findings file
  - Files: `.agents/plans/t5_generator_findings/p7.md`
  - Covers: C-315
  - Details: run the P7 classes once on `--rows current` and `--rows floor`; write `No findings.` or the open blocks.

#### P8 Integration

Starts only after every wave-2 pipeline merged. Its first action is `grep -c '^## Finding' .agents/plans/t5_generator_findings/*.md`; any non-zero count means the step returns `blocked: findings open`.

- [ ] **Step P8.1:** Final API shape, SDK-ERR-01 grep, wiring
  - Files: `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/ApiShapeTest.java`, `taskfile.yml`, `taskfiles/plugin.taskfile.yml`, `scripts/tests/test_task_surface.py`, `scripts/tests/test_agents_md.py`, `.agents/plans/t5_generator_findings/p8.md`
  - Covers: C-323, C-324, C-358, C-359, S-327
  - Details: CW.2 owns the first version of `ApiShapeTest.publicSurfaceRules` (the contract subset: no `Optional`, `Action` blocks, no overload pairs that differ only in functional types, the C-358 seam, class kinds); P8.1 only appends these rules and leaves CW.2's untouched: every `ValueSource` result type and every type that a `ValueSource` obtains overrides `equals` and `hashCode`; no `getMessage()` call in `ocx-gradle-plugin/src/main` outside the exceptions' own message builders (a source grep inside the test over the main source tree, SDK-ERR-01); no `System.getenv`, `ProcessBuilder`, `Runtime.exec` or `ExecOperations` in `ocx-gradle-plugin/src/main` (SDK-WRAP-01 and SDK-SPAWN-01: the module drives `ocx` only through the library, which owns the spawn table; the scan covers main sources only, because the functional-test support legitimately reads `OCX_SDK_TEST_*`, spawns `ocx package create`, `keytool` and the recorder); the only public member that names an internal type is `OcxService.internalState` (already CW.2's rule, re-asserted on the final tree). Run `:ocx-gradle-plugin:apiCompat` (loud skip). In `taskfile.yml`, `ci:lint` gains `plugin:matrix-check` and `plugin:check-publication` after its existing content; `ci:test` gains `plugin:functional` after `test:basic` and after T3's `test:integration`; `ci:deep` gains `plugin:functional-deep` before `gates:prove`. Extend the two script tests so every task of C-355 exists in `task --list-all` and every backticked task of `AGENTS.md` exists. Red: add a `getMessage()` call in a scratch copy of `OcxService`; `ApiShapeTest` names it; revert.
- [ ] **Step P8.2:** Documents, deviation rows, gate proofs
  - Files: `AGENTS.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `grimoire.lock`, `.claude/rules/java-library.md`, `.opencode/rules/java-library.md`, `scripts/gate_proof.py`, `scripts/tests/test_gate_proof.py`, `.agents/plans/t5_generator_findings/p8.md`
  - Covers: C-359, C-360, C-350
  - Details: `AGENTS.md` lists every new task and script with one line (`plugin:*`, `plugin_matrix.py`, `plugin_fixtures.py`, `plugin_run.py`), the environment variables of `ic-t5-props`, that the plugin tests need docker on Linux and a first network pull, and rule G in two sentences. `CHANGELOG.md` gets an Unreleased entry for the plugin. `agentic/rules/java-library.md` gains one row per ADR deviation of this track, each citing an ID that exists in the installed lore (look each up, do not cite from memory): GRADLE-PLUG-23 (service registered from the project plugin), GRADLE-PLUG-07 and -08 (processes go through the library's spawn layer), GRADLE-PLUG-11 and -12 (floor 8.14.9), GRADLE-PLUG-27 (tool tasks outside the root are not ordered after `:ocxLock`), JAVA-API-15 (the one project dependency of the plugin and the gate allowance), plus the SDK-WRAP-01 reading-heuristic rows the ADR lists. `scripts/gate_proof.py` plants two violations in a scratch copy: a second runtime dependency in `:ocx-gradle-plugin` and a matrix row above a JDK maximum; the test replays both. After editing `agentic/rules/java-library.md` (a path source of `grimoire.toml`, recorded in `grimoire.lock`, installed as `.claude/rules/java-library.md` and `.opencode/rules/java-library.md`) run `ocx exec -g lint -- grim lock` and `ocx exec -g lint -- grim install`, and commit `grimoire.lock` and every client copy that `git status --porcelain` then shows, together with the rule edit; confirm with `ocx exec -- task grim:check` and `ocx exec -- task lock:check` (the baseline taskfile's checks). Run `python3 -m unittest scripts.tests.test_deviation_rule scripts.tests.test_gate_proof scripts.tests.test_agents_md` and `ocx exec -- task ci:docs`. Red: neutralise the dependency gate allowance check in a scratch copy; `gates:prove` fails naming the gate; revert.
- [ ] **Step P8.3:** The integration proof
  - Files: `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/diagnostics/IsolatedProjectsDiagnostics.java`, `.agents/plans/t5_generator_findings/p8.md`
  - Covers: C-324, C-325, S-329
  - Details: (1) `IsolatedProjectsDiagnostics` (tag `deep`, report only, GRADLE-PLUG-27): `help -Dorg.gradle.isolated-projects.diagnostics=true` on `kts-multi` and `groovy-multi` on the current row; it writes the report to `build/reports/isolated-projects.txt`, passes when the run completes, and prints the violation count; a count above zero is recorded in the commit body and in `p8.md` as a finding of the plugin, never hidden. (2) Run `ocx exec -- task verify` (it includes `baseline:check`): exit 0 and an empty `git status --porcelain`. (3) Time `ocx exec -- task plugin:functional` (the basic tier) and write the seconds in the commit body against the budget of 20 minutes on a warm store; over budget is recorded as a finding in `p8.md` with the per-row split, and the orchestrator decides the trim (never the builder). Run `ocx exec -- task ci:deep` once and keep its wall-clock time per row in the commit body; every row of the Linux table of design section 11 except the release-candidate row is green (S-329, C-325). (4) Re-run the narrow checks on the final tree and watch each gate red once, each reverted: a second runtime dependency (`verifyNoRuntimeDependencies`), a matrix row above a JDK maximum (`plugin:matrix-check`), an `Optional` in a public signature (`ApiShapeTest`), a changed snippet (`SnippetKeysTest`). (5) Windows leg: run `scripts/wintest.sh` to stage the tree under `OCX_WINTEST_DIR`, then from that `C:` directory through `/mnt/c/Windows/System32/cmd.exe /c` run `python scripts\plugin_run.py --tier deep --rows floor` and `--rows current` (Windows rows of the matrix, which include `CancelTest`, C-322); the Windows host needs `ocx`, `python` and the cross-built nothing (the plugin is pure Java). Compare against the Linux result before blaming the branch; a `-n auto`-style flake is rerun once. If no Windows host is available, record the leg as not run. (6) Record the result of R6 (S-312 green on 8.14.9 and 9.9.4) in `p8.md` as the hand-off to T7's `compatibility` declaration.
  - Rule G applies: a red caused by the library is a finding in `p8.md`.

### Integration and review

- [ ] All pipelines merged; hub files (`ocx-gradle-plugin/build.gradle.kts`, `build-logic`, locks, verification metadata, `ocx.toml`, `ocx.lock`, `gradle.properties`, `taskfile.yml`, `AGENTS.md`) changed only by the wave and by P8, minimally
- [ ] Findings (orchestrator), before P8: a finding about the library is closed by the orchestrator in the T3 or T4 branch history or recorded as an accepted limitation; the orchestrator deletes the closed block and leaves `Closed: F-<n> by <commit>` at the end of the file, so a clear file holds no `## Finding` heading
- [ ] Integration gate (concurrent with the review): `ocx exec -- task verify` green; `ocx exec -- task ci:deep` green on this machine
- [ ] `/hex-review` over the landed range
- [ ] The orchestrator files the upstream issues U1 to U4 in `ocx-sh/ocx` (design section 14), pushes to `main` and watches `verify-basic`; a job that failed on infrastructure is rerun once, any second red is reproduced locally
- [ ] Documentation updates
  - Update: `AGENTS.md`, `CHANGELOG.md`, `agentic/rules/java-library.md` (P8.2). Hand the snippets and `FT/snippets/index.json` to T6, the cancellation limitation (C-322, if `interrupts=false`) to T6's docs, the `compatibility { features { configurationCache = true } }` declaration (after S-312 is green) and the Plugin Portal block to T7, and the Java and Gradle plugin section of the `ocx-sdk-reference` skill to T8.

## Dependencies

### Code Dependencies

Versions are looked up in the step that uses them (rule in Key Decisions). The plan expects no new third-party coordinate: the plugin depends on `:ocx-sdk` and the Gradle API, the tests on JUnit (already in the catalog) and `gradleTestKit()`.

| Package | Version | Purpose |
|---------|---------|---------|
| `:ocx-sdk` | the same build | The generated client, `Session`, `RetryPolicy`, `Provision`; `api` dependency of the plugin |
| Gradle API | the wrapper's, 9.9.4 | Compile API; the 8.14.9 row is the guard against a newer call |
| `gradleTestKit()` | the wrapper's | `GradleRunner`, and the Tooling API classes for the cancellation spike |
| Gradle distributions | 8.14.9, 9.9.4 and the newest patch of 9.0 to 9.8, pinned in `gradle-matrix.json` | The matrix; fetched once and verified by sha256 |
| `ocx.sh/jqlang/jq` | newest 1.8.x, exact tag in `[group.test.tools]`; digest from `ocx.lock` | The fixture tool (the real binary) |
| `ocx.sh/adoptium/temurin` | the newest 11.0.x | The Java 11 daemon of `FloorTest` (`[group.test.tools]`, leg `--legs 11`, never in `--legs all`) |
| `registry` image | the digest the Rust and Python SDK taskfiles pin | Local registry for the `sh` package (Linux) |

### Service Dependencies

| Service | Status | Notes |
|---------|--------|-------|
| `ocx.sh` registry | Needed once per job | `ocx package pull <ref>@<digest>` for `jq` and `task` and the one-time lookups; the tests run offline afterwards |
| `services.gradle.org` | Needed once per row | Distribution zips and the version service; cached, sha256 checked |
| docker daemon and the `registry:2` image | Needed on Linux for S-330 only | The image is pulled once from a public registry (the only network use of the basic tier beyond the two one-time downloads); absent docker fails the driver when `CI` is set, and otherwise skips the registry tests with one printed line (C-355) |
| The `ocx` bindings of `ocx.toml` | Available | `ocx` (accepted canary) and `ocx-previous` (0.6.8, refused) through `task test:binary` |

## Rollback Plan

1. The plugin module is unreleased: revert the track's commits. The library (`ocx-sdk`) loses only the `ocx.test-repo` line and the `ocx.api-compat` parameterisation, both inert.
2. Restore `ocx.toml`, `ocx.lock`, the lock files and `gradle/verification-metadata.xml` from the commit before the wave; run `task gradle:lock` and see no diff.
3. Run `ocx exec -- task verify`; it must match the state before T5.

## Risks

| Risk | Mitigation |
|------|------------|
| The deep matrix is long: about seventeen Linux rows, each the whole suite, each test forking a Gradle daemon. | `plugin_run.py --shard i/n` lets a person, the orchestrator or a future upstream workflow split rows (no workflow here uses it, since `verify-*.yml` are template-owned); CW.5 and P8.3 record wall-clock time against the 20-minute basic budget; open questions 2 and 3. |
| `ocx` behaves differently under `--offline` against a warm store than the design assumes (S-316). | P2.4 and P7.3 test it first on the real binary; a difference is a finding naming the `ocx` exit and detail. |
| `org.gradle.jvm.version` reads 25 because only `options.release` is set, in `ocx-sdk` or in the plugin. | CW.1 sets `targetCompatibility` in `ocx.java-conventions` (both modules); `PublicationTest` (P5.5) pins the attribute on both. |
| The mapped launcher provider breaks the configuration cache on 8.14.9 when an ambient `OCX_*` changes. | Closed: S-312 proves it does not, on 8.14.9 and 9.9.4, because the launcher provider reads no environment. |
| The Tooling API cancel behaviour differs between Gradle lines. | P7.4 records the weaker branch when the lines differ (C-357); the docs state it. |
| A Test task that depends on the machine is `UP-TO-DATE` from a stale result. | The functional task is untracked (`doNotTrackState`). |
| The Windows JDK or `keytool` paths differ. | `ProvisionTest`, `ArgvTest`, the `execIsNeverRetried` case (a `sh` recorder) and the registry tests are Linux-only by stated assumption; every other class, `CancelTest` included, is path-neutral and runs on Windows in P8.3. |
| `task baseline:check` (script `baseline_check.py`, rule C-005) fails on a tool group outside `lint`, `test`, `build`, `docs`, `release` or a reference that is not an exact `X.Y.Z` tag (a `@sha256:` suffix is refused), and it is part of `task verify` and CI. | No new group and no digest in `ocx.toml`: `jq` and `temurin-11` are exact-tag tools of `[group.test.tools]` and digests come from `ocx.lock` (C-354); CW.3 and P8.3 run `task baseline:check`. The CI test job pulls `default,test`, so `jq` and `temurin-11` are fetched there too (a pull composes nothing), at the cost of one more JDK download. |
| The fixture `ocx.lock` digests drift from the repository lock when `renovate` bumps `jq`. | `plugin_fixtures.py check` runs in `scripts:test` and fails on the drift. |
| Hub files collide when a pipeline needs a build change. | The rule: a step needing one returns `infeasible`; the orchestrator reopens the wave. |

## Open Questions

- [NEEDS CLARIFICATION: Should the lifecycle tasks reach the discovery and handshake state through one public member `OcxService.internalState()`, or should `OcxService` gain public `lock` and `pull` methods?] Recommended: the single documented internal accessor (C-358), excluded from japicmp — the ADR's one-way-door surface lists only `exec`, `environment` and `close`, and an accessor can be removed without a break, while a public `lock` method cannot.
- [NEEDS CLARIFICATION: Does the deep tier run the whole suite on every middle 9.x line (9.0 to 9.8), at an estimated hour or more of nightly time on Linux?] Recommended: yes, the whole suite — C-325 says "the suite" and the owner asked for the full matrix; `plugin_run.py --shard` and the per-row timings of P8.3 give the data to split the job later if the nightly becomes too slow.

- [NEEDS CLARIFICATION: Should the orchestrator ask `ocx-sh/conventions` for a Gradle distribution cache path and row sharding in the template-owned `verify-deep` workflow?] Recommended: yes, as a named hand-off issue, not a blocker. This plan edits no workflow, so a cold runner downloads each row's zip (sha256 checked) and runs its rows serially; P8.3 measures it, and the 20-minute basic budget is the trigger to act.

## Checklist

### Before Starting

- [ ] Spec/ADR approved: ADR 0003 is Accepted
- [ ] T4 has landed on the feature branch: `Session`, `RetryPolicy`, `Provision.discover`, the T3 scripts and `ocx.api-compat` exist
- [ ] Docker, network access for the one-time pulls, and a Windows host (optional, P8.3) available to the orchestrator
- [ ] Feature branch resolved (existing non-trunk branch, or `hex/plan-t5-gradle-plugin` created from the trunk)

### Before PR

- [ ] All tests passing
- [ ] No linting errors
- [ ] Every findings file clear
- [ ] Documentation updated
- [ ] Self-review complete

### Before Merge

- [ ] Code review approved
- [ ] The integration gate passes
- [ ] The release gate passes - `/hex-finalize`, fresh with no cache, plus the project's hooks and lint over the final range
- [ ] No merge conflicts

## Notes

- Ids: the ADR's C-301 to C-325 and S-301 to S-331 are carried unchanged; this track's own ids are C-350 to C-360. The lore rows cited are GRADLE-PLUG-07, -08, -09, -10, -11, -12, -15, -16, -23, -24, -26 and -27, `SDK-ERR-01`, `SDK-RETRY-01`, `SDK-WRAP-01`, `JAVA-API-15`, `JAVA-TEST-10`, `GRADLE-CORE-01` and `GRADLE-DEP-18`; steps look each ID up in `.claude/skills/gradle-build-reference/plugin-authoring.md` and the installed rules and do not cite from memory.
- Review dispositions (findings of the decomposition review, all applied unless noted): jvm.version for both modules (CW.1, C-351, P5.5); the wave's empty `apply` cannot run `kts-basic`, so `SupportSmokeTest` uses `kts-smoke` and the snippet-text assertion moved to `SnippetKeysTest` (CW.4); the cancellation proof now runs on all three OS with a busy `jq` filter and a process-gone check instead of a registry package and a pid file (P7.4); `grimoire.lock` and client copies added to P8.2; CW.3 and CW.4 swapped to remove the circle; `ocx.test-repo` now creates the `ocx-sdk` publication; basic and deep rows corrected to design section 11, the release-candidate row recorded as Out of Scope (reason there); the CI cache and shard claims removed, replaced by open question 3 and a basic-tier budget; the SDK-WRAP-01 scan scoped to `src/main`; the L-n table added with one parallel functional case; the P2 to P4 seam frozen in CW.2; `kts-basic` gains a second tool in group `extra`; docker policy and image pull stated; loose ends of P8.3, the OS selector, the Linux-only recorder case and the double ownership of `ApiShapeTest` fixed. Rejected: none; the one deferral (finding 8) is decided above, not left open.
- The orchestrator, not a builder, files the upstream asks U1 to U4, pushes and watches CI. Builders commit locally.
- Streaming passthrough is delivered by the generated layer as ADR 0001 C-128 to C-130; `OcxService.exec` uses the stream overload, `capture` uses the buffered one. The generated layer also delivers C-131 (refusal getters, used by the hints), C-132 (argv rendering for the INFO line), C-133 (shared client), C-134 and C-135 (used by the hand layer).
- Hand-offs: to the orchestrator for `ocx-sh/conventions`, the cache and sharding request of open question 3 and the scheduled release-candidate row (GRADLE-PLUG-13), both blocked on the template-owned `verify-*.yml`; to T6 the snippets, their index and the cancellation limitation; to T7 the `compatibility` declaration and the Plugin Portal block (S-312 green is its precondition, recorded in `p8.md`); to T8 the Java and Gradle plugin rows of the `ocx-sdk-reference` skill.
- Plan-time facts verified: `ocx.sh/jqlang/jq` has tags 1.8 and 1.8.2 on the registry; `ocx package create` and `ocx package push` exist and the Python SDK seeds a package with them against a pinned `registry` image; the Python SDK taskfile pins the `registry` image by digest and says the Rust SDK's matches.
- Plan-time facts not verified: the exact generated method names of `Ocx` for the commands this plugin calls; the newest 9.x patch versions and per-line JDK maxima (the matrix step looks them up); whether `ocx` accepts a `lock --check` exit 88 with an empty stdout on the bound canary (P2.3 reads the real behaviour).
