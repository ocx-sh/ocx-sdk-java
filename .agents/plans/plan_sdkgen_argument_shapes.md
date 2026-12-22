# Plan: New argument shapes of the generated layer

## Status

- State:   done
- Tier:    low
- Tier-grammar: 5
- Updated: 2026-12-22
- Next:     none
- Reviewed: c8377b8de8c2d74a8477254e950486e2f0dcaa78
- Feature-branch: hex/sdkgen-argument-shapes

## Overview

**Issue:** [ocx-sh/ocx#875](https://github.com/ocx-sh/ocx/issues/875) ·
**Generator change:** [ocx-sh/ocx#878](https://github.com/ocx-sh/ocx/pull/878)

`ocx-sdkgen` writes three argument shapes in a new way. This repository moves its pins to the canary that carries
the change, regenerates, and moves its call sites, tests and docs.

Classification: two-way door before the first release (`ocx-sdk.api-baseline` is empty). `low` was set by the owner;
the shipped `low` row means one file, this plan touches more, and it stays one pipeline in the main checkout.

## Scope

In: the two canary pins, the generator record, the two vendored directories that name the generator, the generated
tree, the plugin's three classes, the tests and the page the work order names, `site/api-data`.

Out: a release, `CHANGELOG.md`, CI, template-owned files, a workaround for a generator defect.

## Key Decisions

| Decision | Rationale |
|---|---|
| Pins move first and `SDKGEN_SOURCE` stays unset | Owner's text; the committed tree is then always the output of the recorded package. |
| `sdkgen` and `ocx` move to one tag T | One build of `ocx` then supplies the generator, the contract and the tested binary. |
| No extra worktree | Owner's text; one pipeline, worked in the main checkout. |
| `ArgsTest` calls a no-argument setter as well and counts at least 7 of them; its setter floor goes from 400 to 380 | Every setter must return a changed copy, whatever its arity. The tree has 389 setters now, because every pair lost its negative one. |
| `ApiShapeTest` lets an enum pass only as the parameter type of an argument setter, and a new test holds the 16 choice types to input only | ADR 0001 forbids a Java enum for a value read from the wire. A choice type is never read from the wire (C-136). |
| The additive proof adds its new choice value to every `--shell` flag, not to the one of `env` | The generator refuses one choice id with two value sets. A real contract change adds the value everywhere, so the proof still asks japicmp and the callers the same question. |
| `OCX_VENDOR_PATCHES` is a result setting of the plugin | It changes bytes that `ocx vendor` writes. The class can cause a cache miss, never a wrong hit. |

## Component Contracts

- **C-001** pins: `ocx.toml` `sdkgen` and `ocx`, `ocx.lock`, `ocx-sdk.sdkgen` (tag and index digest) and the
  `generator:` line of `conformance/PROVENANCE` and `contract/PROVENANCE` name the same T. `lock:check`,
  `scripts:records` and `sdkgen:corpus-check` pass.
- **C-002** generated tree: equals the output of the recorded generator (`sdkgen:check`), with no hand edit.
- **C-003** pair: `withConsent(true)` sends `--consent`, `withConsent(false)` sends `--no-consent`, unset sends
  neither. The last call wins.
- **C-004** choice: `withLazyMode(LazyModeChoice.NEVER)` sends `--lazy-mode=never`; `value()` is the wire text.
- **C-005** optional value: `withCi()` sends `--ci` alone, `withCi(CiChoice.GITHUB)` sends `--ci=github`, and the last
  call wins in both orders.
- **C-006** refusal: a value outside the closed set still fails in `Argv.flag` and renders as absent. A NUL byte in a
  free-string flag is refused before a spawn.
- **C-007** plugin: the argv of `ocx exec`, `ocx pull`, `ocx env` and their package forms is byte for byte the same as
  before.
- **C-008** docs: the setter table of `setup-inputs.md` names exactly the setters the setup classes have.
- **C-009** API data: `site/api-data` equals the doclet output (`api:check`).

## User-Experience Scenarios

| ID | Action | Expected outcome | Error cases |
|---|---|---|---|
| S-001 | A caller writes `withConsent(false)` | The child gets `--no-consent` | A call of the removed `withNoConsent` does not compile |
| S-002 | A caller writes `withLazyMode(LazyModeChoice.NEVER)` | The child gets `--lazy-mode=never` | A string value does not compile |
| S-003 | A caller writes `withCi()` | The child gets `--ci` | none |

## Interface changes

The generated argument classes of `sh.ocx:ocx-sdk` lose the negative setters and take typed choice values.

::::interface-change[Argument setters of the library]{#ic-args surface=java-api kind=changed compat=breaking}
:::example[Before]{#ex-args-before mode=pseudo shape=code side=before}
```java
new PullArgs().withNoConsent(true)      // --no-consent
new PullArgs().withLazyMode("never")    // --lazy-mode=never
new EnvArgs().withCi("github")          // --ci=github, and no way to send --ci alone
```
:::

:::example[After]{#ex-args-after mode=pseudo shape=code side=after}
```java
new PullArgs().withConsent(false)                 // --no-consent
new PullArgs().withLazyMode(LazyModeChoice.NEVER) // --lazy-mode=never
new EnvArgs().withCi(CiChoice.GITHUB)             // --ci=github
new EnvArgs().withCi()                            // --ci
```
:::
::::

:::evidence[The new shapes render the documented tokens]{#ev-args level=unit source=planned result=not-run covers=ic-args step=P1.3}
Test: aPairSendsItsFlagItsNegativeOrNothing
Step P1.3 writes it in ArgvTest, with `anOptionalValueCanBeLeftOutAndTheLastCallWins` and `aChoiceSendsItsWireValue`.
:::

:::not-verified{#nv-1}
- No published release carries the old setters, so no binary-compatibility run compares them.
:::

## Parallelization

| Pipeline | Scope | Expected Files | Wave | Depends on | Marks | Status |
|---|---|---|---|---|---|---|
| P1 | Covers C-001, C-002, C-003, C-004, C-005, C-006, C-007, C-008, C-009, S-001, S-002, S-003 | `ocx.toml`, `ocx.lock`, `gradle.properties`, `ocx-sdk/src/test/resources/`, `ocx-sdk/src/generated/java/`, `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/`, `ocx-sdk/src/test/java/sh/ocx/sdk/`, `ocx-gradle-plugin/src/test/java/sh/ocx/gradle/internal/SettingClassesTest.java`, `docs/reference/setup-inputs.md`, `docs/reference/library.md`, `site/api-data/`, `.agents/adrs/`, `scripts/additive_contract.py`, `scripts/tests/test_additive_contract.py`, `ocx-gradle-plugin/src/functionalTest/java/sh/ocx/gradle/service/LifecycleSessionBuildTest.java` | 1 | — | | merged |

```mermaid
graph TD
    accTitle: Pipeline waves
    accDescr: One pipeline, no parallel work
    P1[P1]
```

**Critical path:** P1

**Parallelization justification:** every step compiles against the regenerated tree, so the steps form one chain.

## Implementation Steps

### Pipeline steps

- [x] **Step P1.1:** Move the pins to T, vendor the corpus and the contract documents, regenerate.
  - Files: `ocx.toml`, `ocx.lock`, `gradle.properties`, `ocx-sdk/src/test/resources/`, `ocx-sdk/src/generated/java/`
  - Covers: C-001, C-002
  - Check: `task lock:check`, `task scripts:records`, `task sdkgen:check`, `task sdkgen:corpus-check`
- [x] **Step P1.2:** Move the 16 call sites of the plugin: 2 `withNoConsent(true)` and 14 string values.
  - Files: `ocx-gradle-plugin/src/main/java/sh/ocx/gradle/internal/`
  - Covers: C-007
  - Check: `task plugin:functional`; the existing argv tests stay unedited.
- [x] **Step P1.3:** Rewrite the three tests that pass an invalid string and add the tests of the new shapes. Adapt every
  other test the new contract breaks.
  - Files: `ocx-sdk/src/test/java/sh/ocx/sdk/`
  - Covers: C-003, C-004, C-005, C-006, S-001, S-002, S-003
  - Check: `task test:basic`
- [x] **Step P1.4:** Bring the setup-inputs page in line and check every other page for a changed call.
  - Files: `docs/reference/setup-inputs.md`
  - Covers: C-008
  - Check: `task docs:sources`, `task docs:check`
- [x] **Step P1.5:** Regenerate the API data after the last source change.
  - Files: `site/api-data/`
  - Covers: C-009
  - Check: `task api:check`

### Integration and review

- [x] `task verify` beside one `/hex-review`. The first run was red at `sdkgen:additive-proof`, fixed in one
  pass. The rerun passed every step up to `docs:lighthouse`, which could not start its preview server because
  the Lighthouse run of another checkout held port 4331. That step then ran alone on the same commit and passed
  all 73 pages, with the browser libraries this machine lacks supplied through `LD_LIBRARY_PATH`.
- [x] `/hex-finalize` with the release gate; its result is in the pull request

## Risks

| Risk | Mitigation |
|---|---|
| A canary is pruned from the index during the run | Both pins move to the newest one and the steps run again. |
| A `false` that used to send nothing now sends `--no-x` | Search every hand-written call of a pair setter for a false or computed value. |
| The new contract adds commands or reports beyond the three shapes | Adapt in the step that owns the file; never weaken a test. |
