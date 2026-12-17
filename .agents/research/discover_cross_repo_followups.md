# Research: Baseline render and the four cross-repo follow-ups for the Java SDK

## Metadata

**Date:** 2026-12-18
**Kind:** discover
**Domain:** ci-cd, packaging, devops
**Triggered by:** `.agents/discussions/java-sdk-bootstrap.md` (Requirements: render the conventions baseline; open and merge the four follow-ups)
**Expires:** 2027-01-18 (pins, tags and PR state move daily)
**Sources:** `../conventions` (`copier.yml`, `MANIFEST.toml`, `fleet.toml`, `docs/contract.md`, `README.md`, `src/**`, `scripts/baseline_check.py`, `scripts/adopt.sh`, `drift/check.py`, `tests/test_contract.py`, `.github/workflows/*`); `../website` (`packages/theme/src/nav.json`, `registry.mjs`, `starlight/index.mjs`, `.github/actions/deploy/*`, `.github/workflows/{release,site,verify-basic}.yml`, `infra/bunny/**`, `RELEASING.md`, `.github/CODEOWNERS`); `../grimoire-lore` (`skills/ocx-sdk-reference/*`, `rules/ocx-sdk.md`, `bundles/ocx-sdk-essentials.toml`, `publish.toml`, `taskfile.yml`, `.github/workflows/*`); `../ocx` (`website/**`, `.claude/artifacts/docs_ia.md`, `agentic/rules/subsystem-website.md`, `taskfiles/ci.taskfile.yml`, commits d30cdb03a, 51f6812ea, f2214552f, PRs #857 and #858); `../ocx-sdk-rust` (`.copier-answers.yml`, `ocx.toml`, `taskfile.yml`, `grimoire.toml`, `.github/workflows/release.yml`, `site/astro.config.mjs`, `site/patches/`, plan CW.1 and E3-E7); `../ocx-sdk-python/.copier-answers.yml`; `gh` read-only on ocx-sh/conventions#35, #40, #42, #43, ocx-sh/website#63, #64, #65, ocx-sh/grimoire-lore#45, ocx-sh/ocx#857, #858 and the rulesets of the five repositories.

Conventions in this file: `C/<path>` is `../conventions` read from `origin/main` (tag `v0.3.8`, commit `438174b`). The local `../conventions` checkout is 4 commits behind `origin/main` (still at `78686c9`, v0.3.7 content, deploy pin `v0.7.0`), and the local `../website` checkout sits on a branch that predates the Rust claim. Never read either working tree for current facts; every line number below is from `origin/main`. No build, test, install or write was run. The renders in section 3 are by hand from the templates, not by running copier.

## 0. Findings that change the plan (read first)

1. **The website claim is a four-hop chain, not one pull request.** Claim PR in `ocx-sh/website`, then a website release (a signed tag `vX.Y.Z` that publishes `@ocx-sh/theme` to npm), then a conventions PR that re-pins the deploy action, then a conventions release tag, then `copier update` in the SDK repository. The Rust run needed website#63, #64, #65 and conventions#43 for exactly this (section 5). Tags and releases are owner acts under the owner's global rules (publish, release, tag are not delegated); `C/.github/workflows/publish.yml:4-5` says "Only the owner creates tags".
2. **A site build fails without the claim, not only the deploy.** The theme throws at Astro `config:setup` when `base` is not a claim in the installed `@ocx-sh/theme` (`../website` `packages/theme/src/starlight/index.mjs:221`). So the SDK repository's `task ci:docs` (verify-basic `docs` job) needs a theme version that carries `/integrations/java/`. Rust bridged this with a `pnpm patch` of the theme (`../ocx-sdk-rust/site/patches/@ocx-sh__theme.patch`, `site/package.json:13` pins theme `0.7.0`) until a release existed.
3. **`ocx-sdk-rust` has no `fleet.toml` entry.** `origin/main` `fleet.toml` lists `ocx-sdk-python` (line 38, `adopted = false`) and no `ocx-sdk-rust`; the Rust plan marks E4 "not met" (`../ocx-sdk-rust/.agents/plans/plan_ocx_sdk_rust.md:1018`); the archaeology file lists it as undone. The Java entry is therefore the first of its kind for a freshly rendered SDK; the nearest precedent is conventions#35 (devcontainer-features: new entry, `adopted = false`, flipped to true after the adoption PR).
4. **The existing hand-made `grimoire.toml` lacks `ocx-theme`; the existing `ocx.toml` lacks `task` and every group.** Both would fail `baseline:check` (section 3). Both are seeded-once, so copier will not touch them (`C/copier.yml:9-19`); they are edited by hand.
5. **`release.yml` is not part of the template.** The conventions render has no release workflow (`C/MANIFEST.toml`). The Rust `release.yml` is repo-owned and hand-written. Template-owned files must never be hand-edited, so nothing about Maven Central can come from the baseline.
6. **Merging the website claim redeploys the production root site** (`../website/.github/workflows/site.yml` push paths include `packages/theme/**`; repo variable `BUNNY_DEPLOY` is `true`). Merging to `ocx-sh/ocx` main triggers a canary release run and a docs deploy (section 7).
7. **The lore edit must bump a version to ship.** `grim publish --announce` skips versions that already exist (`../grimoire-lore/.github/workflows/publish.yml`, comment "Skip-existing is the default"). Editing `languages.md` without bumping `[skills.ocx-sdk-reference] version` in `publish.toml:867-869` publishes nothing.
8. **The ocx repository needs 1 approving review**; the other three repositories need none (rulesets, section 8).

## 1. Rendering the baseline

### 1.1 Tooling and where it comes from

- copier is `9.18.2`, run through `uvx`: `C/copier.yml:4` `_min_copier_version: "9.18.2"`, `C/src/taskfiles/baseline.taskfile.yml:10` `COPIER_VERSION: "9.18.2"`. It is not in the `ocx.sh` catalog ("neither tool is in the ocx index", same file lines 8-9). `uv` is `ocx.sh/astral-sh/uv:0.13.0` in the `lint` group (`C/src/ocx.toml.jinja:10-16`).
- The template source is `https://github.com/ocx-sh/conventions.git` (the `_src_path` in every `.copier-answers.yml`); `_subdirectory: template` (`C/copier.yml:5`); the generated `template/` is built from `src/` + `MANIFEST.toml` by `task template:build`, and `template:check` fails CI if stale (`C/README.md` Layout table).
- No `_tasks`, `_migrations` or `_jinja_extensions`, so `--trust` is never needed (`C/copier.yml:1-2`, `C/docs/contract.md` line 27).
- Latest tag at `origin/main`: `v0.3.8` (`438174b`, "pin the website deploy action at v0.8.0 (#43)"). Tags are `v0.3.6`, `v0.3.7`, `v0.3.8`.

### 1.2 The exact command sequence (existing repository, non-interactive)

The Rust precedent (`../ocx-sdk-rust/.agents/plans/plan_ocx_sdk_rust.md:392-395`, step CW.1):

```
uvx --from copier==9.18.2 copier copy --defaults --data-file <answers.yml> --vcs-ref <tag> \
    https://github.com/ocx-sh/conventions.git .
```

- `--defaults` answers every unanswered question with its default; `--data-file` carries the answers of section 1.3. Add `--overwrite` only if a template-owned file already exists in the target (none exist in the Java tree today, see below); `adopt.sh` uses `--overwrite` (`C/scripts/adopt.sh:63`).
- `scripts/adopt.sh <dest> <fleet-key>` is the fleet's own wrapper: it reads the answers from `fleet.toml`, adds `repo_owner` from the `repo` field, runs the command above with the latest `v*` tag (`adopt.sh:17`), rewrites `_src_path` to the upstream URL, removes `removed_by_adoption` paths (`.github/dependabot.yml`, `Taskfile.yml`), and merges missing tools into an existing tracked `ocx.toml`. **It refuses a dirty tree** (`adopt.sh:12-13`, `git status --porcelain` must be empty) and only merges `ocx.toml` when `HEAD:ocx.toml` exists (`adopt.sh:81`). In `ocx-sdk-java` today `ocx.toml` and `ocx.lock` are untracked and `.agents/research/discover_jvm_lore_checklist.md` is untracked, so `adopt.sh` does not fit without committing first; it also needs a `fleet.toml` key, which does not exist yet (section 4). Plain `copier copy` (the Rust way) has neither limit.
- Copier does not need a clean tree. Files in `_skip_if_exists` (`C/copier.yml:9-19`: `taskfile.yml`, `ocx.toml`, `grimoire.toml`, `AGENTS.md`, `.gitleaks.toml`, `.bazelrc`, `MODULE.bazel`, `.github/renovate-local.json`, `.github/workflows/basic-repo.yml`, `.github/workflows/deep-repo.yml`) are skipped silently when present.
- Files the template does not render and the repo writes by hand: `.gitignore` (Rust plan CW.1 writes one; the Rust list is `target/`, `.claude/state/`, `site/node_modules/`, `site/dist/`, `site/.astro/`, `site/src/content/`), `LICENSE`, the build files.
- Then: `ocx lock` (relock; never delete the lock), `ocx exec -- task setup` (`ocx pull`, `grim lock` if missing, `grim install`, arm prek hooks; `C/src/taskfiles/baseline.taskfile.yml` `setup`), commit the rendered files, then `ocx exec -- task baseline:check` and `task lock:check`. Commit before `lock:check`: `grim:check` fails on any untracked or unstaged change in the client directories (`baseline.taskfile.yml:74-104`; the filter `grep -v '^. '` keeps worktree-changed and untracked lines, "staged is fine"), and the render adds `.claude/skills/.gitattributes` and its four siblings, which are untracked until staged.
- **Updating later:** `ocx exec -- task copier:update -- --vcs-ref <tag>` (`baseline.taskfile.yml:254`; it runs `ocx exec -g lint -- uvx --from copier==9.18.2 copier update --defaults {{.CLI_ARGS}}`). `copier update` re-renders template-owned files only; `.copier-answers.yml` records `_commit` (a tag when `--vcs-ref` is a tag) and `_src_path`.
- The recorded `_commit` must stay reachable in `_src_path` and `baseline:check` re-renders that commit; a tag is reachable, a dirty local template is not (`baseline_check.py:52-60`, "re-render: recorded _commit ... is not reachable").

### 1.3 Every question and the answer a JVM SDK repository gives

Rust and Python answers for comparison are in `../ocx-sdk-rust/.copier-answers.yml` and `../ocx-sdk-python/.copier-answers.yml` (both `_commit: v0.3.8`, `_src_path: https://github.com/ocx-sh/conventions.git`). The discussion fixes the answers at `.agents/discussions/java-sdk-bootstrap.md:137-139`.

| Question (`C/copier.yml` line) | Type, default | Java answer | Why |
|---|---|---|---|
| `repo_name` (21) | str, required | `ocx-sdk-java` | Names the repo in `CLAUDE.md` heading and in the nightly cron minute (`sha256(repo_name)[:4] % 60`, `verify-deep.yml.jinja:16`). |
| `repo_owner` (25) | str, `ocx-sh` | `ocx-sh` | Used by `renovate.json` (`local>ocx-sh/ocx-sdk-java//.github/renovate-local`). Same as Rust and Python. |
| `profile` (30) | `full` \| `mirror`, `full` | `full` | `mirror` renders only lint and gate. A site, test and deep tier need `full`. |
| `maintainers` (38) | list, `["michael-herwig"]` | default (`[michael-herwig]`) | Assignee of the issue form. Rust and Python record the same. |
| `bazel` (51) | bool, `false`, only `full` | `false` | The build tool is Gradle (discussion line 93). `true` would add `bazel/baseline.bazelrc`, `.bazelrc`, `MODULE.bazel` and a `build` job. |
| `languages` (57) | multiselect, `[]`, allowed list includes `jvm` (`copier.yml:57-79`) | `[jvm]` | Renders only one thing: the `jvm-essentials` bundle line (section 3). `typescript` is optional: Python adds it (`typescript-essentials` bundle); Rust does not, and its site is also Astro. Adding it forces the `typescript-essentials` bundle into `grimoire.toml` (`baseline_check.py:151-164`). |
| `site` (82) | null or `{dir, dist, deploy, path?, paths?}` | `{dir: site, dist: site/dist, deploy: true, path: /integrations/java, paths: [...]}` | `deploy: true` renders `deploy-site.yml`; `path` gets a trailing `/` at render (`deploy-site.yml.jinja:1-2`). `paths` are extra push-trigger globs for the deploy (Rust and Python: `docs/**`, `src/**`, `CHANGELOG.md`). The Java source layout is not fixed yet, so the Java `paths` set is open (section 10). `dir` and `dist` must be strings; unknown keys fail the validator (`copier.yml:90-113`). |
| `deep_os` (116) | multiselect, `[ubuntu-latest]` | `[ubuntu-latest, macos-latest, windows-latest]` | The discussion requires the three-OS deep tier. Allowed set: `ubuntu-latest, ubuntu-24.04-arm, macos-latest, macos-15-intel, macos-26, windows-latest, windows-11-arm`. The matrix is `os: [...]` of the answer; there is no JDK or Gradle axis. |
| `bazel_cache_write` (138) | `main`\|`trusted`, `main`, only with `bazel` | not asked (bazel false) | |
| `submodules` (149) | bool, `false` | `false` | `true` would add `submodules: recursive` to every checkout. Rust and Python: `false`. |
| `repo_workflows` (155) | `false` or `{secrets: [..]}` | `false` | `true` adds a `repo` job to `verify-basic` and `verify-deep` calling the seeded `basic-repo.yml` / `deep-repo.yml`, which the repo owns (secrets must be declared by hand in both). This is the only template-sanctioned place for a repo-owned CI job (for example a JDK x Gradle matrix); Rust and Python use `false`. Open design point, not decided here. |
| `zizmor_ignore` (182) | list of `.github/workflows/<name>.yml`, `[]` | `[]` | Only for workflows another tool generates. A hand-written `release.yml` is fixed, not listed (copier help text). |
| `theme_bundle` (198) | bool, default `site is not none` | `true` | Renders `ocx-theme = ".../ocx-theme:latest"` in `grimoire.toml`; `baseline:check` demands it when true (`baseline_check.py:164`). |

Answers file for Java, in the form of the sibling files (derived from the Rust file, not yet written):

```yaml
bazel: false
deep_os: [ubuntu-latest, macos-latest, windows-latest]
languages: [jvm]
maintainers: [michael-herwig]
profile: full
repo_name: ocx-sdk-java
repo_owner: ocx-sh
repo_workflows: false
site: {deploy: true, dir: site, dist: site/dist, path: /integrations/java, paths: [<TBD>]}
submodules: false
theme_bundle: true
zizmor_ignore: []
```

### 1.4 Rendered files

Rendered for `profile: full`, `bazel: false`, `site.deploy: true`, `repo_workflows: false` (derived from `C/MANIFEST.toml`; "when" keys: `bazel`, `site`, `site.deploy`, `repo_workflows`):

Template-owned (rewritten on every `copier update`; hand edits fail `baseline:check`, `baseline_check.py:52-87`):
- `.copier-answers.yml` (excluded from the diff, `baseline_check.py:80`), `taskfiles/baseline.taskfile.yml`, `.pre-commit-config.yaml`, `cliff.toml`, `renovate.json`, `CLAUDE.md` (one line, `@AGENTS.md`, `C/src/CLAUDE.md`)
- `.github/workflows/{verify-basic,verify-deep,claude,issues,deploy-site}.yml`, `.github/zizmor.yml`, `.github/ISSUE_TEMPLATE/{config,report}.yml`
- `.claude/skills/.gitattributes`, `.claude/rules/.gitattributes`, `.opencode/skills/.gitattributes`, `.opencode/rules/.gitattributes`, `.agents/skills/.gitattributes`
- Not rendered here: `bazel/baseline.bazelrc` (needs `bazel`).

Seeded once (written on first copy, repo-owned afterwards; `_skip_if_exists`):
- `taskfile.yml` (stub tasks, `C/src/taskfile.yml.jinja`), `ocx.toml`, `grimoire.toml`, `AGENTS.md` (TODO skeleton, `C/src/AGENTS.md.jinja`), `.gitleaks.toml`, `.github/renovate-local.json`.
- Not rendered here: `.bazelrc`, `MODULE.bazel`, `basic-repo.yml`, `deep-repo.yml`.

Of the seeded files, `ocx.toml` and `grimoire.toml` already exist in `ocx-sdk-java` (so they are skipped), and `taskfile.yml`, `AGENTS.md`, `.gitleaks.toml`, `.github/renovate-local.json` do not (so they are written as stubs). The Rust SDK's `taskfile.yml` shows the repo-owned shape that replaces the stub (includes `rust`, `sdkgen`, `test`, `docs`, `release`, `family`, `tools`, `scripts` namespaces; `../ocx-sdk-rust/taskfile.yml:3-23`).

No file in `.claude/`, `.opencode/` or `.agents/skills/` of the Java tree collides with the five `.gitattributes` the template writes (the client directories hold grim output only), so no overwrite prompt arises in non-interactive mode.

### 1.5 What `baseline:check` and `lock:check` verify

`task baseline:check` (`baseline.taskfile.yml:126-151`) clones `_src_path`, checks out `_commit` (a dirty or unreachable commit falls back to `--commit-unresolved` and fails), then runs `scripts/baseline_check.py` under `uv run --with pyyaml==6.0.3`:
- **Drift:** re-renders `_commit` with the recorded answers via `copier copy --defaults --vcs-ref` and byte-compares (CRLF-normalised) every template-owned path of the MANIFEST that applies to the answers (`baseline_check.py:52-87`).
- **C-003:** the root taskfile defines `ROOT_TASKS` = `verify, ci:lint, ci:test, ci:build, ci:docs, ci:deep` (**`ci:build` even without Bazel**) and the flat-included baseline tasks `setup, hooks:install, lock:check, grim:check, secrets, baseline:check, release:prepare, copier:update` (`baseline_check.py:24-26, 95-111`).
- **C-014:** for a repo with a `site`, `task --summary ci:docs` must mention "lighthouse" (case-insensitive) (`baseline_check.py:109-111`). Rust satisfies it with an `echo` line that says the a11y gate "stands in for the Lighthouse budget" (`../ocx-sdk-rust/taskfile.yml`, `ci:docs`). A Java `ci:docs` needs the same.
- **C-005 (`ocx.toml`):** every tool ref matches `^[^:\s]+:\d+\.\d+\.\d+([-+_][\w.+-]*)?$` (`baseline_check.py:28`, so `0.7.0-canary_20261217191837` passes; `latest` and `:21` do not); the baseline tools exist: `task` default, `prek gitleaks grim uv` in `lint`, `git-cliff` in `release` (`baseline_check.py:24`); only the groups `lint, test, build, docs, release` exist (`baseline_check.py:23`); `ocx.lock` is tracked in git.
- **C-006 (`grimoire.toml`):** `options.clients` contains claude, codex, opencode; `[bundles]` contains `docs-essentials`, `code-docs-essentials`, `<lang>-essentials` per language and `ocx-theme` when `theme_bundle`; `ocx-theme` present while `theme_bundle` is false also fails (`baseline_check.py:151-170`). Extra bundles (`ocx-sdk-essentials`) are fine.
- **Q7:** a `package.json` `packageManager: pnpm@X` equals the ocx pnpm pin when both exist (the site's `package.json`).

`task lock:check` = `ocx lock --check` (ocx.lock current against ocx.toml) plus `task grim:check`: `grimoire.toml` clients include claude/codex/opencode, `grim install` succeeds (fails with exit 65 on a stale `grimoire.lock`, 79 if missing), and the grim output paths (`.claude/skills|rules|agents`, `.opencode/skills|rules`, `.agents/skills`, `.claude/settings.json`, `opencode.json`) have no unstaged or untracked changes (`baseline.taskfile.yml:68-104`). A newer upstream digest behind a floating `:latest` tag is not a failure.

## 2. The contract between the rendered CI and the repository

All workflows: top-level `permissions: {}`, every `uses:` a 40-hex SHA with a `# vX` comment, `persist-credentials: false`, no path filters on `verify-*` (`C/docs/contract.md:86-90`; enforced by `tests/test_contract.py` C-009). The setup action is `ocx-sh/conventions/.github/actions/setup@<conventions commit>`; it installs ocx `0.6.6` through setup-ocx and the requested groups (`C/.github/actions/setup/action.yml`). It has no JDK, Gradle or cache input; the only caches it knows are the Bazel remote cache and OTLP telemetry.

| Workflow | Trigger | Jobs and what each calls | Groups installed | Secrets |
|---|---|---|---|---|
| `verify-basic.yml` | `pull_request`, `push: main`, `merge_group`, `workflow_dispatch` | `lint`: `task ci:lint`, `task lock:check`, `task baseline:check`, `task secrets`, `task workflows:lint` (checkout `fetch-depth: 0`). `test`: `task ci:test`, then JUnit to `target/reports/junit/*.xml` (telemetry push + `mikepenz/action-junit-report`, `require_tests: false`). `docs` (only with `site`): `task ci:docs`, uploads `target/reports/` as artifact `docs-reports` (also on failure). `build` only with `bazel`. `basic-gate`: `if: always()`, needs all, the single required check (`verify-basic.yml.jinja:40,45-49,75,81,156,161,195`). | `lint`: `default,lint`; `test`: `default,test`; `docs`: `default,docs` | `OTEL_OTLP_AUTH` (optional) |
| `verify-deep.yml` | nightly cron `<MM> 3 * * *`, `workflow_dispatch`, `workflow_call`, `pull_request: types [labeled]` gated on label `run-deep` | `deep`: matrix `os` = `deep_os`, `task ci:deep`, JUnit upload `junit-<os>` (`verify-deep.yml.jinja:16,33,51,60`). `nightly-red`: opens, updates or closes one issue labelled `nightly-red` on scheduled runs; creates the label itself. | **`default,test` only** (plus `build` with Bazel) | `OTEL_OTLP_AUTH` (optional) |
| `deploy-site.yml` | `push: main` with `paths: [<site.dir>/**, ocx.toml, ocx.lock, <site.paths>]`, `workflow_dispatch` (no `pull_request`) | one job `deploy`: environment `ocx.sh`, concurrency `deploy-site`, setup `default,docs`, `task ci:docs`, then `ocx-sh/website/.github/actions/deploy@<sha> # v0.8.0` with `dist: <site.dist>`, `path: "/integrations/java/"`, `storage-key: secrets.BUNNY_STORAGE_KEY` (`deploy-site.yml.jinja:11-51`). | `default,docs` | `BUNNY_STORAGE_KEY` in environment `ocx.sh` |
| `claude.yml` | `pull_request` (opened, synchronize, ready_for_review), issue and review comments | token gate, PR review, `@claude` responder, issue handler. Every job skips green when `CLAUDE_CODE_OAUTH_TOKEN` is empty or the PR is from a fork (`C/docs/contract.md:139-150`). Calls no task. | none | `CLAUDE_CODE_OAUTH_TOKEN` (org secret) |
| `issues.yml` | `issues: opened`, `workflow_dispatch` (input `issue`) | one `ping` job: Discord ping for outsiders' issues; skips green when `OCX_ISSUES_HOOK` is empty. Calls no task. | none | `OCX_ISSUES_HOOK` (org secret) |
| `release.yml` | **not template**; repo-owned. The Rust one is `workflow_dispatch` only with inputs `version` and `dry_run` (default true), jobs `verify` (setup `default,lint,test,docs`, checks X.Y.Z and that tag `v<version>` points at the dispatched commit, calls `task release:validate VERSION=...` then `task release:verify`) and `publish` (needs `verify`, `if: !dry_run`, environment `crates-io`, `id-token: write`, calls `task release:publish`) (`../ocx-sdk-rust/.github/workflows/release.yml`). | | | per registry, owner-held for Java |

Org-level and repo-level prerequisites (none can be created by the SDK repository's own files):
- Org secrets: `OTEL_OTLP_AUTH`, `CLAUDE_CODE_OAUTH_TOKEN`, `OCX_ISSUES_HOOK` (`C/README.md` "Owner acts"). All optional; absent means a green skip.
- Repo: environment `ocx.sh` (branch policy `main` only) holding `BUNNY_STORAGE_KEY`, created by the owner with `task bunny:onboard -- ocx-sh/ocx-sdk-java` in `../website` (needs `BUNNY_API_KEY`, never present in CI; `../website/infra/bunny/README.md:7-33`). Without the secret the deploy action fails before any request (`action.yml` input `storage-key`: "An empty value fails the run before any request").
- Label `run-deep` (a PR in `verify-deep` runs only when this label is added); `nightly-red` is created by the workflow.
- Ruleset on the default branch, "applied at rollout" per the contract: `pull_request` (0 approvals), `non_fast_forward`, required check `basic-gate`, bypass `OrganizationAdmin` only (`C/docs/contract.md:147-150`). `ocx-sdk-rust` today has only `deletion` and `non_fast_forward`; `ocx-sdk-java` has no rules and no environments (`gh api` read).
- Runner OS: `verify-basic` is `ubuntu-latest` only; `verify-deep` takes the `deep_os` list.

What the repo must define so the jobs pass (all in the repo-owned `taskfile.yml`):
- `ci:lint`, `ci:test`, `ci:build`, `ci:docs`, `ci:deep`, `verify` (`ROOT_TASKS`). Stubs from the template exit 0 (`C/src/taskfile.yml.jinja`). `ci:test` and `ci:deep` must write JUnit XML into `target/reports/junit/`; the `docs` job uploads whatever `ci:docs` leaves under `target/reports/`. `ci:docs` must mention Lighthouse in its summary (C-014). `verify` in the Rust repo is `ci:lint`, `lock:check`, `baseline:check`, `secrets`, `workflows:lint`, `ci:test`, `ci:docs` (the sequence verify-basic runs; `../ocx-sdk-rust/taskfile.yml` `verify`).
- Optional hooks, detected by name: `hooks:pre-commit`, `hooks:repo-commit-msg`, `release:bump-files`, `release:gate`, `release:validate`, `release:verify` (`C/docs/contract.md:44-62`). `task release:prepare` refuses unless the newest `verify-deep` run on the default branch (event schedule or dispatch) is green, unless a `release:gate` hook replaces the check.
- Tool groups: each job installs only its own group (table above), so a task a job calls must find its tool in that group or call `ocx exec -g <group> --`. Precedent: Rust's `ci:deep` ends with `ocx exec -g lint -- cargo-deny check advisories` because `cargo-deny` sits in `lint` and the deep job installs `default,test` (`../ocx-sdk-rust/taskfile.yml`, `ci:deep` last line comment). The same constraint applies to the JDK, the Gradle wrapper's JVM and any lint tool a Java gate needs.

Rust- and Python-specific in the template, and JVM gaps:
- Template language branches: only `ocx.toml.jinja:21-24` (`uv` in `[group.test.tools]` for `python`) and the `<lang>-essentials` bundle loop. `jvm` renders nothing else: no JDK binding, no Gradle, no taskfile include, no CI job (`C/src/ocx.toml.jinja`, `C/src/grimoire.toml.jinja:11-13`).
- `renovate/default.json` has ecosystem groups for `ci`, `js`, `rust`, `python` only (matchCategories at lines 71, 87, 103, 119; groupNames "github actions (non-major)", "npm (non-major)", "cargo (non-major)", "python (non-major)"); no `java`/`gradle` group, so Gradle updates fall under `config:recommended` ungrouped. Per-repo rules go in `.github/renovate-local.json` (seeded once).
- No JDK setup step, no Gradle home cache, no toolchain handling in the setup action or any template workflow. Template-owned workflows cannot be hand-edited, so a Gradle cache step is either part of a repo task, or a gap for `ocx-sh/conventions`. The discussion says "a gap goes to `ocx-sh/conventions`" (`.agents/discussions/java-sdk-bootstrap.md:144`). `repo_workflows` is the one sanctioned escape hatch for repo-owned jobs.
- Windows: Task embeds a POSIX shell, so task bodies run unchanged; the Rust root taskfile still sets `PYTHON` by OS and `PYTHONUTF8=1` because scripts are Python (`../ocx-sdk-rust/taskfile.yml:27-32`).

## 3. `ocx.toml.jinja` and `grimoire.toml.jinja` for `languages: [jvm]`, `theme_bundle: true`

By hand from `C/src/ocx.toml.jinja` and `C/src/grimoire.toml.jinja` (answers: full, no bazel, site non-null, jvm). The comment header of `ocx.toml.jinja:1-6` is kept.

Rendered `ocx.toml`:

```
[tools]
task = "ocx.sh/go-task/task:3.53.1"

[group.lint.tools]
prek = "ocx.sh/prek/prek:0.5.5"
gitleaks = "ocx.sh/gitleaks/gitleaks:8.30.1"
actionlint = "ocx.sh/actionlint/actionlint:1.7.12"
grim = "ocx.sh/grimoire/cli:0.17.0"
uv = "ocx.sh/astral-sh/uv:0.13.0"

[group.test.tools]          # always declared, empty for jvm (the uv line is python-only)

[group.docs.tools]          # site is non-null
node = "ocx.sh/nodejs/node:24.21.0"
pnpm = "ocx.sh/pnpm/pnpm:11.22.0"

[group.release.tools]
git-cliff = "ocx.sh/git-cliff/git-cliff:2.14.2"
```

Rendered `grimoire.toml`:

```
#:schema https://grimoire.rs/schemas/grimoire-config.schema.json
# Seeded once ... [comment]
[options]
clients = ["claude", "codex", "opencode"]

[bundles]
docs-essentials = "ghcr.io/ocx-sh/lore/docs-essentials:latest"
code-docs-essentials = "ghcr.io/ocx-sh/lore/code-docs-essentials:latest"
jvm-essentials = "ghcr.io/ocx-sh/lore/jvm-essentials:latest"
ocx-theme = "ghcr.io/ocx-sh/lore/ocx-theme:latest"

[skills]

[rules]
```

Differences from the hand-made files in `ocx-sdk-java`:

| File | Hand-made | Render | Consequence |
|---|---|---|---|
| `ocx.toml` | `#:schema` header, `[tools]` empty (`ocx.toml:1-4`, 121 bytes) | `task` in `[tools]`; groups lint, test, docs, release | C-005 fails today: baseline tools `task`, `prek`, `gitleaks`, `grim`, `uv`, `git-cliff` are absent. `ocx.lock` is `tool = []` at `lock_version = 4` (`ocx.lock`), untracked; relock after the edit. |
| `grimoire.toml` | clients `["claude","opencode","codex"]`; bundles `code-docs-essentials`, `docs-essentials`, `jvm-essentials`, `ocx-sdk-essentials` | clients order `claude, codex, opencode`; bundles `docs-essentials`, `code-docs-essentials`, `jvm-essentials`, `ocx-theme` | Missing `ocx-theme` fails C-006. `ocx-sdk-essentials` is **not** in the render: the template knows only `<lang>-essentials` and `ocx-theme`. The Rust and Python repos keep it by hand (`../ocx-sdk-rust/grimoire.toml`, `../ocx-sdk-python/grimoire.toml`). C-006 only requires the wanted set to be a subset, so keeping `ocx-sdk-essentials` is legal; losing it needs a re-render that overwrites the file, which copier never does for a seeded file. |
| `grimoire.lock` | tracked, `declaration_hash` over the current toml, `generated_by = "grim 0.17.2"` | n/a | Any edit of `grimoire.toml` needs `grim lock` and `grim install`, and the new `ocx-theme` skills and rules land in `.claude/`, `.opencode/`, `.agents/skills/` and must be committed (`grim:check`). |

Rule of thumb for the planner: write `ocx.toml` and `grimoire.toml` by hand as the render plus the Java additions; never delete them before `copier copy`, or the render would drop `ocx-sdk-essentials`.

## 4. `fleet.toml`

- **Format:** `schema = 1`, then one `[repos.<key>]` table per repository and a `[repos.<key>.answers]` table of copier answers (`C/fleet.toml`). Keys per repo: `repo` (`owner/name`), `path` (local checkout directory name under the fleet root), `iteration` (1 canary, 2 fleet, 3 mirrors), `adopted` (bool), `excluded` (bool); `excluded` repos carry a `reason` and no `iteration` (`tests/test_contract.py:838-852`, C-023). Comments on entries are free text.
- **Consumers:** `scripts/adopt.sh` reads `[repos.<key>.answers]` and the owner from `repo` (`adopt.sh:17-26`); `drift/check.py` (C-017, daily `status.yml` at 05:17 UTC, publishes the status page, exit 2 only on invalid input); `.github/workflows/renovate.yml` builds `RENOVATE_REPOSITORIES` from every repo with `adopted = true` (`renovate.yml` lines 31-48, hourly weekdays); `tests/test_adopt.py`, `test_drift.py`, `test_renovate.py`, `test_selftest.py` read it; `C-023` requires the fixed `INVENTORY` list of paths to exist (does not include `ocx-sdk-java`).
- **Neighbouring entries to copy from** (`C/fleet.toml`): `ocx-sdk-python` (lines 38-52, `iteration = 1`, `adopted = false`, site `{ dir = "site", dist = "site/dist", deploy = true, path = "/integrations/python" }`, languages `["python","typescript"]`, three-OS `deep_os`, `theme_bundle = true`); `devcontainer-features` (line 88, adopted).
- **Entry for `ocx-sdk-java`** (shape, from those two; not yet written):

```toml
[repos.ocx-sdk-java]
repo = "ocx-sh/ocx-sdk-java"
path = "ocx-sdk-java"
iteration = 1
adopted = false          # flip to true after the adoption lands (conventions#35 precedent)
excluded = false

[repos.ocx-sdk-java.answers]
repo_name = "ocx-sdk-java"
profile = "full"
bazel = false
site = { dir = "site", dist = "site/dist", deploy = true, path = "/integrations/java" }  # Astro base /integrations/java/
languages = ["jvm"]
deep_os = ["ubuntu-latest", "macos-latest", "windows-latest"]
theme_bundle = true
```

  `fleet.toml` answers omit `repo_owner` (derived), `maintainers`, `submodules`, `repo_workflows`, `zizmor_ignore` (defaults). The Python entry also omits `site.paths` though the Python repo's answers file records them; entries and repo answers can differ, and `adopt.sh` would then render without `paths`.
- **CI on a conventions pull request:** `verify-basic` of the conventions repo (`lint` = `ci:lint`, `lock:check`, `baseline:check`, `secrets`, actionlint, zizmor; `test` = `ci:test` including `tests/test_contract.py` C-023 and the drift and renovate tests; `basic-gate`), plus `claude.yml` review jobs. conventions#35 and #40 (fleet-only changes) ran exactly: Token gate, lint, test, PR review, basic-gate, JUnit report, all green. The repository has **no branch ruleset** (`gh api .../rules/branches/main` is empty) and allows merge, squash and rebase.
- **What merging triggers:** nothing deploys. A push to `main` runs the repository's own `verify-basic`. `status.yml` reads `fleet.toml` on its next daily run (05:17 UTC) or dispatch; `renovate.yml` picks the repo up on its next hourly weekday run only once `adopted = true` (it lists no repo when none is adopted: "nothing to renovate"). `publish.yml` runs only on a `v*` tag push (owner only). Not verified: what `drift/check.py` reports for an `adopted = false` repo that already has a `.copier-answers.yml`.
- **Precedent gap:** no merged PR adds an SDK repository after its render; #35 added a repo before adoption. Rust never got an entry (finding 3).

## 5. `ocx-sh/website`: the claim

### 5.1 How a site claims a path

- `packages/theme/src/nav.json` holds `claims` (array of `{path, repo, search}`), hub `entries`, `sections`, `hubs` (`origin/main` lines: `"claims"` at 52, `/integrations/python/` claim at 62, `/integrations/rust/` claim at 63, entries `python` 125, `rust` 134, `java` 143). Validation is `packages/theme/src/registry.mjs` (rules C-002..C-006): an internal `href` must be a claim path (line 136, 173), and "an entry has an href iff it is not planned" (line 170). The reverse is not enforced: a claim without an entry is legal (`/integrations/`, `/team/` have no hub entry).
- **`ocx-sdk-java` is already on the integrations hub as a planned entry:** `{"id":"java","hub":"integrations","category":"sdks","label":"Java","meta":"ocx-sdk","desc":"The same resolver, on the JVM.","planned":true}` (`nav.json:143-150` at `origin/main`). A claim PR therefore flips this entry (drop `planned`, add `"href": "/integrations/java/"`) instead of adding one; the Rust PR added a new entry because none existed. `desc` has a 60-character cap (fixture `C-006--desc-over-60`).
- Claim to add: `{ "path": "/integrations/java/", "repo": "ocx-sh/ocx-sdk-java", "search": true }`, placed after the Rust claim (line 63) to match the Rust diff's placement.

### 5.2 What the three Rust pull requests changed, and why three

All three by the owner account, merged within 17 hours:

| PR | Merged | Files | Why it exists |
|---|---|---|---|
| [website#63](https://github.com/ocx-sh/website/pull/63) `feat(nav): claim /integrations/rust/ for ocx-sh/ocx-sdk-rust` | 12-16 10:39 | `packages/theme/src/nav.json` (+claim, +entry), `packages/theme/test/registry.test.ts` (two expected lists), `infra/bunny/__snapshots__/{match-golden.txt,plan-dev.json,plan-prod.json}`, `infra/bunny/{rules.test.ts,s114.test.ts}` (rule counts 20/19 to 21/20; origin-rule order list; one more `onboardMain` call and one more exit code `0`), `infra/bunny/README.md` (rule counts 19/18 to 21/20) | The claim itself. A claim also creates an edge rule `ocx:repo-<repo-name>` (`ActionType 17`, storage zone `sh-ocx-ocx-sdk-<lang>`), so the Bunny plan snapshots and counts change in the same PR. `devcontainer-features` precedent (`c40b2c5`) also touched `apply.test.ts` and `header.test.ts` (a header weight budget). |
| [website#64](https://github.com/ocx-sh/website/pull/64) `fix(infra): plan edge-rule OrderIndex from 1, Bunny reads 0 as unset` | 12-16 10:44 | `infra/bunny/apply.mjs`, `apply.test.ts`, `fake-api.ts` | A bug found when the owner applied the new rule set: the plan used `OrderIndex` 0, which Bunny treats as unset, so every apply failed read-back on both zones. Not related to Rust; it was discovered by applying the claim. |
| [website#65](https://github.com/ocx-sh/website/pull/65) `chore(release): @ocx-sh/theme 0.8.0` | 12-17 00:14 | `CHANGELOG.md`, `packages/theme/package.json` (`0.7.0` to `0.8.0`) | A release commit. The deploy action reads `nav.json` from its own checkout, so the pin must be a tagged commit that holds the claim. conventions#43 pins `e5c0f5f98a3155e0efad5d95a8d9e95bcc07757e # v0.8.0`, which is this commit. Body: "gives the deploy action a tagged commit that holds the `/integrations/rust/` claim, which `ocx-sh/conventions` needs to pin". |

Then [conventions#43](https://github.com/ocx-sh/conventions/pull/43) (12-17 13:01): `src/.github/workflows/deploy-site.yml.jinja:47`, the generated `template/.github/workflows/{% if ... %}deploy-site.yml{% endif %}.jinja`, and `tests/test_contract.py` C-014 (asserts the exact pin and names the claim in its message at line 488). Then tag `v0.3.8` on that commit, then [ocx-sdk-rust#4](https://github.com/ocx-sh/ocx-sdk-rust/pull/4) (v0.3.7 to v0.3.8, restores the pin). Before that, [ocx-sdk-rust#2](https://github.com/ocx-sh/ocx-sdk-rust/pull/2) hand-pinned the action to a website `main` SHA because the `v0.7.0` action had no Rust claim and the first deploy run failed; that hand edit of a template-owned file kept `baseline:check` red until #4 (archaeology `.agents/research/archaeology_rust_sdk_bootstrap.md:84-88`). The website claim PR may land together with its snapshot and test updates in one PR; #64 is not a required companion.

### 5.3 Deploy action, versions, what the SDK repository references

- Action: `ocx-sh/website/.github/actions/deploy` (`action.yml`, `using: node24`, `index.mjs`). Inputs: `dist` (required), `storage-key` (required), `path` (default: the repository's shortest claim), `storage-host`, `dry-run`, `preview`, `force-prune`, `force-upload`. Outputs `url`, `uploaded`, `deleted`. It resolves the zone `sh-ocx-<name>` from `GITHUB_REPOSITORY` and refuses a `path` the repository does not own, reading `packages/theme/src/nav.json` **from the same checkout as the action**, so the SHA fixes the action, the claim registry and the site checker (`README.md` "Use it"; `index.mjs:53`).
- Tags: `v0.7.0` (`37ada9d8...`, no Rust claim), `v0.8.0` (`e5c0f5f98a31...`, has the Rust claim), no `v0.9.0`. `origin/main` is at `e5c0f5f` (the v0.8.0 release commit). The Java claim needs a **new** version tag; `v0.8.0` cannot hold it.
- The rendered `deploy-site.yml` pins `ocx-sh/website/.github/actions/deploy@<sha> # vX.Y.Z` inside the conventions template (`deploy-site.yml.jinja:47`); the consuming repository references nothing else of the website; it must not hand-edit the pin. The SDK repository's Astro site additionally depends on npm `@ocx-sh/theme` (`site/package.json`), whose `nav.json` export (`package.json:44`) carries the same claim registry.
- Release procedure (`../website/RELEASING.md`): merge a PR that sets `packages/theme/package.json` `version` (squash), run `LH_NO_CACHE=1 ocx exec -- task lighthouse` on the squash commit, create a **signed tag** `vX.Y.Z` on `main` and push it. `release.yml` (tag trigger `v[0-9]+.[0-9]+.[0-9]+`) verifies tag = `package.json` version and on `main`, runs `task check` and `task pack`, then publishes npm (trusted publishing, no token), the grim skills in `publish.toml` to `ghcr.io/ocx-sh/lore`, and a GitHub release. Pre-release tags do not trigger it. #65's body notes two known issues at that time: flaky `deploy.test.ts` "keeps the phase order when some files are skipped" (rerun the failed job) and a red nightly `verify-deep` (home page DOM budget 929 vs 925) not run by the release workflow.

### 5.4 Bunny prerequisites (owner acts, `../website/infra/bunny/README.md`)

- Storage zone and secret: `task bunny:onboard -- ocx-sh/ocx-sdk-java` (needs `BUNNY_API_KEY` in the owner's gitignored `.env`; "CI never gets" it): creates or adopts storage zone `sh-ocx-ocx-sdk-java`, sets its 404 page, and writes `BUNNY_STORAGE_KEY` into the SDK repository's `ocx.sh` GitHub environment, which must exist with a `main`-only deployment branch policy first (README lines 11-12, 24-33).
- Edge rules: `task bunny:apply -- --zone dev --dry-run`, then `--zone dev`, then prod (README "Apply edge rules"). The plan gains an `ocx:repo-ocx-sdk-java` rule per zone; prod rule count 21 to 22, ceiling 40 (`rules.mjs` `PLAN_CEILING`), live limit 50. Origin rules are ordered by claim path length, longest first, with `legacy.json` order breaking ties; `/integrations/java/` is 19 characters, as is `/integrations/rust/`, so the tie position is decided by the order test in `infra/bunny/rules.test.ts` (read it by running the test; not predicted here).
- Merging the claim does not apply the edge rules; the apply is a separate owner command. Until applied, `ocx.sh/integrations/java/` is not routed to the SDK's zone.

### 5.5 CI on a website pull request, and what merging triggers

- Ruleset `main` (id 24262880): `deletion`, `non_fast_forward`, `required_linear_history`, `required_signatures`, `pull_request` with 0 required approvals and `allowed_merge_methods: ["rebase"]`, `required_status_checks` = `basic-gate` (strict, up to date). `require_code_owner_review: false`. `.github/CODEOWNERS` names the owner for `packages/theme/src/nav.json`, `infra/bunny/legacy.json`, `/.github/`, `/infra/bunny/` and says "the owner reviews" claims, but the ruleset does not enforce it.
- `verify-basic` jobs: `lint`, `test`, `docs`, `basic-gate` (#63 ran lint, test, docs, basic-gate, PR review; all green). Local equivalents: the website's `ci:test` and `ci:docs` tasks (`taskfile.yml:198-227`); Bunny tests are under `infra/bunny/`, snapshots use `toMatchFileSnapshot`.
- **Merging triggers a root-site deploy:** `site.yml` runs on push to `main` with paths `site/**`, `packages/theme/**`, `infra/bunny/legacy.json`, `pnpm-lock.yaml`; its `deploy` job runs when `vars.BUNNY_DEPLOY == 'true'` (it is `true`, set 2026-10-05) and the ref is main, using the `ocx.sh` environment. A nav-only change therefore redeploys the website root, including `/integrations/` where the Java card would turn from "planned" into a link while `/integrations/java/` is still unrouted. `nav.json` allows a claim without flipping the entry, so the two can be split; whether to split is a design choice, not forced.
- Not triggered by the merge: a website release (needs the tag), an npm publish, a conventions change, an edge-rule apply.

## 6. `ocx-sh/grimoire-lore`: the `ocx-sdk-essentials` bundle and the Java section

- **Layout** ([#45](https://github.com/ocx-sh/grimoire-lore/pull/45), commit `552a30a`, merged 12-17 21:12, one commit, 11 files): rule `rules/ocx-sdk.md` (81 lines, no `paths:`; front matter `metadata: grim.requires.skills.ocx-sdk-reference: "./ocx-sdk-reference:0"`), skill `skills/ocx-sdk-reference/{SKILL.md,contract.md,gates.md,languages.md}` (`SKILL.md` is `claude.user-invocable: "false"`), bundle `bundles/ocx-sdk-essentials.toml` (`[rules] ocx-sdk = "./ocx-sdk"`; the skill rides in through the rule's `requires`; "Do not pass --pin when releasing this bundle"), READMEs `docs/ocx-sdk.md`, `docs/ocx-sdk-reference.md`, `docs/ocx-sdk-essentials.md`, `publish.toml:858-873` (all three at `0.1.0`), and one `taskfile.yml` line (`artifacts` task: `check-artifacts.py rules/ocx-sdk.md`, no root because the rule has no glob; `taskfile.yml:390`). #45 added the whole set for the Rust SDK repository's `lore/` copy ("moved from `ocx-sdk-rust`"); it contains Rust content and "not built" text for Python and Java. It changed nothing Java-specific.
- **Installed copy in this repository:** `.claude/rules/ocx-sdk.md` is byte-identical to the lore rule; `.claude/skills/ocx-sdk-reference/` matches except `SKILL.md` (grim re-renders the front matter).
- **Where `languages.md` lives:** `../grimoire-lore/skills/ocx-sdk-reference/languages.md` (48 lines). Sections: `## Rust` (line 7, a three-column table `Clause | Mechanism in the crate | Runnable check` of all eleven clauses plus a "Rust surface" bullet list, lines 9-32), `## Python` (line 34, a bullet list of what is missing), `## Java` (line 46, one paragraph). The Java paragraph says: no clause has a command; every clause is "unverified: reading heuristic until the repository exists"; "The first Java step picks its build tool, corpus runner, dependency gate and API-diff tool. It then replaces this section with a table like the Rust one." The intro (line 3) and the SKILL table row (`SKILL.md:18`) also say Java is not gated.
- **Other places that say Java is not built** (all must change together or contradict the new table): `skills/ocx-sdk-reference/gates.md:5,49-51` (`## Java` "Not yet built. No Java command is named here."; Rust has a copy-ready fenced block of commands plus a "Reading the output" list, lines 9-43), `skills/ocx-sdk-reference/contract.md:45` (SDK-VER-01 verification: "Java is not built") and `:93` (SDK-API-01: "Python and Java: unverified: reading heuristic until a tool is chosen"), `rules/ocx-sdk.md:13` ("the Java SDK that follows") and the row 11 check column (`rules/ocx-sdk.md:43`, "unverified: reading heuristic where no tool is chosen yet (Python, Java)"), `SKILL.md:18`. The rule file is capped at 200 body lines and `SKILL` at 500 by `check-artifacts.py` (`RULE_BODY_MAX`, `SKILL_BODY_MAX`).
- **What the Java table must contain, per the contract:** one row per clause SDK-WRAP-01, GEN-01, DEC-01, SPAWN-01, VER-01, SURF-01, PROV-01, ERR-01, RETRY-01, IDIOM-01, API-01 with the repository's mechanism and a command that exists in the Java repository (the Rust table's columns: clause, mechanism, runnable check). The rule states the standard for a check column: it "either names a check you can run, or says `unverified: reading heuristic`" (`.claude/rules/ocx-sdk.md` intro). Contract check names to map: regenerate-and-diff (GEN), conformance tests over the shared corpus (DEC, SPAWN, ERR), integration run against every pinned binary and refusal of an older one (VER), dependency gate (IDIOM) and API-diff gate (API) (`gates` list in the rule). `unverified: reading heuristic` rows never block. The discussion names the intended tools but `languages.md` must name the tasks that exist when the PR lands: japicmp (API, JAVA-API-02), the dependency gate (zero runtime dependency, `JAVA-API-15`), corpus runner via `SDKGEN_CORPUS`. The discussion also routes the exit-enum fix here: "JAVA-API-14 names a 16-member exit enum, the contract ADR a 13-member taxonomy ... the lore fix rides in the `grimoire-lore` pull request" (`.agents/discussions/java-sdk-bootstrap.md:240-242`). The 16 is in `skills/java-quality-reference/api-and-evolution.md:187` and `rules/java-quality.md:130`, not in the SDK set.
- **Validation:** `task ci` = `lint`, `format:check`, `test`, `selftest`, `artifacts` (`taskfile.yml:460-467`); `task verify` adds `build` = `grim publish --dry-run` (needs `grim`). The `.github/workflows/python.yml` job `python` runs `task ci` only on pull requests and pushes whose changed paths match its filter. **The filter has no entry for `skills/ocx-sdk-reference/**`, `rules/ocx-sdk.md` or `docs/ocx-sdk*.md`**, so a PR that touches only those files triggers no workflow. `validate.yml` is `pull_request_target` on `index/**` and `index-policy.json` only. `check-artifacts.py` (`.claude/skills/research-lang/scripts/check-artifacts.py`) validates the artifact set: description max 1024, skill body max 500 lines, rule body max 200, table of contents, links, **backtick spans in table rows are treated as runnable commands and checked** (`check_runnable_spans`, line 333; `rg` operands and ERE greps get path checks), rule tables (line 464). Run locally: `ocx exec task -- task artifacts` (or `python3 .claude/skills/research-lang/scripts/check-artifacts.py rules/ocx-sdk.md`; the validator walks the rule and its sibling `-reference` skill).
- **Publishing:** `.github/workflows/publish.yml` runs on **every push to `main`** and on dispatch; step `grim publish --announce`, "Skip-existing is the default, so a re-run over unchanged versions is a no-op and only a bumped version pushes". It pushes the packages of `publish.toml` to `ghcr.io/ocx-sh/lore/<name>` and opens an `announce: N packages` pull request against the repository's own index (examples: #44, #46); that PR is not gated (opened with the built-in token, no workflow runs on it) and needs merging by hand. So landing a `languages.md` edit needs a `version` bump of `[skills.ocx-sdk-reference]` (`publish.toml:867-869`, currently `0.1.0`); the rule requires the skill by the rolling major `:0`, so a `0.x` bump reaches installers; the bundle names members without a tag, "so a fix to one member does not re-release the bundle" (`docs/ocx-sdk-essentials.md`). The consumer then needs `grim update` or re-lock and a commit of the refreshed `.claude/skills/ocx-sdk-reference/`. Bump precedent: `7961434 chore(release): bump the thirteen artifacts` (minor and patch bumps in `publish.toml`). Merging needs no approval: the `main` ruleset has only `deletion` and `non_fast_forward`.

## 7. `ocx-sh/ocx`: the website docs page for an SDK

- **The Rust page:** `website/src/content/docs/integration/rust.mdx` (50 lines, commit `d30cdb03a`, later `51f6812ea`, `f2214552f`). Front matter: `title: "Use OCX with Rust"`, `description: "Drive OCX from Rust code with the ocx-sdk crate: typed commands and reports, retry, and an optional download of the OCX binary."`. Then two MDX comments on lines 5-6: `{/* doc_type: how-to */}` and `{/* doc_tier: integration */}` (the docs-quality declaration inside the first 12 lines, MDX form); `import ShellSession from '@ocx-sh/theme/components/ShellSession.astro';`. Body: a one-sentence goal before the first `##`, one `## Drive OCX from Rust \{#rust-sdk\}` section (note the escaped braces for the explicit anchor), an install command in a `ShellSession`, a two-step usage paragraph, the optional bootstrap feature, a bullet list of five links to the SDK's own guides under `/integrations/rust/guide/...`, a closing paragraph linking `unattended-ci.mdx` and `scripts-and-json.mdx`, and reference-style link blocks tagged `{/* external */}` and `{/* pages */}`. The sibling pattern is `integration/python.mdx` (same front matter shape).
- **Entries a new page needs:**
  1. `website/astro.config.mjs` sidebar: `page('Use OCX with Rust', '/integration/rust/'),` inserted after the Python line (`astro.config.mjs:150`). The sidebar is explicit (`agentic/rules/subsystem-website.md:80`).
  2. `website/src/content/docs/integration/index.md`: one bullet in the list ("Use OCX with Rust ... drives OCX from Rust through typed commands and reports", line 25), the "Other integrations" sentence (line ~34, add `[ocx-sdk (Rust)][p-integrations-rust]`), and two link definitions `[p-rust]: ./rust.mdx` and `[p-integrations-rust]: /integrations/rust/` (lines 46, 51).
  3. `.claude/artifacts/docs_ia.md` **in two places**: an inventory row `| — | integration/rust.mdx | how-to | integration | integration | integrations |` (section 5, next to the `python.mdx` row) and the cluster list line "**Integrations** (`integrations`): ... `integration/python.mdx`, `integration/rust.mdx`, `integration/publisher-ci.mdx`" (commit `51f6812ea`, +2 -1). `website/tests/cluster-set.test.mjs` (`task website:check`, `WEBSITE_REQUIRE_DIST=1`) fails on a built page without an inventory row; the Rust page landed without the row in `d30cdb03a` and the row came one commit later in the same PR.
  4. Optional: Lighthouse audited-page list `taskfiles/ci.taskfile.yml:162-168` (`--page /integration/python/` present, Rust absent; the PR body says Lighthouse was not run).
- **Checks the page passes** (`agentic/rules/subsystem-website.md:46-53, 84-90, 117`): `task website:build` then `task website:lint:links` (lychee offline over `dist`; excludes `dist/(apps|catalog|install|integrations|learn|team)`, so links to `/integrations/java/guide/...` pass before the SDK site exists, `website/taskfile.yml:41-45`) and `task website:check` (links plus built-site tests in `website/tests/*.test.mjs`), `task website:test`; DOM budget 900 elements per page (`subsystem-website.md:84`); `test/lint/test_docs_real_packages.py` checks that any `ocx.sh/<ns>/<pkg>:<tag>` named in docs exists in `test/src/real_packages.py` (`adoptium/temurin` line 163 and `amazon/corretto` line 146 are present). Docs rules: the `docs-quality` declaration comment, one `##` section pattern, no sentence over 25 words (DOC-PLAIN-02). CI on the PR (#857): `lint`, `test`, `docs`, `build`, `basic-gate`, `Dependency Licenses`, `SPDX Headers`, acceptance (Linux, Windows, macOS), `SDK floor (Rust 1.88)`, Conventional Commits, PR review: all green before the merge.
- **Content a Java page needs, by the Rust model:** one page `integration/java.mdx` titled `Use OCX with Java` (the sidebar and index naming follow "Use OCX with <Lang>"), the Maven coordinates `sh.ocx:ocx-sdk`, the JDK floor 17 and the `ocx` floor (0.7.0), the zero-dependency statement, the Gradle plugin id `sh.ocx` (the SDK serves Java, Groovy, Kotlin and Gradle builds above all, discussion lines 11-14), and links to the guide pages at `https://ocx.sh/integrations/java/...`. Install text: the Rust page began with a git install because the crate was unpublished (`d30cdb03a` body) and switched to `cargo add` in `f2214552f` once `ocx-sdk` 0.1.0 was on crates.io. The first Maven Central publish is explicitly outside the run (discussion lines 21-22), so the install line of a Java page cannot claim a resolvable coordinate when it merges; the Rust precedent is a first page with the unpublished-state wording and a follow-up commit.
- **What merging triggers** (the ocx repository): a push to `main` runs `verify-basic`; `canary.yml` (`workflow_run` on a green push run of `verify-basic`) then dispatches `release.yml` in `dev` mode and publishes a canary build (the recon file records that `post-sdkgen` then publishes an sdkgen canary, `.agents/research/discover_java_sdk_recon.md:58`), and `deploy-docs.yml` (push to `main`) rebuilds and uploads `/docs/` and `/schemas/` to Bunny. A docs-only PR to `ocx` therefore ships a new `ocx.sh/ocx/cli` canary tag and an sdkgen canary, which also moves the canary tags the SDK pins (`ocx.toml`, `Cargo.toml`-equivalent record).
- **Merge preconditions:** ruleset `main`: `deletion`, `non_fast_forward`, `pull_request` (**1 approving review**, rebase merge only, `require_extra_approval_for_unattributed_changes: true`), `required_signatures`; merge commits and squash are disabled (`gh api` read). #857 merged 18 minutes and #858 31 minutes after they were opened (createdAt to mergedAt).

## 8. The four follow-ups: files, gates, preconditions, triggers, ordering

Ordering facts first:
- The generator (`ocx`, discussion line 140) is not one of the four but shares the ocx merge rule above.
- `website` claim, then `website` release tag, then `conventions` pin PR, then `conventions` tag, then the Java repository's render at that tag. Without the website release the Java site build fails (finding 2) and the deploy action refuses the path (section 5.3).
- The lore PR, the ocx page PR and the `fleet.toml` entry are independent of each other and of that chain. The ocx page needs only that `/integrations/java/` links stay under the lychee exclude. The lore PR needs the Java repository's task names to exist when it merges (the table must name commands that run), so it follows the Java gate, not the render. The `fleet.toml` entry has no technical prerequisite; Renovate and drift start tracking it when `adopted = true`.

| # | Follow-up | Files to change | Gates to pass | Merge preconditions | What merging triggers |
|---|---|---|---|---|---|
| 1 | `ocx-sh/website`: `/integrations/java/` claim, then release | `packages/theme/src/nav.json` (claim after line 63; flip entry `java` at line 143: remove `planned`, add `href`), `packages/theme/test/registry.test.ts` (the two expected claim lists, one entry each, like `+Rust`), `infra/bunny/__snapshots__/{match-golden.txt,plan-dev.json,plan-prod.json}`, `infra/bunny/{rules.test.ts,s114.test.ts}` (rule counts 21/20 to 22/21; origin-rule order list; one more `onboardMain` and one more `0` in the expected exit codes), `infra/bunny/README.md` (counts), possibly `apply.test.ts`/`header.test.ts` (devcontainer precedent). Release: `packages/theme/package.json` version and `CHANGELOG.md`. | website `verify-basic` (`lint`, `test`, `docs`, `basic-gate`); locally the website's `ci:test` and `ci:docs`; for the release, `LH_NO_CACHE=1 task lighthouse` on the squash commit, then the release workflow's `task check` and `task pack`. | Ruleset: 0 approvals, rebase only, signed commits, linear history, `basic-gate` required and up to date. Release: owner tags (signed). Edge: owner runs `bunny:onboard` and `bunny:apply`. | Claim merge: `site.yml` redeploys the root site. Tag push: `release.yml` publishes `@ocx-sh/theme` to npm, grim skills to `ghcr.io/ocx-sh/lore`, a GitHub release. Neither applies edge rules. |
| 2 | `ocx-sh/conventions`: re-pin the deploy action (not in the discussion's list of four, but the Rust chain needed it) | `src/.github/workflows/deploy-site.yml.jinja:47`, generated `template/.github/workflows/{% if profile == 'full' and site and site.deploy %}deploy-site.yml{% endif %}.jinja` (`task template:build`; `template:check` fails when stale), `tests/test_contract.py` C-014 assertion and message (line ~487). Renovate groups the website deploy action with `@ocx-sh/theme` (`docs/contract.md` Renovate section), so a pin-bump PR may arrive without a human; not verified. | conventions `verify-basic` (`lint`, `test`, `basic-gate`); locally `template:check`, `ci:lint`, `workflows:lint`, `ci:test` (#43 body). | No branch ruleset. Tag is owner-only: `publish.yml` (tag `v*`) pushes the baseline rule and skill to `ghcr.io/ocx-sh/conventions`. | PR merge: nothing deployed. Tag `v0.3.9`: grim publish; Renovate then offers adopters the bump. |
| 3 | `ocx-sh/conventions`: `fleet.toml` entry for `ocx-sdk-java` | `fleet.toml` only (section 4) | conventions `verify-basic`; `tests/test_contract.py` C-023 and drift tests | as above | Nothing deploys; status page and Renovate runner read it on their schedules once `adopted = true`. |
| 4 | `ocx-sh/grimoire-lore`: Java section of `ocx-sdk-reference` | `skills/ocx-sdk-reference/languages.md` (replace lines 46-48 with a table; update line 3 and the `## Python` sentence if needed), `skills/ocx-sdk-reference/gates.md` (`## Java`), `skills/ocx-sdk-reference/contract.md:45,93`, `rules/ocx-sdk.md:13,43`, `skills/ocx-sdk-reference/SKILL.md:18`, `publish.toml:867-869` (version bump), `docs/ocx-sdk-reference.md` if its text names languages; optionally the 16-versus-13 exit-enum text in `skills/java-quality-reference/api-and-evolution.md:187` and `rules/java-quality.md:130` (their `publish.toml` versions then need a bump as well). | `task ci` (`artifacts` runs `check-artifacts.py rules/ocx-sdk.md`) and `task verify` (`grim publish --dry-run`); the `python` workflow does **not** run for these paths. | No required check, no approval. Java repository task names that the table cites must exist. | Push to `main` runs `publish.yml`: pushes the bumped skill to `ghcr.io/ocx-sh/lore` and opens an ungated `announce:` PR to merge by hand. The Java repository then refreshes its installed copy (`grim update`, commit). |
| 5 | `ocx-sh/ocx`: `integration/java.mdx` page | `website/src/content/docs/integration/java.mdx`, `website/astro.config.mjs` (after line 150), `website/src/content/docs/integration/index.md`, `.claude/artifacts/docs_ia.md` (two places), optionally `taskfiles/ci.taskfile.yml:162-168` | `task website:build`, `website:lint:links`, `website:check`, `website:test`; CI jobs listed in section 7 | 1 approving review, rebase only, signed commits | Canary release run of `ocx` and a docs deploy to Bunny |

The discussion counts four follow-ups (website claim, ocx page, lore `languages.md`, conventions `fleet.toml`; `.agents/discussions/java-sdk-bootstrap.md:55-57`). The Rust run's hidden fifth (row 2, the conventions pin) and the website release are the pieces that can block the Java site.

Hand-edit guard: the discussion line 143-144 forbids hand-editing template-owned files and settles "the website claim merges before the site deploy is wired". The Rust run broke the first half under pressure (#2 hand-pin) because the claim existed only after the repository deployed once. A Java repository rendered at `v0.3.8` (the latest tag today) pins website `v0.8.0`, which has no Java claim; its `deploy-site.yml` will run red on a push to `main` that touches the `paths` until the pin catches up. `baseline:check` stays green in that state as long as nobody edits the file.

## 9. Is any of it done for Java? No.

Searched `ocx-sh/conventions`, `website`, `grimoire-lore`, `ocx`, `ocx-sdk-rust`, `ocx-sdk-python`, `index` (local working trees, excluding `node_modules`, `.git`, `target`, `dist`) for `ocx-sdk-java`, `integrations/java`, `integration/java`: no hit. `gh pr list --search java` in `ocx-sh/conventions` and `ocx-sh/website` returns nothing Java-related (conventions: #42, #43, #1 on search "sdk"; website: #1 only). The only prior artefacts are:
- `../website` `nav.json:143-150` (origin/main): the planned hub entry for Java (no claim, no href).
- `../conventions` `copier.yml:57-79` and `docs/contract.md:15,72-73`: `jvm` is an allowed language and yields a `jvm-essentials` bundle line.
- `../grimoire-lore`: the `## Java` placeholder in `languages.md:46`, `gates.md:49`, and the "Java is not built" sentences in `contract.md`; the `jvm-essentials` bundle (`bundles/jvm-essentials.toml`) with `java-quality`, `kotlin-quality`, `gradle-build`, `maven-build`, `code-docs`, `jvm-release`, `jvm-dependency-triage`, `code-docs-cleanup`.
- `ocx-sdk-java` itself: `grimoire.toml`/`ocx.toml` as in section 3, remote `origin` is already `git@github.com:ocx-sh/ocx-sdk-java.git`, no `.copier-answers.yml`, no `.github/`, no environments, no ruleset.

## 10. Open questions the files do not answer

- Java `site.paths` (deploy trigger globs): depends on the source layout (library module, plugin module, docs), which the architect fixes. Rust and Python use `docs/**`, `src/**`, `CHANGELOG.md`.
- Whether a JDK x Gradle matrix, a Gradle home cache, or a JDK setup step belongs in `repo_workflows` (repo-owned `basic-repo.yml`, `deep-repo.yml`), inside `ci:*` tasks, or in a new conventions change.
- Whether the Java repository takes `v0.3.8` with a red `deploy-site` until the pin catches up, waits for a conventions release with the new website pin, or bridges the claim with a `pnpm patch` of the theme the way Rust did (`../ocx-sdk-rust/site/patches/@ocx-sh__theme.patch`).
- Which identity merges to the ocx repository (1 approving review) in an unattended run; the discussion grants the merge, the ruleset requires an approval by a second identity or an admin bypass (`.agents/discussions/java-sdk-bootstrap.md:75-76` vs the ruleset).
- Whether the conventions and website tag acts count as covered by "the run merges each follow-up pull request" (discussion lines 77-78); the owner's global rule keeps tag and release workflows with the owner.
- Whether a lore PR bumps the `java-quality-reference` and `java-quality` versions for the 16-versus-13 fix in the same PR (changes the `jvm-essentials` members, not the SDK set).
