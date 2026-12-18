# ocx-sdk-java

The Java SDK for `ocx`. The artifact `sh.ocx:ocx-sdk` wraps the `ocx` command line as typed calls. JVM programs that drive `ocx` use it.

## Purpose

Publish `ocx-sdk` to Maven Central as a library, plus a Gradle plugin in `ocx-gradle-plugin/`. Most of the API is generated from the `ocx` contract. A hand-written layer adds retry and cancellation. The repository is built to the SDK family contract in `.claude/rules/ocx-sdk.md`.

## Setup

```sh
ocx exec -- task setup
```

Pulls the default group of `ocx.toml` (other groups install on first use), installs the grim client directories and arms the git hooks. Re-running it is a no-op. Without `ocx`, install it first: see the [ocx install page](https://ocx.sh).

## Verify

```sh
ocx exec -- task verify
```

The gate `verify-basic` runs, in its order: `ci:lint`, `lock:check`, `baseline:check`, `secrets`, `workflows:lint`, `ci:test`, `ci:docs`. JUnit reports land in `target/reports/junit/`.

Tasks in `taskfile.yml` and `taskfiles/`:

- `ci:lint`: `scripts:test`, `scripts:records`, `scripts:structure`, `gradle:wrapper-check`, Gradle `lint` on JDK 25, then `sdkgen:check`, `sdkgen:corpus-check`, `lint:wrap`, `publish:check-metadata`, `sdkgen:additive-proof`, `lint:knobs`, `lint:err`, `plugin:matrix-check` and `plugin:check-publication`. The Gradle `lint` task carries `spotbugsMain` over the three hand packages, `apiCompat` and `japicmpSelfTest`.
- `ci:test`: `test:basic`, then `test:integration`, which runs the hand-layer tiers, then `plugin:functional`; JUnit XML to `target/reports/junit/`.
- `ci:build`: Gradle `assemble`.
- `ci:docs`: `docs:check`; the Lighthouse budget does not apply here.
- `ci:deep`: nightly `verify-deep` tier: `gradle:test-deep`, `test:integration`, `plugin:functional-deep`, the JUnit collection, then `gates:prove`.
- `setup`: pulls the default group, installs the grim client files and arms the hooks.
- `hooks:install`: installs the prek pre-commit and commit-msg hooks.
- `lock:check`: fails when `ocx.lock` or `grimoire.lock` is stale.
- `grim:check`: fails on a `grimoire.toml` and `grimoire.lock` mismatch.
- `secrets`: scans the history with gitleaks.
- `baseline:check`: fails on a hand-edited template file or a broken baseline contract.
- `release:prepare`: prepares a release; never tags or pushes.
- `release:bump-files`: writes `VERSION` into `gradle.properties` for `release:prepare`.
- `release:validate`: checks the CHANGELOG heading and the API baselines for `VERSION`.
- `release:check-tag`: checks `VERSION` against `gradle.properties` and the tag; `DRY_RUN=true` turns an absent tag into a notice.
- `release:check-bundle`: publishes unsigned to the staging repository and checks the bundle; needs no key and no gpg.
- `release:dry-run`: signs with a throwaway key, checks the bundle and compares a second build; Linux only.
- `release:verify`: the PR gate plus the signed dry run.
- `release:bundle`: publishes signed to the staging repository and packs the bundle; needs the three signing variables.
- `release:publish-central`: uploads the bundle to the Central Portal; `release.yml` only.
- `release:publish-plugin`: publishes the plugin to the Gradle Plugin Portal, after Central is live.
- `copier:update`: updates the repo to a newer baseline.
- `gradle:run`: runs Gradle on the JDKs of `ocx.toml` (`task gradle:run -- <gradle args>`), for example `spotbugsMain` or `japicmpSelfTest`.
- `gradle:format`: applies the formatter (`spotlessApply`).
- `gradle:lock`: regenerates the lockfiles and `gradle/verification-metadata.xml`; review the diff by hand.
- `gradle:wrapper-check`: fails unless the wrapper pins a checksum and the jar matches.
- `gradle:test-deep`: `testDeep` on all five JDK legs.
- `scripts:test`: unit tests of the gate scripts in `scripts/tests/`.
- `scripts:records`: fails unless the tested `ocx` version and generator records agree.
- `scripts:structure`: fails on a layout rule a file read proves, such as the `gradle.properties` keys and one `-Werror` home.
- `sdkgen:generate`: regenerates `ocx-sdk/src/generated/java` from the generator the `ocx-sdk.sdkgen` record names.
- `sdkgen:check`: regenerates into an empty directory and fails on any difference from the committed generated tree.
- `sdkgen:corpus-check`: compares the vendored corpus and contract documents with their `PROVENANCE` and the generator corpus.
- `sdkgen:additive-proof`: proves an additive contract change regenerates to a non-breaking release and a breaking one is caught.
- `lint:wrap`: advisory grep for OCX logic (`MessageDigest`, `HexFormat`) in the generated tree; a hit is printed and never fails.
- `publish:check-metadata`: publishes to a temporary Maven local repository and checks the POM and the Gradle module metadata.
- `test:basic`: unit tests on JDK 25 and 17 plus the coverage gate.
- `lint:knobs`: always checks the vendored knob files against `PROVENANCE`, and compares the knob rows with the installer sources of `www-setup` (`WWW_SETUP_DIR`, default `../www-setup`); that comparison skips with one line when the directory is absent.
- `lint:err`: fails on a `getMessage()` or `getLocalizedMessage()` call in the hand-written main sources (SDK-ERR-01).
- `test:integration`: runs `:ocx-sdk:realBinaryTest`, `provisionTest` and `integrationTest` once per `ocx.sh/ocx/cli` binding of the `test` group, then `consumerTest` of `ocx-sdk-consumers`; no registry is needed. These tiers are not attached to Gradle `check`, because only this task resolves the binding binaries.
- `test:binary`: prints the absolute path of a binding's binary (`task test:binary BINDING=ocx`).
- `gates:prove`: plants one violation per gate in a scratch copy and fails unless each is caught, among them a second runtime dependency of `:ocx-gradle-plugin` and a matrix row above a JDK maximum (Linux only).
- `test:windows`: the scripts tests on the Windows host from WSL, staged under `OCX_WINTEST_DIR`; skips when it is unset.
- `plugin:matrix-check`: fails unless `ocx-gradle-plugin/gradle-matrix.json` is sound (JDK maxima, the floor, the current Gradle is the wrapper, the rows) and the fixture locks agree with `ocx.lock`; reads no network.
- `plugin:matrix-refresh`: rewrites `gradle-matrix.json` from the Gradle version service and the compatibility pages; needs the network.
- `plugin:dists`: downloads the Gradle zips of one OS and tier into `build/gradle-dists`, sha256 checked (`task plugin:dists OS=linux TIER=basic`).
- `plugin:warm`: pulls the `jq` and `task` packages of the fixtures into the plugin store, by the digests of `ocx.lock`.
- `plugin:functional`: basic tier of the plugin functional tests, one Gradle run per matrix row (`task plugin:functional -- --rows current`).
- `plugin:functional-deep`: deep tier for the host OS, one Gradle run per row.
- `plugin:check-publication`: publishes the plugin to a test repository and checks the JDK, the markers and the dependencies of the published metadata.
- `docs:check`: docs-quality scripts, then markdownlint, over `README.md` and `CHANGELOG.md`.

## Release

`.github/workflows/release.yml` is repo-owned, started by hand from `main`, and `RELEASING.md` is its runbook. Five scripts do the work: `version_gate.py` (version and tag checks), `release_build.py` (the staged builds and the dry run), `central_bundle.py` (the bundle and its checks), `central_upload.py` (the only Portal client) and `repro_check.py` (the second-build comparison). The dispatch inputs are `version`, `dry_run` and `publishing_type`. The environment `maven-central` holds `CENTRAL_PORTAL_USERNAME` and `CENTRAL_PORTAL_PASSWORD`, read only by `release:publish-central`, and `SIGNING_KEY`, `SIGNING_KEY_ID` and `SIGNING_KEY_PASSWORD`, read only by `release:bundle`. The environment `gradle-plugin-portal` holds `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`, read only by `release:publish-plugin`. The dry run sets `OCX_RELEASE_DRY_RUN`, which makes `central_upload.py` refuse. `.github/CODEOWNERS` lists the workflow, the taskfile, the scripts and `RELEASING.md`.

## Generated layer

`ocx-sdk/src/generated/java` is generated by `ocx-sdkgen` and committed. Never edit it by hand (SDK-GEN-01): run `ocx exec -- task sdkgen:generate`, and `sdkgen:check` fails on any difference. A defect in the generated code is fixed in the generator.

Two variables point the gates at a local build:

- `SDKGEN_SOURCE`: path of a built `ocx-sdkgen`; `sdkgen:generate` uses it instead of the recorded generator package.
- `SDKGEN_CORPUS`: path of the generator's conformance corpus; the build reads it instead of the vendored copy, and `sdkgen:corpus-check` compares the vendored copy with it.

Rule G: Spotless, Checkstyle and JaCoCo skip the generated tree, and `sdkgen:check` guards its bytes. javac `-Werror`, Error Prone, NullAway and javadoc doclint still cover it, with no suppression.

## Gradle plugin tests

The plugin tests run through TestKit, once per row of `ocx-gradle-plugin/gradle-matrix.json`. Three scripts own the work:

- `scripts/plugin_matrix.py`: checks the matrix, prints its rows, fetches the Gradle zips by sha256 and refreshes the file.
- `scripts/plugin_fixtures.py`: warms the fixture tools, checks the fixture locks and starts the local `registry:2`.
- `scripts/plugin_run.py`: runs one Gradle build per row and collects the JUnit files into `target/reports/junit/plugin-*.xml`.

On Linux the tests need docker for the registry fixture; without it the registry tests print one skip line, and under `CI` a missing docker fails the run. The first run pulls Gradle zips and fixture packages from the network.

Gradle properties set by `plugin_run.py`: `ocx.plugin.jdk`, `ocx.plugin.gradle`, `ocx.plugin.dist`, `ocx.plugin.tier` and `ocx.plugin.tags`. The key `ocx-gradle-plugin.api-baseline` of `gradle.properties` is empty until the first release, so `apiCompat` prints a `SKIPPED` line for the plugin.

Environment variables of the driver: `OCX_SDK_TEST_BINARY` (the accepted binary), `OCX_SDK_TEST_PREVIOUS_BINARY` (the refused one), `OCX_SDK_TEST_OCX_HOME` (the warm store), `OCX_SDK_TEST_REGISTRY` (the local registry) and `OCX_PLUGIN_HOME` (overrides `build/plugin-ocx-home`, a short path on Windows).

Rule G holds for the plugin too: a defect in `ocx-sdk` or its generated tree is fixed in the library or the generator. The plugin never works around it.

## JDKs

`scripts/gradle_run.py` is the single entry point to Gradle. The five JDK packages of the `test` group cannot compose in one `ocx` environment (exit 65, `dependency_conflict`). The script runs `ocx --format json package env <ref>` once per requested leg and reads the `JAVA_HOME` row. It exports `JDK_TEMURIN_17`, `JDK_TEMURIN_21`, `JDK_TEMURIN_25`, `JDK_TEMURIN_26` and `JDK_CORRETTO_21`, and sets `JAVA_HOME` to Temurin 25 for Gradle itself. `gradle.properties` lists the variables in `org.gradle.java.installations.fromEnv` and turns auto-detect and auto-download off. `--legs 25` (the default) pulls only Temurin 25. A leg with no build for the platform prints `SKIPPED`. The script computes no store path.

## Layout

- `ocx-sdk/` holds the SDK library: `src/main` and `src/test`. The hand-written layer lives in `sh.ocx.sdk.session`, `sh.ocx.sdk.retry` and `sh.ocx.sdk.provision`.
- `ocx-sdk-consumers/` holds caller samples in Java, Kotlin and Groovy that compile against the SDK jar; it is never published.
- `ocx-gradle-plugin/` holds the `sh.ocx` Gradle plugin.
- `build-logic/` holds the convention plugins shared by the builds. Changes need the owner's review (`.github/CODEOWNERS`).
- `config/` holds tool configuration such as `checkstyle/`.
- `gradle/` holds the wrapper and `verification-metadata.xml`. The lockfiles sit beside each build.
- `agentic/rules/` holds repo-local agent rules, the path sources in `grimoire.toml`. `java-library.md` lists where this library deviates from the house rules.
- `scripts/` holds the helper scripts such as `gradle_run.py`, with tests in `scripts/tests/`.
- `taskfiles/` holds the task definitions included by `taskfile.yml`.
- `.agents/` holds plans, ADRs and agent memory.

## Baseline

This repo follows the [ocx-sh/conventions](https://github.com/ocx-sh/conventions) baseline, rendered by copier (`.copier-answers.yml`).
Template-owned files (`taskfiles/baseline.taskfile.yml`, `.pre-commit-config.yaml`, `cliff.toml`, `renovate.json`, `CLAUDE.md`, `.github/workflows/verify-*.yml`, ...) must never be hand-edited: change ocx-sh/conventions, then run `ocx exec -- task copier:update`. `task baseline:check` fails on drift.
