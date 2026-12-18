# Plan: T4 The hand-written library layer, session, retry and provision, with its tests and gates

## Status

- State:   review
- Tier:    xhigh
- Tier-grammar: 5
- Updated: 2026-12-18
- Next:    /hex-execute .agents/plans/plan_t4_hand_layer.md
- Program: .agents/plans/program_java_sdk_bootstrap.md · Track: T4
- Feature-branch: hex/plan-t4-hand-layer

---

## Overview

**Status:** Draft
**Author:** hex-plan planning worker
**Date:** 2026-12-18
**Issue/Ticket:** N/A (track T4 of the program plan)
**Related PRD:** N/A
**Related ADR:** [adr_0002_library_hand_layer.md](../adrs/adr_0002_library_hand_layer.md), Accepted. Its decisions, contracts C-201 to C-226 and scenarios S-201 to S-262 are final. Its three open questions proceed on their recommendations. Its asks A1 and A2 are landed by T3 as C-134 and C-135 of [adr_0001_generated_java_layer.md](../adrs/adr_0001_generated_java_layer.md); there is no reflection fallback.
**Related Spec:** [design_library_hand_layer.md](../adrs/design_library_hand_layer.md), the working specification a builder implements from. [plan_t1_foundation.md](plan_t1_foundation.md) (landed) and [plan_t3_generated_layer.md](plan_t3_generated_layer.md) (the track before this one) are the foundation.

Scope: this repository only, `ocx-sh/ocx-sdk-java`. T4 runs after T3 has landed on `main`. Reversibility: two-way until the first release, because nothing is published, tagged or released; the public names and the shared cache layout become one-way at the first release, which is the owner's act. No builder step pushes, opens a pull request, publishes or tags. The orchestrator pushes and watches CI.

Path shorthand used below. `MAIN` is `ocx-sdk/src/main/java/sh/ocx/sdk`. `TEST` is `ocx-sdk/src/test/java/sh/ocx/sdk`. `OUT` is `ocx-sdk/src/generated/java` (generated, never touched). `FINDINGS` is `.agents/plans/t4_generator_findings`. `SEAMS` is `.agents/plans/t4_seams.md`. `DESIGN` is `.agents/adrs/design_library_hand_layer.md`; "design 5.2" means its section 5.2.

## Objective

Deliver the three hand packages `sh.ocx.sdk.session`, `sh.ocx.sdk.retry` and `sh.ocx.sdk.provision` (32 classes: 10 public, 22 package-private) with every test the design names, the `module-info.java` change, the test tasks `provisionTest`, `integrationTest` and `consumerTest`, the family checks SDK-SURF-01, SDK-PROV-01, SDK-RETRY-01, SDK-ERR-01 and SDK-IDIOM-01, the SpotBugs decision, and the README and AGENTS.md rows for what the track adds.

"Done" is `ocx exec -- task verify` green on a clean clone, `ocx exec -- task test:integration` green once per `ocx.sh/ocx/cli` binding (the 0.6.8 binding refused), `ocx exec -- task ci:deep` green on this machine, and the Windows run of step P10.6 recorded as passed or as "not run" with the reason; a "not run" leaves a green `verify-deep` Windows leg as a precondition of the first release (T7), not of this track.

## Scope

### In Scope

- The three hand packages, their `package-info.java` files, the `module-info.java` exports and `requires`.
- Tests: the unit tier (every OS), the provision tier, the integration tier and the Java, Kotlin and Groovy consumer tests, as the design lists them (design 14).
- Shared test fixtures: a keytool test PKI, an https server, a CONNECT proxy, an archive builder and the binding-binary helper (design 14.2), plus the stand-in binary rules.
- Build wiring: the tag-split test tasks, the SpotBugs gate with find-sec-bugs on the hand packages, the pinned japicmp flags and `japicmpSelfTest`, the nullness snapshot, the consumer module's hand tests.
- Family checks: knob parity against the www-setup installer, the message-read grep, the import and dependency gate, the version-record check of `Provision.testedOcx()`.
- `ci:lint`, `ci:test` and `ci:deep` wiring, the gate-proof cases, `AGENTS.md`, `README.md`, `CHANGELOG.md` and `agentic/rules/java-library.md`.
- The Windows host run through T1's wintest staging, and a statement of which Windows rules are proved as pure functions on Linux.

### Out of Scope

- Any file under `ocx-sdk/src/generated`. A defect there is a finding file, never an edit (rule G below).
- The Gradle plugin (T5), the docs site and recordings (T6), the release pipeline (T7), cross-repository follow-ups (T8).
- A test registry. Integration and consumer tests are registry-free (open question 1).
- A new third-party runtime dependency. The one build dependency this track adds is the SpotBugs tooling.

## Research

**Research artifact:** `.agents/research/discover_rust_sdk_parity.md`, `.agents/research/discover_gradle_precedent_ocx_cli.md`, `.agents/research/discover_jvm_lore_checklist.md`.

The Rust SDK at `/home/mherwig/dev/ocx-sh/ocx-sdk-rust` is the worked example: `tests/bootstrap_parity.rs` and `tests/fixtures/www-setup-knobs.toml` for the knob parity, `tests/bootstrap_net.rs` and `tests/support` for the https fixtures, `src/bootstrap/` for the algorithms. Facts that bind this plan:

1. The design's package-private classes depend on each other: `Discovery` reads `Cache`, `Installer` uses `Cache`, the archive readers, the transport, the manifest and the acceptance of `Smoke`. The contract wave therefore implements the shared value types and the guard tests, so no pipeline waits for a fixture or a value type; the dependency edges that remain are real and are stated in the Parallelization table.
2. The design names the integration tiers as Gradle tasks over JUnit tags (`provisionTest` tag `provision`, `integrationTest` tag `integration`), not as extra source sets. T3 already runs `realBinaryTest` that way. This plan follows both: one test source set, tag-split tasks, and the consumer module's own test source set for `consumerTest`.
3. T1 forbids `onlyIf`, `enabled = false` and `ignoreFailures` in build code, and fixes the `lint` lifecycle task every gate attaches to. T3 bound `apiCompat` to `check` only, and `ci:lint` runs `lint`, not `check`. This track attaches `apiCompat` and `japicmpSelfTest` to `lint` as well, so the API gate runs in CI.
4. ADR 0002 names the japicmp tasks `:ocx-sdk:japicmp` and `:ocx-sdk:japicmpSelfTest`. T3 registered the comparison as `apiCompat` and `proofCompare`. This plan keeps T3's names for the comparison and adds `japicmpSelfTest` as the ADR names it. S-250 is run as `:ocx-sdk:japicmpSelfTest`.
5. JAVA-LINT-10 admits SpotBugs when `find-sec-bugs` is wired and the module parses, extracts or deserialises untrusted input. The hand layer reads a network manifest, a network archive and a shared cache directory, so SpotBugs is wired here (see Key Decisions). T1's deviation row that deferred it is replaced.
6. T1 locks dependencies in `STRICT` mode and verifies them by one root `gradle/verification-metadata.xml`. A dependency change needs `task gradle:lock` in the same commit, so every dependency change of this track is made in contract-wave step CW.1.
7. `scripts/wintest.sh` stages the tree under `OCX_WINTEST_DIR` and runs only the scripts tests there. T3 ran its Java tests on the Windows host by a further `cmd.exe /c python scripts\gradle_run.py ...` in the staged directory. Step P10.6 does the same for the hand tests.

## Technical Approach

### Architecture Changes

```
ocx-sdk/src/main/java/module-info.java            + exports session, retry, provision; + requires java.net.http, jdk.security.auth
MAIN/session/   package-info.java  Session.java
MAIN/retry/     package-info.java  RetryPolicy.java  Sleeper.java
MAIN/provision/ package-info.java  10 public + 22 package-private types (design 1)
TEST/session...  SessionTest (package sh.ocx.sdk, for the FakeOcx seam of T3)
TEST/retry/      RetryPolicyTest  RetryIntegrationTest        TEST/RetryFailures.java (public helper in sh.ocx.sdk)
TEST/provision/  white-box tests, support/ (TestPki, TlsServer, ConnectProxy, Archives, Binaries)
TEST/handshape/  HandApiShapeTest  HandSourceScanTest  HandLayerPlacementTest      (package sh.ocx.sdk.handshape, public surface only)
ocx-sdk/src/test/resources/knobs/   www-setup-knobs.toml (vendored)  jvm-knobs.toml  PROVENANCE
ocx-sdk/src/test/resources/api/hand-nullness.txt     ocx-sdk/src/test/resources/cache/   (Rust-written cache entry fixture)
ocx-sdk/src/japicmpFixtures/                          fixture sources for japicmpSelfTest
ocx-sdk-consumers/src/test/**/hand/                   ConsumerJavaTest  ConsumerKotlinTest  ConsumerGroovyTest
config/spotbugs/include.xml  config/spotbugs/exclude.xml
scripts/{knob_parity,err_check}.py  scripts/tests/  taskfiles/lint.taskfile.yml (+ knobs, err)
SEAMS = .agents/plans/t4_seams.md                      one file naming every package-private seam signature
```

```mermaid
flowchart TB
  accTitle: Dependencies between the hand pieces
  accDescr: Session and retry depend only on the generated layer. Discovery needs the cache and the acceptance. The installer needs the cache, the archive readers, the transport and the manifest. The end-to-end tier needs everything.
  S["session"] --> G["generated layer"]
  R["retry"] --> G
  T["trust and cache"] --> G
  A["archives"] --> G
  N["transport, proxy, manifest"] --> G
  D["acceptance and discovery"] --> T
  I["installer"] --> T
  I --> A
  I --> N
  E["end-to-end, integration, consumers"] --> S
  E --> R
  E --> D
  E --> I
```

**Command shorthands.** Every step names its narrowest check with these shorthands, run from the repository root.

- `UNIT <class>` is `python3 scripts/gradle_run.py --legs 25 :ocx-sdk:test --tests '<class>'`.
- `UNIT2 <class>` is `python3 scripts/gradle_run.py --legs 25,17 :ocx-sdk:test --tests '<class>' :ocx-sdk:testJdk17 --tests '<class>'`. Gradle binds `--tests` to the task written just before it, so the filter is repeated per task; one trailing `--tests` would filter `testJdk17` only and run the whole unit suite under `test`.
- `PROV <class>` is the same with `:ocx-sdk:provisionTest`, preceded by `OCX_SDK_TEST_BINARY="$(ocx exec -- task test:binary BINDING=ocx)"` and `OCX_SDK_TEST_REFUSED_BINARY="$(ocx exec -- task test:binary BINDING=ocx-previous)"`.
- `INT <class>` is `:ocx-sdk:integrationTest` with `OCX_SDK_TEST_BINARY` as above, `OCX_SDK_TEST_EXPECT=accept` and `OCX_SDK_TEST_CORE=0.7.0`.
- `LINT1` is `python3 scripts/gradle_run.py --legs 25 :ocx-sdk:compileJava :ocx-sdk:checkstyleMain :ocx-sdk:spotbugsMain :ocx-sdk:javadoc`, run after `task gradle:format`. It touches only the step's own files. It passes when `compileJava`, `checkstyleMain` and `javadoc` exit 0 and `spotbugsMain` reports no finding other than the ones recorded as exemption requests (see SpotBugs exemptions); pass `--continue` so the other tasks still run.

**Rule G (generated files).** A builder never edits, regenerates or works around a file under `ocx-sdk/src/generated`, and never changes a dependency declaration, a lock file, the verification metadata, a hub file or a build file outside the contract wave and pipeline P10. A hand class uses the generated public API only. A need for a generated change, or a generated member that the design names and the tree lacks, is a block in `.agents/plans/t4_generator_findings/<pipeline>.md`:

```
## Finding F-<n>: <short title>
- Test or step: <Class.method or step id> and the command that reruns it
- Generated: <path under ocx-sdk/src/generated/java>:<line>, or the missing member
- Contract: <C-id the generated code breaks, or the design section that names the member>
- Evidence: <failing assertion or compiler message, 10 lines at most>
- Expected: <what the design or ADR says the code does>
```

The step returns blocked for that part only and finishes the rest. A findings file with no `## Finding` heading is clear; a pipeline's last step leaves its file with the single line `No findings.` when it is clear. Check for every pipeline: `git diff --name-only <start commit>..HEAD -- ocx-sdk/src/generated` prints nothing.

**SpotBugs exemptions.** A builder fixes a real SpotBugs finding. A finding that cannot be fixed in code and is a false positive is written in the pipeline's findings file under `## Exemption request F-<n>` with the bug pattern, the class, the reason and the pasted `spotbugsMain` finding lines, and the build file stays untouched. A pipeline's `LINT1` counts as passed when every remaining `spotbugsMain` finding matches (bug pattern and class) a request recorded in its own findings file or in the file of a pipeline it starts from; the pasted output is the evidence. Pipeline P10 turns each request into one entry of `config/spotbugs/exclude.xml` with a reason comment (JAVA-LINT-03), after which `spotbugsMain` is red-free without any request. No `@SuppressWarnings` and no `@SuppressFBWarnings` anywhere (JAVA-CORE-01).

**Name rule of the tests.** White-box tests sit in the package they test. `SessionTest` is declared in package `sh.ocx.sdk` because it drives T3's package-private `FakeOcx` and `TestLaunchers` to read the real child environment; `RetryFailures` is a public test helper in `sh.ocx.sdk` that builds generated failures with package-private constructors for tests in `sh.ocx.sdk.retry`. API-shape and scan tests sit in `sh.ocx.sdk.handshape` and see only the public surface.

### Key Decisions

| Decision | Rationale |
|----------|-----------|
| A contract wave `CW` adds the SpotBugs dependencies and locks, writes all 32 class stubs, implements the shared value types, writes the guard tests and the fixtures, wires the tag-split tasks, and pins japicmp with its self-test, all before any pipeline starts. | Locks, build files and `module-info.java` are hubs. The shared value types (`OcxProvisionException`, `Rejection`, `Found`, `ProvisionOptions`, `ProvisionEnvironment`, `Resolved`, `DisplayUrl`, `Versions`, `Targets`, `Source`, `Channel`) and the fixtures are used by every provision pipeline, so implementing them once, tested, removes every wait except the real code dependencies. |
| Ten pipelines in four waves. Wave 1: P1 session, P2 retry, P3 trust and cache, P4 archives, P5 transport and manifest, P6 family gate scripts. Wave 2: P7 acceptance and discovery (needs P3), P8 installer (needs P3, P4, P5). Wave 3: P9 end-to-end tiers. Wave 4: P10 integration. | The cut follows the package-private contracts of the design. The one dependency cycle a naive cut has, discovery reading the cache while the cache uses the trust checks, is removed by putting `Cache` with `Trusted`, `CallerIdentity` and `WindowsTrust` in one pipeline. The installer tests that need a real binary (`ProvisionTest`) live in P9, because they compose P7 and P8; P8 uses a test `Smoke` subclass instead. |
| The three binding-bound tiers are tag-split Gradle tasks (`provisionTest`, `integrationTest`, `consumerTest`) over the one test source set, not extra source sets. They sit outside `check` and run in `task test:integration`. | Design 14.1 and JAVA-TEST-06 deviation. A second source set needs its own dependency declarations and locks and gains nothing over tags. Declared inputs (`OCX_SDK_TEST_*`) and a disabled build cache keep a result from replaying across bindings. |
| OS-dependent decisions are pure functions that take the OS name, the architecture and the file-existence test as parameters, and the process identity as a `CallerIdentity` value built by factories (`unix`, `windows`, `unknown`). `ProvisionOptions` has a package-private `withPlatform(osName, osArch)` seam. Package-private collaborators of the installer are nested interfaces (`Installer.Moves`, `Installer.Waits`) and a non-final `Smoke` class that a test subclasses. No new top-level type is added to the 32. | The unit tier must cover every Windows rule on Linux (C-250's coverage floor allows no exclusion) and the design names these seams (move seam, injectable wait, test `Smoke`, identity seam). Public surface and the public-final rule are unchanged because the seams are package-private. |
| Acceptance of one candidate (design 5.2) is a pure function `Smoke.judge(version, ContractVersions, Requirement)` that returns the list of mismatches, plus a thin wrapper that spawns the handshake. The report set comes from the generated `Contract.reports()` (C-135). | The unit tier reaches discovery's contract logic with no binary; the provision tier proves the wrapper. A comparison between `Contract.errorsVersion()` (an `int`) and `ContractVersions.getErrors()` (a `Long`) goes through `long`. |
| SpotBugs with find-sec-bugs is wired on `:ocx-sdk`, limited by an include filter to the three hand packages, attached to `lint` and to `check`. Generated code is excluded because the regenerate-and-diff gate owns its bytes and a finding there is a generator finding. The T1 deviation row is replaced by a row that states this scope. | JAVA-LINT-10 condition one holds: the layer parses a network manifest, extracts a network archive and reads a shared cache. If SpotBugs cannot run on the Temurin 25 toolchain, step CW.1 returns `blocked: spotbugs` with the evidence and the orchestrator keeps T1's deferral row; C-251 is then recorded as deferred, never silently dropped. |
| Knob parity has two parts. The JUnit `ProvisionParityTest` (written in the wave) reads the vendored `knobs/www-setup-knobs.toml` and the hand sources. A script `scripts/knob_parity.py` compares the vendored file with the installer sources in `WWW_SETUP_DIR` (default `../www-setup`) and with the vendored file's own `PROVENANCE`. | SDK-PROV-01 asks for a parity test against the `www-setup` knob list. CI has no sibling checkout, so the vendored file is its evidence; the script keeps the vendored file honest where the installer is present (open question 2). |
| Integration and consumer tests are registry-free. The consumer tests stop after `found.toOcx().about()` and the `NOT_FOUND` branch of the design's example is compiled, not run. | The repository has no test registry. Design 14.5 allows the registry-free subset. A pull from a missing package without a registry would test the network, not the SDK (open question 1). |
| japicmp flags `failOnModification` and `failOnSourceIncompatibility` are set once in `ocx.api-compat` and used by `apiCompat`, `proofCompare` and the self-test. `japicmpSelfTest` compares fixture jar pairs and passes only when the added `withX` and the two-`module-info` pair are clean and the three breaking pairs fail. | ADR 0002 C-226. The plugin's defaults fail on nothing, so the flags are proved, not trusted. The nullness snapshot covers what japicmp cannot see. |
| Dependency changes in this track are limited to SpotBugs, find-sec-bugs and, if T3 left it out, JSpecify on the test runtime classpath (the nullness test reads `TYPE_USE` annotations through reflection, which needs the annotation classes loadable). | SDK-IDIOM-01: the hand layer adds no runtime dependency; `verifyNoRuntimeDependencies` and `publish:check-metadata` stay green. |

## Component Contracts

Contracts C-201 to C-226 are the ADR's, carried unchanged, each with the check that proves it here. Contracts from C-250 are this track's own.

Carried from ADR 0002

- **C-201** Packages — hand code only in the three hand packages, none in a generated package; `module-info.java` exports six packages and requires `java.net.http` and `jdk.security.auth`; `@NullMarked` per hand package. Proof: `ModuleExportsTest.exportsEveryGeneratedAndHandPackage`, `HandLayerPlacementTest.noHandFileInAGeneratedPackage`.
- **C-202** Caller-safe surface — no `Optional`, no generic varargs, no functional-type overload pair, every public class final, `private final` fields, no `set*`, no public static final primitive or `String`, none of the Kotlin scope-function names, `Sleeper` with one abstract method; Java, Kotlin and `@CompileStatic` Groovy consumers compile. Proof: `HandApiShapeTest.surfaceIsKotlinAndGroovySafe`, `ConsumerGroovyTest.endToEndRuns`, `:ocx-sdk-consumers:compileCallers`.
- **C-203** Allowed calls — no `ProcessBuilder`, `Runtime.exec`, `System.setProperty`, `System.exit`, `printStackTrace`, `System.out`, `System.err` or `getMessage()` in hand sources; `System.getenv` only in `ProvisionEnvironment`; the only `ocx` command is `--format=json version`. Proof: `HandSourceScanTest.handSourcesUseOnlyAllowedCalls`.
- **C-204** Typed names, raw values — `Session.withVar` and `withSecret` take `EnvName`; values byte-equal after `applyTo`; a value the client refuses throws the generated `OcxInvalidArgumentException`. Proof: `SessionTest.sessionNamesArePublicEnvVars`, `valuesPassUnchanged`.
- **C-205** Order — insertion order, last write wins, session unchanged by `applyTo`. Proof: `SessionTest.applyKeepsOrderAndLastWins`.
- **C-206** Redaction — a secret value never appears in `Session.toString()` or the applied `Ocx.toString()`. Proof: `SessionTest.secretNeverAppearsInToString`.
- **C-207** Classification — `shouldRetry` true exactly for a retryable `OcxException` of a known, non-passthrough command, mutating only with opt-in; never reads the message. Proof: `RetryPolicyTest.mutatingNeedsOptIn`, `neverRetriesPassthrough`, `neverRetriesAnUnknownOrEmptyCommand`, `classificationReadsNoMessage`.
- **C-208** Shared schedule — 3 attempts, 1 s, 30 s cap, factor 2, full jitter, mutating off; saturating arithmetic. Proof: `RetryPolicyTest.defaultsMatchTheSharedSchedule`, `delayWithJitterStaysInsideTheBound`, `extremeValuesSaturate`.
- **C-209** Outcome — first value returned, last failure rethrown as the same instance, non-retryable at once, other exceptions untouched, waits only between attempts. Proof: `RetryPolicyTest.returnsTheSameInstanceWhenAttemptsRunOut`, `nonOcxExceptionPropagatesAtOnce`, `waitsOnlyBetweenAttempts`.
- **C-210** Cancellation — a cancelled token or an interrupt ends a wait, starts no attempt, throws `OcxCancelledException`; the interrupt flag is set after an interrupt. The wait loop sleeps in slices of at most 10 ms, so the wait ends about 10 ms after the cancel. Proof: `RetryPolicyTest.cancelDuringWaitEndsTheWaitLongBeforeItsDelay` (a 30 s delay ends well inside a 10 s bound), `interruptDuringWaitSetsTheFlag`. The 50 ms figure is no longer measured, because no test verdict may depend on timing.
- **C-211** Discovery order — explicit binary, pin, PATH, cache newest first; `PIN_REJECTED` and `NOT_FOUND`; relative pin refused before a process starts; the PATH walk agrees with `Ocx.discover()`. Proof: `DiscoveryTest.explicitAndPinAreDecisive`, `DiscoveryRulesTest.relativePinIsRejected`, `DiscoveryTest.pathWalkAgreesWithGeneratedDiscover`.
- **C-212** Adoption is a contract match — handshake, version, errors, every command and every report version equal `Contract`; report set without `ErrorDocument`; `.bat` and `.cmd` refused before a process; busy retry. Proof: `DiscoveryTest.adoptsOnlyAContractMatch`, `batchFileIsRefusedBeforeSpawn`, `DiscoveryRulesTest.reportSetExcludesErrorDocument`, `SpawnBusyTest.acceptanceRetriesABusyBinary`, `ProvisionIntegrationTest`.
- **C-213** Read-only and offline — `discover` opens no socket, writes nothing, hashes nothing, keeps no static state. Proof: `DiscoveryTest.leavesTheCacheUntouchedAndOffline`.
- **C-214** Cache trust when reading — directories pass the trust checks; identity from `jdk.security.auth`, never `user.name`; unknown identity skips the cache; Windows owner and ACL rule. Proof: `CacheTest.untrustedCacheIsSkippedByDiscover`, `identityIgnoresUserNameProperty`, `WindowsTrustTest`.
- **C-215** Explicit only — only `download` and `ensure` open a connection; `PIN_REJECTED` makes no request. Proof: `ProvisionTest.ensureDownloadsOnlyWhenNothingIsFound`.
- **C-216** Transport — https and no userinfo on every hop, at most 5 hops, HTTP/1.1, CA bundle replaces the roots, no URL secret in any message or cause. Proof: `ProvisionNetTest.httpUrlRefusedBeforeAnyRequest`, `caBundleReplacesTrustRoots`, `redirectHopsAreChecked`, `OcxProvisionExceptionTest.noSecretInAnyMessageOrCause`.
- **C-217** Integrity — digest mismatch final, `<64 hex>.json` self-verifies, caps, schema 1, unknown properties ignored. Proof: `ProvisionNetTest.archiveDigestMismatchIsFinal`, `snapshotManifestVerifiesItsName`, `ManifestTest.unknownPropertiesAreIgnored`.
- **C-218** Single-member extraction — one regular-file member, fixed path, caps and kinds, no other file. Proof: `TarGzMemberTest`, `ZipMemberTest`.
- **C-219** Placement — one atomic rename of a staged, smoke-tested directory; owner-only directories, never links; N parallel downloads converge. Proof: `ProvisionTest.parallelInstallersConverge`, `CacheTest.groupWritableDirectoryIsRefused`, `CacheWindowsTest.createdDirectoryHasNoForeignWriter`, `InstallerPlaceTest`.
- **C-220** Knob grammar — setter, then variable, then default; empty is unset; truthy set; exactly the honoured names. Proof: `OptionsTest.setterBeatsVariableBeatsDefault`, `ProvisionParityTest.provisionReadsOnlyItsVariables`, `task lint:knobs`.
- **C-221** Never — no setup, no environment or property change, nothing outside the cache root, plain version at the cache join. Proof: `ProvisionParityTest.provisionNeverChangesTheEnvironmentOrRunsSetup`, `ProvisionNetTest.versionThatIsNotPlainNamesNoDirectory`.
- **C-222** Proxy — JVM properties, then snapshot variables with `NO_PROXY`, then default; `https` proxy scheme refused; 407 is `PROXY_AUTH`. Proof: `ProxyChoiceTest.httpsProxySchemeIsRefused`, `ProvisionNetTest.proxyFromSnapshotHonoursNoProxy`, `proxyDemandingBasicIsProxyAuth`.
- **C-223** CA hand-off — `Found.toOcx()` sets `OCX_EXTRA_CA_CERTS` after a bundle download unless the snapshot names it. Proof: `ProvisionTest.downloadHandsTheBundleToTheChild`.
- **C-224** Provision errors — one serializable `OcxProvisionException` with a `Kind`, paths as text, redacted. Proof: `OcxProvisionExceptionTest.survivesSerialization`, `ProvisionTest.refusedArchiveIsIncompatible`.
- **C-225** No wrapping — `Session` and `RetryPolicy` throw generated exceptions unchanged; the only `Throwable` subclass in the hand packages is `OcxProvisionException`. Proof: `HandApiShapeTest.onlyProvisionDefinesAnException`, `RetryPolicyTest.nonOcxExceptionPropagatesAtOnce`.
- **C-226** Additive growth — japicmp with pinned flags in `check`, `japicmpSelfTest` proves them, nullness equals a committed snapshot. Proof: `:ocx-sdk:japicmpSelfTest`, `HandApiShapeTest.nullnessMatchesTheSnapshot`.

New in this track

- **C-250** Test tiers in the build — `:ocx-sdk:provisionTest` (tag `provision`), `:ocx-sdk:integrationTest` (tag `integration`) and `:ocx-sdk-consumers:consumerTest` (tag `consumer`) each reuse the classes and classpath of the module's built-in `test` task (the T1 C-018 shape) with `includeTags`; `test` and every JDK leg exclude the three tags and T3's `real-binary`; `provisionTest` declares the inputs `OCX_SDK_TEST_BINARY` and `OCX_SDK_TEST_REFUSED_BINARY`, `integrationTest` declares `OCX_SDK_TEST_BINARY`, `OCX_SDK_TEST_EXPECT` and `OCX_SDK_TEST_CORE`, `consumerTest` declares `OCX_SDK_TEST_BINARY`; none is build-cacheable and none is a dependency of `check`; a missing variable fails the suite with a message that names `task test:integration`; a run that selects no test fails; the consumer module compiles its Kotlin test sources with `allWarningsAsErrors`. Check: `gradle_run.py --legs 25 check --dry-run` lists none of the three; `provisionTest` with the variables unset fails naming `task test:integration`. Red: tag one test class `provision` and run `test`; it is not selected.
- **C-251** SpotBugs gate — SpotBugs and find-sec-bugs (versions looked up in CW.1, pre-release filtered, pinned in the catalog) run as `:ocx-sdk:spotbugsMain` over the main source set, limited by `config/spotbugs/include.xml` to `sh.ocx.sdk.session`, `.retry` and `.provision`; the task is a dependency of `lint` and of `check`; no `ignoreFailures`, no suppression annotation; every entry of `config/spotbugs/exclude.xml` has a reason comment. Check: `gradle_run.py --legs 25 :ocx-sdk:spotbugsMain` exits 0; `git grep -n 'SuppressFBWarnings\|ignoreFailures' -- ocx-sdk build-logic` prints nothing. Red: a scratch hand class that calls `MessageDigest.getInstance("MD5")` fails the task with a find-sec-bugs pattern; discard it.
- **C-252** Shared test fixtures — `ocx-sdk/src/test/java/sh/ocx/sdk/provision/support/` holds `TestPki` (keytool: a CA with `-ext bc:c`, a leaf for `localhost` and `127.0.0.1`, PEM and PKCS12 exports in a temp directory, once per test JVM), `TlsServer` (`com.sun.net.httpserver.HttpsServer` on `127.0.0.1:0` with a request counter, serving `dist.json`, archives, redirects, slow and truncated bodies, chosen statuses), `ConnectProxy` (records each tunnel's host, can answer 407 with `Proxy-Authenticate: Basic`), `Archives` (builds tar.gz with ustar, pax `path`, GNU long name, links, directories, duplicates, base-256 size, pax `size`, `GNU.sparse` keys, truncated streams, and zips, in memory around given bytes) and `Binaries` (`accept()` and `refused()` copy the binding binaries from `OCX_SDK_TEST_BINARY` and `OCX_SDK_TEST_REFUSED_BINARY` into a temp tree; `garbage()` writes an executable named `ocx` or `ocx.exe` whose first line is `#!/nonexistent/ocx-test-garbage`, followed by fixed 0xff bytes; `standIn()` returns fixed non-executable member bytes for archive tests). A missing binding variable throws with a message naming `task test:integration`. No fixture is a shell script on any OS. Check: `FixturesNetTest` and `FixturesArchiveTest` pass; on Linux the builder's well-formed archives list the same members under `tar -tzf`. Red: break one PEM header in `TestPki`; `FixturesNetTest` fails.
- **C-253** Knob parity against the installer — `scripts/knob_parity.py` parses the vendored `knobs/www-setup-knobs.toml`, checks every file of the vendored directory against its `PROVENANCE`, and compares the knob names with the installer sources `src/install.sh` and `src/install.ps1` of `WWW_SETUP_DIR` (default `../www-setup`): every `OCX_INSTALL_*` name and `OCX_NO_MODIFY_PATH`, `OCX_HOME`, `OCX_MANAGED_CONFIG`, `OCX_EXTRA_CA_CERTS` and `GITHUB_PATH` found in the installer has a row, and every row with origin `www-setup` appears in the installer. The `PROVENANCE` check always runs and fails the task on any difference. When the installer directory is absent only the comparison is skipped: the script prints one line `knob parity SKIPPED: <dir> not found` and exits 0 unless a `PROVENANCE` problem was found; `--require` makes absence exit 1. `task lint:knobs` calls it. Check: `python3 -m unittest scripts.tests.test_knob_parity`. Red: delete one `www-setup` row from a fixture copy; the script names the installer knob without a row.
- **C-254** Message-read gate — `scripts/err_check.py` fails on a `getMessage()` or `getLocalizedMessage()` call in any Java file under `ocx-sdk/src/main/java` that is not under the generated tree, with comments and string literals stripped before matching; it prints `<path>:<line>` per hit. `task lint:err` calls it (SDK-ERR-01). Check: `python3 -m unittest scripts.tests.test_err_check`. Red: a fixture hand file that calls `e.getMessage()` exits 1 naming the file and line; the same text inside a comment or a string passes.
- **C-255** Dependency and import gate for the hand layer — `HandSourceScanTest.handImportsStayInTheAllowlist` allows only `java.`, `javax.net.ssl.`, `javax.security.`, `com.sun.security.auth.module.`, `org.jspecify.annotations.` and `sh.ocx.sdk.` imports in the three hand packages; `module-info.java` requires only the JDK modules `java.net.http`, `jdk.security.auth` and `static org.jspecify`; `verifyNoRuntimeDependencies` and `task publish:check-metadata` stay green with the new code. Check: those three commands exit 0. Red: a scratch hand class that imports `org.apache.commons.io.IOUtils` fails the scan.
- **C-256** japicmp pinned flags and self-test — `ocx.api-compat` sets `failOnModification = true` and `failOnSourceIncompatibility = true` for `apiCompat`, `proofCompare` and the self-test through one function; `:ocx-sdk:japicmpSelfTest` compares the fixture jar pairs under `ocx-sdk/src/japicmpFixtures/` and passes only when an added `withX` method and a pair whose jars both hold a `module-info.class` compiled with `--release 17` are clean, and a removed method, a changed return type and a new abstract method on an interface fail; `apiCompat` and `japicmpSelfTest` are dependencies of `lint` and `check`; the nullness snapshot `src/test/resources/api/hand-nullness.txt` is committed. No `onlyIf`, `enabled = false` or `ignoreFailures`. Check: `gradle_run.py --legs 25 :ocx-sdk:japicmpSelfTest` exits 0. Red: set `failOnModification = false` in a scratch copy; the self-test fails naming the pair that no longer fails.
- **C-257** Binding runner for the hand tiers — `scripts/run_bindings.py` runs, once per `ocx.sh/ocx/cli` binding, `:ocx-sdk:realBinaryTest :ocx-sdk:integrationTest` with `OCX_SDK_TEST_BINARY`, `OCX_SDK_TEST_EXPECT` and `OCX_SDK_TEST_CORE`; for the accepted binding it also runs `:ocx-sdk:provisionTest :ocx-sdk-consumers:consumerTest` with `OCX_SDK_TEST_REFUSED_BINARY` set to the binary of the binding the plan marks `refuse`; JUnit XML is collected after each run. Check: `python3 -m unittest scripts.tests.test_run_bindings scripts.tests.test_binding_plan`. Red: a fixture `ocx.toml` with no refused binding makes the runner exit 1 with one line.
- **C-258** Task wiring and documents — `ci:lint` additionally runs `lint:knobs` and `lint:err` (Gradle `lint` already carries `spotbugsMain`, `apiCompat` and `japicmpSelfTest`); `ci:test` runs `test:integration` after `testBasic` (T3's wiring, now running the hand tiers); `ci:deep` additionally runs `test:integration`; `AGENTS.md` lists each new root task as a bullet and names each Gradle task in prose (never as a bullet-leading span, which `test_agents_md.py` reads as a root task), and every backticked task name in it exists in `task --list-all`; `README.md` names the three packages in one short section that keeps the 25-word sentence limit; `CHANGELOG.md` has an Unreleased entry; `agentic/rules/java-library.md` has one row per deviation of ADR 0002 that names a house rule (JAVA-CONC-12 `ProvisionEnvironment`, JAVA-CONC-14 retry placement, JAVA-TEST-06 binding-bound tiers, the PATH-walk copy and the hashing under SDK-IDIOM-01 and SDK-WRAP-01; the `MessageDigest` and PATH-walk rows are reading heuristics that `HandSourceScanTest` and `task lint:wrap` do not cover, and the row says so) and replaces T1's SpotBugs row with the C-251 scope row. Check: `python3 -m unittest scripts.tests.test_agents_md scripts.tests.test_deviation_rule scripts.tests.test_task_surface`, `ocx exec -- task lock:check` and `ocx exec -- task ci:docs`. Red: add a backticked task that does not exist to `AGENTS.md`; the test fails.
- **C-259** Gate-proof cases — `scripts/gate_proof.py` gains cases that plant one violation each and expect the gate's marker: a hand class reading `getMessage()` (`lint:err`), a hand class using `ProcessBuilder` (`HandSourceScanTest`), a hand class with an `org.apache` import (`HandSourceScanTest`), a provision source naming an ignored knob (`ProvisionParityTest`), a removed hand `exports` line (`ModuleExportsTest`), an MD5 call in a hand class (`spotbugsMain`), and `failOnModification = false` (`japicmpSelfTest`). Check: `python3 scripts/gate_proof.py` (Linux) reports every case caught. Red: remove one expected marker from the table; the harness exits 1 for that case.
- **C-260** Version record of the tested binary — `Provision.testedOcx()` returns the literal `0.7.0` through a method (never an inlined constant); `scripts/version_records.py` reads that literal and `task scripts:records` fails when it differs from `ocx-sdk.tested-ocx` of `gradle.properties`. Check: `python3 -m unittest scripts.tests.test_version_records` and `task scripts:records`. Red: set `ocx-sdk.tested-ocx=0.7.1`; the task names the disagreeing record.
- **C-261** Windows host run — step P10.6 stages the tree with `scripts/wintest.sh`, then runs on the Windows host through `cmd.exe /c python scripts\gradle_run.py --legs 25 :ocx-sdk:test` for the hand packages' unit tests, which includes `CacheWindowsTest` and `ProvisionNetTest`, and `:ocx-sdk:provisionTest` for `ProvisionWindowsTest` when a Windows accept binary resolves. The commit body records each result. Where the host lacks `ocx`, the step records "Windows leg not run" and the deep CI tier on Windows stays the gate. Check: the commit body of P10.6 names each test class run and its result. Red: none (a host run); the pure-function coverage of every Windows rule on Linux is the standing proof.

## User-Experience Scenarios

The ADR's scenarios S-201 to S-262 are carried unchanged and keep their test names. The scenarios have two actors: a library caller (Java, Kotlin, Groovy) and a contributor who runs the gates.

| ID | Action | Expected outcome | Error cases |
|---|---|---|---|
| S-201 to S-204 | A caller sets session values and applies them to a client. | Typed names, raw values, order kept, secrets redacted. | A bad value throws the generated `OcxInvalidArgumentException` unchanged. |
| S-205 to S-214, S-246 | A caller wraps a call in `RetryPolicy.call`. | The shared schedule, retry only by the wire flag and the error's own command, a cancel ends the wait long before its delay. | A non-`OcxException` propagates at once; extreme settings saturate. |
| S-215 to S-218, S-256, S-260 to S-262 | A caller or the Gradle plugin runs `Provision.discover`. | Explicit binary, pin, PATH, cache; only a contract match is adopted; nothing is written. | `PIN_REJECTED`, `NOT_FOUND` with every rejected candidate listed, a relative pin or a `.cmd` refused before a process. |
| S-219, S-229, S-230, S-252 to S-254 | The cache directory is checked before it is read or created. | Owner-only, never a link, identity from `jdk.security.auth`, Windows owner and ACL rules. | An untrusted cache is skipped on discover and `CACHE` on download. |
| S-220 to S-224, S-228, S-234 to S-237, S-247, S-255 | A caller runs `Provision.ensure` or `download`. | Download only when nothing is found, https and sha256 verified, one atomic placement, parallel installers converge. | `NOT_HTTPS`, `CHECKSUM_MISMATCH`, `PROXY_AUTH`, `INCOMPATIBLE`, `CACHE` without a partial entry. |
| S-225 to S-227, S-258 | The archive reader extracts the one `ocx` member. | Only that member's bytes are written. | `TOO_LARGE` and `ARCHIVE` per the cap table, no output left. |
| S-231 to S-233 | A contributor changes a knob or an option. | The parity tests and `task lint:knobs` agree with the vendored knob files. | An unlisted or ignored name in a hand source fails the scan. |
| S-238, S-248 | An exception is serialized or rendered. | Every field survives; no URL secret appears in any message, cause or `source.json`. | A planted secret in any rendering fails the test. |
| S-239 to S-242, S-249 to S-251 | A contributor changes the public hand API. | The shape test, the module test, japicmp and the nullness snapshot agree. | A removed method, a changed return type or a narrowed nullness fails. |
| S-243 to S-245 | The tests run once per `ocx` binding and from three languages. | The accepted binding is adopted and decodes; the 0.6.8 binding is refused; Java, Kotlin and Groovy run the example. | A missing binding variable fails loudly naming `task test:integration`. |

## Interface changes

The public hand API is ADR 0002's `ic-hand-api` and the cache layout is its `ic-cache-layout`, both carried unchanged and built here. This track adds the repository surfaces below.

::::interface-change[T4 task names]{#ic-t4-tasks surface=repo-tasks kind=added compat=compatible}
| Task | Meaning |
|---|---|
| `lint:knobs`, `lint:err` | Knob parity against the installer, message-read grep |
| Gradle `provisionTest`, `integrationTest`, `consumerTest`, `spotbugsMain`, `japicmpSelfTest` | Binding-bound tiers, the SpotBugs gate, the japicmp proof |

:::example[Run the hand tiers once per binding]{#ex-t4-tiers mode=pseudo shape=cli}
```console
$ ocx exec -- task test:integration
<one run per ocx.sh/ocx/cli binding; the accepted binding also runs provisionTest and consumerTest; exit 0>
```
:::
::::

:::evidence[Task surface is checked by the task-surface test]{#ev-t4-tasks level=black-box source=planned result=not-run covers=ic-t4-tasks step=P10.1}
Test: task_list_all_names_every_t4_task
Step P10.1 extends `scripts/tests/test_task_surface.py` and `test_agents_md.py`.
:::

::::interface-change[T4 environment variables]{#ic-t4-env surface=repo-config kind=added compat=compatible}
| Name | Where | Meaning |
|---|---|---|
| `OCX_SDK_TEST_REFUSED_BINARY` | environment, set by `run_bindings.py` | Binary of the refused binding for the provision tier |
| `WWW_SETUP_DIR` | environment | Checkout of `ocx-sh/www-setup` for `scripts/knob_parity.py`; default `../www-setup` |

:::example[Knob parity where the installer is present]{#ex-t4-knobs mode=pseudo shape=cli}
```console
$ ocx exec -- task lint:knobs
<every installer knob has a row; every www-setup row is in the installer; exit 0>
```
:::
::::

:::evidence[Binding runner covers the new variable]{#ev-t4-env level=unit source=planned result=not-run covers=ic-t4-env step=P10.1}
Test: run_bindings_sets_the_refused_binary_for_the_accepted_binding
Step P10.1 writes it over a fixture `ocx.toml` and a fake `gradle_run.py`.
:::

:::not-verified{#nv-1}
- No hand code exists yet; every sketch of the design is unverified until its pipeline builds it.
- The generated names the hand code relies on (`EnvName` accessor, `Handshake`, `ContractVersions` getters, `Contract.reports()`, `OcxCancelledException.of`, `OcxFailedException.of`) are read in T3's tree by the wave; a name that differs is adapted in hand code or recorded as a finding.
- The Windows facts of ADR nv-1 (`setAcl` leaves the DACL as given, a SID string resolves, the owner of a fresh directory on an elevated token, `ZipFile.entries()` listing a repeated name on JDK 17, 21 and 25, a 407 on JDK 17, the tunnelling property read once, the real 0.7.0 archive layout) are unverified until their named tests run; the Windows ones need the host run of P10.6 or the deep CI tier.
- SpotBugs on the Temurin 25 toolchain with a find-sec-bugs plugin is unverified until CW.1.
:::

## Parallelization

The contract wave runs first. Wave 1 pipelines depend on the wave only and run in parallel. P7 needs the cache of P3. P8 needs the cache of P3, the archive readers of P4 and the transport of P5, and tests with a test `Smoke`, so it does not wait for P7. P9 composes everything with real binaries. P10 owns every hub file and runs last.

| Pipeline | Scope | Expected Files | Wave | Depends on | Marks | Status |
|----------|-------|----------------|------|------------|-------|--------|
| P1 | Covers C-204, C-205, C-206, C-225, S-201, S-202, S-203, S-204 | `ocx-sdk/src/main/java/sh/ocx/sdk/session/Session.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/SessionTest.java`, `.agents/plans/t4_generator_findings/p1.md` | 1 | — | | merged |
| P2 | Covers C-207, C-208, C-209, C-210, C-225, S-205, S-206, S-207, S-208, S-209, S-210, S-211, S-212, S-213, S-214, S-246 | `ocx-sdk/src/main/java/sh/ocx/sdk/retry/RetryPolicy.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/retry/RetryPolicyTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/RetryFailures.java`, `.agents/plans/t4_generator_findings/p2.md` | 1 | — | | merged |
| P3 | Covers C-214, C-219, C-221, S-219, S-229, S-230, S-252, S-253, S-254 | `ocx-sdk/src/main/java/sh/ocx/sdk/provision/CallerIdentity.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Trusted.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/WindowsTrust.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Cache.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/SourceRecord.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/CacheTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/WindowsTrustTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/CacheWindowsTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/CacheChildMain.java`, `ocx-sdk/src/test/resources/cache/**`, `.agents/plans/t4_generator_findings/p3.md` | 1 | — | hard | merged |
| P4 | Covers C-218, S-225, S-226, S-227, S-258 | `ocx-sdk/src/main/java/sh/ocx/sdk/provision/TarGzMember.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/ZipMember.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/CappedInput.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/TarGzMemberTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ZipMemberTest.java`, `.agents/plans/t4_generator_findings/p4.md` | 1 | — | | merged |
| P5 | Covers C-216, C-217, C-222, S-257, S-259 | `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Transport.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Fetch.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/ProxyChoice.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Pem.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Manifest.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Row.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/TransportTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/FetchTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProxyChoiceTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/PemTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ManifestTest.java`, `.agents/plans/t4_generator_findings/p5.md` | 1 | — | | merged |
| P6 | Covers C-220, C-253, C-254, S-232 | `scripts/knob_parity.py`, `scripts/err_check.py`, `scripts/tests/test_knob_parity.py`, `scripts/tests/test_err_check.py`, `scripts/tests/fixtures/knobs/**`, `scripts/tests/fixtures/err/**`, `.agents/plans/t4_generator_findings/p6.md` | 1 | — | | merged |
| P7 | Covers C-211, C-212, C-213, S-215, S-216, S-217, S-218, S-256, S-260, S-261, S-262 | `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Smoke.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Discovery.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/SmokeTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/DiscoveryRulesTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/DiscoveryWalkTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/DiscoveryTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/SpawnBusyTest.java`, `.agents/plans/t4_generator_findings/p7.md` | 2 | P3 | | merged |
| P8 | Covers C-215, C-216, C-217, C-219, C-221, C-222, C-224, S-221, S-222, S-223, S-224, S-234, S-235, S-247, S-255 | `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Installer.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionNetTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/InstallerPlaceTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionNetChildMain.java`, `.agents/plans/t4_generator_findings/p8.md` | 2 | P3, P4, P5 | hard | merged |
| P9 | Covers C-202, C-211, C-212, C-215, C-219, C-223, C-224, S-220, S-228, S-236, S-237, S-243, S-244, S-245 | `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionWindowsTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionIntegrationTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionChildMain.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/retry/RetryIntegrationTest.java`, `ocx-sdk-consumers/src/test/java/sh/ocx/consumers/hand/ConsumerJavaTest.java`, `ocx-sdk-consumers/src/test/kotlin/sh/ocx/consumers/hand/ConsumerKotlinTest.kt`, `ocx-sdk-consumers/src/test/groovy/sh/ocx/consumers/hand/ConsumerGroovyTest.groovy`, `.agents/plans/t4_generator_findings/p9.md` | 3 | P1, P2, P7, P8 | | merged |
| P10 | Covers C-201, C-202, C-203, C-220, C-224, C-226, C-250, C-251, C-252, C-253, C-254, C-255, C-256, C-257, C-258, C-259, C-260, C-261, S-231, S-232, S-233, S-238, S-239, S-240, S-241, S-242, S-248, S-249, S-250, S-251 | `taskfile.yml`, `taskfiles/lint.taskfile.yml`, `taskfiles/test.taskfile.yml`, `scripts/run_bindings.py`, `scripts/binding_plan.py`, `scripts/version_records.py`, `scripts/gate_proof.py`, `scripts/tests/test_run_bindings.py`, `scripts/tests/test_binding_plan.py`, `scripts/tests/test_version_records.py`, `scripts/tests/test_gate_proof.py`, `scripts/tests/test_task_surface.py`, `scripts/tests/test_agents_md.py`, `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `config/spotbugs/exclude.xml`, `ocx-sdk/src/test/java/sh/ocx/sdk/**/*CoverageTest.java`, `.agents/plans/t4_generator_findings/p10.md` | 4 | P1, P2, P3, P4, P5, P6, P7, P8, P9 | | merged |

The contract wave builds C-201, C-202 (shape), C-203, C-204 to C-206 value shapes, C-216 (display forms), C-220 (options), C-224 (exception), C-225, C-226 (flags, self-test, snapshot), C-250 to C-252, C-255, C-256 and the guard tests S-231, S-232, S-233, S-238, S-239, S-240, S-241, S-242, S-248, S-249, S-250, S-251. P10 re-verifies them in its integration steps, which is why they sit in P10's Scope.

```mermaid
graph TD
    accTitle: Pipeline waves of T4
    accDescr: The contract wave runs first. Wave 1 runs P1 to P6 in parallel. P7 waits for P3. P8 waits for P3, P4 and P5. P9 waits for P1, P2, P7 and P8. P10 integrates after every pipeline.
    CW["Contract wave CW: stubs, shared model, guard tests, fixtures, build wiring, SpotBugs, japicmp"]
    subgraph W1["Wave 1 - parallel"]
        P1["P1 session"]
        P2["P2 retry"]
        P3["P3 trust and cache"]
        P4["P4 archives"]
        P5["P5 transport, proxy, manifest"]
        P6["P6 family gate scripts"]
    end
    subgraph W2["Wave 2"]
        P7["P7 acceptance and discovery"]
        P8["P8 installer"]
    end
    subgraph W3["Wave 3"]
        P9["P9 end-to-end tiers"]
    end
    subgraph W4["Wave 4"]
        P10["P10 integration"]
    end
    CW --> P1
    CW --> P2
    CW --> P3
    CW --> P4
    CW --> P5
    CW --> P6
    P3 --> P7
    P3 --> P8
    P4 --> P8
    P5 --> P8
    P1 --> P9
    P2 --> P9
    P7 --> P9
    P8 --> P9
    P9 --> P10
    P6 --> P10
```

**Critical path:** CW → P3 → P8 → P9 → P10. P3 has five steps, P8 five, and every one of them forks JVMs or runs a local https server, so they bound wall-clock time.

**Shippable after wave:** 3. After wave 1, session and retry work and are tested; after wave 2 provision works against the test server; wave 3 adds the real-binary proof and wave 4 the task wiring and docs.

**Parallelization justification:** the three provision pipelines of wave 2 and 3 are real code dependencies (design 5.1 step 4, design 6 steps 9 to 16), not file overlap. The Gradle runs of up to six pipelines share one machine, so the orchestrator keeps the width at most three and starts P3, P5 and P4 first.

## Implementation Steps

> **Contract-first TDD:** the contract wave commits stubs, the shared model, the guard tests and the fixtures. Inside each pipeline step the work is Specify then Implement: the test comes from the ADR scenario and the design section the step names, before the code. A step runs the tests it wrote or touched once, with the narrowest command (the shorthands above), never `task verify`. A "red proof" means: change one expected value or one input of the test (never a generated file), see the named failure, revert. The run's two full gates are the integration gate (step P10.6) and the release gate (`/hex-finalize`).
>
> **Every step:** run `task gradle:format` before the last check so the formatter touches only the step's own files; the last step of a pipeline runs `LINT1` and writes the pipeline's findings file. A builder reads the generated public API in `ocx-sdk/src/generated/java` before using a name; where the design's sketch and the tree disagree, the tree wins for generated names and the design wins for hand behaviour.

### Contract wave

One serial chain. Findings of the wave go to `.agents/plans/t4_generator_findings/wave.md`; seam signatures go to `SEAMS`. A wave step that cannot go green because of the generated code returns `blocked: generator` with a finding.

- [ ] **CW.1 SpotBugs, test classpath and locks**
  - Goal: the one dependency change of the track, with locks and verification regenerated once.
  - Files: `gradle/libs.versions.toml`, `ocx-sdk/build.gradle.kts`, `config/spotbugs/include.xml`, `config/spotbugs/exclude.xml`, `agentic/rules/java-library.md`, `grimoire.lock`, `.claude/rules/java-library.md`, `.opencode/rules/java-library.md` (and any other client copy that grim install writes), `ocx-sdk/gradle.lockfile`, `buildscript-gradle.lockfile`, `gradle/verification-metadata.xml`, `gradle/verification-keyring.keys`, `.agents/plans/t4_generator_findings/wave.md`
  - Covers: C-251, C-255
  - Details: look up, with T1's rule (the highest version in `maven-metadata.xml` with no `-M`, `-RC`, `-alpha`, `-beta`, `-SNAPSHOT` or `-ea` qualifier, never the `<release>` tag, recorded in the commit body ending "pre-release filtered"), the SpotBugs Gradle plugin `com.github.spotbugs`, SpotBugs itself and `com.h3xstream.findsecbugs:findsecbugs-plugin`. Pin all three in the catalog. Apply the plugin in `ocx-sdk/build.gradle.kts`, add find-sec-bugs as a `spotbugsPlugins` dependency, set `spotbugs { }` to the main source set only through the extension's source-set property (never `enabled = false`), `includeFilter` to `config/spotbugs/include.xml` (a `Match` on the package regex `sh\.ocx\.sdk\.(session|retry|provision)`), `excludeFilter` to `config/spotbugs/exclude.xml` (an empty `FindBugsFilter` with a comment that every entry needs a reason), a pinned `effort` and `reportLevel`, and `ignoreFailures` left at its default. Make `spotbugsMain` a dependency of `lint` and of `check`. Add JSpecify to the test runtime classpath if T3 left it off (read `ocx-sdk/build.gradle.kts` first); the nullness test reads `TYPE_USE` annotations by reflection. Replace T1's "SpotBugs is deferred" row in `agentic/rules/java-library.md` with a row that cites JAVA-LINT-10 and JAVA-PLAT-10 and states: wired for the three hand packages, find-sec-bugs alongside, generated code excluded because `sdkgen:check` owns its bytes. Then run `ocx exec -- grim lock` and `ocx exec -- grim install` and commit every client copy they write (`git status --porcelain` names them); `agentic/rules/java-library.md` is a grim path source, so an unlocked edit makes `task lock:check` report it `stale` or `modified`. Run `task gradle:lock`, review every new `origin="Generated by Gradle"` and `ignored-key` entry and justify each in the commit body, rerun and check no lock file changes. Red: a scratch hand class `sh.ocx.sdk.provision.ScratchMd5` calling `MessageDigest.getInstance("MD5")` makes `:ocx-sdk:spotbugsMain` fail with a find-sec-bugs pattern; delete it. If SpotBugs or the plugin cannot run on the Temurin 25 toolchain, return `blocked: spotbugs` with the failing command and message; the orchestrator keeps the deferral row and marks C-251 deferred.
  - Acceptance: `gradle_run.py --legs 25 :ocx-sdk:spotbugsMain` exits 0 on the T3 tree; `verifyNoRuntimeDependencies` exits 0; `python3 -m unittest scripts.tests.test_deviation_rule` exits 0; `ocx exec -- task lock:check` exits 0.
- [ ] **CW.2 Skeleton: module descriptor, package-info files and all 32 stubs**
  - Goal: every public signature and every package-private seam of the design compiles under the full gate, so each pipeline starts from a tree that builds.
  - Files: `ocx-sdk/src/main/java/module-info.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/session/package-info.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/session/Session.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/retry/package-info.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/retry/RetryPolicy.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/retry/Sleeper.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/package-info.java`, the 32 types of design 1 under `ocx-sdk/src/main/java/sh/ocx/sdk/provision/`, `ocx-sdk/src/test/java/sh/ocx/sdk/ModuleExportsTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/handshape/HandLayerPlacementTest.java`, `.agents/plans/t4_seams.md`
  - Covers: C-201, S-241, S-242
  - Details: first write the two tests from design 14.3 (`exportsEveryGeneratedAndHandPackage`: exports equal the three generated plus the three hand packages and `requires java.net.http` and `requires jdk.security.auth`, read with `ModuleDescriptor.read` from the compiled class; `noHandFileInAGeneratedPackage`: no source file directly under `MAIN`, `types/` or `json/`, and each hand package has a `package-info.java` with `@NullMarked`) and see both red. Then add the three `exports`, the two `requires`, three `package-info.java` and the stubs. Public signatures come from design 2, 3.1, 4 and 11 exactly (names, parameter types, `@Nullable` where the design writes it, Javadoc that says what the member does, serial form). Public classes are final and `Sleeper` has one abstract method. Package-private types get the narrowest signature the design's sections 5 to 9 imply, and every bodied member throws `new UnsupportedOperationException("not implemented: <pipeline id>")` naming the pipeline that fills it. Fix these seams, and list each in `SEAMS` with its exact signature, its owner and its users: `Cache.openForRead(Path root, CallerIdentity id)` returning `@Nullable Cache` (null when untrusted, never throws for trust), `Cache.openForWrite(Path root, CallerIdentity id)` (throws `CACHE`), `Cache.trustedVersions()` newest first, `Cache.entry(String version, String target)`, static `Cache.plainVersion(String)`, `newStaging()` (creates `<v1>/.tmp-<16 hex from SecureRandom>/` owner-only and cross-checks its owner; `CACHE` "the process identity could not be confirmed" on an owner the identity does not accept), `createVersionDir(String version)` (creates `<v1>/<version>/` owner-only, design 6 step 15, owned like the staging directory), `recheck()`, `sweep()`, `moveAside(Path)`, `SourceRecord` read and write; `CallerIdentity.current()`, `unknown()`, `unix(long uid)`, `windows(...)`; `Smoke` as a non-final package-private class with `accept(Path binary, Requirement requirement, Source source)` returning `Found`, a nested `Requirement`, and the pure `judge(String version, ContractVersions contract, Requirement requirement)` returning the mismatch list; `Transport.create(Resolved, Fetch.Waits)`, `Fetch.toBytes(Transport, URI, long cap)` and `Fetch.toFile(Transport, URI, Path, long cap)` returning the sha256 and size, with nested `Fetch.Waits` and `Fetch.Deadlines` for tests; `Manifest.parse(byte[], URI source)`, `Manifest.pick(...)` returning `Row`; `TarGzMember.extract(Path archive, Path out, Set<String> acceptedNames)` and the same for `ZipMember`, throwing `OcxProvisionException` with no output left; `Discovery.discover(Resolved, Smoke)`; `Installer` constructed from `(Resolved, Smoke, Installer.Moves, Installer.Waits)` with nested interfaces `Moves` and `Waits`, and `download()`. `Provision.discover`, `download` and `ensure` are written in full in this step as thin calls to `Discovery.discover` and `Installer.download` (they are the wave's, final), and `Provision.testedOcx()` returns `"0.7.0"` through a method. Run `lint` for `:ocx-sdk` (compile, Error Prone, NullAway, Checkstyle, javadoc, SpotBugs); stubs must pass the full gate with no suppression.
  - Acceptance: `UNIT sh.ocx.sdk.ModuleExportsTest` and `UNIT sh.ocx.sdk.handshape.HandLayerPlacementTest` pass; `gradle_run.py --legs 25 :ocx-sdk:lint` exits 0; `jar --describe-module` on the `:ocx-sdk:jar` shows six exports. Red: delete one `exports` line; `ModuleExportsTest` fails; restore it.
- [ ] **CW.3 The shared model, implemented**
  - Goal: the value types every provision pipeline uses work, so no pipeline waits for them.
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/session/Session.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/retry/RetryPolicy.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/{ProvisionOptions,ProvisionEnvironment,Resolved,Source,Channel,Rejection,OcxProvisionException,Found,DisplayUrl,Versions,Targets}.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/OptionsTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/OcxProvisionExceptionTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/DisplayUrlTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/VersionsTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/TargetsTest.java`, `.agents/plans/t4_seams.md`
  - Covers: C-216, C-220, C-224, C-260, S-231, S-238, S-248
  - Details: write the tests first from design 4, 6.1, 9.5, 10 and 11, then implement. `Session` and `RetryPolicy` get their immutable shape only: fields, `empty()` and `defaults()`, every `withX` returning a copy (`withAttempts` stores the raw value, a negative `Duration` throws `IllegalArgumentException`), getters; `applyTo`, `toString`, `shouldRetry`, `delay`, `call` and `execute` stay stubs for P1 and P2. `ProvisionOptions` is complete, including the package-private `withPlatform(osName, osArch)` seam and a `toString` that lists snapshot names only and display URLs. `ProvisionEnvironment` is the one `System.getenv()` reader, holds the honoured environment names as a code constant, answers only that allowlist (an unlisted name is `IllegalArgumentException`) and looks a name up ignoring case on Windows. `Resolved` resolves each option as setter, then variable, then default, treats an empty variable as unset, makes `withBinary` and `withCacheDir` paths absolute against `user.dir`, and reads `OCX_INSTALL_FORCE` as true only for `1 true yes TRUE YES True Yes`. `OcxProvisionException` has the 19 kinds of design 11, no public constructor, serial form with the path as text, `getKind`, `getPath`, `getUrl`, `getStatus`, `getRejected`, a message built from the typed fields that names the next action, and package-private factories that build every message through `DisplayUrl`; a URL or proxy parse failure is built with no cause. `Rejection` is `Serializable` with its path as text. `Found` holds the path, version, source, the acceptance's `Ocx` and the CA bundle, and `toOcx()` sets `OCX_EXTRA_CA_CERTS` to the bundle as supplied (a path made absolute) unless the snapshot names it. `Versions` parses `X.Y.Z[-pre][+build]`, compares cores, and ignores pre-release and build in the equality of cores. `Targets` follows design 6.1 including musl evidence from a file-existence predicate, the gnullvm-then-msvc fallback, the cache directory target and the accepted member names. Tests: `OptionsTest.setterBeatsVariableBeatsDefault` and the truthy set (floor 12 cases); `OcxProvisionExceptionTest.survivesSerialization` (one instance per kind, a `Rejection` path, the OS path forms) and `noSecretInAnyMessageOrCause` at the exception level (a planted password, userinfo, query token and fragment in every field; the walk covers `getCause()` and `getSuppressed()` before and after serialization); `DisplayUrlTest`, `VersionsTest`, `TargetsTest` over `os.name` and `os.arch` pairs (floor 12 pairs). Red: change one expected kind in the serialization test; revert.
  - Acceptance: each of the five test classes passes on JDK 25 and 17 under `UNIT2 <class>`; `LINT1` exits 0.
- [ ] **CW.4 Guard tests and the vendored knob files**
  - Goal: the cross-cutting scans and shape tests exist before any pipeline code, so every pipeline lands under them.
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/handshape/HandApiShapeTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/handshape/HandSourceScanTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionParityTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/support/TomlSubset.java`, `ocx-sdk/src/test/resources/knobs/www-setup-knobs.toml`, `ocx-sdk/src/test/resources/knobs/jvm-knobs.toml`, `ocx-sdk/src/test/resources/knobs/PROVENANCE`, `ocx-sdk/src/test/resources/api/hand-nullness.txt`
  - Covers: C-202, C-203, C-220, C-221, C-225, C-226, C-255, S-232, S-233, S-239, S-240, S-249, S-251
  - Details: vendor `/home/mherwig/dev/ocx-sh/ocx-sdk-rust/tests/fixtures/www-setup-knobs.toml` byte for byte (39 rows), and write `PROVENANCE` with the Rust repository, its commit (`git -C ../ocx-sdk-rust log -1 --format=%H -- tests/fixtures/www-setup-knobs.toml`), the source path and one sha256 per file. `jvm-knobs.toml` holds the 13 Java-only rows of design 10 in the same row format. `TomlSubset` is a 40-line reader of `[[knob]]` rows (`name`, `origin`, `class`, `note`) in test code. `HandApiShapeTest` (package `sh.ocx.sdk.handshape`) implements the list of design 14.3: `surfaceIsKotlinAndGroovySafe`, `onlyProvisionDefinesAnException`, `nullnessMatchesTheSnapshot`; reflection reads every class of the three hand packages from the compiled output directory the test JVM sees, and the nullness dump reads `getAnnotatedReturnType()` and `getAnnotatedParameterTypes()` with the JSpecify annotation classes on the test classpath. Write `hand-nullness.txt` from the design (every member non-null by the package `@NullMarked`, except those the design writes `@Nullable`: `OcxProvisionException.getPath`, `Rejection.getCause`, and the `T extends @Nullable Object` bound of `RetryPolicy.call`), never from the stubs' observed output. `HandSourceScanTest` implements `handSourcesUseOnlyAllowedCalls` (C-203, design 14.3) and `handImportsStayInTheAllowlist` (C-255); the scan strips comments and string literals first. `ProvisionParityTest` implements `everyKnobHasAClassThatHolds`, `everyInstallerKnobIsHandledByTheTable`, `provisionReadsOnlyItsVariables` (the code allowlist of `ProvisionEnvironment` equals the honoured environment rows of both files minus `with_force`; every `OCX_*`, `*_PROXY` and `*_proxy` literal of the hand sources is in that set or is a named knob inside a string literal; no ignored name appears in any hand source), `anHonouredDistUrlReachesTheDownload` and `provisionNeverChangesTheEnvironmentOrRunsSetup` (no `System.setProperty`, `self setup`, `config setup`, `ProcessBuilder`, `Runtime.getRuntime`). The behaviour tests of `anHonouredDistUrlReachesTheDownload` need the installer and stay red until P8 lands; the file records this in a comment naming P8. Each test class counts its cases and fails on none. Red: add `OCX_INSTALL_QUIET` as a code literal in a scratch hand file; `provisionReadsOnlyItsVariables` fails naming it; delete the file.
  - Acceptance: every method of the three classes passes on the wave's tree except `anHonouredDistUrlReachesTheDownload`; `UNIT sh.ocx.sdk.handshape.*` and `UNIT sh.ocx.sdk.provision.ProvisionParityTest` print their result lines.
- [ ] **CW.5 Network fixtures**
  - Goal: `TestPki`, `TlsServer` and `ConnectProxy`, proved by their own test.
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/provision/support/TestPki.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/support/TlsServer.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/support/ConnectProxy.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/FixturesNetTest.java`
  - Covers: C-252
  - Details: follow design 14.2. `TestPki` runs `<java.home>/bin/keytool` (`.exe` on Windows) once per test JVM into a temp directory, with a CA (`-ext bc:c`), a leaf for `localhost` and `127.0.0.1` (`-ext san=dns:localhost,ip:127.0.0.1`) signed by `-gencert`, a PEM export of the CA and of the chain and a PKCS12 server store. `TlsServer` starts an `HttpsServer` on `127.0.0.1:0`, counts every request, and exposes handlers for a body, a redirect to a given URL, a slow body (bytes with a delay), a body cut short, a chosen status and a status that changes per request (503 then 200). `ConnectProxy` is a `ServerSocket` that accepts `CONNECT host:port`, records the host, pipes bytes to the target, and can answer `407` with `Proxy-Authenticate: Basic realm="x"` instead. All three close in `AutoCloseable`. `FixturesNetTest` proves: a client that trusts the CA bundle reads a body over https; a client with the default trust store refuses the certificate; the redirect and the status sequence work; the proxy records the tunnel host and the 407 mode answers 407. Floor 6 cases. No shell script. Red: break one PEM header in `TestPki` in a scratch run; the trusting read fails; revert.
  - Acceptance: `UNIT2 sh.ocx.sdk.provision.FixturesNetTest` passes on JDK 25 and 17.
- [ ] **CW.6 Archive and binary fixtures**
  - Goal: `Archives` and `Binaries`, proved by their own test.
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/provision/support/Archives.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/support/Binaries.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/support/Bindings.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/FixturesArchiveTest.java`
  - Covers: C-252
  - Details: `Archives` writes tar by hand (512-byte headers, octal fields, the checksum rule) and gzip with `GZIPOutputStream`, and zip with `ZipOutputStream`; it never uses the reader under test. It offers a builder of entries: regular file, directory, symlink, hard link, a pax extended header with chosen records (`path`, `size`, a `GNU.sparse.*` key, a malformed length), a GNU `L` long name, a ustar prefix, a base-256 size field, a duplicate entry, a truncated stream, and a stream of a chosen decompressed size made of repeated zero bytes written through the gzip stream so a 513 MiB member costs under 1 MiB on disk. It adds a zip builder with a repeated central-directory name. `Binaries.accept()` and `refused()` copy the file named by `OCX_SDK_TEST_BINARY` and `OCX_SDK_TEST_REFUSED_BINARY` into a fresh temp tree as `ocx` or `ocx.exe` with execute permission; an unset variable throws an `AssertionError` whose message names `task test:integration`. `garbage()` writes an executable named `ocx` or `ocx.exe` whose first line is `#!` and a path of an interpreter that does not exist, then fixed 0xff bytes (the kernel refuses it with "no such file", so the JDK never falls back to `/bin/sh`). `standIn()` returns fixed non-executable member bytes. `Bindings` holds the JUnit tag constants and a JUnit extension that fails a `provision` or `integration` test with the same message when a variable is unset. `FixturesArchiveTest` writes archives and checks them with the JDK (`GZIPInputStream` and `ZipFile` read the entries back) and, on Linux (the method carries `@EnabledOnOs(OS.LINUX)`), checks that `tar -tzf` lists the same members for the well-formed archives; the malformed ones are checked by their raw bytes. Floor 8 cases. Red: change one header byte the checksum covers; the `tar -tzf` comparison fails; revert.
  - Acceptance: `UNIT2 sh.ocx.sdk.provision.FixturesArchiveTest` passes on JDK 25 and 17.
- [ ] **CW.7 Test tiers in the build, and the consumer module's hand tests**
  - Goal: the tag-split tasks and declared inputs, and the consumer module ready for the three languages.
  - Files: `ocx-sdk/build.gradle.kts`, `ocx-sdk-consumers/build.gradle.kts`, `build-logic/src/main/kotlin/ocx.java-conventions.gradle.kts`, `ocx-sdk-consumers/src/test/java/sh/ocx/consumers/hand/package-info.java`, `ocx-sdk-consumers/src/test/java/sh/ocx/consumers/hand/ConsumerBinary.java`, `ocx-sdk-consumers/src/test/java/sh/ocx/consumers/hand/ConsumerBinaryTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/TierWiringTest.java`
  - Covers: C-250, S-245
  - Details: read what T3 left in the two build files and extend them. In `:ocx-sdk` register `provisionTest` and `integrationTest` as `Test` tasks over the built-in `test` task's classes and classpath, `useJUnitPlatform { includeTags("provision") }` and `"integration"`, with the declared inputs of C-250 read as `providers.environmentVariable`, `outputs.cacheIf { false }`, and `group = "verification"`; add the three tags to the `excludeTags` of `test` and of every JDK leg in the convention plugin (T3's `real-binary` is already there); keep all of them out of `check`. In `:ocx-sdk-consumers` register `consumerTest` the same way (tag `consumer`, input `OCX_SDK_TEST_BINARY`), exclude the tag from `test`, set Kotlin `allWarningsAsErrors` for the test source set, and make sure `src/test` can hold Java, Kotlin and Groovy sources (add the Groovy and Kotlin test source directories if T3 did not). Create the package directory `sh/ocx/consumers/hand` in the consumer test tree with a `package-info.java`, and the consumer-side guard, because `Binaries` and `Bindings` live in the `ocx-sdk` test source set and the consumer module cannot see them: `ConsumerBinary` is a small public final Java class with `static Path binary()` that reads `OCX_SDK_TEST_BINARY` and throws an `AssertionError` whose message names `task test:integration` when it is unset or names no file (callable from Kotlin and Groovy tests of the same module), and `ConsumerBinaryTest` (tag `consumer`) calls it, so `consumerTest` always discovers one test and, with the variable unset, ends in that message and not in "no tests discovered". `TierWiringTest` (a durable test in the unit tier) asserts the tag constants of `Bindings` equal the strings the build uses and that `OCX_SDK_TEST_BINARY` unset makes `Binaries.accept()` fail with the message that names `task test:integration`. Run `gradle_run.py --legs 25 check --dry-run` and read the plan; run each new task with its variables unset and see the message; a task that selects no tests fails ("no tests discovered"). Red: remove `provision` from the `excludeTags` of `test`; `TierWiringTest` or the dry run shows the leak; restore.
  - Acceptance: `check --dry-run` lists none of `provisionTest`, `integrationTest`, `consumerTest`; `:ocx-sdk-consumers:compileCallers` and `:ocx-sdk-consumers:compileTestKotlin` exit 0; `:ocx-sdk-consumers:consumerTest` with `OCX_SDK_TEST_BINARY` unset fails with the message that names `task test:integration` and, with it set to the accept binary, passes `ConsumerBinaryTest`.
- [ ] **CW.8 japicmp flags, self-test and lint binding**
  - Goal: C-226's gate with its proof, bound to the task CI runs.
  - Files: `build-logic/src/main/kotlin/ocx.api-compat.gradle.kts`, `ocx-sdk/build.gradle.kts`, `ocx-sdk/src/japicmpFixtures/**`, `.agents/plans/t4_generator_findings/wave.md`
  - Covers: C-226, C-256, S-250
  - Details: in `ocx.api-compat` set `failOnModification = true` and `failOnSourceIncompatibility = true` through one function that `apiCompat`, `proofCompare` and the self-test all call; add `apiCompat` and `japicmpSelfTest` to the dependencies of `lint` as well as `check`. The self-test compares fixture jar pairs built from tiny sources under `ocx-sdk/src/japicmpFixtures/<case>/{old,new}/` (compile with `--release 17` on the Temurin 25 toolchain, then jar). Cases: an added `withX` method (must pass); an added method on a class and a pair whose jars both hold a `module-info.class` (must pass); a removed method (must fail); a changed return type (must fail); a new abstract method on an interface (must fail). The task passes only when every case has its expected verdict, and prints one line per case. The mechanism is the builder's decision and goes in the commit body: it must run the same flag function the real comparison uses and must not use `onlyIf`, `enabled = false` or `ignoreFailures`; acceptable forms are a nested `GradleBuild` per pair, a TestKit-driven test in `build-logic`, or a custom task type that calls japicmp's API with the flags read from that one function. If no mechanism can prove the plugin's own flags, return `infeasible` with the three mechanisms tried and what each did, and the orchestrator re-plans (open question 3). Red: set `failOnModification = false` in a scratch copy; the self-test fails naming the pair that no longer fails; revert.
  - Acceptance: `gradle_run.py --legs 25 :ocx-sdk:japicmpSelfTest` exits 0 with five case lines; `:ocx-sdk:apiCompat` still prints its one skip line while no baseline exists.

Check: the contract wave ends with `git status --porcelain` empty, `gradle_run.py --legs 25 :ocx-sdk:lint` green, the guard tests green except `anHonouredDistUrlReachesTheDownload`, and `.agents/plans/t4_generator_findings/wave.md` free of `## Finding` headings. The coverage verification and the behaviour tests that name `UnsupportedOperationException` stubs are red until their pipelines land; that is expected and is not run here.

### Pipeline steps

Every pipeline starts from the wave's tip (wave 2 and later from the tips of their dependencies). A pipeline edits only its own declared files, fills only the stubs it owns, and returns `blocked: pipeline Pn` with the evidence when a defect sits in another pipeline's file.

#### P1 Session

Findings file: `.agents/plans/t4_generator_findings/p1.md`. Tests live in package `sh.ocx.sdk` so they can use T3's `FakeOcx` and `TestLaunchers` to read the real child environment.

- [ ] **Step P1.1:** `Session.applyTo` and the name and value tests
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/session/Session.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/SessionTest.java`, `.agents/plans/t4_generator_findings/p1.md`
  - Covers: C-204, C-205, S-201, S-202, S-203
  - Details: tests first from design 2. `sessionNamesArePublicEnvVars`: by reflection every public writer of `Session` takes an `EnvName` as its name parameter and none takes a `String` name; every `EnvName` obtainable from `PublicEnv.all()` and from `fill` of each `PublicEnv` pattern is accepted. `valuesPassUnchanged`: values with non-ASCII text, `=` and JSON text, applied with `applyTo` to an `Ocx` built through `TestLaunchers` over `FakeOcx` in `env` mode, equal the child's environment bytes exactly. `applyKeepsOrderAndLastWins`: a name written twice ends with the last value; `applyTo` twice gives equal results; the session is unchanged afterwards (compare `toString` before and after). Then implement `applyTo`: apply pairs in insertion order, `withSecretEnv` for a redacted pair and `withEnv` otherwise, the name through the generated `EnvName` accessor, no trim, parse or default. A value the generated client refuses throws its `OcxInvalidArgumentException` unchanged (assert the class, and that the same instance reaches the caller). Floor 8 cases. Red: assert the opposite order once; revert.
  - Run: `UNIT sh.ocx.sdk.SessionTest`.
- [ ] **Step P1.2:** Redaction and findings
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/session/Session.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/SessionTest.java`, `.agents/plans/t4_generator_findings/p1.md`
  - Covers: C-206, C-225, S-204
  - Details: `secretNeverAppearsInToString`: a `withSecret` pair, and a `withVar` pair under a name whose `isSecret()` holds, never show their value in `Session.toString()` nor in the `toString()` of the applied `Ocx`; the format is `[NAME=value, SECRET=<redacted>]`; an ordinary pair shows its value. Implement `toString`. Add the reuse test (a session applied to two clients leaves both and itself as expected). Run `LINT1` and the whole `SessionTest`; write `.agents/plans/t4_generator_findings/p1.md`. Red: print the secret value in a scratch `toString`; the test fails; revert.
  - Run: `UNIT sh.ocx.sdk.SessionTest`, then `LINT1`.

#### P2 Retry

Findings file: `.agents/plans/t4_generator_findings/p2.md`. `RetryFailures` (public, package `sh.ocx.sdk`) builds failures: `failed(command, retryable)` through `OcxFailedException.of(document)`, `timedOut()`, `exited(code)` and a cancelled one through `OcxCancelledException.of(null)`, using package-private constructors where `of` does not exist.

- [ ] **Step P2.1:** Classification
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/retry/RetryPolicy.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/retry/RetryPolicyTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/RetryFailures.java`, `.agents/plans/t4_generator_findings/p2.md`
  - Covers: C-207, S-205, S-206, S-207, S-208
  - Details: tests first from design 3.2. `mutatingNeedsOptIn` (a retryable failure of a mutating command: one attempt by default, three with `withMutating(true)`), `neverRetriesPassthrough` (every command for which `Contract.isPassthrough` holds, with and without opt-in), `neverRetriesAnUnknownOrEmptyCommand`, `everyCommandFollowsItsSet` (all of `Contract.commands()`), `classificationReadsNoMessage` (two failures equal but for the message decide alike), `timedOutAndCancelledAreNotRetried`. Implement `shouldRetry` exactly as the five conditions of design 3.2: an `OcxException`, `isRetryable()`, a non-null known command, not passthrough, mutating only with opt-in. The command comes from the exception's `getCommand()`; the class holds no list of commands and never calls `getMessage()`. Floor 20 cases (the command-driven tests count one per command). Red: make the passthrough test expect a retry for one command; revert.
  - Run: `UNIT sh.ocx.sdk.retry.RetryPolicyTest`.
- [ ] **Step P2.2:** Schedule and saturation
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/retry/RetryPolicy.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/retry/RetryPolicyTest.java`, `.agents/plans/t4_generator_findings/p2.md`
  - Covers: C-208, S-209, S-210, S-246
  - Details: `defaultsMatchTheSharedSchedule` (3, 1 s, 30 s, jitter on, mutating off, no token), `delayWithoutJitterIsTheBound` (`min(max, initial * 2^(n-1))`), `delayWithJitterStaysInsideTheBound` (10,000 draws in `[0, bound]`), `extremeValuesSaturate` (attempts 0 and -5 make one attempt; `delay(0)` and `delay(-1)` equal `delay(1)`; `delay(Integer.MAX_VALUE)` with `Duration.ofDays(200_000)` delays, jitter on and off, throws nothing and stays in `[0, Long.MAX_VALUE]` nanoseconds; `initialDelay` above `maxDelay` starts at `maxDelay`). Implement `delay` with saturating nanosecond arithmetic per design 3.3 (a shift guard or `Math.multiplyHigh`), the jitter draw `ThreadLocalRandom.current().nextLong(0, bound + 1)` except at `Long.MAX_VALUE`, where `nextLong() & Long.MAX_VALUE`. Floor 10 cases. Red: remove the saturation guard in a scratch run; `extremeValuesSaturate` fails; restore.
  - Run: `UNIT sh.ocx.sdk.retry.RetryPolicyTest`.
- [ ] **Step P2.3:** `call`, `execute`, waits and cancellation
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/retry/RetryPolicy.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/retry/RetryPolicyTest.java`, `.agents/plans/t4_generator_findings/p2.md`
  - Covers: C-209, C-210, C-225, S-211, S-212, S-213, S-214
  - Details: `returnsTheSameInstanceWhenAttemptsRunOut` (three retryable failures: the third instance is thrown, two waits recorded by a recording `Sleeper`), `nonOcxExceptionPropagatesAtOnce` (an `IllegalStateException`: one attempt, no wait), `waitsOnlyBetweenAttempts`, a returning call returns its value and `execute` behaves as `call` for a `Runnable`, `cancelDuringWaitEndsTheWaitLongBeforeItsDelay` (a 30 s wait, no sleeper, the token cancelled from another thread once the worker sits in its timed sleep; `OcxCancelledException` inside a 10 s bound, no further attempt; `@Timeout`; the 50 ms bound is no longer measured), `interruptDuringWaitSetsTheFlag` (the exception is `OcxCancelledException` and `Thread.currentThread().isInterrupted()` holds; clear the flag in the test). Implement design 3.4: `catch (OcxException)` only, rethrow the same instance, `wait(d)` that checks the token, sleeps in slices of at most 10 ms recomputed from `System.nanoTime()` or calls the sleeper, re-sets the interrupt flag and throws `OcxCancelledException.of(e)` on `InterruptedException`, and checks the token again after the wait; cancel throws `OcxCancelledException.of(null)`. Never `Thread.sleep` as a test synchronisation; wait on latches. Floor 8 cases. Red: remove the interrupt re-set in a scratch run; the flag test fails; restore.
  - Run: `UNIT sh.ocx.sdk.retry.RetryPolicyTest`; run it three times to see no flake.
- [ ] **Step P2.4:** Lint and findings
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/retry/RetryPolicy.java`, `.agents/plans/t4_generator_findings/p2.md`
  - Covers: C-207, C-208, C-209, C-210
  - Details: `task gradle:format`, `LINT1`, the whole test class once, write `.agents/plans/t4_generator_findings/p2.md`. A missing `OcxCancelledException.of` or `OcxFailedException.of` is a finding naming C-134 of ADR 0001.
  - Run: `LINT1`.

#### P3 Trust and cache

Findings file: `.agents/plans/t4_generator_findings/p3.md`. Marked `hard`: the Windows code cannot run on Linux, so its pure functions carry the proof and the attribute reads are small. Read design 8 in full first.

- [ ] **Step P3.1:** `CallerIdentity` and `WindowsTrust` as pure functions
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/CallerIdentity.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/WindowsTrust.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/WindowsTrustTest.java`, `.agents/plans/t4_generator_findings/p3.md`
  - Covers: C-214, C-219, S-253, S-254
  - Details: tests first (design 8.3 and 14.3). `WindowsTrustTest` runs on every OS over `AclEntry` lists built with `AclEntry.newBuilder()` and a test `UserPrincipal` (a small class with `getName` and `equals` on the SID text): `foreignWriteEntryIsRefused` (an `Authenticated Users` Modify entry, and each of `WRITE_DATA`, `APPEND_DATA`, `ADD_SUBDIRECTORY`, `DELETE`, `DELETE_CHILD`, `WRITE_ACL`, `WRITE_OWNER` for a foreign principal, refused; `SYSTEM`, Administrators and the caller accepted; read-only foreign entries and DENY entries accepted), `administratorsOwnerAcceptedOnlyForAnAdmin`, the root rule (only `DELETE_CHILD`, `WRITE_ACL` and `WRITE_OWNER` refused), `reparseProblem` on bit `0x400`, unresolved well-known principals leave only the caller trusted. Implement `WindowsTrust.ownerProblem(UserPrincipal, CallerIdentity)`, `aclProblem(List<AclEntry>, Set<UserPrincipal>, boolean root)` and `reparseProblem(int)`, each returning a problem text or null. `CallerIdentity` is a value with the factories `unix(long uid)`, `windows(caller, system, administrators, isAdmin)` and `unknown()`; `current()` builds it from `jdk.security.auth` (`UnixSystem`, `NTSystem`), catches `LinkageError` and a failing native call into `unknown()`, never reads `user.name`. Floor 14 cases. Red: drop `WRITE_OWNER` from the refused set; the permission test fails; restore.
  - Run: `UNIT sh.ocx.sdk.provision.WindowsTrustTest`.
- [ ] **Step P3.2:** `Cache` layout, `SourceRecord`, sweep and move aside
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Cache.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/SourceRecord.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/CacheTest.java`, `ocx-sdk/src/test/resources/cache/**`, `.agents/plans/t4_generator_findings/p3.md`
  - Covers: C-219, C-221, S-248
  - Details: tests first from design 8.1, 8.2, 8.4. `CacheTest`: the layout and names (`<root>/ocx-sdk/v1/<version>/<target>/`); `source.json` round trip with keys in the order `archive_sha256`, `binary_sha256`, `url` (display form) written with the generated `Json` writer and read with `Json.parseUtf8` and `JsonObject.get`; an unknown property ignored and an absent `url` accepted; a non-64-hex digest means unusable; `adoptsARustWrittenEntry` over a fixture entry in `ocx-sdk/src/test/resources/cache/` whose `source.json` bytes are copied from what the Rust SDK's `src/bootstrap/cache.rs` writes (read it; record the commit in a `PROVENANCE` beside it); `entryRefusesAVersionThatIsNotPlain` (`../x`, `C:\x`, an empty string, a leading dot); the sweep removes `.tmp-*` and `.trash-*` children older than an hour, never follows a link, and ignores every error; `moveAside` renames to `<version dir>/.trash-<token>` and deletes best effort. Implement `Cache.plainVersion`, `entry`, `SourceRecord`, `sweep`, `moveAside`. `sourceJsonHoldsDisplayUrl`: a planted query token and userinfo never reach `source.json`. Floor 12 cases. Red: let `plainVersion` accept `..`; the test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.CacheTest`.
- [ ] **Step P3.3:** `Trusted`, `openForRead`, `openForWrite` on Unix
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Trusted.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Cache.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/CacheTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/CacheChildMain.java`, `.agents/plans/t4_generator_findings/p3.md`
  - Covers: C-214, C-219, S-219, S-229, S-252
  - Details: tests first from design 8.3 (Unix column) and design 14.3. Every Unix-only method of `CacheTest` carries `@DisabledOnOs(OS.WINDOWS)` (the group-writable and sticky roots, the uid owner, `rwx------`, link refusal, the file-key swap, the staging and version-directory modes and both `-Duser.name` child runs); the Windows counterparts that prove the same rules are `WindowsTrustTest` (pure, every OS) and `CacheWindowsTest`. The layout, `source.json`, sweep and name cases stay unmarked and run everywhere. `untrustedCacheIsSkippedByDiscover` (a group-writable `ocx-sdk`: `openForRead` returns null, no exception), `groupWritableDirectoryIsRefused` (`openForWrite` throws `CACHE`), a sticky world-writable root accepted, a root owned by another non-root uid refused, a link as `ocx-sdk` refused, a swapped `ocx-sdk` caught by `recheck()` through the file key, created directories are `rwx------` and owned by the caller's uid, an unknown identity (seam) is `CACHE` for write and null for read with nothing created first, `newStagingIsOwnerOnlyAndRandom` (`.tmp-` plus 16 hex, mode `rwx------`, two calls differ, the owner is the caller's uid), `stagingOwnedByAnUnacceptedIdentityIsCache` (a `CallerIdentity.unix(uid + 1)` makes the cross-check fail with `CACHE` and no directory is left), `versionDirectoryIsCreatedOwnerOnly` (`createVersionDir` creates `<v1>/<version>/` once, `rwx------`, idempotent when it exists and trusted, refuses a plain-version violation), `trustedVersions()` lists `X.Y.Z[-pre][+build]` directories newest core first then full name descending and skips ones without the binary. `identityIgnoresUserNameProperty` (Unix): `CacheChildMain` is a small main that creates the cache with `openForWrite`, places a fixture entry and reads it back with `openForRead`; the test starts child JVMs with `-Duser.name=?` and `-Duser.name=root` through `ProcessBuilder` (allowed in tests) and each child trusts and lists its own entry. Implement `Trusted` with `NOFOLLOW_LINKS` reads of `unix:mode` and `unix:uid` and `fileKey()`, the Unix creation with `PosixFilePermissions`, and `Cache.newStaging()` and `Cache.createVersionDir` with the owner cross-check; P8 only consumes them. The Windows branches call `WindowsTrust` and are written here but run only on Windows. Floor 18 cases. Red: accept a group-writable directory in a scratch run; the refusal test fails; restore.
  - Run: `UNIT sh.ocx.sdk.provision.CacheTest`.
- [ ] **Step P3.4:** Windows attribute reads and `CacheWindowsTest`
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Trusted.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Cache.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/CacheWindowsTest.java`, `.agents/plans/t4_generator_findings/p3.md`
  - Covers: C-214, C-219, S-230
  - Details: write `CacheWindowsTest` with `@EnabledOnOs(OS.WINDOWS)` from design 14.3: a junction as `ocx-sdk` refused; `createdDirectoryHasNoForeignWriter` (create with `Files.createDirectory`, `setAcl` with one ALLOW entry for the caller carrying every `AclEntryPermission` with `FILE_INHERIT` and `DIRECTORY_INHERIT`, read back, then no ALLOW write entry outside caller, `SYSTEM` and Administrators and an owner that is accepted, on an elevated token too); `stagingAndVersionDirectoriesHaveNoForeignWriter` (the same ACL assertion over what `newStaging()` and `createVersionDir` create, and the owner cross-check refuses an unaccepted owner with `CACHE`); `wellKnownSidsResolve` (`lookupPrincipalByName("S-1-5-18")` and `"S-1-5-32-544"`, with the English qualified names as the named fallback); an existing `ocx-sdk` given an inherited `Authenticated Users` Modify entry is skipped by discover and `CACHE` for download; `LOCALAPPDATA` default root. Implement the Windows attribute reads (`Files.getOwner`, `AclFileAttributeView.getAcl()`, `dos:attributes`) behind `Trusted`, feeding the pure functions of P3.1, and the `setAcl` creation used by `createDirectory`, `newStaging()` and `createVersionDir`. On Linux the class is reported as skipped with the message; the step records that and runs `UNIT sh.ocx.sdk.provision.CacheTest` and `WindowsTrustTest` again. The host run is P10.6. Red: on Linux, none possible for this class; the red proof is P3.1's pure-function test.
  - Run: `UNIT sh.ocx.sdk.provision.CacheWindowsTest` (expect a skip line, not a pass).
- [ ] **Step P3.5:** Lint and findings
  - Files: `.agents/plans/t4_generator_findings/p3.md`
  - Covers: C-214, C-219, C-221
  - Details: `task gradle:format`, `LINT1`, the three test classes once, `.agents/plans/t4_generator_findings/p3.md`. A SpotBugs `PATH_TRAVERSAL_IN` on a caller-supplied cache root is an exemption request, not a code change, and `LINT1` passes with it recorded; a real finding is fixed.
  - Run: `LINT1`.

#### P4 Archives

Findings file: `.agents/plans/t4_generator_findings/p4.md`. Read design 7 in full first. Pure Java; the tests run on every OS.

- [ ] **Step P4.1:** `CappedInput` and the core of `TarGzMember`
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/CappedInput.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/TarGzMember.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/TarGzMemberTest.java`, `.agents/plans/t4_generator_findings/p4.md`
  - Covers: C-218, S-225
  - Details: tests first from design 7.1 and 7.2. The `rwxr-xr-x` assertion is its own method `extractedMemberIsExecutableOnUnix` with `@DisabledOnOs(OS.WINDOWS)`; its Windows counterpart `extractedMemberIsARegularFileOnWindows` asserts a regular file with `@EnabledOnOs(OS.WINDOWS)`. Every other case runs on every OS. `onlyTheMemberIsWritten` (links, directories and `../ocx` beside `ocx`: only the member's bytes are written to the one fixed path, no other file or directory appears under the output directory), flat `ocx` and nested `ocx-<target>/ocx` names, a leading `./` stripped, a symlink, hard link or directory named `ocx` skipped, a duplicate member `ARCHIVE`, a missing member `ARCHIVE`, `../ocx` and `/ocx` never matched, a truncated stream `ARCHIVE`, a header with a bad checksum `ARCHIVE`, a GNU-format header whose prefix area holds other bytes reads the name field alone. Implement the loop of design 7.2 with `GZIPInputStream` over `BufferedInputStream`, 512-byte header reads with `readFully` semantics, the unsigned checksum rule with the checksum field read as spaces, octal sizes, 64 KiB copy buffer, the output created with `CREATE_NEW` then set `rwxr-xr-x` on Unix; every failure deletes the partial output and throws `OcxProvisionException` of the fixed kind. Floor 12 cases. Red: let the reader match `../ocx`; the test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.TarGzMemberTest`.
- [ ] **Step P4.2:** pax, GNU long names, sizes and caps in tar
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/TarGzMember.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/CappedInput.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/TarGzMemberTest.java`, `.agents/plans/t4_generator_findings/p4.md`
  - Covers: C-218, S-226, S-258
  - Details: a refused pax size (header size 0 with pax `size=N`, and a `GNU.sparse.size` key, each `ARCHIVE` with no output), a pax `path` and a GNU `L` long name that rename an entry onto or away from `ocx`, a pax record with a non-decimal, zero, overflowing or overrunning length `ARCHIVE`, a base-256 size field `ARCHIVE`, other pax keys (times, linkpath, uid, uname, charset) skipped unparsed, a pax body over 1 MiB and a GNU long name over 64 KiB `TOO_LARGE`, `capsEndTheRead` for tar (a member over 512 MiB, a decompressed stream over 576 MiB, 10,001 entries: each `TOO_LARGE` with no output; build the large inputs with the zero-byte stream of `Archives` so each costs under 1 MiB of disk and finishes in seconds). Implement the rest of design 7.2: `x`, `g`, `L`, `K` handling and the caps through `CappedInput`. Floor 14 cases. Red: lift the pax-size refusal; `paxSizeIsRefused` fails; restore.
  - Run: `UNIT sh.ocx.sdk.provision.TarGzMemberTest`.
- [ ] **Step P4.3:** `ZipMember`
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/ZipMember.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ZipMemberTest.java`, `.agents/plans/t4_generator_findings/p4.md`
  - Covers: C-218, S-226, S-227
  - Details: tests first from design 7.3. a refused repeated central name (a zip repeating `ocx.exe` in its central directory: `ARCHIVE`; this pins the unverified fact that `ZipFile.entries()` lists a repeated name twice), the cap tests for zip (`zip.size()` above 10,000 is `TOO_LARGE` before any entry is read; a member over 512 MiB through the zero-byte stream is `TOO_LARGE`), flat and nested names, `../ocx` and `/ocx` never matched, a directory entry named `ocx.exe` skipped, a `ZipException` from the JDK is `ARCHIVE`, the member copied from `getInputStream` through the cap whatever size the entry declares. Implement with `ZipFile`, `entries()` and the accepted-name counter. Run on JDK 25 and 17 (`UNIT2 sh.ocx.sdk.provision.ZipMemberTest`) and record in the commit body that the repeated-name behaviour holds on both; 21 is covered by the deep tier. Floor 10 cases. Red: count only distinct names in a scratch run; the repeated-name test fails; revert.
  - Run: `UNIT2 sh.ocx.sdk.provision.ZipMemberTest`.
- [ ] **Step P4.4:** Lint and findings
  - Files: `.agents/plans/t4_generator_findings/p4.md`
  - Covers: C-218
  - Details: `task gradle:format`, `LINT1`, both test classes once, `.agents/plans/t4_generator_findings/p4.md`. SpotBugs flags on extraction (`PATH_TRAVERSAL_OUT`) are fixed by never joining an entry name to a path; the destination is the fixed argument.
  - Run: `LINT1`.

#### P5 Transport, proxy and manifest

Findings file: `.agents/plans/t4_generator_findings/p5.md`. Read design 9 and design 6 steps 6 to 8 first. The end-to-end scenarios named in `ProvisionNetTest` are P8's; this pipeline pins the same behaviours at unit level with its own tests.

- [ ] **Step P5.1:** `ProxyChoice`
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/ProxyChoice.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProxyChoiceTest.java`, `.agents/plans/t4_generator_findings/p5.md`
  - Covers: C-222, S-257
  - Details: tests first from design 9.6. Precedence: a non-empty `https.proxyHost` system property uses `ProxySelector.getDefault()` with `https.proxyUser` and `https.proxyPassword` credentials; else the first non-empty of `https_proxy`, `HTTPS_PROXY`, `all_proxy`, `ALL_PROXY` (lower case wins) whose scheme must be `http`, with `no_proxy` over `NO_PROXY` bypass (`*`, the host itself, a label-boundary suffix; a port in an entry ignored) and userinfo as credentials; else the default selector. `httpsProxySchemeIsRefused` (`https://user:pass@proxy:443` is `PROXY` with no cause and neither the password nor the host in the message), a `socks5://` value is `PROXY` without the value in the message, a value that does not parse is `PROXY` naming only the variable. The authenticator answers only `RequestorType.PROXY`. Read system properties through a parameter map, never `System.setProperty`. Floor 14 cases. Red: let `https://` through; `httpsProxySchemeIsRefused` fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.ProxyChoiceTest`.
- [ ] **Step P5.2:** `Pem` and `Transport`
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Pem.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Transport.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/PemTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/TransportTest.java`, `.agents/plans/t4_generator_findings/p5.md`
  - Covers: C-216
  - Details: tests first from design 9.1, 9.2. `PemTest`: a value containing `-----BEGIN` is inline PEM, otherwise a file path read with a 4 MiB cap; comments before a block ignored; other block types ignored; zero certificates, an unreadable file or a bad block is `CA_BUNDLE`. `TransportTest` over `TlsServer`: a dist URL or mirror URL that is not https or holds userinfo fails before any request (the server counts zero), `NOT_HTTPS` and `URL_CREDENTIALS`; a bundle as a path and as PEM succeeds against the test CA; no bundle fails with `SSLHandshakeException` as the cause of a final `NETWORK` after one request; requests use HTTP/1.1; the client is built with `Redirect.NEVER`; after use the client is closed through `if (client instanceof AutoCloseable c) c.close()` and a failure there is ignored. Implement `Pem` with `CertificateFactory.getInstance("X.509")` into an in-memory `KeyStore` and a `TrustManagerFactory` of algorithm `PKIX`; implement `Transport.create` (30 s connect timeout, 30 s header deadline, the proxy selector and authenticator from `ProxyChoice`, implemented in step P5.1). Floor 12 cases. Red: trust the default roots in a scratch run; the "default store refuses the test CA" test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.PemTest` and `TransportTest`.
- [ ] **Step P5.3:** `Fetch`: streaming subscriber, caps, deadlines, redirects, retry
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Fetch.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/FetchTest.java`, `.agents/plans/t4_generator_findings/p5.md`
  - Covers: C-216, C-217, C-222
  - Details: tests first from design 9.1, 9.3, 9.4 over `TlsServer` and `ConnectProxy`, with `Fetch.Waits` and `Fetch.Deadlines` injected so no test waits for real seconds. `FetchTest`: a body written to a file with the sha256 computed while writing; a body over the cap is `TOO_LARGE` and the partial file is gone; a stalled body ended by the (shortened) stall deadline; five redirects succeed, a sixth `Location` is a final `NETWORK` with no request sent for it, an https-to-http hop is `NOT_HTTPS`, a hop with userinfo `URL_CREDENTIALS`; 503 then 200 is retried with waits of 1 s then 2 s as recorded by the injected `Waits`; 408 and 429 are retried; 404 and a certificate refusal are final; a response of 407 through the proxy fixture is `PROXY_AUTH` with a message that names the tunnelling property and `org.gradle.jvmargs`; a status 400 or more other than a redirect is `HTTP` with the status; the thread's interrupt cancels the transfer, re-sets the flag and surfaces as `NETWORK` with the `InterruptedException` as cause. Implement the `BodySubscriber` that requests one buffer at a time, the 1 s slicing wait with the 30 s stall and 15 minute total deadlines, hand redirects, and the three-attempt transport retry with the final cases of design 9.4 decided by type, never by message. Whether JDK 17 reports a refused `CONNECT` as a 407 response or an `IOException` is pinned here; record which in the commit body. Floor 16 cases. Red: retry a checksum-like final case in a scratch run; the final-case test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.FetchTest`.
- [ ] **Step P5.4:** `Manifest` and `Row`
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Manifest.java`, `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Row.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ManifestTest.java`, `.agents/plans/t4_generator_findings/p5.md`
  - Covers: C-217, S-259
  - Details: tests first from design 6 steps 7 and 8 and design 8.2. `unknownPropertiesAreIgnored` (an unknown key at the top level, in a pointer and in a row changes nothing; no `latest_next` leaves it unset, not an error), schema 1 else `MANIFEST`, a null `latest_next` pointer is `NO_RELEASE`, an exact version absent or a pointer to a version with no row is `NO_RELEASE`, the gnullvm-then-msvc fallback row, an http row URL `NOT_HTTPS`, credentials in a row URL `URL_CREDENTIALS` and not echoed, a 63-hex digest `MANIFEST`, a `../x`, `.` or slash-bearing `tag` or `filename` `MANIFEST`, a `.tar.xz` filename `UNSUPPORTED_ARCHIVE`, a duplicate key refused by the strict generated reader, a mirror archive URL `<mirror>/<tag>/<filename>`, a `<64 hex>.json` URL whose body hashes to another name `CHECKSUM_MISMATCH`. Parse with the generated `Json.parse` and `JsonObject.get`; no decoding class is generated for `dist.json`. Floor 18 cases. Red: drop the strict duplicate-key refusal in a scratch run (use a duplicate `sha256`); the test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.ManifestTest`.
- [ ] **Step P5.5:** Lint and findings
  - Files: `.agents/plans/t4_generator_findings/p5.md`
  - Covers: C-216, C-217, C-222
  - Details: `task gradle:format`, `LINT1`, all five test classes once, `.agents/plans/t4_generator_findings/p5.md`. A SpotBugs SSRF or trust-manager pattern that is by design (a caller-named URL, a custom trust store) is an exemption request with the design section as its reason, and `LINT1` passes with it recorded.
  - Run: `LINT1`.

#### P6 Family gate scripts

Findings file: `.agents/plans/t4_generator_findings/p6.md`. Pure Python with `unittest`, `{{.PYTHON}}`-safe, Windows-safe paths.

- [ ] **Step P6.1:** `scripts/knob_parity.py`
  - Files: `scripts/knob_parity.py`, `scripts/tests/test_knob_parity.py`, `scripts/tests/fixtures/knobs/**`
  - Covers: C-253, C-220, S-232
  - Details: tests first from C-253 over fixture trees (a tiny installer script and a knob file). Behaviour: parse the vendored `ocx-sdk/src/test/resources/knobs/www-setup-knobs.toml` with `tomllib`; verify every vendored file against `PROVENANCE`; read `WWW_SETUP_DIR` (default `../www-setup`, resolved from the repository root); extract names from the installer's `install.sh` and `install.ps1` with a regex for `OCX_[A-Z0-9_]+` and `GITHUB_PATH`, restricted to `OCX_INSTALL_*`, `OCX_NO_MODIFY_PATH`, `OCX_HOME`, `OCX_MANAGED_CONFIG`, `OCX_EXTRA_CA_CERTS` and `GITHUB_PATH` (it ignores the test-only `OCX_TESTING_INSTALL_BINARY` and `OCX_BIN_SUBPATH`, named in a constant with a reason); fail on an installer name with no row and on a `www-setup` row absent from the installer; print `knob parity SKIPPED: <dir> not found` and exit 0 when the directory is absent, exit 1 with `--require`. Every failure prints the knob name. Run once against the real `../www-setup` and record the result in the commit body. Red: remove one `www-setup` row from a fixture copy; the test and the script name the knob.
  - Run: `python3 -m unittest scripts.tests.test_knob_parity`.
- [ ] **Step P6.2:** `scripts/err_check.py`
  - Files: `scripts/err_check.py`, `scripts/tests/test_err_check.py`, `scripts/tests/fixtures/err/**`, `.agents/plans/t4_generator_findings/p6.md`
  - Covers: C-254
  - Details: tests first from C-254 over fixture trees. Walk `ocx-sdk/src/main/java` (override with `--root`), skip the path segment `generated`, strip `//` and `/* */` comments and string and text-block literals, then match `getMessage` and `getLocalizedMessage` followed by an opening parenthesis; print `<path>:<line>` per hit and exit 1; exit 0 when clean; exit 2 when the root is missing. Run it once on the real tree and record the result. Write `.agents/plans/t4_generator_findings/p6.md` last. Red: a fixture hand file calling `e.getMessage()` exits 1 naming the file and line; the same text in a comment or a string passes.
  - Run: `python3 -m unittest scripts.tests.test_err_check`.

#### P7 Acceptance and discovery

Findings file: `.agents/plans/t4_generator_findings/p7.md`. Depends on P3's `Cache`. Read design 5 in full first. Binary-bound tests carry the tag `provision` and use `Binaries` and the `Bindings` extension; the unit-tier tests need no binary.

- [ ] **Step P7.1:** `Smoke`: the pure judge and the acceptance wrapper
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Smoke.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/SmokeTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/DiscoveryRulesTest.java`, `.agents/plans/t4_generator_findings/p7.md`
  - Covers: C-212, S-260
  - Details: tests first from design 5.2. `SmokeTest` (unit tier, no binary): `judge(version, ContractVersions, Requirement)` returns no mismatch for a `ContractVersions` equal to the generated `Contract` (built through the public `fromJson` of the generated struct from a document made out of the `Contract` tables), and one entry per mismatch for a wrong errors version, a command version, a report version, a missing command or report entry (a missing entry is a mismatch; an extra entry is fine); a version that does not parse, an exact version unequal on the core (pre-release and build ignored), a `latest` or `latest-next` request (rejects every candidate), a core below the minimum. `DiscoveryRulesTest.reportSetExcludesErrorDocument` (S-260): the report set is `Contract.reports()`, holds no `ErrorDocument`, and its size equals the number of `Roots` entries minus one (62 today); the `.cmd` and `.bat` name rule (any case) rejects before anything runs. Implement `judge` and `accept`: reject `.bat` and `.cmd`, `Ocx.of(path)`, `handshake()`, an `OcxException` rejects and becomes the `Rejection` cause with a reason built from the typed refusal getters of C-131 (`getSubject`, `getExpected`, `getFound`, `getMinimum`), never from `getMessage()`; compare the `int` of `Contract` and the `Long` of `ContractVersions` through `long`; off Windows an `OcxSpawnException` whose cause is an `IOException` is retried up to 5 attempts, 50 ms apart, through an injectable wait. Floor 14 cases. Red: count `ErrorDocument` in the report set in a scratch run; `reportSetExcludesErrorDocument` fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.SmokeTest` and `DiscoveryRulesTest`.
- [ ] **Step P7.2:** Busy retry against a real binary
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Smoke.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/SpawnBusyTest.java`, `.agents/plans/t4_generator_findings/p7.md`
  - Covers: C-212, S-262
  - Details: `acceptanceRetriesABusyBinary` (Linux only, `@EnabledOnOs(LINUX)`, tag `provision`): another thread holds a write channel on a copy of the accept binary for 60 ms, and `Smoke.accept` adopts it; also `garbage()` is rejected with an `OcxSpawnException` cause after 5 attempts and 4 waits (`garbageIsRefusedAfterFiveAttemptsAndFourWaits`, counted through a recording waiter; no elapsed time is measured). Fix `Smoke.accept` if the real run shows the retry does not cover the case. Floor 2 cases. Red: set the attempts to 1 in a scratch run; the busy test fails; revert.
  - Run: `PROV sh.ocx.sdk.provision.SpawnBusyTest`.
- [ ] **Step P7.3:** `Discovery`: order, rules and walks
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Discovery.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/DiscoveryRulesTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/DiscoveryWalkTest.java`, `.agents/plans/t4_generator_findings/p7.md`
  - Covers: C-211, C-213, S-256
  - Details: tests first from design 5.1. `DiscoveryRulesTest.relativePinIsRejected` (a relative `OCX_BINARY_PIN` is `PIN_REJECTED` with "must be an absolute path" and no process starts: use a counting `Smoke` subclass). `DiscoveryWalkTest` (unit tier, a test `Smoke` subclass that accepts or rejects by file name over fixture trees from `Binaries.garbage()` and `standIn()`): explicit binary before pin before PATH before cache; an explicit binary or pin that is rejected ends discovery with `PIN_REJECTED` and PATH is never tried; the PATH walk takes the first absolute entry holding a regular file named `ocx` (on Windows `Path` too, case ignored, `ocx.exe` only, no `PATHEXT`), skips relative and empty entries, needs `Files.isExecutable` off Windows, records a rejected PATH candidate and goes on; the cache is walked newest version first only when `Cache.openForRead` returns a cache; `NOT_FOUND` lists one `Rejection` per candidate tried in order; discovery creates, renames and deletes nothing (compare the tree before and after by names, sizes and times), opens no socket, hashes nothing, and keeps no static state. The OS is a parameter through `ProvisionOptions.withPlatform`. Implement `Discovery.discover(Resolved, Smoke)`. Floor 16 cases. Red: try PATH after a rejected pin in a scratch run; the decisive test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.DiscoveryWalkTest` and `DiscoveryRulesTest`.
- [ ] **Step P7.4:** Discovery against the real bindings
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/provision/DiscoveryTest.java`, `.agents/plans/t4_generator_findings/p7.md`
  - Covers: C-211, C-212, C-213, S-215, S-216, S-217, S-218, S-261
  - Details: tag `provision`, from design 14.4. `explicitAndPinAreDecisive` (a refused explicit binary with a good PATH is `PIN_REJECTED`; the explicit binary wins over the pin and PATH; a pin to the refused binary is `PIN_REJECTED` with an `OcxContractMismatchException` or `OcxUnsupportedException` cause), `adoptsOnlyAContractMatch` (the refused binary on PATH and a good cache entry: the cache entry is found), `batchFileIsRefusedBeforeSpawn` (a pin ending in `.cmd`), `leavesTheCacheUntouchedAndOffline` (the tree is byte-identical before and after; the snapshot's proxy points at a closed port and the dist URL at a counting `TlsServer` that sees zero requests), `pathWalkAgreesWithGeneratedDiscover` (with the accept binary first on the test JVM's `PATH`, the hand walk over `System.getenv()` and `Ocx.discover()` name the same file), `garbage()` on PATH rejected with `OcxSpawnException`, an exact version unlike the binary's rejected, `latest` rejected, a minimum above rejected, newest cache version first. Floor 10 cases. Red: point the PATH walk at a different entry order in a scratch run; the agreement test fails; revert.
  - Run: `PROV sh.ocx.sdk.provision.DiscoveryTest`.
- [ ] **Step P7.5:** Lint and findings
  - Files: `.agents/plans/t4_generator_findings/p7.md`
  - Covers: C-211, C-212, C-213
  - Details: `task gradle:format`, `LINT1`, the unit-tier classes once, `.agents/plans/t4_generator_findings/p7.md`. A missing `Contract.reports()` is a finding naming C-135.
  - Run: `LINT1`.

#### P8 Installer

Findings file: `.agents/plans/t4_generator_findings/p8.md`. Marked `hard`: atomic placement, concurrency and secret redaction. Depends on P3, P4, P5. It uses a test `Smoke` subclass, so it does not wait for P7. Read design 6 and design 8.4 in full first. The tests sit in the unit tier (no binary): `TlsServer` serves archives built by `Archives` around `Binaries.standIn()`.

- [ ] **Step P8.1:** Steps 1 to 9: snapshot, wanted version, target, cache root, transport, manifest, row, reuse
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Installer.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionNetTest.java`, `.agents/plans/t4_generator_findings/p8.md`
  - Covers: C-215, C-216, C-217, C-221, S-221, S-224, S-255
  - Details: tests first. `httpUrlRefusedBeforeAnyRequest` (an http dist URL: `NOT_HTTPS`, the server counts zero requests), `snapshotManifestVerifiesItsName` (a `<64 hex>.json` URL whose body hashes to another name is `CHECKSUM_MISMATCH`), `versionThatIsNotPlainNamesNoDirectory` (a `latest` pointer and a row with version `../x` is `CACHE` before the archive request and nothing is created outside `v1`), an unsupported platform is `UNSUPPORTED_PLATFORM`, no cache root resolvable is `CACHE` naming `withCacheDir`, an unknown identity is `CACHE`, a manifest over 1 MiB is `TOO_LARGE`, the wanted-version rules of design 6 step 2 (setter, variable, channel, tested version), the reuse rule of step 9 (an existing entry is reused only when `source.json` has `archive_sha256` equal to the row digest, the binary hashes to `binary_sha256` and the test `Smoke` accepts; else it is moved aside). Implement `Installer.download` steps 1 to 9 with the constructor of `SEAMS`. Floor 12 cases. Red: skip the plain-version check in a scratch run; the `../x` test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.ProvisionNetTest`.
- [ ] **Step P8.2:** Steps 10 to 14: stage, fetch, extract, seal, smoke
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Installer.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionNetTest.java`, `.agents/plans/t4_generator_findings/p8.md`
  - Covers: C-216, C-217, C-219, S-222, S-223
  - Details: tests first. `caBundleReplacesTrustRoots` (the test CA as a path and as inline PEM succeed, absent fails TLS as a final `NETWORK`), `archiveDigestMismatchIsFinal` (`CHECKSUM_MISMATCH`, one request, no entry, never fetched again), a 503 then 200 retried with injected waits of 1 s and 2 s, a 404 final, a stalled body ended by the shortened deadline, a body over 256 MiB `TOO_LARGE` with the partial file gone, a tar.gz archive on Unix and a zip with a nested `ocx-<target>/ocx` member both installing, an extraction failure leaving no staging directory, the staging directory comes from `Cache.newStaging()` (P3.3 and P3.4 own its naming, mode and owner check; this test asserts only the `.tmp-<16 hex>` name and that the directory is gone after every failure path), `source.json` written after `force(true)`, a test `Smoke` that rejects makes `INCOMPATIBLE` with the cause and leaves no entry. Implement steps 10 to 14. Floor 12 cases. Red: change the expected digest in the fixture manifest; the mismatch test passes for the wrong reason only if the server is hit twice, so assert one request; revert.
  - Run: `UNIT sh.ocx.sdk.provision.ProvisionNetTest`.
- [ ] **Step P8.3:** Steps 15 to 17: place, adopt a winner, force, accept, hand-off
  - Files: `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Installer.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/InstallerPlaceTest.java`, `.agents/plans/t4_generator_findings/p8.md`
  - Covers: C-219, C-224, S-229
  - Details: tests first through the `Installer.Moves` and `Installer.Waits` seams, every OS (design 14.3 `InstallerPlaceTest`); placement creates `<v1>/<version>/` through `Cache.createVersionDir` (P3's seam, consumed here): an `AccessDeniedException` twice then success places the entry; ten in a row is `CACHE` with the last as cause and a message naming an antivirus exclusion for the cache root; the recorded waits are 50 ms doubling to a 1 s cap; a lost race (the target exists) re-checks trust and adopts the winner when it passes step 9's checks, else moves it aside once and retries, a second loss is `CACHE`; force with an existing entry moves it aside first; the Windows in-place replace order (delete `source.json`, rename the old binary to `.trash-<token>-ocx.exe`, move the new binary in, write `source.json` last) is asserted as the recorded sequence of operations; the accept loop of step 16 runs at most 3 rounds and never forces again, then `CACHE` ("kept changing"); the staging directory is removed on every failure path; `Found` carries the CA bundle unless the snapshot names `OCX_EXTRA_CA_CERTS`. Implement steps 15 to 17. Floor 10 cases. Red: place without the move seam's retry in a scratch run; the ten-denials test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.InstallerPlaceTest`.
- [ ] **Step P8.4:** Proxy, redirects and secrets end to end
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionNetTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionNetChildMain.java`, `.agents/plans/t4_generator_findings/p8.md`
  - Covers: C-216, C-222, C-224, S-234, S-235, S-247
  - Details: `proxyFromSnapshotHonoursNoProxy` (`HTTPS_PROXY` set and one `NO_PROXY` entry: two downloads, one tunnel recorded by `ConnectProxy`, one direct), `proxyDemandingBasicIsProxyAuth` (a proxy answering 407 Basic: `PROXY_AUTH` whose message names `jdk.http.auth.tunneling.disabledSchemes` and `org.gradle.jvmargs`), `tunnelingPropertyIsReadOnce` (`ProvisionNetChildMain` is a child JVM that loads the client, then sets the property, and still sees the 407; record in the commit body what JDK 17 reports for a refused `CONNECT`), `redirectHopsAreChecked` end to end (five hops succeed; a sixth is a final `NETWORK` with no sixth request; an https-to-http hop `NOT_HTTPS`; a hop with userinfo `URL_CREDENTIALS`), and `noSecretInAnyFailurePath` (a planted proxy password, URL userinfo, query token and fragment in the dist URL, the mirror URL, a `Location` header and the proxy variable: none appears in any `getMessage()`, `toString()`, `source.json`, cause or suppressed exception of any failure the downloads raise, walking the chain recursively, before and after serialization). Floor 8 cases. Red: put the dist URL's query into one message in a scratch run; the secret test fails; revert.
  - Run: `UNIT sh.ocx.sdk.provision.ProvisionNetTest`.
- [ ] **Step P8.5:** Lint and findings
  - Files: `.agents/plans/t4_generator_findings/p8.md`
  - Covers: C-215, C-219, C-221
  - Details: `task gradle:format`, `LINT1`, the two test classes once, `.agents/plans/t4_generator_findings/p8.md`; also run `UNIT sh.ocx.sdk.provision.ProvisionParityTest` and see `anHonouredDistUrlReachesTheDownload` pass now.
  - Run: `LINT1`.

#### P9 End-to-end tiers

Findings file: `.agents/plans/t4_generator_findings/p9.md`. Adds tests only and edits no main file. A defect found here returns `blocked: pipeline Pn` naming the owner of the file. Tags: `provision`, `integration` and `consumer`. The accept binding and the refused binding come from `task test:binary`. Registry-free (open question 1).

- [ ] **Step P9.1:** `ProvisionTest`: ensure, reuse, force, nested archive, hand-off
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionTest.java`, `.agents/plans/t4_generator_findings/p9.md`
  - Covers: C-215, C-223, C-224, S-220, S-236, S-237
  - Details: tag `provision`; end to end against `TlsServer` serving an archive built around the accept binary (tar.gz on Unix, zip on Windows) with the real `Smoke`. `ensureDownloadsOnlyWhenNothingIsFound` (an empty PATH: one download; then `discover` adopts the cache entry; a second `ensure` makes no archive request), a second `download` reuses the entry without fetching the archive, force replaces it, `refusedArchiveIsIncompatible` (an archive around the refused binary: `INCOMPATIBLE` with a generated cause, no entry), a nested `ocx-<target>/ocx` archive installs, a `PIN_REJECTED` makes no request, `downloadHandsTheBundleToTheChild` (`toOcx()` carries `OCX_EXTRA_CA_CERTS`; kept when the snapshot names it), and `identityIgnoresUserNameEndToEnd` (Unix, `@DisabledOnOs(OS.WINDOWS)`: child JVMs under `-Duser.name=?` and `-Duser.name=root` each download, then discover, and each trusts and adopts its own entry). Floor 8 cases. Red: assert two archive requests for the reuse case; revert.
  - Run: `PROV sh.ocx.sdk.provision.ProvisionTest`.
- [ ] **Step P9.2:** Parallel installers and the Windows test
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionChildMain.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionWindowsTest.java`, `.agents/plans/t4_generator_findings/p9.md`
  - Covers: C-219, S-228
  - Details: `parallelInstallersConverge` (8 threads and 3 child JVMs call `download` at once against one `TlsServer` and one cache root; one entry results and every `Found` names it; `ProvisionChildMain` prints the path it got). `ProvisionWindowsTest` (`@EnabledOnOs(WINDOWS)`, tag `provision`): force while the old `ocx.exe` is running replaces it in place, and the zip member is `ocx.exe`; on Linux it reports a skip. Floor 2 cases for each class. Run the parallel test three times to see no flake. Red: give each thread its own cache root in a scratch run; the one-entry assertion fails; revert.
  - Run: `PROV sh.ocx.sdk.provision.ProvisionTest`.
- [ ] **Step P9.3:** Integration tier
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/provision/ProvisionIntegrationTest.java`, `ocx-sdk/src/test/java/sh/ocx/sdk/retry/RetryIntegrationTest.java`, `.agents/plans/t4_generator_findings/p9.md`
  - Covers: C-211, C-212, S-243, S-244
  - Details: tag `integration`, expectations from `OCX_SDK_TEST_EXPECT`. `discoverAcceptsTheTestedBinding` (accept): with the binding as `OCX_BINARY_PIN`, `discover` returns `Source.PIN` and a version whose core equals `OCX_SDK_TEST_CORE`, a client whose `about()` decodes, and every name of `Contract.reports()` is a key of the binding's `getContract().getReports()`. `discoverRefusesTheOlderBinding` (refuse): the pin is `PIN_REJECTED` with a generated refusal cause; with the binary only on PATH, `NOT_FOUND` lists it with its reason; no command process beyond `version` ran. `RetryIntegrationTest.aFailingCommandIsNotRetried` (accept): a command that fails locally with a non-retryable document runs once, seen by a counting `StderrHandler` that sees one process (use `Session` with `OCX_OFFLINE` and a command that fails without a registry; if no 0.7.0 command fails with a non-retryable document offline, return `blocked: binding` with the commands tried). The accepted tests are skipped under `refuse` and conversely, and each side counts its cases. Red: set the expectation to the other mode by hand; the run fails; revert.
  - Run: `INT sh.ocx.sdk.provision.ProvisionIntegrationTest` and `INT sh.ocx.sdk.retry.RetryIntegrationTest`, once with `accept` and once with `refuse` and the refused binary.
- [ ] **Step P9.4:** Java, Kotlin and Groovy consumers
  - Files: `ocx-sdk-consumers/src/test/java/sh/ocx/consumers/hand/ConsumerJavaTest.java`, `ocx-sdk-consumers/src/test/kotlin/sh/ocx/consumers/hand/ConsumerKotlinTest.kt`, `ocx-sdk-consumers/src/test/groovy/sh/ocx/consumers/hand/ConsumerGroovyTest.groovy`, `.agents/plans/t4_generator_findings/p9.md`
  - Covers: C-202, S-245
  - Details: tag `consumer`, the three bodies of design 12 as `ConsumerJavaTest`, `ConsumerKotlinTest` and `ConsumerGroovyTest.endToEndRuns` (Groovy under `@CompileStatic`) in package `sh.ocx.consumers.hand`. Each reads the binary through `ConsumerBinary.binary()`. Each compiles the whole example (provision with a try and catch on `OcxProvisionException`, a session with a variable and a secret, a retried call with an `OcxFailedException` branch) and runs the registry-free subset: `Provision.ensure` with `withBinary` of the accept binary, then `found.toOcx().about()` decodes. The `NOT_FOUND` branch is compiled and not run. Kotlin uses `val`, property syntax and `RetryPolicy.defaults().call { ... }`, and compiles with warnings as errors; Groovy uses `def` and a closure. Floor 3 cases. Red: add a call to `RetryPolicy.run { }` in the Kotlin file; it must not compile; remove it. Second red: run `consumerTest` with `OCX_SDK_TEST_BINARY` unset; it fails with the message naming `task test:integration`. Run the three languages once with `:ocx-sdk-consumers:compileCallers` first.
  - Run: `OCX_SDK_TEST_BINARY="$(ocx exec -- task test:binary BINDING=ocx)" python3 scripts/gradle_run.py --legs 25 :ocx-sdk-consumers:consumerTest`.
- [ ] **Step P9.5:** Findings
  - Files: `.agents/plans/t4_generator_findings/p9.md`
  - Covers: C-211, C-212, C-215, C-219
  - Details: run the whole P9 set once with the three tag commands, write `.agents/plans/t4_generator_findings/p9.md`.
  - Run: the three commands above.

#### P10 Integration

Starts only after every other pipeline has merged. Its first action is `grep -c '^## Finding' .agents/plans/t4_generator_findings/*.md`; any non-zero count means the step returns `blocked: findings open`. The environment of the run holds whatever T3's handoff requires (`SDKGEN_SOURCE` and `SDKGEN_CORPUS` if the published generator pin is not yet in place).

- [ ] **Step P10.1:** Binding runner, task wiring and the surface tests
  - Files: `taskfile.yml`, `taskfiles/lint.taskfile.yml`, `taskfiles/test.taskfile.yml`, `scripts/run_bindings.py`, `scripts/binding_plan.py`, `scripts/tests/test_run_bindings.py`, `scripts/tests/test_binding_plan.py`, `scripts/tests/test_task_surface.py`
  - Covers: C-253, C-254, C-257, C-258
  - Details: tests first. Extend T3's `run_bindings.py` as C-257 says: one Gradle invocation per binding for `:ocx-sdk:realBinaryTest :ocx-sdk:integrationTest`; for the accepted binding a second invocation for `:ocx-sdk:provisionTest :ocx-sdk-consumers:consumerTest` with `OCX_SDK_TEST_REFUSED_BINARY` from the refused binding of `binding_plan.py`; `junit_collect.py` after every run, also after a failure. Add `lint:knobs` and `lint:err` to `taskfiles/lint.taskfile.yml` (bodies `{{.PYTHON}} scripts/knob_parity.py` and `{{.PYTHON}} scripts/err_check.py`) and put them after the T3 content of `ci:lint`; add `test:integration` to `ci:deep` after `gradle:test-deep`. Extend `test_run_bindings.py` (`run_bindings_sets_the_refused_binary_for_the_accepted_binding`, the evidence `ev-t4-env`) and `test_task_surface.py` (`task_list_all_names_every_t4_task`, the evidence `ev-t4-tasks`). Task bodies use `{{.PYTHON}}` and `gradle_run.py` only. Run `python3 -m unittest scripts.tests.test_run_bindings scripts.tests.test_binding_plan scripts.tests.test_task_surface`, then `ocx exec -- task lint:knobs lint:err`. Red: rename `lint:err`; the surface test fails; revert.
  - Run: as above.
- [ ] **Step P10.2:** Version record and gate-proof cases
  - Files: `scripts/version_records.py`, `scripts/gate_proof.py`, `scripts/tests/test_version_records.py`, `scripts/tests/test_gate_proof.py`
  - Covers: C-259, C-260
  - Details: tests first. `version_records.py` additionally reads the literal returned by `Provision.testedOcx()` in `ocx-sdk/src/main/java/sh/ocx/sdk/provision/Provision.java` and compares it with `ocx-sdk.tested-ocx`; one line per disagreeing record. `gate_proof.py` gains the seven cases of C-259, each with its marker text (use the failing test's name or the task's message); the cases that run Gradle use `--legs 25`. Run `python3 -m unittest scripts.tests.test_version_records scripts.tests.test_gate_proof`, `ocx exec -- task scripts:records`, then `python3 scripts/gate_proof.py` once on Linux and keep its time. Red: remove one marker from the table; the harness exits 1 for that case; revert.
  - Run: as above.
- [ ] **Step P10.3:** SpotBugs exemptions and the coverage gap
  - Files: `config/spotbugs/exclude.xml`, `ocx-sdk/src/test/java/sh/ocx/sdk/**/*CoverageTest.java`
  - Covers: C-251
  - Details: first action: `gradle_run.py --legs 25 :ocx-sdk:spotbugsMain testBasic jacocoTestCoverageVerification`. For every `## Exemption request` in the findings files, add one `Match` to `config/spotbugs/exclude.xml` with a reason comment that cites the design section; accept none that a code change can fix, and send those back as `blocked: pipeline Pn`. The 90 percent line and branch floor (T1 C-019) measures the non-generated hand classes on the unit tier alone. On a shortfall add `*CoverageTest.java` files, and only there, that exercise real behaviour of the uncovered classes through the seams (the move seam, the identity factories, `withPlatform`, the injected waits); no reflection-only line chasing, no exclusion edit. Where the gap needs more than the step can write, return `blocked: coverage` with the uncovered classes. The Windows attribute reads (`Trusted`, `Cache`) that only a Windows run executes are expected to be the largest gap: keep them thin and test every decision of them through `WindowsTrust`. Run `python3 scripts/gradle_run.py --legs 25 :ocx-sdk:lint`. Red: add an entry with no reason comment; the review check in `test_deviation_rule` or the step's own grep (`git grep -L 'reason' config/spotbugs/exclude.xml`) flags it; revert.
  - Run: as above.
- [ ] **Step P10.4:** Documents and the deviation rule
  - Files: `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `grimoire.lock`, `.claude/rules/java-library.md`, `.opencode/rules/java-library.md` (and any other client copy that grim install writes), `scripts/tests/test_agents_md.py`
  - Covers: C-258
  - Details: `AGENTS.md` lists each new root task as a bullet (`lint:knobs`, `lint:err`) and names each new Gradle task (`provisionTest`, `integrationTest`, `consumerTest`, `spotbugsMain`, `japicmpSelfTest`) in prose inside the `test:integration`, `ci:lint` and `gradle:run` bullets, never as a bullet-leading backticked span, because `scripts/tests/test_agents_md.py` reads such a span as a root task; it updates the lines of `ci:lint`, `ci:test` and `ci:deep`, and names the three hand packages in the Layout. `README.md` gets one short "Use" section that names `Provision`, `Session` and `RetryPolicy` and the packages `sh.ocx.sdk.provision`, `sh.ocx.sdk.session` and `sh.ocx.sdk.retry`, with no code fence and no sentence over 25 words; its two declaration comments stay. `CHANGELOG.md` gets an Unreleased entry. `agentic/rules/java-library.md` gets the rows of C-258, each citing a rule ID that exists in the installed lore (read it, never cite from memory); its CW.1 SpotBugs row stays. After the rule edit run `ocx exec -- grim lock` and `ocx exec -- grim install` and commit the copies. Run `python3 -m unittest scripts.tests.test_agents_md scripts.tests.test_deviation_rule`, `ocx exec -- task lock:check` and `ocx exec -- task ci:docs`. Red: add a backticked non-existent task to `AGENTS.md`; the test fails; revert.
  - Run: as above.
- [ ] **Step P10.5:** Family-check proof, each gate red once
  - Files: `.agents/plans/t4_generator_findings/p10.md`
  - Covers: C-203, C-220, C-225, C-226, C-251, C-252, C-253, C-254, C-255, C-256, S-232, S-233, S-240, S-241, S-250
  - Details: on a scratch copy in the scratchpad (never commit), plant each violation once and watch the named gate fail, recording each red output in the commit body of the step: a `getMessage()` in a hand class (`task lint:err`), a `ProcessBuilder` and an `org.apache` import (`HandSourceScanTest`), an ignored knob name in a provision source (`ProvisionParityTest`), a removed `exports` line (`ModuleExportsTest`), an MD5 call (`spotbugsMain`), `failOnModification = false` (`japicmpSelfTest`), a deleted `www-setup` row in the vendored knob file (`task lint:knobs` when `../www-setup` exists), a runtime dependency (`verifyNoRuntimeDependencies`). Then run on the real tree the family checks one by one and record their exit codes: SDK-SURF-01 (`SessionTest.sessionNamesArePublicEnvVars`, `ProvisionParityTest.provisionReadsOnlyItsVariables`), SDK-PROV-01 (`ProvisionNetTest`, `ProvisionParityTest`, `task test:integration`, `task lint:knobs`), SDK-RETRY-01 (`RetryPolicyTest.mutatingNeedsOptIn`, `neverRetriesPassthrough`, `defaultsMatchTheSharedSchedule`), SDK-ERR-01 (`task lint:err`, `HandSourceScanTest`, T3's `ErrorFamilyTest`), SDK-IDIOM-01 (`task gradle:run -- :ocx-sdk:verifyNoRuntimeDependencies`, `task publish:check-metadata`, `HandSourceScanTest.handImportsStayInTheAllowlist`), SDK-WRAP-01 (`HandSourceScanTest.handSourcesUseOnlyAllowedCalls`, the advisory `task lint:wrap` from T3 which exits 0 and reports hits, and `DiscoveryTest.pathWalkAgreesWithGeneratedDiscover` for the PATH-walk copy; `MessageDigest` hashing in `Installer` stays a reviewer heuristic named in the deviation rule), SDK-API-01 (`:ocx-sdk:apiCompat`, `:ocx-sdk:japicmpSelfTest`, `HandApiShapeTest`). Write `.agents/plans/t4_generator_findings/p10.md` (`No findings.` when clear).
  - Run: the commands named.
- [ ] **Step P10.6:** The integration proof and the Windows run
  - Files: `.agents/plans/t4_generator_findings/p10.md`
  - Covers: C-201, C-202, C-224, C-250, C-257, C-258, C-261, S-230, S-238, S-239, S-241, S-242, S-248, S-249, S-251
  - Details: run `ocx exec -- task verify` and expect exit 0 and an empty `git status --porcelain`; run `ocx exec -- task test:integration` and see one run per binding with the 0.6.8 binding refused; run `ocx exec -- task ci:deep` once and keep its time. Windows leg (C-261): `OCX_WINTEST_DIR='C:\Users\ecom\ocx-sdk-java-wintest' scripts/wintest.sh` stages the tree and runs the scripts tests; then from WSL run `/mnt/c/Windows/System32/cmd.exe /c "cd /d C:\Users\ecom\ocx-sdk-java-wintest && python scripts\gradle_run.py --legs 25 :ocx-sdk:test --tests sh.ocx.sdk.provision.* --tests sh.ocx.sdk.session.* --tests sh.ocx.sdk.retry.* --tests sh.ocx.sdk.handshape.*"`. The test selection includes `CacheWindowsTest` (S-230, `wellKnownSidsResolve`, the inherited `Authenticated Users` case), the archive readers, `TargetsTest` with the real `os.name`, and `ProvisionNetTest`. If the host has an `ocx` that resolves a Windows accept binary, also run `:ocx-sdk:provisionTest --tests sh.ocx.sdk.provision.ProvisionWindowsTest` with `OCX_SDK_TEST_BINARY` set to that `ocx.exe`. Record each class and its result in the commit body. If `wintest.sh` skips because no `ocx` is on the Windows host, record "Windows leg not run: no ocx on the host" and leave the deep CI tier on Windows as the gate. Run `git clone` into an empty scratchpad directory, then `ocx exec -- task setup` and `ocx exec -- task verify`; `git status --porcelain` stays empty.
  - Marked-test list for the Windows run. `@DisabledOnOs(WINDOWS)`: the Unix methods of `CacheTest` (modes, uid, link, file key, both `-Duser.name` child runs), the executable-bit test of `TarGzMemberTest`, `ProvisionTest.identityIgnoresUserNameEndToEnd`, `SpawnBusyTest`. `@EnabledOnOs(WINDOWS)`: `CacheWindowsTest`, `ProvisionWindowsTest`, the regular-file test of `TarGzMemberTest`. `@EnabledOnOs(LINUX)`: the `tar -tzf` check of `FixturesArchiveTest`. A skipped marked method on the wrong OS is expected; any other failure on Windows is a real one.
  - Windows split, stated for the record. Covered as pure functions on Linux in every run: the Windows owner rule and the ACL rule (`WindowsTrustTest`), the reparse bit, unresolved well-known principals, the `.cmd` and `.bat` refusal, the Windows rows of `Targets` and the msvc cache target (`TargetsTest`), the case-insensitive `Path` and environment lookup (`DiscoveryWalkTest`, `OptionsTest`), the `AccessDeniedException` retry and the in-place replace order (`InstallerPlaceTest` through the move seam), the zip reader (`ZipMemberTest`). Run only on the Windows host or the Windows deep CI tier: the attribute reads and `setAcl` creation (`CacheWindowsTest`, S-230), `wellKnownSidsResolve`, the junction check, the real `LOCALAPPDATA` root, and the real rename of a running `ocx.exe` (`ProvisionWindowsTest`).
  - Run: as above.

### Integration and review

- [ ] All pipelines merged; hub files (`taskfile.yml`, `taskfiles/`, locks, verification metadata, `AGENTS.md`) changed only by the wave and by P10, minimally
- [ ] Findings files: `grep -c '^## Finding' .agents/plans/t4_generator_findings/*.md` prints `0` for every file; an open generator finding is the orchestrator's: it fixes the generator in `ocx-sh/ocx` through T3's fix loop, regenerates, and the failing pipeline step reruns
- [ ] Integration gate (concurrent with the review): `ocx exec -- task verify` and `ocx exec -- task test:integration` green; `ocx exec -- task ci:deep` green on this machine
- [ ] `/hex-review` over the landed range
- [ ] The orchestrator pushes to `main` and watches `verify-basic`; a job that failed on infrastructure is rerun once, any second red is reproduced locally; a dispatched `verify-deep` is watched, its macOS and Windows legs included, because they run S-230
- [ ] Documentation updates
  - Update: `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md` (P10.4). Hand the family clause table of design 15 to T8, which owns the Java section of the `ocx-sdk-reference` skill in `ocx-sh/grimoire-lore`.

## Dependencies

### Code Dependencies

Versions are looked up in the step that uses them, with T1's rule (the newest release in `maven-metadata.xml` with no `-M`, `-RC`, `-alpha`, `-beta`, `-SNAPSHOT` or `-ea` qualifier, never the `<release>` tag). The plan names the tool and its role.

| Package | Version | Purpose |
|---------|---------|---------|
| SpotBugs Gradle plugin `com.github.spotbugs` and SpotBugs | looked up in CW.1 | The SpotBugs gate on the hand packages (build tooling, not a runtime dependency) |
| `com.h3xstream.findsecbugs:findsecbugs-plugin` | looked up in CW.1 | Security detectors for SpotBugs (JAVA-LINT-10, JAVA-SEC-08) |
| `org.jspecify:jspecify` | the T1 pin | On the test runtime classpath only, for the nullness snapshot test |
| `com.sun.net.httpserver`, `keytool`, `tar` | the JDK and the host | Test-only: the https fixture, the test PKI, the Linux archive cross-check; no dependency declared |

### Service Dependencies

| Service | Status | Notes |
|---------|--------|-------|
| `ocx` accept and refuse bindings | Available | `ocx` 0.7.0 canary and 0.6.8 of `ocx.toml`, resolved by `task test:binary` |
| `/home/mherwig/dev/ocx-sh/ocx-sdk-rust` | Available | Vendored knob file and the Rust cache entry bytes |
| `/home/mherwig/dev/ocx-sh/www-setup` | Available locally | Read by `scripts/knob_parity.py`; absent in CI, where the script prints one skip line for the comparison and still checks `PROVENANCE` |
| A Windows host with `ocx` | Not assured | Step P10.6 records "not run" without it |

## Rollback Plan

1. Each pipeline lands as commits on the feature branch; revert the merge commit of a failed pipeline. The contract wave reverts as a block, back to T3's tip.
2. The hand layer rolls back by deleting the three hand packages, their `exports` and `requires`, and the SpotBugs, tag-split and japicmp wiring; the generated layer stands alone (ADR 0002 Validation).
3. After any revert run `ocx exec -- task baseline:check`, `task lock:check` and `git status --porcelain`.

## Risks

| Risk | Mitigation |
|------|------------|
| SpotBugs or find-sec-bugs does not run on the Temurin 25 toolchain, or its findings on network and path code are mostly by design. | CW.1 returns `blocked: spotbugs` with evidence and the orchestrator keeps T1's deferral row; by-design findings become reasoned exclusions in P10.3, never suppressions. |
| The coverage floor (90 percent line and branch, unit tier, no exclusions) is not reached because Windows branches and binary-bound code run only elsewhere. | Every OS decision is a pure function behind a seam; `Smoke.judge` is pure; the installer runs in the unit tier against `TlsServer` with a test `Smoke`; P10.3 adds `*CoverageTest` files for any remaining gap and returns `blocked: coverage` otherwise. |
| The generated names the design assumes differ in T3's tree (`EnvName` accessor, `Handshake`, `ContractVersions` getters). | CW.2 reads the tree and records the real names in `SEAMS`; a missing member is a finding, never a workaround. |
| No mechanism proves japicmp's own flags (`japicmpSelfTest`). | CW.8 tries three named mechanisms and returns `infeasible` with the evidence; the orchestrator re-plans; open question 3. |
| Parallel installer and child-JVM tests flake under load, five or six pipelines run Gradle on one machine. | The width is at most three; tests use latches, bounded polls and `@Timeout`; a flake is rerun once, a second red is investigated. |
| The three Windows facts of ADR nv-1 stay unverified when no Windows host is reachable, or the host has no `ocx` or JDK (`wintest.sh` skips). | Pure-function coverage on Linux; the orchestrator dispatches `verify-deep` and reports its Windows leg; the commit body of P10.6 says so; a green Windows leg is a first-release precondition for T7. |
| A shared cache lets one SDK's bug break the other's entries. | `CacheTest.adoptsARustWrittenEntry` pins Rust's exact bytes; `sdk-cache` layout stays a contract of ADR 0002. |
| A zero-byte stream of 513 MiB makes the archive cap tests slow. | The fixtures write through gzip so the file stays small; the reader's cap ends the read early; the tests carry `@Timeout`. |
| Registry-free integration leaves the `NOT_FOUND` branch of the consumer example unrun. | The branch is compiled in all three languages; `ProvisionIntegrationTest` and `RetryIntegrationTest` cover the failing-command path without a registry. |

## Open Questions

- [NEEDS CLARIFICATION: Do the integration and consumer tests need a test registry for the `NOT_FOUND` branch of the design's example?] Recommended: no, run registry-free — design 14.5 allows the registry-free subset, the repository has no registry fixture, and a pull without a registry tests the network and not the SDK; the branch compiles in all three languages.
- [NEEDS CLARIFICATION: Should `scripts/knob_parity.py` fail when `../www-setup` is absent?] Recommended: skip the installer comparison with one loud line and exit 0, while the `PROVENANCE` check still runs and can fail — CI has no sibling checkout and the vendored, hash-checked knob file with `ProvisionParityTest` is its evidence; `--require` makes the owner's local run strict.
- [NEEDS CLARIFICATION: What if no mechanism proves the pinned japicmp flags inside the Gradle build?] Recommended: fall back to a TestKit-driven test in `build-logic` that runs one fixture build per jar pair and expects the verdict, and keep the task name `japicmpSelfTest` as an alias of its run — C-226 asks for proof of the flags, not for a particular task type.

## Checklist

### Before Starting

- [ ] Spec/ADR approved: ADR 0002 is Accepted
- [ ] T3 has landed on `main`: the generated tree, `Contract.reports()`, `OcxCancelledException.of`, `OcxFailedException.of`, `FakeOcx`, `TestLaunchers`, `run_bindings.py`, `ocx-sdk-consumers` and `ocx.api-compat` exist
- [ ] Dependencies available: network access to Maven Central and the Gradle plugin portal for the SpotBugs lookups
- [ ] Feature branch resolved (existing non-trunk branch, or `hex/plan-t4-hand-layer` created from the trunk)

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

- Ids: the ADR's C-201 to C-226 and S-201 to S-262 are carried unchanged; this track's own ids are C-250 to C-261. No second id exists for the same contract: the japicmp wiring C-256 builds the task that proves ADR C-226, and the knob script C-253 is the second half of the parity that ADR C-220 and S-232 name.
- Test names are the ADR's. Where a scenario's named test needs a later pipeline (S-252 names `CacheTest.identityIgnoresUserNameProperty`, which creates and trusts the cache at the `Cache` level in P3; its end-to-end form `identityIgnoresUserNameEndToEnd` is P9.1), both forms exist.
- Lore references: `SDK-SURF-01`, `SDK-PROV-01`, `SDK-RETRY-01`, `SDK-ERR-01`, `SDK-IDIOM-01`, `SDK-API-01`, `SDK-WRAP-01`, `JAVA-LINT-03`, `JAVA-LINT-10`, `JAVA-PLAT-10`, `JAVA-SEC-08`, `JAVA-CORE-01`, `JAVA-CONC-12`, `JAVA-CONC-14`, `JAVA-TEST-06`, `JAVA-API-02`, `GRADLE-CORE-01`. Row texts are in `.agents/research/discover_jvm_lore_checklist.md`; steps look each ID up in the installed rules and do not cite from memory.
- The orchestrator, not a builder, builds the generator when a finding needs it, pushes and watches CI. Builders commit locally.
- Windows host decision (review finding on C-261): the owner's note lists cargo, uv, task, python and git on the host, not `ocx` or a JDK, and `scripts/wintest.sh` skips without them. P10.6 therefore records "not run" without failing T4, and S-230 plus the nv-1 Windows facts (`setAcl`, SID lookup, repeated `ZipFile` names) stay unproved until the `verify-deep` Windows leg runs. The orchestrator dispatches `verify-deep` against the pushed branch and reports the Windows leg (a verification dispatch, which the owner delegates); first-release readiness, owned by T7, requires that leg green. This is a decision, not a question.
- Plan-time facts verified: `JAVA-LINT-10` admits SpotBugs when `find-sec-bugs` is wired and the module parses or extracts untrusted input; T1's `java-library.md` carries the "SpotBugs is deferred" row this plan replaces; `scripts/wintest.sh` runs only the scripts tests on the Windows host; the Rust knob fixture has 39 rows and the installer names the 12 knobs of `every_installer_knob_is_listed`.
- Plan-time facts not verified: T3's tree is not on disk yet, so every generated name above comes from ADR 0001 and its design; whether SpotBugs runs on Temurin 25; whether the Windows host has `ocx`.

## Review record

Two review rounds ran on this track, the limit of the goal loop.

- Round 1 read the whole track with nine seats and confirmed 54 findings, 28 of them functional and one a security finding. All are fixed.
- Round 2 read only the fixes with three seats and confirmed 12 findings, with 2 more unclear. One was a security finding: a shown URL could still carry a password when the user name held a `/` or a backslash. 13 are fixed.
- Handed to track T5: the module `ocx-gradle-plugin` has no buildscript lockfile, although it resolves the same convention plugins as `ocx-sdk`.
- Integration gate on the final tree: `task verify` and `task ci:deep` exit 0, and `gates:prove` catches 26 of 26 planted violations.
- Open from track T3: the generator finding on `ProcessTree.refresh()`. Its fix is merged upstream and waits for a published generator package.
- Not run on this machine: every Windows and macOS branch. The `verify-deep` workflow covers them.
- No longer measured: the 50 ms bound of the cancel in C-210, and the one-second bound of the refusal of a file that is not `ocx`. Their tests now wait for the event and read no clock.
- Accepted limit: a URL with an `@` outside its authority is shown as unreadable in messages, also when it holds no secret.

