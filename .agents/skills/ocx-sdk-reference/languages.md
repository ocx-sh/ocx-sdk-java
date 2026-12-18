# Languages

What each SDK does for each clause today. Rust and Java are built and gated. Python is not yet gated, and this file says what is missing instead of naming commands that do not exist.

Contents: [Rust](#rust) · [Python](#python) · [Java](#java)

## Rust

Run the commands from the repository root.

| Clause | Mechanism in the crate | Runnable check |
|---|---|---|
| SDK-WRAP-01 | Hand code calls `Ocx` methods only. Bootstrap runs only `ocx --format json version`. | `task family:check`; the signal `grep -rn 'Command::new' src --exclude-dir=generated --exclude='tests.rs' --exclude='tests_*.rs'` is empty |
| SDK-GEN-01 | `src/generated/` is committed byte for byte. | `task sdkgen:check` |
| SDK-DEC-01 | An in-crate harness runs the corpus. | `cargo nextest run -E 'test(conformance::decode)'` |
| SDK-SPAWN-01 | An in-crate harness runs `spawn/cases.json`. | `cargo nextest run -E 'test(conformance::spawn)'` |
| SDK-VER-01 | The generated handshake; an older-binary binding expects refusal. | `task test:integration` |
| SDK-SURF-01 | `session` writes only generated manifest names. `bootstrap` reads only its own variables. | `session_names_are_public_env_vars`, `bootstrap_reads_only_its_variables` |
| SDK-PROV-01 | The `bootstrap` feature. | `cargo nextest run --features bootstrap -E 'binary(~bootstrap)'`; the `www-setup` knob parity test |
| SDK-ERR-01 | `Error::Ocx` carries exit code and detail. Hand code never reads `message`. | corpus error cases; `task family:check`; the signal `grep -rn '\.message' src --exclude-dir=generated --exclude='tests.rs' --exclude='tests_*.rs'` is empty |
| SDK-RETRY-01 | Classified on the error's command against the generated command classes. | `retry_mutating_needs_opt_in`; shared cases: none yet |
| SDK-IDIOM-01 | The default build has two direct dependencies. | `cargo tree -e normal --no-default-features --depth 1` lists `serde` and `serde_json` |
| SDK-API-01 | Required arguments go in `new`; optional ones are setters. | `task rust:semver` |

The Rust surface for these clauses:

- Session: `Session::new().var(env::NAME, value).secret(env::NAME, value)`, then `apply`. A secret is redacted in `Debug` of the session and of the applied `Ocx` (`Ocx::with_secret_env`), not in the stderr of `Error::Exited`.
- Surface: every generated item has one public path. `Ocx`, `Error`, `Outcome`, `Limits`, `CancelToken` and the argument structs sit at the crate root. Reports, environment names and contract tables sit in `types`, `env` and `contract`. Enums are `#[non_exhaustive]`, and `Unknowns` and `contract::Decoded` are sealed.
- Retry: `retry::run(&policy, || call)` with a `RetryPolicy`. `with_mutating(true)` opts in to retrying mutating commands.
- Provision: `bootstrap::discover` and `bootstrap::ensure`, behind the `bootstrap` feature.

Rust deviations from the house rust rules are in the repository's own `agentic/rules/rust-library.md`. They are not part of this contract.

## Python

The Python SDK is being reworked onto this contract. Not yet built:

- No generator backend exists, so SDK-GEN-01 does not apply. Hand-written wire code is allowed until one does.
- No conformance harness consumes the shared corpus, so SDK-DEC-01, SDK-SPAWN-01 and SDK-ERR-01 are unverified: reading heuristic.
- SDK-VER-01 has a version floor only, with no handshake and no test against a binary below the minimum.
- SDK-API-01 has no chosen API-diff tool.
- SDK-IDIOM-01 can be checked by reading the dependency list in `pyproject.toml`, which should be empty. No task runs this.

Two carve-outs stay in hand-written code until the generator covers them: the `[env]` merge and the registry slug. SDK-WRAP-01 allows them.

## Java

Run the commands from the repository root. `task gradle:run -- <args>` runs Gradle on the JDKs of `ocx.toml`. A test filter passes through it.

| Clause | Mechanism in the library | Runnable check |
|---|---|---|
| SDK-WRAP-01 | Hand code calls the generated `Ocx` and holds no OCX logic. Provision spawns only `ocx --format=json version`. | unverified: reading heuristic. A reviewer looks for a parsed reference, a computed path, slug or digest, or merged `ocx` state. Signals: `ocx exec -- task lint:wrap` (advisory, generated tree only) and the test `HandSourceScanTest` |
| SDK-GEN-01 | `ocx-sdk/src/generated/java` is committed byte for byte. | `ocx exec -- task sdkgen:check` |
| SDK-DEC-01 | `ConformanceTest` decodes the vendored corpus in `ocx-sdk/src/test/resources/conformance`. | `ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.ConformanceTest`; `ocx exec -- task sdkgen:corpus-check` |
| SDK-SPAWN-01 | `SpawnConformanceTest` runs the vendored spawn cases against the generated launcher. | `ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.SpawnConformanceTest` |
| SDK-VER-01 | The generated `Handshake` refuses a contract or binary version mismatch before spawn. | `ocx exec -- task test:integration` runs `RealBinaryTest.olderBindingIsRefused` against the `ocx-previous` binding |
| SDK-SURF-01 | `sh.ocx.sdk.session.Session` takes generated `EnvName` constants. `sh.ocx.sdk.provision.Provision` reads only its own knobs. | the tests `SessionTest.sessionNamesArePublicEnvVars` and `ProvisionParityTest.provisionReadsOnlyItsVariables` |
| SDK-PROV-01 | `Provision.discover` adopts and never downloads. `Provision.download` and `Provision.ensure` are the explicit calls. | the `sh.ocx.sdk.provision` tests and `ProvisionParityTest`; `ocx exec -- task lint:knobs` (the comparison with `www-setup` is skipped when that checkout is absent) |
| SDK-ERR-01 | `OcxFailedException` carries `ExitCode`, category and detail. Hand code never reads a message. | `ConformanceTest` error cases; `ocx exec -- task lint:err`; the test `ErrorFamilyTest.noMessageReadsOutsideGeneratedCode` |
| SDK-RETRY-01 | `sh.ocx.sdk.retry.RetryPolicy` retries only a wire-retryable error, classified on the error's own command. `withMutating(true)` opts in. | `RetryPolicyTest.mutatingNeedsOptIn`, `neverRetriesPassthrough` and `everyCommandFollowsItsSet`; shared cases: none yet |
| SDK-IDIOM-01 | The default build lists zero runtime dependencies. `org.jspecify:jspecify` is `compileOnlyApi`. | `ocx exec -- task gradle:run -- verifyNoRuntimeDependencies` |
| SDK-API-01 | Required arguments are constructor parameters. Optional ones are `with` methods. japicmp compares against the last release. | `ocx exec -- task gradle:run -- apiCompat japicmpSelfTest`; `ocx exec -- task sdkgen:additive-proof` |

The Gradle tasks of SDK-IDIOM-01 and SDK-API-01 also run inside `ocx exec -- task ci:lint`.

The Java surface for these clauses:

- Coordinates: `sh.ocx:ocx-sdk`, with Java 17 bytecode. Kotlin and Groovy callers use the same library, and the module `ocx-sdk-consumers` compiles a sample of each.
- Entry types: the generated `Ocx` client, with its argument classes, `Outcome` and the `Ocx*Exception` family, in `sh.ocx.sdk`. Contract types, including the open class `ExitCode`, sit in `sh.ocx.sdk.types`.
- Hand packages: `sh.ocx.sdk.session` (`Session`), `sh.ocx.sdk.retry` (`RetryPolicy`) and `sh.ocx.sdk.provision` (`Provision`, `ProvisionOptions`, `Found`).
- Gradle plugin: `ocx-gradle-plugin` holds the plugin `sh.ocx`.

Not gated yet in Java:

- Nothing is published, so `ocx-sdk.api-baseline` is unset. `apiCompat` prints a `SKIPPED` line and compares nothing. Only the self-test over fixture jars runs.
- The Windows and macOS legs run only in the nightly deep tier (`ocx exec -- task ci:deep`), not in the basic gate.
- SDK-RETRY-01 has no shared cases. SDK-WRAP-01 is a review, and its signals do not read the hand layer for `MessageDigest` use.

Java deviations from the house java rules are in the repository's own `agentic/rules/java-library.md`. They are not part of this contract.
