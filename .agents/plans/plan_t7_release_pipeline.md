# Plan: T7 The release pipeline, the dry run and the deep matrix

## Status

- State:   review
- Tier:    xhigh
- Tier-grammar: 5
- Updated: 2026-12-18
- Next:    the closing review of the program (T9)
- Program: .agents/plans/program_java_sdk_bootstrap.md · Track: T7
- Feature-branch: hex/plan-t7-release-pipeline

---

## Overview

**Status:** Draft
**Author:** hex-plan planning worker
**Date:** 2026-12-18
**Issue/Ticket:** N/A (track T7 of the program plan)
**Related PRD:** N/A
**Related ADR:** None for this track. The mandate [java-sdk-bootstrap.md](../discussions/java-sdk-bootstrap.md) (Requirements 12, 15 and 17, the Decisions on publishing, the Verification line on the release dry run) and the `jvm-release` runbook (`.claude/skills/jvm-release/SKILL.md`) are the design record. The public API this track publishes is [adr_0001_generated_java_layer.md](../adrs/adr_0001_generated_java_layer.md), [adr_0002_library_hand_layer.md](../adrs/adr_0002_library_hand_layer.md) and [adr_0003_gradle_plugin.md](../adrs/adr_0003_gradle_plugin.md).
**Related Spec:** N/A

Scope: this repository only, `ocx-sh/ocx-sdk-java`. T7 runs after T5 has landed, so both modules exist, T3 has wired `publish:check-metadata` and `apiCompat`, and T5 has wired the plugin test repository and the Gradle matrix. T7 is independent of T6. Reversibility: two-way. Nothing is published, signed with a real key, tagged or uploaded by this track; no namespace, signing key or Portal key exists yet.

Path shorthand used below: `BL` is `build-logic/src/main/kotlin`. `S` is `scripts`. `ST` is `scripts/tests`.

## Objective

Make the release pipeline complete, so that the owner's credentials are the only thing missing, and prove it without publishing. "Done" is:

1. `ocx exec -- task verify` green, with the new publication gate inside `ci:lint`.
2. `ocx exec -- task release:dry-run` green on Linux: it builds the jars, sources, javadoc, POM metadata, Gradle Module Metadata and the plugin marker of both modules into a local staging repository, signs every file with a throwaway key generated in the job, packs the Central Portal bundle, validates it against the Portal's requirements (required POM fields, the per-file set, checksums, signatures, reproducible archives), and stops before any upload.
3. `.github/workflows/release.yml` takes `version` and `dry_run`, passes `task workflows:lint` (actionlint and zizmor), and reads a secret only in a publish job behind `dry_run` and a protected environment.
4. `ocx exec -- task ci:deep` is complete (library legs, plugin Gradle matrix, the release dry run, `gates:prove`) and green on this machine. The orchestrator then dispatches `verify-deep` on the three operating systems and records the run URL; a red leg is fixed in this track.
5. `RELEASING.md` tells the owner each credential and where it goes.

## Scope

### In Scope

- The publishing convention plugin `ocx.publishing` in `build-logic`, applied to `:ocx-sdk` and `:ocx-gradle-plugin`: complete POM metadata on every publication (library, plugin, plugin marker), sources and javadoc jars, reproducible archive settings, signing wired and inert without a key, a local staging repository, and the binary-compatibility gate ordered before every publish task.
- The Plugin Portal block of the plugin module (`com.gradle.plugin-publish`, website, vcsUrl, metadata check) and the `compatibility` declaration that T5 handed over.
- `scripts/central_bundle.py` (pack and validate the Central bundle), `scripts/central_upload.py` (the Portal Publisher API client), `scripts/version_gate.py` (tag, version and baseline gate; the `release:prepare` hooks), `scripts/release_build.py` (check, bundle and dry-run drivers) and `scripts/repro_check.py`, each with unit tests.
- `taskfiles/release.taskfile.yml`, the wiring of the new gate into `ci:lint`, `release:verify`, `ci:deep` and the gate proofs.
- `.github/workflows/release.yml` and `RELEASING.md`.
- `AGENTS.md`, `README.md`, `CHANGELOG.md` rows and the deviation rows of `agentic/rules/java-library.md` with their grim copies.

### Out of Scope

- Publishing, tagging, creating GitHub environments or secrets, creating the Maven Central namespace, the signing key or the Plugin Portal key: owner acts, listed at the end.
- Template-owned files (`verify-basic.yml`, `verify-deep.yml`, `deploy-site.yml`, `taskfiles/baseline.taskfile.yml`, `cliff.toml`, `renovate.json`): never hand-edited. A need there is a hand-off to the orchestrator.
- The Gradle matrix itself and `plugin:functional-deep` (T5), `publish:check-metadata` and `apiCompat` (T3, T4). T7 orders and reuses them.
- Sigstore bundles and build-provenance attestations (GRADLE-PUB-17, GRADLE-PUB-18): ahead of the ecosystem, absence is no failure. Named as a deviation row.
- A Maven consumability probe (GRADLE-PUB-13): the `ocx.sh` catalog has no Maven package. Named as a deviation row; C-512 checks the POM against the module metadata in its place.
- The GitHub release page and its notes. The changelog comes from `cliff.toml` through `release:prepare`.
- The documentation site and the guides (T6).

## Research

**Research artifact:** N/A (the `jvm-release` skill, `.claude/skills/gradle-build-reference/publishing.md` and `plugin-authoring.md`, the Rust SDK's `release.yml` and `taskfiles/release.taskfile.yml`, and the conventions template were read at plan time).

Facts the plan rests on:

- The Rust SDK's `release.yml` is repo-owned. The conventions template renders only `verify-basic.yml`, `verify-deep.yml`, `claude.yml`, `issues.yml`, `deploy-site.yml` and, when `repo_workflows` is true, `basic-repo.yml` and `deep-repo.yml`. This repository's `.copier-answers.yml` has `repo_workflows: false`, and `baseline:check` does not know a `release.yml`. So `.github/workflows/release.yml` is repo-owned here and must pass `task workflows:lint` with SHA-pinned actions.
- The Rust shape to mirror: a dispatch-only workflow with `version` and `dry_run` inputs, `permissions: {}`, a `verify` job with no secrets, a `publish` job with `environment`, `if: ... && !inputs.dry_run`, and a version-and-tag check before any build. The version bump and validation hooks live in `taskfiles/release.taskfile.yml` (`bump-files`, `validate`, `verify`), which the baseline `release:prepare` calls by name.
- `baseline.taskfile.yml` already defines `release:prepare`, `release:run` and `release:apply`. A repo-owned `release` namespace must not define `prepare`, `run`, `apply` or `gate`.
- `ocx.toml` has no GnuPG, Maven or Gradle package; the catalog holds none either. The dry run therefore needs `gpg` on the PATH (preinstalled on `ubuntu-latest`, present on a developer machine) and fails with one line when it is absent. It runs on Linux only, like `gates:prove`.
- Gradle's `maven-publish` writes `.md5`, `.sha1`, `.sha256` and `.sha512` for every published file, signature files included, and the `signing` plugin skips its tasks when no signatory exists and `required` is false. The Central Portal requires `.asc`, `.md5` and `.sha1` per deployed file; `.sha256` and `.sha512` are accepted.
- The Portal's Publisher API is `POST /api/v1/publisher/upload` (multipart field `bundle`, query `name` and `publishingType`) and `POST /api/v1/publisher/status?id=`, with a `deploymentState` of `PENDING`, `VALIDATING`, `VALIDATED`, `PUBLISHING`, `PUBLISHED` or `FAILED`, and a bearer token that is the base64 of `username:password`. Step P2.1 re-reads the Portal pages and records the date; the plan does not rely on memory.

## Technical Approach

### Architecture Changes

```
gradle.properties version  -- tag gate (version_gate.py) --> release.yml `verify` job
                                                               task release:verify = task verify + release:dry-run
:ocx-sdk / :ocx-gradle-plugin  (ocx.publishing: POM, sources, javadoc, reproducible, signing inert)
        |  publishToStaging (after apiCompat)
        v
build/central-staging/  (Maven layout; library, plugin, marker; checksums; .asc when keyed)
        |  central_bundle.py pack            central_bundle.py check (POM, file set, checksums, signatures)
        v
build/central-bundle/ocx-sdk-<version>-central-bundle.zip
        |  real run only: release.yml `publish-central` (environment maven-central)
        |    step 1 release:bundle   (signing key in this step's env only)
        |    step 2 release:publish-central  (Portal token in this step's env only; central_upload.py)
        v
Central Portal  --> PUBLISHED        then `publish-plugin-portal` (environment gradle-plugin-portal): publishPlugins
```

The dry run is the real run with three differences: the key is generated in the job, nothing reads a secret, and `central_upload.py` is never called (and refuses when `OCX_RELEASE_DRY_RUN=1`). The bundle that is validated is the bundle that would be uploaded.

### Key Decisions

| Decision | Rationale |
|----------|-----------|
| The upload is a 200-line stdlib client, `scripts/central_upload.py`, not `com.gradleup.nmcp` or the vanniktech plugin. This is the documented override of the pinned default of the `jvm-release` runbook (raw `maven-publish` plus a Publisher API polling step), recorded as one deviation row. | The bytes validated by the dry run are exactly the bytes uploaded. The Portal token never meets build code (the publish step runs a script, not Gradle). No new build-logic dependency, no lock churn. The three HTTP calls are testable against a fake Portal. The cost is that the client has never talked to the real Portal; open question 3 and the risks name it. |
| The staging repository is a file repository `build/central-staging`, filled by a root task `publishToStaging` that cleans it first and depends on `apiCompat` of both modules. | One directory is the unit of validation and of the zip. The compatibility gate runs before sign, checksum and upload (runbook step 3). |
| Signing is `signing { sign(publishing.publications) }` with `useInMemoryPgpKeys` fed by the Gradle properties `signingInMemoryKey`, `signingInMemoryKeyId` and `signingInMemoryKeyPassword`, and `isRequired` false until a key is present. | Runbook step 5: in memory, never `useGpgCmd`, every publication. With no key the build stays green and `release:check-bundle` can run in `ci:lint`; a bundle with no `.asc` cannot pass `check` unless `--allow-unsigned` is given, which only `check` mode passes. |
| `release.yml` has three jobs: `verify` (no secrets), `publish-central` (environment `maven-central`; signing key in step 1 env, Portal token in step 2 env) and `publish-plugin-portal` (environment `gradle-plugin-portal`, after `publish-central`). Both publish jobs have `if: github.ref == 'refs/heads/main' && !inputs.dry_run`; `publish-plugin-portal` also needs `inputs.publishing_type == 'AUTOMATIC'`, because the plugin depends on `sh.ocx:ocx-sdk` and must not reach the Plugin Portal before Central is live. After a `USER_MANAGED` release the owner publishes the deployment in the Portal and then runs `task release:publish-plugin` locally (RELEASING.md). | Secrets are read only behind the dry-run switch and a protected environment, and each only in the step that needs it. The Plugin Portal job runs `publishPlugins`, which is Gradle, so it gets its own environment and its own pair of secrets. |
| Central `publishingType` is a dispatch input `publishing_type` (`USER_MANAGED` or `AUTOMATIC`), default `USER_MANAGED`. `AUTOMATIC` waits for `PUBLISHED` and the job ends with the literal line `published` only then. `USER_MANAGED` ends with `validated, not published`, and the job summary says so in those words. The owner is told to use `USER_MANAGED` for the first release and `AUTOMATIC` from the second. | Central is immutable and the self-written client has never spoken to the real Portal, so the first deployment is inspected in the Portal before it goes live (runbook step 6 allows a job that stops at `VALIDATED` when its summary says so). Open question 3. |
| The tag gate is `task release:check-tag`, the first step of `verify`, before any build. It runs `version_gate.py tag` (version equals `gradle.properties`, tag `v<version>` points at the dispatched sha) and then `version_gate.py validate` (CHANGELOG heading, baselines below the version), as the Rust SDK's version step does. On a dry run an absent tag `v<version>` and a missing CHANGELOG heading are notices, an existing tag that points elsewhere is an error; a real run needs both. The workflow is dispatched from `main`, so `github.ref_name` is `main` and no ref-name check exists. | Runbook step 2. A dry run must be possible before the owner tags, and the orchestrator never tags. Open question 1. |
| `release:verify` is `:verify` plus `release:dry-run`, as in the Rust SDK. `ci:lint` runs only the unsigned `release:check-bundle`. | `release:prepare` calls `release:verify` as its last step. The signed dry run and the reproducibility build are minutes long and need `gpg`; they belong to the release gate and the deep tier, not to every pull request. |
| Reproducibility is proved by a second build of the tracked tree in a scratch copy at another path, with every mtime set to another instant, compared byte for byte with the dry run's own staging output (signatures excluded). | A rebuild in the same tree proves little: path and mtime are the usual leaks. One extra build keeps the cost near two builds. |
| The throwaway key is `rsa3072` with an empty passphrase, generated by `gpg --batch` into a temporary `GNUPGHOME`, deleted in a `finally`, and never written under the repository. | Gradle's signing uses BouncyCastle, which reads RSA keys everywhere; the key is useless outside the run. |
| The `release` task namespace defines `bump-files`, `validate`, `check-tag`, `check-bundle`, `dry-run`, `verify`, `bundle`, `publish-central` and `publish-plugin`, and never `prepare`, `run`, `apply` or `gate`. | The baseline owns those four names; a collision would break `baseline:check`. |
| Version look-ups follow T1's rule: the newest release in `maven-metadata.xml` with no `-M`, `-RC`, `-alpha`, `-beta`, `-SNAPSHOT` or `-ea` qualifier, never the `<release>` tag, recorded in the commit body ending in "pre-release filtered". | GRADLE-DEP-18. The one new coordinate is `com.gradle.publish:plugin-publish-plugin`. |

## Constitution Deviations

None.

## Component Contracts

Contracts C-501 and up are this track's own. Every id appears in a pipeline's Scope cell and in at least one step's tests. `V` is the version under release.

Build side (the contract wave)

- **C-501** Publication metadata — the convention plugin `ocx.publishing` is applied to `:ocx-sdk` and `:ocx-gradle-plugin`. Every `MavenPublication` of both modules, the library `mavenJava`, the plugin's `pluginMaven` and its marker publication, carries `pom { name, description, url, licenses (Apache-2.0 with its URL), developers (id, name, url), scm (connection, developerConnection, url) }`, written once in the convention plugin, never per module. Check: `python3 scripts/gradle_run.py --legs 25 publishToStaging`, then `python3 scripts/central_bundle.py check build/central-staging --version <V> --allow-unsigned` reports no POM finding (the script lands in P1; until then the wave reads the three `.pom` files by eye and records the result in the commit body). Red: delete the `url` line in a scratch copy; the check names `url` and the coordinate.
- **C-502** Sources, javadoc and reproducible archives — both modules publish a `-sources.jar` and a `-javadoc.jar`; every archive task has `isPreserveFileTimestamps = false` and `isReproducibleFileOrder = true` and fixed file and directory modes; javadoc carries no generation timestamp. Check: `python3 scripts/release_build.py dry-run` (P4) passes the reproducibility stage. Red: set `isPreserveFileTimestamps = true` in a scratch copy; the stage names the differing archive.
- **C-503** Signing, wired and inert — `signing` signs every publication (`sign(publishing.publications)`), reads the three Gradle properties through `providers.gradleProperty`, never `useGpgCmd`, and is `isRequired = false` while no key is given. With no key `publishToStaging` produces no `.asc` and exits 0; with a key every deployed file, markers included, has an `.asc`. A key never reaches a log line. Check: the two runs of `publishToStaging` described, once with `ORG_GRADLE_PROJECT_signingInMemoryKey` from a throwaway key. Red: scope `sign(...)` to one publication in a scratch copy; the marker has no `.asc` and `check` names it.
- **C-504** Staging repository — a root task `publishToStaging` deletes `build/central-staging`, then publishes every publication of both modules to it in Maven layout, with `.module` files beside the POMs. The second run prints `Reusing configuration cache.` (GRADLE-PUB-08). No credentials block exists in any build file. Check: the run twice; `git ls-files ... | xargs grep -n -A 3 credentials` prints nothing.
- **C-525** Compatibility gate ordering — every publish task of both modules depends on that module's `apiCompat`, so the compatibility check runs before sign, checksum and upload. Check: `python3 scripts/gradle_run.py --legs 25 --dry-run publishToStaging` lists `:ocx-sdk:apiCompat` and `:ocx-gradle-plugin:apiCompat` before the first publish task of the module. Red: remove the `dependsOn` in a scratch copy; the dry-run listing shows the publish task first.
- **C-505** Plugin Portal block — `:ocx-gradle-plugin` applies `com.gradle.plugin-publish` (the version in `gradle/libs.versions.toml`), sets `gradlePlugin { website, vcsUrl }` and keeps the plugin's `displayName`, `description` and `tags`; it holds no key. `publishPlugins` reads `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`. GRADLE-PLUG-18 (MUST) wants `publishPlugins --validate-only` as the credential-free check: CW.2 runs `:ocx-gradle-plugin:publishPlugins --validate-only` without `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET` and records whether it works without them (network is allowed; the dry-run job has it). A task `verifyPortalMetadata` in the module, attached to `lint`, fails unless `website`, `vcsUrl`, `displayName`, `description` and `tags` are non-empty for every registered plugin. The `compatibility { features { configurationCache = true } }` declaration is added only if `.agents/plans/t5_generator_findings/p8.md` records S-312 green on 8.14.9 and 9.9.4; otherwise the step records that it waits. Check: `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:verifyPortalMetadata :ocx-gradle-plugin:validatePlugins` and, when CW.2 recorded it credential-free, `:ocx-gradle-plugin:publishPlugins --validate-only`. Red: blank `website` in a scratch copy; the task names it.
- **C-506** Script command lines and shared fixtures — the five scripts of this track exist as shells with the command lines below, exit status 0 clean, 1 findings, 2 usage, and the line `not implemented: P<n>` on stderr until their pipeline lands. `scripts/tests/central_fixture.py` builds a synthetic Central repository for a version (the three coordinates: `sh.ocx:ocx-sdk`, `sh.ocx:ocx-gradle-plugin`, marker `sh.ocx:sh.ocx.gradle.plugin`) with jars, sources, javadoc, POMs, `.module` files and all checksums, optionally signed with a throwaway key, plus mutators (`drop`, `corrupt`, `strip_pom_element`, `swap_signature`). Check: `python3 -m unittest scripts.tests.test_central_fixture`. Red: the mutator `drop` removes a named file and the test sees it gone.
  - `central_bundle.py pack <repo> --version V [--out FILE]` and `central_bundle.py check <repo-or-zip> --version V (--public-key FILE | --allow-unsigned) [--expect GROUP:ARTIFACT ...]`
  - `central_upload.py upload --bundle FILE --name NAME [--publishing-type AUTOMATIC|USER_MANAGED] [--base-url URL] [--poll-seconds N] [--timeout-seconds N]`, reading `CENTRAL_PORTAL_USERNAME` and `CENTRAL_PORTAL_PASSWORD`
  - `version_gate.py tag --version V [--sha SHA] [--dry-run]`, `version_gate.py validate --version V [--dry-run]`, `version_gate.py bump --version V`
  - `release_build.py check`, `release_build.py bundle`, `release_build.py dry-run`
  - `repro_check.py --against DIR` (compare a scratch build of the tracked tree with a staging directory)
- **C-507** Release task surface — `taskfiles/release.taskfile.yml`, included as `release:` in `taskfile.yml`, defines `bump-files`, `validate`, `check-tag`, `check-bundle`, `dry-run`, `verify`, `bundle`, `publish-central` and `publish-plugin`, each with a description, each body calling the scripts of C-506 through `{{.PYTHON}}`. `dry-run` has `platforms: [linux]` and prints `release:dry-run SKIPPED: the dry run needs gpg and runs on Linux only` elsewhere. `verify` runs `:verify` then `dry-run`. `check-tag` runs `version_gate.py tag` then `version_gate.py validate`, passing `--dry-run` to both when `DRY_RUN` is `true`. `publish-central` takes `VERSION` (required) and `PUBLISHING_TYPE` (default `USER_MANAGED`); `publish-central` and `publish-plugin` read their secrets from the environment and fail with one line naming the missing variable. `task --list-all` shows all nine; none of `prepare`, `run`, `apply`, `gate` is defined in the namespace. Check: `task --list-all` and `task baseline:check`. Red: add a task `release:gate` in a scratch copy; `baseline:check` or the surface test names it.

Validator, upload and gate (the pipelines)

- **C-508** File set — for every coordinate directory `<group path>/<artifact>/<V>/` of a repository or zip, `check` requires the POM and, for a jar-packaged coordinate, the jar, `-sources.jar`, `-javadoc.jar` and `.module`; a pom-packaged coordinate (the marker) needs only the POM. It requires the expected coordinates (default the three above), flags a file of another version, a `SNAPSHOT` version and any `maven-metadata.xml*` file, and prints one line per finding naming the file. Red scenarios: S-506.
- **C-509** POM rule — each POM parsed with namespaces: project-level `name`, `description` and `url` non-empty (the project `url`, not the `scm` one), at least one `licenses/license` with `name` and `url`, at least one `developers/developer` with an `id` or `name`, and `scm` with `connection`, `developerConnection` and `url`; groupId, artifactId and version equal the directory. Every finding names its scope: `project: missing url`, `license: missing url`, `developer: missing id or name`, `scm: missing url`, so a `url` finding of one scope cannot pass for another. Red scenarios: S-505, with the POM that has `scm/url` but no project `url`.
- **C-510** Checksums — every deployed file that is not itself a checksum has `.md5` and `.sha1`; `.sha256` and `.sha512` are checked when present; each stored digest equals the digest of the file. Red scenarios: S-508.
- **C-511** Signatures — every deployed file that is not a checksum or an `.asc` has an `.asc`; each `.asc` verifies with `gpg --verify` against the public key given by `--public-key` in a temporary keyring; `--allow-unsigned` skips the `.asc` expectation but still flags an `.asc` that does not verify. A signature of another key is a finding. Red scenarios: S-507, S-509.
- **C-512** Cross-checks — the dependencies of each jar-packaged POM equal the dependencies of the `apiElements` and `runtimeElements` variants of its `.module`; the marker POM has exactly one dependency, `sh.ocx:ocx-gradle-plugin:<V>`; the plugin POM lists `sh.ocx:ocx-sdk:<V>`. Red scenarios: S-517.
- **C-513** Pack — `pack` copies the files of one version, drops `maven-metadata.xml*`, refuses a repository that holds another version or an unexpected coordinate, and writes a zip whose entries are rooted at the group path (every entry starts with `sh/ocx/`, with no `build/` or staging prefix), sorted, deflated, stamped 2010-01-01 00:00:00 and mode 0644, so two packs of the same tree are byte-identical. The default output is `build/central-bundle/ocx-sdk-<V>-central-bundle.zip`. `check` accepts the zip and the directory and gives the same findings.
- **C-514** Portal client — `upload` posts the bundle once (never retried), then polls `status` until `PUBLISHED` (exit 0, last line `published`), `FAILED` (exit 1, the `errors` of the status document, one per line), a timeout (exit 1), or, for `USER_MANAGED`, `VALIDATED` (exit 0, last line `validated, not published`). A 401 or 403 on the upload exits 1 with one line that says the namespace or token is not verified and that retrying does not help. Polls retry on a connection error or a 5xx up to three times. The token, the username and the password never appear in output, an exception or `--help`. Only `https` base URLs are accepted, with the single exception of a loopback host for tests. The script refuses with exit 2 and `dry run: upload refused` when `OCX_RELEASE_DRY_RUN` is `1`. Red scenarios: S-511, S-512, S-513, S-514.
- **C-515** Version and tag gate — `tag` exits 1 unless `V` is `X.Y.Z` and `gradle.properties` carries `version=V`; with `--sha` it also compares `git rev-parse refs/tags/vV^{commit}` with the sha, an absent tag being an error without `--dry-run` and a notice with it. The workflow is dispatched from `main`, so the real gate is version equals `gradle.properties` plus the tag's commit equals the dispatched sha; there is no ref-name check. `validate` checks `V` against `gradle.properties` `version=`, that `CHANGELOG.md` has a `## [V]` heading (a notice with `--dry-run`, so the first rehearsal can run before `release:prepare` wrote it), and that `ocx-sdk.api-baseline` and `ocx-gradle-plugin.api-baseline` are empty or lower than `V` (a baseline equal to or above `V` is an error in both modes). `bump` rewrites only the `version=` line. Each error is one line naming the file and both values. Red scenarios: S-502, S-503, S-516, S-519.
- **C-516** Release hooks — `task release:bump-files VERSION=V` and `task release:validate VERSION=V` are what the baseline `release:prepare` calls; in a scratch copy `bump-files` changes only the `version=` line and `validate` fails on a stale value. `release:prepare` itself is not run by a builder (it needs `gh` and a green `verify-deep`) and never tags or pushes. Red scenarios: S-516.
- **C-517** Dry run and bundle drivers — `release_build.py check` publishes unsigned to staging and runs `check --allow-unsigned` (no `gpg`, no key). `bundle` requires `signingInMemoryKey`, `signingInMemoryKeyId` and `signingInMemoryKeyPassword` in the environment, refuses with one line naming the first missing one (missing means unset, never empty: the dry run's throwaway key has an empty passphrase and `signingInMemoryKeyPassword` is then the empty string, which must proceed), publishes to staging, imports the key into a temporary keyring, exports its public half, packs and runs `check --public-key`. `dry-run` refuses when any of `ORG_GRADLE_PROJECT_signing*`, `CENTRAL_PORTAL_*` or `GRADLE_PUBLISH_*` is set (one line naming it); generates the throwaway key; runs `bundle` with it; runs the plugin Portal check (`:ocx-gradle-plugin:verifyPortalMetadata`); runs `repro_check.py`; sets `OCX_RELEASE_DRY_RUN=1` for every child; imports nothing from `central_upload` and no `urllib.request` or `http.client`; deletes the keyring; and ends with `release dry run PASSED: validated locally, nothing was uploaded, nothing is published`. A failing stage prints `release dry run FAILED at <stage>` and exits 1. Red scenarios: S-504, S-514, S-521, S-522.
- **C-518** Reproducible archives — `repro_check.py` copies the files of `git ls-files --cached --others --exclude-standard` that exist on disk (the set of `scripts/structure_check.py`, so a dirty tree or a new untracked source file builds the same as the staging run) to a scratch directory with another name, sets every mtime to another instant, builds `publishToStaging` there with `--no-build-cache --no-configuration-cache` and no key, and compares every non-signature, non-checksum file with the staging directory it is given: equal sha256, and for a zip the first differing member named. Red scenarios: S-510.
- **C-519** Release workflow — `.github/workflows/release.yml`: `on: workflow_dispatch` with `version` (string, required), `dry_run` (boolean, required, default true) and `publishing_type` (choice `USER_MANAGED` or `AUTOMATIC`, default `USER_MANAGED`); `permissions: {}` at the top; `concurrency: release`; every `uses:` pinned to a 40-character SHA with a version comment; `verify` (`contents: read`, no `environment`, no secret) checks out with `fetch-depth: 0`, runs `task release:check-tag` first (tag and validate, so the CHANGELOG heading and baselines are gated as in the Rust workflow), then `task release:verify`, and writes a summary that says `dry run: validated locally, nothing uploaded, not published` when `dry_run` is true; `publish-central` and `publish-plugin-portal` each have `needs`, `environment`, `if: github.ref == 'refs/heads/main' && !inputs.dry_run` (the plugin job also `&& inputs.publishing_type == 'AUTOMATIC'`), pass `publishing_type` to `release:publish-central` through `env:`, use the same checkout and Setup action pins as `verify` and `groups: default,test` (the set `verify-deep` installs and where the dry run is proved to run), and are the only jobs that mention `secrets.`; the signing key appears only in the env of the step that runs `task release:bundle`, the Portal token only in the env of the step that runs `task release:publish-central`, the plugin keys only in the env of the step that runs `task release:publish-plugin`. `task workflows:lint` passes. Red scenarios: S-501, S-503, S-515.
- **C-520** Owner runbook — `RELEASING.md` (declared `runbook`) lists, in order: namespace verification of `sh.ocx` by a DNS TXT record on `ocx.sh`; the Portal account and user token (`CENTRAL_PORTAL_USERNAME`, `CENTRAL_PORTAL_PASSWORD`, environment `maven-central`); the signing key (generate, publish the public half to a keyserver, secrets `SIGNING_KEY`, `SIGNING_KEY_ID`, `SIGNING_KEY_PASSWORD`, environment `maven-central`); the Plugin Portal account and key (`GRADLE_PUBLISH_KEY`, `GRADLE_PUBLISH_SECRET`, environment `gradle-plugin-portal`); the two environments with required reviewers and the `main` branch rule; the Maven Central publisher-tier check; then the release steps (`release:prepare`, review, tag, dispatch with `dry_run` true, dispatch with `dry_run` false); and the step after the release (set both `api-baseline` keys to the released version). It also lists the one-time reading check of GRADLE-PLUG-19 (the plugin id `sh.ocx` is free on the Plugin Portal; the first publish enters manual review), the first-release path (`publishing_type` `USER_MANAGED`, inspect and publish the deployment in the Portal, then `task release:publish-plugin` locally with the plugin keys), the recovery rule (if `publish-plugin-portal` fails after Central is `PUBLISHED`, re-run the failed job and never re-dispatch, because Central is immutable), the two controls over code that holds secrets (CODEOWNERS review of `release.yml`, the release taskfile and the release scripts, plus the environment reviewers), and the residual gap that no step exercises a publish job before the first real run. The names equal the names in `release.yml` and `release.taskfile.yml`. Check: `P5`'s test compares the secret names in the workflow with the names in the runbook.

Integration

- **C-521** Task wiring — `ci:lint` runs `release:check-bundle` after its existing content (the check needs no key and no `gpg`); `release:verify` is `:verify` plus the dry run; `ci:deep` runs, in order, `gradle:test-deep`, T5's `plugin:functional-deep`, any T3 or T4 deep step they moved there, `release:dry-run` and `gates:prove`, with the JUnit collection deferred, and a test over the `ci:deep` block of `taskfile.yml` asserts the ordered presence of `gradle:test-deep`, `plugin:functional-deep`, `release:dry-run` and `gates:prove` and the deferred JUnit collection, so no step drops out unseen; `taskfile.yml` includes the namespace; `ST/test_task_surface.py` names every `release:` task. Check: `python3 -m unittest scripts.tests.test_task_surface scripts.tests.test_agents_md`. Red: rename `release:dry-run`; the surface test fails.
- **C-522** Deep tier proof — `ocx exec -- task ci:deep` exits 0 on this machine, and the orchestrator's dispatched `verify-deep` is green on `ubuntu-latest`, `macos-latest` and `windows-latest`, with the run URL recorded in `.agents/plans/t7_release_evidence.md`. On macOS and Windows the dry run prints its skip line.
- **C-523** Gate proofs — `scripts/gate_proof.py` gains two cases replayed in a scratch copy: a tag and version mismatch (`gradle.properties` `version=` changed; `version_gate.py validate --version 0.1.0` must exit 1 with the marker `gradle.properties has`) and a POM without its project `url` (the substitution replaces the one line `url.set(projectUrl)` of `ocx.publishing.gradle.kts`, which CW.1 keeps unique; `release_build.py check` must exit 1 with the marker `project: missing url`). The `tag` gate has its own named red in P3.1; it needs a git tag and is not replayed here. Check: `python3 -m unittest scripts.tests.test_gate_proof`; `ocx exec -- task gates:prove` exits 0 on Linux. Red: neutralise the `url` check in `central_bundle.py`; the proof fails naming the case.
- **C-524** Records — `AGENTS.md` lists each `release:` task and script with one line; `README.md` has a release row pointing at `RELEASING.md`; `CHANGELOG.md` has an Unreleased entry; `agentic/rules/java-library.md` has the deviation rows named in Notes, and `grimoire.lock` and the installed client copies follow (`task grim:check` and `task lock:check` green); `docs:check` covers `RELEASING.md`; `.github/CODEOWNERS` owns the release workflow, taskfile and scripts. Check: `python3 -m unittest scripts.tests.test_agents_md scripts.tests.test_deviation_rule scripts.tests.test_codeowners`; `ocx exec -- task verify` exits 0.

## User-Experience Scenarios

| ID | Action | Expected outcome | Error cases |
|---|---|---|---|
| S-501 | The owner dispatches `release.yml` with `dry_run` true on `main`. | `verify` runs the tag gate, `task verify` and the dry run; both publish jobs are skipped; the summary says nothing was uploaded and nothing is published. | A red `verify` fails the run; no publish job starts. |
| S-502 | The owner dispatches version 0.2.0 while `gradle.properties` says 0.1.0. | The tag gate fails in the first step with one line naming both values, before any build. | None. |
| S-503 | Dispatch with a real run (`dry_run` false) and no tag `v<V>`, or a tag on another commit. | The gate fails naming the tag and both commits. On a dry run an absent tag is a notice and a tag on another commit is still an error. | A malformed version (`1.2`) fails with the expected form. |
| S-504 | A developer runs `ocx exec -- task release:dry-run` on Linux. | A throwaway key is made, both modules publish to staging, the bundle is packed and validated, the plugin metadata and the reproducibility build pass, and the last line says PASSED, nothing uploaded. | Any stage failing prints `FAILED at <stage>` and the findings; `gpg` missing fails with one line. |
| S-505 | A POM lacks its project `url`, `licenses`, `developers` or `scm` field. | `check` prints `project: missing url` (or the scoped field) and the coordinate; exit 1. | A POM whose only `url` sits inside `scm` still fails. |
| S-506 | A jar coordinate lacks `-sources.jar`, `-javadoc.jar` or `.module`, or an expected coordinate is absent. | `check` names the missing file; exit 1. | The pom-only marker is not asked for jars. |
| S-507 | A deployed file has no `.asc`, or a signed run signed one publication only. | `check` names the file without a signature; exit 1. | `check --allow-unsigned` (the `ci:lint` mode) passes an unsigned tree but still fails an `.asc` that does not verify. |
| S-508 | A stored `.md5`, `.sha1`, `.sha256` or `.sha512` differs from the file. | `check` names the file and the algorithm; exit 1. | A missing `.md5` or `.sha1` is named too. |
| S-509 | An `.asc` was made by another key than the one given. | `check` names the file and says the signature does not verify; exit 1. | An unreadable public key file exits 2 with one line. |
| S-510 | A build embeds an mtime, a path or a javadoc timestamp. | `repro_check.py` names the archive and, for a zip, the first differing member; the dry run fails at stage `reproducible`. | A scratch build that fails to compile reports the Gradle exit. |
| S-511 | `central_upload.py upload` meets a 401 or 403. | One line: the namespace or the token is not verified, retrying does not help; exit 1; one POST was sent. | A connection error on the upload POST is also not retried. |
| S-512 | The Portal reports `FAILED`. | The `errors` of the status document are printed one per line; exit 1. | A status call that returns 5xx three times fails with the last status code. |
| S-513 | The Portal reports `PUBLISHED` (AUTOMATIC) or `VALIDATED` (USER_MANAGED). | Exit 0; the last line is `published` or `validated, not published`. | No terminal state before the timeout exits 1 naming the last state. |
| S-514 | `dry-run` is run with a real secret in the environment, or something calls `central_upload.py` during it. | The dry run refuses with one line naming the variable; the upload client refuses with `dry run: upload refused`; no network call is made. | None. |
| S-515 | A reviewer reads `release.yml`. | `secrets.` appears only in the two publish jobs, each only in the step that needs it; no `uses:` is unpinned; `permissions` is empty at the top. | An unpinned action or a secret outside a publish job fails the workflow test and `task workflows:lint`. |
| S-516 | The owner runs `task release:prepare`. | The baseline gate runs, `release:bump-files` changes the `version=` line, git-cliff writes the changelog, `release:validate` passes, `release:verify` passes, and nothing is tagged or pushed. | A stale `version=` fails `release:validate` with one line. |
| S-517 | The marker is absent, or its POM does not depend on the plugin, or a POM disagrees with its `.module`. | `check` names the coordinate and the difference; exit 1. | None. |
| S-518 | The orchestrator dispatches `verify-deep` on `main`. | The deep job is green on Linux, macOS and Windows; macOS and Windows print the dry-run skip line; the run URL is recorded. | A red leg is reproduced locally (Windows from WSL) and fixed in this track. |
| S-519 | `ocx-sdk.api-baseline` equals the version being released. | `validate` fails with one line naming the key. | An empty baseline passes; the loud `apiCompat` skip line still prints. |
| S-520 | The plugin module's `website` or `vcsUrl` is blank. | `verifyPortalMetadata` fails naming the property; `lint` is red. | None. |
| S-521 | `release_build.py bundle` runs without `signingInMemoryKey`. | One line naming the missing variable; exit 1; nothing is built. | A key with the wrong passphrase fails in the signing task with Gradle's message. |
| S-522 | `ocx exec -- task ci:lint` runs on a machine with no `gpg`. | `release:check-bundle` builds unsigned, validates and passes; no key is needed. | A POM defect fails it with the finding lines. |

## Interface changes

::::interface-change[T7 task names]{#ic-t7-tasks surface=repo-tasks kind=added compat=compatible}
| Task | Meaning |
|---|---|
| `release:check-tag`, `release:bump-files`, `release:validate` | `check-tag` runs the tag gate and `validate`; `bump-files` and `validate` are the two hooks `release:prepare` calls |
| `release:check-bundle` | Unsigned staging build and bundle validation; runs in `ci:lint` |
| `release:dry-run` | The full signed rehearsal with a throwaway key; Linux only; uploads nothing |
| `release:verify` | `verify` plus the dry run; the last step of `release:prepare` |
| `release:bundle`, `release:publish-central`, `release:publish-plugin` | The real run's three steps; used only by `release.yml` after the owner's credentials exist |

:::example[The dry run on Linux]{#ex-t7-dryrun mode=pseudo shape=cli}
```console
$ ocx exec -- task release:dry-run
release dry run: throwaway key made
release dry run: staging ok (3 coordinates, 21 files)
release dry run: bundle ok build/central-bundle/ocx-sdk-0.1.0-central-bundle.zip
release dry run: plugin portal metadata ok
release dry run: reproducible ok (2 jars, 2 sources, 2 javadoc, 3 poms, 2 module files)
release dry run PASSED: validated locally, nothing was uploaded, nothing is published
```
:::
::::

:::evidence[The task surface is checked by the surface test]{#ev-t7-tasks level=black-box source=planned result=not-run covers=ic-t7-tasks step=P6.1}
Test: task_list_all_names_every_t7_task
Step P6.1 extends `scripts/tests/test_task_surface.py` and `test_agents_md.py`.
:::

::::interface-change[T7 release workflow and environment]{#ic-t7-workflow surface=repo-config kind=added compat=compatible}
| Name | Where | Meaning |
|---|---|---|
| `version`, `dry_run`, `publishing_type` | `release.yml` dispatch inputs | The version to release (`X.Y.Z`, equal to `gradle.properties`), the rehearsal switch (default true) and the Central publishing type (default `USER_MANAGED`) |
| `CENTRAL_PORTAL_USERNAME`, `CENTRAL_PORTAL_PASSWORD` | secrets of the environment `maven-central` | The Portal user token; read only by `release:publish-central` |
| `SIGNING_KEY`, `SIGNING_KEY_ID`, `SIGNING_KEY_PASSWORD` | secrets of the environment `maven-central` | Mapped to `ORG_GRADLE_PROJECT_signingInMemoryKey`, `...KeyId` and `...KeyPassword`; read only by `release:bundle` |
| `GRADLE_PUBLISH_KEY`, `GRADLE_PUBLISH_SECRET` | secrets of the environment `gradle-plugin-portal` | Read only by `release:publish-plugin` |
| `OCX_RELEASE_DRY_RUN` | environment, set by the dry run | Makes `central_upload.py` refuse |

:::example[The two dispatches]{#ex-t7-dispatch mode=pseudo shape=cli}
```console
$ gh workflow run release.yml --ref main -f version=0.1.0 -f dry_run=true
$ gh workflow run release.yml --ref main -f version=0.1.0 -f dry_run=false -f publishing_type=USER_MANAGED   # the owner, after the credentials exist
```
:::
::::

:::evidence[The workflow shape is checked by a text test]{#ev-t7-workflow level=unit source=planned result=not-run covers=ic-t7-workflow step=P5.1}
Test: secrets_appear_only_in_publish_jobs_and_every_use_is_pinned
Step P5.1 writes the test over `release.yml` before the file exists.
:::

::::interface-change[T7 script command lines]{#ic-t7-scripts surface=repo-config kind=added compat=compatible}
| Script | Command line |
|---|---|
| `scripts/central_bundle.py` | `pack <repo> --version V`, `check <repo-or-zip> --version V (--public-key FILE or --allow-unsigned)` |
| `scripts/central_upload.py` | `upload --bundle FILE --name NAME [--publishing-type AUTOMATIC or USER_MANAGED]` |
| `scripts/version_gate.py` | `tag`, `validate`, `bump`, each with `--version V` |
| `scripts/release_build.py` | `check`, `bundle`, `dry-run` |
| `scripts/repro_check.py` | `--against <staging dir>` |

:::example[A finding of the validator]{#ex-t7-finding mode=pseudo shape=cli}
```console
$ python3 scripts/central_bundle.py check build/central-staging --version 0.1.0 --allow-unsigned
sh/ocx/ocx-sdk/0.1.0/ocx-sdk-0.1.0.pom: project: missing url
exit 1
```
:::
::::

:::evidence[The validator is checked by script tests over the shared fixture]{#ev-t7-scripts level=unit source=planned result=not-run covers=ic-t7-scripts step=P1.4}
Test: check_names_every_planted_defect_with_exit_1
Step P1.4 plants each defect of S-505 to S-509 and S-517 with the fixture mutators.
:::

:::not-verified{#nv-1}
- No step talks to the real Central Portal, the real Plugin Portal or a keyserver. The Portal API spellings in C-514 come from the published pages P2.1 reads, and the fake Portal is built from them; the first real use is the owner's.
- `publishPlugins --validate-only` may need a key; CW.2 records whether it works without `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`. If it does not, GRADLE-PLUG-18 gets a deviation row (P6.3) and the plugin Portal claim is "prepared, offline-checked" by `verifyPortalMetadata`, not "validated".
- No step runs a publish job of `release.yml` before the owner's first real run. The text test pins the checkout and Setup pins and the groups, and every task a publish job calls is one the dry run also runs, but the secret-to-environment mapping, the artifact upload and the job ordering are covered by the text test, actionlint and zizmor alone. RELEASING.md names this residual gap.
- Whether the Portal accepts a `maven-metadata.xml` in a bundle was not established at plan time; C-513 leaves it out and P1.1 re-reads the Portal's requirements page.
- The dry run is not run on macOS or Windows (C-507); the reproducibility of archives across operating systems is not proved.
- A release run of `release.yml` with `dry_run` true can only be dispatched after the file is on `main`; until then the workflow is proven by the text test, actionlint and zizmor alone.
- The deep tier on macOS and Windows runs only in the orchestrator's dispatch; locally only the Linux run and, if a Windows host is available, the scripts tests (`task test:windows`).
:::

## Parallelization

The contract wave runs first. P1, P2, P3 and P5 are disjoint script and workflow pipelines in wave 1, cut along the frozen command lines of C-506. P4 needs the validator's `check` and runs in wave 2. P6 owns every hub file and runs in wave 3. A pipeline never edits a contract-wave file outside its declared set, never a build file, lock file, `ocx.toml`, `gradle.properties`, taskfile, `AGENTS.md`, `README.md` or `CHANGELOG.md`, and never a template-owned file.

| Pipeline | Scope | Expected Files | Wave | Depends on | Marks | Status |
|----------|-------|----------------|------|------------|-------|--------|
| P1 | Covers C-508, C-509, C-510, C-511, C-512, C-513, S-505, S-506, S-507, S-508, S-509, S-517 | `scripts/central_bundle.py`, `scripts/tests/test_central_bundle.py` | 1 | — | | merged |
| P2 | Covers C-514, S-511, S-512, S-513 | `scripts/central_upload.py`, `scripts/tests/test_central_upload.py`, `scripts/tests/fake_portal.py` | 1 | — | | merged |
| P3 | Covers C-515, C-516, S-502, S-516, S-519 | `scripts/version_gate.py`, `scripts/tests/test_version_gate.py`, `scripts/tests/test_release_hooks.py` | 1 | — | | merged |
| P4 | Covers C-517, C-518, S-504, S-510, S-514, S-521, S-522 | `scripts/release_build.py`, `scripts/repro_check.py`, `scripts/tests/test_release_build.py`, `scripts/tests/test_repro_check.py` | 2 | P1 | hard | merged |
| P5 | Covers C-519, C-520, S-501, S-503, S-515 | `.github/workflows/release.yml`, `RELEASING.md`, `scripts/tests/test_release_workflow.py` | 1 | — | | merged |
| P6 | Covers C-501, C-502, C-503, C-504, C-505, C-506, C-507, C-521, C-522, C-523, C-524, C-525, S-501, S-504, S-518, S-520 | `taskfile.yml`, `taskfiles/release.taskfile.yml`, `taskfiles/docs.taskfile.yml`, `scripts/gate_proof.py`, `scripts/tests/test_gate_proof.py`, `scripts/tests/test_task_surface.py`, `scripts/tests/test_agents_md.py`, `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `grimoire.lock`, `.claude/rules/java-library.md`, `.opencode/rules/java-library.md`, `.github/CODEOWNERS`, `scripts/tests/test_codeowners.py`, `.agents/plans/t7_release_evidence.md` | 3 | P1, P2, P3, P4, P5 | | merged |

The contract wave builds C-501 to C-507 and C-525; P6 re-verifies them in its integration steps, which is why they sit in P6's Scope. `S-501` and `S-504` also appear in P6 because P6 runs the end-to-end dry run and the orchestrator dispatches the workflow.

```mermaid
graph TD
    accTitle: Pipeline waves of T7
    accDescr: The contract wave runs first. Pipelines P1, P2, P3 and P5 run in parallel in wave 1. P4 waits for the validator. P6 integrates in wave 3.
    CW["Contract wave CW: publishing convention, Plugin Portal block, script shells and fixtures, release taskfile"]
    subgraph W1["Wave 1 - parallel"]
        P1["P1 bundle validator and packer"]
        P2["P2 Portal upload client"]
        P3["P3 version and tag gate"]
        P5["P5 release workflow and runbook"]
    end
    subgraph W2["Wave 2"]
        P4["P4 dry run, bundle driver, reproducibility"]
    end
    subgraph W3["Wave 3"]
        P6["P6 integration"]
    end
    CW --> P1
    CW --> P2
    CW --> P3
    CW --> P5
    P1 --> P4
    P1 --> P6
    P2 --> P6
    P3 --> P6
    P4 --> P6
    P5 --> P6
```

**Critical path:** CW, P1, P4, P6. P4 holds the gpg key, the signed build and the second build, and P6 runs the whole dry run and the deep tier.

**Shippable after wave:** 2. After wave 1 the validator, the upload client, the gate and the workflow exist and are tested but the dry run is not composed; after wave 2 the dry run passes locally; P6 wires it into the gates and proves the deep tier.

## Implementation Steps

> **Contract-first TDD:** the contract wave commits the build wiring, the script shells and the shared fixtures that the pipelines need. Inside each step the work is Specify then Implement: write the tests the step covers from the contracts, watch the named red once, then implement. A step runs the tests it wrote or touched once, with the narrowest command, never `task verify`. Script tests: `python3 -m unittest scripts.tests.<module>`. Gradle: `python3 scripts/gradle_run.py --legs 25 <tasks>`. A "red proof" means: change one input or one expected value in a scratch copy, see the named failure, revert.
>
> **In every step:** no step pushes, opens a pull request, publishes, releases or tags, and none needs a secret. A builder never edits a template-owned file (`.github/workflows/verify-*.yml`, `taskfiles/baseline.taskfile.yml`, `cliff.toml`, `renovate.json`, `.pre-commit-config.yaml`, `CLAUDE.md`). A step that needs a hub file outside its set returns `infeasible`. Tests that need `gpg` use `unittest.skipUnless(shutil.which("gpg"))` and `skipIf` Windows, and one test asserts that the skip is the only reason a signature case does not run on Linux. A script written for the dry run never contacts a network host except Gradle's own dependency resolution.
>
> **Look-ups:** a builder reads the Central requirements and Publisher API pages named in each step with WebFetch, records the retrieval date in the script's docstring, and states in the commit body any difference from this plan.

### Contract wave

One serial chain, because the build wiring and the shells are the seams every pipeline needs.

- [ ] **CW.1 Publishing convention, staging repository, compatibility ordering**
  - Goal: both modules publish complete, signed-when-keyed, reproducible artifacts to one staging repository, and the compatibility gate runs before any publish task.
  - Files: `build-logic/src/main/kotlin/ocx.publishing.gradle.kts`, `ocx-sdk/build.gradle.kts`, `ocx-gradle-plugin/build.gradle.kts` (apply the convention only), `build.gradle.kts` (the `publishToStaging` task only)
  - Covers: C-501, C-502, C-503, C-504, C-525
  - Details: read `ocx-sdk/build.gradle.kts` (T3 added `maven-publish` and the `mavenJava` publication), `ocx.java-conventions`, `ocx.api-compat` and T5's `ocx.test-repo` as they stand, and keep `publishAllPublicationsToTestRepoRepository` and `publishPluginToTestRepo` working (T5's `PublicationTest` reads their output). The convention plugin applies `maven-publish` and `signing`, calls `java { withSourcesJar(); withJavadocJar() }` (reconcile with the sources and javadoc jars that `java-gradle-plugin` and, after CW.2, `com.gradle.plugin-publish` add, so each jar is produced once), configures `publishing.publications.withType<MavenPublication>().configureEach { pom { ... } }` so the marker publication is covered, adds a file repository named `staging` at `rootProject.layout.buildDirectory.dir("central-staging")`, wires signing as C-503 says, sets `isPreserveFileTimestamps = false` and `isReproducibleFileOrder = true` on every `AbstractArchiveTask` plus `-notimestamp` on javadoc, and makes every `PublishToMavenRepository` task `dependsOn(tasks.named("apiCompat"))` (C-525). POM values: name `OCX SDK` and `OCX Gradle plugin` per module, description, `url` `https://github.com/ocx-sh/ocx-sdk-java`, license `Apache-2.0` `https://www.apache.org/licenses/LICENSE-2.0.txt`, developer id `michael-herwig`, name from the maintainer record, url `https://github.com/michael-herwig` (open question 2 decides an email), scm `https://github.com/ocx-sh/ocx-sdk-java.git` and `scm:git:git://github.com/ocx-sh/ocx-sdk-java.git`, `scm:git:ssh://git@github.com/ocx-sh/ocx-sdk-java.git`. Write the project-level POM url as `url.set(projectUrl)` (a `val projectUrl` in the plugin) and keep that string unique in the file: license, developer and scm urls use other expressions, because the gate proof of P6.2 plants its defect on that one line. The root `publishToStaging` task is a `Delete` of the directory followed by both modules' `publishAllPublicationsToStagingRepository`, ordered with `mustRunAfter`. Credentials: none; no `useGpgCmd`; no `mavenLocal()`. Run the GRADLE-PUB greps of `publishing.md` over the new files.
  - Acceptance: `python3 scripts/gradle_run.py --legs 25 publishToStaging` exits 0 and `build/central-staging/sh/ocx/{ocx-sdk,ocx-gradle-plugin,sh.ocx.gradle.plugin}/<V>/` hold the POM, jar, sources, javadoc, `.module` (the marker only its POM) and four checksums each; a second run prints `Reusing configuration cache.`; the run with a throwaway key (generate one by hand with `gpg --batch`, never committed) adds `.asc` for every file; `--dry-run publishToStaging` lists `apiCompat` first. The three red proofs of C-501, C-503, C-525 are recorded in the commit body. `ocx exec -- task publish:check-metadata` (T3) stays green after the convention changes the POM and signing of `mavenJava`; C-512 supersedes it for the staged tree and does not duplicate it. `python3 scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:publishPluginToTestRepo :ocx-gradle-plugin:checkPublication` (T5) still exits 0.
- [ ] **CW.2 Plugin Portal block, plugin-publish pin and locks**
  - Goal: the plugin module is ready for `publishPlugins` and checks its own portal metadata offline.
  - Files: `ocx-gradle-plugin/build.gradle.kts`, `gradle/libs.versions.toml`, `ocx-gradle-plugin/gradle.lockfile`, `ocx-gradle-plugin/buildscript-gradle.lockfile`, `ocx-sdk/gradle.lockfile`, `gradle.lockfile`, `buildscript-gradle.lockfile`, `build-logic/gradle.lockfile`, `build-logic/buildscript-gradle.lockfile`, `settings-gradle.lockfile`, `gradle/verification-metadata.xml`, `gradle/verification-keyring.keys`, `.agents/plans/t7_release_evidence.md`
  - Covers: C-505
  - Details: look up the newest release of `com.gradle.publish:plugin-publish-plugin` with the pre-release rule of Key Decisions and add `plugin-publish` to the catalog `[plugins]`. Apply it in the plugin module with `alias(...)`. Replace the T5 placeholders: `gradlePlugin { website = "https://github.com/ocx-sh/ocx-sdk-java"; vcsUrl = "https://github.com/ocx-sh/ocx-sdk-java.git" }`, keep the registered plugin's `id`, `displayName`, `description` and `tags`. Add the task `verifyPortalMetadata` (a typed task over lazy string providers, configuration-cache safe like `VerifyNoRuntimeDependencies`) and attach it to `lint`. Read `.agents/plans/t5_generator_findings/p8.md`: when it records S-312 green on 8.14.9 and 9.9.4, add the `compatibility { features { configurationCache = true } }` declaration (confirm the spelling in the plugin's documentation at the pinned version) and say so in the commit body, otherwise write one line in `.agents/plans/t7_release_evidence.md` saying the declaration waits. Run `:ocx-gradle-plugin:publishPlugins --validate-only` once with `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET` unset (network allowed) and record in the same file whether it works without them. If it needs a key, record that and P6.3 adds a GRADLE-PLUG-18 deviation row. Regenerate locks and verification metadata with `ocx exec -- task gradle:lock` and review the diff by hand (the files are in `.github/CODEOWNERS`); the commit body names every new coordinate.
  - Acceptance: `python3 scripts/gradle_run.py --legs all :ocx-gradle-plugin:verifyPortalMetadata :ocx-gradle-plugin:validatePlugins :ocx-gradle-plugin:verifyNoRuntimeDependencies` exits 0, `ocx exec -- task lock:check` is green, and `task gradle:lock` leaves no further diff. Red: blank `website` in a scratch copy; `verifyPortalMetadata` names it. The default build still lists no runtime dependency of the plugin.
- [ ] **CW.3 Script shells and the shared fixture builder**
  - Goal: the five scripts exist with frozen command lines, and every pipeline shares one synthetic Central repository builder.
  - Files: `scripts/central_bundle.py`, `scripts/central_upload.py`, `scripts/version_gate.py`, `scripts/release_build.py`, `scripts/repro_check.py`, `scripts/tests/central_fixture.py`, `scripts/tests/test_central_fixture.py`
  - Covers: C-506
  - Details: each shell has a module docstring with its contract (copy C-506 and the contract that its pipeline delivers), an `argparse` command line exactly as C-506 lists, pure helper signatures with `raise NotImplementedError("not implemented: P<n>")` bodies, and a `main()` that prints `not implemented: P<n>` to stderr and returns 1. `central_fixture.py` is complete: `build_repo(root, version, signer=None)` writes the three coordinates with believable POMs (project `url`, `licenses`, `developers`, `scm`), a `.module` file whose `apiElements` and `runtimeElements` dependencies match the POM, small zip archives for the jars, all four checksums, and, when `signer` (a `Signer` that wraps a temporary `GNUPGHOME` and a throwaway key, created by `gpg --batch`) is given, an `.asc` and its checksums for each file; mutators `drop(path)`, `corrupt(path)`, `strip_pom_element(path, element)`, `swap_signature(path, signer2)`, `add_file(path)`. The `Signer` is skipped, not faked, when `gpg` is absent.
  - Acceptance: `python3 -m unittest scripts.tests.test_central_fixture` exits 0 (signer tests skipped only when `gpg` is absent); each shell run with `--help` exits 0 and with a real command exits 1 printing `not implemented: P<n>`; `python3 -m py_compile` of the five scripts exits 0. Red: the test that `drop` removes the named file fails when `drop` is a no-op.
- [ ] **CW.4 Release taskfile**
  - Goal: the nine `release:` tasks exist, with bodies that call the scripts, so the workflow and the pipelines can name them.
  - Files: `taskfiles/release.taskfile.yml`, `taskfile.yml` (add the include only)
  - Covers: C-507
  - Details: copy the shape of `../ocx-sdk-rust/taskfiles/release.taskfile.yml`; bodies call `{{.PYTHON}} scripts/<script>.py ...` as C-507 says. `dry-run` has `platforms: [linux]` and a darwin and windows entry that echoes the skip line (the shape of `gates:prove`). `verify` is `- task: :verify` then `- task: dry-run`. `publish-central` runs `central_upload.py upload --bundle build/central-bundle/ocx-sdk-{{.VERSION}}-central-bundle.zip --name ocx-sdk-{{.VERSION}} --publishing-type {{.PUBLISHING_TYPE}}`, requires `VERSION` and defaults `PUBLISHING_TYPE` to `USER_MANAGED`; `check-tag` runs `version_gate.py tag` then `validate` and passes `--dry-run` to both when `DRY_RUN` is `true`; `publish-plugin` runs `{{.PYTHON}} scripts/gradle_run.py --legs 25 :ocx-gradle-plugin:publishPlugins`. No task named `prepare`, `run`, `apply` or `gate`. Do not edit `scripts/tests/test_task_surface.py` or `AGENTS.md` (P6).
  - Acceptance: `task --list-all` names the nine; `ocx exec -- task baseline:check` is green; `task release:bump-files VERSION=9.9.9` and the others fail with the shell's `not implemented` line, not with a task-syntax error. Red: add `gate` to the namespace in a scratch copy and see the collision named.

Check: the contract wave ends with `git status --porcelain` empty, `python3 -m unittest scripts.tests.test_central_fixture` green, `python3 scripts/gradle_run.py --legs 25 publishToStaging :ocx-gradle-plugin:verifyPortalMetadata` green, and `ocx exec -- task baseline:check` green. `scripts:test` and `test_agents_md` stay red or green as the shells and the unlisted tasks leave them; the wave does not run `task verify`.

### Pipeline steps

Each pipeline's steps run serially in its own worktree, in the order listed.

#### P1: bundle validator and packer

- [ ] **Step P1.1:** file set, checksums and the Portal-page look-up
  - Files: `scripts/central_bundle.py`, `scripts/tests/test_central_bundle.py`
  - Covers: C-508, C-510, S-506, S-508
  - Details: tests first over `central_fixture.build_repo`: a clean tree yields no finding; `drop` of `-sources.jar`, `-javadoc.jar`, `.module`, `.md5` and `.sha1` each yield one line naming the file; a missing expected coordinate, a file of another version, a `-SNAPSHOT` directory and a `maven-metadata.xml` each yield a finding; `corrupt` of a file with a stored checksum names file and algorithm; the marker is not asked for jars. First read the Central requirements page (central.sonatype.org/publish/requirements/) and the bundle layout page of the Portal, record the retrieval date in the docstring, and confirm or correct the `maven-metadata.xml` decision. Implement `iter_coordinates`, `check_file_set`, `check_checksums` with `hashlib`; findings are `path: message` lines; `check` prints them sorted and exits 1.
  - Acceptance: `python3 -m unittest scripts.tests.test_central_bundle` green for this slice; each defect fails once against a deliberately broken implementation (red recorded in the commit body).
- [ ] **Step P1.2:** POM rule and cross-checks
  - Files: `scripts/central_bundle.py`, `scripts/tests/test_central_bundle.py`
  - Covers: C-509, C-512, S-505, S-517
  - Details: tests first: `strip_pom_element` for each of `name`, `description`, `url`, `licenses`, `developers`, `scm`, `scm/connection`, `scm/developerConnection`, `scm/url` yields a finding naming the scope and the element (`project: missing url`, `scm: missing url`, `license: missing url`); a POM whose only `url` is inside `scm` fails with `project: missing url`; a license without `url` fails; groupId, artifactId or version not equal to the path fails; a POM dependency not in the `.module` variants (and the reverse) is named; a marker POM with a second dependency, or one that does not depend on `sh.ocx:ocx-gradle-plugin:<V>`, is named; the plugin POM without `sh.ocx:ocx-sdk:<V>` is named. Implement with `xml.etree.ElementTree` and the POM namespace, and `json` for the `.module`.
  - Acceptance: the slice green; red proof of the `scm/url` trap recorded.
- [ ] **Step P1.3:** signatures and pack
  - Files: `scripts/central_bundle.py`, `scripts/tests/test_central_bundle.py`
  - Covers: C-511, C-513, S-507, S-509
  - Details: tests first (signature tests skipped only when `gpg` is absent): a signed fixture passes `check --public-key`; `drop` of one `.asc` names the file; `swap_signature` with another key names the file as not verifying; `--allow-unsigned` passes an unsigned tree and still fails a bad `.asc`; an unreadable key file exits 2. `pack` tests: two packs of one tree are byte-identical (compare `sha256` of the zips), entries sorted with the fixed stamp and mode, `maven-metadata.xml*` dropped, every entry starting with `sh/ocx/` and none with `build/` or a staging prefix, a second version or an unexpected coordinate refused, and `check` over the zip gives the same findings as over the directory. Implement with `subprocess` calls to `gpg --homedir <tmp> --no-default-keyring --verify`, a temporary home deleted in `finally`, and `zipfile.ZipInfo` with `date_time=(2010,1,1,0,0,0)` and `external_attr = 0o644 << 16`.
  - Acceptance: the slice green on Linux; on Windows the signature tests skip and the rest pass (`task test:windows` if a Windows host is set, otherwise recorded as not run).
- [ ] **Step P1.4:** command line, output and a real tree
  - Files: `scripts/central_bundle.py`, `scripts/tests/test_central_bundle.py`
  - Covers: C-508, C-509, C-510, C-511, C-512, C-513, S-505, S-506, S-507, S-508, S-509, S-517
  - Details: tests first for the command line: exit 0 with no output on a clean tree; exit 1 with one line per finding; exit 2 for a missing path, a bad `--version`, or neither `--public-key` nor `--allow-unsigned`; `--expect` replaces the default coordinate list. Then run `python3 scripts/gradle_run.py --legs 25 publishToStaging` and `python3 scripts/central_bundle.py check build/central-staging --version <V> --allow-unsigned` on the real tree (the first real use); fix the script, never the build, for a false finding, and report a true finding as `blocked: wave <file>` for the orchestrator.
  - Acceptance: `python3 -m unittest scripts.tests.test_central_bundle` exits 0; the real-tree run exits 0 or names a real defect of CW.1 in the step's return.

#### P2: Portal upload client

- [ ] **Step P2.1:** fake Portal and the contract tests
  - Files: `scripts/tests/fake_portal.py`, `scripts/tests/test_central_upload.py`, `scripts/central_upload.py`
  - Covers: C-514, S-511, S-512, S-513
  - Details: read the Portal's Publisher API page (central.sonatype.com/api-doc and the "Publishing By Using the Portal API" guide) and record the retrieval date in the docstring of `central_upload.py`; state in the commit body each difference from the Research section. `fake_portal.py` is a `http.server` thread on `127.0.0.1` with a scripted state list per deployment, a request log, and switches for 401, 403 and 5xx; it checks the bearer header equals base64 of `user:pass`, the multipart field `bundle`, the query `name` and `publishingType`. Tests first: AUTOMATIC reaching `PUBLISHED` exits 0, last line `published`, one upload POST; `FAILED` prints the errors one per line and exits 1; USER_MANAGED reaching `VALIDATED` exits 0, last line `validated, not published`; 401 and 403 exit 1 with the namespace line and exactly one request; a connection reset on the upload is not retried; a status 5xx is retried up to three times then fails with the code; a timeout exits 1 naming the last state; neither the username, the password nor the base64 token appears in stdout, stderr or the exception text; a non-https non-loopback `--base-url` exits 2; `OCX_RELEASE_DRY_RUN=1` exits 2 with `dry run: upload refused` and the fake sees no request; a missing credential variable exits 2 naming it.
  - Acceptance: the tests are written and red against the shell, each for the named reason.
- [ ] **Step P2.2:** implement upload and polling
  - Files: `scripts/central_upload.py`, `scripts/tests/test_central_upload.py`
  - Covers: C-514, S-511, S-512, S-513
  - Details: `urllib.request` only; build the multipart body by hand with a random boundary; the poll interval and timeout come from the options (tests use 0 and 1 seconds); read the credentials from the environment once and keep them out of any `repr`. The default base URL is `https://central.sonatype.com`.
  - Acceptance: `python3 -m unittest scripts.tests.test_central_upload` exits 0. Red: print the token in a debug line and see the no-leak test fail, revert.

#### P3: version and tag gate

- [ ] **Step P3.1:** tag and validate
  - Files: `scripts/version_gate.py`, `scripts/tests/test_version_gate.py`
  - Covers: C-515, S-502, S-519
  - Details: tests first over a throwaway git repository (`git init`, a `gradle.properties`, a `CHANGELOG.md`, tags): `tag` fails for `1.2` and for a version not equal to `gradle.properties`; with `--sha`, an absent tag fails without `--dry-run` and prints a notice with it, a tag on another commit fails in both modes; `validate` fails when `CHANGELOG.md` has no `## [V]` heading and when a baseline key is equal to or above `V` (compare numeric `X.Y.Z` tuples, not strings); empty baselines pass; `validate --dry-run` turns a missing CHANGELOG heading into a notice and leaves a baseline at or above `V` an error. Every error is one line naming the file and both values.
  - Acceptance: `python3 -m unittest scripts.tests.test_version_gate` exits 0 for the slice. Red: change the version comparison in `tag` to always pass in a scratch copy and see the S-502 test fail, then revert.
- [ ] **Step P3.2:** bump and the baseline hooks
  - Files: `scripts/version_gate.py`, `scripts/tests/test_version_gate.py`, `scripts/tests/test_release_hooks.py`
  - Covers: C-515, C-516, S-516
  - Details: `bump` rewrites only the `version=` line of `gradle.properties` and keeps every other byte; fails when the line is absent. `test_release_hooks.py` (skipped without `task`) copies the tracked tree of a minimal fixture repository holding `gradle.properties`, `CHANGELOG.md` and a copy of `taskfiles/release.taskfile.yml` with a minimal `taskfile.yml`, then runs `task release:bump-files VERSION=9.9.9` and `task release:validate VERSION=9.9.9` and compares the diff. It never runs `release:prepare`.
  - Acceptance: both test modules green; red: make `bump` rewrite `ocx-sdk.api-baseline` and see the byte-equality test fail.

#### P4: dry run, bundle driver and reproducibility (hard)

- [ ] **Step P4.1:** `check` mode and environment hygiene
  - Files: `scripts/release_build.py`, `scripts/tests/test_release_build.py`
  - Covers: C-517, S-522
  - Details: tests first with a fake Gradle (a stub script path given by `OCX_RELEASE_GRADLE`, used only by the tests) that writes the fixture repository to the staging directory: `check` runs publish then `central_bundle.check --allow-unsigned`, needs no `gpg`, and exits 1 with the finding lines for a fixture with a missing `url`; the child environment carries `OCX_RELEASE_DRY_RUN` only in `dry-run`. Implement a `stage(name, cmd)` helper that prints `release dry run: <stage> ok` or `release dry run FAILED at <stage>` and returns the exit status, and a `run_gradle(args, env)` that calls `scripts/gradle_run.py --legs 25`.
  - Acceptance: the slice green.
- [ ] **Step P4.2:** `bundle` mode
  - Files: `scripts/release_build.py`, `scripts/tests/test_release_build.py`
  - Covers: C-517, S-521
  - Details: tests first: with `signingInMemoryKeyPassword` set to the empty string the run proceeds (missing means unset, not empty); with no `signingInMemoryKey` the refusal names the variable and the fake Gradle is never called; with a throwaway key set (a `Signer` of the fixture) the driver publishes, imports the key into a temporary `GNUPGHOME`, exports the public key, packs, and runs `check --public-key`; the temporary home is gone after a failure too; the key text never appears in the output. Read the key from the environment variable names `ORG_GRADLE_PROJECT_signingInMemoryKey`, `...KeyId`, `...KeyPassword` (the names Gradle reads).
  - Acceptance: the slice green on Linux (skipped without `gpg`).
- [ ] **Step P4.3:** `dry-run` composition and plugin Portal stage
  - Files: `scripts/release_build.py`, `scripts/tests/test_release_build.py`
  - Covers: C-517, S-504, S-514
  - Details: tests first: `dry-run` refuses for each of `ORG_GRADLE_PROJECT_signingInMemoryKey`, `CENTRAL_PORTAL_USERNAME` and `GRADLE_PUBLISH_KEY` in the environment, naming it; a source scan asserts `release_build.py` mentions neither `central_upload`, `urllib.request` nor `http.client`; the stages run in the order key, staging, bundle, plugin portal, reproducible; the last line is the PASSED line of C-517; the throwaway key is generated with `gpg --batch --pinentry-mode loopback --passphrase '' --quick-generate-key 'ocx dry run <dry-run@invalid>' rsa3072 sign never` into `tempfile.mkdtemp` under `/tmp` (the socket path limit), removed in `finally`. The plugin Portal stage runs `:ocx-gradle-plugin:verifyPortalMetadata` and, if CW.2 recorded that `publishPlugins --validate-only` works without `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`, `:ocx-gradle-plugin:publishPlugins --validate-only` too (GRADLE-PLUG-18; it needs network, so it sits in the dry run and not in `ci:lint`). Then run `python3 scripts/release_build.py dry-run` for real, with the real Gradle; P4.4's reproducibility stage is wired but may be pending (the stage is skipped with one line until P4.4 lands, and P4.4 removes the skip).
  - Acceptance: tests green; the real run passes every stage except the pending one.
- [ ] **Step P4.4:** `repro_check.py` and the stage
  - Files: `scripts/repro_check.py`, `scripts/release_build.py`, `scripts/tests/test_repro_check.py`, `scripts/tests/test_release_build.py`
  - Covers: C-518, C-502, S-510, S-504
  - Details: tests first: two directories with equal files pass; one differing jar names the file; two zips with one differing member name the member; checksums and `.asc` files are ignored; the copy keeps the file set of `git ls-files --cached --others --exclude-standard` filtered to existing files, so an untracked source file is copied and a tracked-but-deleted one is not, and sets `os.utime` to a fixed other instant (tested over a throwaway git repository, with a test that holds an untracked source file). Implement the scratch build with `--no-build-cache --no-configuration-cache`, a scratch `GRADLE_USER_HOME` shared across the run to avoid the dependency download, no key, and the compare. Wire the stage into `dry-run`. Red proofs on the real tree in a scratch copy: set `isPreserveFileTimestamps = true` in the convention plugin, see the stage name the archive; remove `-notimestamp`, see the javadoc jar named if the JDK emits a stamp; revert both.
  - Acceptance: `python3 scripts/release_build.py dry-run` exits 0 on this machine with all five stages, and its second run reports the same; `python3 -m unittest scripts.tests.test_repro_check scripts.tests.test_release_build` green. Record the wall-clock time of the run in the commit body.

#### P5: release workflow and runbook

- [ ] **Step P5.1:** the workflow and its text test
  - Files: `.github/workflows/release.yml`, `scripts/tests/test_release_workflow.py`
  - Covers: C-519, S-501, S-503, S-515
  - Details: tests first over the file text (no YAML parser): every `uses:` line ends in a 40-hex SHA and a `# v` comment; the top has `permissions: {}`; `secrets.` appears only in lines inside the `publish-central` and `publish-plugin-portal` jobs and each name appears only in the `env:` of the step that runs its task; both publish jobs have `environment:` and an `if:` with `!inputs.dry_run` and `refs/heads/main`; `verify` has no `environment:` and no `secrets.`; the first `run:` after checkout and setup calls `task release:check-tag`, before `task release:verify`; every `task release:<name>` the file calls exists in `taskfiles/release.taskfile.yml`; `check-tag` precedes `verify` in the order test; the publish jobs use the same checkout and Setup action pins as `verify` and a `groups` value that is a subset of the ones `verify-deep.yml` installs; every task a publish job calls other than the two upload tasks (`release:bundle`'s build half is the dry run's `bundle`) is one the dry run also exercises; `publishing_type` reaches `release:publish-central` and `publish-plugin-portal` is gated on `AUTOMATIC`. Then write `release.yml` after `../ocx-sdk-rust/.github/workflows/release.yml`: the same checkout and conventions `setup` action SHAs as `verify-basic.yml` and `verify-deep.yml` of this repository (read them for the pins), `groups: default,lint,test,docs` in `verify`, `groups: default,test` in the publish jobs (the set `verify-deep` installs, where the dry run is proved to run), `fetch-depth: 0`, `persist-credentials: false`, `timeout-minutes` on every job, the tag step passing `--dry-run` when `inputs.dry_run` is true, and the summary of C-519. The `publish-central` job runs `task release:bundle` with the three signing secrets mapped to `ORG_GRADLE_PROJECT_signingInMemoryKey`, `...KeyId` and `...KeyPassword` in that step's `env:`, uploads `build/central-bundle` as an artifact with the pinned `upload-artifact` SHA of `verify-deep.yml`, then runs `task release:publish-central VERSION=...` with the two Portal secrets in that step's `env:`. `publish-plugin-portal` runs `task release:publish-plugin` with the two plugin keys in that step's `env:`. Name the residual gap in the job summary of a real run's header comment: no step runs a publish job before the owner's first real run (nv-1). Pass every `${{ inputs.* }}` into a step through `env:`, never inline in `run:` (zizmor template-injection).
  - Acceptance: `python3 -m unittest scripts.tests.test_release_workflow` green; `ocx exec -- task workflows:lint` exits 0 (this runs actionlint and zizmor over the new file). Red: unpin one action in a scratch copy; the test and zizmor both name it.
- [ ] **Step P5.2:** the owner runbook
  - Files: `RELEASING.md`, `scripts/tests/test_release_workflow.py`
  - Covers: C-520
  - Details: tests first: every secret and environment name in `release.yml` appears in `RELEASING.md`, and every environment variable the runbook names appears in the workflow or a script. Write `RELEASING.md` with the declarations `<!-- doc_type: runbook -->`; follow `.claude/skills/docs-quality-reference/page-types.md` for the runbook contract and the prose limits (25-word sentences, one top-level heading, explicit anchors on cross-linked headings), and run `python3 .claude/skills/docs-quality-reference/checks/doc_declaration.py`, `prose.py` and `page_type.py` over it. Content as C-520, ending with what the dry run proves and what it cannot (the real Portal, the keyservers, the namespace). Do not edit `docs.taskfile.yml` (P6).
  - Acceptance: the test green; the three checks exit 0 on `RELEASING.md`.

#### P6: integration

Starts after P1 to P5 have merged. Hub files change only here and in the wave.

- [ ] **Step P6.1:** wire the gates and the task surface
  - Files: `taskfile.yml`, `taskfiles/release.taskfile.yml`, `scripts/tests/test_task_surface.py`
  - Covers: C-521, C-507, S-522
  - Details: tests first: `NAMES` in `test_task_surface.py` gains the nine `release:` names, plus a test over the `ci:deep` block of `taskfile.yml` that asserts the ordered presence of `gradle:test-deep`, `plugin:functional-deep`, `release:dry-run` and `gates:prove`, and the deferred JUnit collection, and shows `release:dry-run` before `gates:prove`; read the block first, because T3 and T4 may have moved steps into it, and assert the names the tree really holds. Read `taskfile.yml` as it stands after T3 to T5 (`ci:lint` and `ci:deep` have grown) and add `release:check-bundle` to the end of `ci:lint`, and `release:dry-run` to `ci:deep` after the T5 `plugin:functional-deep` and before `gates:prove`; do not change the existing order or remove a step. Confirm `release:verify` reads `:verify` then `dry-run`.
  - Acceptance: `python3 -m unittest scripts.tests.test_task_surface` exits 0; `ocx exec -- task ci:lint` exits 0 and prints the bundle check line.
- [ ] **Step P6.2:** gate proofs
  - Files: `scripts/gate_proof.py`, `scripts/tests/test_gate_proof.py`
  - Covers: C-523
  - Details: tests first in `test_gate_proof.py` for the two new cases over the throwaway tree helper of that file. Add the cases to `CASES`: the version mismatch (substitute `version=0.1.0` in `gradle.properties`; command `python3 scripts/version_gate.py validate --version 0.1.0`; marker `gradle.properties has`) and the POM without `url` (the substitution replaces the unique line `url.set(projectUrl)` in `build-logic/src/main/kotlin/ocx.publishing.gradle.kts` with a comment; `plant()` replaces the first occurrence of an exact string, so the line must be unique, and the license, developer and scm `url` lines must not match it; command `python3 scripts/release_build.py check`; marker `project: missing url`, which only the project scope prints). The second case runs Gradle once; its commands do not start with the `GRADLE` prefix, so the wiring check ignores them. Read the file as it stands (T4 and T5 added cases).
  - Acceptance: `python3 -m unittest scripts.tests.test_gate_proof` exits 0; `ocx exec -- task gates:prove` exits 0 on Linux with both new lines `caught`. Red: neutralise the `url` check in `central_bundle.py`; the proof prints `MISSED`, revert.
- [ ] **Step P6.3:** documents, deviation rows and records
  - Files: `AGENTS.md`, `README.md`, `CHANGELOG.md`, `taskfiles/docs.taskfile.yml`, `agentic/rules/java-library.md`, `grimoire.lock`, `.claude/rules/java-library.md`, `.opencode/rules/java-library.md`, `scripts/tests/test_agents_md.py`, `scripts/tests/test_deviation_rule.py`, `.github/CODEOWNERS`, `scripts/tests/test_codeowners.py`
  - Covers: C-524
  - Details: tests first: extend the two tests so that each `release:` task is listed in `AGENTS.md` (the lead span of a bullet, as `named_tasks` reads it) and that the deviation rule has the new rows. `AGENTS.md` gets one bullet per `release:` task and one sentence naming the five scripts, the environment variables of `ic-t7-workflow`, and that `release.yml` is repo-owned. `README.md` gets a release row under Contribute pointing at `RELEASING.md`, within the 25-word sentence limit. `CHANGELOG.md` gets an Unreleased entry. `taskfiles/docs.taskfile.yml` adds `RELEASING.md` to `PAGES` (read the file as T6 left it; change only that variable). `agentic/rules/java-library.md` gets rows for GRADLE-PUB-14 (the own upload client replaces the pinned nmcp default, and why), GRADLE-PUB-13 (no Maven consumability probe, C-512 stands in), GRADLE-PUB-17 and GRADLE-PUB-18 (no Sigstore bundle and no attestation), and JAVA-API-02 (the japicmp gate now runs before every publish task, with the loud skip until a baseline exists), and GRADLE-PLUG-18 only when CW.2 recorded that `publishPlugins --validate-only` needs a key; then add CODEOWNERS lines for `.github/workflows/release.yml`, `taskfiles/release.taskfile.yml`, `scripts/central_upload.py`, `scripts/release_build.py`, `scripts/central_bundle.py`, `scripts/version_gate.py`, `scripts/repro_check.py` and `RELEASING.md` (read the file first; it is repo-owned) with a new test `scripts/tests/test_codeowners.py` that each path has an owner, because the protected environment gates the deployment and not the code a pull request changed; then regenerate `grimoire.lock` and the installed client copies as T5's P8.2 and T4 did (`grim install` with the path source) and run `ocx exec -- task grim:check` and `task lock:check`.
  - Acceptance: `python3 -m unittest scripts.tests.test_agents_md scripts.tests.test_deviation_rule` green; `ocx exec -- task docs:check` exits 0.
- [ ] **Step P6.4:** the release gate and the end-to-end dry run
  - Files: none (the step edits a file only to fix a defect it finds, and says which in the commit body)
  - Covers: C-501, C-502, C-503, C-504, C-505, C-506, C-507, C-525, S-504, S-520
  - Details: run `ocx exec -- task verify` and expect exit 0 and an empty `git status --porcelain`; run `ocx exec -- task release:dry-run` and expect the output of `ex-t7-dryrun`; run `ocx exec -- task release:verify`; then run each red proof of the wave contracts once in a scratch copy and record the output in the commit body (C-501 `url`, C-503 one publication signed, C-525 no `dependsOn`, C-505 blank `website`, C-502 mtime), and a `GRADLE-PUB` grep pass over the build files: `git ls-files -z --cached --others --exclude-standard -- ':(glob)**/*.gradle.kts' ':(glob)**/*.gradle' | xargs -0 -r grep -H -n -e 'useGpgCmd' -e 'mavenLocal()' -e 'oss.sonatype' -e 'nexus-staging'` prints nothing.
  - Acceptance: all of the above as stated. A defect in a script or a build file of another pipeline is fixed here, minimally, and named in the commit body.
- [ ] **Step P6.5:** the deep tier on this machine and on Windows
  - Files: none
  - Covers: C-522, S-518
  - Details: run `ocx exec -- task ci:deep` and expect exit 0, recording the wall-clock time per stage in the commit body. If `OCX_WINTEST_DIR` is set, run `ocx exec -- task test:windows` and, following the user's Windows-checks rule, reproduce a Windows failure locally before any push; if no Windows host is available, record `windows: not run` in `.agents/plans/t7_release_evidence.md`. Compare any red against `origin/main` before blaming the track.
  - Acceptance: `ci:deep` exits 0, or the red stage is named and fixed in a named file.

### Integration and review

- [ ] All pipelines merged; hub files (`taskfile.yml`, `taskfiles/*.yml`, build files, locks, verification metadata, `gradle.properties`, `ocx.toml`, `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `grimoire.lock`) changed only by the wave and by P6, minimally
- [ ] Integration gate (concurrent with the review): `ocx exec -- task verify` green; `ocx exec -- task release:dry-run` green; `ocx exec -- task ci:deep` green on this machine
- [ ] `/hex-review` over the landed range
- [ ] The orchestrator pushes to `main`, watches `verify-basic` (a job that failed on infrastructure is rerun once, any second red is reproduced locally), then: dispatches `verify-deep` on `main` (`gh workflow run verify-deep.yml --ref main`), watches it to the end on the three operating systems, and records the run URL in `.agents/plans/t7_release_evidence.md`; a red leg is reproduced locally and fixed in this track, then the dispatch repeats
- [ ] Not done, decided 2026-12-18: the owner makes this dispatch (see the Review record). The orchestrator dispatches `release.yml` on `main` with `dry_run` true and `version` equal to the `gradle.properties` version, watches it, and records the run URL in the same file; a red `verify` job is fixed in this track. The dispatch is the dry run of the mandate; it holds no secret and starts no publish job
- [ ] Documentation updates
  - Update: `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md` (P6.3). Hand `RELEASING.md` to T6 as a page to link from the site (the page is `runbook` type, not a site page), and the hand-offs of Notes to the orchestrator.

## Dependencies

### Code Dependencies

| Package | Version | Purpose |
|---------|---------|---------|
| `com.gradle.publish:plugin-publish-plugin` | newest release without a pre-release qualifier, looked up in CW.2 | `publishPlugins` and the plugin's Plugin Portal metadata; applied in the plugin module only |
| `maven-publish`, `signing` | the wrapper's Gradle (9.9.4) | Core plugins: publications and in-memory PGP signing |
| `gpg` (GnuPG) | the runner's or the host's | Throwaway key and signature verification in the dry run; not in the `ocx.sh` catalog |

No library or plugin dependency enters the default build: the dependency gate stays green.

### Service Dependencies

| Service | Status | Notes |
|---------|--------|-------|
| Maven Central Portal (`central.sonatype.com`) | Not contacted by any step | Only the owner's real run uploads; namespace `sh.ocx` is not yet verified |
| Gradle Plugin Portal (`plugins.gradle.org`) | Needed for the plugin-publish look-up and its download | The real publish needs the owner's key |
| GitHub environments `maven-central` and `gradle-plugin-portal` | Needed by the owner | Created with required reviewers; the dry run does not touch them |
| `ocx.sh` registry | Needed as in T1 to T5 | JDKs through `scripts/gradle_run.py` |

## Rollback Plan

1. Nothing is published: revert the track's commits. `.github/workflows/release.yml` and `RELEASING.md` are new files and are deleted.
2. Restore `gradle/libs.versions.toml`, the lock files, `gradle/verification-metadata.xml` and `gradle/verification-keyring.keys` from the commit before the wave; run `ocx exec -- task gradle:lock` and see no diff.
3. Run `ocx exec -- task verify`; it must match the state before T7.

## Risks

| Risk | Mitigation |
|------|------------|
| The upload client has never talked to the real Portal, so a spelling of the Publisher API could be wrong. | P2.1 re-reads the published API pages and records the date; the fake Portal checks the header, the field and the query; the first real run uses `USER_MANAGED` (the dispatch default), so the first deployment is inspected in the Portal before it goes live. |
| The Portal rejects something the validator accepts (an unlisted file, a POM element). | P1.1 re-reads the requirements page; `check` is strict on the documented set; the loss is bounded to a rejected deployment, not a published one, because the bundle stops at `VALIDATED` on any rule it fails. |
| `gpg` is missing on a runner or a machine. | The dry run fails with one line; `release:check-bundle` (unsigned) does not need it; the deep job prints a skip line on macOS and Windows; a catalog package is a hand-off. |
| Sources and javadoc jars are produced twice (core Java plugin, `java-gradle-plugin`, `plugin-publish`). | CW.1 and CW.2 reconcile them and the file-set check fails on a duplicate coordinate attachment. |
| Javadoc or a jar embeds a timestamp or a path, so the reproducibility stage is red. | P4.4 runs it on the real tree; the red proofs show the diagnosis; the fix is a build-logic setting in the wave's file, returned as `blocked: wave`. |
| The `verify-deep` dispatch is red on Windows or macOS for a reason that does not show on Linux. | P6.5 compares with `origin/main`, reproduces Windows locally from WSL, and the orchestrator's dispatch repeats after the fix. |
| `release.yml` cannot be dispatched before it is on `main`. | The text test, actionlint and zizmor prove its shape first; the dispatch follows the push. |
| The signing key reaches a log or the configuration cache. | The key is read through a Gradle property provider; the driver never prints it; a test asserts its absence; the signing step runs with the configuration cache on and Gradle's cache encryption. |
| Hub edits collide with T6 (`AGENTS.md`, `README.md`, `taskfiles/docs.taskfile.yml`). | P6 reads each file as it stands and changes only its own rows. |

## Open Questions

- [NEEDS CLARIFICATION: May a dry run of `release.yml` pass when the tag `v<version>` does not exist yet?] Recommended: yes, as a notice only, and a real run fails — the orchestrator never tags, the owner tags after a green rehearsal, and the version-versus-`gradle.properties` gate stays an error in both modes. C-515 implements this.
- [NEEDS CLARIFICATION: Which developer identity goes into the POM, and is an email required?] Recommended: id `michael-herwig`, the name of the maintainer record and the GitHub profile URL, no email — Central's requirements ask for a developer entry; CW.1 checks the requirements page and, if an email is required, returns `blocked: owner` with the question.
- [NEEDS CLARIFICATION: Does the first release use `USER_MANAGED` publishing?] Recommended: yes, and `AUTOMATIC` from the second release — Central is immutable and the client is unproven against the real Portal, so the first deployment is inspected in the Portal; the plan implements this as the default of the `publishing_type` input, the job summary says `validated, not published`, and the owner runs `task release:publish-plugin` locally afterwards.

## Checklist

### Before Starting

- [ ] Spec/ADR approved: the mandate is ratified
- [ ] T5 has landed on the feature branch: both modules, `apiCompat`, the plugin test repository and the Gradle matrix exist
- [ ] `gpg` is installed on this machine; network access for the plugin-publish look-up
- [ ] Feature branch resolved (existing non-trunk branch, or `hex/plan-t7-release-pipeline` created from the trunk)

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

- Ids: this track's own are C-501 to C-525 and S-501 to S-522. The lore rows cited are GRADLE-PUB-01 to GRADLE-PUB-18, GRADLE-PLUG (publication of a plugin and its marker), JAVA-API-02, SDK-API-01, SDK-IDIOM-01 and GRADLE-DEP-18; steps look each ID up in `.claude/skills/gradle-build-reference/publishing.md` and `plugin-authoring.md` and do not cite from memory.
- Deviation rows added to `agentic/rules/java-library.md` by P6.3: GRADLE-PUB-14 (own upload client in place of the pinned plugin), GRADLE-PUB-13 (no Maven probe), GRADLE-PUB-17 and GRADLE-PUB-18 (no Sigstore, no attestation), JAVA-API-02 (the gate now precedes publishing), and GRADLE-PLUG-18 only if `publishPlugins --validate-only` needs a key.
- Hand-offs to the orchestrator, not blockers: (1) the `ocx.sh` catalog has no GnuPG; a package would let the dry run run on every operating system and stop depending on the runner image; (2) `verify-deep.yml` is template-owned and installs `default,test`, which is enough for the dry run on Linux; (3) T6 and T7 both edit `AGENTS.md`, `README.md` and `taskfiles/docs.taskfile.yml`, so the later one merges by reading the file as it stands.
- External acts (orchestrator): push to `main` and watch `verify-basic`; dispatch `verify-deep` on `main` and record its URL; dispatch `release.yml` with `dry_run` true and record its URL; both in `.agents/plans/t7_release_evidence.md`. The orchestrator does not tag, does not dispatch `release.yml` with `dry_run` false, creates no environment and no secret.
- Owner acts (also the content of `RELEASING.md`): verify the namespace `sh.ocx` in the Central Portal with a DNS TXT record on `ocx.sh`; create the Portal user token; check Maven Central's publisher tiers for a commercial-nature artifact before the first publish; generate the signing key and publish its public half to a keyserver; create the GitHub environments `maven-central` and `gradle-plugin-portal` with required reviewers and a `main` branch rule, and add their secrets; create the Plugin Portal account and key and check once that the plugin id `sh.ocx` is free (GRADLE-PLUG-19; the first publish enters manual review); keep CODEOWNERS review and the environment reviewers as the two controls over code that holds secrets; run `task release:prepare`, review, tag `v<version>`, dispatch the dry run, then dispatch with `dry_run` false and `publishing_type` `USER_MANAGED`, publish the deployment in the Portal, and run `task release:publish-plugin` locally (from the second release on, `AUTOMATIC` runs both jobs); if `publish-plugin-portal` fails after Central is `PUBLISHED`, re-run the failed job and never re-dispatch; after the release set `ocx-sdk.api-baseline` and `ocx-gradle-plugin.api-baseline` to the released version.
- Plan-time facts verified: the Rust SDK's `release.yml` and `release.taskfile.yml`; the conventions template renders no release workflow and `repo_workflows` is false here; `baseline:check` tolerates a repo-owned `release.yml` in the Rust SDK; `gpg` is installed on this machine and `xmllint` and Maven are not (the validator uses `xml.etree`); the catalog has no GnuPG, Maven or Gradle package.
- Plan-time facts not verified: the exact spelling of the plugin-publish `compatibility` block and of `--validate-only` behaviour offline; the Portal's treatment of `maven-metadata.xml`; whether Gradle writes checksums for `.asc` files in every version (the fixture and P1.4's real-tree run settle it); the names T3 and T5 gave their tasks beyond those the plans state, which the builders read from the tree.

## Review record

Two review rounds ran on this track, the limit of the goal loop.

- Round 1 read the whole track with five seats and confirmed 26 of 31 findings: 5 security, 8 functional, 3 checks that could not fail, the rest records and nits. All are fixed, each with a check that was seen to fail.
- Security fixes of round 1: the uploader follows no redirect, so the token never reaches a second URL. A version input is checked in the first step of every job, and the release taskfile quotes every caller value. The publish jobs restore no cache. The trust of one PGP key is narrowed from a group to two exact coordinates. The packer refuses a symbolic link.
- Hardening adopted beyond the plan: a base URL that is not loopback must name the host `central.sonatype.com`, which is stricter than C-514. The signed Gradle call runs without the configuration cache.
- Round 2 read only the fixes with three seats and confirmed 8 findings: 2 functional, the rest checks and records. All are fixed. The dry run now proves that the signed call writes no configuration cache entry, and that `apiCompat` runs before the first sign task.
- Integration gate on the final tree: `task verify` exits 0 and `task release:dry-run` prints its PASSED line.
- Not done: `release.yml` was never dispatched, not even with `dry_run` true. A workflow that releases is outside what the orchestrator may start, so the owner makes the first dispatch. The dry run itself is proven by `task release:dry-run` locally and inside the deep tier in CI.
- Not run on this machine: macOS and Windows. There the dry run prints its skip line, and only the dispatched `verify-deep` shows it.
- Left as they are: `release:prepare` of the template-owned baseline taskfile splices `VERSION` unquoted, and its sub-tasks check the value. Nothing checks the form of `SIGNING_KEY_ID` before Gradle does.
