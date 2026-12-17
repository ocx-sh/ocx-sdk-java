# Discussion: Bootstrap the JVM SDK and Gradle plugin for ocx 0.7.0

State: handed-off → loop · Updated: 2026-12-18
Ratified: 2026-12-18 → loop
Settled: 60 settled, 0 tentative, 0 open
Confidence: ratified by the owner with a typed yes on 2026-12-18; backed by five research lanes of
2026-12-17 and 2026-12-18, listed under Research.

## Intent

Initialise this empty repository as the JVM SDK for `ocx`, modelled on the newer Rust SDK in the sibling
checkout `../ocx-sdk-rust` (GitHub `ocx-sh/ocx-sdk-rust`). The trigger is the `ocx` 0.7.0 release and the
SDK family contract that ships with it. The SDK serves Java, Groovy and Kotlin callers, and Gradle builds
above all. The owner hands the work to an unattended run overnight, in the same session.

Sibling checkouts are named by their path from this repository's root: `../ocx` (`ocx-sh/ocx`),
`../ocx-sdk-rust`, `../rules_ocx`, `../conventions`, `../website`, `../grimoire-lore`.

## Non-goals

- [settled · human] The first publish to Maven Central is not part of the run. It stays with the owner,
  because it needs the namespace and the signing secrets.
- [settled · agent] No publish to the Gradle Plugin Portal either. The release dry-run stops before any
  upload.
- [settled · agent] No separate Kotlin or Groovy artifact. Both languages call the one Java library.
- [settled · agent] No Maven plugin, and no packaging of Gradle for the `ocx.sh` catalog.
- [settled · human] No support for an `ocx` older than 0.7.0.

## Requirements

- [settled · human] The repository is the JVM SDK for `ocx` and conforms to `ocx` 0.7.0. It refuses an
  older `ocx`, and it carries no backward compatibility.
- [settled · human] The repository follows the `ocx-sh/conventions` baseline and the tech stack of the
  sibling projects, with `../ocx-sdk-rust` as the reference: `ocx.toml` tool groups, taskfiles, one
  `task verify` gate and the same CI workflows.
- [settled · human] The grim artifacts already in the working tree are committed: `grimoire.toml`,
  `grimoire.lock`, `opencode.json`, `.claude/`, `.opencode/` and `.agents/skills/`.
- [settled · human] `ocx` itself loads the `ocx` binary the SDK is tested against. `ocx.toml` binds it,
  and the integration tests run once per bound binary.
- [settled · human] `sdkgen` gains a Java backend in `ocx-sh/ocx`. The run opens that pull request, merges
  it, and this repository's generated layer comes from the published generator package.
- [settled · human] The library reaches parity with the Rust SDK: the generated wire and process layer,
  and a hand-written layer for session configuration, retry and provision of the `ocx` binary.
- [settled · human] The eleven clauses of the SDK family contract hold, each with the check the contract
  names: decode and spawn conformance over the shared corpus, refusal of an older binary, the dependency
  gate and the API-diff gate.
- [settled · human] Java, Kotlin and Groovy callers use the one Java library.
- [settled · human] A Gradle plugin in this repository loads `ocx` tools for a build. Incremental builds
  and the build cache work with it.
- [settled · human] The plugin follows the established Gradle patterns: exec-style and action-style APIs
  that custom tasks can use, and loading or executing a tool during the configuration phase.
- [settled · human] The repository ships a documentation site on the ocx theme, like the Rust SDK's. It
  covers the library and the plugin.
- [settled · human] CI is green and a release dry-run passes. Nothing is published.
- [settled · human] The run opens and merges the follow-ups in the other repositories: the
  `/integrations/java/` claim in `ocx-sh/website`, the Java SDK page in the `ocx-sh/ocx` website docs, the
  Java table of `languages.md` in `grimoire-lore`, and the `fleet.toml` entry in `ocx-sh/conventions`.
- [settled · human] The work lands on `main` of `ocx-sh/ocx-sdk-java` without waiting for the owner.
- [settled · human] The tests cover a good range of Java versions and of Gradle versions. JDK vendor
  coverage comes second. The JDKs come from `ocx` or from Gradle toolchains, whichever serves better (said
  on 2026-12-18).
- [settled · human] Usage guides are a first-class part of the documentation. They are built with the
  installed documentation skills and carry live, tested examples and captured recordings, made with the
  tools `ocx` provides (said on 2026-12-18).
- [settled · human] The release pipeline is prepared to publish to Maven Central and to every other
  standard repository the artifacts need, so that only the owner's credentials are missing (said on
  2026-12-18).

## Decisions

- [settled · human] The repository lives at `ocx-sh/ocx-sdk-java`. The owner moved it on 2026-12-17, and
  `gh repo view` shows it public and empty there. The local remote `origin` still names
  `michael-herwig/ocx-sdk-java`, so the run's first step re-points it.
- [settled · human] Pushing to `main` in this repository is allowed (said on 2026-12-17).
- [settled · human] The run may merge the `sdkgen` pull request in `ocx-sh/ocx` itself (said on
  2026-12-17).
- [settled · human] The run merges each follow-up pull request in the other four repositories itself,
  once that repository's CI is green (chosen on 2026-12-18).
- [settled · human] The library is built first and the Gradle plugin second, in one run. The run is not
  done until both are green (chosen on 2026-12-18).
- [settled · human] The work is handed to a goal loop, not to a plan alone: plan first, then execute and
  review in bounded rounds until the done criteria hold. The loop runs inline in the session that held this
  discussion, under a plain `/goal` the owner pastes. It uses no `/hex-loop` invocation, changes no client
  settings and needs no session restart (said on 2026-12-18).
- [settled · human] Review loops are bounded. Each intermediate review-and-fix loop runs at most two
  rounds, and the run then continues. The closing loop runs at most five rounds and ends as soon as a round
  brings no functional finding (said on 2026-12-18).
- [settled · agent] In this repository the run commits to `main` and pushes it, with no pull request, as
  the owner chose on 2026-12-17. CI then reports on the pushed head. In the other repositories the run works
  through pull requests.
- [settled · agent] The Maven coordinates are `sh.ocx:ocx-sdk` for the library. The Gradle plugin is a
  second module in this repository with the plugin id `sh.ocx`. The Java package root is `sh.ocx.sdk`.
- [settled · agent] The build tool is Gradle with the Kotlin DSL. The Gradle target makes it the tool the
  plugin must be built and tested with. The wrapper is committed and pinned with `distributionSha256Sum`,
  because Gradle is not in the `ocx.sh` catalog. The JDK comes from `ocx.toml` (`adoptium/temurin`).
- [settled · agent] The Java floor is 17, the toolchain is 25, and CI runs 17, 21 and 25. This is the
  pinned default of JAVA-PLAT-01 and JAVA-PLAT-02, and Gradle 9 itself needs a JVM of 17 or newer.
- [settled · agent] The library and the plugin have zero runtime dependencies (JAVA-API-15). `sdkgen`
  emits the JSON reader as a template. This settles the conflict with the "shaded, relocated JSON library"
  row of `../ocx/.agents/adrs/adr_ocx_interface_contract.md:439` in favour of JAVA-API-15, and it keeps the
  plugin clear of the build-script classpath conflicts a JSON library brings.
- [settled · agent] The gates follow the installed JVM lore: japicmp for the API diff (JAVA-API-02),
  JUnit 6, JSpecify with NullAway, Spotless and Checkstyle, a real `module-info.java`, and Gradle dependency
  locking with verification metadata for the dependency gate.
- [settled · agent] Tool declaration in Gradle mirrors `../rules_ocx`: a project mode that reads
  `ocx.toml` and `ocx.lock`, and an ad-hoc mode that takes one digest-pinned package. The digest is the task
  input and the install path is internal, so cache keys do not depend on the machine. The plugin drives the
  `ocx` binary through the library and parses no `ocx` state itself (SDK-WRAP-01).
- [settled · agent] Process calls at configuration time go through a `ValueSource`, shared state through
  a `BuildService`, and tools reach custom tasks as a nested launcher input, the way Gradle's Java
  toolchains hand out a `JavaLauncher`. `Action<T>` configuration blocks serve the Groovy DSL and the Kotlin
  DSL alike. The architecture step of the run confirms or replaces this against the Gradle research.
- [settled · agent] `ocx` provides the JDKs and Gradle toolchains select them. `ocx.toml` binds Temurin
  17, 21, 25 and 26 and one Corretto as the vendor row. Gradle finds them through
  `org.gradle.java.installations.fromEnv` with toolchain auto-download off, so the matrix stays pinned.
  Temurin and Corretto are both HotSpot builds, so a second vendor adds little; the catalog has no OpenJ9 or
  GraalVM build, and adding one is a would-be issue, not part of the run.
- [settled · agent] Gradle coverage is a TestKit matrix over every supported Gradle line, from the floor
  to the newest release, on the three operating systems of `verify-deep`.
- [settled · agent] The publish targets are Maven Central through the Central Portal, for the library,
  the plugin and the plugin marker artifact, and the Gradle Plugin Portal for the plugin. No Ivy repository
  is needed: Kotlin and Groovy builds resolve from Maven repositories, and Gradle Module Metadata is
  published beside the POM. The release workflow takes a `version` and a `dry_run` input, as the Rust
  SDK's does.
- [settled · agent] The documentation work starts with the `docs-plan` skill and is gated with
  `docs-instrument`. Guides show the library in Java, Kotlin and Groovy and the plugin in the Groovy DSL and
  the Kotlin DSL. Every runnable example is bound to a test in the gate (DOC-EX-01, DOC-EX-02). Recordings
  come from real runs with `ocx.sh/asciinema/asciinema` and `ocx.sh/asciinema/agg`, and the recorder stays
  out of the gate (DOC-EX-11 to DOC-EX-13).
- [settled · agent] The plugin is written in Java, like the library. Gradle forces its embedded Kotlin
  standard library on a plugin at runtime, and a Java plugin with no dependency has no such conflict.
- [settled · agent] The public API avoids what breaks Kotlin and Groovy callers: no `Optional` in
  signatures, no overloads that differ only in their functional-interface type, and `@NullMarked` packages.
- [settled · agent] The pins are the newest `0.7.0` canaries of `ocx.sh/ocx/cli` and of
  `ghcr.io/ocx-sh/ocx/sdkgen`, as in the Rust SDK, with `ocx.sh/ocx/cli:0.6.8` bound as the binary that must
  be refused. No `0.7.0` final is published yet.
- [settled · agent] The copier answers mirror the Rust SDK's: `profile: full`, `languages: [jvm]`,
  `repo_owner: ocx-sh`, `repo_name: ocx-sdk-java`, the three-OS `deep_os`, and a site at
  `/integrations/java`.
- [settled · agent] The `sdkgen` work starts first, because it was the long pole of the Rust run. Work in
  this repository that needs no generated code does not wait for it, and generation starts from a local
  build of the generator before the pull request merges.
- [settled · agent] The website claim merges before the site deploy is wired. Template-owned files are
  never hand-edited: a gap goes to `ocx-sh/conventions`.

## Assumptions

- [settled · recon] `sdkgen` has one backend today. `Lang` in `../ocx/crates/ocx_sdkgen/src/lib.rs:156` has
  the single variant `Rust`, and there is no backend trait. A Java backend adds `src/java.rs`,
  `templates/java/`, `tests/golden/java/` and a test, and touches `BUILD.bazel` and
  `../ocx/crates/TEST_TARGET_MAP.toml`.
- [settled · recon] A push to `ocx` main publishes a signed `sdkgen` canary on its own: `verify-basic`,
  `canary.yml`, `release.yml` in dev mode, then `sdkgen-publish.yml`. No second pull request and no index
  claim are needed.
- [settled · recon] The conformance corpus and `spawn/cases.json` ship inside the `sdkgen` package under
  `share/conformance`, exposed as `SDKGEN_CORPUS`. The Rust SDK vendors them with a `PROVENANCE` file.
- [settled · recon] The `ocx-sh/conventions` template (v0.3.8) renders one thing for `jvm`: the
  `jvm-essentials` line in `grimoire.toml`. The repository owns its JVM taskfiles and CI tasks.
- [settled · recon] The `ocx.sh` catalog has `adoptium/temurin` and `amazon/corretto` at 8, 11, 17, 21, 25
  and 26. It has no Gradle, Maven or Kotlin package.
- [settled · recon] `.claude/skills/ocx-sdk-reference/languages.md` is an installed copy of the
  `ocx-sdk-essentials` bundle, whose source is `../grimoire-lore`. Its § Java asks the first Java step to
  replace the section with a table like the Rust one.
- [settled · recon] The Rust run's generator pull request, `ocx-sh/ocx#856`, was open 15 hours with 26
  commits and five red `verify-basic` runs. The Rust SDK's own pull request merged about 25 hours after the
  first commit.
- [settled · recon] In the Rust run a hand-pinned deploy action, made because the website claim was
  missing, kept `baseline:check` red until the next conventions release.
- [settled · recon] These acts stay with the owner whatever the run does: the Bunny zone and secret for
  the site deploy, the `run-deep` label, the `basic-gate` ruleset, the Maven Central namespace and signing
  key, and the release of `ocx` 0.7.0.

## Success criteria

- [settled · agent] `ocx exec -- task verify` is green on `main` of `ocx-sh/ocx-sdk-java`, locally and in
  `verify-basic`, and a dispatched `verify-deep` is green on Linux, macOS and Windows.
- [settled · agent] A published `sdkgen` canary contains the Java backend, and this repository records
  its tag and digest.
- [settled · agent] A second run of a build that uses the plugin reports its tool tasks `UP-TO-DATE`, a
  clean build from a relocated checkout reports them `FROM-CACHE`, and the configuration cache is reused.
- [settled · agent] One consumer build each in Java, Kotlin and Groovy compiles against the library and
  runs a call.

## Threads

- Stack choices: closed as agent decisions, from the recon and prior-art lanes.
- Gradle plugin in this run or a second one: closed, both in this run.
- Cross-repo follow-ups: closed, the run opens and merges them.

## Research

- `.agents/research/discover_java_sdk_recon.md` — `sdkgen` shape and release path, corpus, Rust SDK anatomy,
  conventions render, JVM lore constraints, registry availability (2026-12-17).
- `.agents/research/research_java_sdk_stack_prior_art.md` — build tool, Java baseline, JSON, comparable
  SDKs, compatibility gates, publishing (2026-12-17).
- `.agents/research/archaeology_rust_sdk_bootstrap.md` — how the Rust SDK run went: timeline, blockers,
  deferrals, cross-repo acts, grants (2026-12-18).

- `.agents/research/research_gradle_plugin_community_reports.md` — practitioner reports on the build cache,
  up-to-date checks, the configuration cache, downloads in a build, plugin compatibility, publishing and
  Kotlin and Groovy callers (2026-12-18).
- `.agents/research/research_gradle_tool_provisioning_prior_art.md` — how protobuf, buf, node-gradle, Gradle
  JDK toolchains, Kotlin/Native, Spotless, Playwright, Selenium Manager, Dagger and Pulumi declare, store,
  verify and cache an external tool, and how they handle the configuration cache, locking, DSLs and
  distribution (2026-12-18).

## Related

- `../ocx-sdk-rust` — the reference SDK: `AGENTS.md`, `.agents/adrs/adr_ocx_sdk_rust_architecture.md`,
  `.agents/plans/plan_ocx_sdk_rust.md`, `.agents/goals/sdk-family-contract.md`, `.copier-answers.yml`.
- `../ocx/crates/ocx_sdkgen` — the generator; `../ocx/.agents/adrs/adr_ocx_interface_contract.md` — the
  contract decision record.
- `../rules_ocx` — the Bazel integration, the precedent for a build-system plugin that loads tools.
- `../conventions` — the baseline template; `../website` — the site that holds the navigation claims;
  `../grimoire-lore` — the source of the lore bundles.
- `.claude/rules/ocx-sdk.md` — the SDK family contract; `.claude/rules/java-quality.md` and
  `.claude/rules/gradle-build.md` — the JVM rules.

Files and interfaces the work touches:

- This repository: `.copier-answers.yml` and the template-owned baseline files it renders, `ocx.toml`,
  `ocx.lock`, `taskfile.yml`, `taskfiles/`, `settings.gradle.kts`, `build.gradle.kts`, `gradle/`, the
  library module with its generated and hand-written sources, the plugin module, `scripts/`, `docs/`,
  `site/`, `agentic/rules/`, `AGENTS.md`, `README.md`, `CHANGELOG.md`.
- `../ocx`: `crates/ocx_sdkgen/src/lib.rs`, a new `crates/ocx_sdkgen/src/java.rs`,
  `crates/ocx_sdkgen/templates/java/`, `crates/ocx_sdkgen/tests/golden/java/`, a new test,
  `crates/ocx_sdkgen/BUILD.bazel`, `crates/TEST_TARGET_MAP.toml`, and the Java SDK page of the website docs.
- `../website`: the `/integrations/java/` claim. `../grimoire-lore`: the Java section of the
  `ocx-sdk-essentials` bundle's `languages.md`. `../conventions`: `fleet.toml`.
- Interfaces: `ocx-sdkgen --lang java --out <dir> [--contract <dir>]`; the public Java API under
  `sh.ocx.sdk`; the Gradle plugin id `sh.ocx` with its `ocx { }` extension.

## Open questions

- [NEEDS CLARIFICATION: Does `ocx-sh/ocx` compile the Java golden in its own CI, or only compare it byte for
  byte?] Recommended: compare only — the contract ADR puts the compile and conformance tests of a golden in
  the SDK repository's CI, and `ocx` CI then needs no JDK.
- [NEEDS CLARIFICATION: Which Gradle versions does the plugin support?] Recommended: the newest 8.x and
  9.x lines, tested with TestKit — the architecture step fixes the exact floor from the Gradle research.
- [NEEDS CLARIFICATION: JAVA-API-14 names a 16-member exit enum, the contract ADR a 13-member taxonomy.
  Which holds?] Recommended: the generated exit table — it comes from the contract, and the lore fix rides
  in the `grimoire-lore` pull request.
- [NEEDS CLARIFICATION: Is the plugin later published to the Gradle Plugin Portal, to Maven Central, or to
  both?] Recommended: leave it to the owner — the dry-run publishes to a local repository with the plugin
  marker artifact, which serves either route.
- [NEEDS CLARIFICATION: Does this SDK count as a "commercial-nature artifact" under Maven Central's
  publisher tiers of 2026-10-01?] Recommended: the owner checks before the first publish — Sonatype's notice
  names service-dependent SDKs and build tooling, and it does not affect this run.

## Verification

- `ocx exec -- task setup`, then `ocx exec -- task verify`, pass from a fresh clone.
- The regenerate-and-diff task is red after a hand edit of a generated source file, and green after it is
  reverted (SDK-GEN-01).
- The decode and spawn conformance tests read the corpus from `SDKGEN_CORPUS`, and the vendored copy is
  byte-compared against the package (SDK-DEC-01, SDK-SPAWN-01, SDK-ERR-01).
- The integration suite runs once per `ocx.sh/ocx/cli` binding of `ocx.toml`: the 0.7.0 canary is accepted
  and 0.6.8 is refused before spawn (SDK-VER-01).
- The dependency gate fails on any runtime dependency of the library or the plugin (SDK-IDIOM-01).
- japicmp is bound to `check`, and prints a loud skip line while no release exists to compare with
  (SDK-API-01).
- The provision tests cover adopt-first, the explicit download, sha256 and https, and the parity test
  against the `www-setup` knob list passes (SDK-PROV-01).
- Consumer builds in Java, Kotlin and Groovy compile against the library and run.
- TestKit tests of the plugin show `UP-TO-DATE` on a second run, `FROM-CACHE` from a relocated checkout,
  a reused configuration cache, a custom task that uses the launcher, a tool loaded during configuration,
  and one fixture build each in the Groovy DSL and the Kotlin DSL.
- The docs site builds, and its link and accessibility checks pass. The documentation gate of
  `.claude/rules/docs-quality.md` passes, and every guide example has its bound test.
- The unit and conformance tests run on each JDK bound in `ocx.toml`, and the plugin's TestKit suite runs on
  each supported Gradle line.
- The release dry-run produces the jars, sources, javadoc, POM metadata, Gradle Module Metadata and the
  plugin marker in a local repository, validates them against the Central Portal's requirements, and uploads
  nothing.
- In `ocx-sh/ocx` the generator tests are green, and the canary that follows the merge lists the Java
  backend.
- `languages.md` § Java in `grimoire-lore` is a table of clause, mechanism and command, like the Rust one.
- Before a push that fixes a Windows failure, the failing tests are reproduced on the Windows host from
  WSL.
