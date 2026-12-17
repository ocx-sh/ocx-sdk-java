# Research: The ocx interface contract and the shared conformance corpus (what a JVM SDK must decode and spawn by)

## Metadata

**Date:** 2026-12-18
**Kind:** discover
**Domain:** api, testing, packaging
**Triggered by:** `.agents/discussions/java-sdk-bootstrap.md` (JVM SDK and Gradle plugin for ocx 0.7.0); one of six Discover workers
**Expires:** 2027-03-18 (the goldens and the corpus move with every `ocx` release; the canary pin decides which bytes count)
**Sources:** `../ocx/crates/ocx_schema/tests/golden/{reports,errors,cli,vendor-manifest}.json`; `../ocx/crates/ocx_schema/contract/{conformance/**,baseline/**,ledger.toml,contract.toml,KNOWN-MISSES.md}`; `../ocx/.claude/artifacts/{adr_ocx_interface_contract,adr_exit_code_taxonomy,system_design_ocx_interface_contract}.md`; `../ocx/crates/ocx_sdkgen/{src/{ir,subset,versions,command_traits,rust,main,lib}.rs,templates/rust/{runtime,spawn,wire}.rs,tests/{conformance,spawn_conformance}.rs,tests/golden/rust/{contract,exit,commands,types,env}.rs}`; `../ocx/crates/ocx_cli/src/error_document.rs`; `../ocx/taskfiles/release.taskfile.yml`; `../ocx/packaging/sdkgen/metadata.json`; `../ocx-sdk-rust/{src/{conformance_tests,retry,session}.rs,scripts/{corpus_check,binding_plan}.py,tests/{integration.rs,conformance/PROVENANCE,fixtures/www-setup-knobs.toml},taskfiles/{sdkgen,test}.taskfile.yml,Cargo.toml,.agents/adrs/adr_ocx_sdk_rust_architecture.md}`; `.claude/rules/ocx-sdk.md`; `.claude/skills/ocx-sdk-reference/{contract,gates,languages}.md`; `.claude/skills/java-quality-reference/{api-and-evolution,concurrency}.md`.

Paths: repo-root-relative for this repository, `../<repo>/...` for siblings. JSON files are huge, so a claim cites a line of the file or a JSON pointer. Read-only run: nothing was built, installed or executed except `python3 -I` readers over the committed JSON. Facts only; where a fact forces the design it says so, otherwise no design is chosen. The earlier recon (`.agents/research/discover_java_sdk_recon.md`) is not repeated.

Contents: [1 Documents](#1-the-three-contract-documents) · [2 Decode rules](#2-decode-rules-a-runtime-must-implement) · [3 Corpus](#3-the-corpus) · [4 Spawn cases](#4-spawncasesjson) · [5 Handshake](#5-handshake-and-version-rules) · [6 Exit codes and slugs](#6-exit-codes-and-error-slugs) · [7 Command classes and retry](#7-command-classes-and-the-retry-clause) · [8 Environment manifest](#8-the-environment-manifest) · [9 Commands](#9-commands-in-clijson-and-the-tool-loading-set) · [10 Runner requirements](#10-what-a-language-neutral-corpus-runner-needs) · [Contradictions](#contradictions-and-stale-statements) · [Reusable](#reusable-pieces) · [Open](#open-questions)

## Headline facts

- The contract is three JSON documents (`reports.json`, `errors.json`, `cli.json`) embedded in the `ocx-sdkgen` binary and read from `../ocx/crates/ocx_schema/tests/golden/`. They are not shipped as files in the `sdkgen` package. The package ships only the binary and `share/conformance` (`../ocx/taskfiles/release.taskfile.yml:117-123`, `../ocx/packaging/sdkgen/metadata.json`).
- Counts at the local `../ocx` checkout (HEAD `06ee5d391`, version 0.7.0): 62 report roots, 358 report `$defs`, 78 versioned commands (57 at version 1, 18 at 2, 3 at 3), 14 exit codes, 11 error categories, 586 error-detail slugs, 154 env entries of which 57 are Public.
- The corpus is 35 report cases (25 `captured_*`, 10 `synthetic_*`) plus one spawn file with 14 environment cases. The spawn file covers only child-environment construction. It holds no argv, stdin, limit or cancellation case.
- No language-neutral runner exists. Both existing runners are Rust and run the Rust SDK's own types (`../ocx/crates/ocx_sdkgen/tests/conformance.rs`, `../ocx-sdk-rust/src/conformance_tests.rs`).
- The "13 versus 16" exit-code question resolves from the files: 13 is the 0.6.8 release baseline, 14 is the current golden (88 `PendingWork` added), 16 is JAVA-API-14's own number and matches no contract document ([section 6](#6-exit-codes-and-error-slugs)).

## 1. The three contract documents

### 1.1 `reports.json` (JSON Schema draft 2020-12)

- Top level keys: `$schema`, `$id` (`https://ocx.sh/schemas/reports/v1.json`, line 3), `type: object`, `required: ["schema_version"]`, `title`, `description`, a non-standard `reports` map (line 10), and `$defs` (line 198). The `$id` stays `v1` by owner decision of 2026-10-10 (`../ocx/.claude/artifacts/adr_ocx_interface_contract.md:553`).
- `reports` maps 62 root names to `{"$ref": "#/$defs/<Name>Root"}`. The root name is the string the grammar uses in `output` (`cli.json`), not always the payload type name: `Dependencies` is the type `DependencyTree`, `PackagePrune` is `PruneOutcome`, and `SweepReport<SignatureReport>` / `SweepReport<AttestationReport>` are the two roots whose names contain angle brackets (generated as `SignatureReportSweep`, `AttestationReportSweep`, `../ocx/crates/ocx_sdkgen/tests/golden/rust/contract.rs:195-196`).
- `$defs` holds 358 entries: 62 `*Root` wrappers, 72 scalar enums (71 string, 1 integer), 14 tagged unions, 192 structs, 18 other (11 string aliases, 3 array aliases, 2 map/object aliases, `ByteSize`, `OpaqueJson`). Counted with a reader script; the generated Rust golden has 280 `pub struct|enum` items in `types.rs` because inline enums become types named `<Owner><Field>` (`../ocx/crates/ocx_sdkgen/src/ir.rs:397-406`).
- Every `*Root` wrapper is an `object` with `required` starting with `schema_version`, and `properties.schema_version = {type: integer, const: N}`. Wrappers are never referenced from another `$def` (ADR root convention 3, `adr_ocx_interface_contract.md:275`). N per root: 42 roots at 2, 13 at 1, 7 at 3. Examples: `AboutRoot` (line 9482, const 2), `VersionDataRoot` (line 12272, const 2).
- A report root's payload is the wrapper's properties minus `schema_version` (`ir.rs:121-127`, `Root.payload`).
- List roots are `{schema_version, items: [...]}`; the 4 former maps and 2 unions were reshaped in phase 1 (ADR `:186`).

How constructs are expressed (the allowlist, `../ocx/crates/ocx_sdkgen/src/subset.rs:12-39`; ADR table `adr_ocx_interface_contract.md:341-351`):

| Construct | Wire form in the documents | Source |
|---|---|---|
| Struct | `{type: object, properties, required}`; unknown properties are ignored; `additionalProperties: false` is refused | `ir.rs:351-353,425` |
| Optional field | a property absent from `required`; omitted when unset, never `null`; no nullable form exists | ADR `:347`, `ir.rs:70` |
| Scalar enum | `{type: string\|integer, x-ocx-enum: [{value, description, name?, category?, exit_code?}], x-extensible-enum: true}`; the list is documentation of known values, the type stays open | `subset.rs:41-47`, e.g. `reports.json:5473` `PathKind`, `errors.json:88` `ExitCode` |
| Tagged union | `oneOf` of object arms, each requiring `type` with a string `const`, plus exactly one arm marked `x-ocx-unknown-variant: true` whose `type` is `not: {enum: [<all known tags>]}`; arms may carry a `$ref` (struct fields are flattened in) and a shared `properties` block at the union level (`Var`) | `subset.rs:109-131`, `ir.rs:442-485`, e.g. `reports.json:2324` `EntrySource` |
| Map | `additionalProperties: <schema>`; `additionalProperties: true` is a map of opaque JSON | `ir.rs:423-436`, `Integrations` at `reports.json:3271` |
| Opaque JSON | `{"x-ocx-opaque": true}`; publisher data, preserved byte for byte, may hold `null` and any key spelling | `reports.json:2425` `OpaqueJson`, ADR `:347` |
| Array | `{type: array, items}`; `minItems` and `uniqueItems` are only partly allowed | `subset.rs:12-39` |
| Alias | a named `$def` of a primitive: `Digest`, `PackageRef`, `PinnedPackageRef`, `PackageVersion`, `Timestamp`, `ByteSize`, `AbsolutePath`, `RelativePath`, `RegistryHost`, `RedactedUrl`, `Platform` (the vocabulary list `subset.rs:54-66`) | ADR `:355-367` |

Vocabulary on the wire (`reports.json`): `Digest` is a string matching `^sha(256|384|512):[0-9a-f]+$` (line 800); `PackageRef` is `registry/repository[:tag][@digest]` (a string); `PinnedPackageRef` is `registry/repository[:tag]@digest`; `Timestamp` is `format: date-time` with pattern `^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$`, whole seconds, UTC (line 343); `ByteSize` is `integer`, `minimum 0`, `maximum 9007199254740991` (line 2635); `Platform` is an OCI platform object with the dotted keys `os.version` and `os.features` (line 270); `AbsolutePath` is a string in the host's native spelling.

Integer constraints present in `reports.json` (census over all `type: integer` nodes): 62 are the `schema_version` consts (no bounds); 53 carry `0..9007199254740991`; 11 carry `0..4294967295`; 3 carry `int32` (`-2147483648..2147483647`: `RunSummary.exit_code`, and the `HandoffFailure` arms `exited.exit_code` and `signalled.signal`); 3 carry `0..255` (one is the `BundleMetadataVersion` integer enum, whose only known value is 1). `errors.json` has `schema_version` with `0..4294967295` and `ExitCode` with `0..255`. There is no `type: number` anywhere; no float needs decoding.

Hazards for a generator, from the data (read from the two files by script):
- Two property names are not Java identifiers: `os.features`, `os.version` (on `Platform`).
- Four property names are Java keywords: `interface`, `package`, `private`, `short`.
- Type names that collide by simple name with common JDK types if both are imported: `List`, `Path`, `Env`, `Var`, `Constant`, `Metadata`, `Layer`, `Resolution`, `Entrypoint`, `Bundle` are all `$def` names in `reports.json`. No `java.lang` name collides.
- The Rust backend reserves names its template uses unqualified (`RESERVED_TYPES`, `rust.rs:44-60`, applied at `:764`); a Java backend needs its own list.
- An enum value spelled `unknown` must not take the catch-all's name; the IR renames it `UnknownValue` (`ir.rs:224-254`). Enum values are all snake_case ASCII; none needed quoting (checked).

### 1.2 `errors.json` (the error document)

- `$id` `https://ocx.sh/schemas/errors/v2.json` (line 3181), title `ErrorDocument`, `required: [schema_version, command, exit_code, error]`. The version of this document is the major of its `$id` (`../ocx/crates/ocx_sdkgen/src/versions.rs:70-79`), also the `schema_version` const (2).
- `$defs` (6): `ErrorBody` (34), `ErrorContext` (66), `PackageRef`, `ExitCode` (88), `ErrorCategory` (181), `ErrorDetail` (243).
- Envelope fields: `schema_version` (integer, const 2), `command` (string, the failed command's words joined by one space, empty when the command line named none), `exit_code` (`ExitCode`, an open integer enum), `error` (`ErrorBody`).
- `ErrorBody`: `kind` (`ErrorCategory`, required), `detail` (`ErrorDetail`, optional), `message` (string, required), `retryable` (boolean, required), `context` (`ErrorContext`, required, possibly `{}`).
- `ErrorContext`: optional `identifier`, `source`, `target`, each a `PackageRef`. Only a sign, verify or copy failure fills it (`../ocx/crates/ocx_cli/src/error_document.rs:112-140`).
- The error document is printed pretty, on stdout, under `--format json`, including for clap usage errors and context-init failures (ADR `:274`, `:176`).

### 1.3 `cli.json` (the grammar)

- Top level keys: `schema_version` (1, line 2), `root` (line 3), `env` (line 17292, 154 entries), `retired` (line 19041, 2 rows), `removed` (line 19055, 12 rows). A JSON Schema of the document exists as `tests/golden/cli-schema.json` (18 KB); the SDK does not read it.
- A command node: `path` (list of words), `version` (integer; 0 for a group), `summary`, `hidden`, `stability` (`stable`, `experimental`, `internal`), `aliases`, `external_subcommands`, `output` (list of output modes), `args`, `groups`, `commands`. There are 88 nodes, 78 with `version > 0`.
- Output modes (`ir.rs:700-707`): `{type: report, root}`, `{type: report_then_fail, root}`, `{type: empty}`, `{type: passthrough}`, `{type: shell_stream}`, `{type: raw_document}`. A command lists one or several.
- An argument node: `id`, `long` or `position` (exactly one, `ir.rs:815-820`), `short`, `value` (`{type: switch|string|path|identifier|platform|integer|choice, choices?}`), `value_name`, `required`, `required_unless`, `num_args {min,max}`, `repeatable`, `global`, `hidden`, `stability`, `default`, `requires`, `conflicts`, `overrides`, `require_equals`, `allow_hyphen_values`, `last`, `trailing_var_arg`, `value_terminator`, `stdin_secret`, `help`, `env`, `deprecated`. Value-type census over all arguments: 209 switch, 113 string, 65 path, 42 identifier, 39 choice, 32 platform, 6 integer.
- The generator exposes only non-hidden, non-deprecated arguments of non-hidden, non-deprecated commands with `version > 0` (`ir.rs:813,867`). A choice's hidden values are dropped (`ir.rs:828-834`). `multiple` is `repeatable || num_args.max is unbounded or > 1`, never for a switch (`ir.rs:843-844`).
- The root's 15 arguments are the global options. The Rust backend owns three of them (`format`, `json`, `quiet`; `rust.rs:30`), so `GlobalOptions` has 12 fields: `config`, `project`, `global`, `remote`, `offline`, `frozen`, `jobs`, `index`, `blob-dir`, `blob-cache-dir`, `log-level`, `color` (`../ocx/crates/ocx_sdkgen/tests/golden/rust/commands.rs:152-175`). Only `remote`, `offline`, `frozen`, `format`, `json`, `quiet`, `color` are marked `global: true` in the document; the others belong to the root only but the SDK still places them before the subcommand.
- Versions: the contract version of a command is its `version`; the version of a root is its wrapper `const`; the errors version is the `$id` major (`versions.rs:56-129`).

### 1.4 Companion documents the SDK may meet

- `vendor-manifest.json` (47 KB, `$id` `.../vendor-manifest/v1.json`, `schema_version` const 1, gated as class `output`, `contract.toml`): the file `ocx vendor` writes as `manifest.json` into the vendor directory. Top level: `schema_version`, `platform`, `packages` (the inspect shape), `env` (`EnvEntry` list), `vendor` (`VendorTree`: `link_modes`, `packages` with `package_dir`=`p/<HEX16>`, `content_dir`=`<package_dir>/c`, optional `entrypoints_dir`, `symlinks`, `hardlinks`; `launchers` with `name`, `launcher_path`=`l/<name>[.exe]`, `record_path`=`l/<name>.launch`). Every path in `vendor` is relative to the vendor directory and `/`-separated. The generator reads it only as optional input (`../ocx/crates/ocx_sdkgen/src/lib.rs:94,130-135`).
- `execution-record.json` is the camelCase record of `ocx exec --records-dir`; borrowed launcher envelope (`contract.toml`), not needed for decoding reports.
- `contract/baseline/` holds the previous release (`RELEASE` = `v0.6.8`) and `contract/ledger.toml` (2856 lines, 404 `[[break]]` rows) records the breaks acknowledged since (see [section 5.4](#54-the-ledger-and-additive-versus-breaking)).

## 2. Decode rules a runtime must implement

Each rule names its source. "Corpus case" names the case that proves it.

| # | Rule | Source | Corpus case |
|---|---|---|---|
| D1 | Ignore unknown object properties at every level; never reject them. | ADR root convention 5 `adr_ocx_interface_contract.md:277`; `ir.rs:52` | `synthetic_unknown_property` |
| D2 | A scalar enum keeps a value it does not know, verbatim, in an unknown arm (`Unknown(String)` or `Unknown(i64)`), and writes it back unchanged. A known value maps to its entry. | ADR Enum policy `:333`; `types.rs` `ConfigUpdateStatus` (`../ocx/crates/ocx_sdkgen/tests/golden/rust/types.rs:2287-2344`) | `synthetic_unknown_enum_value`, `synthetic_unknown_error_detail` |
| D3 | A tagged union dispatches on the string `type`. A known tag decodes its payload; a known tag with a malformed payload is a decode error that names the tag, never an unknown arm. An unknown tag keeps the whole object. A missing or non-string `type` is a decode error (`a union object needs a string type`). | `types.rs:6852-6890`, `wire.rs:107-114` | `synthetic_unknown_union_tag` |
| D4 | An optional field that is absent stays unset; it is neither `null` nor a default, and a re-serialised model omits it. | ADR `:347`; `ErrorBody.detail` (`types.rs:3567-3579`) | `synthetic_omitted_optional`, `synthetic_error_without_detail` |
| D5 | A required field that is absent, or any field of the wrong JSON type, is a decode error. (Rust: serde without `default`; only `Option` fields get `default`.) | `types.rs:3567-3579` | none |
| D6 | Integers stay exact to 2^53-1 (`9007199254740991`). Read JSON integers as 64-bit integers, never through a double. | ADR vocabulary `:362`; `ByteSize` `reports.json:2635` | `synthetic_size_max_safe_integer` |
| D7 | Opaque JSON (`x-ocx-opaque`, `additionalProperties: true`) is kept as a generic JSON value and re-serialised unchanged. | ADR `:347` | none |
| D8 | A root's `schema_version` must equal the version the SDK was generated for; otherwise refuse with a contract mismatch (subject, expected, found; a missing or non-integer value counts as found 0). Check before decoding the payload. | `runtime.rs:668-692` | `synthetic_schema_version_mismatch` |
| D9 | Unknown exit codes and unknown error slugs and categories degrade to an unknown arm; success is closed over exit 0 alone. | `exit.rs:13-17`, `types.rs:6154-6247` | `synthetic_unknown_error_detail` |
| D10 | A status enum counts as success only for its listed known values; an unknown or any other value is not success. The six status types are `AttestationStatus` (`succeeded`), `CapabilityStatus` (`passed`), `ListingStatus` (`succeeded`), `ScriptStatus` (`passed`), `SlotStatus` (`unchanged`), `SweptStatus` (`succeeded`). The exit code stays authoritative. | `rust.rs:34-41`, `exit.rs:636-681`, ADR `:333` | none |

Wire-level facts a decoder also needs:

- Timestamps are RFC 3339 UTC with `Z`, whole seconds (`reports.json:343`). The corpus pins `1970-01-01T00:00:00Z` through `fields` in `captured_version`; a decoder must not reformat it.
- A decoded model re-serialises to JSON for the `fields` and `absent` checks (section 3.3). The re-serialisation writes enum values as sent and omits unset optionals.
- `to_value` of an unknown union arm is the original object; of an unknown enum arm the original scalar.
- A union object may carry unknown properties beside a known tag; they are ignored (the known arm's own struct ignores them).
- JSON pointers in `unknown` are RFC 6901 with `~` as `~0` and `/` as `~1`; array items use their zero-based index; the pointer of an unknown union arm addresses the whole object; the list is sorted (`wire.rs:27-34,42-55`).

Envelope shape of a report: the document is the root object itself, `schema_version` first, then the payload fields; there is no wrapper and no `command` or `exit_code` in a report (ADR `:271-276`). A report root has no top-level `error` property, so the presence of `command`, `exit_code` and `error` identifies an error document (`runtime.rs:653-665` tests exactly those three keys).

Envelope shape of an error document: see section 1.2. Example from the corpus (`../ocx/crates/ocx_schema/contract/conformance/captured_error_context_identifier/instance.json`): `{"schema_version":2,"command":"package sbom","exit_code":81,"error":{"kind":"permission_denied","detail":"index_resolution_blocked","message":"...","retryable":false,"context":{"identifier":"ocx.sh/x"}}}`.

## 3. The corpus

### 3.1 Layout and counts

Home: `../ocx/crates/ocx_schema/contract/conformance/` (README at `README.md:1-35`). 72 files: 71 JSON files and the README. Case directories: 35 report cases plus `spawn/`.

- `captured_*` (25): about, clean_empty, config_update_not_configured, env_empty, error_context_identifier, error_invalid_command_line, error_lock_stale, error_no_project, error_not_found, error_offline_index_blocked, error_unknown_subcommand, index_catalog_empty, index_list_unknown_package, lock_empty, logout, package_receipt, pull_dry_run_empty, pull_empty, shell_state, shell_state_verbose, status, update_check_drift, update_unchanged, version, version_verbose.
- `synthetic_*` (10): error_without_detail, index_list_no_match, omitted_optional, report_then_fail, schema_version_mismatch, size_max_safe_integer, unknown_enum_value, unknown_error_detail, unknown_property, unknown_union_tag.
- `spawn/cases.json`: no `expect.json`; the report walk skips any directory without an `expect.json` (`conformance.rs:140`, `conformance_tests.rs:129`).
- Roots covered: About, Clean, ConfigUpdateData, EnvVars, ErrorDocument (10 cases: 8 captured, 2 synthetic), Catalog, LockReport, LogoutResult, PackageReceipt, PullDryRun, WarmedPaths, ShellStateReport, VerboseShellState, StatusReport, UpdateReport, VersionData, VerboseVersionData, SelfUpdateData, Tags. Exit codes exercised: 0, 64, 65, 79, 81, 88.
- Captured instances are real output of a `__testing` build with machine paths rewritten to `/home/conformance/...` and `/work/project`, clocks set to `2026-01-01T00:00:00Z`; three (`captured_error_context_identifier`, `captured_shell_state`, `captured_shell_state_verbose`) are hand-edited. Static files; no gate regenerates them (`README.md:5`).
- Synthetic derivations (README table `:27-38`): each is a captured instance with one deliberate change.

### 3.2 File formats

`instance.json`: exactly the stdout of `ocx --format json <command>`, one pretty-printed JSON document (a report or an error document), UTF-8.

`expect.json` keys (`README.md:10-23`):

| Key | Type | Presence | Meaning |
|---|---|---|---|
| `root` | string | always | a key of `reports` in `reports.json`, or `ErrorDocument` |
| `exit_code` | integer | always | process exit status; harness input together with `instance.json` as stdout |
| `decode` | `"ok"` or `"refused"` | always | |
| `error` | `"contract_mismatch"` | only with `refused` | the only refusal kind |
| `outcome` | `success`, `failed_with_report`, `error_document` | only with `ok` | `success`: report, exit 0. `failed_with_report`: report on stdout, non-zero exit. `error_document`: an `ErrorDocument` |
| `unknown` | sorted list of JSON pointers | only with `ok` | values that must land in an unknown arm; empty when everything is registered |
| `fields` | object pointer to exact value | optional | the decoded model, re-serialised, must carry exactly this value there |
| `absent` | list of pointers | optional | optional fields the re-serialised model must not carry (not `null`, not a default) |

Full set of `expect.json` content in the corpus (all 35 read): `unknown` is `[]` for 31 cases and absent from the one refused case; non-empty only for `synthetic_unknown_enum_value` (`["/status"]`), `synthetic_unknown_union_tag` (`["/handoff"]`), `synthetic_unknown_error_detail` (`["/error/detail","/error/kind"]`). `fields`: `captured_version`, `captured_version_verbose` (`/commit/committed_at` = `"1970-01-01T00:00:00Z"`), `synthetic_size_max_safe_integer` (`/watch_set/0/size` = `9007199254740991`), `synthetic_unknown_enum_value` (`/status` = `"paused_by_aliens"`), `synthetic_unknown_property` (`/default_registry` = `"ocx.sh"`), `synthetic_unknown_union_tag` (`/status` = `"installed"`). `absent`: `synthetic_error_without_detail` (`/error/detail`), `synthetic_omitted_optional` (`/build`, `/channel`, `/ci`, `/commit`, `/shell`). `outcome` `failed_with_report` (exit 88): `captured_update_check_drift`, `synthetic_report_then_fail`. Refused: `synthetic_schema_version_mismatch` (`schema_version` 3 against the expected 2 for `About`).

Instance bodies of the interesting synthetic cases:
- `synthetic_unknown_enum_value`: `{"schema_version":2,"status":"paused_by_aliens","drift":false,"blocked":false}`, root `ConfigUpdateData`.
- `synthetic_unknown_union_tag`: `{"schema_version":2,"status":"installed","from":"0.6.0","to":"0.6.1","handoff":{"type":"gravity_failure"}}`, root `SelfUpdateData`; `handoff` is the union `HandoffFailure`.
- `synthetic_unknown_error_detail`: `error.kind` = `future_kind`, `error.detail` = `future_slug`, exit 65.
- `synthetic_error_without_detail`: no `detail` key, `kind` `usage_error`, exit 64.
- `synthetic_report_then_fail`: an `UpdateReport` with one change row and `metadata_changed: true`, exit 88.
- `synthetic_size_max_safe_integer`: a `VerboseShellState` whose `watch_set[0].size` is `9007199254740991`.

### 3.3 How a runner decides pass or fail (the Rust algorithm, two copies)

Source: `../ocx/crates/ocx_sdkgen/tests/conformance.rs:61-133` and the identical `../ocx-sdk-rust/src/conformance_tests.rs:50-122`. Per case directory:

1. Read `instance.json` bytes and parse; read `expect.json`.
2. Build a `Raw {exit_code: ExitCode::from_value(expect.exit_code), stdout: instance bytes, stderr: empty, command: "conformance"}`.
3. `decode_root(root, instance)`: look up the root name; check `schema_version` (D8); decode.
4. If `decode == "refused"`: require `expect.error == "contract_mismatch"`; require `decode_root` to return a contract mismatch; require `run.into_outcome(root)` to return a contract mismatch too. Stop.
5. If `decode == "ok"`: require `decode_root` to succeed; compare `decoded.unknowns()` (sorted pointers) with `expect.unknown` by list equality; re-serialise the model; for each `fields` pair require `reserialised.pointer(p) == value`; for each `absent` pointer require `reserialised.pointer(p)` to be missing.
6. Outcome: compute `run.into_outcome(root)` and match `expect.outcome`: `success` needs Success; `failed_with_report` needs a Failed outcome whose exit code equals `expect.exit_code`; `error_document` needs an `Ocx` error whose document `exit_code` equals `expect.exit_code`.
7. Collect all problems per case; fail the test listing every failing case.
8. Floors: at least 35 cases found (`CASE_FLOOR`, `conformance.rs:34`; `DECODE_FLOOR`, `conformance_tests.rs:18`), so a wrong directory cannot pass vacuously.

The outcome logic (`Raw::into_outcome`, `runtime.rs:212-224`, plus `parse_error_document` `:653-665` and `failure` `:640-650`):
- exit 0: decode as the named root (version check then decode), result Success.
- non-zero exit: if stdout parses as JSON and carries `command`, `exit_code` and `error`, then check the error document's version (2) and decode it, giving an `Ocx` error (D8 failure gives a contract mismatch instead). Else if stdout is non-empty, decode it as the named root and return Failed(report, exit). Else return an `Exited` error (status, stderr, command).

Where the corpus is read from: the Rust SDK reads its vendored copy `tests/conformance/` (with a `PROVENANCE` file); it does not read `SDKGEN_CORPUS` at test time. `scripts/corpus_check.py` (`../ocx-sdk-rust/scripts/corpus_check.py`) separately checks the vendored copy against the package (section 10). The Java discussion says the Java tests read `SDKGEN_CORPUS` and the vendored copy is byte-compared (`.agents/discussions/java-sdk-bootstrap.md:255`): that differs from the Rust pattern and is a design choice for the architect.

Vendored copy state: `../ocx-sdk-rust/tests/conformance/` is byte-identical to `../ocx/.../conformance/` plus the `PROVENANCE` file (`diff -rq`, same 71 files). Its `PROVENANCE` header: `commit: ed31c216211b7c622c5f22ea5a46c0091e51788b`, `generator: ghcr.io/ocx-sh/ocx/sdkgen:0.7.0-canary_20261217191837@sha256:ee4496ba...20fed34`, `repo`, `source: crates/ocx_schema/contract/conformance`, then one `<sha256>  <relative path>` per file (`../ocx-sdk-rust/tests/conformance/PROVENANCE:1-8`).

## 4. `spawn/cases.json`

File: `../ocx/crates/ocx_schema/contract/conformance/spawn/cases.json` (6187 bytes). Top level: `description` (line 2) and `cases` (array of 14).

Case schema (each key required):
- `name`: string.
- `parent`: list of `[key, value]` string pairs, the SDK process environment.
- `caller`: list of `[key, value]` pairs the caller passed explicitly; here, and only here, `value` may be `null`, which removes the variable.
- `binary`: string, the absolute path the SDK runs.
- `child`: list of `[key, value]` pairs, the expected child environment, compared as a set, without regard to order (the Rust runners sort both sides, `spawn_conformance.rs:80-85`).

The rule it encodes (file `description`; ADR `adr_ocx_interface_contract.md:403-419`):
1. The child environment starts as the parent snapshot, unchanged and in the parent's order. Inherited `OCX_*` and `__OCX_*` pass through; the SDK strips nothing.
2. Each caller pair is applied in order: it removes any parent entry of the same name, then adds itself when its value is not `null`. Names compare exactly; on Windows in any letter case, for removal and replacement alike (`spawn.rs:66-72`).
3. Last, every entry named `OCX_BINARY_PIN` in any letter case is removed, in all platforms, and `OCX_BINARY_PIN=<binary>` is appended. A caller `null` for the pin does not remove it. Names that merely resemble the pin (`OCX_BINARY_PIN_OLD`, `XOCX_BINARY_PIN`, `OCX_BINARY`) are kept (`spawn.rs:48-63`).

The 14 cases: `plain_parent_is_inherited_and_pin_is_added`, `env_state_passes_through`, `inherited_ocx_variables_pass_through`, `mixed_case_ocx_keys_pass_through`, `mixed_case_pin_is_replaced_not_duplicated`, `mixed_case_caller_pin_is_replaced_not_duplicated`, `names_that_only_resemble_the_pin_are_kept`, `caller_pairs_are_added`, `caller_pair_replaces_the_inherited_one`, `caller_env_state_replaces_the_inherited_one`, `pin_is_the_sdk_binary_whatever_the_parent_or_caller_say`, `caller_null_removes_the_inherited_one`, `caller_null_does_not_remove_the_pin`, `empty_parent`.

Three concrete cases:
- `caller_null_removes_the_inherited_one`: parent `PATH=/usr/bin`, `OCX_IDENTITY_TOKEN=ambient`, `OCX_IDENTITY_TOKEN_FILE=kept`; caller `OCX_IDENTITY_TOKEN=null`, `NEVER_SET=null`; binary `/opt/ocx/bin/ocx`. Expected child: `PATH`, `OCX_IDENTITY_TOKEN_FILE=kept`, `OCX_BINARY_PIN=/opt/ocx/bin/ocx`. Shows removal is by exact name (the `_FILE` variant survives) and that removing an absent name is a no-op (`cases.json:133`).
- `mixed_case_pin_is_replaced_not_duplicated`: parent `Path`, `Ocx_Home`, `ocx_offline`, `__Ocx_Env_State`, `ocx_binary_pin=C:\old\ocx.exe`; binary `C:\ocx\ocx.exe`. Expected: the old lowercase pin is gone and one `OCX_BINARY_PIN=C:\ocx\ocx.exe` is appended, other mixed-case keys untouched (`cases.json:61`). The pin removal ignores case on every platform because the case runs on Linux in the Rust harness.
- `caller_pair_replaces_the_inherited_one`: parent `OCX_HOME`, `EDITOR=vi`; caller `OCX_HOME=/srv/ocx`, `EDITOR=ed`. Expected `EDITOR=ed`, `OCX_HOME=/srv/ocx`, pin; order irrelevant.

What the corpus does not cover (read the file and both harnesses): no argv case, no stdin-secret case, no output limit, no timeout, no cancellation, no process-tree kill, no binary-resolution case, no case with a caller key differing only by case on a case-sensitive host. These rules live in prose and in the Rust template only (`wire.rs`, `spawn.rs`, `runtime.rs`); SDK-SPAWN-01's "spawn by the table" is verified only for the environment. SDK-SPAWN-01 as written (`.claude/rules/ocx-sdk.md` row 4) also asks for no shell, secrets on stdin, bounded output and cancellation, so the Java SDK needs its own tests for those with no shared case to copy.

The Rust spawn behaviour the table does not encode, which the Java SDK must still honour (rule 4 and ADR `:400-401`), taken from the template:
- argv: `--format=json`, then the global options, then the command's words, then the command's flags in grammar order, then positionals, then `--` and operands when the command has terminator operands (`runtime.rs:489-497`, `wire.rs:189-303`, `commands.rs:259-267,1142-1157`). Every flag value is one `--long=value` token (an empty value is `--long=`); a switch is `--long` only when true; a choice value outside the visible choices is refused before spawn; a positional that is empty or starts with `-` is refused unless the grammar allows hyphen values; a required argument left out is refused; the first refusal wins and surfaces as `InvalidArgument{arg, reason}`.
- stdin: closed (`/dev/null`) unless the command takes a `stdin_secret` flag; then the flag name goes in argv and the bytes go to the child's stdin from a writer thread; only one stdin secret per call; the secret's `Debug` prints `<redacted>` (`wire.rs:116-136,229-238`, `spawn.rs:103-136`). The six `stdin_secret` flags are `identity-token-stdin` on `config push`, `index sign`, `package attest`, `package sign`, `patch push`, and `password-stdin` on `login`; all are `switch` typed in `cli.json`.
- no shell: `Command::new(binary).args(...)` with `env_clear()` then the computed environment (`spawn.rs:98-109`).
- limits: defaults `max_stdout` 64 MiB, `max_stderr` 4 MiB, `cancel_grace` 5 s, `timeout` none (`runtime.rs:243-252`); the pipes are drained on separate threads and one byte over the cap kills the process and returns `OutputTooLarge{stream, limit}` (`spawn.rs:203-224`); polling interval 5 ms (`spawn.rs:20`).
- cancel and timeout: interrupt (SIGINT to the process group on Unix; no interrupt on Windows, kill at once), wait `cancel_grace`, then kill the whole tree (own process group on Unix, kill-on-close Job Object on Windows), reap, return `Cancelled` or `TimedOut{timeout, command}` (`spawn.rs:138-161,265-288`). After exit, the pipes get at least 1 s (`DRAIN_FLOOR`) to close before the call fails with a spawn error "the output stayed open after ocx exited" (`spawn.rs:22,226-259`).
- a passthrough call stays in the caller's process group unless it has a deadline or a cancel token (`spawn.rs:110`).
- binary resolution: explicit path made absolute once; discovery order `OCX_BINARY_PIN`, then the first `ocx` (`ocx.exe` on Windows) on an absolute `PATH` entry; empty or relative entries are skipped (`runtime.rs:354-362,700-718`).
- stderr of a successful command is not in the report; an optional handler receives it per process (`runtime.rs:425-436`, ADR amendment `:417`).
- `Debug`/string output hides values set through `with_secret_env` and any declared secret variable name (`runtime.rs:303-326`).

## 5. Handshake and version rules

### 5.1 The handshake

- Command: `ocx --format=json version`, with no global options and no other flag (`runtime.rs:456-461`). Output root `VersionData` (`reports.json:12272`), version const 2, exit 0 required.
- `VersionData` fields: `schema_version`, `version` (string, the ocx version), optional `cargo_pkg_version`, `channel`, `commit`, `build`, `ci`, and required `contract`: `{errors: integer, commands: map<integer>, reports: map<integer>}` (`ContractVersions`, `reports.json:9352`). `commands` is keyed by the command's words joined by one space; `reports` by root name.
- Algorithm (`runtime.rs:456-486`): spawn, require exit 0 (else the failure path), parse JSON; read `version` as a string (default `"unknown"`); if the document has no `contract` key, return `Unsupported{found, minimum}`; check `schema_version` equals the generated `VersionData` version, else `ContractMismatch`; decode `VersionData`. The result is cached for the life of the client (`OnceLock`); a clone made after the first call shares nothing new and does not run `version` again (ADR C-009, `adr_ocx_sdk_rust_architecture.md:716`).
- ADR statement: handshake "over `ocx --format json version`; minimum `ocx` = the contract release recorded in the generated `contract` table; a command whose own version or any output root version differs is refused before spawning" (`adr_ocx_interface_contract.md:398`).

### 5.2 What "refuse before spawn" compares

Per command call, before the command's own process (`runtime.rs:499-524`, `verify`):
1. the error document version: generated `ERRORS` (2) against `handshake.contract.errors`;
2. the command's version: generated `COMMANDS[command]` against `handshake.contract.commands[command]`;
3. each report root in the command's output modes: generated `REPORTS[root]` against `handshake.contract.reports[root]`.

Comparison is strict equality of integers, not `>=`; a key the binary does not report counts as found 0 and refuses. Failure is `ContractMismatch{subject, expected, found}`. After the process runs, the decoded document's own `schema_version` is checked again (D8). A command the SDK does not know has version 0 in the generated lookup, which no binary reports (`contract.rs:204-209`).

The handshake is a compatibility check and not a trust boundary (ADR `:401`).

### 5.3 Where the minimum and the contract versions come from

- Contract versions: generated from the three documents (`versions.rs`), embedded as constants `ERRORS`, `COMMANDS` (78 pairs), `REPORTS` (62 pairs) in the backend's contract file (`contract.rs:25-192` in the Rust golden).
- The minimum release: a hand constant in the generator, `const MINIMUM_OCX: &str = "0.6.4"` (`../ocx/crates/ocx_sdkgen/src/rust.rs:28`), emitted as `contract::MINIMUM_OCX` (`contract.rs:24-25`). It is used only in the message of `Unsupported`, raised when the `version` document has no `contract` key. No code compares a version string with it.
- Refusal of an older binary actually happens through the version equality in 5.2. The 0.6.8 baseline has `VersionDataRoot.schema_version` const 1 (`../ocx/crates/ocx_schema/contract/baseline/reports.json`, read) and errors `$id` `v1` with 13 exit codes; the 0.7.0 golden has const 2, errors v2 and 14 codes, so a 0.6.8 binary fails the `VersionData` check inside the handshake, before any command.
- The Rust SDK adds hand metadata: `[package.metadata.ocx-sdk] minimum-ocx = "0.7.0"`, `tested-ocx = "0.7.0"` (`../ocx-sdk-rust/Cargo.toml:54-55`), `TESTED_OCX` in bootstrap (`../ocx-sdk-rust/src/bootstrap/mod.rs:34`), and provision's `min_version` check (`bootstrap/discover.rs:211-214`). Those serve provision, not the handshake.
- Integration refusal test in Rust: a binding table decides `accept` or `refuse` per `ocx.sh/ocx/cli` binding by comparing the binding's core version with `tested-ocx` (`../ocx-sdk-rust/scripts/binding_plan.py:36-46`), exported as `OCX_SDK_TEST_EXPECT`, `OCX_SDK_TEST_BINARY`, `OCX_SDK_TEST_CORE`; `older_binding_is_refused` expects every probe to fail with `ContractMismatch` or `Unsupported` before running (`../ocx-sdk-rust/tests/integration.rs:36-39,68-`; plan step INTEG.4 `.agents/plans/plan_ocx_sdk_rust.md:782`).
- Request-side version pinning was weighed and deferred (ADR `:290`).

### 5.4 The ledger and additive versus breaking

- `contract/ledger.toml` holds `[[break]]` rows `{document, subjects, rule, pointer, reason}` acknowledging each break against `contract/baseline/` (previous release, currently `v0.6.8`); a listed root or command carries baseline + 1; rule `doc` bumps nothing, `semantic` bumps (`ledger.toml:1-33`, ADR `:279-290`). 404 rows exist now. The rows are for programs deciding SDK-API-01: additive changes need no row and no bump (new field, new root, new enum value, new union variant, new command, new optional flag, new public env, ADR `:283`).
- `ocx` cuts `task contract:rotate` after a release tag and truncates the ledger; baseline rotation and tag naming are owner acts (ADR `:298`).
- An `OCX_*` variable has no version and no ledger entry kind; a program diffs the variable's published fields in `cli.json` between two releases (ADR `:379-394`).
- `contract/KNOWN-MISSES.md` lists what no gate sees: the index wire, OCI manifests, state files under `OCX_HOME`, an env var's changed meaning, behaviour at an unchanged spelling, six persisted TOML documents.

## 6. Exit codes and error slugs

### 6.1 `ExitCode` (14 members, `errors.json:88`)

Entries carry `value`, `name`, `description`, `category`. The type is an open integer enum, `minimum 0`, `maximum 255`.

| Code | Name | `error.kind` | Meaning |
|---|---|---|---|
| 0 | `Success` | internal (table default) | the command succeeded |
| 1 | `Failure` | internal | failed, no more specific code |
| 64 | `UsageError` | usage_error | invalid command line |
| 65 | `DataError` | data_error | malformed input or failed verification |
| 69 | `Unavailable` | unavailable | a service is unavailable; rerunning alone will not help |
| 74 | `IoError` | io_error | filesystem read or write failed |
| 75 | `TempFail` | temp_fail | transient; the same command may succeed on retry |
| 77 | `PermissionDenied` | permission_denied | refused for lack of permission |
| 78 | `ConfigError` | config_error | configuration invalid or incomplete |
| 79 | `NotFound` | not_found | named package, tag, file or resource does not exist |
| 80 | `AuthError` | auth_error | authentication failed or credentials missing |
| 81 | `PolicyBlocked` | permission_denied | local policy or safeguard refused; loosen the flag or pass `--force` |
| 82 | `Unsupported` | unsupported | not supported or not enabled by this registry, forge or build; never retry |
| 88 | `PendingWork` | internal (table default; never in an error document) | a `--check` found work pending; a verdict, not an error |

83 to 87 are retired and never reused (`adr_exit_code_taxonomy.md:41,75`). Exit 88 is the `report_then_fail` case: a report on stdout and exit 88 (`captured_update_check_drift`, `synthetic_report_then_fail`). Success is exit 0 alone; any other known or unknown code is a failure (`exit.rs:13-17`). The generated category lookup returns none for an unknown code (`exit.rs:19-36`).

### 6.2 `ErrorCategory` (11 members, `errors.json:181`)

`usage_error`, `config_error`, `data_error`, `auth_error`, `permission_denied`, `not_found`, `unavailable`, `temp_fail`, `unsupported`, `io_error`, `internal` (entries carry `value`, `name`, `description`). Open string enum.

### 6.3 `ErrorDetail` slugs (586, `errors.json:243`)

Entries carry `value` (snake_case slug), `description`, `exit_code` (the code the slug ships under). Open string enum; all 586 values are unique snake_case. Distribution by exit code: 1: 59, 64: 60, 65: 199, 69: 10, 74: 39, 75: 26, 77: 10, 78: 109, 79: 35, 80: 12, 81: 19, 82: 8; none under 0 or 88. The Rust backend generates a method `ErrorDetail::exit_code()` and `ExitCode::category()` from these (`exit.rs:19-60`). `error.detail` is optional on the wire (some failures such as an I/O error carry none; `synthetic_error_without_detail`) and the slug list grows without a bump.

Examples: `index_resolution_blocked` (81), `lock_stale`-class slugs under 65 (`captured_error_lock_stale`), `registry_transient` and `forge_transient` under 75.

### 6.4 Which errors are retryable

The producer decides, per error document: `error.retryable` is `true` exactly when `kind == temp_fail` (exit 75), read from the kind only and never from the detail (`../ocx/crates/ocx_cli/src/error_document.rs:105-108`, test `retryable_reads_the_kind_only` at `:302`). The 26 slugs under exit 75 are: `config_edit_locked`, `credential_helper_timeout`, `credential_lookup_aborted`, `endpoint_unresolvable`, `forge_non_fast_forward`, `forge_stale_lease`, `forge_transient`, `forge_transport_transient`, `fulcio_unavailable`, `host_resolution_failed`, `index_http_transient`, `key_backend_unavailable`, `merge_request_unconfirmed`, `observe_raced`, `oidc_token_unavailable`, `project_locked`, `prune_index_stale`, `prune_refused_pending`, `prune_tag_still_present`, `registry_transient`, `resolve_timeout`, `short_blob_read`, `singleflight_capacity_exceeded`, `singleflight_timeout`, `transparency_log_unavailable`, `trust_root_fetch_failed`. A process that dies with status 75 and no error document is also retryable in the Rust SDK (`retry.rs:196-201`).

### 6.5 The 13-versus-16 discrepancy

| Number | Where | What it counts | Status |
|---|---|---|---|
| 13 | `../ocx/.claude/artifacts/adr_ocx_interface_contract.md:52` ("`ExitCode` 19 variants ... collapses them to 13 and 11 before the baseline") | the exit codes before 88 was added; `contract/baseline/errors.json` (release v0.6.8) has exactly 13 `ExitCode` entries (read) | stale for 0.7.0 |
| 14 | `../ocx/crates/ocx_schema/tests/golden/errors.json:88` (counted); `adr_exit_code_taxonomy.md:47,180,203` ("The resulting code set (14)", "`errors.json` lists 14 `ExitCode` and 11 `ErrorCategory` entries") | current contract, 0.7.0 | the contract documents show this |
| 16 | `.claude/skills/java-quality-reference/api-and-evolution.md:187` (JAVA-API-14 "one enum of 16 sysexit members ... agreed across sibling SDKs") | not stated; BSD `sysexits.h` has `EX_OK` plus 15 codes 64 to 78 = 16 (my background knowledge, not verified in a repo file; `adr_exit_code_taxonomy.md:36` cites `sysexits.h` as the source of 64-78) | matches no `ocx` document; no sibling ships a 16-member table (the Rust golden `ExitCode` has 14 plus `Unknown`) |

Which the contract documents show: 14 (current golden and taxonomy ADR), with 13 as the v0.6.8 baseline count. Only 8 of the 16 sysexits values (0, 64, 65, 69, 74, 75, 77, 78) appear in the ocx table; 1, 79, 80, 81, 82, 88 are ocx's own. The discussion already recommends the generated exit table (`.agents/discussions/java-sdk-bootstrap.md:240-242`). JAVA-CONC-14 adds that retryability is "a fixed no-argument property on the exception type (or on the exit-code enum), never a constructor parameter" and is retried "inside the spawn or run call" (`concurrency.md:211`), which pulls against SDK-RETRY-01 classifying on the error's command after the error exists; both are guidance texts, not corpus-checked.

## 7. Command classes and the retry clause

### 7.1 Where the classes live

`cli.json` carries no class field. The generator owns two hand tables in `../ocx/crates/ocx_sdkgen/src/command_traits.rs`: `MUTATING` (39 commands, lines 14-54) and `RETRYABLE` (39 commands, lines 58-98), every versioned command in exactly one (test `every_published_command_is_classified_exactly_once`, `:125-139`). A third class, `PASSTHROUGH` (7), is derived from output modes: a command whose `output` includes `passthrough` (`rust.rs:1233-1235`): `exec`, `launcher exec`, `launcher shim`, `package exec`, `package test`, `patch test`, `shell`. `RETRYABLE` includes the passthrough commands, but the runtime never retries them (comment `command_traits.rs:56-57`). The tables are emitted into the SDK as `MUTATING` and `PASSTHROUGH` constants (`contract.rs:98-107,112-156`) and are not part of the corpus. The mutating list names: clean, config push/setup/update/upgrade, direnv init, export, import, index regenerate/sign, init, login, logout, package announce/attest/cascade repair/claim/copy/create/description push/deselect/export/import/prune/push/select/sign/uninstall/vendor, patch freeze/publish/push/sync, remove, self setup/update, shell allow/revoke, vendor. "In doubt: mutating" (`command_traits.rs:11`).

The three classes the task names map to: read-only and cache-filling = `RETRYABLE` minus passthrough (32 commands: about, add, config test/why, direnv export, env, index catalog/list/sync/update, inspect, lock, package cascade check/deps/description pull/env/inspect/install/pull/receipt/sbom/verify/which, patch why, pull, self activate, shell completion, shell state, status, update, upgrade, version); mutating (39); exec or child-running (7, PASSTHROUGH). Note `add`, `lock`, `update`, `upgrade` are classed retryable because a rerun completes the manifest and lock transaction (`command_traits.rs:10-11`), though they write files.

### 7.2 The retry clause and the shared schedule

SDK-RETRY-01 (`.claude/rules/ocx-sdk.md` row 9; `contract.md` § SDK-RETRY-01): retry only an error the wire marks `retryable`; never retry a mutating command by default; never retry a child run through exec or spawn; classify on the error's own command against the generated command classes; share the default schedule. Verification today: none for the shared cases ("planned upstream"); the shared schedule is `unverified: reading heuristic`.

The schedule is written down in the Rust SDK ADR as "the family's shared values from the Python SDK": 3 attempts in total, 1 s initial delay, factor 2, 30 s cap, full jitter (`../ocx-sdk-rust/.agents/adrs/adr_ocx_sdk_rust_architecture.md:366`, C-010 `:720`). Exact semantics (C-010 to C-014, `:720-730`; `../ocx-sdk-rust/src/retry.rs`):
- attempts counts the first call; `0` counts as 1.
- delay before retry n (from 1) is `min(max_delay, initial * 2^(n-1))` with full jitter, uniform in `[0, bound]`; without jitter exactly the bound.
- retryable means an error that is an ocx error document with `error.retryable == true`, or an exited-without-document error with status 75; never `Cancelled`, `TimedOut`, spawn, decode errors; never reads the message.
- a retry also requires: the error's own command is in the generated command list (unknown or empty never retried), not in PASSTHROUGH, and not in MUTATING unless the caller opted in (`with_mutating(true)`).
- `Ok` returns at once, including a `Failed` outcome and any `Raw` exit; the last error returns unchanged.
- a fired cancel token during a wait ends it within 50 ms (slices of 10 ms) with `Cancelled`, and no further call is made.
- a timeout is per attempt (`adr...:335`).

## 8. The environment manifest

Source: `cli.json` `env` (line 17292): 154 entries by visibility: 93 foreign, 57 public, 4 plumbing. Each entry: `name`, `value` (kind), `visibility`, `summary`, `secret`, `accepts_reference`, `propagation` (`user_input` 136, `secret_input` 8, `credential` 5, `hook_local` 2, `binary_pin`, `setup_written`, `state`), `on_invalid` (`default` or `error`), `stability`, optional `choices`, optional `flag`. The SDK uses only Public entries (ADR contract scope `:264`); plumbing is `__OCX_ENV_STATE`, `__OCX_ENV_PWD`, `__OCX_ENV_STOOD_DOWN`, `__OCX_LAUNCHER_DEPTH`. The generator lowers the Public set sorted by name into `EnvVar{name, value, summary, secret}` (`ir.rs:788-799`); the Rust output is `PUBLIC: &[EnvVar]` plus one typed name per entry and an `EnvPattern` for the three `{REGISTRY}` names (`env.rs`).

The 57 public names (alphabetical in the generated file; `*` marks the 7 secrets whose values must not be formatted): OCX_ALLOW_YANKED, OCX_ANNOUNCE_GIT_TOKEN*, OCX_ANNOUNCE_GIT_USERNAME, OCX_ANNOUNCE_TOKEN*, OCX_AUTH_{REGISTRY}_TOKEN*, OCX_AUTH_{REGISTRY}_TYPE, OCX_AUTH_{REGISTRY}_USER, OCX_BINARY_PIN, OCX_BLOB_CACHE_DIR, OCX_BLOB_DIR, OCX_CEILING_PATH, OCX_CONFIG, OCX_CONSENT_NAMESPACES, OCX_CONSENT_PATHS, OCX_DEFAULT_REGISTRY, OCX_EXTRA_CA_CERTS, OCX_FROZEN, OCX_HOME, OCX_IDENTITY_TOKEN*, OCX_INDEX, OCX_INSECURE_REGISTRIES, OCX_JOBS, OCX_KEY_PASSWORD*, OCX_LAZY_MODE, OCX_LAZY_REPORT, OCX_LOG_CONSOLE, OCX_LOG_LEVEL, OCX_MANAGED_CONFIG, OCX_MIRRORS, OCX_NO_CODESIGN, OCX_NO_COMPLETION, OCX_NO_CONFIG, OCX_NO_CONFIG_REFRESH, OCX_NO_CONSENT, OCX_NO_HOOK, OCX_NO_MODIFY_PATH, OCX_NO_PROJECT, OCX_NO_UPDATE_CHECK, OCX_NO_VERIFY, OCX_OFFLINE, OCX_PATCHES, OCX_PATCH_SNAPSHOT, OCX_PROJECT, OCX_QUIET, OCX_RECORDS_DIR, OCX_RECORDS_NAME, OCX_REMOTE, OCX_SELF_UPDATE, OCX_SIGNING_KEY*, OCX_SIGSTORE_TRUSTED_ROOT, OCX_TELEMETRY, OCX_TELEMETRY_HEADERS*, OCX_TOOLCHAIN_ACTIVATE, OCX_TOOLCHAIN_DIR, OCX_TOOLCHAIN_PINNED, OCX_TOOLCHAIN_UPDATE, OCX_UPDATE_CHECK_INTERVAL.

Secrets (`secret: true`): OCX_IDENTITY_TOKEN, OCX_KEY_PASSWORD, OCX_SIGNING_KEY, OCX_TELEMETRY_HEADERS, OCX_ANNOUNCE_TOKEN, OCX_ANNOUNCE_GIT_TOKEN, OCX_AUTH_{REGISTRY}_TOKEN. Rule: `Debug` and logs never show them (ADR `:377`; Rust `Session::var` redacts a declared secret name, `Session::secret` redacts any name, `session.rs:21-45`). The `{REGISTRY}` segment is the registry name with every character outside `[A-Za-z0-9]` replaced by `_`, case kept; the SDK does not compute it (`env.rs` doc of `EnvPattern::fill`).

Session settings versus provision variables (Rust, the model to mirror; SDK-SURF-01):
- Session settings are the Public variables above, set on the child through a typed `Session` that accepts only generated names and passes values through unparsed (`../ocx-sdk-rust/src/session.rs:1-71`; test names `session_names_are_public_env_vars`, `bootstrap_reads_only_its_variables`, `.claude/skills/ocx-sdk-reference/languages.md` Rust table).
- Provision variables are the `OCX_INSTALL_*` installer knobs of `../www-setup`. They are not in `cli.json` (count of `OCX_INSTALL` in `cli.json`: 0). The only machine-readable list in the sibling SDK is the fixture `../ocx-sdk-rust/tests/fixtures/www-setup-knobs.toml` (39 rows; each `name`, `origin`, `class`, `note`). Class `honoured` (bootstrap reads it): OCX_INSTALL_VERSION, _DIST_URL, _MIRROR_URL, _CA_BUNDLE, _FORCE (plus OCX_EXTRA_CA_CERTS and OCX_BINARY_PIN and PATH, XDG_CACHE_HOME, HOME, LOCALAPPDATA, and the proxy names); class `ignored`: OCX_INSTALL_QUIET, _PRINT_PATH, _NO_SMOKETEST, _DOWNLOADER, _REPO, _NO_SETUP, OCX_NO_MODIFY_PATH, GITHUB_PATH; class `session` (the `ocx` child reads it; bootstrap never does): OCX_HOME, OCX_MANAGED_CONFIG, OCX_OFFLINE, OCX_FROZEN, OCX_PATCHES, OCX_PATCH_SNAPSHOT, OCX_REMOTE, OCX_BLOB_DIR, OCX_BLOB_CACHE_DIR, OCX_ALLOW_YANKED, OCX_DEFAULT_REGISTRY, OCX_TELEMETRY. The parity test rejects an entry without a class, an unknown field and a duplicate name (header of the fixture). The installer's protocol (https only, sha256 from the dist manifest, 3 attempts with 1 s then 2 s backoff) is documented in `../ocx-sdk-rust/.agents/research/*bootstrap_surface*` and is outside this note.
- `OCX_BINARY_PIN` is the one public variable the SDK itself writes, always last (section 4).

## 9. Commands in `cli.json` and the tool-loading set

### 9.1 All 78 versioned commands (class from section 7; M = mutating, R = retryable, P = passthrough; mode = how the Rust generator returns it)

Return mode rule (`rust.rs:1237-1258`): exactly one root and only reports with no `report_then_fail` is `Report`; one root with both `report` and `report_then_fail` and exactly two modes is `Outcome`; only `[empty]` is `Empty`; anything else is `Raw` (the caller decodes). Counts: 37 Report, 10 Outcome, 7 Empty, 24 Raw. `package exec`, `exec`, `launcher *`, `shell` are passthrough Raw.

| Command (v) | Class | Mode and root | Purpose |
|---|---|---|---|
| about (1) | R | Report About | version, registry, platform, shell, home |
| add (1) | R | Report LockReport | add bindings to ocx.toml |
| clean (1) | M | Report Clean | remove unreferenced objects |
| config setup (1) | M | Report ConfigSetupData | adopt or clear the managed-config tier |
| config update (1) | M | Outcome ConfigUpdateData | refresh the managed-config snapshot |
| config upgrade (1) | M | Outcome ConfigUpgradeReport | move to the configured successor |
| config why (1) | R | Report ConfigWhyReport | explain configuration layers |
| config test (1) | R | Report ConfigTestData | test a config file |
| config push (2) | M | Report PushReport | push a config as a `config.v2` document |
| direnv init (1) | M | Empty | create `.envrc` |
| direnv export (1) | R | Raw shell_stream | export the toolchain as shell exports |
| index catalog (1) | R | Report Catalog | list repositories |
| index list (2) | R | Report Tags | list versions of a package |
| index update (1) | R | Empty | refresh the local index |
| index sync (1) | R | Raw CatalogPreview or empty | refresh catalogs |
| index regenerate (1) | M | Report RegenerateReport | rebuild a local index catalog |
| index sign (1) | M | Report IndexSignReport | sign a catalog |
| init (1) | M | Empty | create ocx.toml |
| lock (2) | R | Raw LockReport or empty | resolve tags to digests and write ocx.lock |
| login / logout (1) | M | Report LoginResult / LogoutResult | credentials |
| update (2) | R | Raw UpdateReport, VerboseUpdateReport (report and report_then_fail) | re-resolve declared tags |
| upgrade (2) | R | Raw UpgradeReport, VerboseUpgradeReport | move tags to newest release |
| vendor (1, experimental) | M | Report VendorReport | write tools, entry points and manifest to a relocatable directory |
| launcher exec (2) / launcher shim (1) | R+P | Raw passthrough (internal) | run an entry point from a generated launcher |
| package announce (2) / attest (1) / claim (1) / copy (1) / create (1) / push (3) / sign (2) / prune (1) / cascade repair (1) / description push (1) / export (1) / import (1) / select (1) / deselect (1) / uninstall (1) / vendor (1) | M | various | publishing and store mutation |
| package cascade check (1) / deps (1) / description pull (1) / inspect (1) / receipt (1) / sbom (3) / verify (3) / which (1) | R | various | read-only package queries |
| package env (2) | R | Raw EnvVars or shell_stream | resolved env of installed packages |
| package install (2) | R | Report Installs | install packages |
| package pull (2) | R | Report Paths | download into the object store, no links |
| package exec (2) | R+P | Raw passthrough | run a command in the packages' env |
| package test (1) | R+P | Raw passthrough or ScriptRunReport | test a package locally |
| patch freeze/publish/push/sync (1) | M | Report/Outcome | patch registry writes |
| patch test (2) | R+P | Raw | compose a patch rule |
| patch why (1) | R | Report PatchWhyReport | companion attribution |
| pull (2) | R | Raw WarmedPaths or PullDryRun | pre-warm the object store from ocx.lock |
| remove (1) | M | Report LockReport | remove bindings |
| exec (2) | R+P | Raw passthrough | run a command in the project toolchain env |
| env (2) | R | Raw EnvVars or shell_stream | compose and print the toolchain env |
| export (1) / import (1) (experimental) | M | Report ExportReport / ImportReport | offline export and import |
| shell (1) R+P; shell allow / revoke (1) M Empty; shell completion (1) R Raw; shell state (1, internal) R Raw | | | shell integration |
| self activate (1) R Raw; self setup (2) M Report SelfSetupData; self update (2) M Raw | | | self management |
| status (1) | R | Report StatusReport | show what ocx.toml and ocx.lock declare |
| inspect (1) | R | Outcome InspectReport | what the project toolchain resolves to |
| version (1) | R | Raw VersionData or VerboseVersionData | version, contract |

(`ocx.toml`-level aliases: `exec` has alias `x`; `package exec` has alias `x`. Removed spellings: 12 rows in `removed` such as `run` becoming `exec` and `package describe` becoming `package description push`; two retired env names. There is no top-level `install`; installing is `package install`, `pull` or `lock --pull`.)

Output of the full list was produced by script from `cli.json`; the table above is grouped where rows repeat a pattern. Exact per-command modes are in `cli.json` under each node's `output`.

### 9.2 The loading set for a build-tool plugin

All commands take the argv shape of section 4. Global options go before the subcommand; `--format=json` is always added by the SDK.

Global options (`cli.json:3-` root `args`, 15; the SDK-exposed 12): `--config=<path>` (env OCX_CONFIG), `--project=<path>` (OCX_PROJECT; conflicts with `--global`), `--global` (switch), `--remote`, `--offline`, `--frozen` (conflicts with `--remote`), `--jobs=<int>`, `--index=<path>`, `--blob-dir=<path>` (repeatable), `--blob-cache-dir=<path>`, `--log-level=<trace|debug|info|warn|error|off>`, `--color=<auto|always|never>`. SDK-owned: `--format`, `--json`, `--quiet`.

**`ocx lock`** (v2; Raw: `LockReport` or empty). Flags: `--check` (verify the lock is current and exit), `--pull`/`--no-pull` (materialise resolved packages; override each other), `--purge`/`--no-purge`, `--platform=<platform>` (`-p`). Reads `ocx.toml` of the project (discovered from the cwd or `--project`) and writes `ocx.lock`. Report `LockReport` (`reports.json`, `LockReportRoot` v2): `items: [LockEntry]` with `name` (the binding key), `group` (`default` or the `[group.*]` key), optional `digest` (the host platform's leaf digest; absent when none or more than one leaf fits), and `platform_digests: map<Digest>` keyed by the canonical platform string (`os/arch[/variant][+feature,...]` or `any`) (`reports.json:3331`). `add` and `remove` return the same report.

**`ocx pull`** (v2; Raw: `WarmedPaths` or `PullDryRun`). Flags: `--dry-run`, `--group=<name>` (repeatable, `-g`), `--platform` (`-p`), `--lazy-mode=<never|always>` (env OCX_LAZY_MODE), `--consent`/`--no-consent`, positional `names...` (bindings to pull; all in scope when omitted). Report `WarmedPaths`: `items: [WarmedPath]` with `identifier` (PackageRef, no digest), `pinned_identifier` (PinnedPackageRef), `digest`, `path` (the directory now on disk; for a deferred package this is a shim tree, see `kind`), `kind` (`PathKind`: `package` or `shim`); plus `advisories: [LazyAdvisoryReport]`. Dry run: `PullDryRun` `items: [DryRunEntry{identifier, pinned_identifier, digest, status (unchanged|would_pull), path?}]`.

**`ocx exec`** (v2, passthrough; alias `x`). Flags: `--group` (`-g`, repeatable), `--isolate` (conflicts with `--clean`), `--clean`, `--env=<NAME|KEY[:TYPE[:SEP]]=VALUE>` (repeatable), `--lazy-mode`, `--pinned`/`--no-pinned`, `--records-dir=<dir>`, `--records-name=<template>`, `--with=<identifier>` (repeatable; a package ocx.toml does not pin), `--consent`/`--no-consent`, positional `names...` (binding names, optional), then `--` and the required `argv...` (hyphen values allowed, `last`). Returns `Raw`: the child's exit and bytes; an error document on stdout is recognised only when it strictly decodes as ocx's own error document for the command (`runtime.rs:614-637`). No report.

**`ocx env`** (v2; Raw: `EnvVars` or shell_stream). Flags: `--group`, `--env`, `--shell=<ash|ksh|dash|bash|elvish|fish|batch|powershell|zsh|nushell>` (optional value, `--long=value` required form), `--ci=<github|gitlab>`, `--export-file=<path>` (requires `ci`, `shell` or `show-patches`), `--platform`, `--pull`/`--no-pull`, `--with`, `--lazy-mode`, `--pinned`/`--no-pinned`, `--show-patches`. With `--format json` and none of `--shell`/`--ci` it returns `EnvVars` (`EnvVarsRoot` v2): `items: [EnvEntry]` (in application order; `key`, `value`, `kind` in `path|constant|list|default`, optional `separator` for `list`, optional `package`, optional `source` union `package|patch` shown under `--show-patches`), `binaries: [BinaryAttribution{name, package?}]`, `entrypoints: [BinaryAttribution]`, `integrations: [IntegrationAttribution{integration_key, package?, payload: opaque}]`, `advisories: [LazyAdvisoryReport]`. `package env <ids...>` has the same report and adds `--self`, `--candidate`/`--current`/`--link=<path>`.

**`ocx package install <ids...>`** (v2; Report `Installs`). Flags: `--select` (`-s`), `--link=<path>`, `--platform`, `--verify`/`--no-verify`. Positional `packages...` (required, identifiers). Report `Installs`: `items: [InstallEntry{identifier, pinned_identifier, digest, metadata (union bundle|unknown: the package metadata incl. `env`, `dependencies`, `entrypoints`, `binaries`, `integrations`), path? (the symlink written)}]`.

**`ocx package pull <ids...>`** (v2; Report `Paths`). Flags `--platform`, `--verify`/`--no-verify`. Report `PathsRoot` `items: [PathEntry{identifier, pinned_identifier, digest, path}]`: `path` is the package root, parent of `content/` and `launchers/`. No install link is created.

**`ocx package which <ids...>`** (v1; Report `LocatedPaths`). Flags `--platform`, `--candidate`, `--current`, `--link`, `--lazy-mode`. `items: [LocatedPath{identifier, pinned_identifier, digest, path, kind}]` (the located directory; `kind` `package` or `shim`).

**`ocx package exec <ids...> -- <cmd...>`** (v2, passthrough; alias `x`). Flags: `--isolate`/`--clean`, `--self`, `--rm`, `--env`, `--platform`, `--candidate`/`--current`/`--link`, `--lazy-mode`, `--records-dir`, `--records-name`; positional `packages...` (required) then `--` and `command...` (required). Returns `Raw`.

**`ocx vendor`** (v1, experimental; Report `VendorReport`) and `package vendor` (v1, experimental, same report). Flags: `--platform`, `--group`, `--output=<dir>` (`-o`, required; the directory must be absent or empty), `--manifest-only` (conflicts with the mode flags), `--link-mode=<keep|copy|skip>` (default `keep`), `--symlink-mode`, `--hardlink-mode`; positional `names...` (tools to vendor; all of the selected groups when omitted). Report `VendorReportRoot` v1: `ocx_version`, `output_path` (absolute), `manifest_path` (absolute `manifest.json`), `content` (`present|absent`), `platform`, `packages: [{identifier, pinned_identifier, digest}]`, `launcher_count`, `written_bytes` (ByteSize). The manifest (section 1.4) lists `package_dir`, `content_dir`, `entrypoints_dir` and `launchers` relative paths.

**`ocx package inspect` / `ocx inspect`** (v1; Outcome `InspectReport` v2): `packages: [PackageInspect{name, identifier, pinned_identifier?, digest?, candidates?, platform?, metadata?, layers?, annotations?, resolution?, closure?}]` and `env: [EnvEntry]` (project-tier composed env). Useful to resolve a digest without installing.

**`ocx status`** (v1; Report `StatusReport` v2): `project` (absolute `ocx.toml` path), `lock: {present, current (current|stale|no_lock), lock_version?, declaration_hash?, declaration_hash_expected, generated_by?, generated_at?}`, `groups: map<{tools: map<{declared?, platform_digests?}>, env}>`, `package_settings`. Reads without resolving anything.

Where the facts a plugin needs sit:
- Resolved digest: `LockEntry.digest` and `LockEntry.platform_digests` (`lock`, `add`, `remove`); `WarmedPath.digest` and `.pinned_identifier` (`pull`); `PathEntry.digest` (`package pull`); `InstallEntry.digest`; `LocatedPath.digest`; `ToolStatus.platform_digests` (`status`); `VendoredPackageRow.digest`.
- Install or content path: `WarmedPath.path` (package root or shim tree, by `kind`), `PathEntry.path` (package root; content is below `content/`), `LocatedPath.path`, `InstallEntry.path` (the select/link symlink, optional), `VendorReport.output_path` and manifest `content_dir`. Paths are in the host's native spelling (`AbsolutePath`).
- Entry points and binaries: package metadata `Bundle.entrypoints` (map of name to `{command?, args?}`; key pattern `^[a-z0-9][a-z0-9_-]*$`, max 64; `reports.json:3240,3276`) via `Installs`/`InspectReport` `metadata`; the attributed lists `EnvVars.entrypoints` and `.binaries` (`{name, package?}`); manifest `vendor.launchers[].{name, launcher_path, record_path}`.
- Environment entries: `EnvVars.items[]` (`key`, `value`, `kind`, `separator?`); this is the resolved env a tool needs (PATH entries use kind `path`).
- Not a command a plugin can skip: `ocx` itself locates paths and composes env (SDK-WRAP-01); the plugin only passes arguments and decodes.

## 10. What a language-neutral corpus runner needs

Inputs:
1. The corpus root directory containing the 35 case directories, each with `instance.json` and `expect.json`, plus `spawn/cases.json`. The shipped location is the `SDKGEN_CORPUS` variable the `ocx.sh/ocx/sdkgen` package exports (`../ocx/packaging/sdkgen/metadata.json`; `ocx package env <sdkgen@digest>` or `ocx exec` yields it). A vendored copy plus a `PROVENANCE` file is the sibling pattern.
2. A decoder under test exposing, per report root name: decode(JSON) producing a typed model or a decode error; contract-mismatch refusal; the sorted list of unknown pointers; re-serialisation to a JSON tree; the root registry (name, expected `schema_version`); error-document decode. And an outcome function over `(root, exit_code, stdout bytes)` returning Success(report), Failed(report, exit_code) or an error variant (ocx error document, exited, contract mismatch, decode).
3. A child-environment builder `(parent pairs, caller pairs with optional null values, binary path) -> pairs` for the spawn cases, with the platform's letter-case rule for caller replacement.

Per-case algorithm: section 3.3, steps 1 to 8, with these extra requirements the Rust code implies:
- iterate every direct subdirectory that holds `expect.json`; sort for determinism; fail when fewer than 35 are found; fail when fewer than 8 spawn cases are read (Rust floors: `conformance.rs:34`, `spawn_conformance.rs:31`);
- run all assertions per case and report every disagreement, then fail once;
- compare `unknown` as an ordered list against the decoder's sorted pointer list;
- compare `fields` values by JSON equality after re-serialisation (an integer equals `9007199254740991` exactly);
- treat unknown `decode` values and unknown refusal kinds as test failures, not skips;
- for spawn: convert JSON `null` in `caller` only, assert the result as an order-insensitive multiset of pairs, `parent` and `child` hold no `null`.

Outputs: pass or fail per case name; one aggregate failure listing every failing case with its problems; a non-zero count floor as above. Nothing in the corpus requires a time source, a network or the `ocx` binary.

Integrity checks that surround the corpus in the Rust SDK and that the Java discussion also names (`.agents/discussions/java-sdk-bootstrap.md:155-156,255`):
- `PROVENANCE` lists exactly the vendored files with sha256, and its `generator:` line equals the recorded generator pin (`conformance_tests.rs:210-293`; `corpus_check.py:75-152`).
- `corpus_check.py` for an OCI record asks `ocx --format json package env <record>`, reads the item with `key == "SDKGEN_CORPUS"`, and byte-compares the vendored tree with that directory; an inherited `SDKGEN_CORPUS` is deliberately ignored (`corpus_check.py:96-103,124-137`).
- A separate generated-source check: `scripts/sdkgen_check.py` regenerates into a temp directory with `ocx package exec <ref>@<digest> -- ocx-sdkgen --lang <lang> --out <tmp>` and `diff -r` (recon `§2`; `../ocx-sdk-rust/taskfiles/sdkgen.taskfile.yml`).
- The generator's own corpus tests run the Rust golden (`sdkgen/tests/conformance.rs`, `spawn_conformance.rs`); a Java golden would be compiled and tested in the Java repository's CI (ADR `:429`), so Java's decode and spawn conformance tests are the only ones for the Java backend.

## Contradictions and stale statements

1. ADR path. The task and the discussion cite `../ocx/.agents/adrs/adr_ocx_interface_contract.md`; the file is at `../ocx/.claude/artifacts/adr_ocx_interface_contract.md` (643 lines). `../ocx/.agents/adrs/` does not exist. The recon cites the correct path.
2. 13 versus 14 versus 16 exit codes: section 6.5. The ADR text at `:52` (13) is stale; `adr_exit_code_taxonomy.md` and the golden say 14.
3. Spawn spec. `system_design_ocx_interface_contract.md` § 3.15 says "Child env = parent env minus `OCX_*` and `__OCX_*`"; superseded by the 2026-11-07 D-45 amendment (strip nothing; ADR `:407-413`) and by `spawn/cases.json`. The cases and the ADR amendments win.
4. SD § 3.14 shows `expect.json` forms such as `{"outcome": "failed_with_report", "exit_code": 65}` with no `root`; the README format (with `root`, `exit_code`, `decode`) is the one the files use.
5. `MINIMUM_OCX = "0.6.4"` is hard-coded in the generator (`rust.rs:28`) while the Rust SDK and the Java discussion both say the floor is 0.7.0 (`Cargo.toml:54`, discussion `:31`). The generated constant only feeds the `Unsupported` message; the real floor is enforced by version equality. A Java backend that copies the constant would tell a user "starts at 0.6.4" while refusing 0.6.8 on a version mismatch.
6. Zero-dependency JSON. ADR `:439` says Java gets "shaded, relocated JSON library"; JAVA-API-15 says zero runtime dependencies with a hand-rolled reader; the discussion settled for JAVA-API-15 (`.agents/discussions/java-sdk-bootstrap.md:98-101`) and sdkgen emits the reader as a template. Fact forcing the design: the reader must keep 64-bit integers exact (D6), keep opaque JSON verbatim (D7), distinguish absent from `null`, and report object key presence, because the corpus cannot be passed otherwise.
7. `../ocx/.agents/` paths in the discussion for the ADR line 439 (`:101`) are the same stale path as item 1.
8. SDK-SPAWN-01 names "the shared spawn cases", which exist only for environment construction (section 4). Argv, stdin, limits, cancellation and tree-kill have no shared case.
9. SDK-RETRY-01 says "Share the default schedule" and lists the check as unverified; the schedule (3, 1 s, ×2, 30 s, full jitter) is written only in the Rust SDK ADR and its code, attributed to the Python SDK.
10. JAVA-CONC-14 (retry below exception construction, retryability a property of the exception type or exit enum) versus SDK-RETRY-01 (classify on the error's own command, generated command classes): not contradictory in outcome, but the command-class check needs the command name at the retry site.
11. `Raw` for `lock`, `pull`, `env`, `package env`, `update`, `upgrade`, `version`: the commands a build plugin calls most are multi-mode, so the generated return is not a typed report in the Rust SDK; the caller picks the root and calls decode. A Java backend following the Rust classification returns an untyped result for them.

## Reusable pieces

- Corpus and spawn cases: `../ocx/crates/ocx_schema/contract/conformance/` (ship in the sdkgen package as `share/conformance`, env `SDKGEN_CORPUS`).
- Rust decode runner, the model for the Java one: `../ocx-sdk-rust/src/conformance_tests.rs:34-159` (decode), `:161-208` (spawn), `:210-293` (provenance).
- Vendoring and drift check: `../ocx-sdk-rust/scripts/corpus_check.py`, `../ocx-sdk-rust/tests/conformance/PROVENANCE`, `../ocx-sdk-rust/taskfiles/sdkgen.taskfile.yml`, `taskfiles/test.taskfile.yml:47`.
- Binding plan for the older-binary refusal test: `../ocx-sdk-rust/scripts/binding_plan.py`, `scripts/run_bindings.py`, `tests/integration.rs`.
- Retry reference: `../ocx-sdk-rust/src/retry.rs` and its unit tests `src/retry/tests.rs` (464 lines).
- Session reference and knob parity fixture: `../ocx-sdk-rust/src/session.rs`, `tests/fixtures/www-setup-knobs.toml`.
- Generator IR and subset reader (a Java backend consumes the same IR): `../ocx/crates/ocx_sdkgen/src/ir.rs`, `subset.rs`, `versions.rs`, `command_traits.rs`.
- The Rust runtime templates as the behavioural spec of the generated process layer: `templates/rust/runtime.rs` (718 lines), `spawn.rs` (478), `wire.rs` (316).
- The Rust golden as an exact expected-output reference for names and structure: `../ocx/crates/ocx_sdkgen/tests/golden/rust/{contract,commands,exit,env,types}.rs`.
- Family clause text and gate names in this repository: `.claude/rules/ocx-sdk.md`, `.claude/skills/ocx-sdk-reference/{contract,gates,languages}.md`. `gates.md` and `languages.md` § Java say no Java command exists; § Java asks the first Java step to pick the build tool, corpus runner, dependency gate and API-diff tool and replace the section with a table like Rust's (`languages.md:48`).

## Open questions

- Is the Java corpus runner fed by `SDKGEN_CORPUS` at test time, or by a vendored copy with `PROVENANCE`? The discussion (`:155-156,255`) says the tests read `SDKGEN_CORPUS` and a vendored copy is byte-compared; the Rust pattern reads the vendored copy only. Both need the same runner, only the root differs.
- Does the Java generator return typed reports for the Raw-mode commands a plugin needs (`lock`, `pull`, `env`, `package env`), or a decode helper like Rust? The IR allows either.
- Does Java emit `MINIMUM_OCX` as `0.6.4` (current constant) or as 0.7.0? This needs a decision in the generator pull request, since the constant is shared.
- No file says whether `ocx` 0.6.8's `version` output fails the Java handshake by the `VersionData` version check exactly as in Rust; the baseline files say it must (const 1 against 2), but no integration run was executed here.
- `ocx.sh/ocx/cli:0.7.0` final does not exist (recon), so the contract numbers above are those of the local checkout and the 20261217191837 canary the Rust SDK pins; a later canary can move any count.
- Exit codes: the owner or architect decides whether JAVA-API-14's "16 sysexit members" is rewritten to the generated table (the discussion recommends yes); the fix would ride in the `grimoire-lore` pull request.
