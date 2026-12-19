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

- `ci:lint`: `scripts:test`, `scripts:records`, `scripts:structure`, `gradle:wrapper-check`, Gradle `lint` on JDK 25, then `sdkgen:check`, `api:test`, `api:check`, `sdkgen:corpus-check`, `lint:wrap`, `publish:check-metadata`, `sdkgen:additive-proof`, `lint:knobs`, `lint:err`, `plugin:matrix-check`, `plugin:check-publication` and `release:check-bundle`. The Gradle `lint` task carries `spotbugsMain` over the three hand packages, `apiCompat` and `japicmpSelfTest`.
- `ci:test`: `test:basic`, then `test:integration`, which runs the hand-layer tiers, then `plugin:functional`, then `test:docs`; JUnit XML to `target/reports/junit/`.
- `ci:build`: Gradle `assemble`.
- `ci:docs`: `docs:check`, `docs:sources`, `docs:inventory`, `docs:bridge`, `docs:build`, `docs:links`, then the Lighthouse gate `docs:lighthouse`. It never runs `docs:record` or `docs:render`.
- `ci:deep`: nightly `verify-deep` tier: `gradle:test-deep`, `test:integration`, `plugin:functional-deep`, `release:dry-run`, then `gates:prove`. The JUnit collection is deferred and runs last, also after a failure.
- `setup`: pulls the default group, installs the grim client files and arms the hooks.
- `hooks:install`: installs the prek pre-commit and commit-msg hooks.
- `lock:check`: fails when `ocx.lock` or `grimoire.lock` is stale.
- `grim:check`: fails on a `grimoire.toml` and `grimoire.lock` mismatch.
- `secrets`: scans the history with gitleaks.
- `baseline:check`: fails on a hand-edited template file or a broken baseline contract.
- `release:prepare`: prepares a release; never tags or pushes.
- `release:bump-files`: writes `VERSION` into `gradle.properties` and every version pin site listed in `scripts/version_gate.py`, for `release:prepare`.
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
- `gradle:test-deep`: `testDeep` on all five JDK legs (the opt-in `temurin-11` leg is not one of them).
- `scripts:test`: unit tests of the gate scripts in `scripts/tests/`.
- `scripts:records`: fails unless the tested `ocx` version and generator records agree.
- `scripts:structure`: fails on a layout rule a file read proves, such as the `gradle.properties` keys, one `-Werror` home and every version pin site against `version=` (C-516).
- `sdkgen:generate`: regenerates `ocx-sdk/src/generated/java` from the generator the `ocx-sdk.sdkgen` record names.
- `sdkgen:check`: regenerates into an empty directory and fails on any difference from the committed generated tree.
- `api:generate`: regenerates `site/api-data` from the sources of `ocx-sdk` and `ocx-gradle-plugin`: Gradle runs the doclet of `tools/apidoc` under `javadoc`, and the output replaces the committed directory.
- `api:check`: regenerates the API data into a temporary directory and fails on any difference from `site/api-data`, naming the first files and `api:generate`.
- `api:test`: runs the doclet over `tools/apidoc/fixture/src` and compares the output with `tools/apidoc/fixture/golden`, then compares a second run with the first, then runs each failing source of `tools/apidoc/fixture/fail` and expects its one error line.
- `sdkgen:corpus-check`: compares the vendored corpus and contract documents with their `PROVENANCE` and the generator corpus.
- `sdkgen:additive-proof`: proves an additive contract change regenerates to a non-breaking release and a breaking one is caught.
- `lint:wrap`: advisory grep for OCX logic (`MessageDigest`, `HexFormat`) in the generated tree; a hit is printed and never fails.
- `publish:check-metadata`: publishes to a temporary Maven local repository and checks the POM and the Gradle module metadata.
- `test:basic`: unit tests on JDK 25 and 17 plus the coverage gate.
- `lint:knobs`: always checks the vendored knob files against `PROVENANCE`, and compares the knob rows with the installer sources of `www-setup` (`WWW_SETUP_DIR`, default `../www-setup`); that comparison skips with one line when the directory is absent.
- `lint:err`: fails on a `getMessage()` or `getLocalizedMessage()` call in the hand-written main sources (SDK-ERR-01).
- `test:integration`: runs `:ocx-sdk:realBinaryTest` and `integrationTest` once per `ocx.sh/ocx/cli` binding of the `test` group, and `provisionTest` and `consumerTest` of `ocx-sdk-consumers` once, on the accepted binding only; no registry is needed. These tiers are not attached to Gradle `check`, because only this task resolves the binding binaries.
- `test:binary`: prints the absolute path of a binding's binary (`task test:binary BINDING=ocx`).
- `gates:prove`: plants one violation per case in a scratch copy and fails unless each is caught. The cases cover many gates of `task verify`, not all of them, among them a second runtime dependency of `:ocx-gradle-plugin` and a matrix row above a JDK maximum (Linux only). It runs `docs:install` first: two cases run the site generator on the install of the real tree.
- `test:windows`: the scripts tests on the Windows host from WSL, staged under `OCX_WINTEST_DIR`; skips when it is unset.
- `plugin:matrix-check`: fails unless `ocx-gradle-plugin/gradle-matrix.json` is sound (JDK maxima, the floor, the current Gradle is the wrapper, the rows) and the fixture locks agree with `ocx.lock`; reads no network.
- `plugin:matrix-refresh`: rewrites `gradle-matrix.json` from the Gradle version service and the compatibility pages; needs the network.
- `plugin:dists`: downloads the Gradle zips of one OS and tier into `build/gradle-dists`, sha256 checked (`task plugin:dists OS=linux TIER=basic`).
- `plugin:warm`: pulls the `jq` and `task` packages of the fixtures into the plugin store, by the digests of `ocx.lock`.
- `plugin:functional`: basic tier of the plugin functional tests, one Gradle run per matrix row (`task plugin:functional -- --rows current`).
- `plugin:functional-deep`: deep tier for the host OS, one Gradle run per row.
- `plugin:check-publication`: publishes the plugin to a test repository and checks the JDK, the markers and the dependencies of the published metadata.
- `docs:check`: the docs-quality scripts, the example binding `docs:examples`, `links_raw.py` and markdownlint, over `README.md`, `RELEASING.md`, `CHANGELOG.md` and the pages under `docs/`. `PAGES="docs/a.md docs/b.md"` narrows it to those pages.
- `docs:examples`: `doc_examples_jvm.py` in its four modes `--keys`, `--verbatim`, `--tests` and `--tags`. Narrowed with `PAGES`, it checks page to source only. Unnarrowed, it also fails on a source key no page cites.
- `docs:sources`: `doc_errors.py check`, `doc_facts.py facts` over the reference pages, `doc_facts.py names` over `docs/`, `doc_facts.py knobs`, `doc_facts.py tabs` and `doc_facts.py cache`, `docs_record.py check` and the node tests of `site/`. It installs the site dependencies first (`docs:install`), because the tests import `astro` and `shiki`.
- `doc_facts.py knobs` (a step of `docs:sources`): holds two pages to the two vendored knob files. The `Variable` column of the table under `{#options}` of `docs/library/provide-ocx.mdx` lists every knob of class `honoured`. On `docs/reference/setup-inputs.md` the first column of the table under `{#download}` lists every `honoured` knob, under `{#session}` every `session` knob and under `{#ignored}` every `ignored` or `named` knob; `{#setup}` takes a knob of any class and runs no name check. In the other sections, a name with another class or no knob row fails. The cells also name every public `with*` setter of `ProvisionOptions` (`{#download}`), of `SelfSetupArgs` and `ConfigSetupArgs` (`{#setup}`, as `SelfSetupArgs.withX`) and the `sh.ocx.download.*` properties, read from the `PREFIX + "name"` constants of `DownloadSettings.java` in the plugin. A `sh.ocx.download.` name on the page that the file lacks fails too (DOC-KNOB-06), and a one-line constant under `PREFIX` that the pattern cannot read exits 2.
- `doc_facts.py tabs` and `doc_facts.py cache` (steps of `docs:sources`): `tabs` fails on a `<Tabs>` group of `docs/` without `syncKey="lang"` or whose `TabItem` labels are not, in order, two or more of Java, Kotlin and Groovy. `cache` fails unless `docs/concepts/plugin-cache.mdx` has the four headings What enters the cache key, Where the tool comes from, What a remote cache carries and How strict the model is.
- `docs:inventory`: fails unless the pages on disk, the sidebar slugs and the inventory table of the docs plan are one set.
- `docs:install`: installs the site dependencies from `site/pnpm-lock.yaml`. When pnpm fails on a patch, it runs `scripts/docs_bridge.py explain`; it exits 1 on any pnpm failure.
- `docs:bridge`: fails once the installed theme carries the `/integrations/java/` claim itself, or the patch holds more than the claim.
- `docs:build`: builds the Starlight site into `site/dist`, with the guides of `docs/` and the API pages of `site/api-data/`, then runs the `ocx-site check` layout check and `site/scripts/check-api.mjs` over every API page. It needs no JDK and no Gradle.
- `docs:links`: runs lychee offline over a staged copy of `site/dist`, fragments included, over the guides and every API page.
- `docs:lighthouse`: builds the site, serves it under its base path and audits on a phone profile every guide page and a sample of the API pages, never `frag/` and `404`. Four categories must score 1. On a guide the HTML, script, total weight and DOM budgets are ceilings; an API page has no budget. The sample is picked from the data (see Docs site), and `LH_API=all` audits every API page. It installs Chromium through `playwright-core` on its first run.
- `docs:serve`: serves the site with live reload at `http://localhost:4321/integrations/java/`.
- `docs:clean`: removes the generated site content, the Markdown twins of the API pages, the build output and the audit reports.
- `docs:record`: records one terminal cast of `scripts/recordings` with asciinema. It is part of no gate, and a recording is never edited by hand.
- `docs:render`: renders the GIF of one committed cast with agg; `DOCS_FONT_DIR` names a font directory when the machine has no monospace font. It is part of no gate.
- `test:docs`: runs `:ocx-docs-examples:docsTest` on Temurin 17 against the `ocx` binary of `test:binary BINDING=ocx`, and collects the JUnit XML. The mirror example `ProvideMirror` downloads that binary from a local https server (`LoopbackDist` under `src/test/java/docs/support`, a certificate made with `keytool`); `docsTest` blanks the proxy variables so the loopback request stays local, and points `XDG_CACHE_HOME` and `LOCALAPPDATA` below the build directory so the adopt example leaves the real cache alone on Linux and Windows. macOS reads `HOME`, which the task leaves alone.

## Release

`.github/workflows/release.yml` is repo-owned, started by hand from `main`, and `RELEASING.md` is its runbook. Five scripts do the work: `version_gate.py` (version and tag checks), `release_build.py` (the staged builds and the dry run), `central_bundle.py` (the bundle and its checks), `central_upload.py` (the only Portal client) and `repro_check.py` (the second-build comparison). The dispatch inputs are `version`, `dry_run` and `publishing_type`. The environment `maven-central` holds `CENTRAL_PORTAL_USERNAME` and `CENTRAL_PORTAL_PASSWORD`, read only by `release:publish-central`, and `SIGNING_KEY`, `SIGNING_KEY_ID` and `SIGNING_KEY_PASSWORD`, read only by `release:bundle`. The environment `gradle-plugin-portal` holds `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`, read only by `release:publish-plugin`. The dry run sets `OCX_RELEASE_DRY_RUN`, which makes `central_upload.py` refuse. `.github/CODEOWNERS` lists the workflow, the taskfile, the scripts and `RELEASING.md`.

## Generated layer

`ocx-sdk/src/generated/java` is generated by `ocx-sdkgen` and committed. Never edit it by hand (SDK-GEN-01): run `ocx exec -- task sdkgen:generate`, and `sdkgen:check` fails on any difference. A defect in the generated code is fixed in the generator.

Two variables point the gates at a local build:

- `SDKGEN_SOURCE`: path of a built `ocx-sdkgen`; `sdkgen:generate` uses it instead of the recorded generator package.
- `SDKGEN_CORPUS`: path of the generator's conformance corpus; the build reads it instead of the vendored copy, and `sdkgen:corpus-check` compares the vendored copy with it.

Rule G: Spotless and Checkstyle skip the generated tree, the coverage floor judges only the hand packages `session`, `retry` and `provision`, and `sdkgen:check` guards the bytes of the generated tree. javac `-Werror`, Error Prone, NullAway and javadoc doclint still cover it, with no suppression.

## API data

`site/api-data/` is generated by `tools/apidoc` and committed. Never edit it by hand: run `ocx exec -- task api:generate` and commit the result with the source change. `api:check` regenerates it into a temporary directory and fails on any difference, and `api:test` holds the doclet to its fixture. A defect in a rendered comment is fixed in the comment or in the doclet. The doclet adds no `-Werror` flag, so `scripts:structure` keeps its one `-Werror` home.

## Gradle plugin tests

The plugin tests run through TestKit, once per row of `ocx-gradle-plugin/gradle-matrix.json`. Three scripts own the work:

- `scripts/plugin_matrix.py`: checks the matrix, prints its rows, fetches the Gradle zips by sha256 and refreshes the file.
- `scripts/plugin_fixtures.py`: warms the fixture tools, checks the fixture locks and starts the local `registry:2`.
- `scripts/plugin_run.py`: runs one Gradle build per row and collects the JUnit files into `target/reports/junit/plugin-*.xml`.

The registry fixture runs on Linux only and needs docker there; without it the registry tests print one skip line, and under `CI` a missing docker fails the run. On macOS and Windows the driver starts no registry, prints one skip line and leaves `OCX_SDK_TEST_REGISTRY` unset. With `--no-fetch` a Gradle zip in `build/gradle-dists` is still checked against its sha256. The first run pulls Gradle zips and fixture packages from the network.

Gradle properties of the plugin: the seven `sh.ocx.download.version`, `.channel`, `.minVersion`, `.distUrl`, `.mirrorUrl`, `.caBundle` and `.force` are read through one `gradlePropertiesPrefixedBy` provider into the map parameter `getDownloadSettings` and parsed by `sh.ocx.gradle.internal.DownloadSettings`. `version` and `minVersion` also reach discovery. The CA hand-off sets `OCX_EXTRA_CA_CERTS` for a binary from the plugin cache.

Gradle properties set by `plugin_run.py`: `ocx.plugin.jdk`, `ocx.plugin.gradle`, `ocx.plugin.dist`, `ocx.plugin.tier` and `ocx.plugin.tags`. The key `ocx-gradle-plugin.api-baseline` of `gradle.properties` is empty until the first release, so `apiCompat` prints a `SKIPPED` line for the plugin.

Environment variables of the driver: `OCX_SDK_TEST_BINARY` (the accepted binary), `OCX_SDK_TEST_PREVIOUS_BINARY` (the refused one), `OCX_SDK_TEST_OCX_HOME` (the warm store), `OCX_SDK_TEST_REGISTRY` (the local registry) and `OCX_PLUGIN_HOME` (overrides `build/plugin-ocx-home`, a short path on Windows).

Rule G holds for the plugin too: a defect in `ocx-sdk` or its generated tree is fixed in the library or the generator. The plugin never works around it.

## JDKs

`scripts/gradle_run.py` is the single entry point to Gradle. The five JDK packages of the `test` group cannot compose in one `ocx` environment (exit 65, `dependency_conflict`). The script runs `ocx --format json package env <ref>` once per requested leg and reads the `JAVA_HOME` row. It exports `JDK_TEMURIN_17`, `JDK_TEMURIN_21`, `JDK_TEMURIN_25`, `JDK_TEMURIN_26` and `JDK_CORRETTO_21`, and sets `JAVA_HOME` to Temurin 25 for Gradle itself. The opt-in leg `temurin-11` (`--legs 11`) exports `JDK_TEMURIN_11`, is never part of `all`, and exists for the Gradle floor refusal test. `gradle.properties` lists the variables in `org.gradle.java.installations.fromEnv` and turns auto-detect and auto-download off. `--legs 25` (the default) pulls only Temurin 25. A leg with no build for the platform prints `SKIPPED`. The script computes no store path.

## Layout

- `ocx-sdk/` holds the SDK library: `src/main` and `src/test`. The hand-written layer lives in `sh.ocx.sdk.session`, `sh.ocx.sdk.retry` and `sh.ocx.sdk.provision`.
- `ocx-sdk-consumers/` holds caller samples in Java, Kotlin and Groovy that compile against the SDK jar; it is never published.
- `ocx-gradle-plugin/` holds the `sh.ocx` Gradle plugin.
- `ocx-docs-examples/` holds the guide examples in Java, Kotlin and Groovy under `src/docs`, one file per example in the default package, and their tests under `src/test/java/docs`. It is never published. A page shows the region of a file between `// doc-begin` and `// doc-end`, and `doc_examples_jvm.py --verbatim` fails when the two differ, after the region loses the leading whitespace all its non-blank lines share.
- `docs/` holds the 28 pages of the documentation site, as `.md` and `.mdx` files with a `doc_type` declaration. A page is `.mdx` when it embeds a theme component: the guides that show one example in several languages, the two quickstarts and the cache concept page, which embeds the recording. `site/` holds the Starlight project that builds them under the base `/integrations/java/`; `site/scripts/gen-content.mjs` copies the pages into `site/src/content/docs` and writes a Markdown twin of every page and of every API page, and `llms.txt`.
- `build-logic/` holds the convention plugins shared by the builds. Changes need the owner's review (`.github/CODEOWNERS`).
- `tools/apidoc/` holds the doclet that writes the API data (`ApiDoclet.java` and four helpers) and its fixture: `fixture/src` is the source tree, `fixture/golden` the expected data and `fixture/fail` the sources that must fail the run. It is not part of any module.
- `site/api-data/` holds the generated API data of both modules, one file per type, committed. `site/api/` holds the schema, the loader and the page model that read it, and `site/src/pages/api/` and `site/src/components/api/` the routes and components that render it.
- `config/` holds tool configuration such as `checkstyle/`. `config/markdownlint/docs.jsonc` is the markdownlint config of the `.md` pages: the vendored rules of the docs-quality skill plus the fence tags `java`, `kotlin`, `groovy` and `properties`. `docs-mdx.jsonc` extends it for the `.mdx` pages: it allows the elements `Tabs`, `TabItem` and `Terminal` and turns off `MD013` and `MD037`, and `MD024` checks siblings only.
- `gradle/` holds the wrapper and `verification-metadata.xml`. The lockfiles sit beside each build.
- `agentic/rules/` holds repo-local agent rules, the path sources in `grimoire.toml`. `java-library.md` lists where this library deviates from the house rules.
- `scripts/` holds the helper scripts such as `gradle_run.py`, with tests in `scripts/tests/`. The docs scripts are `doc_examples_jvm.py`, `doc_errors.py`, `doc_facts.py`, `docs_inventory.py`, `docs_bridge.py`, `docs_links.py` and `docs_record.py`. The recorded commands are in `scripts/recordings/`.
- `taskfiles/` holds the task definitions included by `taskfile.yml`.
- `.agents/` holds plans, ADRs and agent memory.

## Docs site

The pages live in `docs/`. The site in `site/` builds them with Starlight and the `@ocx-sh/theme` plugin under the base `/integrations/java/`. `deploy-site.yml` is template-owned and deploys it. Nothing in this repository edits that file.

A page that shows code cites an example file by a `// doc: <key>` line in its first line of the fence. For a plugin snippet the key is `<index key>.<language>` and the file is listed in `ocx-gradle-plugin/src/functionalTest/snippets/index.json`. Never edit a fence by hand away from its file: `docs:examples` fails and names the page and the key. A fence starts at column 0: the source region loses its common indent before the comparison, and a fence that keeps a common indent fails. Language variants of one example sit in one `<Tabs syncKey="lang">` with the tabs `Java`, `Kotlin` and `Groovy` in that order (the plugin pages `Kotlin` and `Groovy`), so one choice holds on every page of the site. A fence that no test runs is marked `-no-run` with a paired `doc-norun` comment that states why, written `{/* doc-norun: reason */}` on an `.mdx` page, where an HTML comment is invalid.

The API reference of the library and the plugin is a set of generated pages under `/integrations/java/api/`: a landing page, two module pages, seven package pages and one page per type. They are no page of `docs/`: the inventory does not list them, and a guide links one with `api:<type id>[#<member id>]`, `api:<package>` or `api:<module>`, which `gen-content.mjs` rewrites and fails on when the target is unknown. The routes in `site/src/pages/api/` render the committed data of `site/api-data/` inside the theme chrome, and the site build reads nothing else. The comments reach a page only as fragments that pass an element and attribute allow-list, which the doclet writes and `site/api/data.mjs` checks again on load. A route middleware, `site/src/api-route.mjs`, gives an API page a trail through the landing page, the module and the package. The sidebar holds one link per module, because every link is paid by every guide.

Lighthouse holds the API pages to the four categories at a score of 1 and sets no page budget on them: HTML, script, weight and DOM are ceilings of the guides only. `check-api.mjs` covers every API page structurally (one page per data type, one `h1`, unique ids, no `data-ref` left). The Lighthouse sample holds the landing page, every module and package page, every plugin type, the three largest library pages, one page per kind, one nested type, one exception and every 50th library type.

Two site features are repo-local until the theme carries them. `site/src/groovy-injection.mjs` is an injection grammar for Shiki's Groovy that scopes call and block names as functions and capitalised words as types; `site/astro.config.mjs` loads it. `site/scripts/gen-content.mjs` turns a `<TabItem label="X">` of the theme into a heading or a bold line `X` in the Markdown twin and drops the `<Tabs>` wrapper, so the twin and `llms.txt` keep every language variant.

The claim bridge: the installed theme release 0.8.0 does not list the claim `/integrations/java/`, so `site/patches/@ocx-sh__theme.patch` adds it to `src/nav.json`. `docs:bridge` fails when a theme release carries the claim itself. Then delete the patch, its entry under `patchedDependencies` in `site/pnpm-workspace.yaml` and the version pin note, and raise `@ocx-sh/theme` in `site/package.json`.

Recordings are real runs: `docs:record` writes a cast under `site/public/casts/`, and `docs_record.py check` fails on a hand-edited cast or on one that shows a home path or a host name. The GIF in `docs/assets/` is rendered from a cast. One cast is left, `plugin-incremental`, on the cache concept page: a cast shows long, changing or non-text output, and the one-line quickstart output is text on the page. A `<Terminal>` starts `collapsed` (`docs_record.py check`), which keeps the page inside the default script budget, so `SCRIPT_CAPS` in `site/lighthouse.budgets.mjs` is empty.

## Baseline

This repo follows the [ocx-sh/conventions](https://github.com/ocx-sh/conventions) baseline, rendered by copier (`.copier-answers.yml`).
Template-owned files (`taskfiles/baseline.taskfile.yml`, `.pre-commit-config.yaml`, `cliff.toml`, `renovate.json`, `CLAUDE.md`, `.github/workflows/verify-*.yml`, ...) must never be hand-edited: change ocx-sh/conventions, then run `ocx exec -- task copier:update`. `task baseline:check` fails on drift.
