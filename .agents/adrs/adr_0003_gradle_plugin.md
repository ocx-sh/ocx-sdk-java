# ADR: The sh.ocx Gradle plugin

## Metadata

**Status:** Accepted
**Status note:** accepted by the planning run under the owner's goal of 2026-12-18; open questions proceed on their recommendations
**Date:** 2026-12-18
**Deciders:** the repository owner (ratified the mandate on 2026-12-18) and this run
**Tier:** xhigh
**Conventions:** deviates
**Domain Tags:** api, integration, devops
**Related:** `[design](design_gradle_plugin.md)` · `[adr_0001](adr_0001_generated_java_layer.md)` · `[discussion](../discussions/java-sdk-bootstrap.md)`
**Supersedes:** none
**Superseded By:** N/A

One-way door: high (the plugin id, the `ocx { }` DSL, the `OcxExec` and `OcxService` signatures and the launcher input shape become the lines of every build script and custom task)

## Context

The mandate asks for a Gradle plugin that loads `ocx` tools with incremental builds and the build cache, offers
exec-style and action-style APIs for custom tasks, and can load or run a tool while the build is configured, in
Groovy and Kotlin scripts (`.agents/discussions/java-sdk-bootstrap.md:48-51`). It binds: one plugin id `sh.ocx`
(`:91-92`), tool declaration after `rules_ocx` with a project mode and a digest-pinned ad-hoc mode, the digest as
the input and the install path internal, no OCX logic in the plugin (`:105-108`), a `ValueSource` for
configuration-time processes, a `BuildService` for shared state, a nested launcher input, `Action<T>` blocks
(`:109-112`), no `Optional` and no overloads that differ only in a functional type (`:132-133`), and a TestKit
matrix over every supported Gradle line with JDK vendor coverage second (`:59-61`, `:118-119`).

Five facts shape every answer. `ocx exec` forwards the child's exit code, so the code alone cannot say who failed;
`ocx` writes its own error document on stdout when it fails (probe: exit 65, `command_not_found`). No stable report
gives an absolute executable path (gap G1, `.agents/research/discover_gradle_precedent_ocx_cli.md:251`). An `[env]`
edit in `ocx.toml` leaves the lock current (`../ocx/website/src/content/docs/reference/project-file.md:33-35`), so the
lock digests alone miss it. The lock lists one digest per platform, and the binary that runs is the host's leaf, so
equal lock bytes run different binaries on different hosts. A `ValueSource` runs again on every build, its result
is compared by `equals`, and a `BuildServiceProvider` cannot drive one
([configuration cache requirements](https://docs.gradle.org/current/userguide/configuration_cache_requirements.html)).

Gradle 9 removed `Project.exec`; the current release is 9.9.4, and 8.14.9 is the newest 8.x patch
([8.14.9 notes](https://docs.gradle.org/8.14.9/release-notes.html)). The library underneath is designed in
`adr_0001_generated_java_layer.md`; a streaming task uses its stream overload `Ocx.exec(ExecArgs, Stdio)` (C-128).

```mermaid
flowchart TB
  accTitle: Where a tool run goes
  accDescr: A build script hands a launcher to a task; the plugin service drives the ocx binary through the library, and ocx alone reads the project files, the store and the registry.
  B["Build script<br/>[Kotlin or Groovy DSL]"] -->|"launcher, args, files"| T["OcxExec or custom task<br/>[Gradle task]"]
  T -->|"exec(launcher, spec)"| S["OcxService<br/>[Gradle BuildService]"]
  S -->|"argv, env, streams"| L["sh.ocx:ocx-sdk<br/>[Java library]"]
  L -->|"ocx exec --pinned --clean"| X["ocx 0.7.0<br/>[native binary]"]
  X -->|"reads"| P["ocx.toml and ocx.lock<br/>[project files]"]
  X -->|"installs from"| R["Store and registry<br/>[OCX_HOME, OCI]"]
```

## Decision Drivers

- Correct up-to-date, build-cache and configuration-cache behaviour: no wrong hit, no work at configuration time
  unless asked by name.
- No OCX logic in the plugin and reproducible runs (SDK-WRAP-01, `--pinned`, no ambient environment in the tool).
- Idiomatic Gradle API for Kotlin and Groovy build authors and custom-task authors (`Exec`, `JavaLauncher`, `ExecOperations` shapes).
- A public API that stays stable over Gradle 8.14 to 9.x and over additive `ocx` releases.
- Implementation size: the fewest types, processes and moving parts that meet the four drivers above.

## Industry Context & Research

**Research artifact:** `.agents/research/research_gradle_tool_provisioning_prior_art.md`,
`.agents/research/research_gradle_plugin_community_reports.md`, `.agents/research/discover_gradle_precedent_ocx_cli.md`.
**Key insight:** every surveyed plugin that keys a tool task on the tool's file path, or reads tool state at
configuration time, ships relocation misses or configuration-cache misses; Gradle's own `JavaLauncher` keys on
identity, keeps the path `@Internal` and hands out a lazy provider.

Facts verified on the web for this record:
- `ProjectLayout.getSettingsDirectory()` exists since 8.13
  ([ProjectLayout](https://docs.gradle.org/current/javadoc/org/gradle/api/file/ProjectLayout.html)).
- Gradle 8.14 runs on Java 8 to 24 and embeds Groovy 3.0.25 from 8.14.4; 9.0 runs on 17 to 24 with Groovy 4 and
  Kotlin 2.2; 9.9.4 runs on 17 to 27 ([compatibility](https://docs.gradle.org/current/userguide/compatibility.html)).
- "As soon as Gradle 10.0.0 ships, no security or bug fixes will be made on any release of Gradle 8"
  ([upgrading to 9](https://docs.gradle.org/current/userguide/upgrading_major_version_9.html)).
- `providers.environmentVariable` resolves at execution time; `obtain()` runs on every build; a queried
  `ValueSource` is a configuration input
  ([configuration cache requirements](https://docs.gradle.org/current/userguide/configuration_cache_requirements.html)).
- `@ServiceReference` (8.0) injects a shared service and records its use; with no registered service an optional
  property fails only when read, a mandatory one fails validation
  ([ServiceReference](https://docs.gradle.org/current/javadoc/org/gradle/api/services/ServiceReference.html)).
- A build service's `close()` runs "between the completion of the last task that uses the build service and the end
  of the build"; the page says nothing on cancellation
  ([build services](https://docs.gradle.org/current/userguide/build_services.html)).

## Considered Options

::::choice[How does a tool reach a task: the tool model and its API]{#decision}

:::option[Executable-path launcher with direct spawn]{#o1 value=o1 effort=M door=one-way}
The launcher exposes an executable file and an environment map, as `JavaLauncher` does, and tasks run it with `Exec`.

- Effect: authors use Gradle's own `Exec` and pass the path to third-party plugins (`protoc { path }`, `pathToExe`).
- Pro: no extra `ocx` process per run; full interop with plugins that want a file.
- Con: no report carries the path, so the plugin walks `PATH` over `EnvVars` rows and applies `kind` and
  `separator` itself, which breaks SDK-WRAP-01; the path is absolute, so it must stay out of the key anyway.
- Cost: medium, plus a composition engine that drifts with every `ocx` release.

```kotlin {title="build.gradle.kts, sketch"}
val jq = ocx.launcherFor("jq")
tasks.register<Exec>("pretty") {
    executable(jq.get().executablePath.asFile.path) // plugin walks PATH
    environment(jq.get().environment)               // plugin merges rows
}
```
:::

:::option[Delegated launcher keyed on the declaration files, run through ocx exec]{#o2 value=o2 recommended=true effort=M door=one-way}
Chosen because no process runs before the action, the key is the bytes that carry the digests plus the host, and `ocx` composes.

- Effect: a task holds `@Nested Property<OcxLauncher>`; `OcxExec` and `OcxService.exec` run the tool as
  `ocx exec --pinned --clean`; the key is `ocx.toml` and `ocx.lock` bytes (or the pinned identifier), the host's
  `os.name` and `os.arch`, and the settings.
- Pro: zero OCX logic; the key catches lock, `[env]` and group edits; relocatable; works before any `ocx` is
  installed, so download mode needs no ordering.
- Con: coarse: any lock or `ocx.toml` edit reruns every project-mode tool task once; no executable path for
  third-party plugins until `ocx` reports one; the launcher is a mapped provider over
  declared providers only, and S-312 proves on 8.14.9 and 9.9.4 that it keeps the configuration cache.
- Cost: medium; one extra short `ocx` process per tool run (about 11 ms warm).

```kotlin {title="build.gradle.kts, sketch"}
import sh.ocx.gradle.OcxExec

val jq = ocx.launcherFor("jq")
tasks.register<OcxExec>("pretty") {
    launcher = jq                    // key: ocx.toml + ocx.lock bytes, host
    args("-S", ".")
    standardInputFile = layout.projectDirectory.file("src/data.json")
    standardOutputFile = layout.buildDirectory.file("pretty.json")
}
```
:::

:::option[Delegated launcher keyed on a per-tool report identity]{#o3 value=o3 effort=L door=one-way}
The same delegated run, but the key is selected from `ocx status`: the tool's `platform_digests` and the declared `[env]`.

- Effect: only tasks whose tool changed rerun after a lock edit; the identity is a `ValueSource` result.
- Pro: precise per-tool invalidation; matches the mandate's "the digest is the task input" word for word.
- Con: one `ocx status` per project on every build, even when all is up to date; the plugin picks fields and
  knows that group `[env]` composes after the default one (near SDK-WRAP-01); needs `ocx` before fingerprinting,
  so download mode needs ordering; shares o2's mapped-provider configuration-cache risk on 8.14.
- Cost: large; a second value-source family and its configuration-cache proofs.

```kotlin {title="build.gradle.kts, sketch"}
import sh.ocx.gradle.OcxExec

val jq = ocx.launcherFor {
    bindings = listOf("jq")   // identity from ocx status
}
tasks.register<OcxExec>("pretty") {
    launcher = jq
    args("-S", ".")
    standardInputFile = layout.projectDirectory.file("src/data.json")
}
```
:::

:::option[Tool container mirrored from ocx.toml with one task per tool]{#o4 value=o4 effort=L door=one-way}
The plugin reads `ocx.toml` at configuration time and registers a container entry and a task per binding.

- Effect: `ocx.tools.jq` and a task `ocxJq` appear without a declaration in the build script.
- Pro: discoverable in the IDE; typos fail at configuration.
- Con: parses `ocx.toml` (SDK-WRAP-01); every `ocx.toml` edit invalidates the configuration cache; a task per
  tool contradicts "no work at configuration time"; groups and ad-hoc packages fit badly.
- Cost: large; a TOML reader would be the plugin's first runtime dependency.

```kotlin {title="build.gradle.kts, sketch"}
ocx {
    tools.named("jq") { }      // filled from ocx.toml
}
tasks.named<OcxToolTask>("ocxJq") {
    args("-S", ".")
}
```
:::

::::

:::matrix[Tool models against the drivers, weighted]{#decision-matrix for=decision}
| Criterion | Weight | o1 | o2 | o3 | o4 |
|---|---|---|---|---|---|
| Correct up-to-date, build cache and configuration cache | 0.35 | 3 | 5 | 4 | 2 |
| No OCX logic, reproducible | 0.25 | 1 | 5 | 4 | 1 |
| Idiomatic API for authors and custom tasks | 0.20 | 5 | 4 | 4 | 3 |
| Stable over Gradle 8.14 to 9.x and ocx releases | 0.10 | 2 | 4 | 4 | 3 |
| Implementation size | 0.10 | 3 | 5 | 2 | 2 |
:::

## Decision Outcome

**Chosen Option:** o2

**Rationale:** o2 is the only option with no `ocx` process before a task's action and no OCX logic, so it holds
drivers 1 and 2 by construction; the declaration bytes carry every digest of `ocx.lock` and the `[env]` tables of
`ocx.toml`, which the lock digests alone miss, and the host input stands for the platform leaf that runs
(driver 1). It keeps Gradle's shapes: `OcxExec` mirrors `Exec`, `OcxLauncher` mirrors `JavaLauncher`,
`OcxService.exec` mirrors `ExecOperations.exec` (driver 3). o3 buys per-tool precision with a process per build
(drivers 1, 5); its precision becomes free once `ocx` reports a composition fingerprint (open question 2). o1 and
o4 fail driver 2. Both delegated options carry the same 8.14 configuration-cache risk, which S-312 retires.
Grafted from the others: the cache lens's clean child environment, `--lazy-mode never`, `--no-consent` and the
"unknown setting is an input" rule; the delegate lens's `lock --check` verify task, strict-decode failure split and
cancellation ladder; the author lens's `Exec`-parity names and the `capture` value source.

### Consequences

**Positive:**
- A second run is `UP-TO-DATE`, a relocated checkout with a relocated `OCX_HOME` on the same OS and architecture is
  `FROM-CACHE`, and the configuration cache survives a lock edit and an ambient `OCX_*` change, because nothing
  reads the lock or the ambient settings at configuration time.
- The plugin holds no composition, path or reference logic beyond the named shape checks and defaults of the
  deviation list.

**Negative:**
- Any edit to `ocx.toml` or `ocx.lock` reruns every project-mode tool task once.
- Cache entries are per OS and architecture unless the author declares the tool host-independent.
- Every tool run costs one extra `ocx` process; tools under `--clean` lack `HOME` and the system `PATH` until the
  author passes them.
- No executable path for third-party plugins in this release.

**Risks:**
- Patch companions and managed configuration resolve live from rolling tags and are in no key (`ocx exec --help`:
  "patch companions and managed configuration still resolve live"), so a tool's environment can change under an
  unchanged key: a wrong `UP-TO-DATE` or `FROM-CACHE`. Mitigation: the content of the file `OCX_PATCH_SNAPSHOT`
  names is an input; the docs require `ocx patch freeze` plus `OCX_PATCH_SNAPSHOT` for cacheable tool tasks; U2.
- Another `ocx` release under the same contract versions may compose differently, and the binary is in no key.
  Mitigation: the plugin's own version keys through the task classloader; U2's fingerprint covers composition.
- The library's stream overload (ADR 0001 C-128 to C-130) is specified, not built. Mitigation: R1 lands it first.
- Gradle may not interrupt a task thread on build cancellation, and `OcxService.close()` runs only after the
  blocked task ends, so it cannot help. Mitigation: the R1 spike decides; without an interrupt, a cancelled build
  can leave the tool running, named in C-322.
- A tool task in another project that Gradle snapshots before a root `ocxLock` of the same invocation keys on the
  old lock. Mitigation: the docs say to run `./gradlew ocxLock` on its own; CI never relocks, `ocxVerify` fails instead.

**Confirmation:** S-301 to S-331 pass in the TestKit matrix on Linux, macOS and Windows.
Reversibility: one-way for the plugin id, DSL names and task and service signatures; two-way for the key
composition, which only costs one cache invalidation to change.

## Sub-choices

| Axis | Chosen | Alternatives | Why |
|---|---|---|---|
| Plugin ids | one project plugin `sh.ocx` | plus a settings plugin `sh.ocx.settings` | mandate names one id; a settings plugin is additive later |
| Binary source knobs | Gradle properties `sh.ocx.binary`, `sh.ocx.download`, and seven `sh.ocx.download.*` twins of the installer inputs (version, channel, minVersion, distUrl, mirrorUrl, caBundle, force); the property wins over the `OCX_INSTALL_*` variable of the daemon, a blank property is unset | DSL block in settings; the variables alone | build-wide parameters make every `registerIfAbsent` identical; the channel and the minimum version have no variable; one `gradlePropertiesPrefixedBy` provider carries the seven, because a map entry from an absent provider makes the whole map absent |
| Gradle floor | 8.14.9, daemon on Java 17 or newer; raised in the first plugin release after Gradle 10.0.0 GA | lore default 8.11 | `layout.settingsDirectory` needs 8.13; mandate asks for the newest 8.x; Gradle 8 fixes end at 10.0.0 |
| Library scope | `api` dependency on `sh.ocx:ocx-sdk`, not shaded | `implementation` | `EnvName` and `PublicEnv` appear in the DSL (GRADLE-DEP-01) |
| Cross-OS cache hits | off: `os.name` and `os.arch` are launcher inputs; opt out with `hostIndependent` | shared across hosts | the host runs its own platform leaf; native tools differ (jq on Windows writes CRLF) |
| Ad-hoc pin | identifier must end `@sha256:` plus 64 hex, checked when `launcherForPackage` is called | verbatim plus `package inspect` | mandate asks for a digest pin; `rules_ocx` checks the same |
| Lock file | always `ocx.lock` beside `projectFile`, no property | an independent `lockFile` | `ocx` has no lock-path flag; a separate key file could key what `ocx` never reads |
| Child environment | `--clean` plus declared `environment` and `passEnvironment` names; a passed `PATH` appends | inherit the daemon's, like `Exec` | GRADLE-PLUG-09; an inherited variable is invisible to the key |
| Session secrets | refused in the DSL; `ocx` reads them from the inherited environment | `putSecret` | no secret in a key, a configuration-cache entry or a worker parameter |
| Setting classes | a transport table is `@Internal`; every other `OCX_*` value is an input | a short content list | an unknown name can only miss, never hit wrongly |
| Pull before a run | none; `ocxPull` warms the store on request | per-launcher pull | `ocx pull` writes into the project; a pull costs about 30 ms per tool |
| Failure split | strict decode of the held stdout head (at most 64 KiB) | execution records | records divert a user's audit sink and fail under a locked tier |
| `OcxExec` caching | `@DisableCachingByDefault`, opt in with `outputs.cacheIf` | a `cacheable` property | `Exec` parity; a generic tool may read undeclared files |
| Lifecycle tasks | `ocxVerify`, `ocxLock`, `ocxPull`, `ocxProvision` in the root project only | in every project | one relock per build, as Gradle's own `wrapper` task |
| Verify task | `ocxVerify` runs `ocx lock --check`, wired into `check` | not wired | offline and deterministic; a stale lock should fail CI |
| `OCX_HOME` | the user's store; a session value overrides it | a Gradle-private scratch home | one warm store for shell, IDE and CI |
| Configuration-time API | `ocx.capture { }` and `ocx.environment(launcher)`, one value source per part read | `ocx.exec { }` | `providers.exec` that never runs is the top Gradle 9 confusion |
| ocx binary version in the key | not keyed | key the handshake version | keying needs a process before fingerprinting; contract equality plus U2 cover it |

## Architectural deviations

- GRADLE-PLUG-23 (provision from `Plugin<Settings>`): the service is registered from the project plugin with
  build-wide parameters only; the once-registered TestKit case (S-302) still runs. Rejected: a second plugin id.
- GRADLE-PLUG-07 and -08 (injected `ExecOperations`): processes go through the library's spawn layer, which owns
  the spawn table, `.cmd` refusal and tree kill (SDK-SPAWN-01). Data still flows value source to task, never back.
- SDK-WRAP-01, reading heuristic: the ad-hoc digest-shape check; the transport-class table of `OCX_*` names; the
  `ocx.toml` and sibling `ocx.lock` conventions at the settings directory; the default executable taken from a
  single binding's name, which is an `ocx.toml` key and not a binary name; the Windows base pass set. Each has an
  exit in the design.
- Mandate "the digest is the task input": the digests enter the key through the bytes of `ocx.lock` plus the host,
  not as a selected field; per-tool digests wait for an `ocx` fingerprint (open question 2).
- Mandate "every supported Gradle line on the three operating systems": every 9.x minor runs on Linux; macOS and
  Windows run the floor 8.14.9 and the newest 9.9.4 only, because no OS-specific plugin path varies by Gradle minor.
- GRADLE-PLUG-11 and -12 pinned floor 8.11: raised to 8.14.9 for `layout.settingsDirectory` and the mandate.
- `Exec` parity: the tool starts from a clean environment, not the daemon's, and sees the `ocx`-owned
  `OCX_BINARY_PIN` and `__OCX_*` variables.
- Cross-project ordering: tool tasks outside the root project are not ordered after `:ocxLock`, because reaching
  another project's tasks breaks the isolated-projects direction (GRADLE-PLUG-27); the residual is in Risks.
- Simpler alternative rejected: o1's direct spawn, because it moves `ocx` composition into the plugin.

## Interface changes

Three surfaces appear, all new: the build-script DSL, the `sh.ocx.*` Gradle properties and the Java API for custom
tasks. None breaks a caller.

::::interface-change[Build-script DSL of sh.ocx]{#ic-dsl surface=gradle-dsl kind=added compat=compatible option=o2}
| Input | Output |
|---|---|
| `plugins { id("sh.ocx") }` in the root project | extension `ocx`, tasks `ocxVerify`, `ocxLock`, `ocxPull`, `ocxProvision`; no process |
| `plugins { id("sh.ocx") }` in another project | extension `ocx`; no lifecycle task |
| `ocx.launcherFor("jq")` | `Provider<OcxLauncher>` keyed on `ocx.toml`, `ocx.lock` and the host |
| `ocx.launcherForPackage("<id>@sha256:<hex>")` | `Provider<OcxLauncher>` keyed on the identifier and the host |

:::example[Run jq from a Kotlin build]{#ex-dsl-kotlin mode=pseudo shape=code}
```kotlin
import sh.ocx.gradle.OcxExec

plugins { id("sh.ocx") version "0.1.0" }
tasks.register<OcxExec>("pretty") {
    launcher = ocx.launcherFor("jq")
    args("-S", ".")
    standardInputFile = layout.projectDirectory.file("src/data.json")
    standardOutputFile = layout.buildDirectory.file("pretty.json")
}
```
:::
::::

::::interface-change[sh.ocx Gradle properties]{#ic-props surface=gradle-properties kind=added compat=compatible option=o2}
| Input | Output |
|---|---|
| `sh.ocx.binary=/opt/ocx/bin/ocx` | that binary is adopted before `OCX_BINARY_PIN` and `PATH` |
| `sh.ocx.download=true` | the service may download `ocx` when none is adopted |
| `sh.ocx.download.version=0.7.0` | the exact version a download fetches; discovery accepts only that version, as `OCX_INSTALL_VERSION` does; the channel words `latest` and `latest-next` fail with a setup error that names the property and points to `sh.ocx.download.channel`, because discovery refuses every candidate for a channel word |
| `sh.ocx.download.channel=next` | the channel a download follows when no version is set; read without regard to case; an unknown value fails with a setup error that names the property and `stable, next` |
| `sh.ocx.download.minVersion=0.7.0` | the lowest acceptable version of a download and of discovery; no variable names it |
| `sh.ocx.download.distUrl=https://…/dist.json` | the dist manifest of a download, as `OCX_INSTALL_DIST_URL` |
| `sh.ocx.download.mirrorUrl=https://mirror.example` | the mirror that serves the archives, as `OCX_INSTALL_MIRROR_URL` |
| `sh.ocx.download.caBundle=/etc/ssl/corp.pem` | PEM text or an absolute path that replaces the trust roots of a download, as `OCX_INSTALL_CA_BUNDLE`; a relative path fails with a setup error |
| `sh.ocx.download.force=true` | a fresh install even when the cache holds the same archive, as `OCX_INSTALL_FORCE`; `true` or `false`, anything else fails with a setup error |
| a key under `sh.ocx.download.` that is none of the seven | fails with a setup error that names the key and lists the allowed names, so a misspelling is never silently ignored |
| a CA bundle configured for this build (`sh.ocx.download.caBundle`, else `OCX_INSTALL_CA_BUNDLE`) and a binary from the plugin cache | the `ocx` child gets `OCX_EXTRA_CA_CERTS` set to that bundle, not to the bundle of the earlier download, unless the session or the environment of the daemon sets it; a build with neither hands over nothing; the value is no task input |

:::example[Allow a download in CI]{#ex-props mode=pseudo shape=cli}
```console
$ ./gradlew -Psh.ocx.download=true ocxProvision pretty
<downloads ocx once into the Gradle user home, checks sha256, then runs pretty>
```
:::
::::

Precedence: Gradle property, then the variable in the environment of the Gradle daemon, then the default. A blank property counts as unset and is never passed to a setter, because the library counts an empty setter value as set. The properties travel as one map parameter of the service and of the capture and environment value sources, so each set property is a configuration input. `sh.ocx.binary` and `sh.ocx.download` are not: the service holds them as lazy providers, so a changed value reuses the stored entry and takes effect at execution (a test observed both). The CA hand-off reaches the client only: `OCX_EXTRA_CA_CERTS` is a transport name, which the cache key never tracks. All seven properties are parsed wherever the plugin uses `ocx`, so a bad value fails every tool task, capture and environment report, also when `sh.ocx.download` is false (decided: fail fast). The value of every property is stripped once. The plugin cache belongs to the Gradle user home and is shared by every build that uses it: a build with `sh.ocx.download=true` chooses, through these properties and variables, the origin and the trust roots of what enters that cache, and a later build of any project adopts the first binary there, highest version first, that passes the version filter and the handshake, unless `sh.ocx.binary`, `OCX_BINARY_PIN` or `PATH` supplies an accepted one first. This adds no trust boundary: the properties are as trusted as the build script, and a build that must not adopt a shared binary names its own with `sh.ocx.binary`.

::::interface-change[Java API for custom tasks]{#ic-java surface=java-api kind=added compat=compatible option=o2}
| Type | Role |
|---|---|
| `OcxLauncher` | `@Nested` input, like `JavaLauncher` |
| `OcxService` | `exec(OcxLauncher, Action<? super OcxExecSpec>)`, reached by `@ServiceReference(OcxService.NAME)` |
| `OcxExec` | task type in the manner of `Exec` |

:::example[A custom task in Java]{#ex-java mode=pseudo shape=code}
```java
import sh.ocx.gradle.OcxLauncher;
import sh.ocx.gradle.OcxService;

@Nested public abstract Property<OcxLauncher> getTool();
@ServiceReference(OcxService.NAME) public abstract Property<OcxService> getOcxService();
@TaskAction void run() { getOcxService().get().exec(getTool().get(), spec -> spec.args("--version")); }
```
:::
::::

:::not-verified{#nv-1}
- No plugin code exists yet; every example is a sketch until rollout step R2, and S-305 compiles the guide snippets verbatim.
- Whether Gradle interrupts a task thread on build cancellation is undocumented; the R1 spike decides, S-322 pins it.
- The mapped launcher provider keeps the configuration cache on 8.14.9 and 9.9.4 when an ambient `OCX_*` changes, because the launcher value holds no ambient variable (design 2.3 says which getter reads what); S-312 proves it.
:::

## Non-Functional Requirements

| Axis | Impact of this decision |
|---|---|
| Scalability | Tasks and workers run tools in parallel; `ocx` serialises store writes itself; no plugin lock. |
| Availability | `--offline` reaches every `ocx` call; a warm store builds with no network. |
| Latency | No process at configuration; one extra `ocx` process (about 11 ms warm) per tool run; each `capture` part read costs its tool run on every build. |
| Security | No shell; `.cmd` and `.bat` refused by the library; secrets never in a key, an argv or a cache entry; sha256 enforced at execution; the download honours the JVM proxy settings. |
| Cost | Coarse invalidation: an `ocx.lock` edit reruns every project-mode tool task once; entries are per host by default. |
| Operability | Every failure names the `ocx` slug or the tool exit and one action line; `ocx` stderr at INFO. |

## Contracts

### 1. Applying the plugin

**C-301 Inert apply.** Applying `sh.ocx` with no `ocx` on `PATH` and `OCX_BINARY_PIN` naming a missing file,
`gradle help --configuration-cache` succeeds. In the root project the tasks `ocxVerify`, `ocxLock`, `ocxPull` and
`ocxProvision` are registered and not realised; other projects get none. No task exists per tool, and no process is
started during configuration.

**C-302 One service.** In a build of two subprojects that both apply `sh.ocx`, the service `sh.ocx` is registered
once per build, and its parameters come only from Gradle properties, `startParameter.isOffline()` and the Gradle
user home. The `--info` line `sh.ocx: using ocx <version> from <source>` appears exactly once. When the plugin is
loaded by two classloaders, configuration fails with a message naming the root `plugins` line of the docs.

**C-303 Floor.** The fixture builds pass on Gradle 8.14.9 with a Java 17 daemon. Resolving the plugin from a
`file://` repository with an 8.14.9 daemon on Java 11 fails at plugin resolution with a message naming Java 17.

### 2. Tool identity and caching

**C-304 Launcher key.** The input of an `OcxLauncher` is its mode, bindings, groups, pinned identifier, the
contents of `ocx.toml` and of the `ocx.lock` beside it (name-only paths, line endings normalised), the host's
`os.name` and `os.arch` unless `hostIndependent` is set, the content of the file `OCX_PATCH_SNAPSHOT` names, and
its result-class settings. No absolute path, binary location, `OCX_HOME` or transport setting is part of any task key.

**C-305 Invalidation.** A tool task is out of date after a change to `ocx.lock` bytes, an `[env]` entry of
`ocx.toml`, its groups, its bindings, the snapshot file's content, the host, or a result-class setting such as
`OCX_PATCHES`. It stays up to date after a change to `OCX_MIRRORS`, `OCX_HOME`, `sh.ocx.binary`, or CRLF instead of
LF in either file.

**C-306 Ad-hoc pin.** `launcherForPackage(id)` with an `id` that does not end in `@sha256:` and 64 lowercase hex
characters fails the configuration when it is called, with a message naming `id` and `ocx package inspect
--resolve`; no process starts.

**C-307 Up to date.** An `OcxExec` or a custom task with declared outputs is `UP-TO-DATE` on a second run with
unchanged inputs, and `FROM-CACHE` from a second checkout at another path with another `OCX_HOME` on the same OS and
architecture, sharing one local build cache, when caching is enabled for it.

**C-308 Exec caching is opt-in.** An `OcxExec` without `outputs.cacheIf` is never `FROM-CACHE`; with
`outputs.cacheIf { true }` it is.

**C-309 Configuration cache.** A second run reuses the configuration cache. After `ocx.lock` changes, and after an
ambient `OCX_*` value changes, the next run still reuses it and the tool task reruns, on 8.14.9 and 9.9.4.

### 3. Running a tool

**C-310 Argv.** A project-mode run starts `ocx` with `--format=json`, `--project=<ocx.toml>`, `--log-level=warn`,
`--color=never`, `--offline` exactly when Gradle runs offline, then `exec --pinned --clean --no-consent
--lazy-mode=never`, one `--group=<g>` per group, one `--env=<NAME>` per key of `environment` and per name of
`passEnvironment` other than `PATH`, `--env=PATH:list:<separator>=<daemon PATH>` when `PATH` is passed (the separator is `:`, or `;` on Windows, because the default list separator of `ocx` is a space), the bindings, `--` and
the command. An ad-hoc run uses `package exec --clean --lazy-mode=never`, the same `--env` tokens and the
identifier instead.

**C-311 Clean environment.** The tool sees the composed variables, the task's `environment` entries, the values of
its `passEnvironment` names, on Windows `SystemRoot` plus the base set `TEMP`, `TMP`, `PATHEXT`, `USERPROFILE` and
`ComSpec`, and the `ocx`-owned `OCX_BINARY_PIN` and `__OCX_*` variables. No other daemon variable is present.
A passed `PATH` is appended after the composed one; `PATH` in `environment` fails the configuration. Every
`environment` value reaches `ocx` through its process environment, never its argv; the passed `PATH` value is the
one value in argv.

**C-312 Failure split.** A non-zero exit is an `ocx` failure only when the whole stdout, at most 64 KiB, strictly
decodes as an error document of `exec` or `package exec` whose `exit_code` equals the exit. That raises
`OcxCommandException`, even with `ignoreExitValue`, and the document never reaches the task's stdout or its file.
Any other non-zero exit raises `OcxToolException` with the exit value, unless `ignoreExitValue` is set.

**C-313 Offline.** With Gradle `--offline` and a cold store, a tool task fails with `OcxCommandException` carrying
ocx exit 79 and a hint naming `ocxPull`. With a warm store and the registry stopped, the task succeeds.

**C-314 Binary source.** `sh.ocx.binary` wins over `OCX_BINARY_PIN`, which wins over `PATH`. With none and
`sh.ocx.download` unset, the first tool task fails at execution naming both properties. With download allowed,
`ocxProvision` downloads once into the Gradle user home through the JVM proxy settings; a second build downloads
nothing; a sha256 mismatch fails before any tool task runs; a proxy authentication failure names `sh.ocx.binary`
and `OCX_INSTALL_MIRROR_URL`.

**C-315 Version refusal.** With `sh.ocx.binary` naming ocx 0.6.8, every tool task fails before the tool starts,
and the message names the binary's source and the refused contract subject with its expected and found version.

**C-316 Session typing.** `ocx.session.put` accepts only an `EnvName`. A secret name, `OCX_BINARY_PIN`,
`OCX_PROJECT` or `OCX_NO_PROJECT` fails the configuration with a message naming the setting.

### 4. Action API and configuration time

**C-317 Service API.** A custom task with `@Nested Property<OcxLauncher>` and
`@ServiceReference(OcxService.NAME) Property<OcxService>` runs a tool through `exec` and receives its
`OcxExecResult`, from the task action and from a `noIsolation` worker, in Java, Kotlin and Groovy fixtures. An
`OcxExec` in a build that never applied `sh.ocx` fails with a message naming `sh.ocx`.

**C-318 Capture.** `ocx.capture { }` read at configuration runs its command once per build for each part read
(stdout, stderr, result). The configuration cache is reused while the parts read are unchanged, and invalidated
when one changes; a changed part not read, or a changed `OCX_AUTH_*` variable, keeps it. It never downloads the
`ocx` binary: with download allowed and no adopted binary it fails naming `ocxProvision`. `ocx` itself may install a
missing tool package during the run.

**C-319 Environment report.** `ocx.environment(launcher)` returns the `items` rows of `ocx env --pinned` in report
order with key, value, kind, separator and package, plus binary and entry-point names. A project `[env]` row and an
`--env` row have no package. It holds no flat map, no path field and no `integrations` in this release.

### 5. Lifecycle tasks

**C-320 Verify.** `ocxVerify` runs `ocx lock --check`. It is `UP-TO-DATE` while both files are unchanged, fails
with a hint naming `ocxLock` on exit 88 or `lock_missing`, is `NO-SOURCE` with no `ocx.toml`, and runs under `check`
when `lifecycle-base` is applied.

**C-321 No implicit writes.** `ocxLock`, `ocxPull` and `ocxProvision` are untracked, always run when requested, and
are a dependency of no task. A `build` that runs tool tasks leaves `ocx.lock` byte-identical with an unchanged mtime.

### 6. Failure, cancellation and evolution

**C-322 Cancellation.** Cancelling a build through the Tooling API while a tool runs behaves as the R1 spike
recorded. If Gradle interrupts the task thread, the build returns within 10 s with the default 5 s grace and the
tool's process is gone, on Linux and Windows. If it does not, the build returns when the tool exits or Gradle stops
the daemon, and a tool still running then is orphaned; the docs state that limitation.

**C-323 Hints.** An `OcxCommandException` carries exit code, detail slug (may be absent), category, command and
retryability. Its hint comes from the slug, else from the exit category; an unknown slug or code yields the
category hint. That no decision reads the error message is the SDK-ERR-01 grep gate, not a scenario.

**C-324 Public surface.** Only `sh.ocx.gradle` is public API; japicmp against the last release reports no
incompatible change; every DSL block takes `Action<T>`, no signature uses `Optional`, and no two overloads differ
only in a functional-interface type.

**C-325 Coverage.** The TestKit suite is green on the newest patch of every supported Gradle minor line on Linux,
on 8.14.9 and 9.9.4 on macOS and Windows, on each bound Temurin daemon JDK the Gradle line supports, and on the
bound Corretto.

## Scenarios

| ID | Given | When | Then | Contracts | Test |
|---|---|---|---|---|---|
| S-301 | `kts-basic`, no ocx reachable | `help --configuration-cache` | success, no per-tool task, no process | C-301 | `ApplyTest.applyIsInert` |
| S-302 | `kts-multi`, two subprojects | `build --info` | one `using ocx` line; lifecycle tasks only in the root | C-301, C-302 | `ApplyTest.serviceRegisteredOnce` |
| S-303 | `kts-multi`, plugin version declared in each subproject | `help` | configuration fails naming the root `plugins` line | C-302 | `ApplyTest.separateClassloaders` |
| S-304 | `kts-basic` on 8.14.9 and Temurin 11, file repo | `help` | resolution fails naming Java 17 | C-303 | `FloorTest.java11DaemonIsRefused` |
| S-305 | `kts-basic` and `groovy-basic`, the guide snippets verbatim | `pretty` twice | compiles; second `UP-TO-DATE` | C-307 | `CacheTest.secondRunIsUpToDate` |
| S-306 | two copies at other paths, other `OCX_HOME`, same host | `pretty` in A, then B | B is `FROM-CACHE` | C-304, C-307 | `CacheTest.relocatedCheckoutHitsCache` |
| S-307 | `kts-basic`, CRLF copy of `ocx.lock` | `pretty` | `FROM-CACHE` | C-304, C-305 | `CacheTest.lineEndingsDoNotMiss` |
| S-308 | `kts-basic` built once | edit lock, `[env]`, groups, `OCX_PATCHES`, snapshot content, `src/data.json` in turn | each reruns | C-305 | `CacheTest.declarationEditsRerun` |
| S-309 | `kts-basic` built once | change `OCX_MIRRORS`, `OCX_HOME`, binary | `UP-TO-DATE` | C-305 | `CacheTest.transportChangesStayUpToDate` |
| S-310 | an unpinned identifier | `help` | configuration fails naming the identifier | C-306 | `AdHocTest.unpinnedIdentifierIsRefused` |
| S-311 | `OcxExec` without `cacheIf`, cache dir shared | `pretty` in A, then B | B is not `FROM-CACHE` | C-308 | `CacheTest.execIsNotCacheableByDefault` |
| S-312 | `kts-basic` on 8.14.9 and 9.9.4 | `pretty --configuration-cache` four times; lock edited before the third, `OCX_PATCHES` before the fourth | reuse each time; rerun on the third and fourth | C-309 | `ConfigurationCacheTest.lockAndAmbientEditsKeepTheEntry` |
| S-313 | a recording fake `ocx` (Linux) | `pretty`, `prettyAdHoc`, a task passing `PATH` | argv equals C-310 | C-310 | `ArgvTest.projectAndPackageArgv` |
| S-314 | `jq -n 'env \| keys'` task, one `passEnvironment` name | run with an extra daemon variable | extra variable absent; keys minus `OCX_BINARY_PIN` and `__OCX_*` equal the declared set | C-311 | `EnvironmentTest.toolSeesOnlyDeclaredVariables` |
| S-315 | jq `halt_error(3)`; an unknown executable | run each | `OcxToolException` 3; `OcxCommandException` `command_not_found`, file clean | C-312 | `FailureTest.toolAndOcxFailuresDiffer` |
| S-316 | cold store; warm store, registry stopped | `pretty --offline` | 79 hint naming `ocxPull`; success | C-313 | `OfflineTest.offlineReachesOcx` |
| S-317 | binary sources in turn; https dist with a bad sha256; an authenticating proxy (Linux) | `pretty`, `ocxProvision` | precedence holds; one download through the proxy; mismatch fails first; bad proxy credentials name both knobs | C-314 | `ProvisionTest.binarySourceAndHash` |
| S-318 | `sh.ocx.binary` naming 0.6.8 | `pretty` | fails before the tool, names source, subject, expected and found | C-315 | `VersionTest.olderBinaryIsRefused` |
| S-319 | session puts a secret name, then `OCX_PROJECT` | `help` | configuration fails naming the setting | C-316 | `SessionTest.reservedNamesAreRefused` |
| S-320 | `FormatJson` in Java, Kotlin and Groovy, plus a worker variant | `formatJson` twice | success, then `UP-TO-DATE` | C-317, C-307 | `CustomTaskTest.launcherInCustomTask` |
| S-321 | `version = ocx.capture { }.standardOutput`, tool stderr differs per run | `help --configuration-cache` three times, `OCX_AUTH_*` changed before the third; then stdout changed | reuse, reuse, then a miss; download mode fails naming `ocxProvision` | C-318 | `CaptureTest.captureFingerprintsTheOutput` |
| S-322 | a sleeping tool | cancel through the Tooling API | the branch the R1 spike recorded holds | C-322 | `CancelTest.cancelKillsTheTool` |
| S-323 | `ocx.environment(launcher)` printed, `ocx.toml` with an `[env]` row | `printEnv` | rows in report order, the `[env]` row without package, no path field | C-319 | `EnvironmentReportTest.rowsAreVerbatim` |
| S-324 | stale lock; missing lock; no `ocx.toml` | `check` twice | fail 88 hint; `lock_missing` hint; `NO-SOURCE`; second run `UP-TO-DATE` when green | C-320 | `VerifyTest.lockCheckOutcomes` |
| S-325 | `kts-basic` with lock mtime recorded | `build`, then `ocxPull` | lock unchanged by `build`; `ocxPull` runs every time | C-321 | `LifecycleTest.buildNeverWritesTheLock` |
| S-326 | error documents with known and unknown slugs | the mapper runs | slug hint; category fallback | C-323 | `HintTableTest.slugThenCategory` |
| S-327 | the plugin jar | japicmp and the API shape test | no break; no `Optional`; `Action` blocks; every value-source result type overrides `equals` | C-324, C-318 | `ApiShapeTest.publicSurfaceRules` |
| S-328 | two launchers, one `hostIndependent` | inspect the launcher inputs | host input present, then absent | C-304 | `LauncherKeyTest.hostIsAnInputUnlessOptedOut` |
| S-329 | the `verify-deep` matrix | nightly run | every leg of C-325 green | C-325 | CI job `verify-deep` |
| S-330 | a fixture tool that runs `sh` by name (Linux registry) | run without, then with `passEnvironment("PATH")`; `environment("PATH", …)` | fails, then succeeds; configuration fails naming `passEnvironment` | C-311 | `EnvironmentTest.passedPathAppends` |
| S-331 | a convention plugin registers `OcxExec`, `sh.ocx` never applied | `pretty` | fails naming `sh.ocx` | C-317 | `ApplyTest.execWithoutPluginNamesIt` |

## Validation

- [ ] R1: the library lands L-1 to L-15 of the design, the stream overload of L-7 first (ADR 0001 C-128 to C-130);
  a Tooling API spike with a plain task and a sleeping child records whether Gradle interrupts the task thread on
  cancel, and that result fixes the branch C-322 asserts.
- [ ] R2: the plugin module lands apply, extension and service: S-301 to S-304 green on 8.14.9 and 9.9.4.
- [ ] R3: launcher, `OcxExec`, `OcxService` and failure mapping: S-305 to S-320, S-326, S-328, S-330 and S-331 green on Linux.
- [ ] R4: `capture`, `environment`, lifecycle tasks and cancellation: S-321 to S-325 green.
- [ ] R5: the deep matrix runs every scenario on Linux, macOS and Windows; S-327 joins `check`; S-329 is green.
- [ ] R6: the `--configuration-cache` legs on 8.14.9 and 9.9.4 are green; only then `compatibility { features { configurationCache = true } }`.
- [ ] R7: `help -Dorg.gradle.isolated-projects.diagnostics=true` on the fixtures reports no violation (GRADLE-PLUG-27).
- [ ] Rollback: the plugin module is unreleased; revert its commits; the library is unaffected.

## Open questions

- [NEEDS CLARIFICATION: Where does the streaming passthrough that `OcxExec` needs live, given that ADR 0001's `Ocx.exec` returns a buffered `Raw` capped at 64 MiB?] Recommended: an amendment to ADR 0001 that adds caller streams and a held stdout head to the generated runtime template — spawn belongs to the generated layer (SDK-GEN-01), so a hand-written second spawn path would break the family contract. Taken: ADR 0001's amendment of 2026-12-18 adds the stream overload (C-128 to C-130) and L-3's refusal getters (C-131); its `MINIMUM_OCX` was already `0.7.0`.
- [NEEDS CLARIFICATION: Should this run file the additive asks U1 to U4 of the design in `ocx-sh/ocx`, chiefly `path` on `EnvVars.binaries[]` and a path-free composition fingerprint on `inspect --resolve`?] Recommended: yes, as issues only — the first gives custom tasks an executable path, the second gives per-tool keys and live patch coverage without plugin logic, and none blocks this release.

## Links

- `design_gradle_plugin.md` — the working specification a builder implements from.
- `adr_0001_generated_java_layer.md` — the generated types the plugin calls.
- `../research/discover_gradle_precedent_ocx_cli.md` — `rules_ocx` precedent and gap G1.
- `../../../rules_ocx/README.md` — the Bazel sibling.

## Changelog

| Date | Author | Change |
|---|---|---|
| 2026-12-18 | architect run | Initial draft, synthesised from the author, cache and delegate proposals |
| 2026-12-18 | architect run | Design-review fixes: host key, sibling lock, `--clean` facts and `PATH` append, value equality and ambient-free value sources, cancellation limit, root-only lifecycle tasks, coverage contract; accepted |
| 2026-12-18 | architect run | Aligned with ADR 0001's amendment: the stream overload and refusal getters close open question 1; the argv INFO line is `GlobalOptions` plus `Args` rendering, never `Ocx.toString()`; L-1 names ADR 0002's `Found.getSource()` |
| 2026-12-18 | review fix | Amended the not-verified bullet on the launcher provider: the launcher value holds no ambient variable, and design 2.3 says which getter reads what |
| 2026-12-19 | setup-inputs run | The seven `sh.ocx.download.*` properties were added as twins of the installer variables, because the channel and the minimum version had no route and the owner asked for full coverage of the setup inputs. The CA bundle of a download now reaches the `ocx` child of a binary from the plugin cache, as the library hands it to the client of a downloaded one |
| 2026-12-19 | review fix | `sh.ocx.download.version` is an exact version only (channel words refused, because discovery refuses every candidate for one); a misspelled key under the prefix is refused; every value is stripped once; a bad value fails every task that uses `ocx`, also when the download is off; the hand-off bundle is the one configured for the current build; the shared plugin cache and its trust are stated |
