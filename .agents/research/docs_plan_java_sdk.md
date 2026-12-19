# Docs plan: the Java SDK and the Gradle plugin site

Output of the `docs-plan` skill for track T6 of `.agents/plans/program_java_sdk_bootstrap.md`. Run on 2026-12-18
from `main` at `6164e16` plus T1 only: the library, the plugin and every page are still to be built, so the
surface is read from the accepted records, not from code. The plan that builds this inventory is
`.agents/plans/plan_t6_docs_site.md`. The plan binds to the page paths, tiers and types below.

Evidence rule kept: every row names its source. No count of votes or readers appears, because none exists.

## Header

```yaml
product_shape: library          # sub-shape: wrapper over a CLI (the ocx binary); the plugin is a build-time consumer of the same library
signal: friction-log-severity   # no issue or pull-request history exists for this repository, no telemetry, no search log
generated: 2026-12-18
surface_sources:
  - entry-point        # public API of ADR 0001, 0002 and 0003 and their design records
  - readme-heading     # README.md sections: Install, Contribute, License
  - issue-title        # sibling SDKs: ocx-sh/ocx-sdk-python issues 9, 13, 14, 27 (read with gh, 2026-12-18)
  - changelog          # CHANGELOG.md holds only an Unreleased heading
out_of_scope:
  - id: X01
    surface: "the 280 contract report types of sh.ocx.sdk.types and the 78 generated command Args classes"
    why: "one reference table of families on reference/library plus Javadoc; a page per class is a generated listing"
  - id: X02
    surface: "sh.ocx.sdk.json (JsonValue, Json, JsonException)"
    why: "implementation detail of decoding; no reader task reaches it, Javadoc only"
  - id: X03
    surface: "OcxLauncher input getters, setting classes, hint table, internal packages"
    why: "internal or build-cache internals; the cache-key explanation page covers the effect, not the type"
  - id: X04
    surface: "release, signing and publishing"
    why: "track T7; the owner publishes; a release page is added when a release exists"
  - id: X05
    surface: "contributing and repository layout"
    why: "README section Contribute and AGENTS.md serve contributors; the site serves callers"
```

## Surface enumerated

Library (`sh.ocx:ocx-sdk`, packages `sh.ocx.sdk`, `.types`, `.json`, `.session`, `.retry`, `.provision`), from
`adr_0001_generated_java_layer.md`, `design_generated_java_layer.md` and `design_library_hand_layer.md`:

- `Ocx.discover()`, `Ocx.of(Path)`, `about()` and the 78 command methods, `withEnv`, `withSecretEnv`,
  `withoutEnv`, `withGlobals`, `withLimits`, `withCancel`, `withStderrHandler`, `Streamed`, `Stdio`, `Limits`,
  `CancelToken`, `GlobalOptions`.
- Errors: `OcxFailedException`, `OcxCancelledException`, `OcxProvisionException` with `Kind`, `ExitCode`.
- Environment: `PublicEnv`, `EnvName`, `Session` (`withVar`, `withSecret`, `applyTo`).
- Retry: `RetryPolicy.defaults().call`.
- Provision: `Provision.ensure`, `ProvisionOptions`, `Found`, `Source`, the `OCX_BINARY_PIN` and `OCX_INSTALL_*` variables.
- Contract: version handshake and refusal of an `ocx` older than 0.7.0.

Plugin (`sh.ocx`, package `sh.ocx.gradle`), from `adr_0003_gradle_plugin.md` and `design_gradle_plugin.md`:

- Apply, `ocx { projectFile, groups, hostIndependent, session }`, `launcherFor`, `launcherForPackage`.
- `OcxExec`, `OcxService.exec` and `.environment`, the nested launcher input of a custom task, `worker` use.
- `capture` and `environment` for configuration time.
- Lifecycle tasks `ocxLock`, `ocxPull`, `ocxProvision`, `ocxVerify`; properties `sh.ocx.binary`, `sh.ocx.download`.
- Cache behaviour: `UP-TO-DATE`, `FROM-CACHE`, configuration cache, `--offline`.
- Failures: `OcxToolException`, `OcxCommandException`, the classloader and missing-plugin messages.

## Friction logs

Three logs, run for real on this machine on 2026-12-18. Two honest limits. The writer is the planner, who has the
repository in context, so the persona's ignorance is declared and not real; the skill asks for a subagent with no
repository access and the plan has an integration step that does that against the built site. The library and
the plugin do not exist yet, so UC-01 and UC-02 are logged on their prerequisites only. The three-heading shape is
kept per log; each log uses level-3 headings because the logs share one file.

### Friction log UC-01 prerequisites: check the installed ocx before the first call

#### Context

A Java developer who has never used `ocx`, told only that the SDK "needs `ocx` 0.7.0 or later" and that the
README says "tested against `ocx` 0.7.0". The one `ocx` on this machine is a leftover install. Written by the
planner with the repository in context, not by a subagent.

#### Pros and cons

- Good: `ocx version` prints one line and `ocx about` prints version, commit and channel.
- Bad: the first guess for a version check, `ocx --version`, exits 64 with an error and no hint to `ocx version`.
- Bad: the installed `ocx` is 0.6.8 and the SDK refuses anything older than 0.7.0, so the first call will fail.
  Nothing a reader sees before the call says which `ocx` they have.

#### Detailed stream of consciousness

I want to know whether my `ocx` is new enough, so I type the flag every tool has.

```text
$ ocx --version
error: unexpected argument '--version' found

Usage: ocx [OPTIONS] [COMMAND]

For more information, try '--help'.
exit=64
```

No suggestion. I read the help list and find a `version` command.

```text
$ ocx version
0.6.8
$ ocx about
Version:   0.6.8
Commit:    720f08a6 (clean)
Channel:   release
Registry:  ocx.sh
Platforms: linux/amd64
Libc:      libc.glibc
Shell:     Zsh
Home:      /home/mherwig/.ocx
```

0.6.8 is below the floor. The quickstart must give the exact check (`ocx version`) and say what to do for a
version below 0.7.0, and the troubleshooting page for the refusal must be linked from the quickstart.

### Friction log UC-02 prerequisites: run a Gradle build with no JDK on the path

#### Context

A Gradle user who has never used `ocx`, on a fresh machine with no JDK on `PATH`, following the repository's
wrapper. Written by the planner, not by a subagent.

#### Pros and cons

- Good: the wrapper prints a plain error and exits.
- Bad: the error asks for `JAVA_HOME` and does not say that the plugin needs Java 17 or later or that Gradle 8.14.9
  is the floor.
- Bad: `ocx exec -- <cmd>` outside a project exits 64 with "no ocx.toml found"; a reader who tries the project
  mode idea without a file gets no pointer to `ocx init`'s role in the plugin flow beyond the message itself.

#### Detailed stream of consciousness

```text
$ java -version
java not found
$ ./gradlew --version

ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.

Please set the JAVA_HOME variable in your environment to match the
location of your Java installation.
```

The page must state the prerequisites before the first command: a JDK 17 or later for Gradle 9.x, `ocx` 0.7.0 or
later, and an `ocx.toml` beside the settings file.

```text
$ cd /tmp && ocx exec -- true
error: no ocx.toml found in /tmp or any parent; run `ocx init` to create one
exit=64
```

This one is clear. The plugin quickstart creates the `ocx.toml` in its first step and shows the file.

### Friction log UC-03 sibling evidence: download behind a mirror

#### Context

Not a run. A Python developer who has never used the Python SDK's bootstrap, behind a mirror. The evidence is the
issue title [ocx-sh/ocx-sdk-python issue 9](https://github.com/ocx-sh/ocx-sdk-python/issues/9), "Support for dist
mirror url in bootstrap", closed, and the Rust SDK's `docs/guide/troubleshooting/download-*.md` pages, which exist
because downloads fail on networks.

#### Pros and cons

- Good: the Rust guide splits download failures by cause, so a reader finds the message first.
- Bad: no Java page exists, and the Java download variables are the same `OCX_INSTALL_*` set.

#### Detailed stream of consciousness

```text
$ gh issue list -R ocx-sh/ocx-sdk-python --state all --limit 30
9   CLOSED  Support for dist mirror url in bootstrap
```

A mirror, proxy or CA bundle is the first thing a corporate reader hits after `ocx` is not found. The provide-ocx
guide and the offline-and-mirrors guide are ranked by that.

## Tasks

```yaml
tasks:
  - id: UC-01
    task: "get a first typed result from ocx in a JVM program"
    source: entry-point
    signal: friction-log-severity
    rank: 1
    tier: first-steps
    depends_on: []
    friction_log: "Friction log UC-01 prerequisites (this file)"
    user_need:
      as_a: "a JVM developer with a project and an installed ocx"
      i_need_to: "see my program print a value that ocx computed"
      so_that: "I trust the library enough to build on it"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/start/library.mdx
  - id: UC-02
    task: "run a pinned tool from a Gradle build"
    source: entry-point
    signal: friction-log-severity
    rank: 2
    tier: first-steps
    depends_on: []
    friction_log: "Friction log UC-02 prerequisites (this file)"
    user_need:
      as_a: "a Gradle user who wants a tool without installing it by hand"
      i_need_to: "run that tool from a build task and see its output file"
      so_that: "every machine that builds the project uses the same tool version"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/start/plugin.mdx
  - id: UC-03
    task: "make sure an ocx binary exists on a machine that has none"
    source: issue-title
    signal: friction-log-severity
    rank: 3
    tier: everyday
    depends_on: [UC-01]
    friction_log: "Friction log UC-03 sibling evidence (this file)"
    user_need:
      as_a: "someone whose build machine has no ocx"
      i_need_to: "get a verified binary without editing PATH or a profile"
      so_that: "the build runs the same on a clean machine"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/library/provide-ocx.mdx
  - id: UC-04
    task: "run ocx with an offline switch, a home directory or a registry credential"
    source: entry-point
    signal: friction-log-severity
    rank: 4
    tier: everyday
    depends_on: [UC-01]
    friction_log: "none run; the library does not exist yet (plan step I.5 re-runs it)"
    user_need:
      as_a: "a developer who calls ocx from a service or a test"
      i_need_to: "change how ocx behaves for one client without touching the process environment"
      so_that: "a secret or a setting never leaks into another call"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/library/session.mdx
  - id: UC-05
    task: "react to a failed call and retry only what is safe"
    source: entry-point
    signal: friction-log-severity
    rank: 5
    tier: everyday
    depends_on: [UC-01]
    friction_log: "none run; same reason as UC-04"
    user_need:
      as_a: "a developer whose call failed"
      i_need_to: "tell a missing package from a network flake and retry only the flake"
      so_that: "my program does not retry a change twice or hide a real error"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/library/errors.mdx and docs/library/retry.mdx (split 2026-12-18, D2)
  - id: UC-06
    task: "read the output of a long call as it arrives and stop it"
    source: entry-point
    signal: friction-log-severity
    rank: 6
    tier: everyday
    depends_on: [UC-01]
    friction_log: "none run; same reason as UC-04"
    user_need:
      as_a: "a developer who runs a long or chatty command"
      i_need_to: "bound its output and cancel it"
      so_that: "memory and time stay under my control"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/library/stream-and-cancel.mdx
  - id: UC-07
    task: "declare which tools a build uses, by project file or by one pinned package"
    source: entry-point
    signal: friction-log-severity
    rank: 7
    tier: everyday
    depends_on: [UC-02]
    friction_log: "none run; the plugin does not exist yet"
    user_need:
      as_a: "a build author with a second tool to add"
      i_need_to: "choose between the project file and a digest-pinned package"
      so_that: "the build stays reproducible on every operating system"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/plugin/tools.mdx
  - id: UC-08
    task: "run a tool as a build task that is skipped when nothing changed"
    source: entry-point
    signal: friction-log-severity
    rank: 8
    tier: everyday
    depends_on: [UC-02]
    friction_log: "none run; same reason as UC-07"
    user_need:
      as_a: "a build author with a slow tool step"
      i_need_to: "make Gradle skip it when its inputs are the same and restore it from the cache after a clean"
      so_that: "builds stay fast on every machine"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/plugin/exec-task.mdx
  - id: UC-09
    task: "use a tool from my own task class or a worker"
    source: entry-point
    signal: friction-log-severity
    rank: 9
    tier: everyday
    depends_on: [UC-08]
    friction_log: "none run; same reason as UC-07"
    user_need:
      as_a: "a plugin or build-logic author"
      i_need_to: "run a tool from inside my own task action"
      so_that: "my task caches and relocates like the built-in one"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/plugin/custom-task.mdx and docs/plugin/java-task.md and docs/plugin/worker.md (split 2026-12-18, D3)
  - id: UC-10
    task: "read a tool's output or environment while the build is configured"
    source: entry-point
    signal: friction-log-severity
    rank: 10
    tier: everyday
    depends_on: [UC-02]
    friction_log: "none run; same reason as UC-07"
    user_need:
      as_a: "a build author who needs a tool's answer to set a build value"
      i_need_to: "get that answer at configuration time without breaking the configuration cache"
      so_that: "the build value tracks the pinned tool"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/plugin/configuration-time.mdx
  - id: UC-11
    task: "keep a CI build on the exact tool versions that were tested"
    source: entry-point
    signal: friction-log-severity
    rank: 11
    tier: integration
    depends_on: [UC-02, UC-03]
    friction_log: "none run; same reason as UC-07"
    user_need:
      as_a: "someone wiring the build into CI"
      i_need_to: "fail the build when the lock drifts from the declaration and run without a network"
      so_that: "a green build stays green tomorrow"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/ci/reproducible-builds.md
  - id: UC-12
    task: "run behind a proxy, a mirror or with no network"
    source: issue-title
    signal: friction-log-severity
    rank: 12
    tier: integration
    depends_on: [UC-03]
    friction_log: "Friction log UC-03 sibling evidence (this file)"
    user_need:
      as_a: "a developer on a corporate or isolated network"
      i_need_to: "point downloads at an approved source or use a pre-installed binary"
      so_that: "the build works where direct downloads are blocked"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/ci/offline-and-mirrors.md
  - id: UC-13
    task: "tell why a call or a build failed from the message it printed"
    source: entry-point
    signal: friction-log-severity
    rank: 13
    tier: everyday
    depends_on: [UC-01]
    friction_log: "Friction log UC-01 prerequisites and UC-02 prerequisites (this file)"
    user_need:
      as_a: "a reader who got an error message"
      i_need_to: "find that message and the step that fixes it"
      so_that: "I get back to a working build"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/troubleshooting/**
  - id: UC-14
    task: "look up a name, a default, a variable, a property or a supported version"
    source: entry-point
    signal: friction-log-severity
    rank: 14
    tier: everyday
    depends_on: [UC-01]
    friction_log: "none run"
    user_need:
      as_a: "a developer who already works with the SDK"
      i_need_to: "look up a fact without reading a guide"
      so_that: "I can finish the line of code I am writing"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/reference/**
  - id: UC-15
    task: "learn how the SDK and the plugin relate to the ocx command line and to Gradle's cache"
    source: entry-point
    signal: friction-log-severity
    rank: 15
    tier: everyday
    depends_on: [UC-01, UC-02]
    friction_log: "none run"
    user_need:
      as_a: "a developer deciding whether to adopt the library or the plugin"
      i_need_to: "see what the SDK does itself and what it leaves to ocx and to Gradle"
      so_that: "I can judge what it will do in my build"
    solution_shaped: false
    existing_page: missing
    page_word_count: 0
    page_status: missing
    action: write                 # docs/concepts/**
  - id: UC-16
    task: "find the install coordinates and the repository from the repository front page"
    source: readme-heading
    signal: friction-log-severity
    rank: 16
    tier: first-steps
    depends_on: []
    friction_log: "none run; README is 38 prose words"
    user_need:
      as_a: "a developer who found the repository first"
      i_need_to: "get the coordinates and one link to the guides"
      so_that: "I reach the quickstart in one click"
    solution_shaped: false
    existing_page: README.md
    page_word_count: 38
    page_status: stub
    action: expand
```

No task has a first-steps tier and a non-empty `depends_on`. UC-16 is a first-steps task served by the existing
README, which stays a `readme` page and routes to the landing page.

## Coverage table

| Task | Page | Verdict |
|---|---|---|
| UC-01 first typed result | docs/start/library.mdx | write |
| UC-02 pinned tool in a build | docs/start/plugin.mdx | write |
| UC-03 ocx binary on a clean machine | docs/library/provide-ocx.mdx | write |
| UC-04 session | docs/library/session.mdx | write |
| UC-05 failure and retry | docs/library/errors.mdx, docs/library/retry.mdx | write |
| UC-06 stream and cancel | docs/library/stream-and-cancel.mdx | write |
| UC-07 declare tools | docs/plugin/tools.mdx | write |
| UC-08 cacheable tool task | docs/plugin/exec-task.mdx | write |
| UC-09 custom task and worker | docs/plugin/custom-task.mdx, docs/plugin/java-task.md, docs/plugin/worker.md | write |
| UC-10 configuration time | docs/plugin/configuration-time.mdx | write |
| UC-11 reproducible CI | docs/ci/reproducible-builds.md | write |
| UC-12 proxy, mirror, offline | docs/ci/offline-and-mirrors.md | write |
| UC-13 find an error message | docs/troubleshooting/index.md and five entry pages | write |
| UC-14 look up a fact | docs/reference/library.md, plugin.md, setup-inputs.md, compatibility.md | write |
| UC-15 how it fits | docs/concepts/layers.md, plugin-cache.mdx | write |
| UC-16 repository front page | README.md | expand |
| landing for UC-01 and UC-02 | docs/index.md | write |

Unmapped pages: `CHANGELOG.md` (typed `changelog`, 0 prose words, serves no task by design; it is a dated record
and keeps its place).

## Inventory

Prose words come from `strip_prose.py`. Every page below `docs/` is new; the tree does not exist yet.

| Path | Words | doc_type | Type source | doc_tier | Serves |
|---|---|---|---|---|---|
| README.md | 38 | readme | content read | none | UC-16 |
| CHANGELOG.md | 0 | changelog | content read | none | none |
| docs/index.md | 0 | landing | nav label Home | first-steps | UC-01, UC-02 |
| docs/start/library.mdx | 0 | how-to | nav label Start | first-steps | UC-01 |
| docs/start/plugin.mdx | 0 | how-to | nav label Start | first-steps | UC-02 |
| docs/library/provide-ocx.mdx | 0 | how-to | nav label Library guides | everyday | UC-03 |
| docs/library/session.mdx | 0 | how-to | nav label Library guides | everyday | UC-04 |
| docs/library/errors.mdx | 0 | how-to | nav label Library guides | everyday | UC-05 |
| docs/library/retry.mdx | 0 | how-to | nav label Library guides | everyday | UC-05 |
| docs/library/stream-and-cancel.mdx | 0 | how-to | nav label Library guides | everyday | UC-06 |
| docs/plugin/tools.mdx | 0 | how-to | nav label Plugin guides | everyday | UC-07 |
| docs/plugin/exec-task.mdx | 0 | how-to | nav label Plugin guides | everyday | UC-08 |
| docs/plugin/custom-task.mdx | 0 | how-to | nav label Plugin guides | everyday | UC-09 |
| docs/plugin/java-task.md | 0 | how-to | nav label Plugin guides | everyday | UC-09 |
| docs/plugin/worker.md | 0 | how-to | nav label Plugin guides | everyday | UC-09 |
| docs/plugin/configuration-time.mdx | 0 | how-to | nav label Plugin guides | everyday | UC-10 |
| docs/ci/reproducible-builds.md | 0 | how-to | nav label Integration | integration | UC-11 |
| docs/ci/offline-and-mirrors.md | 0 | how-to | nav label Integration | integration | UC-12 |
| docs/concepts/layers.md | 0 | explanation | nav label Concepts | none | UC-15 |
| docs/concepts/plugin-cache.mdx | 0 | explanation | nav label Concepts | none | UC-15 |
| docs/reference/library.md | 0 | reference | nav label Reference | none | UC-14 |
| docs/reference/plugin.md | 0 | reference | nav label Reference | none | UC-14 |
| docs/reference/setup-inputs.md | 0 | reference | nav label Reference | none | UC-14 |
| docs/reference/compatibility.md | 0 | reference | nav label Reference | none | UC-14 |
| docs/troubleshooting/index.md | 0 | troubleshooting | content read | none | UC-13 |
| docs/troubleshooting/find-ocx.md | 0 | troubleshooting | content read | none | UC-13 |
| docs/troubleshooting/ocx-version.md | 0 | troubleshooting | content read | none | UC-13 |
| docs/troubleshooting/lock-and-offline.md | 0 | troubleshooting | content read | none | UC-13 |
| docs/troubleshooting/download.md | 0 | troubleshooting | content read | none | UC-13 |
| docs/troubleshooting/plugin-setup.md | 0 | troubleshooting | content read | none | UC-13 |

Eleven pages are `.mdx` instead of `.md`: the two that embed a recording (`docs/start/plugin.mdx`,
`docs/start/library.mdx`) and the nine that show one example in several languages (`docs/library/errors.mdx`,
`provide-ocx.mdx`, `retry.mdx`, `session.mdx`, `stream-and-cancel.mdx` and `docs/plugin/exec-task.mdx`,
`tools.mdx`, `custom-task.mdx`, `configuration-time.mdx`), because language tabs need MDX imports. Their slugs in the sidebar are unchanged.

The API reference is not part of this inventory. Its pages (the landing page, the module, package and type pages under
`/integrations/java/api/`) are generated from `site/api-data/` and are no file of `docs/`, so the inventory keeps its 28
rows. The sidebar group `API` is `items: apiSidebar()`, which the parity check does not read as a slug. See
[design_api_reference.md](../adrs/design_api_reference.md).

## Delete list

Empty. Both signals are required and no page exists that maps to no need and is a stub or a duplicate. README is
38 words and maps to UC-16, so it is `expand`, never `delete`. `CHANGELOG.md` has no words yet and is exempt: it
is a dated record that `git-cliff` fills at release.

## IA plan

```yaml
ia_plan:
  tool: starlight           # the sidebar lives in site/astro.config.mjs
  groups:
    - label: "Start"                   # first-steps; a different top-level group from every everyday group
      tier: first-steps
      pages:
        - {path: docs/index.md, doc_type: landing, doc_tier: first-steps, action: write, serves: [UC-01, UC-02]}
        - {path: docs/start/library.mdx, doc_type: how-to, doc_tier: first-steps, action: write, serves: [UC-01]}
        - {path: docs/start/plugin.mdx, doc_type: how-to, doc_tier: first-steps, action: write, serves: [UC-02]}
    - label: "Library guides"
      tier: everyday
      pages:
        - {path: docs/library/provide-ocx.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-03]}
        - {path: docs/library/session.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-04]}
        - {path: docs/library/errors.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-05]}
        - {path: docs/library/retry.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-05]}
        - {path: docs/library/stream-and-cancel.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-06]}
    - label: "Plugin guides"
      tier: everyday
      pages:
        - {path: docs/plugin/tools.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-07]}
        - {path: docs/plugin/exec-task.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-08]}
        - {path: docs/plugin/custom-task.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-09]}
        - {path: docs/plugin/java-task.md, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-09]}
        - {path: docs/plugin/worker.md, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-09]}
        - {path: docs/plugin/configuration-time.mdx, doc_type: how-to, doc_tier: everyday, action: write, serves: [UC-10]}
    - label: "Integration"
      tier: integration
      pages:
        - {path: docs/ci/reproducible-builds.md, doc_type: how-to, doc_tier: integration, action: write, serves: [UC-11]}
        - {path: docs/ci/offline-and-mirrors.md, doc_type: how-to, doc_tier: integration, action: write, serves: [UC-12]}
    - label: "Concepts"
      pages:
        - {path: docs/concepts/layers.md, doc_type: explanation, action: write, serves: [UC-15]}
        - {path: docs/concepts/plugin-cache.mdx, doc_type: explanation, action: write, serves: [UC-15]}
    - label: "Reference"
      pages:
        - {path: docs/reference/library.md, doc_type: reference, action: write, serves: [UC-14]}
        - {path: docs/reference/plugin.md, doc_type: reference, action: write, serves: [UC-14]}
        - {path: docs/reference/setup-inputs.md, doc_type: reference, action: write, serves: [UC-14]}
        - {path: docs/reference/compatibility.md, doc_type: reference, action: write, serves: [UC-14]}
    - label: "Troubleshooting"
      pages:
        - {path: docs/troubleshooting/index.md, doc_type: troubleshooting, action: write, serves: [UC-13]}
        - {path: docs/troubleshooting/find-ocx.md, doc_type: troubleshooting, action: write, serves: [UC-13]}
        - {path: docs/troubleshooting/ocx-version.md, doc_type: troubleshooting, action: write, serves: [UC-13]}
        - {path: docs/troubleshooting/lock-and-offline.md, doc_type: troubleshooting, action: write, serves: [UC-13]}
        - {path: docs/troubleshooting/download.md, doc_type: troubleshooting, action: write, serves: [UC-13]}
        - {path: docs/troubleshooting/plugin-setup.md, doc_type: troubleshooting, action: write, serves: [UC-13]}
  deletes: []
```

Nav depth is two levels (group, page), under the three-level cap. Twelve of the 28 pages sit in the two guide
groups, which is under the grouping floor per group. The first-steps group and the everyday groups are different
top-level groups.

## Seeded declarations

One comment line pair per page, in the first 12 lines, never as front matter, never above front matter. The
quickstarts, guides and landing carry `doc_tier`; no other type does.

```text
docs/index.md                         <!-- doc_type: landing -->          <!-- doc_tier: first-steps -->
docs/start/library.mdx                 <!-- doc_type: how-to -->           <!-- doc_tier: first-steps -->
docs/start/plugin.mdx                  <!-- doc_type: how-to -->           <!-- doc_tier: first-steps -->
docs/library/*.md (4)                 <!-- doc_type: how-to -->           <!-- doc_tier: everyday -->
docs/plugin/*.md (4)                  <!-- doc_type: how-to -->           <!-- doc_tier: everyday -->
docs/ci/*.md (2)                      <!-- doc_type: how-to -->           <!-- doc_tier: integration -->
docs/concepts/*.md (2)                <!-- doc_type: explanation -->
docs/reference/*.md (4)               <!-- doc_type: reference -->
docs/troubleshooting/*.md (6)         <!-- doc_type: troubleshooting -->
README.md                             <!-- doc_type: readme -->          <!-- doc_tier: first-steps -->   (exists)
CHANGELOG.md                          <!-- doc_type: changelog -->       <!-- doc_tier: everyday -->      (exists)
```

A page that becomes `.mdx` carries `{/* doc_type: how-to */}` and `{/* doc_tier: first-steps */}` instead.

## Decisions the plan builds on

- Product shape is `library`, wrapper over a CLI, so each first-steps page states its preconditions before the
  first call: a JDK 17 or later, `ocx` 0.7.0 or later checked with `ocx version`, and for the plugin an `ocx.toml`.
  The measured ceiling for a library quickstart is four fences from the introducing heading to the first shown
  result. Three of those are the three languages, so each quickstart shows one example per language and one result.
- A tutorial is not required. No page assembles two interacting concepts without a shortcut, so the two quickstarts
  are `how-to`. A page typed `tutorial` may not branch, and three languages are a branch.
- Languages are shown as one `###` heading per language under the example's `##` heading, in plain Markdown. Tabs
  need MDX and add no information a heading does not (DOC-EX-26): the reader's language is the one context that
  decides, but the heading form keeps every page `.md`, keeps the twin readable and costs no component. Only a page
  that embeds a recording is `.mdx`.
- Javadoc is linked, never embedded. The Rust SDK links `docs.rs`; Java has no host before the first release, and
  javadoc.io serves a Central artifact only after it exists. Embedding Javadoc output in the Starlight build would
  add a second site with no theme, which fails the Lighthouse and layout gates. The smallest honest page,
  `reference/library`, names the Javadoc jar that each release carries and gives the local build command; the owner
  adds the javadoc.io link after the first release (an owner act in the plan).
- The `/integrations/java/` claim is not in `@ocx-sh/theme` 0.8.0 (the claim commit `043a817` is on `main` of
  `ocx-sh/website`, after the `0.8.0` release `e5c0f5f`). The plan bridges it with a one-hunk pnpm patch of the
  theme's `nav.json` and a check that fails once the installed theme carries the claim. The deploy action stays on
  the template's pin and cannot deploy until a website release carries the claim; that is an owner and orchestrator
  hand-off, so `baseline:check` stays green (the Rust SDK's hand-pinned deploy action is what turned it red).
