# Plan: T1 Foundation, the conventions baseline and a green Gradle gate for the JVM SDK

## Status

- State:   executing
- Feature-branch: hex/plan-t1-foundation
- Tier:    xhigh
- Tier-grammar: 5
- Updated: 2026-12-18
- Next:    /hex-execute .agents/plans/plan_t1_foundation.md
- Program: .agents/plans/program_java_sdk_bootstrap.md · Track: T1

---

## Overview

**Status:** Draft
**Author:** hex-plan planning worker
**Date:** 2026-12-18
**Issue/Ticket:** N/A (track T1 of the program plan)
**Related PRD:** N/A
**Related ADR:** [adr_0001_generated_java_layer.md](../adrs/adr_0001_generated_java_layer.md), not written yet. If it exists when step P2.3 runs, T1 reads its Sub-choices and Contracts and takes the JSpecify dependency scope, the module-descriptor rule and the directory of generated sources from it, and P2.4 and P2.6 apply any exclusion it implies. If it is absent, T3 owns the generated-source exclusions.
**Related Spec:** [java-sdk-bootstrap.md](../discussions/java-sdk-bootstrap.md), the mandate (Requirements 2, 4, 12, 14 and 15 are T1's).

Scope: this repository only, `ocx-sh/ocx-sdk-java`, branch `main`. Reversibility: two-way. Nothing is published, tagged or released. The one-way doors named by the lore (plugin id `sh.ocx`, coordinates `sh.ocx:ocx-sdk`) are written down here and close only at the first publish, which is the owner's act.

## Objective

Turn the repository, which holds only agent files, into a building, linted, CI-green Gradle repository on the ocx-sh conventions baseline. T1 writes no SDK code. It leaves two skeleton modules, `:ocx-sdk` and `:ocx-gradle-plugin`, that prove every gate: each gate is wired, and each was watched going red on a planted violation once (lore rule GRADLE-CORE-02 and JAVA-CORE-02). "Done" is `ocx exec -- task verify` green locally, a clean-clone run of the same, and a green `verify-basic` run on the orchestrator's push to `main`.

## Scope

### In Scope

- The conventions render (copier, tag `v0.3.8`, answers fixed by the brief) and everything the template does not render: `ocx.toml` and `ocx.lock`, `.gitignore`, `.gitattributes`, `LICENSE`, `README.md`, `CHANGELOG.md`, `AGENTS.md`, the repo-owned taskfiles, the repo-owned deviation rule.
- The `grimoire.toml` bundle set (the Rust SDK's) plus the repo-owned rule, `grim lock`, `grim install`, and the committed client files.
- The Gradle build: wrapper, settings, catalog, `build-logic` convention plugins, the two skeleton modules, every gate the lore makes MUST on a greenfield repository, dependency locking and verification metadata, the zero-runtime-dependency gate (SDK-IDIOM-01).
- JDK provisioning from the `ocx` catalog and the hand-off of each JDK home to Gradle.
- Root tasks `verify`, `ci:lint`, `ci:test`, `ci:build`, `ci:docs`, `ci:deep`, JUnit XML in `target/reports/junit/`, Windows-safe task bodies.
- A `gates:prove` task that replays every planted violation on a scratch copy and expects red, so the red proofs are repeatable and run in the deep tier.

### Out of Scope

- Any SDK code: the generated layer (T3), the hand-written library (T4), the Gradle plugin behaviour (T5), the docs site (T6), the release workflow and publishing (T7), cross-repository follow-ups (T8).
- The API-diff gate (japicmp). No release exists to compare with, so it lands with T4. T1 records the loud-skip need in `agentic/rules/java-library.md`.
- The `sdkgen` pin in `ocx.toml` (T3) and the Java section of the `ocx-sdk-reference` skill (the installed copy is grim output; its source is `ocx-sh/grimoire-lore`, T8).
- Owner-only acts: the Bunny secret for `deploy-site`, the `run-deep` label, the `basic-gate` ruleset, the Maven Central namespace. None of them may fail the track.
- `scripts/adopt.sh` of the conventions repository. The render is a plain `copier copy`.

## Research

**Research artifact:** `.agents/research/discover_rust_sdk_parity.md`, `.agents/research/discover_cross_repo_followups.md`, `.agents/research/discover_jvm_lore_checklist.md`, `.agents/research/research_gradle_tool_provisioning_prior_art.md`.

The Rust SDK is the worked example: its root `taskfile.yml`, `taskfiles/`, `ocx.toml`, `AGENTS.md`, `agentic/rules/rust-library.md` and `.gitignore` shape the Java counterparts. The research settles seven facts that bind this plan:

1. The conventions check (`task baseline:check`) re-renders the recorded commit and byte-compares template-owned files, so none of them is hand-edited. It also requires the six root tasks, the word "lighthouse" in `task --summary ci:docs` (C-014 of the conventions repository), exact `X.Y.Z` pins, only the groups `lint`, `test`, `build`, `docs`, `release`, and a tracked `ocx.lock`.
2. `grim:check` fails on untracked or modified client files, so the rendered files and the grim output are committed before `task lock:check` runs.
3. The template-owned workflows install `default,<role>` per job and the setup action has no JDK or Gradle input. Gradle runs through the repo's own task bodies.
4. `GRADLE-CI-01` and `GRADLE-DEP-17` want `setup-gradle` or `wrapper-validation` in CI, but the workflows are template-owned. T1 satisfies the intent with a repo task (`gradle:wrapper-check`) and records the gap for `ocx-sh/conventions` in the deviation rule.
5. A `-Werror` lint, Error Prone 2.43 and later, and `-XDaddTypeAnnotationsToSymbol` all depend on which JDK runs `javac`. The compile always runs on the Temurin 25 toolchain with `--release 17`, so the lint runs on one leg only (JAVA-LINT-07, GRADLE-CI-08).
6. Gradle 9 disables the configuration cache instead of failing, and a green `build` proves neither locking nor verification. Each of those needs its own command and its own red proof.
7. `ocx` 0.6.8 is the local binary; the repository binds the 0.7.0 canary only as a test input. Local and CI tooling run on 0.6.x.

## Technical Approach

### Architecture Changes

The repository gets this shape. Template-owned files are marked `(T)`, seeded files `(S)`.

```
.copier-answers.yml (T)  CLAUDE.md (T)  cliff.toml (T)  renovate.json (T)  .pre-commit-config.yaml (T)
.github/workflows/{verify-basic,verify-deep,deploy-site,claude,issues}.yml (T)   taskfiles/baseline.taskfile.yml (T)
taskfile.yml (S)  ocx.toml (S)  grimoire.toml (S)  AGENTS.md (S)  .gitleaks.toml (S)  .github/renovate-local.json (S)
taskfiles/{gradle,test,docs,scripts,gates}.taskfile.yml      repo-owned namespaces (gates holds gates:prove)
scripts/{gradle_run,version_records,wrapper_check,junit_collect,gate_proof}.py  scripts/wintest.sh  scripts/tests/
settings.gradle.kts  build.gradle.kts  gradle.properties  gradle/{libs.versions.toml,verification-metadata.xml,verification-keyring.keys,wrapper/}
gradlew  gradlew.bat  gradle.lockfile  config/checkstyle/checkstyle.xml
build-logic/                    included build holding the convention plugins (one verification-metadata.xml, the root one, covers it)
ocx-sdk/                        :ocx-sdk, sh.ocx:ocx-sdk, module and package root sh.ocx.sdk
ocx-gradle-plugin/              :ocx-gradle-plugin, plugin id sh.ocx, package sh.ocx.gradle, Java
agentic/rules/java-library.md   repo-owned deviations from the JVM lore
```

How a Gradle command reaches a JDK. `ocx exec -g test` composes every JDK of the group into one environment, and each JDK package sets `JAVA_HOME` and `PATH`, so a plain exec cannot tell Gradle which JDK is which. `scripts/gradle_run.py` is the single entry point: it asks `ocx` for the per-package rows, exports one variable per JDK (`JDK_TEMURIN_17`, `JDK_TEMURIN_21`, `JDK_TEMURIN_25`, `JDK_TEMURIN_26`, `JDK_CORRETTO_21`), points `JAVA_HOME` at Temurin 25 for Gradle itself, and starts `gradlew` (`gradlew.bat` on Windows). `gradle.properties` lists the variables in `org.gradle.java.installations.fromEnv` and switches `auto-detect` and `auto-download` off. The script reads rows of the `ocx` report and computes no store path (SDK-WRAP-01). Step CW.4 finds out by experiment how the rows look and fixes the exact mechanism.

```mermaid
flowchart LR
  accTitle: From a task to a JDK
  accDescr: A root task calls gradle_run.py, which asks ocx for the JDK rows, exports one variable per JDK, and starts the wrapper on Temurin 25. Gradle finds the other JDKs through the fromEnv property.
  T["task gradle:run"] --> S["scripts/gradle_run.py"]
  S --> O["ocx env rows per JDK package"]
  O --> S
  S --> G["gradlew on Temurin 25 JAVA_HOME"]
  G --> F["fromEnv: JDK_TEMURIN_17 ... JDK_CORRETTO_21"]
```

### Key Decisions

| Decision | Rationale |
|----------|-----------|
| A contract wave `CW` renders the baseline, writes `ocx.toml` and `ocx.lock`, the ignore files and the JDK hand-off script, and commits them whole. | `copier` cannot render a subset, and no Gradle step can run before a JDK hand-off exists. The seeded hub files the render stubs (`taskfile.yml`, `AGENTS.md`, `.gitleaks.toml`) are edited later only by P3, which declares them. |
| Three pipelines: P1 repository files and scripts, P2 Gradle build and `build-logic`, P3 integration. P1 and P2 run in parallel in wave 1. | Their file sets are disjoint (see the table). P3 owns every file that composes or regenerates: root taskfile, `taskfiles/`, `AGENTS.md`, `CODEOWNERS`, lock and verification files, grim output. A single serial pipeline would lose the P1 and P2 overlap and nothing else. |
| Task and Gradle names are fixed here, so P3 wires tasks while P2 is still building. Gradle: `lint`, `test`, `testJdk17`, `testJdk21`, `testJdk26`, `testCorretto21`, `testBasic`, `testDeep`, `jacocoTestCoverageVerification`, `verifyNoRuntimeDependencies`, `validatePlugins`, `check`, `assemble`. The convention plugin creates `lint` as an empty lifecycle task in P2.1, and every later step attaches its gate to it. | They are the seam between two parallel pipelines. A step that wants a different name returns `infeasible` and the orchestrator re-plans. |
| The basic tier is `test` (Temurin 25) plus `testJdk17`. The deep tier is all five legs. `check` runs lint, the basic tier and the coverage verification. | The floor and the toolchain are the two legs worth a pull-request wait. The other three legs are vendor and version breadth for the nightly deep run. |
| The coverage floor (90 percent line and branch, JAVA-TEST-10) is enforced on `:ocx-sdk` and on the Temurin 25 leg only. The plugin module has no percentage floor. | CI-08 asks for coverage on one leg. For a plugin the lore's gate of record is the TestKit matrix, which is T5. |
| The version records live in `gradle.properties` as `ocx-sdk.sdkgen`, `ocx-sdk.minimum-ocx` and `ocx-sdk.tested-ocx`. The `sdkgen` value is empty until T3, and `scripts/version_records.py` prints a loud "sdkgen not pinned yet" line and exits 0 while it is empty. | The key names mirror the Rust SDK's `[package.metadata.ocx-sdk]` table. The empty value keeps the key surface stable for T3. |
| JDK keys in `ocx.toml` are `temurin-17`, `temurin-21`, `temurin-25`, `temurin-26` and `corretto-21`, all in `[group.test.tools]`. The tool builds that need only Temurin 25 (`ci:lint`, `ci:build`) call `gradle_run.py --legs 25`, which pulls that one package. | CI installs `default,<role>`, so the lint job does not have the test group. Pulling one JDK instead of five keeps the lint job small. |
| Spotless formats Java (google-java-format) and the Kotlin build scripts (ktlint). detekt and the other `kotlin-quality` linters are not wired. | `build-logic` needs Kotlin DSL only because precompiled script plugins do. The deviation is written in `agentic/rules/java-library.md` (lore conflict C-14). |
| `gradle:wrapper-check` replaces `wrapper-validation`. It compares the committed wrapper jar with a table of known sha256 values and requires `distributionSha256Sum`. | The workflows are template-owned (lore conflict C-12). The gap goes to `ocx-sh/conventions` through T8. |
| `.github/CODEOWNERS` covers the lock files and the verification metadata, and the deviation rule records that the unattended run lands on `main` with no reviewer. | GRADLE-DEP-15 asks for a human reviewer of every regeneration diff. The mandate lands without a pull request (lore conflict C-8). |
| JSpecify is `compileOnly` with `requires static org.jspecify` unless ADR 0001 says otherwise. The generated-source directory is not created in T1. If ADR 0001 exists when P2.3 runs, P2.3 records its directory, sub-choices and contracts in its commit body, and P2.4 and P2.6 apply the Spotless, Checkstyle and JaCoCo exclusion or inclusion it implies, each with a stated reason (JAVA-LINT-03). If it is absent, T3 owns them. | JAVA-API-15 text, lore conflict C-9. The ADR can land before T1 executes because T2 runs in parallel with T1. |
| No plugin or library version is written from memory. Each step names the tool and looks the newest release up against its registry in that step (JAVA-TEST-12, GRADLE-DEP-18): take the highest version in the `<versions>` list of `maven-metadata.xml` that has no `-M`, `-RC`, `-alpha`, `-beta`, `-SNAPSHOT` or `-ea` qualifier, never the `<release>` or `<latest>` tag, which include pre-releases. The step records the lookup in its commit body, ending with the words "pre-release filtered". | Lore rule. The plan therefore carries no version for Error Prone, NullAway, Checkstyle, Spotless, JUnit, JaCoCo or any plugin. A `<release>` tag can name a JUnit milestone. |
| Spotless is applied once, at the root project, with targets that cover `ocx-sdk/**/*.java`, `ocx-gradle-plugin/**/*.java` and `**/*.gradle.kts` including `build-logic`. The root `lint` and `check` aggregate `:spotlessCheck` and the module tasks of the same name. | A root-applied Spotless reaches the build scripts of `build-logic`, which a per-module one cannot, and avoids the known Spotless failure `Cannot set the value of task ... property 'taskService'` when the plugin sits on sibling projects but not on their parent. |
| `scripts/` code is Python with `unittest`, run by `task scripts:test`. | Same as the Rust SDK; it needs no tool beyond `python3`. |

## Component Contracts

<!--
C-IDs are stable join keys. Each contract is testable by one command and its exit code or output.
"Red" means: plant the named violation, run the command, see it fail, revert.
-->

Baseline and repository files

- **C-001** Conventions render — `.copier-answers.yml` records `_commit: v0.3.8`, `_src_path: https://github.com/ocx-sh/conventions.git`, profile `full`, `bazel: false`, `languages: [jvm]`, `repo_owner: ocx-sh`, `repo_name: ocx-sdk-java`, the three-OS `deep_os`, `submodules: false`, `repo_workflows: false`, `zizmor_ignore: []`, `theme_bundle: true` and the `site` block of the brief. The render writes 24 new files, `.copier-answers.yml` among them, and leaves the tracked `grimoire.toml` unchanged (`git diff --exit-code grimoire.toml`, because copier skips a seeded file that exists). All 24 are tracked. `ocx exec -- task baseline:check` exits 0. Red: add a blank line to `.pre-commit-config.yaml`; the task exits non-zero and names the file.
- **C-002** `ocx.toml` and `ocx.lock` — `[tools]` holds `task`; `[group.lint.tools]` holds `prek`, `gitleaks`, `actionlint`, `grim`, `uv`; `[group.test.tools]` holds `ocx = "ocx.sh/ocx/cli:0.7.0-canary_20261217191837"`, `ocx-previous = "ocx.sh/ocx/cli:0.6.8_20261115222333"`, `temurin-17 = ocx.sh/adoptium/temurin:17.0.21`, `temurin-21 = ...:21.0.13`, `temurin-25 = ...:25.0.5`, `temurin-26 = ...:26.0.2`, `corretto-21 = ocx.sh/amazon/corretto:21.0.13`; `[group.docs.tools]` holds `node` and `pnpm`; `[group.release.tools]` holds `git-cliff`. Every ref is an exact `X.Y.Z` (a canary suffix is allowed), no `@sha256:`, no group other than `lint`, `test`, `build`, `docs`, `release`. `ocx.lock` is tracked (staged before the first `baseline:check` run) and `ocx lock --check` exits 0. Red: change one pin in `ocx.toml` without relocking; `ocx lock --check` exits non-zero. Red: set one ref to `:latest`; `task baseline:check` fails its pin check.
- **C-003** Root task surface — `task --list-all` shows `verify`, `ci:lint`, `ci:test`, `ci:build`, `ci:docs`, `ci:deep`, the baseline tasks (`setup`, `hooks:install`, `lock:check`, `grim:check`, `secrets`, `baseline:check`, `release:prepare`, `copier:update`) and the repo tasks `gradle:run`, `gradle:format`, `gradle:lock`, `gradle:wrapper-check`, `gradle:test-deep`, `scripts:test`, `scripts:records`, `gates:prove`, `test:windows`, `docs:check`. `task --summary ci:docs` contains the word "lighthouse". The root `taskfile.yml` includes `taskfiles/baseline.taskfile.yml` flat. Red: rename `ci:build`; `task baseline:check` fails its root-task check.
- **C-004** `grimoire.toml` and client files — `[bundles]` holds `code-docs-essentials`, `docs-essentials`, `jvm-essentials`, `ocx-sdk-essentials`, `ocx-theme`, `ci-essentials`, `ux-essentials`, all `ghcr.io/ocx-sh/lore/<name>:latest`; `[rules]` holds `java-library = "./agentic/rules/java-library.md"`; `options.clients` is `["claude", "opencode", "codex"]`. After `grim lock` and `grim install`, the files grim writes are committed and `ocx exec -- task lock:check` exits 0 on a clean tree. Red: edit one installed skill file without staging it; `task grim:check` exits non-zero.
- **C-005** Repo-owned deviation rule — `agentic/rules/java-library.md` has front matter with `paths:` globs and a table with the columns Rule, Deviation, Reason. It carries one row for each lore deviation T1 takes, each citing a rule ID that exists in the installed lore: zero runtime dependencies (JAVA-API-15, SDK-IDIOM-01 lists none), the unattended run and `CODEOWNERS` (GRADLE-DEP-15), the template-owned workflows and `gradle:wrapper-check` (GRADLE-CI-01, GRADLE-CI-09, GRADLE-CI-10, GRADLE-DEP-17), SpotBugs deferred (JAVA-LINT-10, JAVA-PLAT-10), the plugin's TestKit gate in place of a percentage (JAVA-TEST-10), Kotlin linters not applied to build scripts, the extra JDK 26 and Corretto legs (JAVA-PLAT-02), the dependency-analysis plugin not wired (GRADLE-DEP-04), japicmp arriving with T4 (JAVA-API-02), and the straight-to-`main` run that has no pull-request body (DOC-PLAIN-22, lore conflict C-17: the commit-trailer check stands in). The generated exit table (JAVA-API-14, lore conflict C-2) is not a row: it waits for ADR 0001 and T3. `python3 -m unittest scripts.tests.test_deviation_rule` exits 0. Red: delete one row's reason cell; the test fails.
- **C-006** Ignore and attribute files — `.gitignore` ignores `.gradle/`, `build/`, `target/`, `.claude/state/`, `__pycache__/`, `site/node_modules/`, `site/dist/`, `site/.astro/`, `site/src/content/`, `.kotlin/` and `*.class`. `.gitattributes` sets `* text=auto eol=lf`, `*.bat text eol=crlf`, `gradle/wrapper/gradle-wrapper.jar binary`. `git ls-files .serena` prints exactly `.serena/.gitignore` and `.serena/project.yml`. Check: `git check-ignore -v ocx-sdk/build/x.class` names `.gitignore`; after a full `check`, `git status --porcelain` is empty.
- **C-007** Published pages — `LICENSE` is the Apache-2.0 text. `README.md` and `CHANGELOG.md` each start with the two declaration comments (`doc_type: readme`, `doc_type: changelog`) inside the first 12 lines. `README.md` holds the line "tested against `ocx` 0.7.0". `python3 .claude/skills/docs-quality-reference/checks/doc_declaration.py README.md CHANGELOG.md` and `prose.py` and `page_type.py` on the same two files exit 0. Red: add a 30-word sentence to `README.md`; `prose.py` reports it.
- **C-008** Version records — `gradle.properties` holds `ocx-sdk.sdkgen` (empty), `ocx-sdk.minimum-ocx=0.7.0`, `ocx-sdk.tested-ocx=0.7.0`. `task scripts:records` exits 0 when `tested-ocx` equals the core `X.Y.Z` of the `ocx` binding in `ocx.toml` and the line in `README.md`, and prints "sdkgen not pinned yet" while the value is empty. Red: set `tested-ocx=0.7.1`; the task exits 1 with one line naming each disagreeing record.
- **C-009** JDK hand-off — `python3 scripts/gradle_run.py [--legs 25|all] <gradle args>` starts `gradlew` (`gradlew.bat` on Windows) with `JAVA_HOME` at Temurin 25 and one variable per requested JDK named from the `ocx.toml` key (`temurin-17` becomes `JDK_TEMURIN_17`), and exits with Gradle's exit code. It pulls only the packages of the requested legs. The values come from rows of the `ocx` report, not from a computed path. A leg whose package has no build for the host platform prints one loud "SKIPPED" line naming the leg and is left out. `python3 -m unittest scripts.tests.test_gradle_run` exits 0 over a captured report fixture and a fake `gradlew`. Red: a fixture report missing one leg makes the script exit non-zero with a message naming the key.

Gradle build

- **C-010** Wrapper — `gradle/wrapper/gradle-wrapper.properties` has a `-bin` `distributionUrl` for the Gradle line the step re-verified (9.9.4 unless `https://services.gradle.org/versions/current` says otherwise) and `distributionSha256Sum`; the wrapper jar sha256 is `621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8` for 9.9.4; `gradlew` is executable in git. `python3 scripts/gradle_run.py --legs 25 --version` prints the Gradle line and a JVM of 25. Red: change one hex digit of `distributionSha256Sum`; the wrapper refuses the download with a checksum failure.
- **C-011** Layout, settings and caches — `settings.gradle.kts` sets `rootProject.name = "ocx-sdk-java"`, `includeBuild("build-logic")`, includes `:ocx-sdk` and `:ocx-gradle-plugin` (directories `ocx-sdk` and `ocx-gradle-plugin`), and declares repositories once with `RepositoriesMode.FAIL_ON_PROJECT_REPOS`. `gradle.properties` holds `group=sh.ocx`, `version=0.1.0`, `org.gradle.caching=true`, `org.gradle.configuration-cache=true`, `org.gradle.parallel=true` and `org.gradle.jvmargs` containing `-Dfile.encoding=UTF-8`. No `allprojects {}` or `subprojects {}` block, no `buildSrc`, no `libs.` accessor inside `build-logic` script plugins. Check: `gradle_run.py help` run twice, the second output holds `Reusing configuration cache.` Red: put `org.gradle.caching=true` into `ocx-sdk/gradle.properties` only; the repository check in step P2.1 reports that an `org.gradle.*` key sits outside the build root.
- **C-012** Toolchains — a convention plugin declares toolchain 25 and `options.release = 17` and `options.encoding = "UTF-8"` on every `JavaCompile`. `gradle.properties` holds `org.gradle.java.installations.fromEnv` listing the five variables, and `auto-detect=false` and `auto-download=false`. `gradle_run.py -q javaToolchains` lists Temurin 17, 21, 25, 26 and Corretto 21 at the `ocx` paths. A compiled `.class` of `:ocx-sdk` has major version 61. Every launcher and compile toolchain names its vendor (`ADOPTIUM` for Temurin, `AMAZON` for Corretto), so the choice between the two Java 21 packages never rests on Gradle's vendor ranking. Red: with `./gradlew --stop` run first (the daemon caches toolchain configuration) or with `--no-daemon`, run `./gradlew -q javaToolchains` with the five variables unset; the build fails with a toolchain error and downloads nothing.
- **C-013** Module descriptor and null scope — `ocx-sdk/src/main/java/module-info.java` declares `module sh.ocx.sdk`, exports only `sh.ocx.sdk`, requires `static org.jspecify` (scope per ADR 0001 if it exists), and carries `@NullMarked` exactly once: `grep -c '@NullMarked' ocx-sdk/src/main/java/module-info.java` prints 1. `:ocx-gradle-plugin` has a `package-info.java` with `@NullMarked` in `sh.ocx.gradle` and a manifest `Automatic-Module-Name: sh.ocx.gradle` with the reason written beside it. `jar --describe-module --file ocx-sdk/build/libs/<jar>` names `sh.ocx.sdk`. The unit tests run on the class path, where `getModule().getDescriptor()` is null, so `ModuleDescriptorTest` reads the compiled `module-info.class` of the main output with `ModuleDescriptor.read(...)` and asserts name `sh.ocx.sdk`, exactly the export `sh.ocx.sdk` and `requires static org.jspecify`. Red: remove the export line; `ModuleDescriptorTest` fails.
- **C-014** Error Prone and NullAway — both run inside `javac` on every shipped Java module. NullAway uses `OnlyNullMarked=true` in exactly one place. The 13 checks of JAVA-LINT-02 (`DefaultLocale`, `StringCaseLocaleUsage`, `EqualsMissingNullable`, `FieldMissingNullable`, `VoidMissingNullable`, `CatchingUnchecked`, `UnusedException`, `ConstantPatternCompile`, `UnnecessaryDefaultInEnumSwitch`, `InterruptedExceptionSwallowed`, `BanSerializableRead`, `BanJNDI`, `DefaultCharset`) are at `ERROR`. Red: a method annotated non-null that returns `null` fails `:ocx-sdk:compileJava` with a NullAway message. Red: `"x".toLowerCase()` fails with `StringCaseLocaleUsage`.
- **C-015** One home for `-Werror` — a single convention plugin sets `-Werror` with the enumerated `-Xlint` keys `this-escape,identity,restricted,removal,missing-explicit-ctor,dangling-doc-comments,output-file-clash,lossy-conversions`. No `-Xlint:all` anywhere, no second file mentions `-Werror`. Check: `git grep -l -e '-Werror' -- build-logic ocx-sdk ocx-gradle-plugin` prints one file. Red: a call to a method marked for removal fails `compileJava` under the `removal` key.
- **C-016** Checkstyle — `config/checkstyle/checkstyle.xml` is committed and named by `configFile`, never resolved from the jar archive, and it is not byte-identical to the upstream ruleset. `checkstyleMain` and `checkstyleTest` attach to the `lint` task P2.1 created, for both modules. Red: a tab-indented line or a missing Javadoc on a public type, per the committed rules, fails `checkstyleMain`.
- **C-017** Spotless — applied once at the root project. The root `:spotlessCheck` covers `ocx-sdk` and `ocx-gradle-plugin` Java (google-java-format, version pinned, `cleanup` written explicitly) and `**/*.gradle.kts` (ktlint) including `build-logic`. It is a dependency of the root `lint` and `check` with `isEnforceCheck` left on. `spotlessCheck` and `checkstyleMain` agree on the skeleton. `spotlessApply` repairs a violation. Red: an unused import in `:ocx-sdk` fails `spotlessCheck` and `check`; `spotlessApply` makes both pass again.
- **C-018** Test legs — JUnit is major 6. Test tasks `test` (Temurin 25), `testJdk17`, `testJdk21`, `testJdk26`, `testCorretto21` exist in each module, each on its launcher. Since Gradle 9.0 a custom `Test` task is not wired to the test source set, so each leg is built from the built-in task: `testClassesDirs = tasks.test.get().testClassesDirs`, `classpath = tasks.test.get().classpath`, `useJUnitPlatform()` and a `javaLauncher`. Aggregates `testBasic` (`test`, `testJdk17`) and `testDeep` (all five) exist. One test asserts that the JVM running it matches the leg (feature number and vendor, passed as system properties). `junit-platform.properties` keys all start with `junit.jupiter.` or `junit.platform.`. A leg that discovers no tests fails. Red: set the expected feature of `testJdk21` to 22; that leg fails and the others pass. Red: filter the leg to an unknown tag; Gradle fails for "no tests". Red: delete the `testClassesDirs` and `classpath` wiring of one leg; the leg fails, or `junit_collect.py` exits 1 for the missing result, and never looks green (Gradle skips a task with no test sources as NO-SOURCE, and `failOnNoDiscoveredTests` only fires when sources are present).
- **C-019** Coverage floor — `jacocoTestCoverageVerification` on `:ocx-sdk` enforces 90 percent line and 90 percent branch coverage, the numbers live in the convention plugin, and `check` depends on it. JaCoCo is off on the legs other than `test`. No `enabled =` or `onlyIf` surrounds the rule. Red: add an uncovered branch to the placeholder class; the verification fails with the missed ratio.
- **C-020** Dependency gate — `:ocx-sdk:verifyNoRuntimeDependencies` fails when the resolved `runtimeClasspath` holds any module or project component, or when `api`, `implementation` or `runtimeOnly` declares one. It passes with the `compileOnly` JSpecify. The task also runs for `:ocx-gradle-plugin`, where `gradleApi()` (a file dependency, not a module) is allowed. It is wired into `lint`. It is configuration-cache safe (C-011): the task reads no `Project` or `Configuration` object in its action. It takes `configurations.runtimeClasspath.incoming.resolutionResult.rootComponent` (or an artifact collection) as a lazy `@Input` provider, and the declared `api`, `implementation` and `runtimeOnly` dependencies as a set of strings. Check: a second run with `verifyNoRuntimeDependencies` in the task graph prints `Reusing configuration cache.`. Red: add `implementation` of any Maven Central library to `:ocx-sdk`; the gate fails naming the coordinate. Remove it; the gate passes.
- **C-021** Dependency locking — three places lock, because a convention plugin cannot lock the build that holds it. (1) The convention plugin sets `dependencyLocking { lockAllConfigurations() }` for the project configurations of each module, and `lockMode = LockMode.STRICT` once the lock files are committed (P3.3 flips it; before that the default `LENIENT` mode keeps every build running with no lock state). (2) `build-logic/build.gradle.kts` sets the same stanza, so the compile and runtime classpaths of `build-logic` (Error Prone, NullAway, Spotless and Kotlin plugin jars) are locked. (3) `lockAllConfigurations()` skips buildscript classpaths, so every build script root that resolves one (the root `build.gradle.kts` and `build-logic/build.gradle.kts`, and `settings.gradle.kts` if it declares plugins) carries `buildscript { configurations.classpath { resolutionStrategy.activateDependencyLocking() } }`. In the final state `STRICT` makes a configuration with no lock state fail, where the default `LENIENT` passes silently. Committed: `gradle.lockfile` (root, per module and `build-logic`) and `buildscript-gradle.lockfile` (each root that resolves a buildscript classpath). `task gradle:lock` regenerates them from one real run, `check testDeep assemble javadoc` on all legs with `--write-locks`, because `dependencies` resolves one project only and a custom resolve-all task is not configuration-cache compatible. A failed build leaves the old lockfile in place, so the command's success is checked before the files are trusted. Red: edit one version in `ocx-sdk/gradle.lockfile`; the next resolution fails with a lock-state mismatch. Red: edit one version in `build-logic/gradle.lockfile` and one in `buildscript-gradle.lockfile`; each fails the next build.
- **C-022** Dependency verification — exactly one metadata file, `gradle/verification-metadata.xml` at the root, is committed. Gradle uses the current build's file for the root, the subprojects and every included build, and ignores a file inside an included build, so `build-logic` has none (if the build-logic red proof of P3.3 shows Gradle 9.9.4 reading one, the step records it and adds it). It is bootstrapped from the root with `--write-verification-metadata sha256,pgp --export-keys` over a real run, `check testDeep assemble javadoc` on all legs, never `--dry-run` or `help`, which miss resolution at task execution time (Checkstyle, the JaCoCo agent, the Spotless formatters). One keyring file is committed, `gradle/verification-keyring.keys` (armored, recorded as `<keyring-format>armored</keyring-format>`), so CI needs no key server; if the binary `.gpg` form is used instead, `.gitattributes` marks it `binary`. The file holds checksum entries (sha256 or sha512 only), `trusted-key` entries with 40-hex fingerprints, and `ignored-key` entries. No `<md5` or `<sha1`. Every entry with `origin="Generated by Gradle"` and every `ignored-key` (a key that could not be fetched) is reviewed and justified in the commit body. `task secrets` exits 0 over it. Red: change one checksum of an unsigned artifact; a build that resolves it fails verification. Red: change one `trusted-key` entry; a build that resolves an artifact signed by it fails. Red: remove an entry; Gradle reports a missing checksum or key.
- **C-023** Plugin skeleton — `:ocx-gradle-plugin` applies `java-gradle-plugin` from the build file P2.1 writes (so the module compiles from the first step), declares plugin id `sh.ocx` with implementation class `sh.ocx.gradle.OcxPlugin`, `Plugin<Project>`, and the apply does nothing yet. It sets `validatePlugins { enableStricterValidation = true }` and has one test that applies the plugin to a `ProjectBuilder` project. It imports no Gradle type from an `internal` package. `:ocx-gradle-plugin:validatePlugins` exits 0. Red: a task class with an unannotated property fails `validatePlugins` with `missing_annotation`.
- **C-024** Javadoc and artifacts — `javadoc` of both modules succeeds, and `assemble` writes the jar of each module. `ocx-sdk/build/libs/<jar>` holds `module-info.class` (`jar tf` lists it) and `jar --describe-module --file` names `sh.ocx.sdk`.
- **C-025** `check` wiring — `gradle_run.py help` shows nothing; `gradle_run.py check --dry-run` lists the root `:spotlessCheck` and, for `:ocx-sdk`, `checkstyleMain`, `checkstyleTest`, `compileJava`, `javadoc`, `verifyNoRuntimeDependencies`, `test`, `testJdk17`, `jacocoTestCoverageVerification`, and for `:ocx-gradle-plugin` the same without the coverage task plus `validatePlugins`. `lint` is the aggregate of every non-test verification: the empty lifecycle task of P2.1 in each module, plus the root `lint` that depends on `:spotlessCheck`, `:ocx-sdk:lint` and `:ocx-gradle-plugin:lint`. Red: remove `testJdk17` from `testBasic`; the dry-run list loses it and the proof in step P2.8 fails.

Tasks and CI

- **C-026** `verify` — `task verify` runs, in this order, `ci:lint`, `lock:check`, `baseline:check`, `secrets`, `workflows:lint`, `ci:test`, `ci:docs`, the sequence `verify-basic` runs. `ocx exec -- task verify` exits 0 on a clean committed tree.
- **C-027** `ci:lint` — runs `scripts:test`, `scripts:records`, `gradle:wrapper-check`, and Gradle `lint` through `gradle_run.py --legs 25`. It works with only `default,lint` installed (the Temurin 25 package is pulled by `gradle_run.py`, not by the group install). Red: an unused import, a missing `distributionSha256Sum`, a skewed `tested-ocx` and a runtime dependency each fail it, with the failing task named in the output.
- **C-028** `ci:test` — creates `target/reports/junit/`, runs `testBasic` and `jacocoTestCoverageVerification` through `gradle_run.py`, and then (also after a test failure) runs `scripts/junit_collect.py`. After the run, `target/reports/junit/*.xml` holds one file per module and test task, for example `ocx-sdk-test.xml` and `ocx-sdk-testJdk17.xml`, each a valid JUnit XML document with at least one test case. Red: a failing test leaves the XML in place and `ci:test` exits non-zero.
- **C-029** `ci:build` — runs `assemble` and exits 0.
- **C-030** `ci:docs` — prints a line that names Lighthouse and says the docs-quality gate stands in until T6, then runs `docs:check`: the docs-quality scripts `doc_declaration.py`, `prose.py`, `page_type.py` and `links_raw.py` over `README.md` and `CHANGELOG.md`, and markdownlint through `ocx exec -g docs -- npx --yes markdownlint-cli2@<pin> --config .claude/skills/docs-quality-reference/checks/markdownlint.jsonc README.md CHANGELOG.md`. Exits 0. Red: remove the declaration comment from `README.md`; the task exits non-zero.
- **C-031** `ci:deep` — creates `target/reports/junit/`, runs `gradle:test-deep` (`testDeep` on all five legs, through `gradle_run.py --legs all` directly: the deep job installs `default,test`, so no `ocx exec -g test` hop is needed, and a composed group environment holds two `ocx/cli` entries and five JDKs, which is not a safe place to run the script), `junit_collect.py`, and `gates:prove`, which runs on Linux only and prints one skip line on macOS and Windows. A task that needs a tool of another group still calls `ocx exec -g <group>`, as the Rust SDK's `ci:deep` does with cargo-deny. Every task body works on Linux, macOS and Windows: `{{.PYTHON}}` is `python` on Windows, Gradle starts as `gradlew.bat`, no `bash`-only syntax.
- **C-032** `gates:prove` — `python3 scripts/gate_proof.py` copies the tracked tree to a scratch directory, applies each planted violation in turn (unused import, Checkstyle violation, null return, `StringCaseLocaleUsage`, removal-lint call, a runtime dependency, an uncovered branch, an edited lock line, an edited checksum in the root `gradle/verification-metadata.xml`, a tampered wrapper jar byte, an unannotated plugin task property, a skewed `tested-ocx`), runs the one command that should catch it, and passes only when every case exits non-zero with its expected marker text. It prints one line per case. The task guards on the OS and runs on Linux only, printing one skip line elsewhere, because `scripts/wintest.sh` never exercises it and the tracked-tree copy, executable bits and `gradlew.bat` are untested on Windows; the one-time red proofs of each step stay in its commit body. Red: remove the lock-edit case's expected marker from the table; the harness reports that case as "caught nothing it expected" and exits 1.
- **C-033** Windows and local runs — `scripts/wintest.sh` stages the tree under `OCX_WINTEST_DIR` on a Windows drive and runs the scripts tests and `gradle_run.py help` through `cmd.exe`; `task test:windows` prints one skip line and exits 0 when the variable is unset. Task bodies carry no `python3` literal and no `./gradlew` literal.
- **C-034** Wrapper check — `python3 scripts/wrapper_check.py` exits 0 when `gradle-wrapper.properties` has `distributionSha256Sum` and a `-bin` URL and the sha256 of `gradle-wrapper.jar` equals the table entry for that Gradle version. `--refresh <version>` prints the table line from `https://services.gradle.org/versions/all`. Red: flip one byte of the jar; exit 1 naming both hashes. Red: delete `distributionSha256Sum`; exit 1.
- **C-035** `AGENTS.md` and `CODEOWNERS` — `AGENTS.md` holds no `TODO`, lists each root task and each repo task of C-003 with one line, names the layout above, and says how `gradle_run.py` finds the JDKs. Every task name it backticks appears in `task --list-all`. `.github/CODEOWNERS` assigns `gradle.lockfile`, `buildscript-gradle.lockfile`, `gradle/verification-metadata.xml` and `build-logic/` to `@michael-herwig`. Red: add a backticked non-existent task to `AGENTS.md`; the check in step P3.5 fails.
- **C-036** Clean clone — in a fresh `git clone` of the final commit into an empty directory, `ocx exec -- task setup` then `ocx exec -- task verify` exit 0, and `git status --porcelain` is empty afterwards.

## User-Experience Scenarios

| ID | Action | Expected outcome | Error cases |
|---|---|---|---|
| S-001 | A contributor clones the repository, runs `ocx exec -- task setup`, then `ocx exec -- task verify`. | Tools, JDKs and hooks install; `verify` exits 0; JUnit XML sits in `target/reports/junit/`. | `ocx` missing: `AGENTS.md` says how to get it. A registry blip during a pull fails with the `ocx` message; a rerun succeeds. |
| S-002 | A contributor runs one Gradle command: `task gradle:run -- :ocx-sdk:test`. | Gradle starts on Temurin 25; `fromEnv` finds the other JDKs. | A leg's JDK has no build for the platform: one `SKIPPED` line names it. The `ocx` pull fails: exit non-zero, message names the package. |
| S-003 | A contributor adds a runtime dependency to `:ocx-sdk`. | `task ci:lint` fails in `verifyNoRuntimeDependencies` naming the coordinate. | Without that gate the lock file and the verification metadata would also reject the new artifact; each fails on its own. |
| S-004 | A contributor misformats a Java file. | `task ci:lint` fails in `spotlessCheck`; `task gradle:format` repairs it; `ci:lint` passes. | A formatter conflict with Checkstyle: the committed Checkstyle rules are tuned to google-java-format, and step P2.4 proves both pass on the skeleton. |
| S-005 | A contributor edits a template-owned file, such as `.pre-commit-config.yaml`. | `task baseline:check` fails naming the file and the re-render diff. | The recorded `_commit` is unreachable: the task says so; the fix is `task copier:update`. |
| S-006 | A contributor bumps a plugin or library version. | `task gradle:lock` regenerates the lock files and the verification metadata; the diff goes through `CODEOWNERS`; `task ci:lint` passes. | Bump without regenerating: resolution fails with a lock-state or missing-checksum error. |
| S-007 | A contributor runs the deep tier locally: `ocx exec -- task ci:deep`. | All five legs pass, and on Linux `gates:prove` shows every case caught (macOS and Windows print a skip line for it). | A leg unavailable on the platform: `SKIPPED` line, run continues. A case caught nothing: `gates:prove` exits 1. |
| S-008 | A contributor edits `gradle-wrapper.properties` or the wrapper jar. | `task gradle:wrapper-check` fails in `ci:lint`. | The table has no entry for a new Gradle version: the message prints the `--refresh` command to run. |
| S-009 | A Windows contributor runs the deep tasks from `cmd.exe` or PowerShell. | `gradlew.bat` and `python` are used; the same legs run. | `bash` absent: no task body needs it. |
| S-010 | The orchestrator pushes the track to `main`. | `verify-basic` is green on the head, including `basic-gate`. `deploy-site` may be red until the owner sets the Bunny secret; that is expected and not a T1 failure. | A red `lint`, `test` or `docs` job is a real failure: reproduce it locally, fix, push again. |

## Interface changes

The repository's task names, the Gradle task names that the tasks call, the `gradle.properties` record keys and the JDK environment variables are new surfaces. No command of `ocx` and no wire format changes.

::::interface-change[Root and repo task names]{#ic-task-names surface=repo-tasks kind=added compat=compatible}
| Task | Meaning |
|---|---|
| `verify`, `ci:lint`, `ci:test`, `ci:build`, `ci:docs`, `ci:deep` | The six root tasks the conventions check requires |
| `gradle:run`, `gradle:format`, `gradle:lock`, `gradle:wrapper-check`, `gradle:test-deep` | Gradle entry points through `scripts/gradle_run.py` |
| `scripts:test`, `scripts:records`, `gates:prove`, `docs:check`, `test:windows` | Script tests, record check, red-proof replay, docs gate, Windows run |

:::example[Run one Gradle task through the hand-off]{#ex-gradle-run mode=pseudo shape=cli}
```console
$ ocx exec -- task gradle:run -- :ocx-sdk:test
<Gradle runs on Temurin 25 and the :ocx-sdk test task passes>
```
:::
::::

:::evidence[Task surface is checked by baseline:check]{#ev-task-names level=black-box source=planned result=not-run covers=ic-task-names step=P3.1}
Test: task_list_all_names_every_root_task
Step P3.1 writes it as a script test over `task --list-all`.
:::

::::interface-change[Version record keys and JDK variables]{#ic-records surface=repo-config kind=added compat=compatible}
| Key or variable | Where | Value now |
|---|---|---|
| `ocx-sdk.sdkgen` | `gradle.properties` | empty until T3 |
| `ocx-sdk.minimum-ocx` | `gradle.properties` | `0.7.0` |
| `ocx-sdk.tested-ocx` | `gradle.properties` | `0.7.0` |
| `JDK_TEMURIN_17`, `JDK_TEMURIN_21`, `JDK_TEMURIN_25`, `JDK_TEMURIN_26`, `JDK_CORRETTO_21` | environment set by `scripts/gradle_run.py`, read through `org.gradle.java.installations.fromEnv` | JDK home per leg |

:::example[Record keys]{#ex-records mode=pseudo shape=config}
```properties
ocx-sdk.sdkgen=
ocx-sdk.minimum-ocx=0.7.0
ocx-sdk.tested-ocx=0.7.0
```
:::
::::

:::evidence[Records agree across files]{#ev-records level=unit source=planned result=not-run covers=ic-records step=P1.3}
Test: records_disagree_when_tested_ocx_differs
Step P1.3 writes it.
:::

:::not-verified{#nv-1}
- No shipped code runs yet; each example above is a sketch until the step that owns it runs it.
- Windows behaviour is covered by CI deep and `scripts/wintest.sh` only; the local host may lack `ocx`, which the wintest step reports as a skip.
:::

## Parallelization

Pipelines cut along file sets, not features. The contract wave `CW` runs first and every pipeline runs after it. P1 and P2 are disjoint and run in parallel in wave 1. P3 owns the hub and generated files and runs alone in wave 2.

| Pipeline | Scope | Expected Files | Wave | Depends on | Marks | Status |
|----------|-------|----------------|------|------------|-------|--------|
| P1 | Covers C-004, C-005, C-007, C-008, C-028, C-033, C-034, S-008 | `grimoire.toml`, `agentic/rules/java-library.md`, `LICENSE`, `README.md`, `CHANGELOG.md`, `scripts/version_records.py`, `scripts/wrapper_check.py`, `scripts/junit_collect.py`, `scripts/wintest.sh`, `scripts/tests/test_deviation_rule.py`, `scripts/tests/test_version_records.py`, `scripts/tests/test_wrapper_check.py`, `scripts/tests/test_junit_collect.py`, `scripts/tests/test_wintest.py`, `scripts/tests/fixtures/**` | 1 | — | | merged |
| P2 | Covers C-008, C-010, C-011, C-012, C-013, C-014, C-015, C-016, C-017, C-018, C-019, C-020, C-021, C-023, C-024, C-025, S-002, S-003, S-004 | `gradlew`, `gradlew.bat`, `gradle/wrapper/**`, `gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `build-logic/settings.gradle.kts`, `build-logic/build.gradle.kts`, `build-logic/src/**`, `config/checkstyle/**`, `ocx-sdk/build.gradle.kts`, `ocx-sdk/src/**`, `ocx-gradle-plugin/build.gradle.kts`, `ocx-gradle-plugin/src/**` | 1 | — | hard | merged |
| P3 | Covers C-001, C-002, C-003, C-004, C-021, C-022, C-026, C-027, C-028, C-029, C-030, C-031, C-032, C-033, C-035, C-036, C-006, C-009, S-001, S-005, S-006, S-007, S-009, S-010 | `taskfile.yml`, `settings-gradle.lockfile`, `taskfiles/gradle.taskfile.yml`, `taskfiles/test.taskfile.yml`, `taskfiles/docs.taskfile.yml`, `taskfiles/scripts.taskfile.yml`, `taskfiles/gates.taskfile.yml`, `AGENTS.md`, `.github/CODEOWNERS`, `.gitleaks.toml`, `.gitattributes` (only if the binary keyring form is used), `grimoire.lock`, `.claude/**` and `.opencode/**` and `.agents/skills/**` and `opencode.json` (grim output), `gradle.lockfile`, `ocx-sdk/gradle.lockfile`, `ocx-gradle-plugin/gradle.lockfile`, `build-logic/gradle.lockfile`, `buildscript-gradle.lockfile`, `build-logic/buildscript-gradle.lockfile`, `gradle/verification-metadata.xml`, `gradle/verification-keyring.keys`, `ocx.lock` (only if `ocx lock --check` asks for a relock), `scripts/gate_proof.py`, `scripts/tests/test_gate_proof.py`, `scripts/tests/test_task_surface.py`, `scripts/tests/test_agents_md.py` | 2 | P1, P2 | review | merged |

The contract wave builds C-001, C-002, C-006 and C-009; P3 re-verifies them in the integration step P3.6, which is why they sit in P3's Scope.

```mermaid
graph TD
    accTitle: Pipeline waves
    accDescr: The contract wave runs first. P1 and P2 run in parallel in wave 1. P3 integrates in wave 2 after both.
    CW["Contract wave CW: render, ocx.toml, ignore files, JDK hand-off"]
    subgraph W1["Wave 1 - parallel"]
        P1["P1 repository files and scripts"]
        P2["P2 Gradle build and gates"]
    end
    subgraph W2["Wave 2"]
        P3["P3 integration: tasks, locks, proofs"]
    end
    CW --> P1
    CW --> P2
    P1 --> P3
    P2 --> P3
```

**Critical path:** CW → P2 → P3. P2 is the longest chain, eight steps of which seven run Gradle, so it bounds wall-clock time.

**Shippable after wave:** 2. Wave 1 leaves the template's stub `taskfile.yml`, so `task verify` does not exist yet; the repository builds through `gradle_run.py` but nothing composes the gate. Wave 2 is the first shippable state.

## Implementation Steps

> **Contract-first TDD:** the contract wave commits the seams every pipeline needs, and inside each step the work is Specify then Implement. A step that changes behaviour runs the tests it wrote or touched once, with the narrowest command, never the full `task verify`. The run's two full gates are the integration gate (step P3.6) and the release gate (`/hex-finalize`). A "red proof" in a step means: plant the violation, run the one command, see it fail for the stated reason, revert the plant, see it pass. The step records the red output in its commit body.

### Contract wave

The contract wave is one serial chain. It is not made of stubs, because the template render and the JDK hand-off cannot be stubbed: every later step needs the real files.

- [ ] **CW.1 Render the conventions baseline**
  - Goal: write the 24 new template files, `.copier-answers.yml` among them, and replace the owner's empty stubs.
  - Files: `.copier-answers.yml`, `AGENTS.md`, `CLAUDE.md`, `cliff.toml`, `renovate.json`, `taskfile.yml`, `ocx.toml`, `grimoire.toml` (kept, already tracked), `.gitleaks.toml`, `.pre-commit-config.yaml`, `.github/**` (workflows, issue templates, `zizmor.yml`, `renovate-local.json`), `taskfiles/baseline.taskfile.yml`, and the five `.gitattributes` under `.claude`, `.agents` and `.opencode`. Exact paths of the five: `.agents/skills/.gitattributes`, `.claude/rules/.gitattributes`, `.claude/skills/.gitattributes`, `.opencode/rules/.gitattributes`, `.opencode/skills/.gitattributes`.
  - Covers: C-001
  - Details: write the answers file from the brief into the scratch directory (not the repository). Delete the untracked empty `ocx.toml` and `ocx.lock` first, so the seeded `ocx.toml` is written (copier skips files that exist). Run `uvx --from copier==9.18.2 copier copy --defaults --trust --data-file <answers> --vcs-ref v0.3.8 https://github.com/ocx-sh/conventions.git .`. Do not use `scripts/adopt.sh`. Do not touch `grimoire.toml` (copier skips it; `git diff --exit-code grimoire.toml` proves it). Expect 24 new files. Commit them whole. Check: `git status --porcelain` lists no stray file, `.copier-answers.yml` shows `_commit: v0.3.8`.
- [ ] **CW.2 `ocx.toml` and `ocx.lock`**
  - Goal: the tool groups of C-002, locked.
  - Files: `ocx.toml`, `ocx.lock`
  - Covers: C-002
  - Details: start from the seeded `ocx.toml` and the Rust SDK's pins for task, prek, gitleaks, actionlint, grim, uv, node, pnpm and git-cliff. Confirm each tag exists with `ocx --remote index list <package>` before writing it; the JDK, `ocx` and `ocx-previous` pins come from the brief. Run `ocx lock`, then `ocx lock --check`, and stage `ocx.lock` before any `baseline:check` run so the tracked-lock check can pass. Red proof: edit a pin, see `ocx lock --check` fail, revert. Red proof: temporarily set one ref to `:latest` and run `ocx exec -- task baseline:check`; the pin check fails; revert. Run `ocx exec -- task baseline:check` and keep its output: the drift and pin parts pass, and any remaining finding is one a later step clears: the root-task and lighthouse findings (P3.1) and the missing `ocx-theme` bundle of `grimoire.toml`, check C-006 of the conventions repository while `theme_bundle` is true (P1.1). Name those findings and their owners in the commit body.
- [ ] **CW.3 Ignore and attribute files, `.serena`**
  - Goal: a tree where build output never shows as untracked.
  - Files: `.gitignore`, `.gitattributes`, `.serena/.gitignore`, `.serena/project.yml`
  - Covers: C-006
  - Details: extend the tracked `.gitignore` (it holds one line, `.claude/state/`, which stays) after the Rust SDK's, adding `.gradle/`, `build/`, `.kotlin/`, `*.class`. Write `.gitattributes` per C-006. Track only the two `.serena` files, as the Rust SDK does. Verify with `git check-ignore -v` on `ocx-sdk/build/x.class`, `.gradle/x`, `target/reports/junit/x.xml`, and `git ls-files .serena`. Red proof: `git check-ignore` of `ocx-sdk/src/main/java/A.java` prints nothing (a source file is not ignored).
- [ ] **CW.4 JDK hand-off experiment and `scripts/gradle_run.py`**
  - Goal: fix, by experiment, how five JDK packages in one `ocx` group reach Gradle.
  - Files: `scripts/gradle_run.py`, `scripts/tests/test_gradle_run.py`, `scripts/tests/fixtures/ocx_env_report.json`
  - Covers: C-009, C-012
  - Details: run `ocx pull -g test`, then `ocx --format json env -g test`, and read what the JDK rows show: does each package get its own row with its own `JAVA_HOME`, or does the composed environment keep only one? Also try `ocx package env <ref>` and `ocx exec`/`ocx package exec <ref> -- java -version` per package. Pick the first mechanism that yields one home per JDK from rows of the report without computing a store path (SDK-WRAP-01). Write the finding, with the commands tried, as the module docstring of `gradle_run.py`. Build the script to C-009: `--legs` takes `25` or `all` or a comma list; maps `ocx.toml` keys to variable names; sets `JAVA_HOME` to Temurin 25; starts `gradlew` or `gradlew.bat` from the repository root; passes the exit code through; prints a `SKIPPED` line for a leg with no build for the platform (check `ocx --remote index list` platform data once, record it in the commit body). Tests run over a captured report fixture and a fake `gradlew` in a temp directory, so no Gradle is needed. Verify for real: for each of the five legs, run `java -version` through the chosen mechanism and see the expected feature number and vendor (Temurin versus Amazon Corretto). Also try: with a fresh `OCX_HOME`, pull one JDK package out of the `test` group alone (`gradle_run.py --legs 25`) and see that the other four are not pulled; and run `ocx exec -g test -- which ocx java` to see which `ocx` and `java` win in a composed group that holds two `ocx/cli` entries (`ocx`, `ocx-previous`) and five JDKs. Record the answers in the docstring: `gradle_run.py` must not depend on the composed result, because it reads the per-package rows itself. Red proof: the fixture without the `temurin-26` row makes the script exit non-zero naming `temurin-26`. Note that Gradle itself is not installed yet; the real Gradle proof of the `fromEnv` path is step P2.2.

Check: `ocx exec -- task baseline:check` shows only the findings named in CW.2 (root tasks and lighthouse owned by P3.1, the `ocx-theme` bundle owned by P1.1), `python3 -m unittest scripts.tests.test_gradle_run` exits 0, and `git status --porcelain` is empty after the commits.

### Pipeline steps

#### P1 Repository files and scripts

- [ ] **Step P1.1:** `grimoire.toml` bundles and the deviation rule
  - Files: `grimoire.toml`, `agentic/rules/java-library.md`, `scripts/tests/test_deviation_rule.py`
  - Covers: C-004, C-005
  - Details: keep the four bundles present; add `ocx-theme` (this clears the conventions-check finding named in CW.2), `ci-essentials`, `ux-essentials` (the Rust SDK's `:latest` refs) and `[rules] java-library = "./agentic/rules/java-library.md"`. Write the rule after `../ocx-sdk-rust/agentic/rules/rust-library.md`: front matter with `paths:` (`**/*.java`, `**/*.gradle.kts`, `**/gradle.properties`, `taskfile.yml`, `taskfiles/**`, `build-logic/**`), then the table of C-005, one row per deviation, each citing a rule ID. Lore conflict C-17 (no pull-request body, DOC-PLAIN-22) gets a row now. C-19 (the `.code-docs*.json` baselines are not created) gets none: it belongs to T6, which wires the docs gate, and the plan Notes say so. C-2 gets none: it waits for ADR 0001. Look every ID up in `.claude/rules/*.md` and the skill depth files; do not cite from memory. The test reads the file and fails when a row has an empty cell or cites an ID that no installed lore file contains. Do not run `grim lock` or `grim install` here; P3.3 does, and writes the client files. Red proof: blank one reason cell, see the test fail, revert.
- [ ] **Step P1.2:** `LICENSE`, `README.md`, `CHANGELOG.md`
  - Files: `LICENSE`, `README.md`, `CHANGELOG.md`
  - Covers: C-007
  - Details: `LICENSE` is the unmodified Apache-2.0 text. `README.md` follows the docs-quality rule (`.claude/rules/docs-quality.md`, `DOC-TYPE-01`): two declaration comments in the first 12 lines (`doc_type: readme`), one H1, the sentence "tested against `ocx` 0.7.0", install coordinates `sh.ocx:ocx-sdk` marked as not yet published, the contributor entry point `ocx exec -- task setup` and `task verify`. Sentences stay at 25 words or fewer, no em dashes. `CHANGELOG.md` has `doc_type: changelog` and an Unreleased heading. Run the three checks of C-007 on the two files. Red proof: add a 30-word sentence, see `prose.py` report it, revert. Record in the commit body that `release:apply` rewrites the changelog and drops the declaration (T7 handles it).
- [ ] **Step P1.3:** `scripts/version_records.py`
  - Files: `scripts/version_records.py`, `scripts/tests/test_version_records.py`, `scripts/tests/fixtures/records/**`
  - Covers: C-008
  - Details: after `../ocx-sdk-rust/scripts/version_records.py`, reading `gradle.properties` (keys of C-008), the `ocx` binding of `[group.test.tools]` in `ocx.toml`, and the README line. The test builds a temp tree from fixtures and covers: all agree (exit 0), `tested-ocx` differs (exit 1, one line per record), `sdkgen` empty (exit 0 with the loud line), a missing key (exit 1 naming it). The test named `records_disagree_when_tested_ocx_differs` is the evidence of `ic-records`. Run it with `python3 -m unittest scripts.tests.test_version_records`. The real files exist only after P2 lands; P3.1 runs the script on them.
- [ ] **Step P1.4:** `scripts/wrapper_check.py`
  - Files: `scripts/wrapper_check.py`, `scripts/tests/test_wrapper_check.py`, `scripts/tests/fixtures/wrapper/**`
  - Covers: C-034, S-008
  - Details: implement C-034. The table starts with Gradle 9.9.4 and `621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8`. The P2.1 builder may add the entry for another Gradle line it chose; this step writes the table as a clearly marked constant and the `--refresh` mode. Tests use a small fake jar and properties file in a temp directory: pass, flipped byte, missing sum, `-all` URL, unknown version. Red proof is the tests themselves; also run `--refresh 9.9.4` once with network and compare the printed hash with the table.
- [ ] **Step P1.5:** `scripts/junit_collect.py`
  - Files: `scripts/junit_collect.py`, `scripts/tests/test_junit_collect.py`, `scripts/tests/fixtures/junit/**`
  - Covers: C-028
  - Details: merge `**/build/test-results/<task>/TEST-*.xml` into one `target/reports/junit/<module>-<task>.xml` per module and test task, as one `<testsuites>` document, keeping every test case and failure. The module name is the directory that contains `build/` (results sit at `<module>/build/test-results/<task>/TEST-*.xml`). Exit 1 when nothing was found, so a run that selected no tests cannot look green. Tests use fixture result trees: two modules, one of them with a hyphen in its name (`ocx-sdk`, giving `ocx-sdk-test.xml`), two tasks, one failing case.
- [ ] **Step P1.6:** `scripts/wintest.sh`
  - Files: `scripts/wintest.sh`, `scripts/tests/test_wintest.py`
  - Covers: C-033
  - Details: adapt `../ocx-sdk-rust/scripts/wintest.sh`: the same guard that `OCX_WINTEST_DIR` is at least three levels deep and ends in a name containing `wintest`, stage the tracked tree on `C:`, run `python -m unittest discover -s scripts/tests` and `python scripts/gradle_run.py --legs 25 help` through `/mnt/c/Windows/System32/cmd.exe`. Print one skip line and exit 0 when `cmd.exe` is absent or the Windows host has no `ocx`. Test only the guards and the skip lines (the Rust test file is the model).

#### P2 Gradle build and gates

Every step in P2 starts by reading `.claude/rules/gradle-build.md` and `.claude/rules/java-quality.md` and the depth rows it cites, and runs Gradle only through `python3 scripts/gradle_run.py`. Every plugin and library version is looked up in that step: Gradle plugins against `https://plugins.gradle.org/m2/<plugin id path>/maven-metadata.xml`, libraries against `https://repo.maven.apache.org/maven2/<group path>/<artifact>/maven-metadata.xml`. Take the highest version in `<versions>` with no `-M`, `-RC`, `-alpha`, `-beta`, `-SNAPSHOT` or `-ea` qualifier, never the `<release>` or `<latest>` tag. The step writes the version it saw, the date and the words "pre-release filtered" in its commit body. Every step from P2.2 to P2.7 also runs `gradle_run.py :ocx-gradle-plugin:compileJava` and adds it to its acceptance, so the plugin module never breaks unseen. The step never edits a lock file or the verification metadata by hand; P3.3 generates both.

- [ ] **Step P2.1:** Wrapper, settings, properties, catalog, empty convention plugin
  - Files: `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`, `gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `build-logic/settings.gradle.kts`, `build-logic/build.gradle.kts`, `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`, `ocx-sdk/build.gradle.kts`, `ocx-gradle-plugin/build.gradle.kts`
  - Covers: C-008, C-010, C-011
  - Details: re-check `https://services.gradle.org/versions/current` and use 9.9.4 (checksums in the brief) unless it names a newer 9.x; then take the checksum from the same document and the wrapper jar hash from `versions/all` (`wrapperChecksumUrl`) and say so in the commit body. Download `gradle-<version>-bin.zip` into a fresh empty directory outside the repository, check its sha256 before unpacking, run the unpacked `bin/gradle wrapper --gradle-version <v> --gradle-distribution-sha256-sum <sum>` once in the repository root on Temurin 25 (set `JAVA_HOME` from `ocx`), and commit the wrapper. Check that the jar sha256 equals the expected value; mark `gradlew` executable in git. Write `settings.gradle.kts` and `build-logic` as C-011 says: catalog bound through `VersionCatalogsExtension` in script plugins (no `libs.` accessor there), repositories only in settings. Write the three record keys with the values of C-008. Both module build files apply `ocx.java-conventions`; `ocx-gradle-plugin/build.gradle.kts` also applies `java-gradle-plugin`, because P2.2 commits a `Plugin<Project>` class that needs the Gradle API (the plugin id and validation arrive in P2.8). The convention plugin creates `lint` as an empty lifecycle task and makes `check` depend on it, and the root `build.gradle.kts` defines the root `lint` and `check` aggregates over `:ocx-sdk` and `:ocx-gradle-plugin` by task path (no `subprojects {}` block). Every later step attaches its gate to `lint`. Red proofs: change one digit of `distributionSha256Sum`, see the wrapper refuse; put an `org.gradle.caching` key into `ocx-sdk/gradle.properties`, see the check below report it (a grep in this step's acceptance, `git ls-files -z '*gradle.properties' | xargs -0 grep -n '^org\.gradle\.'` prints only the root file); run `gradle_run.py help` twice and see `Reusing configuration cache.` on the second.
- [ ] **Step P2.2:** Toolchains and compile settings
  - Files: `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`, `gradle.properties`, `ocx-sdk/src/main/java/module-info.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/Placeholder.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxPlugin.java`
  - Covers: C-012, C-015, C-024, S-002
  - Details: in the convention plugin set toolchain 25, `options.release = 17`, `options.encoding = "UTF-8"` on every `JavaCompile`, and the one `-Werror` with the enumerated `-Xlint` keys of C-015. In `gradle.properties` set `org.gradle.java.installations.fromEnv` to the five variable names and `auto-detect=false`, `auto-download=false`. The module skeleton is the smallest thing that compiles: a `module sh.ocx.sdk` descriptor exporting one package, one final class `Placeholder` with one public static method, and an empty `Plugin<Project>` class (the plugin id is wired in P2.8). Placeholder code is deleted by T3 and T4; say so in its Javadoc. Name the vendor on every toolchain spec (`ADOPTIUM` for the 25 compile toolchain and the 17, 21, 25 and 26 launchers, `AMAZON` for Corretto). Verify: `gradle_run.py -q javaToolchains` lists the five JDKs at the `ocx` paths; `gradle_run.py :ocx-gradle-plugin:compileJava` succeeds; `gradle_run.py :ocx-sdk:compileJava` succeeds; `javap -v` on the compiled class shows `major version: 61`. Red proofs: run `./gradlew --stop`, then `./gradlew --no-daemon -q javaToolchains` with the five variables unset (the daemon caches toolchain configuration), see a toolchain error and no download; add a call to a method marked for removal, see `compileJava` fail under the `removal` lint; revert.
- [ ] **Step P2.3:** JSpecify, Error Prone and NullAway
  - Files: `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`, `build-logic/build.gradle.kts`, `gradle/libs.versions.toml`, `ocx-sdk/build.gradle.kts`, `ocx-sdk/src/main/java/module-info.java`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/package-info.java`, `ocx-gradle-plugin/build.gradle.kts`
  - Covers: C-013, C-014
  - Details: first read `.agents/adrs/adr_0001_generated_java_layer.md` if it exists, specifically its Sub-choices and Contracts. If it exists, follow its JSpecify dependency scope and any module-descriptor rule, and record its generated-source directory, its sub-choices and its contracts in the commit body, so P2.4 and P2.6 can apply the exclusions or inclusions it implies. If it does not exist, use `compileOnly` and `requires static org.jspecify`, and say in the commit body that the ADR was absent and that T3 owns the generated-source exclusions. JUnit does not exist yet, so the descriptor test is P2.5's; here run `gradle_run.py :ocx-sdk:jar` and then `jar --describe-module --file <jar>` and `jar tf <jar>` for `module-info.class` (P2.8 repeats them). Wire `net.ltgt.errorprone` and `net.ltgt.nullaway` on both modules with the lookup rule above; Error Prone needs its own JVM arguments to run on the JDK 25 compile, and a `javac` of JDK 17 never compiles (the 17 leg only runs tests). Set `OnlyNullMarked=true` once, `jspecifyMode` per JAVA-PLAT-03 (the toolchain is 25, so it is allowed), and promote the 13 checks of C-014 to `ERROR`. Put `@NullMarked` once on the module declaration of `:ocx-sdk` and in a `package-info.java` of the plugin. Red proofs: a non-null method that returns `null`; `"x".toLowerCase()`; a `@Nullable` import from a second flavour fails the JAVA-API-10 grep of the lore (`git grep` over `javax.annotation`, `org.checkerframework` and `org.jetbrains.annotations` prints nothing). Revert each.
- [ ] **Step P2.4:** Checkstyle and Spotless
  - Files: `config/checkstyle/checkstyle.xml`, `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`, `gradle/libs.versions.toml`, `build.gradle.kts`
  - Covers: C-016, C-017, S-004
  - Details: write a pruned Checkstyle ruleset into `config/checkstyle/checkstyle.xml` (not a copy of the upstream google or sun file; keep rules that do not fight google-java-format), reference it with `configFile`, never `fromArchiveEntry`, and attach `checkstyleMain` and `checkstyleTest` to `lint` for both modules. Apply `spotless` once, in the root `build.gradle.kts` (a root-applied Spotless reaches `build-logic` scripts and avoids the known `taskService` failure of Spotless on sibling projects with no parent); targets cover `ocx-sdk` and `ocx-gradle-plugin` Java (google-java-format) and `**/*.gradle.kts` including `build-logic` (ktlint). Pin the google-java-format version explicitly: recent releases changed the default version and turned on a non-whitespace cleanup pass (parentheses on single lambda parameters, empty annotation parentheses, redundant semicolons) that can fight Checkstyle, so write `cleanup` explicitly and prove the two gates agree. Keep `isEnforceCheck` on, and make the root `lint` depend on `:spotlessCheck`. If ADR 0001 existed in P2.3, apply the exclusion it implies here with a stated reason (JAVA-LINT-03). Run `spotlessApply` once so the skeleton passes both. Red proofs: an unused import fails `spotlessCheck` and `check`, `spotlessApply` repairs it; a tab or a public type with no Javadoc (per your committed rules) fails `checkstyleMain`. The two gates must agree on the skeleton and on the red-proof file after `spotlessApply`.
- [ ] **Step P2.5:** JUnit 6 and the per-toolchain test legs
  - Files: `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`, `gradle/libs.versions.toml`, `ocx-sdk/build.gradle.kts`, `ocx-sdk/src/test/java/sh/ocx/sdk/ToolchainLegTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/ModuleDescriptorTest.java`, `ocx-sdk/src/test/resources/junit-platform.properties`, `ocx-gradle-plugin/build.gradle.kts`, `ocx-gradle-plugin/src/test/resources/junit-platform.properties`
  - Covers: C-013, C-018, S-002
  - Details: JUnit major 6 through its BOM; no `junit-platform-runner`. Register `testJdk17`, `testJdk21`, `testJdk26`, `testCorretto21` as `Test` tasks built from the built-in `test` task (`testClassesDirs = tasks.test.get().testClassesDirs`, `classpath = tasks.test.get().classpath`, `useJUnitPlatform()`; Gradle 9 no longer wires a custom `Test` task to the test source set, and a JVM Test Suite has one target per suite, so it does not give per-JDK legs), whose launcher is the matching `javaToolchains` entry with its vendor named (`ADOPTIUM` for 17, 21, 26 and the built-in `test` on 25, `AMAZON` for the Corretto leg), each passing `-Docx.expected.feature` and `-Docx.expected.vendor`; `testBasic` and `testDeep` as lifecycle tasks; `check` depends on `testBasic`. `ToolchainLegTest` asserts the running JVM against those properties and is skipped (assumption) when they are absent so an IDE run passes. `ModuleDescriptorTest` reads `module-info.class` from the main output with `ModuleDescriptor.read(...)` (the tests run on the class path, so `getModule().getDescriptor()` is null) and asserts name `sh.ocx.sdk`, only the export `sh.ocx.sdk`, and `requires static org.jspecify`. `junit-platform.properties` keys all start with `junit.jupiter.` or `junit.platform.`; parallel execution is off in T1 (JAVA-TEST-04, JAVA-TEST-05 matter when T4 adds tests that touch the environment). Red proofs: remove the export line of `module-info.java` and see `ModuleDescriptorTest` fail; delete the `testClassesDirs` and `classpath` wiring of one leg and see that leg fail or `junit_collect.py` exit 1 (never green); set the expected feature of `testJdk21` to 22 and see only that leg fail; filter a leg to an unknown tag and see "no tests" fail; run `gradle_run.py --legs all testDeep` and see all five legs pass.
- [ ] **Step P2.6:** JaCoCo coverage floor
  - Files: `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`, `ocx-sdk/build.gradle.kts`, `ocx-sdk/src/test/java/sh/ocx/sdk/PlaceholderTest.java`
  - Covers: C-019
  - Details: apply `jacoco` to `:ocx-sdk`; use a JaCoCo release that supports class files up to the newest JDK in the matrix (look it up); `jacocoTestCoverageVerification` with a `violationRules` limit of 0.90 line and 0.90 branch, declared in the convention plugin, no `enabled =` or `onlyIf`; `check` depends on it; JaCoCo is disabled on every test leg except `test`. If ADR 0001 existed in P2.3 and names a generated-source directory, apply the JaCoCo exclusion or inclusion it implies, with a stated reason; otherwise T3 owns it. The placeholder and its test cover 100 percent. Red proof: add an untested branch to `Placeholder`, see the verification fail with the missed ratio; revert. Also confirm `git grep -n 'enabled = false\|onlyIf\|ignoreFailures' -- build-logic ocx-sdk ocx-gradle-plugin` prints nothing new (GRADLE-CORE-01).
- [ ] **Step P2.7:** Dependency gate and locking configuration
  - Files: `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`, `build-logic/src/main/kotlin/ocx.dependency-gate.gradle.kts`, `build-logic/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`, `ocx-sdk/build.gradle.kts`
  - Covers: C-020, C-021, S-003
  - Details: a task type or script plugin `verifyNoRuntimeDependencies` that fails on any resolved component that is a module or a project, and also on any declared dependency of `api`, `implementation` or `runtimeOnly`; wire it into `lint`. Make it configuration-cache safe (C-020): the action reads no `Project` or `Configuration` object. Its inputs are lazy providers, `configurations.runtimeClasspath.incoming.resolutionResult.rootComponent` (or an artifact collection) and the declared dependencies as a set of strings. Check that a second run with the task in the graph prints `Reusing configuration cache.`. Apply it to `:ocx-gradle-plugin` too, where `gradleApi()` stays allowed. Configure locking as C-021 says, in all three places: `dependencyLocking { lockAllConfigurations() }` in the convention plugin and in `build-logic/build.gradle.kts` (P2.7 sets it with the default `LENIENT` mode, because no lock state exists yet and `STRICT` would fail every build until P3.3 writes the files; P3.3 then sets `lockMode = LockMode.STRICT` in both places), and the `buildscript { configurations.classpath { resolutionStrategy.activateDependencyLocking() } }` stanza in every build script root that resolves a buildscript classpath (root `build.gradle.kts`, `build-logic/build.gradle.kts`, and `settings.gradle.kts` if it declares plugins). Do not write lock files in this step. Red proof: add one `implementation("<any small Maven Central library>")` to `:ocx-sdk` (look up a real coordinate against the registry; do not invent one), see the gate fail naming it, remove it, see it pass. Confirm `gradle_run.py :ocx-sdk:dependencies --configuration runtimeClasspath` prints no module entry.
- [ ] **Step P2.8:** Plugin skeleton, `check` wiring and the rest of the lint set
  - Files: `ocx-gradle-plugin/build.gradle.kts`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/OcxPlugin.java`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/OcxPluginTest.java`, `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`
  - Covers: C-023, C-024, C-025
  - Details: apply `java-gradle-plugin`; declare plugin id `sh.ocx` (implementation `sh.ocx.gradle.OcxPlugin`, with `displayName`, `description`, `tags` placeholders the lore requires for a published plugin; the website and `vcsUrl` are decided in T7); set `validatePlugins { enableStricterValidation = true }`; `Automatic-Module-Name` with the reason written beside it. The test applies the plugin to a `ProjectBuilder` project and asserts the plugin is present. `lint` already exists (P2.1) and every gate attached itself to it; this step only adds `validatePlugins` and `javadoc` to it, makes `check` depend on `lint`, `testBasic` and the coverage verification, and asserts the full list. Check `gradle_run.py check --dry-run` lists every task of C-025 for both modules and the root `:spotlessCheck`. After `assemble`, run `jar --describe-module --file ocx-sdk/build/libs/<jar>` (it names `sh.ocx.sdk`) and `jar tf` for `module-info.class` (C-013, C-024). Red proofs: add a task class with an unannotated property to the plugin, see `validatePlugins` fail with `missing_annotation`; remove `testJdk17` from `testBasic` and see the dry-run list lose it; revert both. Finish with a full `gradle_run.py --legs all check testDeep assemble` and then `git status --porcelain`, which must list no untracked build output (C-006).

#### P3 Integration

P3 starts only after P1 and P2 have merged. It owns the files that compose and regenerate. Each step reruns the narrowest check of its contract.

- [ ] **Step P3.1:** Root taskfile and the lint side
  - Files: `taskfile.yml`, `taskfiles/gradle.taskfile.yml`, `taskfiles/scripts.taskfile.yml`, `taskfiles/test.taskfile.yml` and `taskfiles/docs.taskfile.yml` and `taskfiles/gates.taskfile.yml` (empty `tasks: {}` now), `scripts/tests/test_task_surface.py`
  - Covers: C-003, C-026, C-027, C-029, C-034, S-003, S-004, S-008
  - Details: replace the template's stub `taskfile.yml` after `../ocx-sdk-rust/taskfile.yml`: include `baseline` flat and `gradle`, `scripts`, `test`, `docs`, `gates` (the last three arrive in P3.2 and P3.4; create each as an empty `tasks: {}` file now so the includes resolve). Set `PYTHON` as the Rust file does and `PYTHONUTF8=1`. Write `verify` as C-026. `ci:lint` calls `scripts:test`, `scripts:records`, `gradle:wrapper-check`, and `gradle:run -- lint` with `--legs 25`. `ci:build` calls `assemble`. `ci:docs` echoes the Lighthouse line now and calls `docs:check` once P3.2 lands. `ci:test` and `ci:deep` stay stubs that exit 1 with "not wired yet" until P3.2; stubs are removed in P3.2. `gradle:run` forwards `{{.CLI_ARGS}}`; `gradle:format` runs `spotlessApply`; `gradle:lock` runs the lock and verification commands (written in P3.3); `gradle:wrapper-check` runs the script. Write the script test `task_list_all_names_every_root_task` in `scripts/tests/test_task_surface.py` (it runs `task --list-all` and asserts the names of C-003; skip with a message when `task` is absent). Red proofs: an unused import and a skewed `tested-ocx` each fail `task ci:lint` at the right task; rename `ci:build` and see `task baseline:check` fail; revert. Run `ocx exec -- task ci:lint` and `ocx exec -- task ci:build` to green.
- [ ] **Step P3.2:** Test, docs and deep task files
  - Files: `taskfiles/test.taskfile.yml`, `taskfiles/docs.taskfile.yml`, `taskfile.yml`, `taskfiles/gradle.taskfile.yml`
  - Covers: C-028, C-030, C-031, C-033, S-007, S-009
  - Details: `test:basic` runs `gradle_run.py --legs 25,17 testBasic jacocoTestCoverageVerification` then `junit_collect.py` in a `defer`, so reports survive a failure; `ci:test` is `mkdir -p target/reports/junit` then `test:basic`. `gradle:test-deep` runs `gradle_run.py --legs all testDeep`. `ci:deep` is `mkdir`, `gradle:test-deep`, `junit_collect.py`, `gates:prove` (the task body arrives in P3.4; until then it runs the harness file, which P3.4 writes). `ci:deep` calls other-group tools with `ocx exec -g <group>`, as the Rust SDK's `ci:deep` does with cargo-deny. `docs:check` follows `../ocx-sdk-rust/taskfiles/docs.taskfile.yml` without the site lines: `doc_declaration.py`, `prose.py`, `page_type.py`, `links_raw.py` over `README.md` and `CHANGELOG.md`, then markdownlint through `ocx exec -g docs -- npx --yes markdownlint-cli2@<pin>` (look up the pin; the Rust SDK uses 0.24.2). `test:windows` runs `scripts/wintest.sh` and prints a skip line when `OCX_WINTEST_DIR` is unset. Check every body for `python3` and `./gradlew` literals (there must be none; `{{.PYTHON}}` and `gradle_run.py` only). Run `ocx exec -- task ci:test`, then `ls target/reports/junit/` shows one file per module and task, and each has a test case. Red proof: a failing test leaves its XML in place and `ci:test` fails; revert. Run `ocx exec -- task ci:docs` to green and, with the declaration comment of `README.md` removed, to red; revert.
- [ ] **Step P3.3:** Client files, locks and verification metadata
  - Files: `grimoire.lock`, `.claude/**`, `.opencode/**`, `.agents/skills/**`, `opencode.json`, `gradle.lockfile`, `ocx-sdk/gradle.lockfile`, `ocx-gradle-plugin/gradle.lockfile`, `build-logic/gradle.lockfile`, `buildscript-gradle.lockfile`, `build-logic/buildscript-gradle.lockfile` and the others Gradle writes, `gradle/verification-metadata.xml`, `gradle/verification-keyring.keys`, `.gitattributes` (only for the binary keyring form), `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts` and `build-logic/build.gradle.kts` (only to set `lockMode = LockMode.STRICT`), `.gitleaks.toml`, `ocx.lock` (only if `ocx lock --check` says so), `taskfiles/gradle.taskfile.yml`
  - Covers: C-004, C-021, C-022, S-006
  - Details: run `ocx exec -- grim lock` and `ocx exec -- grim install`, review that the written files are only client files, and commit them before any check (the P1 files are already merged, so the lock covers the new rule). Run `ocx exec -- task lock:check` and expect exit 0. Red proof: modify one installed skill file unstaged, see `task grim:check` fail; revert. Write `task gradle:lock` as one real run: `gradle_run.py --legs all check testDeep assemble javadoc --write-locks --write-verification-metadata sha256,pgp --export-keys`. Never use `dependencies` (one project only), `--dry-run` or `help` for this; they miss resolution at task execution time (Checkstyle, the JaCoCo agent, the Spotless formatters and the `build-logic` classpath). Check that the build succeeded before trusting the files, because a failed build leaves the old lockfile in place. Gradle uses one verification file for the root, the subprojects and every included build and ignores a file inside `build-logic`, so only the root `gradle/verification-metadata.xml` is committed; the last red proof below confirms this on the pinned Gradle. Commit one keyring (`gradle/verification-keyring.keys`, armored) so CI needs no key server; add `*.gpg binary` to `.gitattributes` only if the binary form is used. Review every entry: only sha256 or sha512 checksums, `trusted-key` and `ignored-key` entries, 40-hex fingerprints, no `md5`, no `sha1` (`git grep -n '<md5\|<sha1' -- gradle` prints nothing). Review every entry with `origin="Generated by Gradle"` and every `ignored-key` (a key that could not be fetched), and justify each in the commit body. Then set `lockMode = LockMode.STRICT` in the convention plugin and in `build-logic/build.gradle.kts`, rerun the same command, and check that no lockfile changes. Do not clear a missing-checksum error by editing the file; rerun the bootstrap. Run `ocx exec -- task secrets`; gitleaks may flag checksums, so add the narrowest allowlist entry to `.gitleaks.toml` (a path rule for the metadata file, the keyring and the lockfiles) with a reason, and nothing broader. Run the full `check` again with the locks and the metadata in place. Red proofs, each reverted: edit one version in `ocx-sdk/gradle.lockfile`, in `build-logic/gradle.lockfile` and in `buildscript-gradle.lockfile` and see each build fail; edit one checksum of an unsigned artifact in the root metadata and see verification fail; edit one `trusted-key` entry and see an artifact signed by it fail; add a `verification-metadata.xml` under `build-logic` with a wrong checksum and see whether Gradle reads it (it should not). Relock `ocx.lock` only if `ocx lock --check` says so.
- [ ] **Step P3.4:** `gates:prove`
  - Files: `scripts/gate_proof.py`, `scripts/tests/test_gate_proof.py`, `taskfiles/gates.taskfile.yml` (holds `gates:prove`), `taskfiles/test.taskfile.yml`, `taskfile.yml`
  - Covers: C-032, S-003, S-004, S-006, S-007, S-008
  - Details: after C-032. The harness copies `git ls-files` output (not `.git`) into a scratch directory and applies each case as a list of text substitutions or added files; each case names its command (`gradle_run.py` task, `scripts/version_records.py`, `scripts/wrapper_check.py`), the expected non-zero exit and one marker string expected in the output. The case table holds the 12 cases of C-032. The `gates:prove` task body guards on the OS and runs on Linux only (one skip line elsewhere). Gradle cases share one `GRADLE_USER_HOME` to stay fast; cases run in order and each case starts from a fresh copy. The unit test runs the harness over a table of two trivial cases with `python -c` commands, one that fails as expected and one that passes when it must not, and asserts exit 0 and exit 1. Wire `gates:prove` into `ci:deep` (the Linux guard keeps macOS and Windows deep legs from running it) and run it once for real; keep its output in the commit body. This is the lore's CORE-02 rule made repeatable. Red proof: remove one expected marker from the table, see the harness report "caught nothing it expected" and exit 1; revert.
- [ ] **Step P3.5:** `AGENTS.md` and `CODEOWNERS`
  - Files: `AGENTS.md`, `.github/CODEOWNERS`, `scripts/tests/test_agents_md.py`
  - Covers: C-035, S-001
  - Details: fill the seeded `AGENTS.md` after `../ocx-sdk-rust/AGENTS.md`: purpose, setup (`ocx exec -- task setup`), verify, the task list of C-003 with one line each, layout, how `gradle_run.py` finds the JDKs (from the CW.4 finding), the baseline note. Remove every `TODO`. Write `.github/CODEOWNERS` per C-035. The test reads the backticked `task` names in `AGENTS.md` and asserts each exists in `task --list-all`, and that the file has no `TODO`. Red proof: add one backticked non-existent task, see the test fail; revert.
- [ ] **Step P3.6:** Integration proof
  - Files: `taskfile.yml`
  - Covers: C-001, C-002, C-006, C-009, C-026, C-036, S-001, S-005, S-010
  - Details: run `ocx exec -- task verify` and expect exit 0, then check `git status --porcelain` is empty. Re-run the narrow checks of C-001 (`task baseline:check`), C-002 (`ocx lock --check`), C-006 (`git check-ignore` cases) and C-009 (`python3 -m unittest scripts.tests.test_gradle_run`) on the final tree. Edit `.pre-commit-config.yaml` (a template-owned file), see `task baseline:check` fail naming it, revert. Then `git clone` the repository into an empty directory under the scratchpad, run `ocx exec -- task setup`, `ocx exec -- task verify` there, and check `git status --porcelain` stays empty (C-036). That run installs every group, so it cannot show role isolation. Prove it separately, each with a fresh `OCX_HOME` and only the named groups installed, the way the CI setup action installs `default,<role>`: `default,lint` then `task ci:lint` (Gradle runs on the Temurin 25 package that `gradle_run.py --legs 25` pulls); `default,test` then `task ci:test`; `default,docs` then `task ci:docs`; and `default,test` then `task ci:deep` (the deep job's group set). Record the outcome of each in the commit body. If the clone run fails and the original run passed, the cause is an untracked or ignored file the build needed: fix the ignore or the commit, not the clone. Edit `taskfile.yml` only for what these runs expose.

### Integration and review

- [ ] All pipelines merged; hub files (`taskfile.yml`, locks, verification metadata, grim output) regenerated once, minimally, in P3
- [ ] Integration gate (concurrent with the review): `ocx exec -- task verify` green; `ocx exec -- task ci:deep` green on this machine
- [ ] `/hex-review` over the landed range
- [ ] The orchestrator pushes to `main` and watches `verify-basic`; it reruns a job that failed on infrastructure once, and reproduces any second red locally
- [ ] The orchestrator dispatches `verify-deep` against `main` and reports its result per OS; a red macOS or Windows leg is reproduced locally (Windows through `scripts/wintest.sh`) and fixed, but a deep failure does not reopen T1's done criteria
- [ ] Documentation updates
  - Update: `AGENTS.md` (P3.5), `README.md` (P1.2), `CHANGELOG.md` Unreleased entry, `agentic/rules/java-library.md` (P1.1). Hand the dependency-gate command and the Gradle test legs to T8, which owns the Java section of the `ocx-sdk-reference` skill in `ocx-sh/grimoire-lore`.

## Dependencies

### Code Dependencies

Versions are looked up in the step that uses them. The plan names the tool and its role.

| Package | Version | Purpose |
|---------|---------|---------|
| Gradle (wrapper) | 9.9.4, re-checked in P2.1 | Build tool; the checksums are in the brief |
| `net.ltgt.errorprone`, `net.ltgt.nullaway`, `com.google.errorprone:error_prone_core`, `com.uber.nullaway:nullaway` | looked up in P2.3 | Compile-time analysis |
| `org.jspecify:jspecify` | looked up in P2.3 | Nullness annotations, `compileOnly` |
| `com.diffplug.spotless`, google-java-format, ktlint | looked up in P2.4 | Format gate |
| Checkstyle (Gradle `checkstyle` plugin) | looked up in P2.4 | Style gate with a committed ruleset |
| JUnit (BOM, Jupiter, Platform launcher) | major 6, looked up in P2.5 | Tests |
| JaCoCo (Gradle `jacoco` plugin) | looked up in P2.6 | Coverage verification |
| `java-gradle-plugin` | Gradle built-in | Plugin module |
| copier | 9.18.2 through `uvx` | Baseline render |
| markdownlint-cli2 | looked up in P3.2 (Rust SDK uses 0.24.2) | Docs gate |
| `ocx` tools of C-002 | exact pins in `ocx.toml` | Task runner, linters, JDKs, test binaries |

### Service Dependencies

| Service | Status | Notes |
|---------|--------|-------|
| `services.gradle.org` | Available | Wrapper distribution, release list |
| Maven Central and the Gradle plugin portal | Available | Plugin and library lookups, dependency resolution |
| `ghcr.io/ocx-sh/lore`, `ocx.sh` catalog | Available | Bundles and JDK packages |
| GitHub Actions on `ocx-sh/ocx-sdk-java` | Available | `verify-basic` and `verify-deep`; `deploy-site` red until the owner sets the Bunny secret |

## Rollback Plan

1. Every pipeline lands as a series of commits on a feature branch; revert the merge commit of a failed pipeline. The contract wave commits can be reverted as a block, back to `0d61a59`.
2. A bad `main` push is a single revert commit; the push is a separate act the orchestrator performs after the local gate passes.
3. After any revert, run `ocx exec -- task baseline:check` and `git status --porcelain` to confirm the tree matches the recorded template commit.

## Risks

| Risk | Mitigation |
|------|------------|
| The `ocx` environment cannot give one home per JDK, so the hand-off needs a different mechanism. | CW.4 is an experiment first, with three candidate mechanisms named; the script contract (C-009) does not depend on which one holds. |
| Lint job pulls the whole `test` group (about one gigabyte of JDKs). | `gradle_run.py --legs 25` pulls only Temurin 25. If the mechanism found in CW.4 cannot pull one package, the step records that and moves Temurin 25 to the `build` group, which the conventions check allows and no CI job installs, so every Gradle task calls `ocx exec -g build`. |
| Error Prone and NullAway do not run on a JDK 17 `javac`, and JDK 26 is newer than some tool releases. | The compile always runs on Temurin 25 with `--release 17`; tests run on the other launchers. Tool versions are looked up, and a tool that fails on JDK 25 is replaced by the newest that works, recorded in the commit body. |
| `verification-metadata.xml` and the lock files make every later dependency change a three-file diff. | `task gradle:lock` does all three; `CODEOWNERS` marks them; `gates:prove` shows each is enforced. |
| `deploy-site` runs on the first push (paths `ocx.toml`, `ocx.lock`, `CHANGELOG.md`) and fails with no site and no Bunny secret. | Known owner-only gap, named in the program plan. It is not a `verify-basic` check and does not block the track. |
| Gitleaks flags the checksums in the verification metadata. | P3.3 adds the narrowest allowlist with a reason; a broad rule fails review. |
| The Gradle red proofs make `gates:prove` slow in the deep tier. | One shared `GRADLE_USER_HOME` and warm daemons; the deep job is nightly and label-gated, and `verify-basic` does not run it. |
| The CI setup action installs `ocx` 0.6.x while the repository binds a 0.7.0 canary as test data. | The canary is only a file the integration tests of T4 run; no T1 task executes it. |
| `release:apply` rewrites `CHANGELOG.md` and drops its declaration. | Recorded in P1.2's commit body; T7 owns the release pipeline. |

## Open Questions

- [NEEDS CLARIFICATION: Does T1 wire SpotBugs with find-sec-bugs?] Recommended: no, defer it to T4 and record the deviation — JAVA-LINT-10 asks for it only where untrusted input is decoded, the skeleton has none, and JAVA-PLAT-10 is covered for now by Error Prone's `DefaultCharset` at `ERROR`; the deviation rule names the deferral so T4 cannot forget it.
- [NEEDS CLARIFICATION: What if one of the five JDK packages has no build for macOS or Windows?] Recommended: the leg prints a loud `SKIPPED` line naming leg and platform and the run continues — the deep tier keeps its other legs, CW.4 checks the platform list once and records the answer, and a missing Linux build would instead fail.
- [NEEDS CLARIFICATION: How is the reviewer requirement of GRADLE-DEP-15 met when the run lands on `main` with no pull request?] Recommended: `CODEOWNERS` names the owner for lock files and verification metadata, and the deviation rule records that the unattended run has no reviewer — it is the only statable control, and the owner reviews the first regeneration diff after the run.

## Checklist

### Before Starting

- [ ] Spec/ADR approved: the mandate is ratified; ADR 0001 is read in step P2.3 if it exists then
- [ ] Dependencies available: network access to `github.com`, `services.gradle.org`, Maven Central, `ghcr.io`, the `ocx.sh` catalog
- [ ] Feature branch resolved (existing non-trunk branch, or `hex/plan-t1-foundation` created from the trunk)

### Before PR

- [ ] All tests passing
- [ ] No linting errors
- [ ] Documentation updated
- [ ] Self-review complete

### Before Merge

- [ ] Code review approved
- [ ] The integration gate passes
- [ ] The release gate passes - `/hex-finalize`, fresh with no cache, plus the project's hooks and lint over the final range
- [ ] No merge conflicts

## Notes

- Lore references used: `GRADLE-STRUCT-*`, `GRADLE-TOOL-*`, `GRADLE-CACHE-*`, `GRADLE-DEP-*`, `JAVA-PLAT-*`, `JAVA-LINT-*`, `JAVA-NULL-*`, `JAVA-TEST-*`, `JAVA-API-12`, `JAVA-API-15`, and the SDK clauses `SDK-IDIOM-01`, `SDK-GEN-01`. Row texts are in `.agents/research/discover_jvm_lore_checklist.md`.
- Conflicts that T1 settles by deviation: C-1, C-8, C-12, C-14 and C-17 of the lore checklist, in `agentic/rules/java-library.md`. C-2, C-9 and C-21 wait for ADR 0001 and the T3 build. C-19 (the `.code-docs*.json` baselines) belongs to T6, which wires the docs gate.
- Findings of the two-seat panel review are applied: the plugin module compiles from P2.1, `lint` exists from P2.1, Spotless is root-applied, locking covers `build-logic` and the buildscript classpaths, one root verification file with a committed keyring, test legs are wired to the built-in `test` task, and role isolation is proved in P3.6. Rejected: none. The Spotless and google-java-format release notes and the Gradle 9.4 user manual were the evidence for the Spotless, lock and verification rows; the verification-scope rule is re-proved on 9.9.4 by the last red proof of P3.3.
- The orchestrator, not a builder, pushes and watches CI. Builders commit locally.
