# Program plan: Bootstrap the JVM SDK and Gradle plugin for ocx 0.7.0

- Date: 2026-12-18
- Mandate: [java-sdk-bootstrap.md](../discussions/java-sdk-bootstrap.md), ratified 2026-12-18, landing `→ loop`.
- Tier: xhigh. Each track plan carries its own Status block.
- Landing: every track lands on `main` of `ocx-sh/ocx-sdk-java` by commit and push. Work in another
  repository lands there by pull request, merged once its CI is green.

## Objective

Deliver the 17 Requirements of the mandate. This file orders the work into tracks. A track is one
plan, one build and one review of at most two fix rounds. The closing review runs at most five
rounds and stops at the first round with no functional finding.

## Tracks

| Track | Title | Depends on | Record consumed | Wave | Plan |
|---|---|---|---|---|---|
| T1 | Foundation: conventions baseline, `ocx.toml` tool groups, Gradle build, quality gates, green `verify-basic` | — | mandate | 1 | `.agents/plans/plan_t1_foundation.md` |
| T2 | `sdkgen` Java backend in `ocx-sh/ocx`, built in a worktree of `../ocx` | — | `adr_0001_generated_java_layer.md` | 1 | `.agents/plans/plan_t2_sdkgen_java_backend.md` |
| T3 | Generated layer in this repository: committed output, decode and spawn conformance, regenerate-and-diff gate, then the `ocx-sh/ocx` pull request and the canary pin | T1, T2 | `adr_0001_generated_java_layer.md` | 2 | `.agents/plans/plan_t3_generated_layer.md` |
| T4 | Hand-written layer: session config, retry, provision; integration run per `ocx` binding; dependency gate and API-diff gate; Kotlin and Groovy consumer tests | T3 | `adr_0002_library_hand_layer.md` | 3 | `.agents/plans/plan_t4_hand_layer.md` |
| T5 | Gradle plugin `sh.ocx`: tool loading, exec-style and action-style APIs, configuration-time loading, incremental build, build cache, TestKit matrix | T4 | `adr_0003_gradle_plugin.md` | 4 | `.agents/plans/plan_t5_gradle_plugin.md` |
| T6 | Documentation site on the ocx theme: guides, tested examples, recordings | T4, T5 | the `docs-plan` output | 5 | `.agents/plans/plan_t6_docs_site.md` |
| T7 | Release pipeline for Maven Central and the Gradle Plugin Portal, release dry run, deep matrix on three systems | T4, T5 | the `jvm-release` runbook | 5 | `.agents/plans/plan_t7_release_pipeline.md` |
| T8 | Follow-ups in other repositories: `ocx-sh/website` claim, `ocx-sh/ocx` docs page, `ocx-sh/grimoire-lore` Java table, `ocx-sh/conventions` fleet entry | T4 | `discover_cross_repo_followups.md` | 4 | to write |
| T9 | Closing review over the whole repository, at most five rounds | T5, T6, T7, T8 | this file | 6 | to write |

## Progress

One line per track. A link is the evidence that the track is on `main` or merged.

- T1: on `main`.
- T2: merged in `ocx-sh/ocx` as [ocx-sh/ocx#867](https://github.com/ocx-sh/ocx/pull/867). Three later fixes are merged and pinned: the process-tree snapshot fix [ocx-sh/ocx#868](https://github.com/ocx-sh/ocx/pull/868), `Ocx.withWorkingDir` [ocx-sh/ocx#870](https://github.com/ocx-sh/ocx/pull/870) and the Windows process-tree fix [ocx-sh/ocx#871](https://github.com/ocx-sh/ocx/pull/871).
- T3: on `main` at [`e55d03b`](https://github.com/ocx-sh/ocx-sdk-java/commit/e55d03b). The generator package is `0.7.0-canary_20261218152107`, pinned in [`2a14a19`](https://github.com/ocx-sh/ocx-sdk-java/commit/2a14a19).
- T4: on `main` at [`15dd6ec`](https://github.com/ocx-sh/ocx-sdk-java/commit/15dd6ec), after two review rounds. The deep-tier repairs for macOS and Windows are on `main` at [`1abbf33`](https://github.com/ocx-sh/ocx-sdk-java/commit/1abbf33).
- T5: on `main` at [`168414e`](https://github.com/ocx-sh/ocx-sdk-java/commit/168414e), after two review rounds. Its review record is in `plan_t5_gradle_plugin.md`.
- T6: on `main` at [`7e9b9d5`](https://github.com/ocx-sh/ocx-sdk-java/commit/7e9b9d5). The fixes of its two review rounds are on `main` at [`8eea136`](https://github.com/ocx-sh/ocx-sdk-java/commit/8eea136).
- T7: on `main` at [`846063f`](https://github.com/ocx-sh/ocx-sdk-java/commit/846063f). The fixes of its two review rounds are on `main` at [`9cc49b2`](https://github.com/ocx-sh/ocx-sdk-java/commit/9cc49b2) and [`1128429`](https://github.com/ocx-sh/ocx-sdk-java/commit/1128429). The run of `release.yml` itself is left to the owner.
- T8: merged are [ocx-sh/website#66](https://github.com/ocx-sh/website/pull/66), [ocx-sh/conventions#44](https://github.com/ocx-sh/conventions/pull/44), [ocx-sh/grimoire-lore#47](https://github.com/ocx-sh/grimoire-lore/pull/47) and the docs page [ocx-sh/ocx#869](https://github.com/ocx-sh/ocx/pull/869). The page gives the build-from-source command; it needs the published coordinate after the first release. The site deploy stays red until a website release carries the claim commit and the baseline pins it.
- T9: the closing review runs over the whole tree. Its record is the section `## Closing review` at the end of this file.

## Requirement coverage

| Requirement | Tracks |
|---|---|
| 1 SDK for `ocx` 0.7.0, older refused | T3, T4 |
| 2 Conventions baseline and sibling stack | T1 |
| 3 Grim artifacts committed | done, commit `0d61a59` |
| 4 `ocx` loads the binary under test, one run per binding | T1, T4 |
| 5 `sdkgen` Java backend, merged, layer from the published package | T2, T3 |
| 6 Rust-SDK parity | T3, T4 |
| 7 Eleven family clauses with their checks | T3, T4 |
| 8 Java, Kotlin and Groovy callers | T4 |
| 9 Gradle plugin, incremental builds and build cache | T5 |
| 10 Established Gradle patterns | T5 |
| 11 Documentation site | T6 |
| 12 CI green, release dry run | T1, T7 |
| 13 Follow-ups merged | T8 |
| 14 Lands on `main` unattended | every track |
| 15 Java and Gradle version coverage | T1, T5, T7 |
| 16 Usage guides with tested examples and recordings | T6 |
| 17 Release pipeline ready for credentials | T7 |

## Rules for every track

- The design records are the three ADRs named in the table. A track builds what its ADR decides and
  reopens nothing the mandate settled.
- T2 and T3 iterate together. The backend is proven by compiling its output and running the
  conformance tests in this repository. The `ocx-sh/ocx` pull request opens only after that proof is
  green on a local generator build.
- The `ocx-sh/website` claim of T8 merges before T6 wires the site deploy.
- A track never publishes, releases or tags. The canary that `ocx` CI publishes after a merge is the
  one exception.
- An act only the owner can perform is recorded as `blocked: <act>` in the track's handoff. The track
  finishes everything else.
- A track's feature branch starts from a parentless commit that holds the tree of `main`
  (`git commit-tree main^{tree}`). The hex spine reads the `Hex-Step:` trailers of the whole branch
  history, and every track plan numbers its steps `wave`, `P1.1`, and so on, so a branch cut from
  `main` shows the steps of an earlier track as done. The track lands with
  `git rebase --rebase-merges --onto main <that commit> <feature branch>` and a fast-forward of `main`.

## Owner-only acts known today

- A release of `ocx-sh/website` that carries the claim commit of [ocx-sh/website#66](https://github.com/ocx-sh/website/pull/66), and a tag of `ocx-sh/conventions` that pins it. Until then the deploy action is pinned at that commit itself, and the baseline of this repository is pinned at the untagged commit of [ocx-sh/conventions#45](https://github.com/ocx-sh/conventions/pull/45). `task copier:update` moves both back to tags.
- The `run-deep` label and the `basic-gate` ruleset on this repository.
- The Maven Central namespace `sh.ocx`, the signing key and the Plugin Portal key.
- The release of `ocx` 0.7.0 and any tag in `ocx-sh/website` or `ocx-sh/conventions`.

## Closing review

Each round reviews the whole tree with nine seats and one verifier per seat. The loop ends at the first round with no confirmed finding of kind functional or security, after five rounds at most.

- Round 1, on [`1128429`](https://github.com/ocx-sh/ocx-sdk-java/commit/1128429): 29 findings, 26 confirmed, 5 of them functional, none security. The functional ones: the version pins outside `gradle.properties` were never bumped, the steps after a release left dependency verification red, a run through `OcxService.exec` used the directory Gradle was started in, and every functional test failed on a Windows host before its first build. The fixes are on `main` at [`4a9ad8a`](https://github.com/ocx-sh/ocx-sdk-java/commit/4a9ad8a).
- The host fixes of the tests for macOS and Windows are on `main` at [`aa84521`](https://github.com/ocx-sh/ocx-sdk-java/commit/aa84521). They change tests and one task line. The three hosts are green in [run 50361730235](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50361730235).
- Round 2, on [`aa84521`](https://github.com/ocx-sh/ocx-sdk-java/commit/aa84521): 14 findings, 12 confirmed, 2 of them functional, none security. A configuration-time capture still used the directory Gradle was started in, and that is fixed. The second one stays as it is: the handshake of a client runs under the client's own limits, so a stdout cap below the size of the version document fails the first command. The Rust SDK behaves the same, so a change belongs to the generator for the whole family and is the owner's decision. The page on streaming says it, a test pins it, and the design record of the generated layer holds the paragraph.

- The fixes of round 2 are the commits [`673c7e5`](https://github.com/ocx-sh/ocx-sdk-java/commit/673c7e5), [`01608a0`](https://github.com/ocx-sh/ocx-sdk-java/commit/01608a0) and [`8a29f0a`](https://github.com/ocx-sh/ocx-sdk-java/commit/8a29f0a).
- Round 3, on [`aa9e5e0`](https://github.com/ocx-sh/ocx-sdk-java/commit/aa9e5e0): 7 findings, 6 confirmed, none functional and none security, so the loop ends here. The six are one contract finding, one docs finding and four nits. The matrix check now requires a Linux deep row for every Gradle line, and `Session.withVar` and `withSecret` refuse a null. The fixes are the commit [`e016721`](https://github.com/ocx-sh/ocx-sdk-java/commit/e016721). It also makes `ProjectDirTest` compare real paths: that test failed on macOS and Windows in [run 50373130009](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50373130009).
- The site deploy: [#3](https://github.com/ocx-sh/ocx-sdk-java/pull/3) pinned the deploy action by hand at the website commit that holds the claim, and the deploy passed in [run 50378268934](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50378268934). The file is template-owned, so `baseline:check` failed. [ocx-sh/conventions#45](https://github.com/ocx-sh/conventions/pull/45) puts the same pin into the template, and `copier:update` with `--vcs-ref` moves this repository to that commit. The workflows therefore pin the setup action at an untagged conventions commit with the comment `v0`, and `release.yml` follows, because a test compares its pins with the verify workflows.

## Owner feedback

The owner read the published site on 2026-12-18 and sent eleven remarks. This section records what each one became. The work landed as one chunk after the closing review.

- One language switch. Eleven pages are MDX and show an example once, in a tab group with the sync key `lang` and the labels Java, Kotlin, Groovy. `doc_facts.py tabs` holds the key and the labels.
- Indented fences. `doc_examples_jvm.py --verbatim` removes the common indent of a source region and fails on a fence that keeps one. The theme gained the same step for every site in [ocx-sh/website#67](https://github.com/ocx-sh/website/pull/67).
- Groovy colours. An injection grammar colours call and type names. It lives in `site/src/groovy-injection.mjs` until a theme release carries the one of [ocx-sh/website#67](https://github.com/ocx-sh/website/pull/67).
- The `groups` comment. The snippet says that a group is a table of `ocx.toml`, and that a named group does not add the top-level tools.
- Recordings. The library quickstart recording is removed. The cache recording starts collapsed on the cache concept page. A collapsed player loads on click, so no page needs a script cap any more.
- Caching. `docs/concepts/plugin-cache.mdx` states what enters the key, where the tool comes from, what a remote cache carries and how strict the model is. `ChainTest` proves the chain of two tasks and the miss after a lock edit for another tool.
- Task names. `ocxLock` stays: Gradle has no separator inside a task name.
- The project file. `OcxToolSpec.projectFile` gives one launcher its own `ocx.toml`. The pages show the default, the override and the missing walk up.
- The API reference. A doclet under `tools/apidoc` writes the public API of both modules as data under `site/api-data`, and `api:check` regenerates and compares it. The site renders 502 API pages in its own layout. Generated API pages carry no page budget, and Lighthouse audits the four categories on a sample. The decision record is `.agents/adrs/design_api_reference.md`.
- Provisioning options. The code had every option. `docs/library/provide-ocx.mdx` now lists them in one table, and `doc_facts.py knobs` fails when the table and the vendored knob list differ.
- Family rules. [ocx-sh/grimoire-lore#48](https://github.com/ocx-sh/grimoire-lore/pull/48) added the docs rules `SDK-DOC-01` to `SDK-DOC-09` and the section "Keep this rule current". [ocx-sh/grimoire-lore#49](https://github.com/ocx-sh/grimoire-lore/pull/49) corrected its update command. [ocx-sh/grimoire-lore#50](https://github.com/ocx-sh/grimoire-lore/pull/50) added `SDK-DOC-10` and `SDK-DOC-11` from the review of this chunk: a docs task installs the site it imports, and a guide page keeps 200 bytes under its HTML budget. The entries are at `ocx-sdk` 0.1.3 and `ocx-sdk-reference` 0.1.2.

Review, two rounds at most:

- Round 1, on [`5cde634`](https://github.com/ocx-sh/ocx-sdk-java/commit/5cde634): 19 findings, 18 confirmed, 6 of them functional, none security. Three of the six were one defect: `docs:sources` ran the site's node tests before any install. The others: two gate-proof cases needed the same install, and the lock hints named only `ocxLock`. The fixes are [`f093f6a`](https://github.com/ocx-sh/ocx-sdk-java/commit/f093f6a), [`959ae2f`](https://github.com/ocx-sh/ocx-sdk-java/commit/959ae2f), [`f36548e`](https://github.com/ocx-sh/ocx-sdk-java/commit/f36548e) and [`56186be`](https://github.com/ocx-sh/ocx-sdk-java/commit/56186be).
- Round 2, on the fix diff: 3 findings, 2 confirmed, none functional and none security, so the loop ends. Both were one stale sentence each.
- The gate after the fixes failed by one byte on the HTML budget of the cache page. [`f81707e`](https://github.com/ocx-sh/ocx-sdk-java/commit/f81707e) tightened the prose of four pages, and no budget changed.
- On [`f81707e`](https://github.com/ocx-sh/ocx-sdk-java/commit/f81707e): [verify-basic 50416251969](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50416251969) and the [site deploy 50416252027](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50416252027) passed.
- The deep tier on that commit failed on Windows in `gates:prove`: a round-1 fix put `platforms: [linux]` on the call of `docs:install`, and Task ignores the filter on a call. [`1851689`](https://github.com/ocx-sh/ocx-sdk-java/commit/1851689) moved the filter to a helper task, and a script test now fails on a filtered task call.
- On [`1851689`](https://github.com/ocx-sh/ocx-sdk-java/commit/1851689): [verify-basic 50422406765](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50422406765) and [verify-deep 50422409413](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50422409413) passed on Linux, macOS and Windows.

Left open:

- The docs example test writes to the real cache on macOS. A fix moves `HOME` for every `ocx` child and cannot be tested from Linux.
- Closed on 2026-12-19, see the next section: the plugin had no Gradle property for the mirror, the dist URL or the CA bundle.
- The API sidebar holds two links. Nine pushed six guide pages over a budget.
- Owner review: `build-logic/src/main/kotlin/ocx.api-data.gradle.kts`, the plugin line in both module build files, `taskfile.yml` and the two taskfiles.


### Installer and setup inputs

The owner asked on 2026-12-19 why `ProvisionOptions` has no `withManagedConfig`. A second message asked for a complete view of what install and setup evaluate.

- The answer. Provision only gets a binary and never runs `ocx self setup` (SDK-PROV-01, SDK-SURF-01). The setup inputs are arguments of `Ocx.selfSetup` and `Ocx.configSetup`, and the run-time inputs are session variables. No page showed that map.
- One page. `docs/reference/setup-inputs.md` lists every input of the installer, of `ocx self setup` and of `ocx config setup`, each with its route in the library and in the plugin. `doc_facts.py knobs` holds it to the two knob files and to the setters of `ProvisionOptions`, `SelfSetupArgs` and `ConfigSetupArgs`. It holds the plugin properties in both directions.
- Plugin properties. The seven `sh.ocx.download.*` Gradle properties are twins of the installer variables. A binary from the plugin cache gets the CA bundle of the build as `OCX_EXTRA_CA_CERTS`. ADR 0003 records the change.
- Family rule. [ocx-sh/grimoire-lore#51](https://github.com/ocx-sh/grimoire-lore/pull/51) rewrote `SDK-DOC-08`: one page carries a row per input of every class and per setup argument, each with its SDK route. `ocx-sdk-reference` is at 0.1.3.

Review, two rounds at most:

- Round 1, on the two lanes: 23 findings, 22 confirmed, 5 of them functional, 1 tagged security. Three of the five were one defect: the version property took `latest`, which makes discovery refuse every binary. The other two were wrong statements about an empty managed config value and about the hand-off. The fix pass found one more defect by its own test: a changed download property kept a stale configuration cache entry, so the properties are now read eagerly. The fix is [`79d992e`](https://github.com/ocx-sh/ocx-sdk-java/commit/79d992e).
- The security finding changed no code. A checked-in `gradle.properties` can choose the download origin and the CA bundle for the plugin cache that builds share. A build already runs code as the user and can write that cache, so the properties add no trust boundary. `docs/reference/plugin.md` and ADR 0003 state it.
- Round 2, on the fix diff: 10 findings, 8 confirmed, none functional and none security, so the loop ends. Two tests settled the one unclear finding: a changed `sh.ocx.binary` or `sh.ocx.download` applies on a reused configuration cache entry. The fix is [`0464c66`](https://github.com/ocx-sh/ocx-sdk-java/commit/0464c66).
- The full gate passed on the tree of [`0464c66`](https://github.com/ocx-sh/ocx-sdk-java/commit/0464c66), with 73 Lighthouse pages audited fresh. The merge is [`819cff6`](https://github.com/ocx-sh/ocx-sdk-java/commit/819cff6).
- On [`819cff6`](https://github.com/ocx-sh/ocx-sdk-java/commit/819cff6): [verify-basic 50471535948](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50471535948) and the [site deploy 50471535934](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50471535934) passed. [verify-deep 50471543304](https://github.com/ocx-sh/ocx-sdk-java/actions/runs/50471543304) passed on Linux, macOS and Windows.
Left open:

- `ProvisionOptions.withManagedConfig` is not added. It would change SDK-SURF-01 for all three SDKs, and a managed config must also apply to an adopted binary. The owner decides.
- `DownloadSettings.handoff` repeats the rule of `Resolved.caHandoff()`, because the library has no public hook for a discovered cache entry.
- The hand-off functional tests run on Linux only, and no test downloads through an inline PEM `caBundle`.
- The exit codes 81 and 64 on the page were checked against the help text and an older `ocx` source, not the pinned binary.
- Owner review: `OcxService.Parameters.getDownloadSettings` and the amendment of ADR 0003.
