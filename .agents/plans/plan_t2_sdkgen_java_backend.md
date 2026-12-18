# Plan: T2 The sdkgen Java backend in ocx-sh/ocx

## Status

- State:   plan-approved
- Tier:    xhigh
- Tier-grammar: 5
- Updated: 2026-12-18
- Next:    orchestrator workflow in /home/mherwig/dev/ocx-sh/ocx/.agents/worktrees/sdkgen-java
- Program: .agents/plans/program_java_sdk_bootstrap.md · Track: T2

---

## Overview

**Status:** Draft
**Author:** hex-plan planning worker
**Date:** 2026-12-18
**Issue/Ticket:** N/A (track T2 of the program plan)
**Related PRD:** N/A
**Related ADR:** [adr_0001_generated_java_layer.md](../adrs/adr_0001_generated_java_layer.md), Accepted. Its decisions, contracts C-101 to C-127 and scenarios S-101 to S-136 are final. This plan reopens nothing.
**Related Spec:** [design_generated_java_layer.md](../adrs/design_generated_java_layer.md), the working specification. Sections 12 (changes inside `ocx`), 13 and 14 are the backbone of this plan.

Scope: the work happens in another repository. The worktree is `/home/mherwig/dev/ocx-sh/ocx/.agents/worktrees/sdkgen-java` (called WT below), on branch `feat/sdkgen-java-backend`, cut from `origin/main`. The crate is `WT/crates/ocx_sdkgen` (called SG below). This file is only the record. It lives here so the program plan can point at it. The orchestrator drives the steps with its own workflow in WT, not with hex worktrees, and it alone pushes. Reversibility: one-way once the canary publishes (the output layout is a published interface of `ocx-sdkgen`); until then the branch is local and two-way.

## Objective

Add `--lang java` to `ocx-sdkgen`. The generator writes the Java layer of ADR 0001: three packages under `sh/ocx/sdk`, about 412 files, deterministic, with a byte-for-byte Java golden next to the Rust one, and every Rust byte unchanged. `ocx` CI has no JDK, so the proof inside `ocx` is the Rust test suite. The proof of compilability is a scratch compile with `javac --release 17 -Xlint:all -Werror` and doclint, run by this track against a JSpecify jar that is never committed.

Done means: three Conventional Commits on the branch (commits 1 to 3 of design section 12), `cargo test -p ocx_sdkgen` green with the Rust golden untouched, the scratch compile clean, the Java golden committed, and a review of at most two rounds applied. Commit 4 of section 12 (`MINIMUM_OCX`), the pull request and the merge are orchestrator acts after track T3's proof (external acts E1 to E4 below).

## Scope

### In Scope

- Design section 12.1 and 12.2: two behaviour-neutral commits (policy module, nested output paths).
- Design section 12.3: `Lang::Java`, `GenerateError::Backend`, `SG/src/java.rs` with its submodules under `SG/src/java/`, the 50 template files under `SG/templates/java/sh/ocx/sdk/`, the Java golden under `SG/tests/golden/java/`, the 19 tests of section 12.3, `crates/TEST_TARGET_MAP.toml`, `SG/README.md`, and the contract ADR row at `.claude/artifacts/adr_ocx_interface_contract.md:439`.
- The scratch compile of the whole generated tree and of the support templates (new contracts C-152 and C-153).
- A review of the branch diff and at most two fix rounds.

### Out of Scope

- Design section 12.4 (`MINIMUM_OCX` 0.7.0), the pull request, the merge and the canary: external acts E1 to E4, listed at the end of the steps. They wait for T3's proof.
- Everything inside `ocx-sh/ocx-sdk-java`: the committed output, the conformance and spawn tests, Error Prone, NullAway, japicmp, the Kotlin fixture (T3 and T4).
- The follow-ups of design 12.3 (the website page, the compat check of H1, corpus case `synthetic_duplicate_key`, the Rust `about` leak): separate pull requests.
- `CHANGELOG.md` of `ocx`: generated, never edited.

## Research

**Research artifact:** `.agents/research/discover_sdkgen_backend.md` and `.agents/research/discover_contract_corpus.md`, summarised in ADR 0001. No new research ran for this plan.

Facts from reading `WT/crates/ocx_sdkgen` that bind the steps:

1. `rust.rs` is one 2,715-line file. The contract policy a second backend needs sits private in it: `MINIMUM_OCX` (line 28), `OWNED_GLOBALS` (31), `SUCCESS_STATUSES` (34), `ERROR_ROOT` (1192), `Mode`, `is_passthrough` and `classify` (1220-1258), and the required-argument closure (1485).
2. `generate_sdk` writes `out.join(&file.path)` with no `create_dir_all` of the parent, and the golden test's `names()` lists one directory level. Both break on a nested output tree.
3. `Lang` has one value, `Rust`. `rust::generate` returns `Vec<GeneratedFile>`. `main.rs` takes `--lang` from clap's `ValueEnum`, so a new `Lang` value needs no change there.
4. `SG/BUILD.bazel` already covers the new files: `compile_data = glob(["templates/**"])` and `data = glob(["tests/golden/**"])` of the `ocx_sdkgen_test` target. No `BUILD.bazel` edit is needed.
5. The crate has 102 library tests today (`cargo test -p ocx_sdkgen --lib -- --list`). `crates/TEST_TARGET_MAP.toml` says `cases = 75` for `//crates/ocx_sdkgen:ocx_sdkgen_test`. The step that raises it reads the real count from a Bazel `test.log`.
6. A JDK is available through `ocx package exec ocx.sh/adoptium/temurin:25.0.5 -- javac` (checked: `javac 25.0.5.1`).

## Technical Approach

### Architecture Changes

```
SG/src/policy.rs            new in commit 1: contract policy shared by both backends
SG/src/lib.rs               commit 2: write_files with create_dir_all, recursive golden walk; commit 3: Lang::Java, GenerateError::Backend
SG/src/java.rs              commit 3: module root, driver (loads, splices, sorts), constants, shared helpers, top doc block (helper signatures and Java seam table)
SG/src/java/                one file per later builder, so stage S3 edits disjoint files
  tpl_json.rs  types.rs                      builder a: template table of json/** and types support; struct, enum, union emitters (builder b)
  tpl_root.rs  tpl_process.rs  tpl_client.rs template tables of builders c, d, f
  args.rs  client.rs  tables.rs              emitters of builders e and f
SG/templates/java/sh/ocx/sdk/**   50 template files (json 12, types 5, root 33)
SG/tests/golden/java/sh/ocx/sdk/**  412 files, compare only
```

Stages, each with the files it may edit (a step names its own subset):

| Stage | Who | Shape | May edit |
|---|---|---|---|
| S1 | one builder | serial, two commits | `SG/src/policy.rs`, `SG/src/rust.rs`, `SG/src/lib.rs` |
| S2 | one builder | serial, no commit | `SG/src/lib.rs`, `SG/src/java.rs`, every stub under `SG/src/java/`, scratch only otherwise |
| S3 | six builders a to f | parallel on disjoint files, nobody commits | the files each step lists, nothing else |
| S4 | one integrator | serial, commit 3 | anything under SG, `crates/TEST_TARGET_MAP.toml`, the contract ADR row |
| S5 | reviewers and one fixer | at most two rounds | what a finding names |

The shared scratch directory SCRATCH is `/tmp/sdkgen-java-scratch`, outside every repository. It holds the JSpecify jar, the compile helper, generated trees and per-builder cargo target directories. Nothing in it is committed.

### Key Decisions

| Decision | Rationale |
|----------|-----------|
| One pipeline P1, no contract wave. Stages are the order of its steps, and S3 is the only parallel stage (steps P1.9 to P1.14). | The orchestrator drives the steps itself. The expected-file set of the pipeline is only this record, because the work sits in another repository; every step names its own `ocx` paths. |
| Each S3 builder owns its own submodule file and its own template table file. `java.rs` is frozen at the end of S2 and S3 never edits it. | Disjoint files are what makes the parallel stage safe. A template table needs `include_str!` of a file that exists, so the table that lists a builder's templates belongs to that builder. |
| S2 writes a short doc block at the top of `java.rs` with two tables, in timeless wording: the Rust helper signatures, and the package-private Java members that cross template boundaries (the `Wire` and `Unknowns` API, the `Argv` methods and enums, the exception constructors, the `Limits` and `CancelToken` getters, the `Spawn`, `ChildEnvironment` and `Launcher` entry points, the `Root` constructor). | Builders b, c, d, e and f compile against each other's output only at S4. The table is the contract between them; the ownership map and the scratch commands stay out of the block, in `SCRATCH/seams.md`, because the block ships in commit 3. A builder that needs a different signature implements the table as written and records the mismatch in its report; S4 fixes it in the template that owns it. |
| Each S3 builder uses its own cargo target directory, `CARGO_TARGET_DIR=SCRATCH/target-<letter>`, and runs only `cargo test -p ocx_sdkgen --lib <filter>`. If the build fails in a file the builder does not own, it waits 60 seconds and retries, up to five times, then reports `blocked` naming the file. It never edits it. | All six share one working tree. A sibling's half-written Rust file can break another builder's compile. Builders write each Rust file in whole, compiling increments, and keep their submodule compiling at every save. |
| Whole-output tests (golden, header, three packages, determinism, package-info, `@Generated`, no inlined constants) are written in S4. Tests of one emitter are written by the builder who owns it, in the same file. | A whole-output test cannot be green until every emitter exists. An emitter test can. |
| The Java golden is written once, in S4, from the scratch tree that compiled clean. | The golden is a published interface, reviewed byte for byte without a JDK; it must never record a tree that does not compile. |
| T2 proves compilation, never behaviour. Builders a and d run the compile check only and write no scratch smoke programs. | The run-time rows of design section 13 belong to T3 (the track brief gives builder a only the standalone `javac --release 17` compile). A seam bug a smoke program would catch is caught by the S4 whole-tree compile or by T3's tests, and a fix then returns here as a `fixup!` commit. |
| `javac` is the compile check of this track: `--release 17 -Xlint:all -Werror -Xdoclint:all,-missing`. Error Prone and NullAway are T3's gate, not this track's. | Design section 14 R2 feeds those findings back through T3. A suppression in generated code is never the fix (design section 11). |
| Review-fix changes after commit 3 land as `fixup!` commits against the commit that owns the file. The orchestrator squashes them before the pull request (E2). | The commit subject is the changelog line (AGENTS.md). A review-fix subject would print in release notes. See open question 2. |
| Model class: standard for every stage. Escalate by counter only: one retry with the failure attached, then the next class. | The repository model policy. |

## Component Contracts

<!--
The ids C-101 to C-105 and the ocx-side halves of C-107, C-108, C-113, C-123 and C-125 are the ADR's, unchanged. Each body below is the ocx-side reading of that id, and adds clauses taken from design section 12.3 (marked there with `(design 12.3)`).
C-150 onward are this plan's own, because the ADR does not number a gate or a seam.
"Red" means: plant the named violation, run the command, see it fail, revert.
-->

Ids of ADR 0001, ocx side (each is tested in `ocx_sdkgen_test` and needs no JDK):

- **C-101** Output tree — `ocx-sdkgen --lang java --out D` writes only files `D/sh/ocx/sdk/**/*.java` in exactly three packages (`sh.ocx.sdk`, `sh.ocx.sdk.types`, `sh.ocx.sdk.json`), every file except `package-info.java` holding one top-level type whose name equals the file name and whose `package` line equals the directory, one `package-info.java` per package carrying `@org.jspecify.annotations.NullMarked`, no `module-info.java`, no new CLI option. (design 12.3) The marker line `    // sdkgen:commands` occurs exactly once in the `Ocx` template and never in output. Tests: `java_output_has_three_packages_and_one_type_per_file`, `java_package_info_marks_every_package_null_marked`, `the_ocx_marker_is_spliced_exactly_once`. Red: move one emitted type into the wrong directory (or delete one `package-info.java` row); the matching test fails.
- **C-102** Deterministic bytes — two runs write identical bytes; every file is ASCII with LF, ends with one newline, has no tab and no trailing whitespace; lines 1 to 3 are `// SPDX-License-Identifier: Apache-2.0`, `// Copyright 2026 The OCX Authors` and `// Code generated by ocx-sdkgen. DO NOT EDIT.`; (design 12.3) every template starts with the two licence lines; no string literal escapes a code point below U+0080 with `\u`. Tests: `java_two_runs_are_byte_identical`, `every_java_file_carries_the_generated_header`, `every_java_template_starts_with_the_licence_lines`, `java_string_literals_never_escape_ascii_with_u`, and the per-language golden test. Red: strip line 3 of one template; the header test fails.
- **C-103** Rust unchanged — through commit 3, `--lang rust` writes bytes identical to `tests/golden/rust`, and the recursive golden comparison passes for both languages. Tests: `the_sdk_written_to_disk_is_the_committed_golden` (per language) and the in-memory golden test of `rust.rs`. Red: change one moved constant in `policy.rs` (for example `MINIMUM_OCX`); both goldens fail; revert.
- **C-104** One classification — both backends call `policy::classify`; the Java return shape of each of the 78 commands equals the Rust one, counts 37 report, 10 outcome, 7 empty, 24 raw. Test: `java_and_rust_classify_every_command_alike`. Red: make the Java emitter classify a command by its own rule; the test names the command.
- **C-105** Name safety — no emitted identifier is a Java keyword or literal; no two emitted paths differ only by case; no public simple name occurs in two packages; a type name in the frozen reserved set gets the suffix `Type`; any collision left after the rules makes generation fail with `GenerateError::Backend` (design 12.3) and a non-zero exit. Tests: `java_names_avoid_keywords_and_reserved_types`, `java_generation_refuses_a_case_folded_duplicate`, `java_generation_refuses_a_name_shared_across_packages`. Red: remove `Object` from the reserved list; the first test fails.
- **C-107** Open enums, ocx half — every scalar enum is emitted as a `public final class` with UPPER_SNAKE constants of `EnumEntry.name`, `of`, `getValue`, `isKnown`; no enum has more than 2,000 entries; the reference graph between enum classes is acyclic. Test: `java_enum_budget_and_init_order_hold`. Red: a fixture enum of 2,001 entries and a fixture cycle are each refused.
- **C-108** Open unions, ocx half — every union is a `public abstract class`, not sealed, with a package-private constructor, one nested final class per tag plus `Unknown`; the emitted decoder reads `type` before any arm. Test: `a_java_union_decoder_reads_the_tag_first`. Red: emit the arm decode before the tag read; the test fails.
- **C-113** Arguments, ocx half — every command has one `<Words>Args` class (78 files, `AboutArgs` and `PatchFreezeArgs` included); required arguments are constructor parameters in contract order, each optional argument has one `withX` setter returning a new instance; each `Ocx` command method takes its `Args`, and a no-argument overload exists exactly when the class has no required argument. Test: `every_command_has_one_args_class`. Red: drop `AboutArgs`; the test names it.
- **C-123** Tables, ocx half — `Contract.isMutating`, `isPassthrough`, `isKnownCommand` rows equal the IR's sets, and `PublicEnv` lists the 57 public names. Test: `java_contract_tables_equal_the_ir`. Red: drop one mutating command from the emitted table; the test names it.
- **C-125** Gate-clean output, ocx half — (design 12.3, in place of the ADR's Error Prone, NullAway and Kotlin sentence, which T3 proves) Javadoc text renders inert (entities and `<code>` only); a nullable type puts the annotation before the simple name (`java.util.@Nullable List<String>`); every emitted class, each nested union arm included, carries `@Generated`, and no template class does; no `@SuppressWarnings` in any file. Tests: `javadoc_text_renders_inert`, `java_nullable_types_place_the_annotation_before_the_simple_name`, `every_emitted_class_carries_generated`, and the scratch compile of C-153. Red: leave `@Generated` off one union arm; the test names the line.

Contracts of this plan:

- **C-150** Stage file discipline — after S2 ends, `SCRATCH/s2-manifest.txt` lists the sha1 of every modified and untracked file of WT, and `SCRATCH/seams.md` holds the ownership map (file to builder). Two checks, both run by the orchestrator once S3 has ended, never per builder, because six builders share one tree and a file a sibling is still writing changes under the checker. (1) Every file whose hash differs from the manifest, or that is new, belongs to exactly one builder in the ownership map, and `SG/src/java.rs` is not among them: `git ls-files -m -o --exclude-standard | xargs sha1sum | diff - SCRATCH/s2-manifest.txt`, each differing path looked up in the map. (2) Each builder's report lists the files it touched, and the orchestrator compares each list to that builder's declared set, which catches a builder editing a sibling's file even when the union looks right. Red: touch `SG/src/java.rs` during S3; check (1) lists it. Edit a file of builder c in builder d's report; check (2) names it.
- **C-151** Template loader and splice — each template group has one `pub(super) const` table of `(path, include_str!)` rows in its own file; the driver concatenates the tables, refuses a duplicate path, a path outside the three packages, and a row whose text lacks the two licence lines; `splice(template, marker, body)` returns an error unless the marker occurs exactly once. No new dependency in `SG/Cargo.toml`. Tests (S2): `the_template_tables_have_no_duplicate_paths`, `splice_refuses_a_marker_that_is_missing_or_repeated`, `a_template_without_the_licence_lines_is_refused`. Red: add a duplicate row to a fixture table; the first test fails.
- **C-152** Support templates compile alone — the 12 `json/**` templates and the `types` support templates (`Model`, `Wire`, `Unknowns`, `Generated`, `package-info`) compile with `SCRATCH/javac-check.sh` (`--release 17 -Xlint:all -Werror -Xdoclint:all,-missing`) against the JSpecify jar, with exit 0 and no output; run-time behaviour of the reader (the C-111 limits) is T3's, not this track's. Red: plant a raw `List` in `Wire`; the script exits non-zero naming the line.
- **C-153** Whole tree compiles — the output of `cargo run -p ocx_sdkgen -- --lang java --out SCRATCH/out` compiles with `SCRATCH/javac-check.sh`, exit 0, no output; the JSpecify jar is fetched from Maven Central into SCRATCH with its published checksum checked, never committed; no `@SuppressWarnings` or `-Xlint` key is switched off for generated code, and any key the builder cannot satisfy is listed in the commit body (open question 1). Red: plant one raw type in an emitter; the compile fails naming the generated file.
- **C-154** Commit series — `git log --format=%s origin/main..HEAD` after S4 is, oldest first, `refactor(sdkgen): move contract policy into a neutral module`, `feat(sdkgen): write nested output paths and compare goldens recursively`, `feat(sdkgen): generate the Java SDK from the contract`, then only `fixup!` commits from S5. Each commit passed `cargo fmt` and carried a fresh verify mark. `git diff --name-only origin/main..HEAD -- CHANGELOG.md` is empty. No push, no `Co-Authored-By`. Red: the commit-msg hook refuses a commit with a stale mark; the builder runs the gate and retries.

Delivered here as template or emitter text, proven at run time by T3 (listed so no later reader looks for a test in `ocx`): C-106, C-109 to C-112, C-114 to C-122, C-126, C-127. Their ocx-side evidence is the scratch compile (C-152, C-153) and the golden.

## User-Experience Scenarios

| ID | Action | Expected outcome | Error cases |
|---|---|---|---|
| S-101 | The backend runs into a temp dir over the embedded contract. | Files sit in three packages and every file name matches its type (C-101). | A file outside the three directories fails `java_output_has_three_packages_and_one_type_per_file`. |
| S-102 | The backend runs twice. | Both trees are byte-identical and equal the Java golden (C-102). | A differing byte names the file in the golden test. |
| S-103 | Every emitted file is read. | Lines 1 to 3 are the header, the file is ASCII with LF and no trailing space (C-102). | A tab or CRLF fails `every_java_file_carries_the_generated_header` naming the line. |
| S-104 | The policy module moves and the backend is added, then `--lang rust` runs. | The output equals the Rust golden (C-103). | A changed Rust byte fails the golden test and the commit is not made. |
| S-105 | Both backends classify the 78 commands. | The two mode tables are equal (C-104). | A differing command is named by `java_and_rust_classify_every_command_alike`. |
| S-106 | A fixture contract has a type `Object`, a property `class` and a command word `import`. | The backend emits `ObjectType`, `getClassValue` and `importCommand`, and no keyword (C-105). | A keyword left in the output fails `java_names_avoid_keywords_and_reserved_types`. |
| S-107 | A fixture has two types differing only in case. | Generation fails with `GenerateError::Backend` and exit 1 (C-105). | A collision that is silently suffixed is a defect; the test fails. |
| S-130 | The IR command sets and the env manifest are compared with the emitted `Contract` and `PublicEnv`. | They are equal (C-123). | A missing mutating command is named by `java_contract_tables_equal_the_ir`. |

## Interface changes

Two surfaces change, both inside `ocx`: the `ocx-sdkgen --lang java` output layout (new) and `GenerateError` (new variant, internal). The Rust output does not change through commit 3.

::::interface-change[ocx-sdkgen Java output layout]{#ic-sdkgen-java surface=ocx-sdkgen kind=added compat=compatible}
| Input | Output |
|---|---|
| `--lang java --out <dir>` | `<dir>/sh/ocx/sdk/**.java`, three packages, one type per file, about 412 files |
| `--lang rust --out <dir>` | unchanged, byte-identical to `tests/golden/rust` |
| a name collision, an enum over 2,000 entries, a missing template type | exit 1, message `ocx-sdkgen: cannot generate the SDK: <reason>` |

:::example[Generate the Java layer]{#ex-sdkgen-java mode=pseudo shape=cli}
```console
$ cargo run -p ocx_sdkgen -- --lang java --out /tmp/sdkgen-java-scratch/out
<writes about 412 files under sh/ocx/sdk, sh/ocx/sdk/types and sh/ocx/sdk/json; exit 0>
```
:::
::::

:::evidence[The layout is checked by the golden and the tree tests]{#ev-sdkgen-java level=black-box source=planned result=not-run covers=ic-sdkgen-java step=P1.16}
Test: java_output_has_three_packages_and_one_type_per_file
Step P1.16 writes it with the golden comparison `the_sdk_written_to_disk_is_the_committed_golden`.
:::

:::evidence[A collision is a failed run]{#ev-sdkgen-java-fail level=unit source=planned result=not-run covers=ic-sdkgen-java step=P1.7}
Test: java_generation_refuses_a_case_folded_duplicate
Step P1.7 writes it over a fixture contract.
:::

:::not-verified{#nv-1}
- No Java source of this backend has run through `javac` yet; every Java text in the design is a sketch until step P1.15 compiles the scratch output.
- Error Prone, NullAway and the Kotlin nullness fixture run in T3 only. A finding there returns to this branch as a `fixup!` commit through the orchestrator.
- The `cases` count of `TEST_TARGET_MAP.toml` is unverified until a Bazel `test.log` exists (step P1.17).
:::

## Parallelization

One pipeline. Every file it edits sits in another repository, so the pipeline's expected-file set is this record only, and each step names its `ocx` paths in its own text. Stage S3 (steps P1.9 to P1.14) is the one place work runs side by side. Its six builders hold disjoint file sets, listed per step, and C-150 checks that.

| Pipeline | Scope | Expected Files | Wave | Depends on | Marks | Status |
|----------|-------|----------------|------|------------|-------|--------|
| P1 | Covers C-101, C-102, C-103, C-104, C-105, C-107, C-108, C-113, C-123, C-125, C-150, C-151, C-152, C-153, C-154, S-101, S-102, S-103, S-104, S-105, S-106, S-107, S-130 | `.agents/plans/plan_t2_sdkgen_java_backend.md` | 1 | — | | pending |

```mermaid
graph TD
    accTitle: Stages of track T2
    accDescr: S1 and S2 run serially, S3 runs six builders in parallel, S4 integrates and commits, S5 reviews and fixes.
    S1["S1 commits 1 and 2: P1.1, P1.2"] --> S2["S2 skeleton and helpers: P1.3 to P1.8"]
    S2 --> S3["S3 six builders in parallel: P1.9 to P1.14"]
    S3 --> S4["S4 integrate, golden, commit 3: P1.15 to P1.17"]
    S4 --> S5["S5 review and fix, at most two rounds: P1.18 to P1.21"]
    S5 --> EXT["External acts E1 to E4 after T3's proof"]
```

**Critical path:** S1 to S2 to the slowest S3 builder (f, the client and tables) to S4 to S5.

**Parallelization justification:** one pipeline, because the orchestrator runs its own workflow in a worktree of another repository and the plan record is the only file of this repository the pipeline touches.

## Implementation Steps

> **Contract-first TDD:** inside each step the work is Specify, then Implement. The builder writes the named tests first, runs them with the narrowest command, sees the named red once, then implements until green. A step with no behavioural effect (a template, a doc block) runs the narrowest compile or scan check instead. No step runs `task verify`.

### Rules every builder follows

These apply to every step below. A step does not repeat them, so the orchestrator prepends this whole block (rules 1 to 8) to every builder prompt, next to the step text.

1. Read first: `WT/AGENTS.md`, then `WT/.claude/rules/subsystem-interface-contract.md` (it loads for `crates/ocx_sdkgen/**`), `rust-quality.md`, `quality-rust.md`, `quality-rust-errors.md`, `code-docs.md`, `workflow-git.md` (commit subjects, verify mark), `subsystem-taskfiles.md` § Verify Tiers and the Verify Mark and `subsystem-tests.md` § Verification tiers, all under `WT/.claude/rules/`. Read the design sections the step names in `/home/mherwig/dev/ocx-sh/ocx-sdk-java/.agents/adrs/design_generated_java_layer.md` and, for a contract, `adr_0001_generated_java_layer.md` in the same directory. SG means `WT/crates/ocx_sdkgen`; GOLD means `SG/tests/golden/rust`; TPL means `SG/templates/rust`.
2. Commands: `cargo test -p ocx_sdkgen --lib <filter>`, `cargo clippy -p ocx_sdkgen --all-targets -- -D warnings` and `cargo fmt`. Never run the full `task verify`. Never push. Never edit `CHANGELOG.md`. Never add `Co-Authored-By`. No new crate dependency.
3. A commit needs a fresh verify mark: run `task verify:scoped --force` right before it. If a lane of that gate cannot run on this host, run `task verify:mark` instead and name the deferral in the commit body. Only steps P1.1, P1.2, P1.17 and the S5 fix step commit. Every other step leaves its work uncommitted. Commit subjects are Conventional Commits, imperative, lowercase, at most 72 characters; the subject is the changelog line, so the reasoning goes in the body.
4. Comments say why, never what, and name no plan, step or ADR id (`code-docs.md`). Rust errors are concrete `thiserror` enums; the Java backend reports `GenerateError::Backend { reason }`, never a panic, for any input check (`quality-rust-errors.md`). No `unwrap` or `expect` outside tests; an `expect` message states the invariant.
5. Rust output must stay byte-identical through commit 3 (C-103). If `the_sdk_written_to_disk_is_the_committed_golden` or the in-memory golden test of `rust.rs` goes red, stop and fix before anything else. Proof per stage: S1 and S2 run the full `cargo test -p ocx_sdkgen --lib`; each S3 builder runs `cargo test -p ocx_sdkgen --lib golden` once at the end of its work; S4 and S5 assert `git diff --quiet origin/main..HEAD -- crates/ocx_sdkgen/tests/golden/rust crates/ocx_sdkgen/templates/rust` after the commit and after every fixup. `git status` is not that proof, because HEAD already holds commits 1 and 2.
6. A test is seen red once before its implementation exists, for the reason the step names, and the step's report says so. A report names the commands run, their exit codes and the tree they ran against.
7. Template Java text: ASCII, LF, four-space indent, no tab, no trailing whitespace, the two licence lines first (the emitter adds line 3). Everything a Java file references from another package is fully qualified, except the one `org.jspecify.annotations.Nullable` import (design section 4 and 11). Every public type and member has a Javadoc summary sentence. No `@SuppressWarnings`. Never write a `\u` escape for a code point below U+0080, not even in a comment: javac reads it before lexing.
8. Do not edit a file outside the step's list. A step that needs another file changed reports it and implements against the table in the `java.rs` doc block; the integrator (S4) reconciles.

### Stage S1 (one builder, serial): the two behaviour-neutral commits

- [ ] **Step P1.1:** Commit 1, move the contract policy into a neutral module
  - Stage: S1. May edit: `SG/src/policy.rs` (new), `SG/src/rust.rs`, `SG/src/lib.rs`.
  - Covers: C-103, C-154, S-104
  - Details: design section 12.1. Create `SG/src/policy.rs` and move, verbatim and `pub(crate)`: `MINIMUM_OCX` (`rust.rs:28`, value stays `"0.6.4"`), `OWNED_GLOBALS` (31), `SUCCESS_STATUSES` (34-41), `ERROR_ROOT` (1192), `Mode`, `is_passthrough` and `classify` (1220-1258). The closure at `rust.rs:1485` becomes `pub(crate) fn is_required(arg: &Arg) -> bool` with the same body, and its call sites call it. `rust.rs` gets `use crate::policy::{...}` and loses the moved items. `GeneratedFile` moves to `lib.rs` as `pub struct GeneratedFile`, and `rust.rs` keeps `pub use crate::GeneratedFile;` so the public path does not change. `lib.rs` gets `mod policy;`. Add the module doc and item docs the crate's lints want. Run `cargo fmt`.
  - Test: the existing `the_sdk_written_to_disk_is_the_committed_golden` (`lib.rs`, line near 214) and the in-memory golden test of `rust.rs` (line near 1781) compare every byte of all Rust files. Seen red once: change `MINIMUM_OCX` in `policy.rs` to `"0.6.5"`, run `cargo test -p ocx_sdkgen --lib golden`, see both fail, revert.
  - Acceptance: `cargo test -p ocx_sdkgen --lib` green with no golden file changed (`git status --porcelain crates/ocx_sdkgen/tests` empty); `git diff --color-moved=dimmed-zebra` shows only moves and the call-site edits; `cargo clippy -p ocx_sdkgen --all-targets -- -D warnings` clean. Commit subject exactly `refactor(sdkgen): move contract policy into a neutral module`, after a fresh verify mark.

- [ ] **Step P1.2:** Commit 2, write nested output paths and compare goldens recursively
  - Stage: S1. May edit: `SG/src/lib.rs`.
  - Covers: C-103, C-154, S-104
  - Details: design section 12.2, which fixes leaks L1 and L2. Factor the write loop of `generate_sdk` into a function `write_files(out: &Path, files: &[GeneratedFile]) -> Result<(), GenerateError>` that calls `create_dir_all(path.parent())` for every file and keeps the existing `GenerateError::Write { path, source }` shape and the rule that a file the generator no longer emits is left alone. `generate_sdk` calls it. In the test module `names()` becomes a recursive walk returning relative paths (as `/`-joined strings, so Windows and Unix agree), and the golden test takes its language and golden subdirectory from one small table of `(Lang, &str)` that holds only Rust until commit 3. A flat tree's recursive walk equals today's set, so no Rust byte moves. New tests: `write_files_creates_nested_directories` (writes `a/b/c.txt` and reads it back) and `names_lists_nested_files_recursively` (a temp tree with two levels).
  - Test: seen red once: write the two new tests first and run them against the unchanged `generate_sdk`; `write_files_creates_nested_directories` fails with a missing-directory error (the new function does not exist yet, so first add the function with the old body, see the nested write fail with `NotFound`, then add `create_dir_all`).
  - Acceptance: `cargo test -p ocx_sdkgen --lib` green, goldens untouched, clippy clean, `cargo fmt` clean. Commit subject exactly `feat(sdkgen): write nested output paths and compare goldens recursively`, after a fresh verify mark.

### Stage S2 (one builder, serial, no commit): the backend skeleton and shared helpers

- [ ] **Step P1.3:** `Lang::Java`, `GenerateError::Backend`, the module root and the stub submodules
  - Stage: S2. May edit: `SG/src/lib.rs`, `SG/src/java.rs` (new), the stub files under `SG/src/java/` (new).
  - Covers: C-101, C-105, C-151
  - Details: design section 12.3 (the `lib.rs` and `java.rs` rows) and section 1. In `lib.rs`: `Lang::Java` (clap spells it `java`), `pub mod java;`, the match becomes `Lang::Rust => Ok(rust::generate(&ir)), Lang::Java => java::generate(&ir).map_err(|reason| GenerateError::Backend { reason })?`, and a new variant `GenerateError::Backend { reason: String }` with message `cannot generate the SDK: {reason}`. `java::generate(ir: &Ir) -> Result<Vec<GeneratedFile>, String>` is the driver: it builds the name table (P1.7), concatenates the template tables and emitter outputs, splices the text `client::emit` returns into the `sh/ocx/sdk/Ocx.java` row at `COMMANDS_MARKER` with `splice` (written and tested by P1.5; the row is absent while the tables are empty, and then an empty client text is accepted and a non-empty one is refused), adds the header, sorts by path and refuses a duplicate path. In `java.rs` define the constants of design 12.3 that need no emitter: `PACKAGE_ROOT = "sh/ocx/sdk"`, `HEADER` (the three lines), `COMMANDS_MARKER = "    // sdkgen:commands"`, and empty or sorted-list placeholders that P1.7 fills (`KEYWORDS`, `RESERVED_TYPES`, `OCX_MEMBERS`). Create the stub submodules, each compiling and each doing nothing yet: `tpl_json.rs`, `tpl_root.rs`, `tpl_process.rs`, `tpl_client.rs` (each exposes `pub(super) const TEMPLATES: &[(&str, &str)] = &[];`), and `types.rs`, `args.rs`, `client.rs`, `tables.rs` (each exposes the `emit` function the driver calls, returning `Ok(Vec::new())` or `Ok(String::new())` for the client, whose output is the text spliced into `Ocx`). Fix the exact signatures here; P1.8 documents them.
  - Test: `generate_sdk(Lang::Java, ...)` into a temp dir returns `Ok` and writes no file yet. A new test `a_java_backend_error_is_a_failed_run_with_the_reason` builds a `GenerateError::Backend` and asserts its message text. Seen red once: run the test before the variant exists (a compile error counts as the red; say so in the report).
  - Acceptance: `cargo test -p ocx_sdkgen --lib` green, the Rust goldens untouched, `main.rs` unchanged and `ocx-sdkgen --lang java --out X` accepted by clap, clippy clean.

- [ ] **Step P1.4:** The scratch toolchain: JSpecify jar and the compile helper
  - Stage: S2. May edit: nothing in WT. Writes only under SCRATCH (`/tmp/sdkgen-java-scratch`).
  - Covers: C-152, C-153
  - Details: look the newest JSpecify release up in `https://repo.maven.apache.org/maven2/org/jspecify/jspecify/maven-metadata.xml`: take the highest version in `<versions>` with no `-M`, `-RC`, `-alpha`, `-beta`, `-SNAPSHOT` or `-ea` qualifier, never the `<release>` or `<latest>` tag. Download `jspecify-<version>.jar` and its published checksum file (`.sha256` if Maven Central serves one, else `.sha512`, else `.sha1`) over https into SCRATCH, compare, and stop on a mismatch. Record version and digest in `SCRATCH/jspecify.version`. Write `SCRATCH/javac-check.sh <tag> <source-root>...`: it finds every `.java` under the roots and runs `ocx package exec ocx.sh/adoptium/temurin:25.0.5 -- javac --release 17 -Xlint:all -Werror -Xdoclint:all,-missing -encoding UTF-8 -proc:none --class-path <jar> -d SCRATCH/classes-<tag> @<file list>`, prints javac's output and exits with its code. (`-Xdoclint:all,-missing` is the four groups syntax, html, reference and accessibility of design section 11, `missing` off.) The jar and the script are never copied into WT.
  - Test: seen red once: compile a one-file tree in `SCRATCH/probe` that declares `@org.jspecify.annotations.NullMarked package probe;` and a class with a raw `java.util.List` field; the script exits non-zero with a `[rawtypes]` error. Replace it with `java.util.List<String>` and see exit 0.
  - Acceptance: the script exits 0 on the fixed probe and non-zero on the raw one; `git -C WT status --porcelain` shows nothing from this step; the jar's digest is in `SCRATCH/jspecify.version`.

- [ ] **Step P1.5:** The template loader and the splice helper
  - Stage: S2. May edit: `SG/src/java.rs`, `SG/src/java/tpl_*.rs`.
  - Covers: C-151, C-102, C-101
  - Details: design section 1 (template files copied byte for byte except for the header and the single splice) and section 12.3. The loader turns the four `TEMPLATES` tables into `GeneratedFile`s: path under `PACKAGE_ROOT` (`sh/ocx/sdk/...`), contents with the header prepended as line 3 (the template text already carries lines 1 and 2, so the loader inserts line 3 after them and nothing else). It refuses with a reason a duplicate path, a path outside `sh/ocx/sdk/`, `sh/ocx/sdk/types/` and `sh/ocx/sdk/json/`, a file name that does not end in `.java`, and text that does not start with the two licence lines. `splice(template: &str, marker: &str, body: &str) -> Result<String, String>` calls `replacen(marker, body, 1)` only after counting exactly one occurrence. The driver's splice step is part of this step: a function `assemble(templates, client_text) -> Result<Vec<GeneratedFile>, String>` that loads the rows, splices `client_text` into the `Ocx.java` row at `COMMANDS_MARKER` exactly once, and leaves every other row byte for byte. Add a tiny in-test fixture table (with a fixture `Ocx.java` row holding the marker) so the loader and the splice are tested before any real template exists.
  - Test: `the_template_tables_have_no_duplicate_paths`, `splice_refuses_a_marker_that_is_missing_or_repeated`, `a_template_without_the_licence_lines_is_refused`, `a_template_path_outside_the_three_packages_is_refused`, `the_driver_splices_client_text_into_the_ocx_row_once` (the marker is gone from the output, the body sits at its place, other rows are unchanged, a fixture without the marker or with it twice is refused). Seen red once: run them against a loader that skips the check each one names, then add the check.
  - Acceptance: the five tests green; `java.rs` holds no `include_str!`; the tables stay empty in the committed state of this step.

- [ ] **Step P1.6:** Text helpers: header, Javadoc, string literals, nullable types
  - Stage: S2. May edit: `SG/src/java.rs` (or a new `SG/src/java/text.rs` declared in `java.rs`).
  - Covers: C-102, C-125
  - Details: design section 11. `with_header` is used by the loader. `javadoc(indent, text) -> String` takes the first paragraph, collapses whitespace, wraps at 100 columns minus the indent and escapes in this order: `\` to `&#92;`, `&` to `&amp;`, `<` to `&lt;`, `>` to `&gt;`, `*/` to `*&#47;`, `@` to `&#64;`, a backtick span to `<code>...</code>` with the same escapes inside, a non-ASCII character to `&#x<hex>;`; it never emits `{@link}`. `string_literal(&str) -> String` escapes `\`, `"`, `\b \t \n \f \r`, writes other code points below U+0020 and U+007F as three-digit octal escapes, and code points above U+007F as `\uXXXX` (a surrogate pair as two escapes); it never writes a `\u` escape below U+0080. `nullable_type(ty: &str, nullable: bool) -> String` puts the annotation before the simple name: `@Nullable String`, `java.util.@Nullable List<String>`, `sh.ocx.sdk.json.@Nullable JsonValue`. Every function is pure and total.
  - Test: `javadoc_text_renders_inert` (a fixture holding `\u000a`, `*/`, `@param`, `<b>` and a backtick span yields only entities and `<code>`, and no `*/` inside the comment body), `java_string_literals_never_escape_ascii_with_u` (every code point 0 to 127, plus a surrogate pair, a quote and a backslash), `java_nullable_types_place_the_annotation_before_the_simple_name`. Seen red once: run each against a first version that escapes in the wrong order or puts `@Nullable` before the package.
  - Acceptance: the three tests green; clippy clean.

- [ ] **Step P1.7:** Naming, collision and budget checks, and the no-required-argument set
  - Stage: S2. May edit: `SG/src/java.rs` (or `SG/src/java/names.rs` declared in `java.rs`), `SG/src/lib.rs` only if the driver needs it.
  - Covers: C-105, C-107, C-104, C-113, S-106, S-107
  - Details: design section 4 and the checks list of section 12.3. Functions `type_name`, `getter`, `constant`, `method`, `setter`, `field`, and `args_class` (the same as Rust's `args_name`, `rust.rs:1430`), plus the lists `KEYWORDS` (the Java reserved words and the literals `true`, `false`, `null`, and `_`), `RESERVED_TYPES` (every public top-level type of `java.lang` in JDK 25, written once from `ocx package exec ocx.sh/adoptium/temurin:25.0.5 -- jshell` or `javap` over `jrt:/java.base`, sorted, with a comment naming the JDK version, plus the template names `Model`, `Wire`, `Unknowns`, `Generated`, `Json*`, `Ocx*`, `Root`, `Roots`, `Contract`, `PublicEnv`, `EnvName`, `EnvPattern`, `EnvVar`, `Outcome`, `Raw`, `Limits`, `CancelToken`, `Handshake`, `Secret`, `StderrHandler`, `GlobalOptions`) and `OCX_MEMBERS` (`of`, `discover`, `withEnv`, `withSecretEnv`, `withoutEnv`, `withGlobals`, `withLimits`, `withCancel`, `withStderrHandler`, `getBinary`, `handshake` and the `Object` members). One entry point, for example `Names::build(ir: &Ir) -> Result<Names, String>`, computes every emitted name once and fails with a reason on: a case-folded duplicate path; a contract type equal to an emitted `<Words>Args` name or to any public name of `sh.ocx.sdk` or `sh.ocx.sdk.json`; two wire names mapping to one getter in a class; two enum constants with one UPPER_SNAKE name; an open enum over 2,000 entries; a cycle in the reference graph between enum classes (`ErrorDetail` to `ExitCode` to `ErrorCategory` has none); a missing template type (`VersionData`, `ContractVersions`, `ErrorDocument`, `ErrorBody`, `ExitCode`, `ErrorCategory`, `ErrorDetail`). The emitters of S3 take their names from this table and never compute one themselves. The union-arm name rule (`variant_name`, `SG/src/ir.rs:247-254`, an arm named like its union gets `Variant`) and the `java.lang` fully-qualification rule of design section 4 are helpers here too. S2 also owns `no_required_args(ir: &Ir) -> BTreeSet<Vec<String>>`: the paths (`Command.path`) of the commands with no argument for which `policy::is_required` holds. The Args emitter (P1.13) and the client emitter (P1.14) both call it, so neither reads the other's output; it returns 31 paths for the embedded IR.
  - Test: `java_names_avoid_keywords_and_reserved_types` (fixture contract with a type `Object`, a property `class` and a command word `import` gives `ObjectType`, `getClassValue`, `importCommand`; `Code64` gives `CODE_64`, `HTTPError` gives `HTTP_ERROR`, `UsageError` gives `USAGE_ERROR`), `java_generation_refuses_a_case_folded_duplicate`, `java_generation_refuses_a_name_shared_across_packages` (a fixture type named `PackageInstallArgs`), `java_enum_budget_and_init_order_hold` (a 2,001-entry fixture and a two-enum cycle are refused; the real contract passes), `no_required_args_lists_the_commands_without_a_required_argument` (31 paths for the real IR; a fixture command with one required argument is absent; a command whose only argument is a required switch is present). Fixtures are built from `ir::tests::documents()` with the one change each test needs. Seen red once: each test before its check exists.
  - Acceptance: the five tests green; the real IR yields a `Names` table with no collision and `no_required_args` returns 31 paths; clippy clean.

- [ ] **Step P1.8:** Freeze the helper surface: the doc block, the seam table and the manifest
  - Stage: S2. May edit: the top of `SG/src/java.rs` only.
  - Covers: C-150, C-151
  - Details: write a module doc block at the top of `java.rs` with two parts, in timeless wording that names no plan, step, builder or scratch path (`code-docs.md` row 6; the block ships in commit 3). (1) The Rust helper signatures of P1.3 to P1.7 exactly as they compile (the driver, the loader, `splice`, the text helpers, `Names::build`, `no_required_args`), and the signature of each submodule's `emit` function. (2) The Java seam table: for every package-private Java member that crosses a template or emitter boundary, its signature and the template file that defines it, derived from design sections 3, 5, 6, 7, 8 and 9: the `Wire` functions the emitted types call (`object`, `required`, `optional`, `list`, `map`, `string`, `bool`, `integer`, `decimal`, `opaque`, `index`, `build()` with `put`, `putOptional`, `done`, `arm`), the `Unknowns` methods (`field`, `here`, `descend`), `Model` (package-private constructor, abstract `walk`), the `Argv` methods the emitted `push` calls (`switch`, `secret`, `flag`, `operand`, `positional`, `terminator`, `finish`) with their nested enums, the package-private constructors of the 12 exception classes, the `Limits` and `CancelToken` getters, `Spawn.run`, `ChildEnvironment.build` and `parent`, `Launcher.start`, the `Root<T>` constructor, `Contract.decodeRoot` and `Roots.byName`, and the one package-private constant `static final String MINIMUM_OCX` of `Contract`. Keep the block to signatures, one line each. The process notes live outside the repository in `SCRATCH/seams.md`: the file-ownership map of stage S3 (which builder owns which Rust file, template table and template files; see steps P1.9 to P1.14) and the scratch tools with their commands (P1.4). Then write `SCRATCH/s2-manifest.txt` (C-150): `git -C WT ls-files -m -o --exclude-standard | xargs sha1sum`, run from WT.
  - Test: no new Rust test. The check is `cargo doc -p ocx_sdkgen --no-deps` and the full `cargo test -p ocx_sdkgen --lib` both green, and a read-through that every `emit` signature in the doc block matches the stub file.
  - Acceptance: the doc block exists, holds both parts and contains no `P1.`, `builder`, `SCRATCH` or `/tmp` text (`grep -nE 'P1\.|[Bb]uilder|SCRATCH|/tmp' SG/src/java.rs` prints nothing); `SCRATCH/seams.md` exists; the manifest exists; clippy clean; the six stub files and the driver compile; nothing else in WT is edited after the manifest is written. Visibility: the S2 helpers have no caller until S3 and `-D warnings` is on, so each helper is `pub(crate)`, and where clippy reports `dead_code` it carries a scoped `#[expect(dead_code, reason = "the emitters call it once they exist")]` with no plan words. A helper that needs no `expect` gets none, because an unfulfilled `expect` is itself a warning. P1.15 removes every such `expect` once an emitter calls the helper.

### Stage S3 (six builders, parallel, nobody commits)

Each S3 step lists the only files its builder may touch. Each builder uses `CARGO_TARGET_DIR=SCRATCH/target-<letter>` and the retry rule of the Key Decisions table. `java.rs` is closed. A table row for a template is added only after the template file exists. When done, a builder reports the exact list of files it touched, the commands it ran and the tests it saw red. The orchestrator runs the two checks of C-150 after all six have reported. A builder that owns a Rust file ends with one `CARGO_TARGET_DIR=SCRATCH/target-<letter> cargo test -p ocx_sdkgen --lib golden` run and reports its exit code (rule 5).

- [ ] **Step P1.9:** S3 builder a: the `json` templates and the `types` support templates
  - Stage: S3, parallel with P1.10 to P1.14. May edit: `SG/src/java/tpl_json.rs`, `SG/templates/java/sh/ocx/sdk/json/**` (12 files: `Json`, `JsonArray`, `JsonBoolean`, `JsonException`, `JsonNull`, `JsonNumber`, `JsonObject`, `JsonReader`, `JsonString`, `JsonValue`, `JsonWriter`, `package-info`), and in `SG/templates/java/sh/ocx/sdk/types/` only `Model.java`, `Wire.java`, `Unknowns.java`, `Generated.java`, `package-info.java`.
  - Covers: C-102, C-152
  - Details: design sections 5 (the whole JSON API, reader rules, writer rules), 3.1 (the `Model` shape: package-private constructor, abstract `walk(Unknowns)`, `unknownPointers()`, `toString()` as the compact JSON), 11 (header, `@Generated` text) and the seam table of `java.rs`. `Generated` is a package-private `@Retention(CLASS) @Target({TYPE, METHOD}) @interface`, and it is on no template class. `package-info.java` of `json` and `types` carries `@org.jspecify.annotations.NullMarked` and the package Javadoc; the `json` one states the reader's limits (depth 127, lexeme 1,000 characters, duplicate keys refused). The reader is a strict recursive descent over `byte[]` with the C-111 limits; the writer is compact; `JsonNumber` keeps the lexeme. Add rows to `tpl_json.rs` as each file lands. Compile with `SCRATCH/javac-check.sh a <the json dir and the five types files copied or symlinked into one SCRATCH tree>`; the types support files need only `json` and the JSpecify jar.
  - Test: C-152, a compile check only. Run time belongs to T3 (design section 13: `JsonReaderTest.limitsAndSerdeDivergences`, `JsonReaderTest.duplicateKeyIsRefused`), so this builder writes no smoke program. Seen red once: plant a raw `java.util.List` in `Wire.java`, run `SCRATCH/javac-check.sh`, see it exit non-zero naming the line, revert.
  - Acceptance: `SCRATCH/javac-check.sh` exits 0 with no output over the 17 files; a new test `the_json_template_rows_load` in `tpl_json.rs` loads the table through the loader and counts 17 files; the file set touched equals the list above (C-150).

- [ ] **Step P1.10:** S3 builder b: the struct, open-enum and union emitters
  - Stage: S3, parallel with the others. May edit: `SG/src/java/types.rs` only.
  - Covers: C-107, C-108, C-125, S-106
  - Details: design sections 3.1 to 3.7, 4 and 10. Implement `emit` of `types.rs`: for each IR shape a `types/<Name>.java` file. `Shape::Struct`: `@Generated public final class X extends Model`, private final fields, one private constructor, one `getX()` per field (boxed scalars, `@Nullable` for an optional field through `nullable_type`), `public static X fromJson(sh.ocx.sdk.json.JsonValue)` built from the decode expression of one recursive function over `TypeRef` (`Named` gives `N::fromJson`, `Array` gives `Wire.list(...)`, `Map` gives `Wire.map(...)`, `Opaque` gives `Wire::opaque`, each scalar its `Wire::` reference), `toJson()` writing known fields in contract order, `walk`, and `equals` with `instanceof` beside `hashCode`, both through `toJson()`. An alias is erased to its target Java type, and the getter's Javadoc ends with "A <code>Alias</code>.". `ScalarEnum` (string and integer): constants, `byValue` built with a varargs `Wire.index(...)` call, `of`, `fromJson`, `getValue`, `isKnown`, `toJson`, `walk`, `equals`, `hashCode`; `ExitCode` adds `isSuccess()` and `getCategory()`, `ErrorDetail` adds `getExitCode()` through a constructor argument of each constant, and the six classes of `policy::SUCCESS_STATUSES` add `isSuccess()`. `Union`: `public abstract class` with a package-private constructor, `getType()`, `fromJson` reading `type` first, one nested `@Generated public static final class` per tag (fields from the IR `Variant.fields`) plus `Unknown` holding the whole object. Every name comes from `Names` (P1.7); every JDK type outside `java.lang` is fully qualified; a nested arm named like a `java.lang` type is written `java.lang.X`. No file in this step is a template.
  - Test: in `types.rs`, `a_java_union_decoder_reads_the_tag_first` (the emitted `HandoffFailure.java` text reads `type` before any arm), `a_java_open_enum_emits_of_value_and_known` (`ConfigUpdateStatus` has the four constants, `of`, `getValue`, `isKnown`), `a_java_struct_is_a_final_class_with_no_public_constructor`, `a_java_struct_writes_fields_in_contract_order_and_unions_write_type_first`, `java_javadoc_in_emitted_types_is_inert`. Compare the emitted `ConfigUpdateData`, `ConfigUpdateStatus`, `ExitCode` and `HandoffFailure` texts against the worked examples of design 3.2 to 3.5 by eye and record the differences in the report. Seen red once: each test before its emitter branch exists.
  - Acceptance: the tests green; the emitter produces 285 minus 5 = 280 files for the embedded IR (`types.rs` test counts structs 190, string enums 74, integer enums 2, unions 14, aliases erased); clippy clean; the touched set is `SG/src/java/types.rs` (C-150).

- [ ] **Step P1.11:** S3 builder c: the root-package value templates, the exception family and `Argv`
  - Stage: S3, parallel with the others. May edit: `SG/src/java/tpl_root.rs` and these files under `SG/templates/java/sh/ocx/sdk/`: `CancelToken.java`, `Generated.java`, `Handshake.java`, `Limits.java`, `Outcome.java`, `Raw.java`, `Root.java`, `Secret.java`, `StderrHandler.java`, `package-info.java`, `Argv.java`, and the 12 exception files `OcxException.java`, `OcxBinaryNotFoundException.java`, `OcxCancelledException.java`, `OcxContractMismatchException.java`, `OcxDecodeException.java`, `OcxExitedException.java`, `OcxFailedException.java`, `OcxInvalidArgumentException.java`, `OcxOutputTooLargeException.java`, `OcxSpawnException.java`, `OcxTimedOutException.java`, `OcxUnsupportedException.java`.
  - Covers: C-102, C-125
  - Details: design sections 6.4, 6.5, 8 and 7.3 (the `Argv` refusals), and C-126, C-114, C-117, C-121, C-122 of the ADR as the behaviour the text must carry (T3 proves it at run time). `OcxException` is `public abstract` with a package-private constructor, `getCommand()` and `isRetryable()`; each subclass is `public final` with the fields of the table in design section 8, a `serialVersionUID`, and `getMessage()` built from typed fields; `OcxFailedException` stores the document as JSON text and decodes lazily into a `transient` field; `OcxExitedException.isRetryable()` reads `ExitCode.getCategory()` against `TEMP_FAIL`. `Raw`, `Outcome` and `Root<T>` follow 6.4 (`toOutcome` follows Rust's `Raw::into_outcome`). `Limits`, `CancelToken`, `Handshake`, `Secret` (`toString()` is `<redacted>`) and `StderrHandler` follow 6.5. `Argv` is package-private with nested `Presence`, `Hyphen` and `Invocation` enums and the grammar of C-126, the Rust reason texts (`TPL/wire.rs:195-316`), the Windows refusal of a `"` token, the NUL and charset refusals of 7.3, and `finish`. `Generated.java` here is the root-package marker. Implement against the seam table; do not guess a signature the table fixes.
  - Test: no Rust emitter test (this step is text). C-125's `@Generated` rule is the emitter's; a template carries none. Checks: a new test `the_root_template_rows_load` in `tpl_root.rs` loads the table through the loader and counts 23 files; a scratch compile is only partial because these files reference `sh.ocx.sdk.types.*` classes the emitters make. Build stand-in stubs for those types in `SCRATCH/stubs-c/` (empty `public final class ExitCode` with the members the seam table names, and the same for `ErrorDocument`, `ErrorDetail`, `ErrorCategory`, `ContractVersions`, `VersionData`, `Model`) and compile with `SCRATCH/javac-check.sh c <the 23 templates and the stand-in stubs, with the json templates of P1.9 if they exist, else stubs of the json classes>`. Seen red once: leave a public constructor on `OcxException` and compile a probe subclass from another package (an expected failure).
  - Acceptance: the compile against stubs is clean (exit 0, no output); the table rows in `tpl_root.rs` list exactly the 23 files; the touched set equals the list above (C-150).

- [ ] **Step P1.12:** S3 builder d: the process templates
  - Stage: S3, parallel with the others. May edit: `SG/src/java/tpl_process.rs` and under `SG/templates/java/sh/ocx/sdk/`: `ChildEnvironment.java`, `Launcher.java`, `ProcessLauncher.java`, `Capture.java`, `ProcessTree.java`, `Spawn.java`.
  - Covers: C-102, C-125
  - Details: design section 7 (7.1 to 7.9), with C-116 to C-120 and C-126 as the behaviour the text must carry (T3 proves it). JDK 17 APIs only: no FFM, no JNI, no host tool. `Launcher` is a package-private interface with `start(List<String> argv, List<Map.Entry<String,String>> environment, boolean stdinPipe)`. `ProcessLauncher` holds the only `new ProcessBuilder` and does not clear `pb.environment()`: it removes names absent from the built list and puts only pairs whose value differs. `ChildEnvironment.build(parent, caller, binary, windowsNames)` is the pure function of 7.2; `parent()` is the one `System.getenv()` call of the layer. `Capture` reads 8 KiB chunks into a buffer up to the limit and sets an overflow flag at one byte more; never `readAllBytes()`. `Spawn` runs the 5 ms `waitFor` loop in the check order of 7.5, the kill ladder of 7.6 (SIGTERM through `toHandle().destroy()`, never `Process.destroy()` first; up to three rounds of `destroyForcibly()`; `supportsNormalTermination()` false goes straight to the kill), the 100 ms descendants snapshot, and the after-exit drain of 7.7. Throw the exceptions of P1.11 through the constructors the seam table fixes. Implement against the table; do not read or edit P1.11's files.
  - Test: no Rust emitter test. Compile check: `SCRATCH/javac-check.sh d <the six templates plus stand-ins in SCRATCH/stubs-d/ for the exception classes, Limits, CancelToken and Argv named in the seam table>` exits 0 with no output. A new test `the_process_template_rows_load` in `tpl_process.rs` loads the table and counts 6 files. Run time belongs to T3 (design section 13: `SpawnConformanceTest.everyCase`), so this builder writes no smoke program. Seen red once: plant a raw `java.util.Map.Entry` in `ChildEnvironment.java`, see the compile fail naming the line, revert.
  - Acceptance: compile clean; `tpl_process.rs` lists exactly the six files; the touched set equals the list above (C-150).

- [ ] **Step P1.13:** S3 builder e: the `Args` and `GlobalOptions` emitters
  - Stage: S3, parallel with the others. May edit: `SG/src/java/args.rs` only.
  - Covers: C-113, C-104, C-125
  - Details: design 6.2, 6.6, the `ValueKind` table and C-126. For every IR command, one `<Words>Args` file in `sh.ocx.sdk` (78 files, including `AboutArgs` and `PatchFreezeArgs`), `@Generated public final class`, immutable fields, required arguments as constructor parameters in contract order (a switch is never required, `policy::is_required` decides), one `withX` per optional argument returning a copy, `push(Argv)` (package-private) emitting the `Argv` calls of Rust's `bind` (in `SG/src/rust.rs`, near line 1618), and `toString()` that redacts `Secret` values. A command with no required argument also gets an explicit public no-argument constructor. Parameter types follow the `ValueKind` table: `Switch` is `boolean`, string-like kinds `String`, `Choice` `String` checked in `push`, `Path` `java.nio.file.Path`, `Integer` `long`, `multiple` `java.util.List<T>` with no varargs, `stdin_secret` `Secret`. `GlobalOptions` has the same shape over `Ir.globals` minus `policy::OWNED_GLOBALS`. The explicit no-argument constructor is emitted for exactly the paths `no_required_args` (P1.7) returns; the emitter reads that set from S2 and exposes nothing for the client emitter. Names come from `Names`.
  - Test: in `args.rs`, `every_command_has_one_args_class` (78 files; `AboutArgs` and `PatchFreezeArgs` present), `an_args_class_has_a_no_argument_constructor_exactly_when_nothing_is_required`, `a_java_args_setter_returns_a_copy_and_a_secret_is_redacted` (text checks on `LockArgs` and `PackageAttestArgs`), `global_options_omit_the_owned_globals`. Seen red once: each test before the emitter branch exists.
  - Acceptance: tests green; 79 files (78 plus `GlobalOptions`) for the embedded IR; clippy clean; the touched set is `SG/src/java/args.rs` (C-150).

- [ ] **Step P1.14:** S3 builder f: the `Ocx` template, the command-method emitter, and the `Contract`, `Roots` and `PublicEnv` emitters
  - Stage: S3, parallel with the others. May edit: `SG/src/java/client.rs`, `SG/src/java/tables.rs`, `SG/src/java/tpl_client.rs`, and under `SG/templates/java/sh/ocx/sdk/`: `Ocx.java`, `EnvName.java`, `EnvPattern.java`, `EnvVar.java`.
  - Covers: C-104, C-113, C-123, C-125, S-105, S-130
  - Details: design 6.1, 6.3, 6.7, 9 and 4 (command method names, frozen `Ocx` members). `Ocx.java` is the template with the single marker line `    // sdkgen:commands` and the members of 6.1 (`of`, `discover`, the six withers, `getBinary`, `handshake`, the package-private `Ocx(Path, Launcher)`, and the package-private `call`, `callOutcome`, `callEmpty`, `callRaw`, `callPassthrough`, `argv` with the handshake and `verify` of design section 9); a later template member must not equal a command method name (a test). `client.rs` emits, for each command in path order, the method of 6.3 for its output mode (`policy::classify`: report, outcome, empty, raw with one or several roots, raw passthrough) with its Javadoc (summary, `Runs <code>ocx <words></code>.`, one `@throws OcxException` line) and `@Generated`, and a no-argument overload for the paths `no_required_args` (P1.7) returns, read from S2 and not from builder e. `tables.rs` emits `Contract.java` (methods, never constants: `errorsVersion`, `commandVersion`, `reportVersion`, `commands`, `isKnownCommand`, `isMutating`, `isPassthrough`, and `decodeRoot`; one extra line, the single package-private constant `    static final String MINIMUM_OCX = "<policy::MINIMUM_OCX>";`, whose value is read from `policy::MINIMUM_OCX` and never written as a literal in the emitter, on one line so that E1 changes that line only), `Roots.java` (63 `Root<T>` handles, ErrorDocument included, constants by UPPER_SNAKE of the root name) and `PublicEnv.java` (54 `EnvName` and 3 `EnvPattern` constants, `all()` sorted, `isSecret(String)`). `EnvName`, `EnvPattern`, `EnvVar` have no public constructor and `fill` inserts its segment verbatim. The splice into `Ocx` is done by the driver of `java.rs` (written and tested in S2 by P1.5); this step only returns the method text and does not edit `java.rs`.
  - Test: in these files, `java_and_rust_classify_every_command_alike` (per command, the Java return shape equals the Rust one; counts 37, 10, 7, 24), `java_contract_tables_equal_the_ir` (mutating and passthrough sets and the env count equal the IR, and the `MINIMUM_OCX` line equals `policy::MINIMUM_OCX`), `the_ocx_marker_is_spliced_exactly_once` (once in the template, never in the spliced output), `a_no_argument_overload_exists_exactly_when_nothing_is_required`, `no_command_method_equals_a_frozen_ocx_member`, and `the_client_template_rows_load` in `tpl_client.rs` (4 files). Seen red once: each before its emitter exists. Compile check against stand-ins: `SCRATCH/javac-check.sh f <Ocx and the three Env templates, stubs in SCRATCH/stubs-f/ for the classes the seam table names, and the emitted Contract, Roots, PublicEnv written by a scratch run of the emitter>`; report what remains unresolved for S4.
  - Acceptance: tests green; 78 methods plus 31 overloads emitted; `Contract`, `Roots`, `PublicEnv` are emitted; the touched set equals the list above (C-150).

### Stage S4 (one integrator, serial): compile, whole-output tests, golden, commit 3

- [ ] **Step P1.15:** Generate into scratch, compile the whole tree, fix at the owning file
  - Stage: S4. May edit: any file under SG that a compile error names (the template or the emitter that owns it), including `SG/src/java.rs`.
  - Covers: C-125, C-152, C-153, C-150
  - Details: first run the two checks of C-150 over the whole of S3 against `SCRATCH/s2-manifest.txt` and the six reports, and report any file outside its builder's set. Run `cargo run -p ocx_sdkgen -- --lang java --out SCRATCH/out` (the driver now yields about 412 files) and then `SCRATCH/javac-check.sh whole SCRATCH/out`. Fix every javac error and every `-Xlint:all` or doclint warning in the template or emitter that owns it, never in the scratch output and never by `@SuppressWarnings`, a lint switch or a doclint switch. Where the cause is a seam mismatch between two builders' text, fix the side that disagrees with the seam table, or, if the table itself was wrong, change the table in the `java.rs` doc block and both sides. Re-run until the compile exits 0 with no output. Remove every scoped `#[expect(dead_code)]` of S2 that an emitter now makes unneeded (`grep -rn 'expect(dead_code' SG/src` prints nothing). Then run the compile twice from a fresh output directory and `diff -r` the two trees (determinism). If a `-Xlint` key cannot be satisfied in generated code, do not switch it off in the generated tree: list the key, the file and the reason for the commit body (open question 1).
  - Test: C-152 and C-153 are the checks. Seen red once: it is red from the first run if any seam mismatch exists; if the first compile is clean, plant a raw type in one emitter, see the compile name the generated file, revert, and say so.
  - Acceptance: `SCRATCH/javac-check.sh whole SCRATCH/out` exits 0, no output; two fresh runs are `diff -r` identical; `grep -rn SuppressWarnings SCRATCH/out` prints nothing; `grep -nE 'P1\.|[Bb]uilder|SCRATCH|/tmp' SG/src/java.rs SG/src/java/*.rs` prints nothing; `git diff --quiet origin/main..HEAD -- crates/ocx_sdkgen/tests/golden/rust crates/ocx_sdkgen/templates/rust` exits 0 (no Rust byte moved); no `.java` file in the output is outside the three packages; the report lists every fix and the file that owned the defect.

- [ ] **Step P1.16:** The whole-output tests of design 12.3 and the Java golden
  - Stage: S4. May edit: `SG/src/lib.rs`, `SG/src/java.rs` (tests module or `SG/src/java/tests.rs` declared in it), `SG/tests/golden/java/**` (new).
  - Covers: C-101, C-102, C-103, C-104, C-105, C-108, C-113, C-123, C-125, S-101, S-102, S-103, S-104, S-105, S-106, S-107, S-130
  - Details: design section 12.3 test table. Write these over the whole output of the embedded contract, before the golden exists: `java_output_has_three_packages_and_one_type_per_file`, `java_two_runs_are_byte_identical`, `every_java_file_carries_the_generated_header`, `every_java_template_starts_with_the_licence_lines` (the loader test over all 50 rows, with a floor of 50), `java_package_info_marks_every_package_null_marked`, `every_emitted_class_carries_generated` (every emitted top-level and nested `class` declaration line is preceded by `@Generated`; no template class carries it), `no_java_package_declares_a_public_constant_of_a_primitive_or_string` (the package-private `Contract.MINIMUM_OCX` line is the one allowed constant), and the golden test `the_sdk_written_to_disk_is_the_committed_golden` over the `(Lang, golden subdirectory)` table, which now has a Java row. Count the selected cases: a golden run that finds no file fails. Run the Java golden test red first (the directory does not exist), then write the golden: `cargo run -p ocx_sdkgen -- --lang java --out SG/tests/golden/java` from the tree that compiled clean in P1.15 (the golden equals `SCRATCH/out` byte for byte: `diff -r`). The tests of P1.7, P1.10, P1.13 and P1.14 stay where their builders put them. Record that the Rust golden did not change (`git diff --quiet origin/main..HEAD -- crates/ocx_sdkgen/tests/golden/rust` exits 0 against `origin/main`, not against HEAD).
  - Test: seen red once: the golden test with no Java directory; the header test after stripping line 3 of one template (revert); the `@Generated` test after removing the annotation from one union arm in `types.rs` (revert).
  - Acceptance: `cargo test -p ocx_sdkgen --lib` green with all 19 tests of design 12.3 present by name (`cargo test -p ocx_sdkgen --lib -- --list` shows each); the golden holds 412 files and equals `SCRATCH/out`; the Rust golden and `templates/rust` are untouched against `origin/main`; clippy clean; `cargo fmt` clean.

- [ ] **Step P1.17:** Test map, README, the ADR row, and commit 3
  - Stage: S4. May edit: `crates/TEST_TARGET_MAP.toml`, `SG/README.md`, `.claude/artifacts/adr_ocx_interface_contract.md`.
  - Covers: C-154, C-101, C-102
  - Details: design 12.3 rows. (1) `TEST_TARGET_MAP.toml`: raise `cases` of `//crates/ocx_sdkgen:ocx_sdkgen_test` (line near 295) to the count the Bazel run reports. Read it from the log of `ocx exec bazel -- test //crates/ocx_sdkgen:ocx_sdkgen_test` (`bazel-testlogs/crates/ocx_sdkgen/ocx_sdkgen_test/test.log`), the way `subsystem-tests.md` says; record in the report the number before and after and any gap between the file's old 75 and the library's 102 tests. No new target. (2) `SG/README.md`: the generator half, both backends, and the Java layout as an interface (three packages, 412 files, the marker, the golden). (3) `.claude/artifacts/adr_ocx_interface_contract.md` at line 439: the Java row ("Java (later), shaded, relocated JSON library") becomes "zero-dependency reader and writer emitted as templates", in this same commit as the interface rule asks. Do not edit `CHANGELOG.md`. Commit subject exactly `feat(sdkgen): generate the Java SDK from the contract`, after `cargo fmt`, `cargo test -p ocx_sdkgen --lib` and a fresh `task verify:scoped --force` (or `task verify:mark` with the deferral named). The body lists the `-Xlint` keys and files of open question 1 if any, the JSpecify version and digest the scratch compile used, and says the Java golden compiled clean under `javac --release 17 -Xlint:all -Werror` with doclint.
  - Test: C-154 check: `git log --format=%s origin/main..HEAD` equals the three subjects in order; `git diff --name-only origin/main..HEAD -- CHANGELOG.md` is empty; `git status --porcelain` is empty after the commit; `git diff --quiet origin/main..HEAD -- crates/ocx_sdkgen/tests/golden/rust crates/ocx_sdkgen/templates/rust` exits 0. Seen red once: the commit-msg hook refuses without a fresh mark; run the gate, then commit.
  - Acceptance: three commits on the branch with the exact subjects; the working tree is clean; `task verify:scoped --force` exited 0 or the deferral is named; nothing pushed.

### Stage S5 (review and fix, at most two rounds)

- [ ] **Step P1.18:** Review round 1
  - Stage: S5. May edit: nothing. Reviewers read `git diff origin/main...HEAD` in WT.
  - Covers: C-101, C-102, C-103, C-104, C-105, C-107, C-108, C-113, C-123, C-125, C-154
  - Details: three read-only reviewers on standard class, each with its own checklist, results returned as findings (file, line, claim, failure scenario). (1) Rust: `java.rs`, `java/*.rs`, `lib.rs`, `policy.rs` against `rust-quality.md`, `quality-rust.md`, `quality-rust-errors.md`, `code-docs.md` and `subsystem-interface-contract.md`: error handling, no `unwrap`, determinism (no `HashMap` iteration in emission), test quality, comment hygiene, byte-identity of the Rust output. (2) Java templates and the golden against the design: sections 3 to 9 and 11, the seam table, the ADR contracts C-106 to C-127 the text must carry, the six Java hazards of section 10, `\u` in comments, shadowing of `java.lang` names, an `Ocx` member equal to a command method. (3) Contribution rules: `workflow-git.md`, the commit series (C-154), `TEST_TARGET_MAP.toml`, the README, no `CHANGELOG.md` edit, no new dependency, `BUILD.bazel` needs no edit. Findings that are not defects of this diff are dropped. The cross-model pass of the repository (a Codex review) is the orchestrator's choice.
  - Test: the review's evidence is its findings list. Acceptance: one merged list, each finding verified against the code by the merging reviewer and marked confirmed or dropped.

- [ ] **Step P1.19:** Fix pass 1
  - Stage: S5. May edit: what a confirmed finding names.
  - Covers: C-154, C-150
  - Details: one builder fixes every confirmed finding. Each fix has a test or a compile check that was red before it where the finding is behavioural. After the fixes: `cargo fmt`, `cargo test -p ocx_sdkgen --lib`, a regenerate into `SCRATCH/out2` with `diff -r` against the golden (equal unless a template or emitter fix changed bytes, in which case the golden is regenerated and re-compiled with `SCRATCH/javac-check.sh`), `task verify:scoped --force`. Commit each fix as `fixup! <subject of the commit that owns the file>`, never as a new Conventional subject (open question 2).
  - Test: C-153 again over the regenerated tree, and after every fixup `git diff --quiet origin/main..HEAD -- crates/ocx_sdkgen/tests/golden/rust crates/ocx_sdkgen/templates/rust` exits 0. Acceptance: the compile is clean; the Rust goldens are untouched against `origin/main`; no finding left unaddressed or unreported.

- [ ] **Step P1.20:** Review round 2 (only if round 1 produced a confirmed finding)
  - Stage: S5. May edit: nothing.
  - Covers: C-154
  - Details: the same three reviewers, but only over the fixup commits and the files they touch, plus a regression check that the first round's findings are closed. A clean round ends the stage. Findings go to P1.21.
  - Test: the findings list. Acceptance: a merged, verified list; empty means P1.21 is skipped.

- [ ] **Step P1.21:** Fix pass 2 (only if round 2 produced a confirmed finding)
  - Stage: S5. May edit: what a confirmed finding names.
  - Covers: C-154, C-150
  - Details: as P1.19. There is no third round: a finding that survives is written into the track's handoff as `open`, with file, line and the reason, and the track still ends. Commit as `fixup!` commits.
  - Test: C-153 again if any Java byte changed, and the same `git diff --quiet origin/main..HEAD` check on the Rust golden and `templates/rust`. Acceptance: the compile is clean; the Rust output is unchanged against `origin/main`; the handoff lists survivors.

### External acts, after T3's proof (orchestrator, not builder steps)

These wait for T3: the generated tree compiles and passes the conformance and spawn tests in `ocx-sh/ocx-sdk-java` on a local generator build (design section 14 R2). A defect T3 finds returns to this branch as a `fixup!` commit, then the proof runs again.

- **E1** Commit 4 of design section 12.4: `fix(sdkgen): raise the minimum ocx to 0.7.0`. It changes `SG/src/policy.rs` (`MINIMUM_OCX` to `"0.7.0"`), line 26 of `GOLD/contract.rs`, and the `MINIMUM_OCX` line of `SG/tests/golden/java/sh/ocx/sdk/Contract.java`, and nothing else. It moves one Rust golden line on purpose; C-103 covers commits 1 to 3 only.
- **E2** Squash the `fixup!` commits (`GIT_SEQUENCE_EDITOR=true git rebase --autosquash origin/main`), push the branch, and open the pull request titled `feat(sdkgen): generate the Java SDK from the contract`, with an AI-assistance statement in the body.
- **E3** Merge once `verify-basic` is green on the head (the run holds that grant).
- **E4** Wait for the canary that a push to `ocx` main publishes (`ghcr.io/ocx-sh/ocx/sdkgen`), then hand its tag and digest to T3 for the `ocx.toml` pin.

## Dependencies

### Code Dependencies

| Package | Version | Purpose |
|---------|---------|---------|
| none new in `ocx` | n/a | `SG/Cargo.toml` and `BUILD.bazel` stay unchanged; templates are read by `include_str!` |
| `org.jspecify:jspecify` (jar) | newest release without a pre-release qualifier, looked up in P1.4 | scratch compile only; fetched with its checksum checked, never committed |
| `ocx.sh/adoptium/temurin` | 25.0.5 | `javac` for the scratch compile, through `ocx package exec` |

### Service Dependencies

| Service | Status | Notes |
|---------|--------|-------|
| Maven Central | Available | JSpecify metadata, jar and checksum (P1.4) |
| `ocx.sh` catalog | Available | the Temurin package |
| Bazel through `ocx exec bazel --` | Available | only for the `test.log` read of P1.17 |

## Rollback Plan

1. Before any push, the branch is local: `git reset --hard origin/main` in WT restores a clean state. The scratch directory is disposable.
2. After the pull request is open, revert commits 3 and 4 (design section 14, Rollback). Commits 1 and 2 are behaviour-neutral and stay.
3. Check that `cargo test -p ocx_sdkgen --lib` is green and the Rust golden is unchanged.

## Risks

| Risk | Mitigation |
|------|------------|
| Six builders share one working tree, and a sibling's half-written Rust file breaks another's compile. | Disjoint files (C-150), a private target directory per builder, a bounded retry on a foreign compile error, whole-file writes, and stubs that compile from the end of S2. |
| The builders' Java templates disagree on a package-private signature (an exception constructor, a `Wire` function) and nothing compiles until S4. | The seam table of P1.8, stand-in compiles in S3 that check each builder against the table, and P1.15 fixing at the owning file. |
| `-Xlint:all -Werror` on generated code finds warnings the design did not foresee (`serial`, `this-escape`, `dangling-doc-comments`, `output-file-clash`). | Fix the emitter or template, never suppress. A key that truly cannot be met goes into the commit body for T3's enumerated lint list (open question 1). |
| The 412-file golden hides a defect because it is reviewed byte for byte without a JDK. | The golden is written only from a tree that compiled clean (P1.15), and S5 reviews templates against the design. |
| A template change after the golden is written leaves the golden stale. | The golden test is byte-exact in `ocx` CI; P1.19 and P1.21 regenerate and re-compile before committing. |
| `TEST_TARGET_MAP.toml` says 75 cases while the library has 102 tests. | P1.17 reads the real count from the Bazel `test.log` and reports the gap. |
| Defects found by T3 after the commit. | They come back as fix steps on `fixup!` commits; the pull request opens only after T3's proof. |

## Open Questions

- [NEEDS CLARIFICATION: If `javac -Xlint:all -Werror` raises a key that generated code cannot satisfy, may the scratch compile switch that key off?] Recommended: yes, only with `-Xlint:-<key>` in the scratch command, named in the commit body with its file and reason, and never a `@SuppressWarnings` in the output — T3 owns the enumerated lint list of the real build and must see the key; a suppression in generated code is banned by design section 11.
- [NEEDS CLARIFICATION: How do review-fix and T3-fix changes land after commit 3?] Recommended: as `fixup!` commits against the commit that owns the file, squashed by the orchestrator before the pull request (E2) — the commit subject is the changelog line, so a fix subject would print in release notes, and the series is unpushed until then.
- [NEEDS CLARIFICATION: Does S2 commit its skeleton?] Recommended: no, S2 and S3 leave the work uncommitted and S4 makes the one commit 3 — design section 12 wants one concern per commit, the S3 builders need an uncommitted shared tree, and the verify mark of P1.17 covers it all once.

## Checklist

### Before Starting

- [ ] ADR 0001 and the design are read; the worktree exists on `feat/sdkgen-java-backend` cut from `origin/main`
- [ ] `ocx package exec ocx.sh/adoptium/temurin:25.0.5 -- javac --version` prints a version
- [ ] SCRATCH (`/tmp/sdkgen-java-scratch`) created, empty

### Before PR

- [ ] All of `cargo test -p ocx_sdkgen --lib` passes; the Rust golden is untouched through commit 3
- [ ] `SCRATCH/javac-check.sh` is clean over the whole generated tree
- [ ] No linting errors (`cargo clippy -p ocx_sdkgen --all-targets -- -D warnings`, `cargo fmt`)
- [ ] Documentation updated (`SG/README.md`, the contract ADR row)
- [ ] Self-review complete (S5, at most two rounds)

### Before Merge

- [ ] T3's proof is green on a local generator build
- [ ] Commit 4 present (E1); `fixup!` commits squashed (E2)
- [ ] `verify-basic` green on the pull request head
- [ ] No merge conflicts

## Notes

- Ids: C-101 to C-105 and the ocx halves of C-107, C-108, C-113, C-123 and C-125 keep the ADR's ids; each body here is the ocx-side reading with the design 12.3 additions marked. S-101 to S-107 and S-130 are the ADR's. C-150 to C-154 are this plan's own. S-108 to S-129 and S-131 to S-136 belong to T3.
- The design's rollout (section 14) does not number a "build order"; the stage split S1 to S5 follows the orchestrator's decided execution shape: S1 is design 12.1 and 12.2, S2 is the skeleton and the shared helpers of 12.3 (the `lib.rs` and `java.rs` rows and the check functions), S3 is the template and emitter bulk of 12.3, S4 is its tests, golden and commit.
- The 19 tests of design 12.3 and where they are written: S2 writes `javadoc_text_renders_inert`, `java_string_literals_never_escape_ascii_with_u`, `java_nullable_types_place_the_annotation_before_the_simple_name`, `java_names_avoid_keywords_and_reserved_types`, `java_generation_refuses_a_case_folded_duplicate`, `java_generation_refuses_a_name_shared_across_packages`, `java_enum_budget_and_init_order_hold`; S3 writes `a_java_union_decoder_reads_the_tag_first` (b), `every_command_has_one_args_class` (e), `java_and_rust_classify_every_command_alike`, `java_contract_tables_equal_the_ir` and `the_ocx_marker_is_spliced_exactly_once` (f); S4 writes `java_output_has_three_packages_and_one_type_per_file`, `java_two_runs_are_byte_identical`, `the_sdk_written_to_disk_is_the_committed_golden`, `every_java_file_carries_the_generated_header`, `every_java_template_starts_with_the_licence_lines`, `every_emitted_class_carries_generated`, `java_package_info_marks_every_package_null_marked`.
- The orchestrator, not a builder, pushes. Builders commit locally only where a step says so.
