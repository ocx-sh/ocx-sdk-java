# Plan: T6 The documentation site, the usage guides, tested examples and recordings

## Status

- State:   review
- Tier:    xhigh
- Tier-grammar: 5
- Updated: 2026-12-18
- Next:    the closing review of the program (T9)
- Program: .agents/plans/program_java_sdk_bootstrap.md · Track: T6
- Feature-branch: hex/plan-t6-docs-site

---

## Overview

**Status:** Draft
**Author:** hex-plan planning worker
**Date:** 2026-12-18
**Issue/Ticket:** N/A (track T6 of the program plan; requirements 11 and 16 of the mandate)
**Related PRD:** N/A
**Related ADR:** [adr_0001_generated_java_layer.md](../adrs/adr_0001_generated_java_layer.md), [adr_0002_library_hand_layer.md](../adrs/adr_0002_library_hand_layer.md) and [adr_0003_gradle_plugin.md](../adrs/adr_0003_gradle_plugin.md) are the public API the guides document. This plan decides no API.
**Related Spec:** [docs_plan_java_sdk.md](../research/docs_plan_java_sdk.md), the `docs-plan` output: tiered tasks UC-01 to UC-16, the typed page inventory (24 new pages, README and CHANGELOG), the IA, the coverage table and the seeded declarations. This plan builds exactly that inventory and nothing outside it.

Scope: this repository only, `ocx-sh/ocx-sdk-java`. T6 runs after T5 has landed on the feature branch: the library with its three hand packages, the T3 consumer module and scripts, the plugin `sh.ocx` with its `functionalTest` source set, the snippets and `index.json`, the fixtures and the scripts `plugin_run.py`, `plugin_fixtures.py` and `plugin_matrix.py` exist. Reversibility: two-way; the site is unpublished and nothing here is one-way. No builder step pushes, opens a pull request, publishes, releases or tags, and none needs a secret. The deploy is an owner act (see External acts and Owner acts at the end).

Path shorthand used below. `DOCS` is `docs`, the source of truth of every page. `SITE` is `site`. `EX` is `ocx-docs-examples`, the new unpublished module that holds the library guide examples. `FT` is `ocx-gradle-plugin/src/functionalTest`. `RES` is `.agents/research/docs_plan_java_sdk.md`. `FINDINGS` is `.agents/plans/t6_findings`, one file per pipeline, written only when a step hits a defect in a library or plugin file that T6 may not edit (rule G below).

## Objective

Deliver the Starlight site on `@ocx-sh/theme`, mounted at `/integrations/java/`, with the 28 pages of the inventory in `RES`; every runnable example bound to a test in the required gate; two real recordings made with the tools that `ocx.toml` pins; and the docs gate wired into `ci:docs` and `ci:test`. "Done" is `ocx exec -- task verify` green, `ocx exec -- task baseline:check` green with every template-owned file untouched, and the owner's requirements proven by named checks:

| Requirement | Proven by |
|---|---|
| Site on the ocx theme, base `/integrations/java/`, like the Rust SDK's | `docs:build` then `ocx-site check --dist dist` exit 0 (C-401, S-401) |
| Usage guides, first class, from the `docs-plan` output | the inventory parity check (C-404) and `docs:check` over every page |
| Library in Java, Kotlin and Groovy | five run examples plus the quickstart, three files each, run by `docsTest` (C-405, C-408, S-402, S-403, S-407) |
| Plugin in the Kotlin DSL and the Groovy DSL | every T5 snippet key cited once, equal to its file, run by T5's functional tests (C-407, C-409, S-404, S-408) |
| Every runnable example bound to a test by a declared key | the binding script, both set differences empty (C-406, S-405, S-406) |
| Recordings are real runs, recorder outside the gate, casts committed only when nothing regenerates them | `docs:record`, `docs_record.py check` (C-413, C-414, S-411, S-412) |
| Claim bridge removable | the self-expiring bridge check (C-402, S-413) |
| Link, layout and accessibility checks without a secret | `ocx-site check`, lychee over built output, Lighthouse four categories at 1 (C-415, S-414, S-415) |
| Deploy not hand-edited | `deploy-site.yml` byte-equal to the template, `baseline:check` green (C-417, S-416) |

## Scope

### In Scope

- `SITE`: package manifest, pnpm workspace with the theme patch, Astro config with the complete sidebar, content generator, styles, Lighthouse driver and budgets, lockfile, and the `.gitignore` rules for generated output.
- `DOCS`: the 28 pages of `RES`, each with its declaration, goal, explicit heading anchors and bound examples.
- The module `EX` with Java 17, Kotlin and Groovy example sources, its tests and its tasks, and one task `:ocx-gradle-plugin:materializeFixture` used by the recording.
- Scripts `doc_examples_jvm.py`, `doc_errors.py`, `doc_facts.py`, `docs_inventory.py`, `docs_bridge.py`, `docs_record.py` with unit tests under `scripts/tests/`, and the repository's markdownlint config `config/markdownlint/docs.jsonc` with its test.
- The recording scripts under `scripts/recordings/`, two committed casts and one GIF.
- `taskfiles/docs.taskfile.yml`, the wiring into `ci:docs` and `ci:test`, `AGENTS.md`, `README.md`, `CHANGELOG.md`, the deviation rows of `agentic/rules/java-library.md` with its grim copies and `grimoire.lock`, and the gate-proof cases.

### Out of Scope

- Any file under `ocx-sdk/src/generated`, and any edit of library or plugin source other than the one new support class in `FT`. A defect there is a finding (rule G).
- `.github/workflows/verify-*.yml`, `deploy-site.yml`, `taskfiles/baseline.taskfile.yml`, `.pre-commit-config.yaml`, `cliff.toml`, `renovate.json`, `CLAUDE.md`: template-owned; a need is a hand-off to the orchestrator.
- The deploy, the Bunny zone, the website release that carries the claim, the hub entry in `ocx-sh/website`, the release workflow, publishing, tags (T7, T8, owner).
- The code-docs gate baselines (`.code-docs*.json`) that T1 named for T6: see open question 1.
- Embedding Javadoc; a Playwright accessibility run beyond Lighthouse (open question 2).
- Pages for the release, for contributing and for generated types: `RES` lists them as out of scope.

## Research

**Research artifact:** [docs_plan_java_sdk.md](../research/docs_plan_java_sdk.md). Facts verified while planning, each from a command run on 2026-12-18:

1. The Rust SDK site is `site/` with pnpm, Astro 7.5.1, Starlight 0.42.4, theme 0.7.0, a content generator `scripts/gen-content.mjs` that turns `docs/` into `site/src/content/docs`, a sidebar listed in full in `astro.config.mjs`, and a one-patch `patchedDependencies` entry. Its gate is an accessibility run, and its `ci:docs` mentions Lighthouse in an `echo`. The Python SDK site is the closer model for the gate: it runs a real Lighthouse driver (`site/scripts/lighthouse.mjs`, `site/lighthouse.budgets.mjs`) with four categories at 1 plus budgets, and installs Chromium in the task with `pnpm exec playwright-core install ${CI:+--with-deps} chromium`.
2. The baseline check `C-014` fails when a repository with a site has a `ci:docs` summary that never says "lighthouse". T1's `ci:docs` satisfies it with an `echo` and a description. T6 replaces the `echo` with the real gate, and the description keeps the word.
3. The baseline check `C-005` fails on an `ocx.toml` group outside `lint`, `test`, `build`, `docs`, `release`. The recorder tools and lychee therefore go into the `docs` group. (T5's `plugin-fixtures` and `plugin-floor` groups hit the same check. Decided: `baseline:check` green on the T5 tip is a precondition of T6, owned by T5 and the orchestrator; T6 does not regroup T5's tools and stops at CW.1 if the precondition fails.)
4. `@ocx-sh/theme` latest is 0.8.0, whose peers are `astro ^7` and `@astrojs/starlight >=0.42.0 <0.43`. Starlight latest is 0.43.3, so the pin stays 0.42.4. The deploy action in the rendered `deploy-site.yml` is the `v0.8.0` SHA `e5c0f5f`, which is the 0.8.0 release commit.
5. The claim for `/integrations/java/` is commit `043a817` on `main` of `ocx-sh/website`, after the 0.8.0 release. It is in `packages/theme/src/nav.json` as `{ "path": "/integrations/java/", "repo": "ocx-sh/ocx-sdk-java", "search": false }` beside the Rust claim. 0.8.0 carries the Rust claim and not this one. The deploy action reads the nav file of its own checkout, so it cannot deploy this site until a release carries the claim. The Rust SDK bridged the same gap with a pnpm patch of `nav.json` and, separately, hand-pinned its deploy action to a `main` SHA; the second act kept `baseline:check` red until the next conventions release. T6 copies the first act only.
6. `ocx.sh/asciinema/asciinema` has releases 3.0.0 to 3.2.1 on the remote index (the local snapshot is stale and lists none); `3.2.1` has linux amd64 and arm64, darwin amd64 and arm64, and no Windows build. `ocx lock` resolves it as an image index. `ocx.sh/asciinema/agg:1.9.0` is the pin `ocx` itself uses. Both ran here (`asciinema 3.2.1`). `asciinema rec` writes asciicast v3 by default. The theme bundles `asciinema-player` 3.15.1, which parses v3.
7. `doc_examples.py` reads a binding key from the first three body lines of a fence or from the line just above it, and from the first ten lines of a test file whose suffix is in its `RUNNERS` table, which has no JVM suffix. The Rust SDK wraps the installed script (`scripts/doc_examples_rs.py`) because `grim install` overwrites an edit. In an `.mdx` page an HTML comment is a build error, so every binding in this plan is the first body line `// doc: <key>`, which `gen-content` strips from the rendered page.
8. No `docs/`, `site/`, `lychee.toml` or `.markdownlint.jsonc` exists; `.gitignore` already ignores `site/node_modules`, `site/dist`, `site/.astro` and `site/src/content`. `README.md` has 38 prose words. `ocx version` prints the version and `ocx --version` exits 64 (the friction log in `RES`).
9. T5's snippet index `FT/snippets/index.json` maps the keys `apply`, `binary-properties`, `project-mode`, `adhoc`, `session`, `exec-task`, `host-independent`, `capture`, `environment`, `custom-task` and `worker` to files; T5's functional tests splice those files verbatim and run them. T6 reads the index as it stands and does not rewrite it.
10. T4's consumer tests run the hand-layer example once per binding. The guide examples are separate files in `EX`, so a guide change never edits a T4 test.

## Technical Approach

### Architecture Changes

```
docs/                          source of truth: 28 pages, .md (two .mdx), declaration comment, binding line in each run fence
site/
  package.json                 pnpm scripts: gen, dev, build, check, lighthouse, test
  pnpm-workspace.yaml          allowBuilds, minimumReleaseAgeExclude, patchedDependencies (the claim bridge)
  patches/@ocx-sh__theme.patch one hunk: the /integrations/java/ claim in nav.json
  astro.config.mjs             base, sidebar (the whole IA), langAlias, plugins: [ocxTheme()]
  scripts/gen-content.mjs      docs -> src/content/docs, twins and llms.txt into public/
  scripts/lighthouse.mjs, lighthouse.budgets.mjs, *.test.mjs
  public/casts/*.cast          the two committed recordings
ocx-docs-examples/             module EX: src/docs/{java,kotlin,groovy}, src/test/java/docs, task docsTest
scripts/doc_examples_jvm.py    DOC-EX-01, -02 over JVM suffixes and T5's index, plus verbatim equality
scripts/doc_errors.py, doc_facts.py, docs_inventory.py, docs_bridge.py, docs_record.py
scripts/recordings/*.sh        the commands the recorder runs; docs/assets/*.gif from agg
taskfiles/docs.taskfile.yml    check, build, links, lighthouse, examples, bridge, record, render, clean, serve
```

```mermaid
flowchart LR
  accTitle: How a page, its example and its test stay bound
  accDescr: A page fence carries a key on its first line. The binding script finds the same key in a source file of the examples module or in the plugin snippet index, compares the text, and the Gradle test runs that source. The recorder reads the same sources but is never part of the gate.
  P["docs page<br/>[fence, key line]"] -->|"key"| S["example source<br/>[EX or FT snippet]"]
  S -->|"docsTest, functionalTest"| T["test in ci:test"]
  P -->|"doc_examples_jvm.py"| B["ci:docs: sets and text equal"]
  S -.->|"docs:record only"| R["cast, GIF<br/>[not in the gate]"]
```

**The generator feedback rule (rule G).** A builder edits no file under `ocx-sdk/src` or `ocx-gradle-plugin/src/main`, and edits no existing file of `FT`. A page that cannot be written because the library or the plugin misbehaves is a finding in `FINDINGS/<pipeline>.md`, one block per defect: the page and key, the command that shows it, the observed and the documented result. The step returns `blocked` for that page only.

**Honest-statement rule.** A page states only what a test, a source file or a command of this repository shows. Every number on a page (a version, a default, a limit, a variable name) is either read by `doc_facts.py` from its source or is absent.

### Key Decisions

| Decision | Rationale |
|---|---|
| The site mirrors the Rust SDK's directory (`site/`), package manager (pnpm 11.22 from `ocx.toml`), Astro 7.5.1, Starlight 0.42.4 and `gen-content.mjs`. The theme is 0.8.0, the release that matches the template's deploy action pin. | One toolchain across the SDK family; the theme and its deploy action version together. 0.7.0 would pair with an older action than the template pins. |
| The claim bridge is a one-hunk pnpm patch of the theme's `nav.json`, plus `scripts/docs_bridge.py` that fails, with the removal steps, once a theme release carries the claim (patch failure, duplicate claim or version mismatch). The deploy workflow is never edited. | The patch lets `ocx-site check` and the build accept the base path. The expiry check forces its removal on the first theme release with the claim. Not touching `deploy-site.yml` keeps `baseline:check` green, which the Rust SDK's hand-pinned action did not. |
| The patch carries the claim only. The five accessibility patches the Rust SDK carries are not copied. | The gate here is Lighthouse accessibility at 1, which the Python SDK passes on an unpatched theme. A defect Lighthouse finds is fixed then, with a `shortcut:` comment, not in advance. |
| Pages are Markdown. Languages are one `###` heading each under the example's `##` heading. Only the two quickstarts, which embed a recording, are `.mdx`. | Tabs and the terminal component need MDX; headings cost no component, keep the twin plain and avoid DOC-EX-26. Two `.mdx` pages carry the one component. |
| Binding is the first body line `// doc: <key>` of every run fence; `gen-content` strips it from the page. Fence tiers are `java-run`, `kotlin-run`, `groovy-run`, `properties-run` and `<lang>-no-run`; `langAlias` maps them to the base grammar. | Works in `.md` and `.mdx` alike; the Rust SDK's `rust-run` alias is the precedent. |
| Library examples are real files in the module `EX`. The page fence equals the region between `// doc-begin` and `// doc-end`. A Gradle task runs them. Plugin examples are T5's snippet files, which T5's functional tests run; their keys are the index keys, declared in T5's index and read by the wrapper. | One mechanism per surface; no second copy of the plugin snippets (the mandate and the T5 hand-off). The index is the declaring file for the plugin keys, a deviation from "key in a test header" recorded in the rule. |
| Examples that need a registry are not run. A failing call is made deterministic with `OCX_OFFLINE`. The download example is `java-no-run` with a paired marker that names `ProvisionTest`. | The repository has no test registry. DOC-EX-06 allows a no-run snippet that states why. |
| Javadoc is linked, not embedded, and no URL is written before a release exists. `reference/library` names the Javadoc jar each release carries and gives the local build command. | The Rust SDK links docs.rs. javadoc.io serves a Central artifact only after it is published. Embedding a second site breaks the theme, the layout check and the Lighthouse budgets. |
| Recordings: one cast of the library quickstart and one of the plugin's second run `UP-TO-DATE`, recorded by `task docs:record` from `scripts/recordings/*.sh`, committed, rendered once to a GIF for the README. | Nothing in `ci:*` or `docs:build` regenerates a cast, so DOC-EX-13 allows the commit. The recorder is not run by any gate, so DOC-EX-11 holds. |
| The Lighthouse driver is the Python SDK's, trimmed, with the website's `content` budgets as ceilings. `ci:docs` therefore names and runs Lighthouse for real. | Baseline `C-014`; the same pipeline three sibling sites run. |
| Link check over built output: lychee, offline, with fragments, over a staged copy where `integrations/java` is the `dist` directory. | Astro has no strict mode; `ocx-site check` covers links that leave every claim, not a dead fragment or page inside this one. |
| Markdown twins and `llms.txt` come from `gen-content` into `public/`. | DOC-AGENT-01 and -04 (SHOULD), a few lines in a script that exists anyway. |

### Spec deltas

- 2026-12-18 D1: `domElements` is 925, the website's `content` value since 2026-11-13 (the theme skill's table still says 800); no page has a cap above it.
- 2026-12-18 D2: `htmlBytes` stays 14,200; `library/errors-and-retry` is split into `library/errors` and `library/retry`, with no stub at the old slug.
- 2026-12-18 D3: `provide-ocx` shows one `-no-run` download fence; `custom-task` gives the Java class (`plugin/java-task`) and the worker (`plugin/worker`) their own pages; the errors and retry fences start at the call. The inventory is 27 pages.
- 2026-12-18 D4: a per-page script cap of 12 KiB for `/start/library/` and `/start/plugin/` (measured 11,590 B, the Terminal player chunk), below the website's 13.5 KiB; every other page keeps 11 KiB.
- 2026-12-18 D5: a browser that cannot start fails `docs:lighthouse` with one line that names `ocx exec -g docs -- pnpm exec playwright-core install --with-deps chromium` (S-415).

## Component Contracts

Every id appears in a pipeline's Scope cell and in at least one step's tests. A contract delivered by the contract wave is proven again end to end by P7.

- **C-401** Site scaffold and build. `SITE` builds with `ocx exec -g docs -- pnpm install --frozen-lockfile` and `pnpm build`. `astro.config.mjs` has `base: '/integrations/java/'`, `trailingSlash: 'always'`, no `site`, `plugins: [ocxTheme()]`, `devToolbar` off, `editLink` to `ocx-sh/ocx-sdk-java/edit/main/docs/`, a `social` link, the complete sidebar of `RES` in six groups plus Troubleshooting, and the `langAlias` map. `package.json` has no `packageManager` field or one equal to the `ocx.toml` pnpm pin (baseline `Q7`). `pnpm check` is `ocx-site check --dist dist` and exits 0 with 28 pages. Red: set `base` to another path; the build stops with "is not a claim path".
- **C-402** Claim bridge. `site/patches/@ocx-sh__theme.patch` changes only `src/nav.json`, adding the claim line after the Rust claim; `pnpm-workspace.yaml` names it under `patchedDependencies` and excludes `@ocx-sh/theme@0.8.0` from the release-age wait. The task `docs:install` runs `pnpm install --frozen-lockfile` and, when pnpm fails (a patch that no longer applies, an unused patch after a theme bump), runs `scripts/docs_bridge.py explain` and exits 1; `docs:build` and `docs:bridge` both depend on it, so the bridge never reads a missing `node_modules`. `scripts/docs_bridge.py check` runs after the install and reads only the installed, patched `site/node_modules/@ocx-sh/theme/src/nav.json`, the patch text and `site/pnpm-lock.yaml`: it exits 0 while the claim appears exactly once, the patch changes only `src/nav.json` and adds exactly that line, and the locked theme version equals the version in the `patchedDependencies` key. It exits 1 with one line naming the three things to remove (the patch file, the workspace entry, the version-pin note) when the claim appears twice (a theme that carries it plus the patch), when the locked theme version differs from the patch key, or when the patch holds a second hunk. A theme release that carries the claim therefore trips the gate in one of three ways (patch failure, duplicate claim, version mismatch), each ending in the same removal line. `deploy-site.yml` is not touched. Red: duplicate the claim line in a copy of the installed `nav.json`; the check exits 1.
- **C-403** Content generator. `gen-content.mjs` turns `DOCS` into `SITE/src/content/docs`: strips the two declaration comments (`<!--` and `{/*` forms), the leading `// doc: <key>` line of every fence, and the `// doc-begin` markers if a page shows them; takes the title from the H1 (stripping code ticks and a trailing `{#id}`); rewrites relative `.md` and `.mdx` links to directory links; writes `404.md`; copies `.md` and `.mdx`; writes `public/<slug>.md` as a Markdown twin of every page, `.md` and `.mdx` alike (for an `.mdx` page it also drops the `import` lines, the component tags such as `<Terminal ... />` and the `{/* */}` declaration, so the twin is plain Markdown), and `public/llms.txt` in the spec shape (`# title`, a `> ` summary line, `## ` sections of links). `node --test site/scripts/*.test.mjs` covers each transform. Fixture cases: an `.md` page, an `.mdx` page with an import and a component, a link to `start/library.mdx` and one to `reference/library.md`. Red: leave one key line in a fixture page; the test fails.
- **C-404** Inventory parity. `scripts/docs_inventory.py check` exits 0 only when the set of pages on disk under `DOCS`, the set of sidebar slugs in `astro.config.mjs` and the set of paths in the inventory table of `RES` are equal after one normalisation (a trailing `.md` or `.mdx` becomes the slug; `RES` lists the two start pages as `.md` and states they are `.mdx`), every page has `doc_type` in its first 12 lines and `doc_tier` where the type needs one, the declaration matches the type column of `RES`, and every `##` heading that another page links to has an explicit `{#kebab-id}`. Red: delete one page; the check names it and the sidebar entry.
- **C-405** Example module. `EX` (unpublished) applies Kotlin and Groovy like `ocx-sdk-consumers`, compiles Java with `--release 17`, depends on the `:ocx-sdk` jar on the class path, and holds `src/docs/java`, `src/docs/kotlin`, `src/docs/groovy` (default package, one example per file) and `src/test/java/docs`. `DocExample.run(key, body)` is the one support class: it runs the body and, on failure, rethrows with the key and the page path found by searching `DOCS` for the key (DOC-EX-07). The task `docsTest` runs the tests tagged `docs` on Temurin 17, reads `OCX_SDK_TEST_BINARY` (fails naming it when unset) and passes it to the test JVM as `OCX_BINARY_PIN`. `task test:docs` resolves the accepted binary with `task test:binary BINDING=ocx` and runs `docsTest` through `scripts/gradle_run.py --legs 17`. The module is outside Error Prone, NullAway, Checkstyle and the dependency gate (a deviation row, as the consumer module's). Red: make one example throw; the failure text names its key and page.
- **C-406** Binding script. `scripts/doc_examples_jvm.py` wraps the installed `doc_examples.py` the way `../ocx-sdk-rust/scripts/doc_examples_rs.py` does: it adds `.java`, `.kt`, `.kts`, `.groovy` to `RUNNERS`, refuses `--harness`, and adds two modes. `--keys` runs DOC-EX-01 and DOC-EX-02 over `DOCS` and the trees `EX/src/docs` and `FT/snippets`, where the keys declared by `// doc: <key>` in the first ten lines of an `EX` file and the keys of `FT/snippets/index.json` form the declared set; both set differences must be empty. `--verbatim` compares each run fence body (key line removed) with the region of its source: for an `EX` file the lines between `// doc-begin` and `// doc-end`, for an index key the whole file, both after trimming trailing whitespace and a final newline; a difference prints `page:line: DOC-EX-07: fence <key> differs from <file>` with the first differing line. A `-no-run` fence needs the paired marker `<!-- doc-norun: <reason> -->` and `<!-- /doc-norun -->` (DOC-EX-06) and carries no key; the one exception is a plugin index key that no test runs (see `--tests`), whose fence stays `-no-run` with a reason that starts `<index key>.<language>:`, which `--keys` counts as the citation. **The test half** (`--tests`) closes the binding: every `EX` key must appear as a `DocExample.run("<key>"` literal under `EX/src/test/java/docs`, and every `FT/snippets/index.json` key must appear in a fixture template under `FT/fixtures` or a call of `SnippetLibrary` or `FixtureProject` in the functional-test sources (the marker form is read from T5's tree in CW.5); an `EX` key with no test, or an index key no fixture splices and no test reads, exits 1 naming the key and, for an index key, says to record a finding for T5 or to mark the fence `-no-run` as above (DOC-EX-06) and never tag it run. A mode `--tags` checks the info string of every fence in every page, `.md` and `.mdx`, against the `allowed_languages` of the repository's markdownlint config (C-416). **Scoped mode:** under `PAGES`, `--keys`, `--verbatim` and `--tests` run page-to-source only (the fences of the named pages against their sources and tests) and skip the orphan direction (a source or index key no page cites); the full both-way diff runs unscoped in `docs:check` and so in `ci:docs`, and in P7. The unscoped run is red by construction between the wave and the landing of P1 and P3 (the three `StartLibrary` keys and the T5 keys have no page yet), so a pipeline step never runs it unscoped; P7 does. Plugin keys are written `<index key>.<language>` (`apply.kotlin`, `apply.groovy`, `custom-task.java`, `binary-properties.properties`). Red: change one character in a fence; `--verbatim` names the page and key. Red: add a key to a source with no page; `--keys` reports the orphan. Red: an `EX` example whose key no `DocExample.run` names; `--tests` reports it. Unit tests cover the scoped mode (an orphan source key is silent under a page list and reported without one).
- **C-407** Plugin snippet binding. Every key of `FT/snippets/index.json` and every language it lists is cited by exactly one fence of the plugin pages, and `--verbatim` holds. The assignment is: `start/plugin` cites `apply`, `project-mode`, `exec-task`; `plugin/tools` cites `binary-properties`, `adhoc`, `session`; `plugin/exec-task` cites `host-independent`; `plugin/custom-task` cites `custom-task` (Java, Kotlin, Groovy) and `worker` (Java); `plugin/configuration-time` cites `capture`, `environment`. A snippet T5 adds later is cited by the page that fits or the check fails. A fence counts as run only when `--tests` finds a fixture or test that uses its key; the T5 text names fixtures that splice `apply`, `project-mode`, `exec-task`, `adhoc`, `capture` and the custom-task and worker keys, and none yet for `binary-properties`, `session`, `host-independent` and `environment`: CW.5 reads T5's tree, and a key with no use is a finding for T5 (written to `contract_wave.md`) and its fence is `-no-run` until a test exists. Red: drop the `worker` fence; `--keys` names `worker.java`.
- **C-408** Library guide examples. Each of the five guide examples exists in Java, Kotlin and Groovy, runs on Temurin 17 through `docsTest`, exits 0 and prints the stated shape: `provide-adopt` the source and version of the adopted binary, `session-config` the applied session with the secret redacted, `errors-call` an `OcxFailedException` branch taken by exit code on a call that fails because `OCX_OFFLINE` is set, `errors-retry` that the retried call ran once and was not retried because the error is not marked retryable, `stream-bound` that the output limit stops the call. The exact exit code and strings are read from the first run and written into the page and the assertion together. The download example is `java-no-run`, `kotlin-no-run`, `groovy-no-run` with the marker naming `ProvisionTest`. Red: rename a method the example calls; `docsTest` fails naming the key and page.
- **C-409** Plugin guides complete. The five plugin pages cover UC-02 and UC-07 to UC-10, quote only members of the design's public API, state the Gradle and Java floor, and the cancellation limitation recorded by T5 (`CancelTest`, C-322) if T5 recorded `interrupts=false`. Check: `doc_facts.py names docs/plugin docs/start/plugin.mdx` and the `--keys` set of C-407.
- **C-410** First steps. `start/library.mdx` and `start/plugin.mdx` state their preconditions above the first fence (JDK 17 or later, `ocx` 0.7.0 or later checked with `ocx version`, for the plugin an `ocx.toml`), hold at most four fences on one reader path (one language, or one DSL, chosen; sibling `###` fences of the other languages count once per `##` section) from the first `##` heading to the first result fence (tagged `console` or `text`), the `ocx.toml` fence of the plugin page included, end in one printed or visible result, link the matching troubleshooting entry for a refused `ocx` and for a missing JDK, and embed the recording below the result. `docs/index.md` is a `landing` page that reaches both quickstarts in one link each. Check: `page_type.py`, `landing_check.py`, and the fence count, which is a page-shape clause of `docs_inventory.py check` (with a fixture of five fences that fails) and so runs in `docs:inventory` and `docs:check`. `RES` counts the three languages inside its four-fence budget on the same one-path reading.
- **C-411** Error pages bound to sources. `scripts/doc_errors.py check` reads every troubleshooting entry's marker `<!-- error: <module>:<Symbol> -->`, where module is `sdk` or `plugin` and Symbol is an enum constant, exception class or hint key; fails when a marker names a symbol absent from `ocx-sdk/src/main` or `ocx-gradle-plugin/src/main`, when a symbol of the maintained list (every constant of `OcxProvisionException.Kind`, every exception class the library and plugin throw to callers, every hint of the plugin's table) has no entry, and when an entry does not quote, in order, each fixed run of the message literals of its symbol (text between placeholders). Red: rename one `Kind` constant in a scratch copy; the check names the entry.
- **C-412** Facts and names. `scripts/doc_facts.py` has two modes. `facts` compares the statements of the reference pages with their records: the tested `ocx` version with `ocx-sdk.tested-ocx` of `gradle.properties`, the Java floor with the toolchain setting, the Gradle floor and lines with `ocx-gradle-plugin/gradle-matrix.json`, the coordinates with the publication block. `names` takes page paths and fails on a backticked qualified or constant name (`sh.ocx.sdk.Ocx`, `OCX_BINARY_PIN`, `sh.ocx.binary`, `ocxLock`) that no source, property file or task registration of the repository contains. Red: misspell one variable on a page; `names` names the page and line.
- **C-413** Recording scripts and casts. `scripts/recordings/library-quickstart.sh` and `scripts/recordings/plugin-incremental.sh` each start with `# cast-of: <bound key>` and run real commands in a scratch directory with a clean prompt and a fixed home path: the first runs the quickstart example with `java -cp ocx-sdk.jar StartLibrary.java`, the second materializes the T5 fixture `kts-basic` and runs its tool task three times (run, `UP-TO-DATE`, then after `clean` `FROM-CACHE`) with the pinned Gradle distribution. `task docs:record` records each with `asciinema rec` at 110 columns by 24 rows and an idle limit, from the `ocx.toml` pin; `task docs:render` renders the GIF of one cast with `agg`. The casts are `site/public/casts/library-quickstart.cast` and `plugin-incremental.cast`; the GIF is `docs/assets/plugin-incremental.gif`. Check: `docs_record.py check`.
- **C-414** Recorder out of the gate. `docs_record.py check` exits 0 only when: no task reachable from `verify`, `ci:*` or `docs:build` runs `asciinema`, `agg` or `docs:record`; each cast header says `"version": 3`; each cast has a script with a `cast-of` key that exists in the example set (or the script header carries `# cast-pending: <reason>` and then no cast and no embed exists, see P1); no cast event text holds an absolute home path, the host name or a user name; every `<Terminal>` on a page has no `autoPlay` prop and no `controls` override, a `src` that starts with `/` and resolves to a file `site/public<src>`, and every committed cast is embedded by some page; the script, cast and GIF names match. Red: add `docs:record` to `ci:docs` in a scratch copy; the check fails naming the task.
- **C-415** Site gates without a secret. `docs:build` runs `ocx-site check`. `docs:links` stages `integrations/java` as a link to `site/dist` and runs `lychee --offline --include-fragments --root-dir <stage>` over it, with an exclusion list for `frag/` pages. `docs:lighthouse` builds, serves with `astro preview` under the base and audits every built HTML page except `frag/` and `404`, mobile, four categories at score 1 plus the website's `content` budgets as ceilings (HTML 14,200 bytes, scripts before input 11 KiB, total 147 KiB, DOM 800 elements), a failing page rerun to three runs. `node --test` covers the budgets and page discovery. Red: add 900 empty list items to a page; Lighthouse fails on `dom-size` naming the route.
- **C-416** Tasks and wiring. `taskfiles/docs.taskfile.yml` has `check`, `install`, `build`, `links`, `lighthouse`, `examples`, `bridge`, `inventory`, `sources`, `serve`, `clean`, `record`, `render`; `PAGES` narrows `check` and `sources` as in the Python SDK. `docs:check` runs the docs-quality scripts, `doc_examples_jvm.py` (`--keys`, `--verbatim`, `--tests`, `--tags`), `links_raw.py` and markdownlint with the repository's own config `config/markdownlint/docs.jsonc` (the vendored `markdownlint.jsonc` of the docs-quality skill allows no `java`, `kotlin`, `groovy` or `properties` tag and `grim install` overwrites an edit, so the repository copy holds the vendored rules plus the tier list `java`, `kotlin`, `groovy`, `properties` and their `-run` and `-no-run` forms; markdownlint's `docs/**/*.md` glob skips the two `.mdx` pages, whose fence tags `--tags` checks). `docs:sources` runs `doc_errors.py check`, `doc_facts.py facts` over the reference pages, `doc_facts.py names` over `docs/`, `docs_record.py check` and `pnpm --dir site test` (node tests of the generator and the Lighthouse budgets; they need no install). `ci:docs` runs `docs:check`, `docs:sources`, `docs:inventory`, `docs:bridge`, `docs:build`, `docs:links`, `docs:lighthouse`; its description says Lighthouse. `docs:examples` stays a task for direct use and is part of `docs:check`. `ci:test` gains `test:docs` after the tasks T3 to T5 added. `task --list-all` names every task above. Red: remove `docs:lighthouse` from `ci:docs`; `baseline:check` fails with `C-014`. Red: remove `docs:sources` from `ci:docs` in a scratch copy; `test_task_surface` fails naming it.
- **C-417** Deploy boundary. T6 edits no template-owned file. `deploy-site.yml` is byte-equal to the template render at `_commit: v0.3.8`. The hand-offs for the deploy are in Notes. Check: `ocx exec -- task baseline:check` and `git diff --stat <start>..HEAD -- .github/workflows taskfiles/baseline.taskfile.yml` empty.
- **C-418** Reference route for the API. `reference/library` documents coordinates, packages, the `module-info` name, Java floor, tested `ocx`, the environment variables the library reads, the stability policy, the family of generated commands and the route to item-level API: the Javadoc jar of each release and `task gradle:run -- :ocx-sdk:javadoc`. It holds no external API URL until the owner adds one after the first release. Check: `doc_facts.py facts`; `grep -n 'javadoc.io' docs` prints nothing.
- **C-419** Local runs and Windows. Every new script reads and writes UTF-8 with `pathlib`, runs on Windows Python, and has a unit test run by `scripts:test`. The site build and the example module run on Linux only. Check: the unit tests run once on the Windows host through the repository's wintest staging (`task test:windows`, skipped without `OCX_WINTEST_DIR`).

## User-Experience Scenarios

| ID | Action | Expected outcome | Error cases |
|---|---|---|---|
| S-401 | A reader opens `/integrations/java/`. | The landing page names both products and links the two quickstarts, one link each; `ocx-site check` exits 0; the page has four Lighthouse categories at 1. | A dead sidebar slug or link: the build or `docs:links` fails naming the page. |
| S-402 | A Java developer follows `start/library`: checks `ocx version`, copies the Java example and runs it. | The program prints one line with the `ocx` version; the page states the JDK and `ocx` preconditions first. | `ocx` below 0.7.0: the page links `troubleshooting/ocx-version` for the refusal. |
| S-403 | The same reader chooses Kotlin or Groovy. | The Kotlin and Groovy examples print the same line; each is run by `docsTest`. | A language file that differs from its fence: `--verbatim` names page and key. |
| S-404 | A Gradle user follows `start/plugin` in the Kotlin or the Groovy DSL. | The `apply`, `project-mode` and `exec-task` snippets equal T5's files and run in T5's functional tests; the task writes its output file; a second run is `UP-TO-DATE`. | No JDK or Gradle below the floor: the page links `troubleshooting/plugin-setup`. |
| S-405 | A contributor edits one character of a fence. | `docs:examples` exits 1 with `page:line: DOC-EX-07: fence <key> differs from <file>`. | none |
| S-406 | A contributor adds a source key no page cites, or a run fence with no source. | The set difference is non-empty and the script exits 1 naming the orphan. | none |
| S-407 | A library API call changes in a way the guides do not follow. | `docsTest` fails; the message names the example key and the page path. | A missing `OCX_SDK_TEST_BINARY`: the task fails naming the variable and `task test:docs`. |
| S-408 | A T5 snippet key has no page, or a page cites a key T5 does not have. | `--keys` exits 1 naming the key and language. | none |
| S-409 | A message constant or exception class is renamed or added. | `doc_errors.py check` exits 1 naming the entry or the missing entry. | A message with a placeholder only: the entry quotes the fixed runs and the check accepts it. |
| S-410 | A page names a variable, property or class that does not exist. | `doc_facts.py names` exits 1 with page and line. | A fact page that disagrees with `gradle.properties`: `facts` exits 1. |
| S-411 | A maintainer runs `task docs:record`. | Two casts are written from real runs; running `ocx exec -- task verify` with the recorder tools absent gives the same result as with them. | A command in a script fails: the cast is not written and the task exits non-zero. |
| S-412 | A cast holds `/home/<user>`, a version 2 header, or a page sets `autoPlay`. | `docs_record.py check` exits 1 naming the file. | none |
| S-413 | The theme release that carries the claim is installed (the pin bumped, or the patch applied over a theme that has it). | `docs:install` or `docs_bridge.py check` exits 1 and says to remove the patch, the workspace entry and the version pin note. | A patch that changes more than `nav.json`: the check exits 1. |
| S-414 | A page links a page or a heading that does not exist. | `docs:links` exits 1 naming source and target. | The sidebar's `frag/` pages are excluded by name, never by a wildcard over real pages. |
| S-415 | A page grows over the HTML budget or a category drops. | `docs:lighthouse` exits 1 naming route, audit, actual and wanted value. | A browser that cannot start: the task fails with the install command, it never passes silently. |
| S-416 | The orchestrator runs `baseline:check` after T6. | It exits 0; `deploy-site.yml` is unchanged. | A hand-edited template file: it exits 1. |
| S-417 | An agent fetches `/integrations/java/start/library.md` (an `.mdx` page) and `/integrations/java/llms.txt`. | Both exist in `dist`; the twin holds the page without declaration lines, key lines, import lines or component tags; `llms.txt` starts with `# ` and a `> ` summary and links the page's directory URL. | none |
| S-418 | A reader with no checkout of this repository follows each quickstart end to end from the built pages only, handed what a release would give: a staged local Maven repository holding the `ocx-sdk` jar and the plugin (built by the builder beforehand and passed as a path), and an `ocx` binary. | Both reach their result; every stumble is recorded in a friction note and fixed in the page. | The page's local-build route needs the checkout, so the run uses the staged repository; the friction note records that the route is untested until the first release. |
| S-419 | A contributor runs the new script tests on Windows. | They pass or are recorded as not run with the reason. | A path or encoding failure: fixed in the script. |
| S-420 | A reader on the CI and offline pages copies a command or a variable. | Every name exists in the sources; the page states which commands need a network. | A name that does not exist: `names` fails. |

## Interface changes

No `ocx` command and no wire format changes. This plan adds task names, scripts, one Gradle task and Gradle property, the page conventions and the site's package scripts as new repository surfaces. The public Java and Gradle API are the ADRs'; not restated.

::::interface-change[T6 task names]{#ic-t6-tasks surface=repo-tasks kind=added compat=compatible}
| Task | Meaning |
|---|---|
| `docs:check` | docs-quality scripts in rule order, example binding, markdownlint with the repository config, over the published pages (`PAGES` narrows) |
| `docs:sources` | pages against sources and records (`doc_errors.py`, `doc_facts.py`), recorder check, site node tests (`PAGES` narrows) |
| `docs:examples`, `docs:inventory`, `docs:install`, `docs:bridge` | binding, verbatim and test-half check, page-sidebar-inventory parity and page shape, locked install with the bridge explanation, claim bridge expiry |
| `docs:build`, `docs:links`, `docs:lighthouse` | site build with `ocx-site check`, lychee over built output, Lighthouse four categories and budgets |
| `docs:record`, `docs:render` | record the casts from real runs, render the GIF; never part of a gate |
| `docs:serve`, `docs:clean` | local server, remove build output |
| `test:docs` | run the example module on the accepted binding |

:::example[Check one page while writing it]{#ex-t6-check mode=pseudo shape=cli}
```console
$ ocx exec -- task docs:check PAGES="docs/library/session.mdx"
<runs the docs-quality scripts over that page; exit 0>
```
:::
::::

:::evidence[Task surface is checked by the task-surface test]{#ev-t6-tasks level=black-box source=planned result=not-run covers=ic-t6-tasks step=I.1}
Test: task_list_all_names_every_t6_task
Step I.1 extends `scripts/tests/test_task_surface.py` and `scripts/tests/test_agents_md.py`.
:::

::::interface-change[T6 page conventions]{#ic-t6-pages surface=docs-format kind=added compat=compatible}
| Convention | Rule |
|---|---|
| Declaration | two comment lines in the first 12 lines; `{/* */}` in the two `.mdx` pages |
| Run fence | tier `java-run`, `kotlin-run`, `groovy-run`, `properties-run`; first body line `// doc: <key>` |
| No-run fence | tier `<lang>-no-run` inside `<!-- doc-norun: <reason> -->` and `<!-- /doc-norun -->` |
| Plugin key | `<index key>.<language>` |
| Error entry | marker `<!-- error: <module>:<Symbol> -->` under the heading |
| Heading anchor | explicit `{#kebab-id}` on every heading another page links to |

:::example[A bound library example on a page]{#ex-t6-fence mode=pseudo shape=code}
````markdown
```java-run
// doc: start-library-java
import sh.ocx.sdk.Ocx;

public class StartLibrary {
    public static void main(String[] args) {
        System.out.println("ocx " + Ocx.discover().about().getVersion());
    }
}
```
````
:::
::::

:::evidence[Fence text equals its source]{#ev-t6-fence level=unit source=planned result=not-run covers=ic-t6-pages step=CW.5}
Test: verbatim_reports_the_first_differing_line
Step CW.5 writes it over fixture pages and sources under `scripts/tests/fixtures/docs/`.
:::

::::interface-change[T6 Gradle surface and environment]{#ic-t6-gradle surface=repo-config kind=added compat=compatible}
| Name | Where | Meaning |
|---|---|---|
| `:ocx-docs-examples:docsTest` | Gradle task | runs the guide examples on Temurin 17 |
| `:ocx-gradle-plugin:materializeFixture` with `-Pocx.fixture`, `-Pocx.out` | Gradle task | writes a T5 fixture project, snippets spliced, into a directory for the recording |
| `OCX_SDK_TEST_BINARY` | environment, set by `test:docs` | accepted `ocx` binary; the task passes it on as `OCX_BINARY_PIN` |

:::example[Run the guide examples]{#ex-t6-docstest mode=pseudo shape=cli}
```console
$ ocx exec -- task test:docs
<resolves the accepted binary, runs docsTest on Temurin 17; exit 0>
```
:::
::::

:::evidence[Examples fail naming page and key]{#ev-t6-docstest level=black-box source=planned result=not-run covers=ic-t6-gradle step=CW.4}
Test: DocExampleTest.failureNamesKeyAndPage
Step CW.4 writes it before `DocExample`.
:::

:::not-verified{#nv-1}
- The library, the plugin and every example are written by T3 to T5; every code sample in this plan is a sketch until CW.4 compiles the first three examples and the pipelines run the rest. Method names such as `about().getVersion()` are read from the committed tree by the builder.
- Whether T5's `FixtureProject` can be called from a `main` method is unproven; CW.4 proves it or records the fallback.
- The wall-clock of the Lighthouse run over 24 pages and the HTML size of the three-language pages are unmeasured until P7.
- `ocx-sh/website` carries the claim only on `main`; whether the next theme release is 0.9.0 and whether the deploy action carries it is not known. The bridge check is written to expire on the first release that carries it, whatever its number.
- The cast of the plugin needs Gradle, the warm store and the local plugin repository on the machine that records. The CI docs job has none of them and never records.
:::

## Parallelization

The contract wave runs first. P2, P3, P4, P5 and P6 are file-disjoint and run in wave 1. P3 cites only T5's snippets and links the plugin quickstart by path, so it needs no recording. P1 embeds the two casts, so P1 waits for P6; if P6.3 returns `infeasible`, P1.2 omits the Terminal and the plugin script keeps `# cast-pending: <reason>` (C-413, C-414), so no page ever points at an absent cast. P7 owns every composing file and runs last. A pipeline never edits a contract-wave file, never edits a hub file (`taskfile.yml`, `taskfiles/*`, `ocx.toml`, `ocx.lock`, `settings.gradle.kts`, build files, lockfiles, `gradle/verification-metadata.xml`, `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `grimoire.lock`), and commits nothing generated.

| Pipeline | Scope | Expected Files | Wave | Depends on | Marks | Status |
|----------|-------|----------------|------|------------|-------|--------|
| P1 | Covers C-410, S-401, S-402, S-403, S-404 | `docs/index.md`, `docs/start/library.mdx`, `docs/start/plugin.mdx`, `.agents/plans/t6_findings/p1.md` | 2 | P6 | | merged |
| P2 | Covers C-408, S-407 | `docs/library/provide-ocx.mdx`, `docs/library/session.mdx`, `docs/library/errors.mdx`, `docs/library/retry.mdx`, `docs/library/stream-and-cancel.mdx`, `ocx-docs-examples/src/docs/java/Provide*.java`, `ocx-docs-examples/src/docs/java/Session*.java`, `ocx-docs-examples/src/docs/java/Errors*.java`, `ocx-docs-examples/src/docs/java/Stream*.java`, `ocx-docs-examples/src/docs/kotlin/**`, `ocx-docs-examples/src/docs/groovy/**` (files other than the wave's `StartLibrary`), `ocx-docs-examples/src/test/java/docs/library/**`, `.agents/plans/t6_findings/p2.md` | 1 | — | | merged |
| P3 | Covers C-407, C-409, S-408 | `docs/plugin/tools.mdx`, `docs/plugin/exec-task.mdx`, `docs/plugin/custom-task.mdx`, `docs/plugin/configuration-time.mdx`, `.agents/plans/t6_findings/p3.md` | 1 | — | | merged |
| P4 | Covers S-420 | `docs/ci/reproducible-builds.md`, `docs/ci/offline-and-mirrors.md`, `docs/concepts/layers.md`, `docs/concepts/plugin-cache.mdx`, `.agents/plans/t6_findings/p4.md` | 1 | — | | merged |
| P5 | Covers C-411, C-412, C-418, S-409, S-410 | `docs/reference/library.md`, `docs/reference/plugin.md`, `docs/reference/compatibility.md`, `docs/troubleshooting/index.md`, `docs/troubleshooting/find-ocx.md`, `docs/troubleshooting/ocx-version.md`, `docs/troubleshooting/lock-and-offline.md`, `docs/troubleshooting/download.md`, `docs/troubleshooting/plugin-setup.md`, `.agents/plans/t6_findings/p5.md` | 1 | — | | merged |
| P6 | Covers C-413, C-414, S-411, S-412 | `scripts/docs_record.py`, `scripts/tests/test_docs_record.py`, `scripts/recordings/library-quickstart.sh`, `scripts/recordings/plugin-incremental.sh`, `site/public/casts/library-quickstart.cast`, `site/public/casts/plugin-incremental.cast`, `docs/assets/plugin-incremental.gif`, `.agents/plans/t6_findings/p6.md` | 1 | — | hard | merged |
| P7 | Covers C-401, C-402, C-403, C-404, C-405, C-406, C-415, C-416, C-417, C-419, S-405, S-406, S-413, S-414, S-415, S-416, S-417, S-418, S-419 | `taskfile.yml`, `taskfiles/docs.taskfile.yml`, `taskfiles/test.taskfile.yml`, `scripts/gate_proof.py`, `scripts/tests/test_gate_proof.py`, `scripts/tests/test_task_surface.py`, `scripts/tests/test_agents_md.py`, `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `.claude/rules/java-library.md`, `.opencode/rules/java-library.md`, `grimoire.lock`, `config/markdownlint/docs.jsonc` (only if a tag list change is needed), `.agents/plans/t6_findings/p7.md` | 3 | P1, P2, P3, P4, P5, P6 | | merged |

```mermaid
graph TD
    accTitle: Pipeline waves of T6
    accDescr: The contract wave runs first. P2, P3, P4, P5 and P6 run in parallel in wave 1. P1 waits for the recordings of P6 and runs in wave 2. P7 integrates in wave 3.
    CW["Contract wave CW: site scaffold, page skeletons, example module, scripts, tasks"]
    subgraph W1["Wave 1 - parallel"]
        P2["P2 library guides"]
        P3["P3 plugin guides"]
        P4["P4 integration and concepts"]
        P5["P5 reference and troubleshooting"]
        P6["P6 recordings"]
    end
    subgraph W2["Wave 2"]
        P1["P1 first steps and landing"]
    end
    subgraph W3["Wave 3"]
        P7["P7 integration"]
    end
    CW --> P2
    CW --> P3
    CW --> P4
    CW --> P5
    CW --> P6
    P6 --> P1
    P1 --> P7
    P2 --> P7
    P3 --> P7
    P4 --> P7
    P5 --> P7
    P6 --> P7
```

**Page to pipeline map** (the `RES` inventory; `Type` and `Tier` are the declarations each page carries, `none` where the type needs no tier):

| Page | Type | Tier | Pipeline | Step |
|---|---|---|---|---|
| `docs/index.md` | landing | first-steps | P1 | P1.3 |
| `docs/start/library.mdx` | how-to | first-steps | P1 | P1.1 |
| `docs/start/plugin.mdx` | how-to | first-steps | P1 | P1.2 |
| `docs/library/provide-ocx.mdx` | how-to | everyday | P2 | P2.1 |
| `docs/library/session.mdx` | how-to | everyday | P2 | P2.2 |
| `docs/library/errors.mdx` | how-to | everyday | P2 | P2.3 |
| `docs/library/retry.mdx` | how-to | everyday | P2 | P2.3 |
| `docs/library/stream-and-cancel.mdx` | how-to | everyday | P2 | P2.4 |
| `docs/plugin/tools.mdx` | how-to | everyday | P3 | P3.1 |
| `docs/plugin/exec-task.mdx` | how-to | everyday | P3 | P3.2 |
| `docs/plugin/custom-task.mdx` | how-to | everyday | P3 | P3.3 |
| `docs/plugin/java-task.md` | how-to | everyday | P3 | P3.3 |
| `docs/plugin/worker.md` | how-to | everyday | P3 | P3.3 |
| `docs/plugin/configuration-time.mdx` | how-to | everyday | P3 | P3.3 |
| `docs/ci/reproducible-builds.md` | how-to | integration | P4 | P4.1 |
| `docs/ci/offline-and-mirrors.md` | how-to | integration | P4 | P4.2 |
| `docs/concepts/layers.md` | explanation | none | P4 | P4.3 |
| `docs/concepts/plugin-cache.mdx` | explanation | none | P4 | P4.3 |
| `docs/reference/library.md` | reference | none | P5 | P5.1 |
| `docs/reference/plugin.md` | reference | none | P5 | P5.2 |
| `docs/reference/setup-inputs.md` | reference | none | P5 | P5.1 |
| `docs/reference/compatibility.md` | reference | none | P5 | P5.2 |
| `docs/troubleshooting/index.md` | troubleshooting | none | P5 | P5.3 |
| `docs/troubleshooting/find-ocx.md` | troubleshooting | none | P5 | P5.3 |
| `docs/troubleshooting/ocx-version.md` | troubleshooting | none | P5 | P5.3 |
| `docs/troubleshooting/lock-and-offline.md` | troubleshooting | none | P5 | P5.3 |
| `docs/troubleshooting/download.md` | troubleshooting | none | P5 | P5.3 |
| `docs/troubleshooting/plugin-setup.md` | troubleshooting | none | P5 | P5.3 |

**Declared ownership of wave-created files.** The wave creates every page of the inventory as a skeleton (declaration, H1 with anchor, one goal sentence, no example) so the sidebar and the build are complete before any pipeline starts. From that point each page belongs to the pipeline whose Expected Files name it, and only that pipeline edits it. The wave also writes the three example files `StartLibrary.java`, `StartLibrary.kt` and `StartLibrary.groovy`, which P1's pages cite and which no pipeline edits. The wave completes and freezes `DocExample`, `doc_examples_jvm.py`, `doc_errors.py`, `doc_facts.py`, `docs_inventory.py`, `docs_bridge.py`, the task bodies, the Lighthouse driver and `gen-content.mjs`. A defect in a frozen file is a finding for the orchestrator, not an edit.

**Critical path:** CW, P6, P1, P7. P6 holds the only recording that needs Gradle, the warm store and the plugin repository, and P1 embeds its casts; P7 runs the full gate and the Lighthouse audit.

**Shippable after wave:** 2. After wave 1 the library guides, plugin guides, concepts, reference and troubleshooting pages build and are bound; after wave 2 both quickstarts and the landing page are in; P7 adds the README, the wiring and the proofs.

**Parallelization justification:** none needed. The splits are the page groups of the inventory; P1 waits for P6 only for the casts it embeds.

## Implementation Steps

> **Contract-first TDD:** the contract wave commits the scaffold, the scripts with their unit tests and the three first examples before any pipeline starts. Inside each step the work is Specify then Implement: write the check the step covers from the contract, watch the named red once, then make it pass. A step runs only the narrowest command that shows its result: `python3 -m unittest scripts.tests.<module>`, `node --test site/scripts/<file>`, `ocx exec -- task docs:check PAGES="<files>"`, or `python3 scripts/gradle_run.py --legs 17 :ocx-docs-examples:docsTest --tests '<class>'`. No step runs `task verify`; P7.4 does.
>
> **Rule G, in every step:** a builder edits no file under `ocx-sdk/src` or `ocx-gradle-plugin/src/main` and no existing file of `FT`. A library or plugin defect is a block in the pipeline's findings file and the step returns `blocked` for that page.
>
> **Dependencies in every step:** a builder never edits `ocx.toml`, `ocx.lock`, a build file, a lockfile or `gradle/verification-metadata.xml`; the wave does. A step that needs a dependency the wave did not add returns `infeasible`.
>
> **Page rules in every page step:** read `.claude/rules/docs-quality.md` and the depth files it routes to before writing. A page carries its declaration, states the goal before its first `##` (how-to), keeps sentences to 25 words, gives every heading another page links to an explicit `{#kebab-id}`, shows each example in Java, Kotlin and Groovy as three `###` headings (the plugin in the Kotlin DSL and the Groovy DSL), runs `docs:check PAGES=<its pages>` once, and quotes no name that `doc_facts.py names` rejects. No placeholder text, no first person in reference, no claim about who wrote a page.
>
> **No step pushes, opens a pull request, publishes or tags.** Builders commit locally. Network use is limited to `pnpm install`, `ocx lock`, `ocx pull` and one `npm`-registry read; none needs a secret.

### Contract wave

Public surface only: the site scaffold with the whole sidebar, the page skeletons, the example module with its first three examples, every script with its unit tests, the docs tasks and the budgets. Contract tests come from this plan's contracts, not from the stubs.

- [ ] **CW.1 Tools and pins**
  - Files: `ocx.toml`, `ocx.lock`
  - Covers: C-413, C-415
  - Details: add to `[group.docs.tools]` (never a new group; baseline `C-005`): `lychee = "ocx.sh/lychee/lychee:0.24.2"`, `asciinema = "ocx.sh/asciinema/asciinema:3.2.1"`, `agg = "ocx.sh/asciinema/agg:1.9.0"`. Confirm each pin with `ocx --remote index list <package>` before writing it and keep `node` and `pnpm` as they are. Run `ocx lock`. Run `ocx exec -g docs -- asciinema --version` and `lychee --version`. Record the three digests in the commit body.
  - Check: first, before any edit, `ocx exec -- task baseline:check` exits 0 on the T5 tip; if it fails with `C-005` on `plugin-fixtures` or `plugin-floor`, return `blocked` for the whole track with that line and the hand-off in Notes, and edit nothing. After the edit `ocx exec -- task lock:check` and `ocx exec -- task baseline:check` exit 0. Red: add a tool to a group named `record` in a scratch copy; `baseline:check` fails with `C-005`; revert.
  - Acceptance: three pins, a current lock, no new group.
- [ ] **CW.2 Site scaffold and generator**
  - Files: `.gitignore`, `site/package.json`, `site/pnpm-workspace.yaml`, `site/pnpm-lock.yaml`, `site/astro.config.mjs`, `site/tsconfig.json`, `site/src/content.config.ts`, `site/src/styles/site.css`, `site/scripts/gen-content.mjs`, `site/scripts/gen-content.test.mjs`, `site/scripts/fixtures/**`
  - Covers: C-401, C-403
  - Details: copy the shape of `../ocx-sh/ocx-sdk-rust/site` (`package.json`, `content.config.ts`, `tsconfig.json`) and `../ocx-sh/ocx-sdk-python/site/package.json`. Dependencies: `@astrojs/starlight` 0.42.4, `@ocx-sh/theme` 0.8.0, `astro` 7.5.1; dev dependencies of the Lighthouse driver as the Python SDK pins them (added in CW.6). `astro.config.mjs` follows the Rust file: base `/integrations/java/`, `trailingSlash: 'always'`, `devToolbar` off, title `ocx-sdk-java`, the GitHub social link named `ocx-sdk-java on GitHub`, `editLink`, `expressiveCode.shiki.langAlias` mapping `java-run`, `kotlin-run`, `groovy-run`, `properties-run` and the four `-no-run` forms to their grammar, and the sidebar written from the IA plan of `RES`: groups Start, Library guides, Plugin guides, Integration, Concepts, Reference, Troubleshooting (the six troubleshooting pages), the landing link first. Read the `ocx-theme-setup`, `ocx-theme-components` and `ocx-theme-quality` skills before writing; set no `site`, leave `markdown.processor` unset. `gen-content.mjs` extends the Rust generator per C-403: key and declaration stripping, `.mdx` copy, links, `404.md`, twins into `public/`, `llms.txt`. First write `gen-content.test.mjs` over `site/scripts/fixtures` (a page with a key line, a declaration pair, a relative link, an `.mdx` page with an import and a component, and links to an `.md` and an `.mdx` target), then the generator; run the generator against a temporary docs directory so the test needs no repository page. `.gitignore` gains `site/public/llms.txt`, `site/public/**/*.md` (the twins; the committed casts are `.cast` files and the GIF lives under `docs/assets`, so one rule covers the generated Markdown) and `site/.lighthouseci/`; `site/src/content/` stays ignored. Build once with an empty `docs/index.md` skeleton if CW.3 has not run yet; the step's check is the generator test, the install and the build run again in CW.3.
  - Check: after the build `git status --porcelain` lists no file under `site/` beyond the files this step adds; `node --test site/scripts/gen-content.test.mjs` exits 0; `ocx exec -g docs -- pnpm --dir site install --frozen-lockfile` exits 0. Red: leave a `// doc:` line in the fixture page; the generator test fails.
  - Acceptance: the generator transforms exactly what C-403 lists; the lockfile is committed; the sidebar holds all 24 slugs.
- [ ] **CW.3 Page skeletons, inventory check, claim bridge**
  - Files: `docs/**` (24 pages, the two start pages as `.mdx`), `scripts/docs_inventory.py`, `scripts/docs_bridge.py`, `scripts/tests/test_docs_inventory.py`, `scripts/tests/test_docs_bridge.py`, `scripts/tests/fixtures/docs/**`, `site/patches/@ocx-sh__theme.patch`, `site/pnpm-workspace.yaml`
  - Covers: C-402, C-404
  - Details: write each skeleton with the declaration of `RES` (`<!-- -->`, `{/* */}` in the `.mdx`), an H1 whose text is the page's user-facing goal, an explicit `{#id}` on the H1 where another page links it, and one goal sentence that is a true statement of the page's purpose, not a marker. Create the patch with `ocx exec -g docs -- pnpm patch @ocx-sh/theme`, add the claim line `{ "path": "/integrations/java/", "repo": "ocx-sh/ocx-sdk-java", "search": false }` after the Rust claim, then `pnpm patch-commit`; the diff must hold only `src/nav.json`. `docs_inventory.py` parses the sidebar slugs from `astro.config.mjs` as text (the file is JavaScript) and the inventory table from `RES`. `docs_bridge.py check` reads the installed theme's `nav.json` from `site/node_modules` after `docs:install` (C-402), counts the claim, reads the version from `site/pnpm-lock.yaml` and the patch key from `pnpm-workspace.yaml`, and parses the patch text; `explain` prints the removal line. Write the unit tests first over fixtures (a passing tree, a missing page, a sidebar entry with no page, a duplicated claim, a version mismatch, a patch with a second hunk, a `.mdx` page and its `.md` sibling normalised to one slug). Build the site with `pnpm build` and run `pnpm check`.
  - Check: `python3 -m unittest scripts.tests.test_docs_inventory scripts.tests.test_docs_bridge` exits 0; `ocx exec -g docs -- pnpm --dir site build` then `pnpm --dir site check` exit 0. Red: in a scratch copy of `site/astro.config.mjs` delete the Rust-style `base`; build fails; revert. Red: duplicate the claim in a fixture `nav.json`; `docs_bridge.py check` exits 1.
  - Acceptance: the section builds green with 24 pages; `docs_bridge.py check` and `docs_inventory.py check` exit 0.
- [ ] **CW.4 Example module and the fixture task**
  - Files: `settings.gradle.kts`, `ocx-docs-examples/build.gradle.kts`, `ocx-docs-examples/gradle.lockfile`, `ocx-docs-examples/buildscript-gradle.lockfile`, `ocx-docs-examples/src/docs/java/StartLibrary.java`, `ocx-docs-examples/src/docs/kotlin/StartLibrary.kt`, `ocx-docs-examples/src/docs/groovy/StartLibrary.groovy`, `ocx-docs-examples/src/test/java/docs/DocExample.java`, `ocx-docs-examples/src/test/java/docs/DocExampleTest.java`, `ocx-docs-examples/src/test/java/docs/start/StartLibraryTest.java`, `ocx-gradle-plugin/build.gradle.kts`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/support/MaterializeFixture.java`, `gradle/verification-metadata.xml`, `gradle/libs.versions.toml`, `buildscript-gradle.lockfile`, `settings-gradle.lockfile`, `.agents/plans/t6_findings/contract_wave.md`
  - Covers: C-405, C-408
  - Details: read `ocx-sdk-consumers/build.gradle.kts` and `build-logic/.../ocx.consumer-conventions.gradle.kts` as they stand and mirror them: Kotlin and Groovy plugins, Java `--release 17`, the `:ocx-sdk` jar on the class path, JUnit from the version catalog, tests tagged `docs`. Add the task `docsTest` per C-405 (Temurin 17 through the repository's toolchain selection, read `ocx-sdk/build.gradle.kts` for how `realBinaryTest` selects its JDK) and nothing else. Lock files and verification metadata through `task gradle:lock`; review the diff by hand. `DocExample.run(String key, ThrowingRunnable body)` and its test come first: the test makes a body throw and asserts the message holds the key and the page path found under `docs/`. The three first examples print `ocx <version>` from `Ocx.discover().about()` and are bound by `// doc: start-library-java`, `-kotlin`, `-groovy`; each file is `// doc: <key>`, `// doc-begin`, the example as the page shows it (imports and class, no package), `// doc-end`. `StartLibraryTest` runs each through `DocExample.run`, captures standard output and asserts the line matches `ocx 0\.7\.\d+`. Read the method names from `ocx-sdk/src/generated/java` and `design_generated_java_layer.md`. `MaterializeFixture` is a new `main` class in the functional-test support package that calls T5's `FixtureProject` for the fixture named by `ocx.fixture` and writes it to `ocx.out`; the task `materializeFixture` in `ocx-gradle-plugin/build.gradle.kts` is a `JavaExec` over the `functionalTest` runtime class path. If `FixtureProject` cannot be called that way, write the reason in `contract_wave.md` and `scripts/doc_project.py` is created by P6.1 instead. The build-logic and build-file edits need the owner's review (`.github/CODEOWNERS`); say so in the commit body.
  - Check: `python3 scripts/gradle_run.py --legs 17 :ocx-docs-examples:compileJava :ocx-docs-examples:compileKotlin :ocx-docs-examples:compileGroovy` exits 0; with `OCX_SDK_TEST_BINARY="$(task test:binary BINDING=ocx)"` set, `python3 scripts/gradle_run.py --legs 17 :ocx-docs-examples:docsTest` exits 0 (the one wave test that needs the binary). Red: throw in `StartLibrary.java`; the failure names `start-library-java` and `docs/start/library.mdx` once P1 cites it, and until then the key and "no page cites this key".
  - Acceptance: three examples compile and run on Temurin 17; the module is not published and not under the dependency gate; `materializeFixture` writes `kts-basic` or the fallback is recorded.
- [ ] **CW.5 Binding, error and fact scripts**
  - Files: `config/markdownlint/docs.jsonc`, `scripts/tests/test_markdownlint_config.py`, `scripts/doc_examples_jvm.py`, `scripts/doc_errors.py`, `scripts/doc_facts.py`, `scripts/tests/test_doc_examples_jvm.py`, `scripts/tests/test_doc_errors.py`, `scripts/tests/test_doc_facts.py`, `scripts/tests/fixtures/docs/**`
  - Covers: C-406, C-407, C-411, C-412
  - Details: write the tests first, over small fixture trees (a page with one run fence, an `EX`-shaped source, an index file, a troubleshooting page, a source tree with an enum). `doc_examples_jvm.py` loads the installed script by path as `doc_examples_rs.py` does, extends `RUNNERS` for `.java`, `.kt`, `.kts`, `.groovy`, overrides the declared-key reader to add the keys of `FT/snippets/index.json` (read the file's real shape and write the key form of C-406 from it), and implements `--keys`, `--verbatim`, `--tests` (read from T5's tree which marker its fixture templates use to splice a snippet, and which index keys no fixture or test uses; write those into `contract_wave.md` as findings for T5) and `--tags`, each with the scoped page-to-source mode of C-406. `config/markdownlint/docs.jsonc` is the vendored `markdownlint.jsonc` plus the tier list of C-416; its test asserts the MD040 list is a superset of the vendored list and every other rule equals the vendored one (JSONC comments stripped), so a grim update that changes the rules shows as a failing test. `doc_errors.py` implements the marker rule of C-411; it extracts string literals of a symbol from the Java source by a bounded text scan, joins `+` concatenations of literals, and splits on `%s`, `%d`, `{}` and `{0}` style placeholders. `doc_facts.py` implements `facts` and `names` of C-412; the record names it reads are `ocx-sdk.tested-ocx` in `gradle.properties`, `ocx-gradle-plugin/gradle-matrix.json` and the toolchain line of `ocx.java-conventions`, found as the files stand. Every script exits 0 clean, 1 findings, 2 usage, prints `path:line: RULE: message`, reads UTF-8 and uses `pathlib`.
  - Check: `python3 -m unittest scripts.tests.test_doc_examples_jvm scripts.tests.test_doc_errors scripts.tests.test_doc_facts` exits 0. Red: one test per script flips a byte, renames a symbol or misspells a name in a fixture and expects exit 1 with the named location.
  - Acceptance: each script has a passing and a failing fixture, the verbatim check names the first differing line, the errors check accepts a placeholder-only message.
- [ ] **CW.6 Docs tasks, Lighthouse driver, budgets**
  - Files: `taskfiles/docs.taskfile.yml`, `site/scripts/lighthouse.mjs`, `site/lighthouse.budgets.mjs`, `site/scripts/lighthouse.test.mjs`, `site/package.json`, `site/pnpm-lock.yaml`, `scripts/docs_links.py`, `scripts/tests/test_docs_links.py`, `lychee.toml`
  - Covers: C-415, C-416
  - Details: replace the body of `taskfiles/docs.taskfile.yml` with the tasks of C-416, keeping the `CHECKS` and `PAGES` variables of T1 and adding the Python SDK's `PAGES` narrowing; `docs:check` runs, in order, `doc_declaration.py`, `prose.py`, `page_type.py`, `landing_check.py`, `doc_examples_jvm.py --keys`, `--verbatim`, `--tests` and `--tags` (all four scoped under `PAGES`, C-406), `nav_depth.py --root site` (if it reads the Starlight sidebar; if it exits `not applicable`, say so in a comment and keep the line), `links_raw.py --root docs`, and markdownlint through `ocx exec -g docs -- npx --yes markdownlint-cli2@0.24.2 --config config/markdownlint/docs.jsonc` over `docs/**/*.md` (the two `.mdx` pages are covered by `--tags`). `docs:sources` runs, in order, `doc_errors.py check`, `doc_facts.py facts` over `docs/reference/*.md`, `doc_facts.py names` over `docs/` (the `PAGES` list when set), `docs_record.py check` and `pnpm --dir site test`. `docs:install` and `docs:bridge` are C-402. `docs:build` depends on `docs:install`, then runs `pnpm build` and `pnpm check`. `docs:links` calls `scripts/docs_links.py stage` (a temporary directory whose `integrations/java` entry is a link or, on a system without links, a copy of `site/dist`) then lychee. `docs:lighthouse` copies the Python SDK's task and driver, adds the dev dependencies the Python SDK pins, and sets `BASE` to `/integrations/java/`; keep the budgets at the website `content` ceilings and the unit test that no value exceeds them. `docs:record` and `docs:render` call `scripts/docs_record.py record` and `render` and have no caller in any `ci:*` task. `docs:examples` is the four `doc_examples_jvm.py` modes. `lychee.toml` excludes `frag/` pages and nothing else. Do not wire anything into `ci:docs` or `ci:test` (P7.1 does).
  - Check: `node --test site/scripts/lighthouse.test.mjs`, `python3 -m unittest scripts.tests.test_docs_links scripts.tests.test_markdownlint_config` exit 0; markdownlint over a fixture page with one `kotlin-run` fence and one `java-no-run` fence exits 0 under the repository config and 1 under the vendored one; `ocx exec -- task --list-all` names every task of C-416. Red: set a budget above its ceiling in a scratch copy; the budget test fails.
  - Acceptance: every task of C-416 exists and runs its first command; the wiring is untouched.

Check: the wave builds the site with 24 skeleton pages, compiles the example module, runs the three examples once and passes every script test.

### Pipeline steps

Every pipeline starts from the wave's tip (wave 2 from the tips of its dependencies). Every step ends with the checks it names run once, the findings file updated, and `git diff --name-only <start>..HEAD -- ocx-sdk ocx-gradle-plugin/src/main` empty.

#### P1 First steps and landing

Findings file: `FINDINGS/p1.md`. Pages: UC-01, UC-02 and the landing page. The casts exist (P6) unless P6.3 returned `infeasible`; then P1.2 embeds no Terminal and links no cast, and the findings file says so.

- [ ] **Step P1.1:** Library quickstart
  - Files: `docs/start/library.mdx`, `.agents/plans/t6_findings/p1.md`
  - Covers: C-410, S-402, S-403
  - Details: a `how-to`, tier `first-steps`. Above the first fence state the preconditions: a JDK 17 or later, `ocx` 0.7.0 or later, and the check `ocx version` (never `ocx --version`, which exits 64). Then the dependency line (coordinates `sh.ocx:ocx-sdk`; say the artifact is not on Maven Central until the first release and give the local build route from `reference/library`), then `## Run it {#run}` with `### Java`, `### Kotlin`, `### Groovy`, each a `java-run`, `kotlin-run` or `groovy-run` fence bound to `start-library-java`, `-kotlin`, `-groovy`, copied from the wave's files between the markers. Show the printed line once, below the three. Embed `<Terminal src="/casts/library-quickstart.cast" title="Run the quickstart" />` (the `src` is root-absolute and base-relative; the theme's `withBase` returns a relative path unchanged, so the player would fetch it relative to the page and get a 404) imported from `@ocx-sh/theme/components/Terminal.astro` (read `ocx-theme-components` first; no `autoPlay`); in MDX write no bare `<` or `{` outside code. End with one link to each of `library/provide-ocx`, `library/session` and the troubleshooting entry for a refused `ocx`. At most four fences from `## Run it` to the printed line.
  - Check: `ocx exec -- task docs:check PAGES="docs/start/library.mdx"` and `python3 scripts/doc_examples_jvm.py --verbatim` exit 0. Red: change one character of the Kotlin fence; `--verbatim` names `start-library-kotlin`; revert.
  - Acceptance: a reader who has a JDK and `ocx` 0.7.0 reaches the printed line in at most four fences, in any of the three languages.
- [ ] **Step P1.2:** Plugin quickstart
  - Files: `docs/start/plugin.mdx`, `.agents/plans/t6_findings/p1.md`
  - Covers: C-410, C-407, S-404
  - Details: a `how-to`, `first-steps`. Preconditions above the first fence: a JDK 17 or later for Gradle 9, Gradle 8.14.9 as the floor (read `reference/compatibility` facts from `gradle-matrix.json`), `ocx` 0.7.0 or later, and an `ocx.toml` with one tool; state the `ocx.toml` with one tool in prose and show it as a `toml` fence under `## Declare a tool` (a language the tier list allows, untested and so not tagged run; the file is what T5's fixture holds, say which tool). Sections `## Apply the plugin`, `## Declare a tool`, `## Run the tool in a task`, each with `### Kotlin DSL` and `### Groovy DSL` fences bound to `apply.kotlin`, `apply.groovy`, `project-mode.kotlin`, `project-mode.groovy`, `exec-task.kotlin`, `exec-task.groovy` and equal to T5's files. Show the output file the `pretty` task writes (read it from T5's `CacheTest`) and the second run `UP-TO-DATE`; embed the cast `/casts/plugin-incremental.cast` (root-absolute, as in P1.1). If P6.3 returned `infeasible` (no cast file exists), omit the Terminal and write nothing about a recording; `docs_record.py check` then expects the script's `# cast-pending` header. Link `plugin/tools`, `plugin/exec-task` and `troubleshooting/plugin-setup`. The version in the plugins block is the one of the snippet; say it is the build's own version until the first release, with the local repository route stated, not a placeholder.
  - Check: `ocx exec -- task docs:check PAGES="docs/start/plugin.mdx"` exits 0. Red: delete the `exec-task.groovy` fence; `--keys` names it; revert.
  - Acceptance: six snippet fences equal their files; the page has no key T5 lacks; on one DSL path the page shows four fences (apply, toml, project-mode, exec-task) before the first result fence.
- [ ] **Step P1.3:** Landing page
  - Files: `docs/index.md`, `.agents/plans/t6_findings/p1.md`
  - Covers: C-410, S-401
  - Details: `landing`, `first-steps`. One H1, a two-sentence statement of what the two products do, the one precondition sentence, then a list of links: the two quickstarts first, then each guide group, the reference, the troubleshooting index. No claim without a link, no placeholder, no adoption claim. Run `landing_check.py`.
  - Check: `ocx exec -- task docs:check PAGES="docs/index.md"`; `ocx exec -- task docs:build` exits 0 with every page of P1.
  - Acceptance: both quickstarts are one link from the landing page; the site builds with the P1 pages.


#### P2 Library guides

Findings file: `FINDINGS/p2.md`. UC-03 to UC-06. Five run examples in three languages, written into `EX` as new files named in the Expected Files. Every example's shown text is the region between its markers; every source file is `// doc: <key>`, `// doc-begin`, code, `// doc-end`.

- [ ] **Step P2.1:** Provide ocx
  - Files: `docs/library/provide-ocx.mdx`, `ocx-docs-examples/src/docs/java/ProvideAdopt.java`, `ocx-docs-examples/src/docs/kotlin/ProvideAdopt.kt`, `ocx-docs-examples/src/docs/groovy/ProvideAdopt.groovy`, `ocx-docs-examples/src/test/java/docs/library/ProvideTest.java`, `.agents/plans/t6_findings/p2.md`
  - Covers: C-408, S-407
  - Details: goal: make sure an `ocx` binary exists without editing `PATH` or a profile. Show `Provision.ensure(ProvisionOptions.defaults().withCacheDir(...))` adopting the binary named by `OCX_BINARY_PIN` (the test environment sets it), printing the `Source` and version; keys `provide-adopt-java`, `-kotlin`, `-groovy`. Then the explicit download as three `-no-run` fences inside the paired marker "downloads `ocx` over https; `ProvisionTest` in `ocx-sdk` covers the algorithm" (read the real test name from T4's tree). State: discovery order (explicit, `OCX_BINARY_PIN`, `PATH`), that download is only an explicit call, sha256 is verified, https only, the cache path rule, and that the SDK never runs `ocx self setup`. Branch on `OcxProvisionException.Kind`, never on the message; link `troubleshooting/download` and `ci/offline-and-mirrors`. First write `ProvideTest` (run each example through `DocExample.run`, assert the printed source word and version shape), watch it fail, then the three files.
  - Check: `python3 scripts/gradle_run.py --legs 17 :ocx-docs-examples:docsTest --tests 'docs.library.ProvideTest'` with the binary variable set; `ocx exec -- task docs:check PAGES="docs/library/provide-ocx.mdx"`. Red: change the expected source word in the test; it fails naming the key.
  - Acceptance: three examples run; three no-run fences carry the marker and reason; `--verbatim` holds.
- [ ] **Step P2.2:** Configure a session
  - Files: `docs/library/session.mdx`, `ocx-docs-examples/src/docs/java/SessionConfig.java`, `ocx-docs-examples/src/docs/kotlin/SessionConfig.kt`, `ocx-docs-examples/src/docs/groovy/SessionConfig.groovy`, `ocx-docs-examples/src/test/java/docs/library/SessionTest.java`, `.agents/plans/t6_findings/p2.md`
  - Covers: C-408, S-407
  - Details: goal: change `ocx` behaviour for one client without touching the process environment. Example `session-config-*`: `Session.empty().withVar(PublicEnv.OCX_OFFLINE, "1").withSecret(PublicEnv.OCX_IDENTITY_TOKEN, "…")` applied to a discovered client, printing the session's `toString()` (secret redacted) and one `ocx` call that succeeds offline (`about`). Explain names come from `PublicEnv` constants so a typo is a compile error, values pass through unparsed, a secret is redacted and goes to the child on stdin by the library's spawn, removal is `Ocx.withoutEnv`, and a session is immutable. No real token: the example reads it from a variable the test sets to a fixed fake string and asserts the output never contains it.
  - Check: the test class run as in P2.1; `docs:check PAGES=...`. Red: print the token in the example; the test fails on the assertion that the output lacks it.
  - Acceptance: three examples run and print `[OCX_OFFLINE=1, OCX_IDENTITY_TOKEN=<redacted>]` in the shape the first run shows.
- [ ] **Step P2.3:** Errors and retry
  - Files: `docs/library/errors.mdx`, `docs/library/retry.mdx`, `ocx-docs-examples/src/docs/java/ErrorsCall.java`, `ocx-docs-examples/src/docs/java/ErrorsRetry.java`, `ocx-docs-examples/src/docs/kotlin/ErrorsCall.kt`, `ocx-docs-examples/src/docs/kotlin/ErrorsRetry.kt`, `ocx-docs-examples/src/docs/groovy/ErrorsCall.groovy`, `ocx-docs-examples/src/docs/groovy/ErrorsRetry.groovy`, `ocx-docs-examples/src/test/java/docs/library/ErrorsTest.java`, `.agents/plans/t6_findings/p2.md`
  - Covers: C-408, S-407
  - Details: goal: tell a missing package from a transient failure and retry only what is safe. `errors-call-*`: `packageInstall` of a package that cannot exist, with `OCX_OFFLINE` set, catching `OcxFailedException` and branching on `getExitCode()` against `ExitCode` constants; read the real exit code and category from the first run and write both into page and assertion. `errors-retry-*`: `RetryPolicy.defaults().call(...)` around a call that fails with a non-retryable error; show it ran once. State the rules in prose: retry only an error the wire marks retryable, never a mutating command by default, never a child run through exec or spawn, branch on exit code and detail slug and never on the message, unknown codes are tolerated, cancellation is not retried. Link `troubleshooting/lock-and-offline` and `library/stream-and-cancel`.
  - Check: test class run as in P2.1. Red: replace the exit-code branch with a message comparison in one example; the page-binding grep `grep -n 'getMessage' docs ocx-docs-examples/src/docs` prints a line and the step fails until reverted.
  - Acceptance: six examples run; no example reads a message.
- [ ] **Step P2.4:** Stream and cancel
  - Files: `docs/library/stream-and-cancel.mdx`, `ocx-docs-examples/src/docs/java/StreamBound.java`, `ocx-docs-examples/src/docs/kotlin/StreamBound.kt`, `ocx-docs-examples/src/docs/groovy/StreamBound.groovy`, `ocx-docs-examples/src/test/java/docs/library/StreamTest.java`, `.agents/plans/t6_findings/p2.md`
  - Covers: C-408, S-407
  - Details: goal: bound a call's output and stop it. `stream-bound-*`: `ocx.withLimits(...)` with a small output cap on a command whose output exceeds it, catching the limit exception, and a `CancelToken` cancelled before the call; names come from the generated tree (read `Limits`, `CancelToken`, `Streamed`, `StderrHandler` there). Assert the call stops and the exception type. State the default caps only as `doc_facts.py` reads them from source, or omit them. If the output-exceeds case cannot be made deterministic without a registry, use a `ocx` command with known long output (`ocx about` is short; read `ocx --help` listing) and write the choice in the findings file.
  - Check: test class run as in P2.1; `docs:check PAGES=...`.
  - Acceptance: three examples run and show the stop.
- [ ] **Step P2.5:** Findings and set check
  - Files: `.agents/plans/t6_findings/p2.md`
  - Covers: C-408
  - Details: run `python3 scripts/doc_examples_jvm.py --keys` and `--verbatim` over the P2 pages and sources and `ProvideTest`, `SessionTest`, `ErrorsTest`, `StreamTest` together once; write `No findings.` or the open blocks. Check `grep -c '^## Finding' .agents/plans/t6_findings/p2.md`.
  - Check: the command above.
  - Acceptance: no key of P2 is orphaned in either direction.

#### P3 Plugin guides

Findings file: `FINDINGS/p3.md`. UC-07 to UC-10. All examples are T5's snippets, cited by index key per C-407; P3 writes no source file.

- [ ] **Step P3.1:** Declare tools
  - Files: `docs/plugin/tools.mdx`, `.agents/plans/t6_findings/p3.md`
  - Covers: C-407, C-409
  - Details: goal: choose between the project file and a digest-pinned package. Cite `binary-properties.properties`, `adhoc.kotlin`, `adhoc.groovy`, `session.kotlin`, `session.groovy`. Explain project mode (reads `ocx.toml` and `ocx.lock`, groups, bindings), ad-hoc mode (one digest-pinned package; an image-index digest serves every platform and may be reclaimed after a republish, so steer multi-OS builds to project mode), the properties `sh.ocx.binary` and `sh.ocx.download`, the session settings and which names the plugin refuses, and that a multi-project build applies the plugin with its version in the root project only (a version in a subproject fails configuration). Link `troubleshooting/plugin-setup`.
  - Check: `docs:check PAGES=...`; `doc_examples_jvm.py --verbatim`; `doc_facts.py names docs/plugin/tools.mdx`.
  - Acceptance: five snippet fences equal their files; every name resolves.
- [ ] **Step P3.2:** Run a tool in a task
  - Files: `docs/plugin/exec-task.mdx`, `.agents/plans/t6_findings/p3.md`
  - Covers: C-407, C-409
  - Details: goal: make a tool task skip when nothing changed and restore after a clean. Cite `host-independent.kotlin` and `.groovy`; refer to the quickstart's `exec-task` snippet by link and show no second copy. Explain `OcxExec` properties by the design (`args`, argument providers for files, `standardInputFile`, `standardOutputFile`, `passEnvironment`, `ignoreExitValue`), why a data file goes in through an input property and not a literal path, why caching is opt-in (`outputs.cacheIf { true }`), the host key and when `hostIndependent` is safe, and what never invalidates (`OCX_HOME`, mirrors, `sh.ocx.binary`). Embed no new cast; link the plugin quickstart's.
  - Check: as P3.1. Red: delete the `host-independent.groovy` fence; `--keys` names it.
  - Acceptance: two snippet fences equal their files.
- [ ] **Step P3.3:** Custom task and configuration time
  - Files: `docs/plugin/custom-task.mdx`, `docs/plugin/configuration-time.mdx`, `.agents/plans/t6_findings/p3.md`
  - Covers: C-407, C-409, S-408
  - Details: `custom-task`: cite `custom-task.java`, `.kotlin`, `.groovy` and `worker.java`; explain the nested launcher input, the service reference, that a worker must use `noIsolation()`, and the cancellation limitation if T5 recorded one (read `FT` `CancelTest` and the T5 findings). `configuration-time`: cite `capture.kotlin`, `.groovy`, `environment.kotlin`, `.groovy`; explain that a captured value is a fingerprinted provider, that reading it at configuration runs the tool on every build, that `environment` is wired and not read, and the configuration-cache behaviour T5 proved (S-312 on 8.14.9 and 9.9.4: read its recorded result, do not restate from the design). Both pages state the Gradle and Java floor from `doc_facts.py facts`.
  - Check: as P3.1 for both pages.
  - Acceptance: every T5 key is cited exactly once across `start/plugin` and the four P3 pages.
- [ ] **Step P3.4:** Findings and key check
  - Files: `.agents/plans/t6_findings/p3.md`
  - Covers: C-407, S-408
  - Details: run `python3 scripts/doc_examples_jvm.py --keys` once over the whole tree; write `No findings.` or open blocks.
  - Check: the command above exits 0.
  - Acceptance: no T5 index key or language is uncited.

#### P4 Integration and concepts

Findings file: `FINDINGS/p4.md`. UC-11, UC-12, UC-15. Fences are `sh`, `console`, `properties` or `toml` untagged-for-run; no run example, so no binding. Every command shown is one a test or a documented tool runs; read `ocx --help` as installed for the command names.

- [ ] **Step P4.1:** Reproducible CI
  - Files: `docs/ci/reproducible-builds.md`, `.agents/plans/t6_findings/p4.md`
  - Covers: S-420
  - Details: `how-to`, `integration`. Goal: fail the build when the lock drifts and run without a network. Content: commit `ocx.toml` and `ocx.lock`; `./gradlew check` runs `ocxVerify` once from the root project; `./gradlew ocxLock` relocks and is never implicit; `./gradlew ocxPull` warms the store before an `--offline` step; Gradle `--offline` becomes `ocx --offline`; library side: set `OCX_OFFLINE` through a session and refuse a binary below 0.7.0. Name `ocx` exit code `lock_stale` and `lock_missing` as the failures, link `troubleshooting/lock-and-offline`. State which commands need a network.
  - Check: `docs:check PAGES=...`; `doc_facts.py names docs/ci/reproducible-builds.md` (available once the wave is merged).
  - Acceptance: every task, property and variable named exists in source.
- [ ] **Step P4.2:** Offline and mirrors
  - Files: `docs/ci/offline-and-mirrors.md`, `.agents/plans/t6_findings/p4.md`
  - Covers: S-420
  - Details: `how-to`, `integration`. Goal: run where direct downloads are blocked. Library: the `OCX_INSTALL_*` variables the provision code reads (read the list from the T4 knob-parity fixture, `www-setup-knobs.toml` equivalent), https only, CA bundle, mirror and dist URL, proxy settings and which ones the JDK honours, the pre-installed binary route (`OCX_BINARY_PIN`, `sh.ocx.binary`). Plugin: the proxy route is Gradle's `systemProp.https.proxyHost` family and the supported route behind a proxy or mirror is a pre-installed `ocx`. Link `troubleshooting/download`.
  - Check: as P4.1.
  - Acceptance: every variable matches the parity fixture.
- [ ] **Step P4.3:** Concepts
  - Files: `docs/concepts/layers.md`, `docs/concepts/plugin-cache.mdx`, `.agents/plans/t6_findings/p4.md`
  - Covers: S-420
  - Details: `explanation` pages. `layers`: the generated wire and process layer, the three hand packages, the plugin on top, and what each leaves to `ocx` (the SDK holds no `ocx` logic of its own: no reference parsing, no path or digest computation, no state merge); why unknown enum values and fields are kept and a schema-version mismatch is refused. `plugin-cache`: the inputs of a tool task (mode, bindings, groups, identifier, declaration bytes with line endings normalised, host unless host-independent, patch snapshot content, result-class settings), what is never an input (absolute paths, `OCX_HOME`, mirrors, the binary path), how that gives `UP-TO-DATE` and a relocatable `FROM-CACHE`, and the configuration-cache story. No snippet; no first person.
  - Check: `docs:check PAGES=...` for both.
  - Acceptance: both pages are `explanation` and pass `page_type.py`.

#### P5 Reference and troubleshooting

Findings file: `FINDINGS/p5.md`. UC-13, UC-14. The scripts of C-411 and C-412 exist.

- [ ] **Step P5.1:** Library reference
  - Files: `docs/reference/library.md`, `.agents/plans/t6_findings/p5.md`
  - Covers: C-418, C-412
  - Details: `reference`, description with no first person. Sections with explicit anchors: coordinates and module name; packages and what each holds (`sh.ocx.sdk`, `.types`, `.json`, `.session`, `.retry`, `.provision`); the family of generated commands and how a command name maps to a method and an Args class (read the rule from `design_generated_java_layer.md` and a committed example); the environment variables the library reads and those it forwards to the child; the stability policy (API-diff gate, additive release, unknown values tolerated); the item-level API route of C-418 with the local `javadoc` command and no external URL. Facts come from `doc_facts.py facts` records.
  - Check: `docs:check PAGES=...`; `python3 scripts/doc_facts.py facts docs/reference/library.md`; `grep -rn 'javadoc.io' docs` prints nothing.
  - Acceptance: no unsourced number; the route paragraph names the Javadoc jar, not a URL.
- [ ] **Step P5.2:** Plugin and compatibility reference
  - Files: `docs/reference/plugin.md`, `docs/reference/compatibility.md`, `.agents/plans/t6_findings/p5.md`
  - Covers: C-412, S-410
  - Details: `plugin`: the plugin id, the extension properties and methods, `OcxExec` properties, `OcxService.exec` and `environment`, `OcxExecResult`, the four lifecycle tasks, the two Gradle properties, the exception types and what each means; source: `design_gradle_plugin.md` section 2 and the committed classes, names checked by `names`. `compatibility`: a table of supported Java versions (floor 17, CI 17, 21, 25), Gradle lines (read `gradle-matrix.json`), the tested `ocx` version and the refused one, OS matrix; each value from `facts`. State what is untested.
  - Check: `doc_facts.py facts` and `names` over both pages; `docs:check PAGES=...`.
  - Acceptance: both scripts exit 0; no table row without a source.
- [ ] **Step P5.3:** Troubleshooting
  - Files: `docs/troubleshooting/index.md`, `docs/troubleshooting/find-ocx.md`, `docs/troubleshooting/ocx-version.md`, `docs/troubleshooting/lock-and-offline.md`, `docs/troubleshooting/download.md`, `docs/troubleshooting/plugin-setup.md`, `.agents/plans/t6_findings/p5.md`
  - Covers: C-411, S-409
  - Details: one entry per message, headed `## Error: <message> {#kebab}`, then the marker `<!-- error: sdk:<Symbol> -->` or `plugin:<Symbol>`, the message in a `text` fence, its cause, the fix; follow `../ocx-sh/ocx-sdk-rust/docs/guide/troubleshooting/find-ocx.md` for the shape. `find-ocx`: no binary found, a rejected `OCX_BINARY_PIN`. `ocx-version`: an `ocx` below 0.7.0 refused before any spawn, with the real check `ocx version`, and how to install a newer one. `lock-and-offline`: `lock_stale`, `lock_missing`, an offline call that needs the network. `download`: every `OcxProvisionException.Kind`. `plugin-setup`: no JDK, Gradle below the floor, the plugin loaded by two classloaders, `OcxExec` without the plugin, an unpinned ad-hoc identifier, a refused session name. Messages are quoted from the sources, never reworded. Run `doc_errors.py check` until it exits 0; for any symbol the script's list expects and the source lacks, write a finding.
  - Check: `python3 scripts/doc_errors.py check`; `docs:check PAGES="docs/troubleshooting"` pages.
  - Acceptance: every `Kind` constant and every maintained symbol has one entry; every quoted run is found in source.
- [ ] **Step P5.4:** Findings
  - Files: `.agents/plans/t6_findings/p5.md`
  - Covers: C-411
  - Details: run `doc_errors.py check`, `doc_facts.py facts` and `names` over the P5 pages once; write the findings file.
  - Check: the three commands exit 0.
  - Acceptance: findings file written.

#### P6 Recordings (hard)

Findings file: `FINDINGS/p6.md`. Needs Gradle, the warm plugin store (`scripts/plugin_fixtures.py warm`), the pinned Gradle distribution (`scripts/plugin_matrix.py fetch`) and the local plugin repository (`publishPluginToTestRepo`) on the building machine. A builder without them returns `infeasible` for P6.3 only; the pipeline still lands the scripts and the check, and the plugin script's header reads `# cast-pending: <reason>` until a machine with the prerequisites records it (a later hand-off, not a gate failure).

- [ ] **Step P6.1:** Recording script and check
  - Files: `scripts/docs_record.py`, `scripts/tests/test_docs_record.py`, `scripts/recordings/library-quickstart.sh`, `scripts/recordings/plugin-incremental.sh`, `.agents/plans/t6_findings/p6.md`
  - Covers: C-413, C-414, S-412
  - Details: tests first, over fixture casts (a v3 cast; a v2 header; an event with `/home/someone`; a script with no `cast-of`; a fixture taskfile where `ci:docs` calls `docs:record`). `docs_record.py` has `check` (C-414), `record <name>` (runs `asciinema rec --window-size 110x24 --idle-time-limit 2 --command "bash scripts/recordings/<name>.sh" --overwrite site/public/casts/<name>.cast`, flags confirmed with `asciinema rec --help` of the pinned 3.2.1, inside `ocx exec -g docs --`), and `render <name>` (`agg` with a fixed theme and speed to `docs/assets/<name>.gif`). It resolves the JDK the way `scripts/gradle_run.py` does (it calls the same `ocx --format json package env` for the Temurin 17 package and reads the `JAVA_HOME` row; read the function as it stands and import it by path, never recompute a store path) and exports `JAVA_HOME` and a `PATH` that starts with its `bin`, because the `docs` group holds only `node`, `pnpm` and the recorder tools and neither `java` nor the pinned Gradle's `bin/gradle` runs without it. It sets `HOME` to a scratch directory, `PS1='$ '` and a fixed `TERM`, so no personal path is recorded, and removes the scratch directory after. The two scripts are plain `bash`: each prints the command, runs it for real, and exits non-zero on the first failure. `library-quickstart.sh` copies the `StartLibrary.java` example and the `ocx-sdk` jar to a scratch directory and runs `java -cp ocx-sdk.jar StartLibrary.java` with `OCX_BINARY_PIN` set; `plugin-incremental.sh` materializes `kts-basic` (`:ocx-gradle-plugin:materializeFixture`, or `scripts/doc_project.py` if CW.4 recorded the fallback, which this step then writes with its test), puts the pinned Gradle distribution's `bin/gradle` on `PATH`, and runs the tool task, again, then `clean` and again with `--build-cache`. Each script's first line after the shebang is `# cast-of: <key>` naming a bound example (`start-library-java` and `exec-task.kotlin`); a script whose cast cannot be recorded says `# cast-pending: <reason>` instead, and `check` accepts that only while no cast file and no `<Terminal>` for it exists.
  - Check: `python3 -m unittest scripts.tests.test_docs_record` exits 0. Red: the fixture with `/home/someone` makes `check` exit 1 naming the cast and event.
  - Acceptance: `check` implements C-414 completely and has a red per clause.
- [ ] **Step P6.2:** Record the library cast
  - Files: `site/public/casts/library-quickstart.cast`, `.agents/plans/t6_findings/p6.md`
  - Covers: C-413, S-411
  - Details: build the jar (`python3 scripts/gradle_run.py --legs 25 :ocx-sdk:jar`), then `ocx exec -- task docs:record -- library-quickstart` (pass the name through the task's `CLI_ARGS`). Read the cast: `head -c 200`, the final printed line, and run `docs_record.py check`. Commit the cast; nothing regenerates it. If a path or the host name appears, fix the script's environment and record again; never edit a cast by hand.
  - Check: `python3 scripts/docs_record.py check` exits 0 over the committed cast. Red: append `/home/x` to a copy; `check` exits 1.
  - Acceptance: a real v3 cast, 110 columns, ending on the `ocx` version line.
- [ ] **Step P6.3:** Record the plugin cast and render the GIF
  - Files: `site/public/casts/plugin-incremental.cast`, `docs/assets/plugin-incremental.gif`, `.agents/plans/t6_findings/p6.md`
  - Covers: C-413, C-414, S-411
  - Details: run `plugin:dists`, `plugin:warm` and `publishPluginToTestRepo` (T5 tasks, read `taskfiles/plugin.taskfile.yml`) once, then `task docs:record -- plugin-incremental` and `task docs:render -- plugin-incremental`. The cast must show the three outcomes `SUCCESS`, `UP-TO-DATE`, `FROM-CACHE` from Gradle's own output; if a run does not produce one, the script is wrong, not the cast: fix the script and record again. Keep the GIF small (fixed speed, 110 columns); record its size in the findings file.
  - Check: `docs_record.py check` exits 0; `grep -c 'UP-TO-DATE' site/public/casts/plugin-incremental.cast` is at least 1.
  - Acceptance: cast and GIF committed; the check passes; the recorder is in no `ci:*` closure.

#### P7 Integration

Findings file: `FINDINGS/p7.md`. Every composing file. Starts from the tips of P1 to P6 merged.

- [ ] **Step I.1 (P7.1):** Wire the gate
  - Files: `taskfile.yml`, `taskfiles/docs.taskfile.yml`, `taskfiles/test.taskfile.yml`, `scripts/tests/test_task_surface.py`, `scripts/tests/test_agents_md.py`
  - Covers: C-416, C-417, S-416
  - Details: `ci:docs` becomes `docs:check`, `docs:sources`, `docs:inventory`, `docs:bridge`, `docs:build`, `docs:links`, `docs:lighthouse` (`docs:install` is a dependency of `docs:bridge` and `docs:build`, so the bridge reads an installed theme), with the description "Docs checks, site build and layout check, link check, then the Lighthouse gate"; remove the T1 `echo`. `docs:examples` is part of `docs:check` and runs there unscoped, both directions. `ci:test` gains `test:docs` after the tasks T3 to T5 added; `taskfiles/test.taskfile.yml` gets the body (resolve the binary with `task test:binary BINDING=ocx`, run `docsTest` through `gradle_run.py --legs 17`, then `scripts/junit_collect.py` through the same `defer` T3 used). Extend the two script tests so every task of C-416 exists in `task --list-all`, every backticked task in `AGENTS.md` exists, and `ci:docs` and `ci:test` contain the named tasks (`docs:sources` among them, so `doc_errors.py`, `doc_facts.py`, `docs_record.py check` and the site node tests run in CI) and no `docs:record`. Read `taskfile.yml` as it stands when this step runs; T3 to T5 changed it.
  - Check: `python3 -m unittest scripts.tests.test_task_surface scripts.tests.test_agents_md`; `ocx exec -- task baseline:check` exits 0. Red: delete `docs:lighthouse` from `ci:docs`; `baseline:check` fails `C-014`; revert.
  - Acceptance: the gate runs every check of the plan; `deploy-site.yml` and the other template files are byte-equal to the template.
- [ ] **Step I.2 (P7.2):** README, AGENTS.md, CHANGELOG, rules
  - Files: `README.md`, `AGENTS.md`, `CHANGELOG.md`, `agentic/rules/java-library.md`, `.claude/rules/java-library.md`, `.opencode/rules/java-library.md`, `grimoire.lock`
  - Covers: C-405, C-406, C-418, C-419
  - Details: `README.md` keeps its declarations and the line that states the tested `ocx` version (`task scripts:records` compares it with `gradle.properties` and `ocx.toml`; T1 C-008), gets one sentence and two links (the quickstarts on the site once deployed are not yet reachable: link the repository paths `docs/start/library.mdx` and `docs/start/plugin.mdx` and say the site is mounted at `/integrations/java/` after the owner deploys it), the GIF with a real `alt` text, and stays within the page rules; run `doc_declaration.py`, `prose.py`, `page_type.py` on it. `AGENTS.md` gains rows for the `docs:*` tasks, `test:docs`, the module `ocx-docs-examples`, the scripts and the rule that template-owned files and `deploy-site.yml` stay untouched. `CHANGELOG.md` gets an Unreleased entry in its existing style. `agentic/rules/java-library.md` gets deviation rows: the examples module outside Error Prone, NullAway, Checkstyle, the dependency gate and Spotless-Groovy; default-package example sources; plugin snippet keys declared in T5's index rather than in a header; the claim bridge with its removal condition; Lighthouse as the accessibility gate in place of the Rust SDK's axe run; the repository's markdownlint config `config/markdownlint/docs.jsonc` in place of the vendored one, with the Java, Kotlin, Groovy and properties fence tiers. Edit the path source only, then regenerate the grim copies and `grimoire.lock` with the repository's grim command (read `AGENTS.md`); `python3 -m unittest scripts.tests.test_deviation_rule` exits 0. No `docs/assets/README.md` is created; `docs/assets` holds only the GIF.
  - Check: `ocx exec -- task docs:check` and `python3 -m unittest scripts.tests.test_deviation_rule scripts.tests.test_agents_md`.
  - Acceptance: every new surface is documented in `AGENTS.md`; `grimoire.lock` is current (`task grim:check`).
- [ ] **Step I.3 (P7.3):** Gate proofs
  - Files: `scripts/gate_proof.py`, `scripts/tests/test_gate_proof.py`
  - Covers: C-402, C-403, C-404, C-406, C-414, C-415, S-405, S-406, S-413, S-414, S-417
  - Details: read both files as they stand (the working tree had uncommitted edits at planning time; do not revert them). Add one case per gate, each planting one violation in a scratch copy and expecting the named failure: a changed fence character (`--verbatim`), an orphan example key (`--keys`), an example key no `DocExample.run` names (`--tests`), `docs:sources` removed from `ci:docs` (`test_task_surface`), a page removed while its sidebar entry stays (`docs_inventory.py`), the claim added to the installed `nav.json` copy (`docs_bridge.py`), a cast with a home path (`docs_record.py`), `docs:record` added to `ci:docs` (`docs_record.py`), a `// doc:` line left in a built page (the generator test). The site-bound proofs (dead link, Lighthouse budget) run only in the full gate run of I.4, because they need the build and a browser; list them in the commit body, not in `gate_proof.py`.
  - Check: `python3 -m unittest scripts.tests.test_gate_proof` exits 0; `python3 scripts/gate_proof.py` shows each new case failing as planted.
  - Acceptance: every script-level gate of T6 has a proof that it can go red.
- [ ] **Step I.4 (P7.4):** Full gate, persona run, hand-offs
  - Files: `.agents/plans/t6_findings/p7.md`
  - Covers: C-401, C-415, C-417, C-419, S-401, S-414, S-415, S-418, S-419
  - Details: run `ocx exec -- task verify` once; it must be green, including `docs:lighthouse` and `docs:links`, and `git status --porcelain` must list nothing afterwards (no generated file is untracked or unignored). Plant a dead heading link and 900 list items once in a scratch copy and watch `docs:links` and `docs:lighthouse` go red; revert. Run the new script tests once on the Windows host (`task test:windows` with `OCX_WINTEST_DIR` set; record "not run: <reason>" when no Windows host exists). Then the persona run: open only `site/dist` and `ocx version` output, follow each quickstart from a clean directory with no repository checkout, using the staged local Maven repository (the `ocx-sdk` jar and the plugin published by `publishPluginToTestRepo` and `:ocx-sdk:publishToMavenLocal`-style staging into a scratch directory, passed to the run as a path) in place of the unpublished artifact, since the page's local-build route (`task gradle:run -- :ocx-sdk:jar`) needs the checkout and is verified by P1 and P6 only, write each stumble into `p7.md` as observed output (page, step, observed result, wanted result); if the harness offers a subagent without repository access, delegate this run to it and say so. This step edits no page: P1 owns the two quickstarts, and the fixes are Step I.5, made in the P1 worktree after this step, so the pipelines stay file-disjoint. Write the hand-offs in `p7.md`: the template and workflow needs, the theme release, the owner acts.
  - Check: `ocx exec -- task verify` exits 0; `git diff --stat <start>..HEAD -- .github taskfiles/baseline.taskfile.yml` is empty.
  - Acceptance: green gate, planted reds seen once, findings and hand-offs written.
- [ ] **Step I.5 (P7.5):** Persona fixes (was Step P1.4; it reads what Step I.4 writes, so it cannot run before P7)
  - Files: `docs/start/library.mdx`, `docs/start/plugin.mdx`, `.agents/plans/t6_findings/p1.md`, changed in the P1 worktree and merged into P7
  - Covers: S-418
  - Details: apply each stumble recorded in `.agents/plans/t6_findings/p7.md` by Step I.4 to the two quickstarts, changing only the sentences, fences or links the stumble names. The edits are made and committed in the P1 worktree, which owns the two pages, and the P1 branch is then merged into P7. A fence change goes into its source file by a finding for the orchestrator, never by an edit here (rule G and the freeze of `EX`). Write `No stumbles.` into `p1.md` when `p7.md` records none.
  - Check: `ocx exec -- task docs:check PAGES="docs/start/library.mdx docs/start/plugin.mdx"` exits 0; `ocx exec -- task docs:build` exits 0.
  - Acceptance: every recorded stumble is fixed or listed as a finding.

### Integration and review

- [ ] All pipelines merged; hub files edited only by the wave and P7; `site/pnpm-lock.yaml`, `ocx.lock` and the Gradle lockfiles regenerated only by the wave
- [ ] Integration gate: `ocx exec -- task verify` (concurrent with the review)
- [ ] `/hex-review` over the landed range, with the `docs-review` skill over the 28 pages and `ux-review` over the built site
- [ ] Documentation updates: `AGENTS.md`, `README.md`, `CHANGELOG.md`, `agentic/rules/java-library.md` (I.2)

## Dependencies

### Code Dependencies

| Package | Version | Purpose |
|---------|---------|---------|
| `@ocx-sh/theme` | 0.8.0 plus the one-hunk patch | the site theme; patch removed when a release carries the claim |
| `@astrojs/starlight` | 0.42.4 | docs framework; the theme's peer range is `>=0.42.0 <0.43` |
| `astro` | 7.5.1 | the Rust and Python SDK pin |
| `@lhci/cli`, `lighthouse`, `chrome-launcher`, `playwright-core` | as `../ocx-sh/ocx-sdk-python/site/package.json` pins them | Lighthouse driver, dev dependencies of `site` only |
| `ocx.sh/lychee/lychee` | 0.24.2 | built-output link check |
| `ocx.sh/asciinema/asciinema` | 3.2.1 | recorder, never in a gate |
| `ocx.sh/asciinema/agg` | 1.9.0 | GIF render, never in a gate |
| Kotlin and Groovy plugins, JUnit | as the consumer module uses them | the examples module; no new version |

### Service Dependencies

| Service | Status | Notes |
|---|---|---|
| npm registry | Needed once per install | `pnpm install --frozen-lockfile`; the theme must pass the pnpm release-age rule through the workspace exclusion |
| `ocx.sh` registry | Needed once for CW.1 and P6 | pins and the recorder tools |
| Chromium and its system libraries | Needed by `docs:lighthouse` | installed by the task with `playwright-core install`; `--with-deps` on CI needs the runner's root rights |
| Gradle distributions, warm plugin store | Needed by P6.3 only | T5's tasks provide them |
| Bunny storage zone, `BUNNY_STORAGE_KEY` | Owner act | deploy only; no gate needs it |

## Rollback Plan

1. Every change is additive: revert the T6 commits to remove `site/`, `docs/`, `ocx-docs-examples/` and the scripts. `settings.gradle.kts` loses one `include` line.
2. Restore T1's `ci:docs` (the `echo` and `docs:check` over `README.md` and `CHANGELOG.md`) and remove `test:docs` from `ci:test`.
3. Verify: `ocx exec -- task verify` and `ocx exec -- task baseline:check` exit 0.

## Risks

| Risk | Mitigation |
|---|---|
| Pages of three languages exceed the 14,200 byte HTML budget. | Examples per page are capped (one or two); `docs:lighthouse` reports the route; a page over budget is split, never the budget raised. |
| Lighthouse needs Chromium libraries absent on the machine or the runner. | The task installs Chromium and fails loudly with the command when it cannot start; the Python SDK's CI does the same with `--with-deps`. |
| T5's snippet index has another shape than this plan assumes. | CW.5 reads the file as it stands; a shape that cannot carry the key form of C-406 is a finding returned to the orchestrator before the wave closes. |
| `asciinema` has no Windows build. | The recorder is never in a gate; `ocx lock` resolved the package as an image index; Windows runs only script tests. |
| The theme release that carries the claim ships a changed `nav.json` shape and breaks the patch. | The patch is one hunk; `docs:install` runs `docs_bridge.py explain` when pnpm rejects it, with the removal steps. |
| A guide example drifts from the library after a later API change. | `docsTest` is in `ci:test` and `--verbatim` is in `ci:docs`; the failure names the key and the page. |
| `doc_examples.py` changes under a grim update. | The wrapper loads it by path and overrides two names; `test_doc_examples_jvm.py` fails on a changed signature. |
| T5's tool groups `plugin-fixtures` and `plugin-floor` fail baseline `C-005`, and T6's acceptance (`baseline:check` green) cannot then pass. | Precondition checked first in CW.1; T6 stops with `blocked` and the hand-off in Notes rather than regroup T5's tools. T6's own groups are `docs` only. |

## Open Questions

- [NEEDS CLARIFICATION: Does T6 wire the code-docs gate and write the `.code-docs-length.json` and `.code-docs-linkage.json` baselines that T1 named for it?] Recommended: no, leave it to the closing review T9 — it is a source-comment gate and not a docs-site gate, no sibling SDK wires it, and baselines written over about 410 generated files are a review decision; T6 lists it as a hand-off.
- [NEEDS CLARIFICATION: Does the site keep a Playwright and axe accessibility run beside Lighthouse, as the Rust SDK does?] Recommended: no — Lighthouse accessibility at 1 on every page, with `ocx-site check`, meets the mandate's accessibility check and the Python SDK passes it on an unpatched theme; add the axe run only if Lighthouse leaves a finding the review names.
- [NEEDS CLARIFICATION: Does the link gate check external URLs?] Recommended: no — `docs:links` runs lychee offline over built output so a third-party outage never reddens a pull request; external links are checked by `docs-review` on demand.

## Checklist

### Before Starting

- [ ] Spec/ADR approved: ADRs 0001 to 0003 accepted, T5 landed with its snippet index
- [ ] `ocx exec -- task baseline:check` exits 0 on the T5 tip (CW.1 checks it first)
- [ ] Dependencies available: `@ocx-sh/theme` 0.8.0, the three catalog pins, Chromium for P7
- [ ] Feature branch resolved (existing non-trunk branch, or `hex/<plan-slug>` created from the trunk)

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

**Hand-offs to the orchestrator** (acts outside this repository or on template-owned files; none is a builder step):

- `ocx-sh/website`: once a release carries commit `043a817` (theme and deploy action share a tag), tell the owner; then in `ocx-sh/conventions` bump the template so `deploy-site.yml` pins that action, run `ocx exec -- task copier:update` here, raise `@ocx-sh/theme` in `site/package.json`, delete `site/patches/@ocx-sh__theme.patch` and the `patchedDependencies` entry, and `docs_bridge.py` goes with them. Until then the deploy action refuses this site's claim; nothing here depends on it.
- `ocx-sh/website`: after the first deploy, flip the claim's `search` to `true` and the hub entry from planned to live (T8 owns the claim; the flip is owner-timed).
- T5 and the orchestrator, before T6 starts: `baseline:check` accepts only the five role groups (`C-005`), and T5's plan adds `plugin-fixtures` and `plugin-floor` and never mentions the check. Recommended fix: fold `jq` and `temurin-11` into the `test` group under distinct tool names and keep `ocx pull -g test` in `plugin_fixtures.py`; T6 stops at CW.1 until the check is green. Also on record: the template's `ci:docs` check mentions Lighthouse in the task summary only; this repository runs the real gate.
- The code-docs baselines of open question 1.

**Owner acts** (only the owner can do them):

- Review the CW.4 edits routed by `.github/CODEOWNERS` to the owner: `ocx-docs-examples/gradle.lockfile`, `buildscript-gradle.lockfile`, `settings-gradle.lockfile`, `gradle/verification-metadata.xml` and any `build-logic/` change. The wave names them in its commit body.
- Create the Bunny storage zone and store `BUNNY_STORAGE_KEY` in the GitHub environment `ocx.sh`, limited to `main` (`task bunny:onboard` in `ocx-sh/website`), then dispatch `deploy-site.yml` once the website release above exists.
- After the first Maven Central release, add the Javadoc link on `reference/library` (one line; javadoc.io serves the artifact) and replace the local-build route in the quickstarts with the dependency line.
- Release `ocx` 0.7.0 final; then raise the pins and the quickstarts' wording from "0.7.0 or later" only if the number changes.
- The first plugin release, so that the plugins block of the plugin quickstart resolves from the Plugin Portal or Central.

External acts (orchestrator), listed for the program: none beyond the hand-offs above; T6 files no issue and opens no pull request.

## Review record

Two review rounds ran on this track, the limit of the goal loop.

- Round 1 read the whole track with five seats and confirmed 44 of 46 findings: 10 functional, 4 checks that could not fail, the rest page statements and nits. All are fixed. Most functional findings were page statements the code contradicts, such as a command called mutating that the contract does not list.
- Round 1 also made the error binding real: `doc_errors.py` now compares every quoted SDK and plugin message with its source string.
- Round 2 read only the fixes with three seats and confirmed 8 findings: 5 functional, 3 nits. All are fixed. Two were gates that could pass wrongly: a Lighthouse page with a crashed run, and a quoted plugin message part with no binding.
- Integration gate on the final tree: `task verify` exits 0, with all 28 pages inside the Lighthouse budgets.
- Not fixed: the plugin's own `PROXY_AUTH` hint sentence in `ExecRunner` does not name the JVM option. The SDK message printed beside it does, and the pages say so.
- Not run on this machine: `task test:windows`. The site gates run on Linux only.
- Accepted limits: the errors and retry pages show the call only and name the whole example file. No library page links a JDK floor entry, because no such entry exists.
