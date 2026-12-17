# Research: Rust SDK bootstrap run archaeology (ocx-sdk-rust and the sdkgen work behind it)

## Metadata

**Date:** 2026-12-18
**Domain:** ci-cd
**Triggered by:** pre-plan discussion for an unattended run that bootstraps the Java SDK; facts only, no recommendation
**Expires:** 2027-06-18

Sources: `R/` = `/home/mherwig/dev/ocx-sh/ocx-sdk-rust`, `O/` = `/home/mherwig/dev/ocx-sh/ocx`, `P/` = `/home/mherwig/dev/ocx-sh/ocx-sdk-python`. PR, review and issue text is paraphrased data. All times UTC unless a commit date is shown with its offset (+0100). Nothing was run, built or written outside this file.

## 1. Timeline

- Start. Repo bootstrap commit `ae6a48c` (2026-12-15 00:46 +0100, "add grim artifacts"); discussion ratified and handed to a loop `f771370` (12-15 01:27 +0100). The goal file was written 12-15 by `/hex-loop` (`R/.agents/goals/sdk-family-contract.md:3`). The discussion header says 60 settled positions, 13 questions asked, question budget of 10 lifted by the owner (`R/.agents/discussions/sdk-family-contract.md:3-5`); the goal file says "46 settled positions" (`goal:242`).
- Execution. The plan header is `State: done`, tier `xhigh`, updated 12-15 (`R/.agents/plans/plan_ocx_sdk_rust.md:3-10`). All eleven pipelines read `merged` (GATE, NET, BOOT, CI, SITE, LORE, GEN, IDIOM, INTEG, DOCS, FIN) in waves 1 to 4 (`plan:293-305`). Decisions D1-D22 are all dated 12-15 (`goal:81-194`).
- Cross-repo generator PR opened 12-15 04:28 ([ocx-sh/ocx#856](https://github.com/ocx-sh/ocx/pull/856)), merged 12-15 19:19 by the owner account (about 15 h). First retro entry 12-15 05:20.
- Rust PR opened 12-16 01:05 ([ocx-sh/ocx-sdk-rust#1](https://github.com/ocx-sh/ocx-sdk-rust/pull/1)), merged 12-16 08:22 (about 7 h open). Its commits were re-dated to 12-16 02:45 +0100 by finalize (six commits `git log`; PR commit list). Elapsed from first repo commit to PR open: about 25 h. No finer phase log exists: there is no per-phase timestamp in the goal file, plan, or `notes/` (empty dir).
- Review rounds. Three plan reviews exist (`R/.agents/reviews/review_plan_ocx_sdk_rust_{architect,pitfalls,spec}.md`) and drove D3 (`goal:97-108`). D8 names a "review call 1" of the generated layer, which led to generator changes on the open `ocx` branch (`goal:134-138`; the matching `ocx` commits are the five breaking `sdkgen` commits dated 12-15 07:10, e.g. `68f462f62`, `4d128fbdf`). The goal file allows 2 refinement (outer) rounds (`goal:215-221`). No file records how many outer cycles ran. The only countable cycles are the CI ones: five pushes to the PR head after the first (runs 01:05, 01:21, 01:28, 01:36, 01:44 cancelled, 01:45 green), all within 40 min.
- Longest visible phases: generator work in `ocx` (26 commits on `hex/sdkgen-additive-canary`, first goldens at 12-15 03:05, last commit 09:18, merge 19:19, so about 10 h of waiting after the last commit); the Rust execute phase (12-15 morning to 12-16 01:05); human merge wait of the Rust PR (7 h).
- End of run: PR #1 merged by the owner 12-16 08:22. After that the run is over; later work is human-directed (see 5).

## 2. What blocked or paused the run

| Blocker | Symptom | Resolution | Source |
|---|---|---|---|
| Index claim for `ocx/sdkgen` | `ocx.sh/ocx/sdkgen` did not resolve; no claim file in `ocx-sh/index`; sdkgen only shipped in release-mode `release.yml` | The grant "merge the index claim" was used: [ocx-sh/index#1824](https://github.com/ocx-sh/index/pull/1824) opened 12-15 04:17, merged 04:21 by the owner account | `R/.agents/research/discover_sdkgen_release.md` direct answer, section 4; goal:48 |
| Canary had no sdkgen package | sdkgen was published only on release, not canary; 0.7.0 not released | `ocx` PR 856 added the canary route (`79bc9648e`), `announce-sdkgen`, prune matrix, structural-test edits; cascade safety argued in the PR body (a canary tag writes only the rolling `0.7.0-canary` tag) | PR 856 body; research file section 2 |
| CI of PR 856 | `verify-basic` red 5 times, `Launcher Build` red 4 times (of 31 runs on the branch); cause: runners could not read lock version 4 | Commits "bootstrap ocx 0.6.8", "setup-ocx v1.4.1 fetches the Windows archive", Bazel equivalent (12-15 08:05-09:08); owner said "include the setup-ocx pin fix in #856" (D19, `goal:178-181`); would-be issue 9 recorded as done (`would-be-issues:176-178`) | gh run list for branch `hex/sdkgen-additive-canary` |
| 0.7.0 not released | pins point at a canary tag that the registry prunes (keeps newest 3) | Deferred: would-be issue 8 (`would-be-issues:166-174`) | goal:207 |
| Missing tools on runners | `verify-deep` red on all three OSes at 01:05: `error: no such command: nextest`; `verify-basic` red on test, lint, docs (docs: `docs:a11y` exit 1) | Fixed in the PR commits; PR ledger says no SDK source outside tests changed (PR 1 body, quality ledger) | runs 49689554233, 49689556117 |
| Windows-only faults | `verify-deep (windows-latest)` red three more times (01:21, 01:28, 01:36); log shows a toolchain trampoline warning and then test or script failures | Fixed in tests and scripts; green at 01:45; the CI fixes "had no separate review" (PR 1 body). Root causes per run were not extracted | runs 49692012570, 49693007417, 49694163069 |
| Windows interpreter name | `python3` absent on Windows | D14: one `PYTHON` task variable (`goal:159-160`) | goal |
| Secret gate | committed test TLS key blocked the gate | D7: generate certificates at test time; delete key and allowlist (`goal:129-133`) | goal |
| Gate-detector warnings | 71 warnings (61 on grim-rendered config, 10 on `.skip()` or `skipUnless`) cannot be dropped | D21: deferred to owner review; PR 1 body repeats it | goal:186-190 |
| Shared-cache permission refusal | contract C-021 refused group-writable `~/.cache` (mode 775) | D4, later refined in D10 (`goal:110-114,143-149`) | goal |
| Grim refused the rule as path source | relative `grim.requires` pointer | D6: `agent-config/sdk-family.md` copy plus `family:check` comparing the two (`goal:122-127`) | goal |
| Env var name | package metadata may not set an `OCX_*` variable | D5: `SDKGEN_CORPUS` (`goal:116-121`) | goal |
| Hex tooling | a step with only checks and no file change could not be recorded | retro entry (see 7) | `R/.agents/retro/inbox/20261215T052029Z-4cd41663.json` |

No evidence found for rate limits or for a secrets block during the run (see negative).

## 3. Deferred, unticked, would-be issues

Unticked criteria (`goal:26-42`):
- Docs site "built on the website template, integrated into the existing OCX site" (`goal:26`). The site was built (SITE merged, `plan:299`), but integration needed `/integrations/rust/` registered in `ocx-sh/website` and the Bunny zone and `BUNNY_STORAGE_KEY` (owner acts, `would-be-issues:204-214`).
- Three DONE-block-only criteria: PR merge-ready, CI green per job, deep verify passed. By design never ticked (`goal:222-226`). The PR ledger evidences the latter two partly (verify-basic green run 49695549082, verify-deep green run 49695553204).

Would-be issues (11, `goal:200-210`; full text `would-be-issues-sdk-family.md`). Reason in each case: no grant for the target repo or opening issues was given (D2, `goal:88-95`; Autonomy forbids opening issues, `goal:49`).
1. grimoire-lore: publish the sdk-family bundle. Done later by the human ([ocx-sh/grimoire-lore#45](https://github.com/ocx-sh/grimoire-lore/pull/45), 12-17 21:08 to 21:12).
2. conventions: track ocx-sdk-rust in the fleet.
3. conventions: install a headless browser before the docs gate (run works around it in `site/a11y/run.sh`).
4. website: claim `/integrations/rust/` and fix five accessibility defects (the run carries `site/patches/@ocx-sh__theme.patch`). Claim done later: [ocx-sh/website#63](https://github.com/ocx-sh/website/pull/63) 12-16 10:24 to 10:39; theme 0.8.0 release [ocx-sh/website#65](https://github.com/ocx-sh/website/pull/65) 12-17.
5. ocx: Rust integration page (draft at `R/.agents/drafts/ocx-website-integration-rust.mdx`). Status not checked.
6. index: claim cargo-semver-checks and cargo-shear. A search of `ocx-sh/index` found no PR; status unverified.
7. ocx: three additive sdkgen follow-ups from ADR R4 (`ic-sdkgen-kept-required`, per-command `mutating` marker in `cli.json`, `ic-corpus-cases`). The entry says it does not understand two of the three names ("Unconfirmed").
8. ocx-sdk-rust: move pins from the canary to the released 0.7.0.
9. ocx: setup-action pin, done in PR 856.
10. conventions: keep the changelog declaration and carry SDK facts in release notes.
11. conventions: accept an accessibility gate in place of the Lighthouse budget in `baseline_check.py`. The repo carries an `echo` line naming Lighthouse to satisfy the check (`R/taskfile.yml:80`).

Owner acts listed (`would-be-issues:204-214`): create Bunny zone and secret, add `run-deep` label and `basic-gate` ruleset, first crates.io token publish and trusted-publisher registration, `dist.json` 0.7.0 row, merge PR, release ocx 0.7.0.

Open questions at goal level (`goal:76-77`): pedantic lint on generated code (measured; fixed in generator by `d5de615a2`), and where retry defaults live (family rule). Decisions D20 and D22 record plan wording amended to match code, and a vendored corpus kept against the plan.

## 4. Cross-repo acts

| Repo | Act | Granted or human | Evidence |
|---|---|---|---|
| ocx-sh/ocx | one branch and one PR carrying the sdkgen release work (26 commits), including setup pin fix | Granted by reading of "merge the release of sdkgen to ocx main" (D2); merged by the owner account | goal:48, goal:88-95; PR 856 |
| ocx-sh/index | claim `ocx/sdkgen` | Granted ("merge the index claim"); PR opened and merged 4 min later, both by the owner account | index#1824 |
| ocx-sh/conventions | fleet tracking, template fixes | Not granted; prepared as would-be issues 2, 3, 10, 11. Human later: [ocx-sh/conventions#42](https://github.com/ocx-sh/conventions/pull/42) (agentic/ home, 12-16 23:00) and [#43](https://github.com/ocx-sh/conventions/pull/43) (website action v0.8.0, 12-17) | would-be-issues |
| ocx-sh/website | nav claim and theme fixes | Not granted; human later: website#63, #64 (Bunny edge rule fix), #65 (theme 0.8.0) | gh pr list |
| ocx-sh/grimoire-lore | publish bundle | Not granted; human later: grimoire-lore#45 | gh pr view |
| Package index (other claims), lore bundles | cargo-semver-checks, cargo-shear | Not granted; unverified | would-be 6 |
| Release acts | dispatch ocx 0.7.0 release, crates.io publish | Out of grant ("dispatch documented release-grade workflows" covers this repo only) | goal:48 |

Note on authorship: every PR in the five repos was authored and merged under one account (`michael-herwig`), so the PR record alone does not separate agent-created from human-created PRs. Distinguishing signals used: the grant text, the would-be-issue list, and PR body wording ("AI assistance drafted the code").

`ocx` generator history in the window (git log paths `crates/ocx_sdkgen packaging/sdkgen sdkgen-publish.yml`, since 12-01): about 46 commits in total, of which about 15 are sdkgen-specific on 12-15 (03:05 to 07:10) and 2 on 12-17 (`ccb0ffbad`, `ed31c2162`). Generator PRs with "sdkgen" in the title: [#580](https://github.com/ocx-sh/ocx/pull/580) (Oct, original generator, 4 days open), [#856](https://github.com/ocx-sh/ocx/pull/856) (15 h open, 26 commits, six `claude` review comments, 5 red verify-basic), [#859](https://github.com/ocx-sh/ocx/pull/859) (12-17 14:16 to 19:02, 2 commits, two `claude` review comments, approved). Within the run itself: one PR (#856) plus the index claim. CI on #856 rejected the setup-ocx lock-version problem and a Launcher Build job (cause not extracted).

## 5. After the main feature commit

Merged PRs on `ocx-sdk-rust` after #1, all by the owner account:
- [#2](https://github.com/ocx-sh/ocx-sdk-rust/pull/2) 12-16 10:50, `be2aa0c`: pin deploy action to a website `main` SHA, because the v0.7.0 action's `nav.json` had no `/integrations/rust/` claim. The deploy run at the PR 1 merge had failed (run 49752644671).
- Side effect of #2: hand-editing a template-owned workflow made `baseline:check` fail on `lint`. `verify-basic` was red on #2 itself, on #3, and on three `main` pushes (runs 49779306883, 49926808281, 49929741682, 49932297475, 49934380402) until #4. #3's body says the red was expected.
- [#3](https://github.com/ocx-sh/ocx-sdk-rust/pull/3) 12-16 23:00, `e819c15`: move `agent-config/` to `agentic/rules/` to match the `ocx` layout.
- Direct-to-main commits (no PR): `6d3bd48` (`cargo doc` in `ci:lint`, drop a broken doc link; found by CI or review, cause not stated), `d11a272` (docs now install from crates.io and name ocx 0.7.0 as minimum, so the crate was published to crates.io after the merge), `d68109a` (date the 0.1.0 changelog). 12-17 00:22 to 00:42.
- [#4](https://github.com/ocx-sh/ocx-sdk-rust/pull/4) 12-17 13:08, `005894e`: conventions v0.3.7 to v0.3.8, restores the website action pin from the template (fixes the red `baseline:check`).
- [#5](https://github.com/ocx-sh/ocx-sdk-rust/pull/5) 12-17 19:49, `3c19e24`: 0.1.1. Adds `Ocx::without_env` and `with_stderr_handler` from [ocx-sh/ocx#859](https://github.com/ocx-sh/ocx/pull/859), found "while comparing with what `ocx-mirror` needs". First `verify-basic` red on `docs` (run 50142624268), then green; `f1f1900` raised the a11y contrast baseline for the two new outline links. Release run 50153549673 dispatched 12-17 20:45, green; tags `v0.1.0` and `v0.1.1` exist. The shared spawn corpus changed (a `null` caller value now means removal), so every SDK that takes the corpus must read it.
- [#6](https://github.com/ocx-sh/ocx-sdk-rust/pull/6) 12-17 21:32, `e43318c`: the SDK contract moved to the published `ocx-sdk-essentials` bundle; `lore/` and the `sdk-family` name were removed (the rule is now `.claude/rules/ocx-sdk.md`), `family_check.py` shrank.

What this shows about gaps (facts, from the above): deploy and docs-site integration were not finished by the run (needed website claim and Bunny setup); the template baseline was hand-edited; a rename to `agentic/` and the bundle publication followed within 2 days; first public surface lacked env removal and stderr access (found by a consumer, 0.1.1). `rust:semver` for 0.1.1 reported 208 checks passing (PR 5 body).

Python repo: no retro or run notes. Only `P/.agents/discussions/sdk-family-rebuild.md` (State active, updated 12-17, 163 lines) exists. It states the Rust SDK "shipped as the first SDK" and plans an unattended goal loop; it lists as non-goals a Java SDK, release or publish, and writing to conventions or grimoire-lore (paste-ready issues instead). `P/.agents/research/research_rust_sdk_reference_map.md` (346+ lines) maps the Rust SDK for the rebuild.

## 6. Autonomy and Rules (goal file)

Verbatim (`goal:44-49`):
- "Prompting: never — no question waits for a human; a doubt runs § Issue resolution."
- "Granted acts (authority: the pasted prompt): force-push with lease to "hex/sdk-family-contract"; create or update that branch's one PR; flip it draft → ready; dispatch documented release-grade workflows. Also granted: "allow to merge the release of sdkgen to ocx main and merge the index claim"."
- "Forbidden or narrowed acts: opening issues; changes to CI configuration that exists. The run stops and asks at: running the hex spine; git add and git commit; starting Workflow(hex-drive)."

Issue resolution (`goal:51-72`, paraphrase): every doubt goes to a sub-orchestrator for research; record question, research, decision; defer only when research yields no decision or the decision needs an act outside the grants (defer to an issue only when opening issues is granted, else a would-be-issues entry); a pre-existing failure that blocks done is in scope; out-of-scope findings become would-be entries; secrets never written to committed files, commits, PR text or comments, and security findings are recorded by reference only and reported in the DONE block.

Loop shape (`goal:212-227`): entry point is `/hex-plan` on the discussion; "Refinement rounds: 2", counting review-execute passes and failed repair cycles, past 2 the DONE block reports unmet criteria and stops; "/hex-loop commits nothing"; a box is ticked only between hex-mode runs and every tick is committed at once; DONE-block-only criteria are never ticked.

Rules (`goal:229-232`): "Run rules: None." Emphasis (`goal:234-238`): a stable, mature solution over a cheap, fast one; four repositories with `ocx-sdk-rust` as lead. Scope assumptions: "None" (`goal:249`).

Observed tension in the grants: "changes to CI configuration that exists" is forbidden, yet PR 856 edited `release.yml`, `prune.yml`, `basic-repo.yml` in `ocx` (a granted-by-reading act, D2). The run's own `.github/workflows/` were rendered from conventions v0.3.7.

## 7. Retro entries

One entry in `R/.agents/retro/inbox/20261215T052029Z-4cd41663.json`:
- kind `inconvenient`, scope `harness`, artifact `hex-execute`, severity unset: a step whose acceptance is checks only and needs no file change cannot be recorded; `hex worktree commit` refuses with "no path given" and `hex next` keeps returning the step as ready. Proposed change: allow `--allow-empty` or add a `hex step done`.

`retro/inbox/consumed/` and `rejected/` are empty; no retro report exists.

## negative

- No record of how many outer cycles ran against the limit of 2; no phase-level timing; no run log. `notes/` is empty.
- No evidence of rate limits, expired secrets, or tool-pin failures other than the setup-ocx lock-version issue (D19) and the missing nextest on runners.
- The goal's unticked docs criterion has no evidence line (the checkbox bodies carry the template stub "evidence: the commit, PR comment or artifact that satisfies it" for all ticked items too, e.g. `goal:8-9`). Ticked items therefore cite no evidence in the file.
- No GitHub release objects (`gh release list` empty), only tags `v0.1.0`, `v0.1.1`; the 0.1.0 publish has no workflow run (consistent with the owner-act "first crates.io token publish"). Not confirmed.
- No CI run showed a cargo-semver-checks or generator-check failure in the sampled runs.
- Root causes of the three Windows deep-verify failures and the `Launcher Build` failures were not extracted.
- No Python SDK run notes or retro.

Contradictions:
- Plan header `State: done` (`plan:3`) while the body still says `**Status:** Draft` (`plan:17`) and all 64 checkboxes are unticked; only the pipeline table says `merged`.
- Discussion says 60 settled positions; goal says 46.
- Goal ticks 13 of 14 content criteria, but the docs criterion stayed open while the site code merged.
- PR 1's ledger says "six signed commits"; the goal file's D8 and the finalize rewrite re-dated them 12-16 02:45 +0100, though PR commit dates show 01:45Z (same instant).
- Goal D1 says the plan covers this repo only and cross-repo work runs "in a worktree of that repository"; the `ocx` work is on a branch `hex/sdkgen-additive-canary` whose name matches a hex-owned prefix, not `hex/sdk-family-contract`, the only force-push target granted in `goal:48`.

## leads

- What did the 5 red `verify-basic` and 4 red `Launcher Build` runs on `ocx` PR 856 say in detail, and how many were the bootstrap-pin issue only?
- Which of would-be issues 2, 3, 5, 6, 7, 10, 11 were later acted on (conventions, ocx, index)?
- What happened at the 12-17 00:22 direct pushes `6d3bd48`, `d11a272`: was the crates.io 0.1.0 publish done by the owner, and how?
- What did the Windows deep-verify failures in runs 49692012570, 49693007417, 49694163069 fail on, and would the local `wintest` path in global instructions have caught them?
- Did the owner decide the 71 gate-detector warnings (D21)?
- What does the Python rebuild discussion expect from the Rust run (cheaper or faster second pass)?
