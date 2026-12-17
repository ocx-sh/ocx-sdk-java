# Research: Gradle precedent and ocx CLI behaviours a plugin can delegate

## Metadata

- Date: 2026-12-18
- Kind: discover
- Domain: ocx CLI contract, rules_ocx (Bazel precedent), installer and CI provisioning, Gradle plugin delegation points
- Triggered by: JVM SDK bootstrap (`.agents/discussions/java-sdk-bootstrap.md`), Gradle plugin `sh.ocx`
- Expires: when ocx 0.7.0 final ships or `ocx vendor` leaves experimental
- Sources (all read, none written):
  - Java repo: `.agents/discussions/java-sdk-bootstrap.md`, `.agents/research/discover_java_sdk_recon.md`, `.agents/research/research_gradle_tool_provisioning_prior_art.md`, `.agents/research/research_gradle_plugin_community_reports.md`, `.claude/rules/ocx-sdk.md`
  - `../rules_ocx` (README.md, MODULE.bazel, AGENTS.md, CHANGELOG.md, `ocx/extensions.bzl`, `ocx/private/*.bzl`, `dist/dist.json`, `agent-config/dist-snapshot.md`, `docs/concepts/*`, `docs/guides/*`, `docs/reference/environment.md`, `ocx/tests/**`, `examples/**`, `scripts/**`)
  - `../ocx/website/src/content/docs` (reference/machine-interface.md, vendor-manifest.md, environment.md, project-file.md, exit-codes.md, command-line/{index,commands,package-consuming}.md; explanation/{project-toolchain.md,storage.mdx}; guides/{run-project-tools,work-offline,vendor}.*; stability.md)
  - `../ocx/crates/ocx_schema/tests/golden/{cli.json,reports.json,project-lock.json}` and `../ocx/crates/ocx_schema/contract/conformance/README.md`
  - `../www-setup` (README.md, `scripts/gen-dist.sh`, `src/install.sh`, `site/src/content/docs/{configuration,reference,versions,mirrors}.mdx`)
  - `../setup-ocx` (action.yml, README.md, `src/{download,project,constants,cache,version}.ts`)
  - `../ocx-dist` (README.md, AGENTS.md)
  - Canary help, read-only: `ocx package exec ocx.sh/ocx/cli:0.7.0-canary_20261217191837 -- ocx {exec,env,status} --help`. The canary reports its version as `0.7.0-canary+20261217191837`.

## Direct Answer

1. rules_ocx never parses ocx state beyond one document. It runs `ocx --format json vendor` and reads only `manifest.json` (schema_version 1). It treats that file as untrusted input and validates every path. Everything else (OCI, auth, index, layout, lock parsing) goes through the binary. The Gradle plugin faces the same line.
2. The command that gives "path plus environment for tool X at the locked digest" without parsing ocx state is, in project mode, `ocx --format json env` (EnvVars report: ordered key/value rows plus `binaries` and `entrypoints` names). In ad-hoc mode it is `ocx --format json package env <id@sha256:...>`. For a relocatable directory with launchers there is `ocx vendor` / `ocx package vendor`, which is experimental. There is no command that prints one absolute executable path for a name (gap G1 below).
3. The binary is provisioned by reading `dist.json` (schema 1, flat rows with inline sha256) from `https://setup.ocx.sh/dist.json`, or by an adopted local binary. An SDK `provision` API mirrors the `OCX_INSTALL_*` grammar. It must not run `ocx self setup`.
4. The 0.7.0 line freezes the JSON contract and the exit codes. A 0.6.8 binary has no `contract` object and must be refused before spawn.

## 1. rules_ocx end to end

### 1.1 Principle and the one parsed document

- Principle: "deliberately never re-implements OCX internals in Starlark. All resolution goes through the `ocx` binary. The one `ocx` document it parses is the `manifest.json` that `ocx vendor` writes. The durable contracts are the `ocx.lock` digests and the OCI manifests." (`../rules_ocx/README.md:9-12`).
- Invariants (`../rules_ocx/AGENTS.md`, Invariants 1-5): no OCI protocol, no registry auth, no index or object-store layout, no lockfile parsing; `manifest.json` is the only parsed document; `ocx.lock` text is stored in a fact and never parsed; `vendor`, `export`, `import` are experimental so the ocx pin is exact and bumped together with `dist/dist.json`; every reachable sysexit maps to an actionable failure; managed config is hint-only; the rules never run `ocx config setup/update`, `ocx self setup`, `ocx shell allow/revoke`.
- The whole ocx argv surface used (`../rules_ocx/AGENTS.md`, "ocx CLI contract"): `ocx --format json vendor ...`, `ocx --format json package vendor ...`, update forms `ocx --project <toml> update --no-pull ...` and `ocx --index <dir> index update <id>`, and `ocx version`. `scripts/check_ocx_interface.py` enforces the list.
- Where the line is drawn: the rules read a document ocx designed for consumers (`vendor-manifest`, "A consumer reads manifest.json and nothing else. The file names under l/ and p/ are not an interface." `../ocx/website/src/content/docs/reference/vendor-manifest.md`). The rules do not read `ocx.lock` or `$OCX_HOME`.

### 1.2 How rules_ocx obtains a pinned ocx

- Entry: `fetch_ocx_binary` (`../rules_ocx/ocx/private/download.bzl:70-137`).
  - Local binary first: `OCX_INSTALL_BINARY` plus `OCX_INSTALL_BINARY_SHA256`; the binary is copied with `ctx.download(... sha256=)` and checked with `ocx version` in a scratch home.
  - Otherwise: `OCX_INSTALL_DIST_URL` (sha256 enforced when the URL basename is `<64hex>.json`) or the vendored `dist/dist.json`. `select_release(manifest, version, triple)` picks the row; `artifact_url` rewrites to `<mirror>/<tag>/<filename>` when `OCX_INSTALL_MIRROR_URL` is set; `download_and_extract` verifies the row sha256; the binary is at `extracted/ocx-<target>/ocx[.exe]` or flat.
  - Never runs `ocx self setup`.
- Dist metadata schema 1: rows `{version, channel, tag, target, filename, sha256, url}` (`../rules_ocx/ocx/private/manifest.bzl:6-9`). Archive type `.zip` or `.tar.gz`. A self-verifying manifest URL is `<64hex>.json`.
- Target triples (`../rules_ocx/ocx/private/platforms.bzl`): Linux `<cpu>-unknown-linux-musl` (always musl), macOS `<cpu>-apple-darwin`, Windows `<cpu>-pc-windows-gnullvm`. OCX platform strings `linux/amd64` etc.
- Version floor: `MIN_OCX_VERSION = "0.7.0"` but `DEFAULT_OCX_VERSION = "0.6.6"` (`../rules_ocx/ocx/private/versions.bzl:17,23`). The floor ignores a pre-release suffix, so `0.7.0-pr784+2026` passes. `dist/dist.json` holds `{"schema": 1, "latest": null, "latest_next": null, "releases": []}`, so today the only way to get a binary is `OCX_INSTALL_BINARY`. See Contradictions.
- Dist snapshot policy (`../rules_ocx/agent-config/dist-snapshot.md`): snapshot of `https://setup.ocx.sh/dist.json`; additions only; per-row bar is stable channel, 64-hex sha256, URL path `/ocx-sh/ocx/releases/download/<tag>/<filename>`, mapped archive extension; at least 8 targets for the pinned version; refreshed by `task dist:update`, `scripts/bump_ocx.py`, CI `update-dist.yml`.

### 1.3 What it runs

- `vendor_args` (`../rules_ocx/ocx/private/set_repo.bzl:216-277`):
  - Project tier: `--format json [--frozen if index] [--project <toml>] [--index d] [--blob-dir d...] vendor -o <out> -p <platform> --symlink-mode skip --hardlink-mode copy [-g group...] [binding names]`.
  - Package tier: `... package vendor -o out -p platform --symlink-mode skip --hardlink-mode copy <identifier>`.
  - `--manifest-only` drops the link flags and writes only the manifest.
- Run site (`set_repo.bzl:351-449`): output into `.vendor_out`; scratch `OCX_HOME` in `.ocx_scratch_home`, deleted afterwards; requires `manifest.json`; moves entries into the repo; `cross_check` against the fact; stashes Bazel-reserved names under `_ocx_reserved/<n>`; generates a BUILD with `ocx_set` and `ocx_set_toolchain`. `repo_metadata(reproducible=True)` only for project tier or a digest-pinned package.
- `execute_ocx` (`../rules_ocx/ocx/private/repo_utils.bzl:663-700`): timeout 600 s; retries only exit 75, twice, linear 1 s then 2 s (no sleep on Windows). `SYSEXIT_HINTS` (`repo_utils.bzl:124-206`) map exits 64, 65, 69, 74, 75, 77, 78, 79, 80, 81, 82 to actionable text.
- Env handling (`repo_utils.bzl:42-80`, class table `OCX_ENV_CLASSES`): site (passed through) `OCX_MIRRORS, OCX_INSECURE_REGISTRIES, OCX_OFFLINE, OCX_FROZEN, OCX_REMOTE, OCX_JOBS, OCX_INDEX, OCX_DEFAULT_REGISTRY, OCX_MANAGED_CONFIG, OCX_EXTRA_CA_CERTS`; translucent `OCX_CONFIG, OCX_NO_CONFIG`; explicit-only (never read from ambient env) `OCX_NO_VERIFY, OCX_ALLOW_YANKED`; pinned `OCX_PROJECT=""`, `OCX_QUIET=0`, `OCX_NO_PROJECT=1`, `OCX_NO_CONFIG_REFRESH=1`. `OCX_HOME` is never forwarded: every ocx run gets a scratch home (`.ocx_home`). `OCX_CONFIG` must be absolute (`README.md:138-142`).

### 1.4 The manifest.json it parses

Parser: `../rules_ocx/ocx/private/vendor_manifest.bzl` (457 lines). Keys read:

- `schema_version` must be integer 1.
- `platform{architecture, os, variant?, os.features?}`.
- `packages[].{identifier, pinned_identifier, digest, resolution.chain[].{digest, role}, closure.surface.interface.{binaries[].name, entrypoints[].name}}`.
- `vendor.{link_modes.{symlink, hardlink}, packages[].{identifier, pinned_identifier, digest, package_dir, content_dir, entrypoints_dir?, symlinks[].{path, link_target}, hardlinks[].files}, launchers[].{name, launcher_path, record_path}}`.
- Validation: label-safe ASCII; no empty, `.` or `..` segments; Windows device names, trailing dot or space refused; links resolved lexically and through other links (at most 40 expansions); nothing escapes `content_dir`; a Windows set with symlinks fails; Bazel-reserved names refused.
- Fixtures: `../rules_ocx/ocx/tests/testdata/vendor_manifest_example.{json,bzl}` and `vendor_manifest_only_example.bzl`. A `diff_test` keeps the `.bzl` and `.json` byte-identical.
- ocx-side contract: `../ocx/website/src/content/docs/reference/vendor-manifest.md`. The manifest is the `ocx inspect` report plus `schema_version` plus a `vendor` object. After `--manifest-only` it equals `ocx --format json inspect --resolve --closure` plus `schema_version`. Project `[env]` rows appear in the top-level `env` but launchers do NOT apply them. Link modes keep/copy/skip; copy is limited (8x entries and bytes) and exits 65 `vendor_path_unrepresentable`. Output dir must be absent or empty, else exit 64 `vendor_output_not_empty`. A platform with no build exits 78 (`ocx vendor`) or 79 (`ocx package vendor`).

### 1.5 Tools, targets, toolchains, platforms

- Facts (`../rules_ocx/ocx/private/facts.bzl`, 385 lines): stored in `MODULE.bazel.lock`, key `project|<name>` or `package|<name>`, value `{v:1, schema_version:1, tools, pins (platform to bare platform-manifest digest), kind}` with kind in project, pinned, index, tag. A hit needs equal lock text, identifier, groups, bindings, platforms. `--manifest-only` runs only on a miss. `RULES_OCX_UPDATE` forces refresh. Every set repo cross-checks its manifest against the fact.
- Module extension `ocx/extensions.bzl` (535 lines): tag classes `download` (root only), `project` (name, bindings, blob_dirs, config, groups, no_config, ocx_lock, ocx_toml, platforms), `package` (adds identifier, index), `policy` (root only, at most one). Resolution runs `--manifest-only` per platform on copies of `ocx.toml` and `ocx.lock` in `facts/<name>/<slug>/`; `extension_metadata(reproducible=True, facts=...)`.
- Hub repo (`ocx/private/hub.bzl`, 160 lines): one toolchain per platform (`ocx_toolchain_<nnn>_<slug>`, musl first) and one `ocx_tool` target per tool. Reserved tool names: `toolchain_type, tool.bzl, build, build.bazel, update`, prefix `ocx_toolchain_`.
- Set repo per platform `<name>_<slug>`. `OcxSetInfo` provider carries `files`, `runfiles`, `tools{name: struct(launcher, record)}` (`ocx/private/set_rules.bzl`, 125 lines). `ocx_tool` is an executable rule that symlinks launcher plus `.launch` record.
- Platform constraints: os, arch, and feature `libc.musl` map to Bazel constraints; glibc and other features add nothing (`platforms.bzl`).

### 1.6 Launcher, hermeticity, caches

- Launcher is a native program found in the vendor output. It reads `NAME.launch` beside itself and its root via the runfiles tree then runfiles manifest; it exits 78 if neither exists (`../rules_ocx/docs/concepts/design.md`; ocx side `../ocx/website/src/content/docs/guides/vendor.mdx`). Record is JSON with `type: direct`; the launcher applies recorded env on top of the caller's env and looks the command up on the resulting PATH; exit 65 `command_not_found`. macOS arm64 needs an ad-hoc signature. Windows `.exe` launchers; `.bat`/`.cmd` through batch escaping (exit 64 for a refused argument). Depth limit 32.
- ocx runs only while Bazel fetches a repository; no action runs ocx (`design.md`). Hermeticity comes from digests, not from a sandbox (`docs/concepts/how-it-works.md`). No layer cache between fetches; `blob_dirs` lets a fetch reuse local blobs read-only.
- Cached where: Bazel repository cache plus `MODULE.bazel.lock` facts. rules_ocx caches nothing of its own under `OCX_HOME`.
- Remote execution and remote cache limits: `../rules_ocx/README.md:328-344`, `docs/guides/remote-cache.md`.

### 1.7 Windows path length

`../rules_ocx/docs/guides/windows-path-length.md` (51 lines): Windows MAX_PATH is 260. The launcher passes program paths of 260 or more characters in `\\?\` form. Nothing lifts a working directory over 260, batch files via cmd.exe, or tools that open deep files. Remedy: `startup --output_user_root=C:/b`, a short hub name, a repo near the drive root. A Gradle plugin that unpacks into a deep project build directory meets the same limit.

### 1.8 Tests (reusable patterns)

- Unit suites in `ocx/tests/BUILD.bazel`: platforms, manifest, repo_utils, policy, vendor_manifest, set_repo, facts, hub, update_repo, platforms_map, download.
- `sh_test` `ocx_tool_test` and `dev_tools_test`; examples `examples/{project,package,cross_platform}` run launchers, runfiles, ABI checks, signatures.
- CI: `verify-basic.yml`, `verify-deep.yml`, `verify-rbe.yml`, `update-dist.yml`.
- `scripts/check_ocx_interface.py` (argv allowlist), `scripts/bump_ocx.py` (+ test), `scripts/ocx_under_test.sh`.

## 2. Project toolchain semantics

### 2.1 ocx.toml

(`../ocx/website/src/content/docs/reference/project-file.md`)

- `[tools]` binding name to identifier (the default group); `[group.<name>]` holds only `tools`, `env`, `lazy-mode`; `default` and `all` are reserved; names match `^[A-Za-z0-9][A-Za-z0-9._-]*$`, at most 64 bytes. A group tool may be `{ from = "default" }`.
- `[env]` types path, constant, list, default; keys may not start `OCX_` or `__OCX_`.
- Other keys: `activate`, `pinned`, `lazy-mode`, `lazy-report`, `[package."<id>"]` (`no-patches`), `[[trust.policy]]`. An unknown key is a parse error, exit 78.
- Binding name, not identifier, is the symbol used by `ocx exec` and `ocx env`. Groups listed later win PATH lookup.

### 2.2 ocx.lock

(`../ocx/website/src/content/docs/explanation/project-toolchain.md`, golden `project-lock.json`)

- `lock_version` 4 (0.7.0) adds a per-entry `declared`; 3 is still read; 1 and 2 are rejected with exit 78. Accepted set in the golden: 3 and 4.
- Metadata: `lock_version, declaration_hash_version, declaration_hash, generated_by, generated_at`. `declaration_hash` is a JCS (RFC 8785) sha256 over the `ocx.toml` declaration.
- `LockedTool{name, group, repository (bare registry/repo), declared (v4), platforms{canonical platform string: digest}}`. Digests are platform-manifest (leaf) digests.
- Concurrency: writes serialise through `$OCX_HOME/locks`, scope `project-mutate`; the second writer gets `project_locked`, exit 75. `ocx.lock` is `merge=union` in git.
- The lock records every platform, so one lock serves all hosts.

### 2.3 Command-by-command: what resolves and what prints

Versions and output types from `cli.json` (`root.commands[]`: `path`, `version`, `stability`, `output[]`), report schemas from `reports.json`.

| Command | Stability | JSON report | What a plugin gets |
|---|---|---|---|
| `ocx env` (v2) | stable | `EnvVarsRoot` schema_version 2: `items[{key, value, kind(path/constant/list/default, open), separator?, package?, source?}]`, `binaries[{name, package?}]`, `entrypoints[{name, package?}]`, `integrations`, `advisories` | Composed environment for the selected groups at the locked digests. Installs missing packages unless `--no-pull`. Flags `-g`, `--pinned/--no-pinned`, `--platform`, `--with`, `--env`, `--shell`, `--ci`. |
| `ocx exec` (v2) | stable | passthrough, no report | Runs a command in the composed env. Names are binding names. `--` mandatory. Lookup only in the composed PATH. Child exit code forwarded. |
| `ocx package env` (v2) | stable | `EnvVarsRoot` | Same for one OCI identifier. Auto-installs. `--candidate/--current/--link`, `--self`. |
| `ocx package exec` (v2) | stable | passthrough | Run one identifier. Replaces itself on Unix, spawns and forwards the exit on Windows. |
| `ocx package pull` (v2) | stable | `Paths`: `items[{identifier, pinned_identifier, digest, path}]` | Fills the object store, no symlinks; "Concurrent pulls of one digest are safe". `path` is the package root. |
| `ocx package install` (v2) | stable | `InstallsRoot` `items[{identifier, pinned_identifier, digest, metadata, path?}]` | Candidate symlink; `path` is the symlink, absent for foreign-platform installs. There is no top-level `ocx install`. |
| `ocx package which` (v1) | stable | `LocatedPaths` with `kind` package or shim | Where a package or shim lives. |
| `ocx package inspect` / `ocx inspect` (v1) | stable | `InspectReport` | Offline projection of what resolves: `packages[]{name, resolution{pinned_identifier, chain[]}, closure{deps, surface{interface, private{binaries, entrypoints, env, integrations, binaries_complete}}, conflicts}}`, `env[]`. Flags `--resolve`, `--closure`. |
| `ocx pull` (v2) | stable | `WarmedPaths` or `PullDryRun` | Warms the store for the project lock. Digest-pinned; renders the toolchain into `<project>/.ocx/toolchain/`. |
| `ocx lock` (v2) | stable | `LockReport` `items[{name, group, digest?, platform_digests{platform: digest}}]` or empty | Writes the lock; `--check`. Transactional. Re-renders the toolchain. |
| `ocx status` (v1) | stable | `StatusReport {project, lock{present, current (current/stale/no_lock), lock_version?, declaration_hash?, declaration_hash_expected, generated_by?, generated_at?}, groups{name:{tools, env}}, package_settings}` | Offline, read-only, selects no platform. Cheap currency check. |
| `ocx add`, `remove`, `update`, `upgrade` | stable | `LockReport` family | Mutate `ocx.toml` and `ocx.lock`. A build plugin should not call them. |
| `ocx vendor` (v1) | experimental | `VendorReportRoot {schema_version, ocx_version, output_path, manifest_path, content(present/absent), platform, packages[{identifier, pinned_identifier, digest}], launcher_count, written_bytes}` | Relocatable directory with launchers plus `manifest.json`. May change in any 0.7.x. |
| `ocx package vendor` (v1) | experimental | `VendorReportRoot` | Same for one identifier, no project. |
| `ocx version` (v1) | stable | `VersionData {version, cargo_pkg_version?, channel?, commit?, build?, ci?, contract{errors, commands{}, reports{}}}` | Version plus the contract table the SDK checks before it trusts anything else. |

Source: `cli.json`, `reports.json`, `../ocx/website/src/content/docs/reference/command-line/{commands,package-consuming}.md`. `export`, `import` are experimental; `launcher exec`, `launcher shim`, `shell state` are internal.

### 2.4 Which command answers "path plus env for tool X at the locked digest"

- Project mode, env: `ocx --format json [--project <toml>] env [-g <groups>] [--pinned] [--no-pull]`. Run with `--pinned` for digest-root paths, which a later `ocx update` cannot move. Without `--pinned`, composed paths go through rendered `links/<group>/<entry>` links that follow `ocx update` (`guides/run-project-tools.mdx`, "Pin a build that must not move"). Resolution is via `ocx.lock`; `ocx exec`/`env` exit 78 for a missing lock and 65 `lock_stale` for a stale one. The report gives `binaries` names with package attribution and the composed `PATH` rows, but not an absolute path to the binary.
- Project mode, run: `ocx exec [names] -- cmd`. Command is looked up only in the composed PATH, never ambient PATH, and a launcher match is refused. Child exit code is forwarded; ocx adds only 1 (spawn failed), 64, 65, 69, 78, 79, 80.
- Ad-hoc mode: `ocx --format json package env <id@sha256:...>` or `ocx package exec <id@sha256:...> -- cmd`. Never reads `ocx.toml` or `ocx.lock`; same result in every directory.
- Resolved digest without installing: `ocx --format json inspect --resolve` (project) or `package inspect --resolve` (identifier). Locked digests per platform: `ocx --format json lock` report or `status`. Only the host-platform leaf digest is `LockEntry.digest`.
- Relocatable form: `ocx vendor` (the rules_ocx route). Experimental, returns launchers whose behaviour is documented, not an environment document.

## 3. The store

(`../ocx/website/src/content/docs/explanation/storage.mdx`, `guides/work-offline.mdx`, `reference/environment.md`, `reference/exit-codes.md`)

- `$OCX_HOME` (default `~/.ocx`) holds `packages/` (immutable, content-addressed `sha256/{2hex}/{30hex}`, each with `content/`, `launchers/<generation>/`, `metadata.json`, `refs/`), `layers/`, `blobs/`, `index/`, `toolchain/`, `projects/` (GC ledger), `state/`, `symlinks/`, `temp/`, `deferred/`, `.bin/`, `locks/`. Environment doc for `OCX_HOME`: forwarded set-always as the resolved root so a `--clean` child resolves the same root.
- Not an interface (`../ocx/website/src/content/docs/stability.md`): plain-text output, help text, logs, and the disk layout under `OCX_HOME`. "A JSON report carries paths. Read them from the report, not from the layout."
- Concurrency: `ocx package pull` of one digest is safe concurrently. Project mutations serialise on the `locks/` scope. `ocx clean` must not run concurrently with other ocx commands.
- Offline: `--offline`/`OCX_OFFLINE` forbids network; an unpinned tag missing from the local index exits 81 `offline_mode`. `--remote`/`OCX_REMOTE` routes mutable lookups to the registry. Both together is pinned-only mode. `--frozen`/`OCX_FROZEN` freezes tag resolution to the local index but the network stays reachable for known content; with `--remote` it is a usage error (64). A fully offline home copy needs `blobs/`, `layers/`, `index/` (not `packages/`).
- Index and blobs: `--index`/`OCX_INDEX` swaps the whole local index (meant for a bundled copy in an Action, Bazel rule or devcontainer). `--blob-dir` is a read-only list (PATH-style, max 32); a missing dir exits 79. `--blob-cache-dir` is writable.
- Mirrors: `OCX_MIRRORS` is a JSON object host to string or `{registry?, index?}`, forwarded to children. A bad value fails the command that reads it. `OCX_DEFAULT_REGISTRY`, `OCX_INSECURE_REGISTRIES`, `OCX_AUTH_<REGISTRY>_{TYPE,USER,TOKEN}`, `OCX_EXTRA_CA_CERTS`, `OCX_JOBS`.
- Exit codes relevant to a plugin (`reference/exit-codes.md`): 64 usage; 65 `command_not_found`, `lock_stale`; 69 `registry_unreachable`, `registry_unavailable`; 74 I/O; 75 `registry_transient`, `host_resolution_failed`, `project_locked`, `config_edit_locked` (the only retryable kind, `temp_fail`); 77 permission; 78 `lock_missing`, `no_host_platform_manifest`, `invalid_env`, `retired_env`, config errors; 79 `not_in_index`, `package_not_found`, `blob_dir_not_found`; 80 auth; 81 `offline_mode`, `offline_manifest_missing`, `frozen_refused`, `project_resolution_blocked`; 82; 88 pending (`--check`). 83-87 are retired. Branch on exit code and `error.detail`, not on the message.
- "Not cached" is not one exit code: offline plus missing unpinned tag is 81 (`offline_mode`); missing manifest in an offline pinned run is 81 `offline_manifest_missing`; "unreachable" is 69.

## 4. Ad-hoc packages

- `ocx package exec <id> -- cmd` runs one OCI reference. It never reads project files. It installs missing packages first (opt out of verification with `--no-verify` or `OCX_NO_VERIFY`, which rules_ocx keeps explicit only). Flags `--clean`, `--env`, `--self` (private surface), `--rm`.
- `ocx package env <id>` for the environment; `ocx package pull <id>` for the store; `ocx package install` for a candidate symlink (`--select`, `--link`); `ocx package which` for a located path; `ocx package inspect` for a projection.
- Digest-pinning: an identifier carrying `@sha256:...` is immutable. `OCX_FROZEN` does not block it.
- rules_ocx package tier uses `ocx package vendor` with the identifier (`set_repo.bzl:216-277`). `repo_metadata(reproducible=True)` only for a digest-pinned identifier.

## 5. Provisioning the ocx binary

### 5.1 Installer knobs (www-setup)

All read in the five installers `src/install.{sh,ps1,nu,fish,elv}`; documented in `../www-setup/site/src/content/docs/configuration.mdx`; a contract test (`site/scripts/contract.test.mjs`, `README.md:82`) fails when code and docs disagree. The grammar in `install.sh` has exactly these `OCX_INSTALL_*` names (grep): `VERSION, REPO, DIST_URL, MIRROR_URL, NO_SETUP, NO_SMOKETEST, FORCE, QUIET, PRINT_PATH, DOWNLOADER, CA_BUNDLE`.

| Variable | Default | Meaning |
|---|---|---|
| `OCX_INSTALL_VERSION` | empty (highest stable) | Version to install. Pre-releases accepted. |
| `OCX_INSTALL_REPO` | `ocx-sh/ocx` | Only names the GitHub repo in the error link of a failed download. Does not choose where archives come from. |
| `OCX_INSTALL_DIST_URL` | `https://setup.ocx.sh/dist.json` | Manifest. A `dist/<sha256>.json` URL is verified against its own digest; mismatch exits 4. |
| `OCX_INSTALL_MIRROR_URL` | unset | Archive host. URL becomes `<MIRROR_URL>/<tag>/<filename>`; sha256 still from the manifest. |
| `OCX_INSTALL_NO_SETUP` | false | Place the binary in the bin dir, skip `ocx self setup`. |
| `OCX_INSTALL_NO_SMOKETEST` | false | Skip `ocx version` on the extracted binary. |
| `OCX_INSTALL_FORCE` | false | Reinstall when the version exists; otherwise report and exit 0. |
| `OCX_INSTALL_QUIET` | false | Silence informational stderr. |
| `OCX_INSTALL_PRINT_PATH` | false | Final stdout line is the absolute bin dir. |
| `OCX_INSTALL_DOWNLOADER` | auto | `curl` or `wget` (POSIX installer only). |
| `OCX_INSTALL_CA_BUNDLE` | system store | CA bundle: PEM file path or PEM text. Exported to `ocx self setup` as `OCX_EXTRA_CA_CERTS` and `SSL_CERT_FILE` unless set. |

Shared variables: `OCX_HOME` (absolute, no `..`, a per-installer list of refused characters), `OCX_NO_MODIFY_PATH`, `OCX_MANAGED_CONFIG`, `NO_COLOR`, `TMPDIR`, `GITHUB_PATH`. Booleans are true for `1,true,yes,TRUE,YES,True,Yes`; anything else is false. Precedence: flag over env over default; patched-installer embedded value is below the env var.

Fixed behaviour (`reference.mdx`): three tries per download with 1 s then 2 s pauses (a checksum mismatch is not retried); https only for manifest, mirror and archive URLs (loopback included) else exit 3 before any request; integrity fails closed (a missing or malformed sha256 exits 3; no hash tool exits 2); no GitHub token; first `stable` row of a newest-first manifest wins; temp files removed on every exit. Exit codes: 0, 1, 2 (bad argument or unsafe `OCX_HOME`), 3 (network, manifest, no https, no stable), 4 (checksum), 5 (extract), 6 (`ocx self setup`), 7 (unsupported platform; libc cannot be told), 129/130/143 signals.

The bin directory is `$OCX_HOME/symlinks/ocx.sh/ocx/cli/current/content/bin` (`configuration.mdx`). It is where an existing install is detected and where `OCX_INSTALL_NO_SETUP` places the binary.

Installer target detection: Linux `<arch>-unknown-linux-<gnu|musl>` from evidence (ldd output, `/lib/ld-musl-*.so.1`, `/etc/alpine-release`), else exit 7 (`../www-setup/src/install.sh:315-343`); macOS `<arch>-apple-darwin`; Windows `<arch>-pc-windows-gnullvm` with msvc fallback for old releases (`install.sh:372-378,741-757`).

### 5.2 dist.json format

(`../www-setup/scripts/gen-dist.sh` header)

- `{ "schema": 1, "latest": {"version","channel"} | null, "latest_next": {...} | null, "releases": [ {version, channel, tag, target, filename, sha256, url}, ... ] }`.
- Rows are flat (no nested braces) so installers can parse with grep. Newest first by semver; targets sorted within a release. A full release has 8 targets (linux gnu and musl, darwin, windows, each x86_64 and aarch64). Draft releases skipped.
- Source is the ocx GitHub Releases API plus each release's `sha256.sum`. Any failed fetch exits 3 and never prints a partial manifest.
- URLs: `https://setup.ocx.sh/dist` (also `/dist.json`, `/releases`), `/dist.json.sha256` (same host, only detects truncation), `/dist/<sha256>.json` (immutable, cached one year).
- rules_ocx parses the same schema and keeps its own snapshot (`dist/dist.json`).

### 5.3 What setup-ocx does in CI

(`../setup-ocx/src/*.ts`, `action.yml`, `README.md`)

- Does NOT use dist.json. Resolves `latest` through the GitHub releases API (`version.ts`), builds the archive URL `https://github.com/ocx-sh/ocx/releases/download/v<version>/<file>` (`constants.ts`), downloads `ocx-<target>.tar.gz` (fallback `.tar.xz`) or `.zip` (Windows gnullvm then msvc), fetches `<archive>.sha256` from the same release, compares sha256 in code, extracts, caches in the runner tool cache and `@actions/cache` (key `setup-ocx-bin-<target>-<version>`). Linux libc: musl if `/lib/ld-musl*` exists else gnu, `libc` input overrides. Note this differs from www-setup (dist.json inline sha256) and from rules_ocx (dist.json) on how the checksum is sourced.
- With a project: exports `OCX_HOME`, restores the object store cache (dirs `blobs, layers, packages, tags`, key from platform, arch, libc, ocx version and the first 16 hex of the sha256 of `ocx.lock`), runs `ocx --project <file> pull [-g groups]` then `ocx --project <file> env --ci=github` (ocx writes `$GITHUB_PATH` and `$GITHUB_ENV`; needs ocx 0.3.5 or newer). Optional `ocx config setup --managed-config <ref>`.
- Does not run `ocx self setup` and does not edit profiles. Outputs: `version`, `ocx-path`, `cache-hit`, `project-loaded`, `project-cache-hit`, `managed-config-adopted`.
- It never parses `ocx.lock` content beyond hashing the file bytes for the cache key.

### 5.4 What an SDK `provision` must mirror

Source: `.claude/rules/ocx-sdk.md` (SDK-PROV-01) plus the installer contract above.

- Adopt an existing binary first (the bin dir above, `OCX_BINARY_PIN`, PATH); download only on an explicit call.
- Verify sha256 from the manifest row; https only (loopback too); honour `OCX_INSTALL_VERSION`, `OCX_INSTALL_DIST_URL` (with the `<64hex>.json` self-verification), `OCX_INSTALL_MIRROR_URL`, `OCX_INSTALL_CA_BUNDLE`.
- Never run `ocx self setup`; never edit PATH or a profile (the same stance as rules_ocx).
- Target mapping must handle gnu and musl evidence, gnullvm with msvc fallback, `.tar.gz` and `.zip`.
- The `OCX_INSTALL_*` set has no variable that applies to the SDK call itself except the manifest and mirror ones; `NO_SETUP`, `NO_SMOKETEST`, `PRINT_PATH`, `FORCE` are installer-process knobs.
- ocx-dist (`../ocx-dist`) holds no dist metadata. It is a bootstrap repo for a release-pipeline tool ("Status: bootstrap, not usable yet", `README.md`; `src/main.rs` is 3 lines).

## 6. ocx 0.6.8 to 0.7.0

The ocx `CHANGELOG.md` has no 0.7.0 section (latest entry is 0.6.8, 2026-11-15, `../ocx/CHANGELOG.md:8`). The facts below come from docs, goldens and rules_ocx.

- Machine-interface contract frozen at 0.7.0 (`../ocx/website/src/content/docs/stability.md`): `--format json` roots with `schema_version` first; list roots `{schema_version, items}`; open enums; unions carry `type`; one JSON document per stdout; `--format json` after a bare `--` belongs to the child. The `contract` object (`errors`, `reports`, `commands` keyed by command path) is in `ocx --format json version`. 0.6.6 added the contract and the Rust SDK generator but kept reports at v1 "while the interface hardens" (`../ocx/CHANGELOG.md`, 0.6.6).
- Error document (schema_version 2): `error.kind`, `error.detail` slug (may be absent for an I/O error), `error.retryable` (true only for `temp_fail`, exit 75).
- Exit codes frozen from 0.7.0: 64, 65, 69, 74, 75, 77, 78, 79, 80, 81, 82, 88; 83-87 retired (folded into next-action codes in 0.6.6).
- `ocx.lock` lock_version 4 adds `declared`; v3 is read; v1 and v2 refused with exit 78.
- Removed spellings, with tombstones (`cli.json` `removed`, 0.7.0): `ocx run` to `exec`; `package describe` to `package description push`; `package info` to `package description pull`; `-c` to `--cascade` (config push, package copy, package push); `package create -l` to `--compression-level`; `index catalog --tags` to `--with-tags`; `package copy --description` to `--with-description`; `package announce/claim --out` to `--output`; `package announce --package` to a positional. Retired env: `OCX_NO_COMPLETIONS` to `OCX_NO_COMPLETION`, `OCX_LOG` to `OCX_LOG_LEVEL`.
- New in the 0.7.x line: `ocx vendor`, `ocx package vendor` (experimental), `ocx inspect`, `ocx status`. Vendor manifest schema `vendor-manifest/v1.json`; lock schema `project-lock/v4.json`.
- Plain output, help, logs (stderr), disk layout under `OCX_HOME` are not interfaces.
- Version string: bare `major.minor.patch` for `ocx version`; the canary prints `0.7.0-canary+20261217191837` while the OCI tag is `0.7.0-canary_20261217191837` (underscore for the build separator). No 0.7.0 final tag exists yet (`discover_java_sdk_recon.md`).
- Canary help confirms: `ocx exec` looks up the command only in composed PATH; `ocx env` JSON carries `binaries`, `entrypoints`, `integrations`, `advisories` beside `items`; `ocx status` is offline and read-only, with no `-g` and no NAME argument, and "the report is a keyed object a caller narrows itself".
- Conformance corpus: `../ocx/crates/ocx_schema/contract/conformance/` has captured and synthetic cases (about, version, status, lock, pull, errors, unknown enum and union, max safe integer, schema mismatch, report-then-fail). The `README.md` there states each case's `expect.json` (`root, exit_code, decode ok|refused, outcome, unknown, fields, absent`).

## 7. Gradle concept to ocx command and report field

Gradle concepts per `.agents/research/research_gradle_tool_provisioning_prior_art.md` and the bootstrap discussion.

| Gradle concept | Feeds from | ocx command and field | Gap |
|---|---|---|---|
| Task input (cache key) for a tool | locked digest | Project: `ocx --format json lock` / `inspect --resolve`, `LockEntry.platform_digests` or `packages[].resolution.pinned_identifier`; ad-hoc: the digest in the identifier | No single "digest for tool X on this host" field except `LockEntry.digest` (host leaf). A hash of `ocx.lock` bytes is what setup-ocx and rules_ocx use for cache keys, not parsing. |
| Task input: declaration changed | lock currency | `ocx --format json status` -> `lock.current`, `declaration_hash`, `declaration_hash_expected` | Needs the lock to exist; `no_lock` and `stale` must fail the build with a message (65 `lock_stale`, 78 `lock_missing`). |
| Internal property (not an input): install path | location | `ocx package pull` -> `Paths.items[].path` (package root); `ocx package install` -> `path` (symlink, not stable) | Path is host-specific; must stay `@Internal` (relocatability, per prior-art file). |
| Environment for the tool | env rows | `ocx --format json env` or `package env` -> `items[]{key,value,kind,separator,package,source}` | Plugin must apply `kind` and `separator` rules itself unless it spawns through `ocx exec`/`package exec`. Doing so is composition logic (SDK-WRAP-01 risk). Project `[env]` rows carry no `package`. |
| Executable path (JavaLauncher-like nested input) | binary name | `binaries[].name` and `entrypoints[].name` from `env`/`inspect` | GAP G1: no documented "resolve name to absolute path". Options are `exec`/`package exec` as the launcher process, or `vendor` launchers. A PATH walk over the `env` report rows is computing something ocx does. |
| Build service (shared state across tasks) | one provision plus one resolve | provision API (section 5), one `ocx` binary path | Build services are not config-cache serialised; keep only resolved values. |
| Value source (config time process call) | `ocx version`, `ocx env`, `status` | each a short, pure query; `--format json` | Environment variables are not tracked by Gradle (community report); declare `OCX_*` through the value source or `providers.environmentVariable`. |
| Launcher / exec wrapper for a task | run tool | `ocx exec -- cmd` (project) or `ocx package exec <id@digest> -- cmd` (ad hoc); exit code forwarded | `Project.exec` is gone in Gradle 9 (community report); use `ExecOperations`. Exec task with no outputs is never up to date: declare outputs. |
| Toolchain (JDK-like resolver) | pinned binary | `dist.json` row for version and target; `OCX_BINARY_PIN` | No checksum on JDK download in Gradle; ocx path does verify sha256. |
| Offline / CI mode | flags | `OCX_OFFLINE`, `OCX_FROZEN`, `--blob-dir`, `--index`; exit 81 | Plugin must pass flags through, not decide. |
| Retry | transient | `error.retryable` and exit 75 only; share schedule (SDK-RETRY-01) | rules_ocx retries 75 only, twice, 1 s then 2 s. |
| Error mapping | exit codes | `SYSEXIT_HINTS` shape in rules_ocx | Branch on exit and `error.detail`, never on message. |

Gaps where a plugin would be tempted to compute something itself:

- G1 absolute executable path (see table).
- G2 host platform string: `ocx version` has no platform field in `VersionData`; `LockEntry.platform_digests` keys are canonical platform strings; `ocx vendor -p` defaults to host. The canonical host string must come from `ocx` (see `about` in the conformance corpus), not from `os.name`/`os.arch`.
- G3 digest as cache key: choose a digest from a report field; do not hash or parse `ocx.lock`. (rules_ocx hashes lock text only for facts equality.)
- G4 path stability and relocatability: layout under `OCX_HOME` is not an interface; digest-pinned roots are the only stable names (`--pinned`).
- G5 `OCX_HOME` default: `~/.ocx` is documented, but a plugin should read the resolved root from a report or leave `OCX_HOME` unset and untouched.
- G6 signature policy (`OCX_NO_VERIFY`, `OCX_ALLOW_YANKED`): keep explicit-only (rules_ocx does).
- G7 retry classification beyond `error.retryable`.
- G8 version gate: `contract` in `ocx version`; no numeric "minimum" API; the SDK embeds the generated minimum (SDK-VER-01).

## 8. Contradictions and oddities

- `../rules_ocx/ocx/private/versions.bzl:17,23`: `DEFAULT_OCX_VERSION = "0.6.6"` is below `MIN_OCX_VERSION = "0.7.0"`; `dist/dist.json` has no releases. rules_ocx cannot download an ocx today; it needs `OCX_INSTALL_BINARY`. HEAD (29f5980) moved to the 0.7.0 vendor manifest but `CHANGELOG.md` has no entry for it.
- `../rules_ocx/examples/project/ocx.lock` is lock_version 3, generated by ocx 0.5.0; 0.7.0 writes v4.
- `../rules_ocx/README.md` says its mirror knobs match the installer, but `OCX_INSTALL_BINARY` and `OCX_INSTALL_BINARY_SHA256` exist only in rules_ocx. www-setup `install.sh` has no such variable. An SDK adopting an existing binary needs its own name or should reuse the rules_ocx pair.
- Checksum source differs: www-setup and rules_ocx use inline sha256 in `dist.json`; setup-ocx fetches `<archive>.sha256` from the GitHub release. Both verify, but only the first works behind a mirror that only copies dist.json and archives.
- setup-ocx maps Windows to `pc-windows-msvc` then gnullvm rewrite; www-setup and rules_ocx use gnullvm first. rules_ocx maps Linux to musl always; setup-ocx and www-setup choose by evidence.
- The `.agents/...discover_sdkgen_release.md` file mentioned in the earlier recon is stale (recon note).
- ocx CHANGELOG stops at 0.6.8; 0.7.0 content must be read from docs and goldens.

## 9. Forced by a fact vs open

Forced:
- A plugin must not parse `ocx.lock`, `manifest.json` aside, or `$OCX_HOME` layout (stability.md; SDK-WRAP-01).
- Every spawn needs `--format json` before the subcommand and branches on exit and `error.detail` (machine-interface.md).
- `ocx vendor` outputs are experimental; any use needs an exact binary pin.
- `ocx exec` and `ocx package exec` forward the child exit code; the plugin cannot tell an ocx failure from a child failure by code alone for codes the child may use (1, 64, 65, ...). Use a pre-step (`ocx env` or `package pull`) when it needs to separate them.
- The 0.6.8 binary has no `contract`; refusal needs the version check first.

Not decided here (design choices for the architect): env or vendor route; whether to call `exec` or compose env in the plugin; where to put a downloaded binary.

## 10. Reusable pieces

- Argv builders and the argv allowlist script: `../rules_ocx/ocx/private/set_repo.bzl:216-277`, `../rules_ocx/scripts/check_ocx_interface.py`.
- Env classification table: `../rules_ocx/ocx/private/repo_utils.bzl:42-80`.
- Sysexit hint table: `../rules_ocx/ocx/private/repo_utils.bzl:124-206`.
- Retry policy: `repo_utils.bzl:663-700`.
- Manifest validator rules (path safety): `../rules_ocx/ocx/private/vendor_manifest.bzl`.
- Dist snapshot rules: `../rules_ocx/agent-config/dist-snapshot.md`.
- Installer contract tests: `../www-setup/site/scripts/contract.test.mjs`; Bats and Pester suites in `../www-setup/tests/`.
- Conformance corpus: `../ocx/crates/ocx_schema/contract/conformance/`.
- Schemas: `../ocx/crates/ocx_schema/tests/golden/{cli.json,reports.json,project-lock.json}`.
- setup-ocx cache-key layout: `../setup-ocx/src/cache.ts`; archive candidates `src/constants.ts`.

## 11. Negative results

- No documented command prints an absolute binary path for a binding name.
- No documented numeric minimum-version API in `ocx version`.
- ocx-dist contains no dist metadata.
- `ocx install` does not exist at top level.
- `OCX_INSTALL_BINARY` is not an installer knob.
