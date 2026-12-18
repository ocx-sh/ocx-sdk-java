# Verification Blocks

Copy-ready commands behind each clause, grouped by language. Run a block from the repository root. A command that fails or does not exist leaves its clause unchecked, so report it as unchecked.

Contents: [Rust](#rust) · [Python](#python) · [Java](#java)

## Rust

```sh
# SDK-WRAP-01 (signal only; the clause itself is a review)
grep -rn 'Command::new' src --exclude-dir=generated --exclude='tests.rs' --exclude='tests_*.rs'
task family:check
# SDK-GEN-01
task sdkgen:check
# SDK-DEC-01
cargo nextest run -E 'test(conformance::decode)'
# SDK-SPAWN-01
cargo nextest run -E 'test(conformance::spawn)'
# SDK-VER-01
task test:integration    # sets OCX_SDK_TEST_EXPECT per binding
# SDK-SURF-01
cargo nextest run -E 'test(session_names_are_public_env_vars)'
cargo nextest run --features bootstrap -E 'test(bootstrap_reads_only_its_variables)'
# SDK-PROV-01
cargo nextest run --features bootstrap -E 'binary(~bootstrap)'
# SDK-ERR-01
cargo nextest run -E 'test(conformance::decode)'
grep -rn '\.message' src --exclude-dir=generated --exclude='tests.rs' --exclude='tests_*.rs'
# SDK-RETRY-01
cargo nextest run -E 'test(retry_mutating_needs_opt_in)'
# SDK-IDIOM-01
cargo tree -e normal --no-default-features --depth 1
task rust:deny
# SDK-API-01
task rust:semver
task sdkgen:additive-proof
```

Reading the output:

- The two `grep` commands are a signal. They skip test sources, files named `tests.rs` or `tests_*.rs`, and print nothing when the clause holds. `task family:check` is the authoritative check.
- `cargo tree` passes when the only direct dependencies are `serde` and `serde_json`.
- The `conformance` filters match the module `conformance` in `src/conformance_tests.rs`. A run that selects no test is a failure, not a pass.

## Python

Not yet built. No Python command is named here. See `languages.md` for what is missing.

## Java

Run from the repository root. Each command runs under `ocx exec --`, which supplies the tools and the JDKs.

```sh
# SDK-WRAP-01 (signal only; the clause itself is a review)
ocx exec -- task lint:wrap
ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.handshape.HandSourceScanTest
# SDK-GEN-01
ocx exec -- task sdkgen:check
# SDK-DEC-01
ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.ConformanceTest
ocx exec -- task sdkgen:corpus-check
# SDK-SPAWN-01
ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.SpawnConformanceTest
# SDK-VER-01
ocx exec -- task test:integration    # runs once per binding of ocx.toml; the older binding must be refused
# SDK-SURF-01
ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.SessionTest.sessionNamesArePublicEnvVars
ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.provision.ProvisionParityTest
# SDK-PROV-01
ocx exec -- task gradle:run -- :ocx-sdk:test --tests 'sh.ocx.sdk.provision.*'
ocx exec -- task lint:knobs
# SDK-ERR-01
ocx exec -- task lint:err
ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.ErrorFamilyTest
# SDK-RETRY-01
ocx exec -- task gradle:run -- :ocx-sdk:test --tests sh.ocx.sdk.retry.RetryPolicyTest
# SDK-IDIOM-01
ocx exec -- task gradle:run -- verifyNoRuntimeDependencies
# SDK-API-01
ocx exec -- task gradle:run -- apiCompat japicmpSelfTest
ocx exec -- task sdkgen:additive-proof
```

Reading the output:

- `lint:wrap` is advisory. It prints each `MessageDigest` or `HexFormat` line of the generated tree and never fails. `HandSourceScanTest` checks the calls and imports of the hand packages.
- `lint:err` prints a path and line for each `getMessage` or `getLocalizedMessage` call in the hand-written sources, and fails on any. No output means the clause holds.
- `lint:knobs` always checks the vendored knob files against their recorded digests. It skips the comparison with `www-setup` when that checkout is absent, and prints one line. That skip is not a pass.
- `apiCompat` prints a `SKIPPED` line while `ocx-sdk.api-baseline` is empty. That is a gap, not a pass. `japicmpSelfTest` still runs.
- A `--tests` filter that selects no test is a failure, not a pass.
- `ocx exec -- task ci:lint` and `ocx exec -- task ci:test` run most of these checks in the gate order.
