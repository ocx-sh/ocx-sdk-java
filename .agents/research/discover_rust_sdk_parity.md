# Research: Rust SDK anatomy and the Java parity checklist

## Metadata

- Date: 2026-12-18
- Kind: discover
- Domain: ocx SDK family, JVM SDK bootstrap
- Triggered by: `.agents/discussions/java-sdk-bootstrap.md` (the JVM SDK mandate). A planner needs a map of everything the Rust SDK repository has, so each piece gets a Java counterpart.
- Expires: 2027-03-18, or when the Rust repo cuts a release that changes the layout, or when `ocx-sh/conventions` ships a version after v0.3.8
- Sources, all read in this pass. Paths with `../` are sibling checkouts under `/home/mherwig/dev/ocx-sh/`:
  - Rust repo: `../ocx-sdk-rust/` (`AGENTS.md`, `Cargo.toml`, `ocx.toml`, `.copier-answers.yml`, `grimoire.toml`, `taskfile.yml`, `taskfiles/*.yml`, `scripts/*`, `src/**`, `tests/**`, `docs/**`, `site/**`, `.github/workflows/*`, `.config/nextest.toml`, `agentic/rules/rust-library.md`, `.agents/adrs/adr_ocx_sdk_rust_architecture.md`, `.agents/plans/plan_ocx_sdk_rust.md`, `.agents/goals/*`, `.agents/research/discover_docs_and_lore.md`, `.agents/drafts/ocx-website-integration-rust.mdx`)
  - `../conventions/` (`scripts/baseline_check.py`, `MANIFEST.toml`, `fleet.toml`, `template/`)
  - `../website/packages/theme/src/nav.json`, `../www-setup/.claude/rules/installers.md`
  - Java repo: `.agents/discussions/java-sdk-bootstrap.md`, `.agents/research/discover_java_sdk_recon.md` (read in part), `grimoire.toml`, `ocx.toml`, `.claude/rules/*`, `.claude/skills/*`
- Not read in detail: plan step bodies after CW.7 (only their titles and the plan's decision table), `site/a11y/*.mjs` internals, the first half of `discover_java_sdk_recon.md`, `tests/bootstrap.rs` bodies (names only).
- Line numbers: exact where a file was read with line numbers, otherwise approximate to a few lines. A citation without a line number is a whole-file citation.

## Direct Answer

The Rust SDK repository is a conventions-baseline repo (template version v0.3.8, profile `full`) plus a generated layer plus about 2,000 lines of hand-written idiom code plus a large bootstrap (download) subsystem plus a test tree that runs once per `ocx` binary binding. Almost everything outside `src/` and `Cargo.toml` is language-neutral or nearly so and can be copied with small edits: the root `taskfile.yml` shape, `taskfiles/{test,docs,sdkgen,release,family,tools,scripts}.taskfile.yml`, the binding scripts, the corpus and record checks, the docs site, the CI workflows, the lore. What must be built new for Java is the Java backend of `sdkgen`, the Gradle build (replacing Cargo), the JVM equivalents of the Rust-only gates (`semver` becomes japicmp, `compile-fail` becomes a Java surface test, `family_check.py` becomes a `ProcessBuilder` grep, `nextest_run.py` becomes a Gradle test task wrapper), the Gradle plugin `sh.ocx` (no Rust counterpart at all), and a home for the three version records that Rust keeps in `Cargo.toml`.

Seven facts force design and are not choices:

1. `tested-ocx` and `minimum-ocx` and the sdkgen record live in `Cargo.toml` metadata in Rust, and three scripts read them there (`../ocx-sdk-rust/scripts/binding_plan.py`, `sdkgen_check.py`, `version_records.py`, `corpus_check.py`). Java has no `Cargo.toml`, so these scripts need a new reader.
2. The integration suite runs once per binding in `ocx.toml` `[group.test.tools]` where the repo is `ocx.sh/ocx/cli`; the binding whose tag core version equals `tested-ocx` is "accept", every other is "refuse" (`../ocx-sdk-rust/scripts/binding_plan.py`). The Java `ocx.toml` is meant to bind `0.7.0` canary plus `0.6.8` (`.agents/discussions/java-sdk-bootstrap.md`), which maps onto this directly.
3. The refusal is judged by the contract map, not by a version compare. The handshake only returns `Unsupported` when the `version` document lacks a `contract` field, and otherwise `ContractMismatch` comes from comparing every `COMMANDS` and `REPORTS` and error-document version before the spawn (`../ocx-sdk-rust/src/generated/runtime.rs:448-526`). Java's generated runtime must do the same.
4. `OCX_BINARY_PIN` is written into the child environment last and replaces any case variant of the name; a null caller value removes a variable but never the pin (`../ocx-sdk-rust/tests/conformance/spawn/cases.json`). The spawn conformance corpus is language-neutral and the Java side must pass all 14 cases.
5. The conformance harness sits inside the crate in Rust because `Raw` and `spawn::child_environment` are crate-private (`../ocx-sdk-rust/src/conformance_tests.rs`). The Java equivalent must live in the same package as the package-private generated types.
6. The default-dependency gate allows only the language's serialization libraries. For Java the decided value is zero (`.agents/discussions/java-sdk-bootstrap.md`), so the JSON reader is emitted by the generator.
7. The release workflow must keep the publish job free of build code: it holds the registry credential, so the verify job rehearses the same commit and publish runs `--no-verify`-style (`../ocx-sdk-rust/taskfiles/release.taskfile.yml`, `../ocx-sdk-rust/.github/workflows/release.yml`). Maven Central signing makes this harder, and the `jvm-release` skill covers it.

## 1. The hand-written layer, module by module

All of it sits beside `src/generated/`, which the generator emits and nobody edits (SDK-GEN-01). The crate root `../ocx-sdk-rust/src/lib.rs` (28 lines) re-exports the generated root with a glob (`#[path="generated/lib.rs"] mod generated; pub use generated::*;`), declares `pub mod retry; pub mod session;`, and declares `#[cfg(feature="bootstrap")] pub mod bootstrap;`. It adds no root re-export of hand types, because an explicit root item would shadow a generated item without warning (`plan_ocx_sdk_rust.md`, decision table, "No root re-export"). `tests/api.rs` asserts the root names are disjoint from the hand module names.

### 1.1 Session (`../ocx-sdk-rust/src/session.rs`, 71 lines; clause SDK-SURF-01)

Public API:

- `Session::new()`.
- `Session::var(EnvName, value) -> Session`. It redacts the value when `env::is_secret(name)` is true.
- `Session::secret(EnvName, value) -> Session`. Always redacted.
- `Session::apply(&self, Ocx) -> Ocx`.

Behaviour:

- The session is an ordered list of (name, value, redact) triples. `apply` walks them in insertion order and calls the generated `Ocx::with_secret_env` for a redacted entry and `with_env` otherwise, so a later write wins.
- `Debug` prints `<redacted>` for a secret value. There is no `Display`.
- `EnvName` and the constants (`OCX_OFFLINE`, `OCX_FROZEN`, `OCX_HOME`, `OCX_IDENTITY_TOKEN`, `OCX_BINARY_PIN`, and the `EnvPattern` `OCX_AUTH_REGISTRY_TOKEN` with `fill(slug)`) are generated in `src/generated/env.rs` from the contract. The session never computes a slug; `EnvPattern::fill` inserts the caller's string verbatim (clause SDK-WRAP-01, ADR D3).
- Values pass through unparsed. The session is infallible (ADR D7).
- The per-child secret pattern is "clone the session, add one more `secret`" (`session/tests.rs`).

Tests (`../ocx-sdk-rust/src/session/tests.rs`, 15 tests): `session_names_are_public_env_vars` (every session name appears in `env::PUBLIC`, and `OCX_AUTH_REGISTRY_TOKEN` pattern is public), apply order and last-wins, secret redaction in the `Ocx` `Debug`, clone adds a per-child secret, `session_apply_sets_offline_and_frozen`.

Java counterpart: a `Session` class (immutable or builder, a design choice), an `EnvName` type and constants emitted by sdkgen from the same contract, `toString` that redacts, and the same name-level test over the generated public variable list.

### 1.2 Retry (`../ocx-sdk-rust/src/retry.rs`, 208 lines; clause SDK-RETRY-01)

`RetryPolicy` defaults: 3 attempts, 1 s initial delay, factor 2, 30 s cap, full jitter on, mutating off, no cancel token, real sleep. Setters: `with_attempts` (0 counts as 1), `with_initial_delay`, `with_max_delay`, `with_jitter`, `with_mutating`, `with_cancel(CancelToken)`, `with_sleep(fn(Duration))` (the sleep seam exists for tests).

Behaviour:

- `should_retry(&Error)` is true only for `Error::Ocx(doc)` (using `doc.command`) or `Error::Exited{command}`. It needs `is_retryable(error)` and `allows(command)`.
- `allows(command)` needs the command to be in the generated `contract::COMMANDS`, not in `PASSTHROUGH` (7 entries: exec, launcher exec, launcher shim, package exec, package test, patch test, shell), and either `policy.mutating` or not in `contract::MUTATING` (about 39 entries). This is the "classify on the error's own command, never retry a child run" rule.
- `is_retryable` is true for `Error::Ocx` whose document has `retryable: true`, and for `Exited` with status 75 (`TEMP_FAIL`). It never reads the message (SDK-ERR-01). `TimedOut` is not retryable.
- `delay(retry)` is `min(max, initial * 2^(n-1))` with saturating arithmetic; jitter is a value in `[0, bound]` drawn from the standard hasher's random bits (no `rand` dependency).
- `wait` sleeps in 10 ms slices and returns `Error::Cancelled` when the token fires.
- `run(policy, FnMut() -> Result<T, Error>)` returns the last attempt's error unchanged. `should_retry` and `delay` are public so an async caller can write its own loop (ADR D5).

Tests (`../ocx-sdk-rust/src/retry/tests.rs`, about 25): `retry_mutating_needs_opt_in`, `retry_never_retries_passthrough`, `retry_classification_never_reads_the_message`, `retry_timed_out_is_not_retryable`, `retry_policy_defaults_match_the_contract`, `retry_should_retry_is_the_decision_run_makes`, and others. They live in the crate because the struct-like `Error` variants are non-exhaustive and an outside crate cannot build them (plan decision table). Java does not have this constraint if the exception classes have public constructors, but the generated types may hide constructors for additive safety (D2 below), so the same placement question arises.

Java counterpart: `RetryPolicy` (constructor takes nothing required, so all setters), `Retry.run(policy, Callable)`, the same decision functions, `CancelToken`. The command tables `COMMANDS`, `PASSTHROUGH`, `MUTATING` come from the generated contract (`../ocx-sdk-rust/src/generated/contract.rs:32,114,125`).

### 1.3 Bootstrap and provision (`../ocx-sdk-rust/src/bootstrap/`, feature `bootstrap`; clause SDK-PROV-01)

Public surface (`bootstrap/mod.rs`): `TESTED_OCX = "0.7.0"`, `discover(&Options) -> Result<Found, Error>`, `ensure(&Options) -> Result<Found, Error>`, and the re-exports `Error`, `Found`, `Source`, `Channel`, `Options`.

`Options` (`options.rs`): `with_version`, `with_channel`, `with_dist_url`, `with_mirror_url`, `with_ca_bundle`, `with_min_version`, `with_cache_dir`, `with_force`, `with_environment` (replaces the process environment with a snapshot). Each value resolves as setter, then the `OCX_INSTALL_*` variable from the snapshot, then a default; an empty variable counts as unset. `DEFAULT_DIST_URL = https://setup.ocx.sh/dist.json`. The force variable is truthy for `1 true yes TRUE YES True Yes`. `Debug` lists variable names only, never values.

Discover (`discover.rs`, 247 lines): "adopt first".

- An `OCX_BINARY_PIN` is decisive: if it is rejected the result is `PinRejected` and nothing else is tried.
- Then absolute `PATH` entries only (relative or empty entries yield no candidate).
- Then the cache, newest core version first, each entry re-checked for trust before and after the handshake; an unusable entry is moved aside.
- `accept()` rejects a pin ending in `.bat` or `.cmd`, builds an `Ocx` and runs the handshake (retrying an ETXTBSY spawn failure 5 times at 25 ms times the attempt), then `check_version` and `check_contract`.
- `check_version`: exact `X.Y.Z` when a version was requested, the sentinel `latest` refused, a `min_version` floor, pre-release and build metadata ignored.
- `check_contract`: error-document version and every `COMMANDS` and `REPORTS` entry must equal the binary's; extra entries in the binary are ignored. Adoption means compatibility, not presence (ADR D6).
- The not-found result is `NotFound{rejected: Vec<(path, reason)>}` so the message lists each rejected candidate.

Ensure (`ensure.rs`, 189 lines): "download only on an explicit call".

- Sweeps leftovers, then runs `discover` unless `force` is set. It downloads only on `NotFound`. A `PinRejected` propagates and never downloads.
- The wanted version is Exact (setter or `OCX_INSTALL_VERSION`), `Latest(channel)` (`latest` or `latest-next`), or Tested (`TESTED_OCX`, the default). An exact version is validated before any request.
- Flow: build the HTTP client (https only, proxy, CA bundle), fetch the manifest row, install into the cache, then up to 3 rounds of adopting an entry that another installer changed meanwhile (never forcing again), then hand the CA bundle to the child as `OCX_EXTRA_CA_CERTS` unless the caller already set one.

What it refuses to do, each backed by a test (`tests/bootstrap_parity.rs`): never `set_var` or `remove_var`, never run `self setup` or `config setup`, never write `PATH` or a profile, never call `unpack` or `extract` helpers (single-member extraction by hand), read only the variables in its knob file.

Transport and trust (`http.rs`, 265 lines): https only (`NotHttps`), no userinfo in a URL (`UrlCredentials`), at most 5 redirects, a redirect from https to http is refused, proxy read only from the options snapshot (`https_proxy` over `HTTPS_PROXY` over `ALL_PROXY`, `NO_PROXY` suffix list and `*`, `HTTP_PROXY` not read, SOCKS refused), a CA bundle replaces the trust roots, timeouts of 30 s for the response, 30 s for a read and 15 min in total.

Manifest (`manifest.rs`, 620 lines): `dist.json` schema 1, size caps (manifest 1 MiB, archive 256 MiB), retry of transport errors and 408, 429 and 5xx three times with 1 s then 2 s waits, a `<64hex>.json` URL must hash to its file name (a content-addressed snapshot), row selected by version and target (msvc stands in for gnullvm), mirror path is `<mirror>/<tag>/<filename>`, a sha256 mismatch is final, unsafe tag or filename segments and non-sha256 digests are rejected.

Archive (`archive.rs`, 539 lines): exactly one member named `ocx` in a tar.gz or `ocx.exe` in a zip; caps of 512 MiB for the member, 64 MiB slack and 10,000 entries.

Cache (`cache.rs`, 802 lines): layout `<root>/ocx-sdk/v1/<version>/<target>/{ocx[.exe], source.json{archive_sha256, binary_sha256, url}}`. Root per OS: `LOCALAPPDATA`, `$HOME/Library/Caches`, `XDG_CACHE_HOME` or `~/.cache`. Directories are created 0700 and refused when they are a symlink, group- or world-writable (unless sticky) or owned by another user (Unix); Windows checks reparse points only. Install is staging in `.tmp-<random>`, fsync, smoke test, atomic rename; a busy-binary spawn retries 5 times at 50 ms; an access-denied rename retries 5 times at 100 ms; `.trash-<random>` move-aside; in-place replace on Windows for force; a sweep removes leftovers older than 1 h; entry identity is device plus inode and the source record's inode plus mtime.

Errors (`error.rs`, 218 lines): variants NotFound, PinRejected, Incompatible, NotHttps, UrlCredentials, Network, Proxy, CaBundle, Http, Manifest, NoRelease, ChecksumMismatch, TooLarge, UnsupportedPlatform, UnsupportedArchive, Archive, Cache, Io. Hand-written `Display` that names the next action, a `source()` chain, `display_url` strips userinfo, query and fragment.

`Found{path, version, source: Pin|Path|Cache|Download}` with `into_ocx()` (adds `OCX_EXTRA_CA_CERTS`, reuses the handshake discover ran).

Java counterpart: package `sh.ocx.sdk.bootstrap` with `Options`, `Discover`, `Ensure`, `Found`, `BootstrapException`. Java has `java.net.http.HttpClient` (https, proxy selector, redirects, `SSLContext` for the CA bundle) and `java.security.MessageDigest` and `java.util.zip`, so the zero-dependency goal is reachable, but tar.gz needs a hand-written tar reader (the JDK has no tar API). Windows `ocx.exe` zip handling, the `.bat`/`.cmd` refusal, the owner-only cache rules (`java.nio.file.attribute.PosixFilePermissions`, no uid probe API in the JDK short of `Files.getOwner`), and the staging plus atomic rename (`Files.move` with `ATOMIC_MOVE`) all need a Java form. The cache directory name `ocx-sdk/v1/` must not collide with the Rust SDK's cache or must be shared on purpose; this is a decision the architect owes (the layout is the same for any SDK, so a shared cache is plausible, a private `ocx-sdk-java/v1/` is safer).

The www-setup knob grammar the parity test checks against: `OCX_INSTALL_VERSION`, `_REPO`, `_CA_BUNDLE` (values), `_DIST_URL`, `_MIRROR_URL` (endpoints), `_NO_SETUP`, `_NO_SMOKETEST` (opt-outs), `_FORCE`, `_QUIET`, `_PRINT_PATH` (opt-ins), `_DOWNLOADER` (sh only), plus `OCX_NO_MODIFY_PATH` (`../www-setup/.claude/rules/installers.md:41-47`). The Rust knob file lists 40 entries including the proxy variables (below).

### 1.4 Timeout and cancellation (generated; ADR D4; clause SDK-SPAWN-01)

`Limits{max_stdout = 64 MiB, max_stderr = 4 MiB, cancel_grace = 5 s, timeout = None}` is generated (`../ocx-sdk-rust/src/generated/runtime.rs`). `CancelToken` is an `Arc<AtomicBool>`. The spawn loop polls every 5 ms (`spawn.rs`); expiry follows the cancel path (interrupt, wait `cancel_grace`, kill). The whole process tree dies: a process group with SIGINT then SIGKILL on Unix, a kill-on-close Job Object on Windows, both through self-declared FFI. The timeout is per attempt; a total deadline across retries and async support are deferred. A passthrough call (a child run) stays in the caller's process group unless a timeout or cancel token is set, so an interactive child still receives terminal signals.

JVM facts: `ProcessBuilder` and `Process.destroy()/destroyForcibly()` and `ProcessHandle.descendants()` exist in the JDK (floor 17), so a tree kill is possible without FFI on both OSes, but there is no process-group or Job Object API. Whether `descendants()` kills a grandchild that detached before the kill is a behaviour the integration tests (`tests/api.rs::child_tree`, `timeout_kills_the_process_tree`, `a_grandchild_holding_stdout_after_a_clean_exit_ends_the_call_within_the_bound`) will need to prove on the JVM.

### 1.5 Error model (ADR D7; clause SDK-ERR-01)

Generated `Error` variants (`runtime.rs`): BinaryNotFound, Spawn, `Ocx(ErrorDocument)`, `Exited{status, stderr, command}`, `ContractMismatch{subject, expected, found}`, `Unsupported{found, minimum}`, `InvalidArgument{arg, reason}`, Decode, `OutputTooLarge{stream, limit}`, Cancelled, `TimedOut{timeout, command}`. `Display` shows at most 2,000 bytes of stderr. `Outcome<R>` is `Success` or `Failed{report, exit_code}` for commands that return a report with a non-zero exit. Code branches on `exit_code` and the `detail` slug only (`exit.rs`: `ExitCode::category`, `ErrorDetail::exit_code`); unknown codes and slugs are kept. The `family_check.py` grep rejects reads of `.message` outside generated code.

`retry::run` returns the generated `Error` of the last attempt. `bootstrap::Error` is its own non-exhaustive enum and wraps the generated `Error` as its cause.

### 1.6 Surface pins (`../ocx-sdk-rust/src/surface.rs`, 507 lines)

`#[cfg(doctest)]` doctests that pin the public surface. Passing snippets use `#![deny(unreachable_patterns)]` plus a trailing `_` arm to prove an enum is `#[non_exhaustive]`. `compile_fail,E####` snippets prove privacy; `scripts/compile_fail_check.py` (208 lines) compiles each against the rlib and demands that the only error is the pinned code. Java counterpart: a surface test that uses reflection or `japicmp` plus a `module-info.java` that exports only the public packages, and compile-fail tests via `javax.tools.JavaCompiler` (the JDK's in-process compiler) asserting a pinned diagnostic code.

## 2. Architecture decisions D1 to D10 and what names other languages

Source: `../ocx-sdk-rust/.agents/adrs/adr_ocx_sdk_rust_architecture.md` (834 lines, `Status: Proposed`). Chosen composition o1: a generated module plus a thin hand layer with an additive-safe generator.

D1 (`:182`, crate layout). The generated layer is a private module whose own `lib.rs` decides the public surface, and the crate root glob re-exports it. `task sdkgen:check` regenerates into an empty temp directory and runs `diff -r`, so extra and stale files are caught as well as edited ones. The generator may come from a git commit, from the OCI package, or from a local checkout through `SDKGEN_SOURCE`. The record lives in `Cargo.toml` metadata and its digest is checked against `ocx.lock`. No lint suppression sits on generated files, because a suppression would hide what the generator should fix; the clippy ratchet baseline splits findings into `generated:<code>` and `<code>`.

D2 (`:207`, additive-safe generated API). Every generated argument struct has private fields, a `new` taking the required arguments in contract order, and a `with_<field>` setter per optional argument. The reason is that a new optional argument added to the contract must not break callers. Output structs, `EnvVar`, `Limits`, `Raw`, `Handshake`, struct-like `Error` variants and `Outcome::Failed` are `#[non_exhaustive]`. The spawn, wire, push and call internals are crate-private. Known cost: a required argument widened to optional changes a signature until the upstream `ic-sdkgen-kept-required` lands. This is the clause SDK-API-01 sentence "Required arguments are constructor parameters and optional ones are setters." Java forces this in a different way: a Java record cannot be extended with a component without breaking the canonical constructor, so output types likely become final classes with accessor methods, and argument types become classes with a constructor of required arguments and fluent setters.

D3 (`:287`, session). `var` and `secret` over generated `EnvName` constants. The environment is the carrier because `ocx` forwards `OCX_*` variables to a child `ocx`, and flags are not forwarded.

D4 (`:319`, timeout and cancellation). A generated `Limits::timeout` is checked in the 5 ms poll loop (option C). Per attempt, default `None`.

D5 (`:341`, retry). `retry::run(&policy, closure)` classifies on the error's own command, because a caller-supplied command string fails closed and silently. Defaults follow the Python SDK.

D6 (`:371`, bootstrap). Adoption means contract-map compatibility. `discover` adopts only, `ensure` adopts else downloads. Default download version is `TESTED_OCX`. Trust root is TLS to the dist origin; a digest-pinned dist URL is the hardened path; there is no signature check (family follow-up `fu-binary-signature`). `OCX_INSTALL_CA_BUNDLE` replaces the trust store. CA hand-off uses `OCX_EXTRA_CA_CERTS`. Atomic temp directory plus rename with no lock. Single-member extraction with size caps. Proxy only from the options snapshot. Absolute program paths only; `.bat` and `.cmd` refused. The HTTP stack choice (ureq with rustls and the platform verifier, scored against reqwest, minreq, curl) is Rust-specific; the JVM has `java.net.http` in the JDK.

D7 (`:403`, error model). Per-module error types, `retry::run` returns the generated `Error`, `Session` is infallible, hand-written `Display`, no `thiserror`.

D8 (`:417`, stability). `cargo-semver-checks` on every PR with a baseline of the last tag (else the first main commit, else a loud skip); an MSRV floor job and a lockless MSRV resolve; one-minor deprecation; an additive contract change is a patch release and a ledgered break is `0.(x+1).0`; each release records the sdkgen digest, `minimum-ocx` and `tested-ocx`. Java maps this to japicmp against the last release (the bootstrap discussion already decides this) and a Java-floor job (17) plus a CI matrix 17/21/25.

D9 (`:438`, test architecture). The task resolves each binding's binary and passes `OCX_SDK_TEST_BINARY` at run time. It is not compile-time `option_env!`, not `PATH` (both bindings install a binary named `ocx`), and not bootstrap-based (canary builds are not in `dist.json`). Seven tiers: (a) unit, (b) regenerate gate, (c) in-crate conformance, (d) integration per binding with a local `registry:2`, (e) bootstrap with a local TLS server, (f) doc examples, (g) deep tier on three OS.

D10 (`:464`, family rule mapping). A table in the ADR and the Rust section of `languages.md` map each clause to a test or task. The machine-readable map was rejected as too costly. The Java section of `.claude/skills/ocx-sdk-reference/languages.md` is currently a stub that says "not built; replace with a table like the Rust one", and the Java `gates.md` is empty (both in the Java repo `.claude/skills/ocx-sdk-reference/`).

Mentions of other languages in the Rust ADR: none for Java or the JVM. The Python SDK is the precedent for the retry defaults, the `MUTATING` seed, the version compare, and the CA hand-off gap (`../ocx-sdk-rust/.agents/research/research_python_sdk_inventory.md`). The plan lists "Java" as out of scope (`plan_ocx_sdk_rust.md:62`) and names Python and Java notes for `languages.md` (`plan_ocx_sdk_rust.md:695`).

Facts the ADR flags that the Java SDK inherits: the handshake never compares the version to `MINIMUM_OCX`; `Unsupported` fires only when the version document lacks `contract`; `ocx-mirror` retries `package push`, which is mutating; the upstream N2 table lacked a bootstrap row.

## 3. Tests

Tiers and where they live in Rust, with the Java counterpart.

| Tier | Rust location | Needs | Java counterpart |
|---|---|---|---|
| unit | `src/**/tests.rs`, `src/bootstrap/tests_local.rs` (116 tests), `tests_net.rs` (72) | nothing | JUnit tests in the same package as the code |
| conformance (decode and spawn) | `src/conformance_tests.rs`, corpus `tests/conformance/` | the vendored corpus | JUnit in the generated package |
| api (the crate as a dependent) | `tests/api.rs` (528 lines) | the rlib | a test module outside the package, on the module path |
| compile-fail | `src/surface.rs` doctests, `scripts/compile_fail_check.py` | rustc | `javax.tools` based test |
| bootstrap | `tests/bootstrap.rs` (753 lines, 37 tests), `bootstrap_net.rs` (16), `bootstrap_windows.rs` (13), `bootstrap_parity.rs` (6) | a local TLS fixture server | JUnit with `com.sun.net.httpserver.HttpsServer` and a generated CA |
| docs | `tests/docs.rs` plus `tests/docs/*.rs` (10 modules) | none; a `live` submodule needs a binary | a Java test per `java-run` fence |
| error pages | `tests/error_pages.rs` (743 lines) | none | same idea over exception messages |
| integration | `tests/integration.rs` plus `tests/integration/*.rs` | a real `ocx`, a registry for push and pull | JUnit tagged `integration`, run by the binding loop |
| deep | `task test:deep` on three OS | docker for the registry on Linux | same |

Conformance details (`../ocx-sdk-rust/src/conformance_tests.rs`, 294 lines). The in-crate module `conformance` has `decode::every_case_decodes_to_its_expectation` (a floor of 35 cases), `spawn_cases::child_environment_matches_every_case` (a floor of 8 cases), and `vendored_copy` (checks the `PROVENANCE` sha256 list and that the generator line equals the `Cargo.toml` record). The decode harness checks, for each case: `root`, `exit_code`, decode `ok` or `refused(contract_mismatch)`, `outcome` (`success`, `failed_with_report`, `error_document`), `unknown` JSON pointers, `fields`, and `absent` fields (`../ocx-sdk-rust/tests/conformance/README.md` holds the `expect.json` schema). The corpus is `tests/conformance/` with 35 or more case directories named `captured_*` and `synthetic_*`, `spawn/cases.json` with 14 cases (for example `plain_parent_is_inherited_and_pin_is_added`, `env_state_passes_through`, `mixed_case_pin_is_replaced_not_duplicated`, `caller_null_removes_the_inherited_one`, `caller_null_does_not_remove_the_pin`, `empty_parent`), and a `PROVENANCE` file (a commit, the generator OCI record, the source `crates/ocx_schema/contract/conformance`, a sha256 list). The ADR says (R2) that the vendored corpus is deleted once the generator package ships `share/conformance` and `SDKGEN_CORPUS` replaces it, but the Rust repo still vendors it and compares through `corpus_check.py` (see Risks). A Java repo can start with the package-delivered corpus if E1.11 has shipped, else it vendors.

Integration (`../ocx-sdk-rust/tests/integration.rs`, 123 lines). Environment contract: `OCX_SDK_TEST_BINARY` (the binary), `OCX_SDK_TEST_EXPECT` (`accept` or `refuse`), `OCX_SDK_TEST_CORE` (the tested X.Y.Z), `OCX_SDK_TEST_REGISTRY` (the local registry, `localhost:<port>`). A missing variable panics with a message naming `task test:integration`.

- `discover_runs_a_command` (accept only): `about()` works and the version starts with the tested core.
- `older_binding_is_refused` (refuse only): `handshake`, `about`, `index_list`, `package_pull` and `package_inspect`, with a registry at `localhost:1/never:1`, must each return `ContractMismatch` or `Unsupported` before touching a registry or the disk. This is what the older-binary binding (`0.6.8`) asserts.
- A nonexistent binary yields a Spawn error, not a panic.
- `roundtrip.rs` (accept; needs the registry): package create, push, pull through a `Session` with an isolated `OCX_HOME` and `OCX_INSECURE_REGISTRIES`.
- `child.rs` (unix only; needs the registry): a shell shim logs argv, env and stdin and then execs the real binary, proving the secret travels on stdin and not in argv or env.
- `pin.rs`: re-runs the test binary as a child with an empty `PATH` to show `BinaryNotFound` versus a pin that wins.
- `discover.rs` (feature bootstrap): `bootstrap::discover` against the real binary.

Docker is needed only for the registry used by `roundtrip` and `child` (a push and a pull need a registry). `task test:integration-free` runs the same loop with `--registry-free`, which excludes tests whose path contains `roundtrip::` or `child::`, and the deep tier runs it on macOS and Windows where docker is not available (`../ocx-sdk-rust/taskfiles/test.taskfile.yml`, `scripts/run_bindings.py`). The registry is `registry:2` pinned by the sha256 of its index digest (`a3d8aaa6...`) on port 5000, overridable with `REGISTRY_PORT`, with a 30 s readiness wait; the task exports `OCX_SDK_TEST_REGISTRY=localhost:<port>` and `OCX_INSECURE_REGISTRIES`.

Binding loop. `scripts/binding_plan.py` (56 lines) reads `ocx.toml` `[group.test.tools]` and keeps bindings whose repo is `ocx.sh/ocx/cli`; a binding is "accept" if its tag's X.Y.Z equals `tested-ocx` (read from `Cargo.toml` lines 18-20), else "refuse". `scripts/run_bindings.py` (76 lines) loops over them. For each it asks `task test:binary BINDING=<name>` for the path (`ocx pull -g test`, `ocx --format json package which`, then `content/bin/ocx[.exe]`), sets `OCX_SDK_TEST_BINARY`, `_EXPECT`, `_CORE`. For an accept binding it also puts the binary's directory first on `PATH` and sets `OCX_BINARY_PIN`, and runs the nextest filter `binary(integration)|binary(bootstrap)|binary(docs)`. For a refuse binding it runs `binary(integration)` only. It calls `nextest_run.run`. The Rust-only part is the nextest filter and `nextest_run.py` (68 lines), which runs nextest with `--locked --all-features --no-tests=fail` and copies the JUnit file to `target/reports/junit/<label>.xml`.

Nextest profiles (`../ocx-sdk-rust/.config/nextest.toml`): `default` excludes `binary(integration)|binary(bootstrap)|test(/::live::/)`; `integration` selects them; JUnit goes to `junit/<profile>.xml`. Java counterpart: JUnit 6 tags (`integration`, `bootstrap`, `live`) selected by Gradle test tasks, JUnit XML to `build/reports/junit/<label>.xml`.

Support code (`../ocx-sdk-rust/tests/support/`): `mod.rs` (299 lines, `ContractMap` builders), `server.rs` (341 lines, a TLS fixture server with a per-process test CA and a CONNECT proxy that records tunnels), `archive.rs` (163 lines, tar.gz and zip builders), `fake_ocx.rs` (97 lines, a Windows stand-in executable configured by an appended key=value trailer, because a script cannot be named `ocx.exe`), `fake.rs` (62 lines). The fake `ocx` on Unix is a shell script. For Java the Windows stand-in must be a real executable too, or a `.cmd` is not possible (`.bat` and `.cmd` are refused by the SDK as a pin).

Windows: `scripts/wintest.sh` (92 lines) stages the tree on a Windows drive (`OCX_WINTEST_DIR`, with a guard that the path is at least three levels deep and its last component contains `wintest`) and runs cargo tests through `cmd.exe`; it skips with a printed line when `cmd.exe` is absent. The task is `test:windows`. The owner's global instruction (`~/.claude/CLAUDE.md`, "Windows checks run locally") says to reproduce Windows failures locally before pushing.

## 4. Tasks

Root `../ocx-sdk-rust/taskfile.yml` is repo-owned and seeded once by the template (`MANIFEST.toml` class `seeded-once`). It sets var `PYTHON` (`python` on Windows) and env `PYTHONUTF8=1`, and includes the baseline taskfile flat plus `rust`, `sdkgen`, `test`, `docs`, `release`, `family`, `tools`, `scripts`.

Exact compositions:

- `verify` = `ci:lint`, `lock:check`, `baseline:check`, `secrets`, `workflows:lint`, `ci:test`, `ci:docs`.
- `ci:lint` = `scripts:test`, `scripts:records`, `rust:fmt`, `rust:clippy`, `rust:doc`, `rust:deny`, `rust:semver`, `rust:package`, `rust:publish-dry-run`, `rust:shear`, `family:check`, `sdkgen:check`, `sdkgen:corpus-check`.
- `ci:test` = `mkdir -p target/reports/junit`, `rust:build`, `rust:test`, `rust:compile-fail`, `test:conformance`, `test:bootstrap`, `test:docs`, `rust:msrv`, `rust:msrv-unlocked`, `test:integration`.
- `ci:build` = `rust:build`.
- `ci:docs` = an `echo` saying that `docs:a11y` stands in for the Lighthouse budget, then `docs:check`, `docs:build`, `docs:a11y`.
- `ci:deep` = `mkdir`, `test:deep`, `sdkgen:additive-proof`, `ocx exec -g lint -- cargo-deny check advisories`.
- `setup` is a baseline task (below), not a root one.

The conventions check requires the six root tasks `verify, ci:lint, ci:test, ci:build, ci:docs, ci:deep` (`../conventions/scripts/baseline_check.py:26`) and the baseline tasks `setup, hooks:install, lock:check, grim:check, secrets, baseline:check, release:prepare, copier:update`. C-014 requires the `ci:docs` summary to contain "lighthouse" when a site exists, which is why the Rust repo has the echo (a conventions fix is drafted in `.agents/goals/would-be-issues-sdk-family.md` entry 11; the Java repo has the same constraint until it ships).

Template-owned `taskfiles/baseline.taskfile.yml` (header `# ocx-baseline: template-owned file`):

- `setup` (install tools and hooks), `hooks:install`, `hooks:commit-msg` (a conventional-commit regex; calls an optional repo task `hooks:repo-commit-msg`), `hooks:repo-pre-commit`.
- `lock:check` (= `ocx lock --check` plus `grim:check`), `grim:check`.
- `secrets` (gitleaks), `workflows:lint` (actionlint plus zizmor 1.30.1), `baseline:check`.
- `release:prepare` (requires the latest verify-deep run to be green; calls optional repo tasks `release:gate`, `release:bump-files`, `release:validate`, `release:verify`), `release:run`, `release:apply` (git-cliff), `copier:update` (COPIER_VERSION 9.18.2).

Repo-owned task files:

- `rust.taskfile.yml`: `fmt`, `clippy` (plus the ratchet through `scripts/clippy_ratchet.py`), `doc`, `deny`, `semver` (depends on `tools:install`; baseline from `semver_baseline.py`), `package`, `publish-dry-run`, `shear`, `test` (= `:test:unit` plus `cargo test --doc`), `compile-fail`, `msrv`, `msrv-unlocked`, `build` (plus `:family:check`). All Rust-only; the Java counterpart is a `gradle.taskfile.yml` with `format` (Spotless), `lint` (Checkstyle, NullAway), `javadoc`, `api` (japicmp), `package`, `publish-dry-run`, `test`, `compile-fail`, `jdk` matrix, `build`.
- `sdkgen.taskfile.yml`: `generate`, `check`, `corpus-check`, `additive-proof`. Language-neutral in shape; the script behind it hardcodes `--lang rust` (section 8).
- `test.taskfile.yml`: `binary`, `windows`, `unit`, `conformance`, `bootstrap`, `docs`, `integration`, `integration-free`, `deep` (= unit, conformance, bootstrap, integration-free). The `binary` and `integration` tasks are language-neutral; the others call nextest.
- `docs.taskfile.yml`: `check` runs in order `doc_declaration.py`, `prose.py`, `page_type.py`, `landing_check.py`, `scripts/doc_examples_rs.py --root docs --tests tests/docs`, `nav_depth.py`, `links_raw.py`, markdownlint-cli2 0.24.2 (through `ocx exec -g docs -- npx`), then `docs:build`, then `pnpm --dir site check` (= `ocx-site check --dist dist`). Also `examples`, `build` (`pnpm install --frozen-lockfile`, `pnpm build`), `a11y` (`site/a11y/run.sh`). Neutral except the examples line.
- `release.taskfile.yml`: `bump-files` (sed on `Cargo.toml`, then `cargo update --workspace --offline`), `validate`, `verify` (= `:verify` plus `dry-run`), `dry-run` (`cargo publish --dry-run --locked`), `publish` (`cargo publish --locked --no-verify`; needs `CARGO_REGISTRY_TOKEN`). Cargo-specific bodies, neutral shape.
- `family.taskfile.yml`: `check` (runs `family_check.py`). `tools.taskfile.yml`: `install` (runs `install_tool.py`). `scripts.taskfile.yml`: `test` (unittest discover; depends on `tools:install`), `records` (runs `version_records.py`).

Observed duplicate: `rust:package` runs `cargo package` then `cargo publish --dry-run`, and `rust:publish-dry-run` runs the same dry run again, both inside `ci:lint`.

`ocx.toml` groups (`../ocx-sdk-rust/ocx.toml`): `default` (task 3.53.1); `lint` (prek 0.5.5, gitleaks 8.30.1, actionlint 1.7.12, grim 0.17.0, uv 0.13.0, cargo-deny 0.22.3, sdkgen `ghcr.io/ocx-sh/ocx/sdkgen:0.7.0-canary_20261217191837`); `test` (`ocx = ocx.sh/ocx/cli:0.7.0-canary_20261215193821`, `ocx-previous = ocx.sh/ocx/cli:0.6.8_20261115222333`, cargo-nextest 0.9.152); `docs` (node 24.21.0, pnpm 11.22.0); `release` (git-cliff 2.14.2). The conventions check C-005 requires exact X.Y.Z pins (a canary suffix is allowed), the baseline tools task, prek, gitleaks, grim, uv and git-cliff, groups only in `{lint, test, build, docs, release}`, and a tracked `ocx.lock`. The tag is pinned in `ocx.toml`; digests live in `ocx.lock` (`plan_ocx_sdk_rust.md`, decision table), because the conventions regex rejects `@sha256:` in `ocx.toml`.

## 5. Scripts (`../ocx-sdk-rust/scripts/`)

Language-neutral or nearly so (copy, adapt the record reader):

- `run_bindings.py` (76): the binding loop; the nextest filter strings are Rust-shaped.
- `binding_plan.py` (56): reads `ocx.toml` and `Cargo.toml` `tested-ocx`.
- `corpus_check.py` (154): `PROVENANCE` must list exactly the vendored files with sha256 and a commit; the OCI record is compared to the `SDKGEN_CORPUS` directory found through `ocx --format json package env`; the git form uses `SDKGEN_SOURCE`. Reads the record from `Cargo.toml`.
- `sdkgen_check.py` (147): the regenerate-and-diff gate (section 8). Hardcodes `--lang rust`, `GENERATED=src/generated`, the `Cargo.toml` record.
- `version_records.py` (76): checks that `tested-ocx` agrees across `Cargo.toml`, `src/bootstrap/mod.rs` `TESTED_OCX`, the `ocx.toml` `ocx` binding, README ("tested against `ocx` X.Y.Z"), and `docs/reference/api.md` ("Tested `ocx`:" and "Minimum `ocx`:" against `minimum-ocx`), and that the generator line of both `PROVENANCE` files equals the sdkgen record.
- `additive_contract.py` (150): builds a synthetic additive contract (an optional `--quiet` on `clean` and an optional `note` on the `Clean` report) and a negative control (a required positional on `clean`); regenerates with `--contract`, runs cargo-semver-checks with `--baseline-root`, and compiles `tests/api.rs`. The base is `tests/fixtures/contract/{cli,errors,reports}.json`. The semver tool is Rust-only; the idea (prove the generator output is additive-safe) maps to japicmp.
- `install_tool.py` (139): downloads pinned tools (cargo-semver-checks v0.52.0, cargo-shear v1.14.1) per host with a pinned sha256, https only, extracts one member into `target/tools`. Reusable for any pinned archive (japicmp is a Gradle plugin, so likely not needed).
- `wintest.sh` (92): neutral except the cargo line.
- `doc_examples_rs.py` (35): a wrapper that injects `.rs` into the `RUNNERS` table of the installed `doc_examples.py`, because `grim install` would overwrite an edit to the installed lore script (`plan_ocx_sdk_rust.md`, decision table). In the Java repo `RUNNERS` (in `.claude/skills/docs-quality-reference/checks/doc_examples.py`) has only `.sh .bash .py .ts .mts .js .mjs`, so a `doc_examples_java.py` is needed for `.java` (and `.kt` or `.groovy` if shown).

Rust-only (a Java analogue is new work):

- `clippy_ratchet.py`, `compile_fail_check.py` (208), `family_check.py` (69), `semver_baseline.py` (67), `msrv_unlocked.sh`, `nextest_run.py` (68).
- `family_check.py` fails on `Command::new` and on `.message` reads outside generated code, on `self setup` and PATH or profile writes in `src/bootstrap/`, and on default-build dependencies other than serde and serde_json. Java analogue: a grep for `ProcessBuilder` and `Runtime.exec` outside the generated layer, `getMessage()` reads outside it, `ocx self setup` strings in the bootstrap package, and a Gradle dependency report for the runtime classpath that must be empty.
- `semver_baseline.py` picks the newest `vX.Y.Z` tag merged into HEAD (not HEAD itself), else the first `origin/main` commit that has a `Cargo.toml`, else a loud skip. For Java, japicmp wants a published artifact or a tagged build.

Script tests: `scripts/tests/` has one unittest file per script plus `test_release_workflow.py` and `test_wintest.py`. `test_release_workflow.py` checks `release.yml` by regex: dispatch only, empty root permissions, `id-token` only in the publish job, SHA-pinned actions, no stored token, inputs reach scripts only through `env`. Fixtures are under `scripts/tests/fixtures/{ci/family/*, sdkgen/*, ci/clippy_messages.jsonl}`.

## 6. CI

All in `../ocx-sdk-rust/.github/workflows/`. Files carrying the header `# ocx-baseline: template-owned file` are changed only in `ocx-sh/conventions`. The full list of template-owned paths is in `../conventions/MANIFEST.toml`: `.copier-answers.yml`, `taskfiles/baseline.taskfile.yml`, `.pre-commit-config.yaml`, `cliff.toml`, `renovate.json`, `CLAUDE.md`, `verify-basic.yml`, `.github/zizmor.yml`, the five `.gitattributes` files under `.claude`, `.opencode` and `.agents`, `verify-deep.yml`, `claude.yml`, the two ISSUE_TEMPLATE files, `issues.yml`, and `deploy-site.yml` (when `site.deploy`). Seeded once (repo-owned afterwards): `taskfile.yml`, `ocx.toml`, `grimoire.toml`, `AGENTS.md`, `.gitleaks.toml`, `.github/renovate-local.json`, and with `repo_workflows` the `basic-repo.yml` and `deep-repo.yml`.

- `verify-basic.yml` (template-owned). Triggers: pull request, push to main, merge_group, dispatch; the concurrency group is by PR number or ref. Jobs: `lint` (fetch-depth 0, groups `default,lint`, runs `task ci:lint`, `lock:check`, `baseline:check`, `secrets`, `workflows:lint`), `test` (groups `default,test`, secret `OTEL_OTLP_AUTH`, `task ci:test`, a JUnit telemetry push, `mikepenz/action-junit-report`), `docs` (groups `default,docs`, `task ci:docs`, uploads `docs-reports`), and `basic-gate` (needs the three, passes on success or skipped; it is the single required check). The setup action is `ocx-sh/conventions/.github/actions/setup` pinned by SHA at v0.3.8.
- `verify-deep.yml` (template-owned). Triggers: cron `33 3 * * *`, dispatch, `workflow_call` (optional secret `OTEL_OTLP_AUTH`), and a pull request `labeled` event. Job `deep` runs when the event is not a PR or the label is `run-deep`; matrix `ubuntu-latest`, `macos-latest`, `windows-latest`; groups `default,test`; `task ci:deep`; uploads JUnit. Job `nightly-red` opens, updates or closes an issue labelled `nightly-red`.
- `release.yml` (repo-owned), in detail.
  - Trigger: `workflow_dispatch` only. Inputs: `version` (string, required, must be X.Y.Z) and `dry_run` (boolean, default true). Root `permissions: {}`. Concurrency group `release`, no cancel.
  - Job `verify`: runs only on main, 90 minutes, `contents: read`. Steps: checkout with fetch-depth 0; the setup action with groups `default,lint,test,docs`; a step that validates X.Y.Z, runs `task release:validate VERSION=...`, and checks that the tag `v<version>` points at the dispatched SHA (inputs reach the script through `env`, never interpolated into the shell); then `task release:verify` (the full `verify` plus the publish dry run).
  - Job `publish`: needs `verify`; condition `!inputs.dry_run` and main; environment `crates-io`; `id-token: write` (the only job that has it). Steps: setup with group `default` only; `rust-lang/crates-io-auth-action` to exchange for a token; `task release:publish` with `CARGO_REGISTRY_TOKEN`. It runs no build code.
  - Dry run: only the `verify` job runs, so a dry run verifies and rehearses and never publishes. The Java bootstrap discussion asks for the same two inputs and says nothing is published (`.agents/discussions/java-sdk-bootstrap.md`).
- `claude.yml` (template-owned: a token gate, a PR review, an `@claude` responder, an issue handler with a hidden-content precheck). `issues.yml` (template-owned: a Discord ping through the secret `OCX_ISSUES_HOOK`). `zizmor.yml` (hash-pin policy). The ISSUE_TEMPLATE files. `renovate-local.json` (repo-owned, extended by `renovate.json`).
- `deploy-site.yml` (template-owned, only when `site.deploy`): section 7.

Secrets and labels: `OTEL_OTLP_AUTH`, `OCX_ISSUES_HOOK`, `BUNNY_STORAGE_KEY` (the `ocx.sh` environment), `CARGO_REGISTRY_TOKEN` (exchanged, not stored); labels `run-deep` and `nightly-red`; the required status check is `basic-gate`; the owner must create the ruleset and the label.

## 7. Docs site

Pages (`../ocx-sdk-rust/docs/`, 18 files). Each declares itself with two HTML comments on lines 1 and 2: `<!-- doc_type: X -->` and `<!-- doc_tier: Y -->`. The plan's inventory (`.agents/research/docs_inventory_rust.md`) lists 9 pages and the repo grew to 18 because troubleshooting became a page per error family.

- landing: `index.md` (first-steps)
- tutorial: `guide/quickstart.md` (first-steps)
- how-to: `guide/bootstrap.md`, `guide/session-config.md`, `guide/errors-and-retry.md` (everyday), `guide/reproducible-ci.md` (integration)
- explanation: `concepts/layers.md`
- reference: `reference/api.md` (no tier). It states both floors: `minimum-ocx 0.7.0` and "oldest contract release 0.6.4" (the `MINIMUM_OCX` constant, which only feeds the `Unsupported` message), and that binaries from 0.6.4 to 0.7.0 are judged by the contract map.
- troubleshooting: an index plus `find-ocx`, `binary-contract`, `failed-call`, `stopped-call`, `download-network`, `download-url`, `download-release`, `download-install`, `download-store`. Entry headings start `Error:` and carry an explicit anchor `{#id}`; an HTML marker `<!-- error: bootstrap::Error::Cache -->` ties an entry to a variant.

Doc examples. A fence ` ```rust-run ` starts with `// doc: <slug>`; its body must equal the region of `tests/docs/<slug>.rs` between `// doc-begin` and `// doc-end`, and that file declares the same key in its first 10 lines. `tests/docs.rs` (252 lines) also has negative tests: a fence without a key and a module without a fence both fail. Examples needing a binary sit in a `live` module run by the integration profile. A fence tagged `rust-no-run` is shown but not run. The `docs-quality-reference` checker is `checks/doc_examples.py`; the repo wraps it with `scripts/doc_examples_rs.py`. `tests/error_pages.rs` (743 lines) reads the `Display` format strings of both error types: each variant needs a troubleshooting entry, each marker needs a variant, and entries quote the fixed text runs in order.

Site package (`../ocx-sdk-rust/site/`):

- `package.json`: `@astrojs/starlight` 0.42.4, `@ocx-sh/theme` 0.7.0, `astro` 7.5.1; scripts `gen`, `dev`, `build`, `check` (`check` is `ocx-site check --dist dist`, a CLI in the theme package, `node_modules/@ocx-sh/theme/bin/ocx-site.mjs`, which takes `--dist`, `--repo`, `--path` and is the dead-link and meta check).
- `astro.config.mjs`: `base` `/integrations/rust/`, `trailingSlash: always`, title `ocx-sdk`, the `ocxTheme()` plugin, a `langAlias` mapping for `rust-run` and `rust-no-run`, a sidebar (Start, Guides, Troubleshooting, Concepts, Reference), a route middleware, and a custom CSS file. Several entries carry a `shortcut:` comment tagged follow-up E5.
- `scripts/gen-content.mjs`: copies `docs/*.md` to `site/src/content/docs`, strips the `doc_*` comments, derives the title from the H1, rewrites relative `.md` links, and writes a 404 page.
- `pnpm-workspace.yaml`: `allowBuilds` esbuild, `minimumReleaseAgeExclude` `@ocx-sh/theme@0.7.0`, `patchedDependencies`, a pagefind override 1.5.2.
- `patches/@ocx-sh__theme.patch` (121 lines): adds the `/integrations/rust/` claim to the theme `nav.json` (needed because the theme throws at build when `base` is not a claim), plus accessibility fixes (TOC aria-label, search kbd labels, target size). It is dropped when a theme release carries the claim. As of this pass `../website/packages/theme/src/nav.json` has claims for `/`, `/integrations/`, `/apps/`, `/integrations/python/` (line 62) and no Rust or Java claim; it has a hub entry `java` (lines 133-141) with `"planned": true` and no `href`. So the Java repo meets the same ordering problem the Rust repo patched around.
- `site/a11y/`: `run.sh` serves the build through `astro preview`, runs `.claude/skills/ux-quality-reference/checks/page_structure.py`, `axe-fixture.mjs` with a baseline, and `ui-matrix.mjs`; `a11y-baseline.json` (`color-contrast` 340, `aria-hidden-focus` 12); `routes.txt` (18 routes); `states.json` (a search-dialog state); its own `package.json` (axe-core 4.14.1, playwright-core 1.63.0); a README. As root in CI it installs chromium-headless-shell (the conventions would-be issue 3 asks for a template step).
- No recordings: a repo-wide grep for asciinema or `.cast` found only a lockfile line and a comment. The Java discussion wants recordings through `ocx.sh/asciinema/asciinema` and `agg`, which is new for the family.

Link and structure checks in `docs:check`: `doc_declaration.py`, `prose.py` (sentences at most 25 words, no em dashes), `page_type.py`, `landing_check.py`, `nav_depth.py`, `links_raw.py`, markdownlint, a build, and `ocx-site check`. The Java repo already has the `docs-quality-reference` skill but lacks the `ux-quality-reference` skill and the `ocx-theme-*` skills, because its `grimoire.toml` bundles do not include `ux-essentials` or `ocx-theme` (section 10).

Deploy: `.github/workflows/deploy-site.yml` (template-owned) runs on push to main with paths `site/**`, `ocx.toml`, `ocx.lock`, `docs/**`, `src/**`, `CHANGELOG.md` (these come from the answers file `site.paths`), plus dispatch. Environment `ocx.sh`. The job runs setup (groups `default,docs`), then `task ci:docs`, then `ocx-sh/website/.github/actions/deploy@<sha> # v0.8.0` with `dist: site/dist`, `path: /integrations/rust/` and `storage-key: ${{ secrets.BUNNY_STORAGE_KEY }}`. The claim of `/integrations/rust` therefore lives in three places: `.copier-answers.yml` (`site.path`), `astro.config.mjs` (`base`), and the theme `nav.json`. For Java the three values are `/integrations/java`, `/integrations/java/`, and a theme `nav.json` claim `{ "path": "/integrations/java/", "repo": "ocx-sh/ocx-sdk-java", "search": true }` plus the hub entry gaining `href` and losing `planned` (`../ocx-sdk-rust/.agents/research/discover_docs_and_lore.md`, A1 and A2, and `would-be-issues-sdk-family.md` entry 4).

Owner-gated website infra (`discover_docs_and_lore.md`): a Bunny storage zone named `sh-ocx-ocx-sdk-rust` (the rule maps `ocx-sh/rules_ocx` to `sh-ocx-rules-ocx`, so Java would be `sh-ocx-ocx-sdk-java`), one `OriginStorage` edge rule (40 of 50 used on the pull zone), and the secret `BUNNY_STORAGE_KEY` in the `ocx.sh` environment. The `ocx` website page is `src/content/docs/integration/rust.mdx` (a draft sits in `../ocx-sdk-rust/.agents/drafts/ocx-website-integration-rust.mdx`, 58 lines), a sidebar line in the website's `astro.config.mjs` after Python, and edits to `integration/index.md`.

## 8. Generator records and `sdkgen:check`

Records in `../ocx-sdk-rust/Cargo.toml` (`[package.metadata.ocx-sdk]`, lines 50-55):

- `sdkgen = "ghcr.io/ocx-sh/ocx/sdkgen:0.7.0-canary_20261217191837@sha256:ee4496ba6939bbd23978c69bdb416567e18941304e94bf838e5564d7120fed34"`
- `minimum-ocx = "0.7.0"`
- `tested-ocx = "0.7.0"`

The same digest appears in `ocx.lock` (checked) and in the `generator:` line of `tests/conformance/PROVENANCE` and `tests/fixtures/contract/PROVENANCE` (checked by `version_records.py`). `TESTED_OCX = "0.7.0"` in `src/bootstrap/mod.rs` and the README and `docs/reference/api.md` lines carry the same version (checked). The `ocx.toml` `sdkgen` and `ocx` tags differ in the Rust repo (one is `0.7.0-canary_20261217191837`, the other `0.7.0-canary_20261215193821`), which is allowed because the generator and the binary are separate packages.

`task sdkgen:check` runs `scripts/sdkgen_check.py` (147 lines):

1. Read the record from `Cargo.toml` and the digest from `ocx.lock`.
2. Pick the generator source:
   - `SDKGEN_SOURCE=<ocx checkout>` overrides everything and runs `cargo run --locked -p ocx_sdkgen -- --lang rust --out <tmp>` in that checkout.
   - A `git+<https url>@<40hex>` record builds with `cargo install --git --rev --locked --root target/sdkgen ocx_sdkgen`, then runs `ocx-sdkgen`.
   - An OCI record `<ref>:<tag>@sha256:<64hex>` first verifies through `ocx --format json package inspect` that the platform manifest digests of the pinned index equal the `ocx.lock` entry whose `declared` equals the ref, then runs `ocx package exec <ref>@<digest> -- ocx-sdkgen --lang rust --out <tmp>`.
3. Generate into an empty temp directory.
4. `diff_trees` compares it with `src/generated/` byte for byte and finds missing, extra and differing files; it prints `sdkgen: src/generated/<file> <kind>` per problem and exits non-zero.
5. `task sdkgen:generate` runs the same script in `generate` mode, which replaces `src/generated` instead of comparing.

`sdkgen:corpus-check` runs `corpus_check.py`. `scripts:records` (inside `ci:lint`) runs `version_records.py`. `sdkgen:additive-proof` (deep tier) runs `additive_contract.py`.

For Java the script needs: `--lang java`, a generated output directory under `src/main/java` (or a separate generated source set, a decision), the record read from a new place. `ocx-sdkgen` is a crate in `../ocx/crates/ocx_sdkgen`, `Lang` has one variant (`src/lib.rs:156`, per `.agents/research/discover_java_sdk_recon.md`), and its Rust backend is `rust.rs` (2,715 lines) plus `templates/rust/{runtime,spawn,wire}.rs`. The generator is in another repository, so the Java backend is external act E1-equivalent work that must land and publish before the Java repo can pin a real digest.

## 9. The plan: pipelines in order, the contract wave, external acts

Source: `../ocx-sdk-rust/.agents/plans/plan_ocx_sdk_rust.md` (1,113 lines, state done). Headings: Overview, Objective, Scope, Technical Approach, Component Contracts, Scenarios, Interface changes, Parallelization, Implementation Steps (contract wave, then pipelines), External acts, Traceability. The critical path is BOOT, GEN, IDIOM, INTEG, FIN.

Waves: wave 1 (parallel) GATE, NET, BOOT, CI, SITE, LORE; wave 2 GEN; wave 3 IDIOM; wave 4 INTEG and DOCS; wave 5 FIN.

Contract wave (steps at `plan_ocx_sdk_rust.md:383-480`), test-first and file-skeleton work before the pipelines, so the parallel pipelines share fixed seams:

- CW.1 Render the conventions template.
- CW.2 Cargo manifest, toolchain, lint and licence files. (Java: Gradle build, version catalog, toolchain, lint config, licence.)
- CW.3 Generated module at S0, crate root, stubs and the bootstrap seam. (S0 means the generator output from `../ocx` `origin/main` before E1 lands.)
- CW.4 Task skeleton, nextest profiles, tool bindings and installer.
- CW.5 Bootstrap contract tests.
- CW.6 Integration, docs and conformance contract tests.
- CW.7 Docs inventory and page stubs.
- CW.8 Measure the generated lint backlog (research only). Java analogue: measure Checkstyle, Spotless, NullAway and `-Xlint` findings on generated code.

Pipelines, title and one line each (steps in parentheses), with the expected files:

- GATE: regenerate gate and conformance (GATE.1 three source modes for `sdkgen:check`; GATE.2 conformance harness and corpus provenance; GATE.3 additive proof). Files: `scripts/sdkgen_check.py`, `scripts/corpus_check.py`, `scripts/additive_contract.py`, `taskfiles/sdkgen.taskfile.yml`, `src/conformance_tests.rs`, `tests/conformance/**`, `tests/fixtures/contract/**`.
- NET: HTTPS, manifest and archive, feature `bootstrap` (NET.1 HTTPS client and proxy; NET.2 manifest and download; NET.3 archive extraction; NET.4 fixture TLS server, test CA and network suite). Files: `src/bootstrap/{http,manifest,archive}.rs`, `tests/support/server.rs`, `tests/support/archive.rs`, `src/bootstrap/tests_net.rs`.
- BOOT: options, discover, cache and ensure, feature `bootstrap`, marked hard (BOOT.1 options, environment snapshot, version and target; BOOT.2 discover, acceptance and contract-map match; BOOT.3 cache layout and install rules; BOOT.4 ensure, errors and CA hand-off; BOOT.5 installer parity and variable boundary). Files: `src/bootstrap/{options,discover,ensure,cache,found,target,version,error,seam}.rs`, `tests/bootstrap_parity.rs`, `tests/fixtures/www-setup-knobs.toml`.
- CI: gates and release tooling, marked review (CI.1 Rust lint tasks and the ratchet; CI.2 MSRV and package tasks; CI.3 family checks; CI.4 root tasks and the release workflow; CI.5 Windows local run script). Files: `taskfile.yml`, `taskfiles/*.yml`, `scripts/*.py`, `.github/workflows/release.yml`, `scripts/wintest.sh`.
- SITE: docs site shell and docs gate (SITE.1 Starlight shell and `docs:build`; SITE.2 docs gate and example binding; SITE.3 accessibility gate). Files: `site/**`, `docs/**` stubs, `scripts/doc_examples_rs.py`, `site/a11y/**`.
- LORE: family rule and repo-local rule (LORE.1 the `sdk-family` rule and bundle; LORE.2 the reference skill; LORE.3 deviation rule and agent map). Files: `lore/**`, `agentic/rules/rust-library.md`, `AGENTS.md`. In the Java repo the family rule and the reference skill are already installed (`.claude/rules/ocx-sdk.md`, `.claude/skills/ocx-sdk-reference/`), so LORE reduces to the repo-local deviation rule and the Java section of `languages.md` and `gates.md`.
- GEN: generated module on the E1 API (GEN.1 regenerate from the E1 branch; GEN.2 external API tests, timeout and crate root docs). Files: `src/generated/**`, `src/lib.rs`, `src/surface.rs`, `tests/api.rs`.
- IDIOM: session and retry (IDIOM.1 contract tests and session stub; IDIOM.2 Session; IDIOM.3 Retry). Files: `src/session.rs`, `src/session/tests.rs`, `src/retry.rs`, `src/retry/tests.rs`.
- INTEG: real-binary suites (INTEG.1 binding resolver, registry and test tasks; INTEG.2 accept path; INTEG.3 registry round trip, child environment, handshake reuse; INTEG.4 refuse path; INTEG.5 bootstrap end-to-end suite). Files: `taskfiles/test.taskfile.yml`, `.config/nextest.toml`, `scripts/{binding_plan,run_bindings,nextest_run}.py`, `tests/integration.rs`, `tests/integration/**`, `tests/bootstrap.rs`.
- DOCS: pages and examples (DOCS.1 landing, quickstart and README; DOCS.2 bootstrap and session how-tos; DOCS.3 errors, retry and CI how-tos; DOCS.4 reference, concepts, troubleshooting, changelog; DOCS.5 draft of the `ocx` website page). Files: `docs/**`, `README.md`, `CHANGELOG.md`, `tests/docs.rs`, `tests/docs/**`, `tests/error_pages.rs`, `.agents/drafts/ocx-website-integration-rust.mdx`.
- FIN: integration, locks and would-be issues (FIN.1 install the family rule, the local rule and the theme bundle; FIN.2 record the pushed E1 commit and refresh hub files; FIN.3 real baseline check with the canary pin; FIN.4 would-be issues draft). Files: `ocx.toml`, `ocx.lock`, `grimoire.toml`, `clippy-warn-baseline.json`, `.agents/goals/would-be-issues-sdk-family.md`.

External acts (`plan_ocx_sdk_rust.md:882-1000`):

- E1, `ocx-sh/ocx`, granted: the generator batch of 14 steps (E1.1 to E1.14): additive structs, non-exhaustive outputs, a narrower surface, `Limits::timeout` plus tree kill, command traits, env-name constants, lint-clean emit, an external-crate compile test, a golden at the MSRV floor, the N2 bootstrap row, the corpus shipped in the package under `share/conformance` with `SDKGEN_CORPUS`, a canary route in `release.yml`, a blocking `--cascade` check, and landing through a PR. For Java this becomes a new batch: the `Lang::Java` variant, a Java emitter and templates, and the same package-delivered corpus.
- E2, `ocx-sh/index`: claim `ocx/sdkgen` (merge before E1.14). Already done for Rust, so Java needs no claim for the generator; it may need claims for any new tool it binds in `ocx.toml` (the Rust repo needed claims for cargo-semver-checks and cargo-shear, would-be issue 6; the JDK packages `Temurin` and `Corretto` named in the bootstrap discussion must exist in the index, and that is unchecked here).
- E3, `../grimoire-lore`: promote the bundle (no grant; a would-be issue). Java: the `languages.md` Java table.
- E4, `../conventions`: a `fleet.toml` entry (no grant; a would-be issue). `fleet.toml` has `ocx-sdk-python` with answers `languages = ["python", "typescript"]` and `deep_os` three OS, and no Rust or Java entry (checked by grep).
- E5, `../website`: claim `/integrations/rust/` (no grant; a would-be issue). Java: `/integrations/java/`.
- E6, the `ocx` website page `integration/rust.mdx` (no grant; a would-be issue). Java: `integration/java.mdx`.
- E7, owner acts: the Bunny storage zone and `BUNNY_STORAGE_KEY`, the `run-deep` label, the `basic-gate` ruleset, merging, the `ocx` 0.7.0 release, the first crates.io publish by token (a trusted publisher is registered only for an existing crate), and a `0.7.0` row in `dist.json`. Java: Maven Central namespace verification for `sh.ocx` and the signing key replace the crates.io steps (the `jvm-release` skill covers the Central Portal runbook).
- X1, switch to the published sdkgen package: preconditions E1 merged and published and E2 merged; bind `sdkgen` in `[group.lint.tools]`, run `ocx lock`, record `<image>:<tag>@<digest>`, verify OCI-mode diff is empty and integration passes.
- X2, a Windows local run through `wintest.sh` on the integrated tree.

## 10. Parity checklist (Rust artifact, Java counterpart, note)

Marks: reuse (copy with a path edit), adapt (same job, new mechanics), new (no Rust counterpart or a different thing).

### Repository baseline and config

- `.copier-answers.yml` (`_commit v0.3.8`, `profile: full`, `languages: [rust]`, three-OS `deep_os`, `site{deploy, dir, dist, path /integrations/rust, paths}`, `theme_bundle: true`, `bazel: false`, `repo_workflows: false`) becomes a Java answers file with `languages: [jvm]` (allowed by `../conventions/copier.yml`), `repo_name: ocx-sdk-java`, `repo_owner: ocx-sh`, `site.path: /integrations/java`, `site.paths` adjusted to `src/**` for Gradle sources. Adapt. Run copier; the Java repo has none yet.
- `taskfiles/baseline.taskfile.yml`, `.pre-commit-config.yaml`, `cliff.toml`, `renovate.json`, `CLAUDE.md`, the five `.gitattributes`, the template workflows: rendered by copier. Reuse (template-owned).
- `AGENTS.md`, `taskfile.yml`, `ocx.toml`, `grimoire.toml`, `.gitleaks.toml`, `renovate-local.json`: seeded once; the repo then owns them. Adapt (the Java `ocx.toml` and `grimoire.toml` already exist, untracked, and `ocx.toml` is empty).
- `ocx.toml` bindings (task, prek, gitleaks, actionlint, grim, uv, cargo-deny, sdkgen, `ocx`, `ocx-previous`, nextest, node, pnpm, git-cliff) become the same minus the Cargo tools plus Temurin 17/21/25/26 and one Corretto, as the discussion says. Adapt. The two `ocx` bindings are the accept and refuse bindings, so their tag X.Y.Z values drive `binding_plan.py`.
- `ocx.lock` tracked. Reuse.
- `grimoire.toml` bundles (rust, code-docs, ci, docs, ux, ocx-theme, ocx-sdk-essentials) become jvm-essentials, code-docs-essentials, docs-essentials, ocx-sdk-essentials (present) plus the missing ci-essentials, ux-essentials and ocx-theme (needed by C-006 when `theme_bundle` is true and by `site/a11y/run.sh`, which calls `.claude/skills/ux-quality-reference/checks/page_structure.py`). Adapt.
- `[rules] rust-library = ./agentic/rules/rust-library.md`, the repo-local deviation rule (the family contract says "listed in the SDK repository's own deviation rule", `.claude/rules/ocx-sdk.md`, row 10). A Java deviation rule (`agentic/rules/jvm-library.md` or similar) is new; it must list the zero-dependency choice, the module descriptor, any suppression. New.
- `Cargo.toml` (package, version, feature `bootstrap`, `[package.metadata.ocx-sdk]`, lints, docs.rs, shear config) becomes `build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties` (a candidate home for `sdkgen`, `minimum-ocx`, `tested-ocx`), dependency lock files. New; the records need a reader in three scripts.
- `rust-toolchain.toml`, `rustfmt.toml`, `clippy.toml` (bans `set_var`, `remove_var`, `process::exit`, `thread::sleep`), `deny.toml`, `clippy-warn-baseline.json`: become Gradle toolchain config (Java 25 toolchain, release 17), Spotless, Checkstyle (the Java analogue of the banned calls is `System.exit` and `Thread.sleep`, and `System.setProperty` is not an env mutation in Java, so the "never change the process environment" rule has no direct analogue; Java cannot mutate the environment without hacks), NullAway, and a warning ratchet baseline. Adapt or new.
- `.config/nextest.toml`: becomes JUnit tags and Gradle test tasks. New mechanics.
- `.gitleaks.toml`, `.gitattributes` (`* text=auto eol=lf`): reuse.
- `LICENSE`, `README.md` (install line, tested-against line that `version_records.py` checks), `CHANGELOG.md` (git-cliff, `doc_type: changelog`): adapt. `CHANGELOG.md` is regenerated by `release:apply`, which drops hand-written Unreleased entries and the declaration (would-be issue 10).

### Generated layer

- `src/generated/{lib,types,commands,contract,env,exit,runtime,spawn,wire}.rs`, emitted by `ocx-sdkgen --lang rust`: the Java emitter produces the same nine concerns as Java source (types, commands, contract tables, env names, exit codes, runtime with `Error`, `Outcome`, `Raw`, `Limits`, `CancelToken`, `Handshake`, `Ocx`, the spawn code, the wire helpers `Unknowns`, `Secret`, `Argv`) plus the JSON reader template (zero dependencies). New, in `../ocx/crates/ocx_sdkgen`.
- `contract.rs` tables: `MINIMUM_OCX = "0.6.4"`, `ERRORS = 2`, `COMMANDS`, `REPORTS`, `PASSTHROUGH` (7), `MUTATING` (about 39), `decode_root`, the `Decoded` trait. Generated. The hand-written retry reads these.
- `env.rs`: `EnvVar{name, value, summary, secret}`, `EnvName`, `EnvPattern::fill`, `PUBLIC`, one constant per variable, `is_secret`. Generated; Session is typed over it.
- `exit.rs`: `ExitCode::is_success`, `category`, `ErrorDetail::exit_code`. Generated.
- `spawn.rs` child environment function `child_environment(parent, caller, binary)`: parent, then caller pairs (a null value removes), then `OCX_BINARY_PIN` last replacing any case variant. Generated, package-private, tested by the 14-case corpus. Note Java's `ProcessBuilder.environment()` is case-sensitive on Unix and case-insensitive on Windows, so the case-variant case needs care.
- Process-tree kill (process group plus Job Object through FFI in Rust). Java uses `ProcessHandle`. New.

### Hand-written layer

- `src/lib.rs` (root glob, hand modules): `module-info.java` and package layout `sh.ocx.sdk`, `sh.ocx.sdk.retry`, `sh.ocx.sdk.session`, `sh.ocx.sdk.bootstrap`. New; the discussion settles the root package `sh.ocx.sdk`.
- `src/session.rs` and tests: `Session`. Adapt.
- `src/retry.rs` and tests: `RetryPolicy`, `Retry.run`. Adapt; same defaults.
- `src/bootstrap/*` (options, discover, ensure, cache, http, manifest, archive, found, target, version, seam, error) and 188 unit tests: the bootstrap package. Adapt the logic, new the code; tar reading is hand-written in Java (no JDK API).
- `src/surface.rs` (doctest surface pins) and `scripts/compile_fail_check.py`: a surface test. New.
- `src/conformance_tests.rs`: a conformance test class in the generated package. Adapt.
- Gradle plugin `sh.ocx` (the discussion): no Rust counterpart. New. It is written in Java and ships its own tests and docs; the plugin must pass the same family rules where they apply (no OCX logic of its own, SDK-WRAP-01).

### Tests

- `tests/integration.rs` and `tests/integration/*.rs`: adapt, same environment contract (`OCX_SDK_TEST_BINARY`, `_EXPECT`, `_CORE`, `_REGISTRY`) so the loop scripts stay shared.
- `older_binding_is_refused`: adapt; the same five calls against `localhost:1/never:1`.
- `tests/bootstrap.rs`, `bootstrap_net.rs`, `bootstrap_windows.rs`: adapt; a TLS fixture server using the JDK's `HttpsServer` and a generated CA (Rust uses rcgen and rustls).
- `tests/bootstrap_parity.rs` and `tests/fixtures/www-setup-knobs.toml` (40 knobs: `name`, `origin` in `www-setup | python-sdk-gap | sdk | proxy`, `class` in `honoured | ignored | session`, `note`; `deny_unknown_fields`): the data file is language-neutral and reusable if both SDKs agree on honoured knobs; the six parity tests are adapt (they grep the source for knob names, so a Java source scan replaces the Rust one).
- `tests/api.rs`: adapt (an outside-the-module test of the public surface, enums non-exhaustive, child-tree kill tests).
- `tests/docs.rs`, `tests/docs/*.rs`: adapt (fences `java-run`).
- `tests/error_pages.rs`: adapt.
- `tests/support/*`: adapt (a fake `ocx` executable for Windows is required).
- `tests/conformance/**` and `tests/fixtures/contract/**`: reuse as data (copy, or consume the package-delivered `share/conformance` through `SDKGEN_CORPUS` once E1.11 lands).
- `tests/fixtures/dist/README.md`: manifests are built at run time. Reuse the idea.
- `scripts/tests/**`: reuse for the neutral scripts; new for the Java-only ones.

### Scripts

- Reuse with a record-reader edit: `binding_plan.py`, `run_bindings.py` (the filter string), `corpus_check.py`, `sdkgen_check.py` (`--lang java`, output dir), `version_records.py` (the file list), `additive_contract.py` (only the build step), `install_tool.py`, `wintest.sh`.
- New: Java `family_check` (grep `ProcessBuilder`, `getMessage`, `self setup`, dependency report), a JUnit wrapper in place of `nextest_run.py`, a compile-fail checker, a japicmp baseline picker in place of `semver_baseline.py`, `doc_examples_java.py`, a Gradle-based `release:bump-files`.
- Drop: `clippy_ratchet.py`, `msrv_unlocked.sh` (a Java floor job and a locked-dependency check replace them).

### Tasks

- Reuse: `ci:*` and `verify` compositions (swap the language tasks), the `sdkgen`, `test:binary`, `test:integration`, `test:integration-free`, `docs`, `family`, `tools`, `scripts` task files.
- New: `gradle.taskfile.yml` replacing `rust.taskfile.yml` (format, lint, javadoc, api diff, package, publish dry run, test, compile-fail, jdk matrix, build).
- Root tasks `verify`, `ci:lint`, `ci:test`, `ci:build`, `ci:docs`, `ci:deep` must exist (`baseline_check.py:26`). `ci:docs` must name lighthouse until conventions accepts an a11y gate.

### CI

- Template-owned workflows: reuse by rendering.
- `release.yml`: adapt; same two inputs, same `verify` then `publish` split, the same "publish runs no build code" shape. The Rust file pins the setup action at v0.3.7 while every template-owned file is at v0.3.8 (see Risks); Java should pin the baseline version once.
- The JDK matrix (17, 21, 25) belongs in the repo-owned lint or test tasks run by `verify-basic`, or in `repo_workflows` (`basic-repo.yml` and `deep-repo.yml` are seeded once with `repo_workflows: true`); the Rust repo sets `repo_workflows: false`. Whether Java sets it to true is a decision (the discussion says a CI matrix 17/21/25 and `deep_os` three OS).

### Docs site

- `site/**` (Starlight shell, a11y, patches, `gen-content.mjs`, `pnpm-workspace.yaml`): reuse with `base` `/integrations/java/`, the `langAlias` for `java-run`, a theme patch that adds the Java claim until the website claim ships (or sequence the website claim first, as the discussion asks).
- `docs/**` pages: adapt (same 18-page shape, Java text; the troubleshooting split follows the errors).
- Recordings: new for the family.
- `.agents/drafts/ocx-website-integration-rust.mdx`: adapt to `java.mdx` with `mvn`/Gradle coordinates in place of `cargo add`.

### Lore and agent config

- `.claude/rules/ocx-sdk.md` and the `ocx-sdk-reference` skill: present. Fill in the Java section of `languages.md` and `gates.md` (both are stubs).
- Rules present in Java: code-docs, docs-quality, gradle-build, java-quality, kotlin-quality, maven-build, ocx-sdk. Missing against Rust: `github-actions-quality`, `gitlab-ci-quality`, `ux-quality` (these arrive with the ci and ux bundles).
- `AGENTS.md` (lines 23-37 list the verify and task lists): adapt.

### External and cross-repo

- `ocx-sh/ocx` sdkgen Java backend (E1 analogue): new, blocks pinning a real digest.
- `ocx-sh/index` claim for any new tool package: check.
- `ocx-sh/website` theme claim `/integrations/java/` and the hub entry (`nav.json:133-141`): new.
- `ocx` website page: new.
- `ocx-sh/conventions` `fleet.toml` entry: new (`languages = ["jvm"]`).
- grimoire-lore `languages.md` Java table: new.
- Owner acts: Bunny zone `sh-ocx-ocx-sdk-java`, `BUNNY_STORAGE_KEY`, `run-deep` label, `basic-gate` ruleset, Maven Central namespace and signing, re-point the `origin` remote from `michael-herwig/ocx-sdk-java` to `ocx-sh/ocx-sdk-java`.

## Contradictions, gaps and risks found

1. `../ocx-sdk-rust/.github/workflows/release.yml:43,81` pins the setup action at conventions v0.3.7 while `.copier-answers.yml` and every template-owned workflow are at v0.3.8. The repo-owned release workflow went stale against the baseline. Do not copy the pin.
2. Two floors exist in Rust: `MINIMUM_OCX = "0.6.4"` in the generated `contract.rs:26` (it feeds only the `Unsupported` message) and `minimum-ocx = "0.7.0"` in `Cargo.toml` and the docs. The refusal of `0.6.8` comes from the contract-map comparison, not from either number. A Java reader that thinks "version below minimum means refuse" will mis-design the older-binding test.
3. ADR R2 says the vendored corpus is deleted once `SDKGEN_CORPUS` replaces it, but the Rust repo still vendors `tests/conformance` and `tests/fixtures/contract` and compares them in `corpus_check.py`. The ADR is `Status: Proposed` and uses the directory name `agent-config/` where the repo uses `agentic/rules/`.
4. The Rust docs gate substitutes an accessibility check for the Lighthouse budget, yet conventions C-014 still wants the word "lighthouse" in the `ci:docs` summary, which the repo satisfies with an `echo`. The Java repo will hit the same check.
5. `rust:package` and `rust:publish-dry-run` repeat the same dry run within `ci:lint`.
6. Java repo state: `grimoire.toml` lacks ci-essentials, ux-essentials and ocx-theme; there is no `ux-quality-reference` skill, so `site/a11y/run.sh` copied as is would fail; `doc_examples.py` `RUNNERS` has no Java row; there are no Gradle files, no `.copier-answers.yml`, no taskfiles, no workflows; `ocx.toml` is empty and `ocx.lock` has `tool = []` and was generated by ocx 0.6.8 (the lock format version matters: the Rust would-be issue 9 records that a setup action once needed an `ocx` that reads lock version 4).
7. `tested-ocx` has no home in Java. Three scripts read it from `Cargo.toml` (`binding_plan.py` lines 18-20, `sdkgen_check.py`, `version_records.py`, `corpus_check.py`). Choosing the file is a design decision and the first thing the CW wave must fix.
8. The Java `origin` remote points to `michael-herwig/ocx-sdk-java`; the deploy path, the website claim's `repo` field (`ocx-sh/ocx-sdk-java`), `ocx-site check --repo`, and the git-cliff links all derive from it.
9. The theme claim problem: `@ocx-sh/theme` 0.7.0 has no Java claim and the hub entry is `planned`. Without the claim the Astro build throws. Rust patched the theme with pnpm `patchedDependencies`; the Java discussion says the website claim should merge first, which removes the patch but adds a cross-repo dependency to the critical path.
10. The Rust bootstrap cache is `ocx-sdk/v1/...`. A Java SDK using the same root name would share a cache with the Rust SDK; the directory-trust rules and the `source.json` format would then be a cross-SDK contract that nothing currently tests.
11. `../www-setup` knobs: `OCX_INSTALL_RETRIES` and `OCX_INSTALL_TARGET` appear in `AUDIT-phase-a.md` and installer rules history only as dropped or "not a knob" (`installers.md:108` says "The attempt count is not a knob"). The Rust knob file's 40 entries are the reference list; I did not re-derive it from the installer sources.
12. Windows: Java cannot pin a `.bat` or `.cmd` (refused), so every Windows test stand-in must be a real executable, as Rust compiles one (`tests/support/fake_ocx.rs`). On the JVM the choice (a tiny native binary, or the real `ocx.exe` from the binding) needs a decision before bootstrap and tree-kill tests can run on Windows.
13. The `sdkgen` Java backend does not exist, so nothing in the Java repo that depends on `src/generated` equivalents can be built or regenerated until it does. The Rust plan used a generator snapshot "S0" from `ocx` `origin/main` to start in-repo work early; Java has no S0 and would need either a stub or a wait.
14. No time was spent verifying the 14 spawn cases or the 35 decode cases against a Java reader; the corpus is language-neutral by design (`tests/conformance/README.md`) but that is the claim of the source, not something checked here.
