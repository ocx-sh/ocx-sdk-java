# Research: sdkgen generator internals and what a Java backend must be

## Metadata

**Date:** 2026-12-18
**Kind:** discover
**Domain:** codegen, packaging, ci-cd
**Triggered by:** `.agents/discussions/java-sdk-bootstrap.md` (Java backend of `sdkgen`; settled, 60 decisions)
**Expires:** 2027-03-18 (generator layout moves with every `feat(sdkgen)` commit)
**Sources:** `.agents/discussions/java-sdk-bootstrap.md`; `.agents/research/discover_java_sdk_recon.md`; `../ocx/crates/ocx_sdkgen/{Cargo.toml,BUILD.bazel,README.md}`; `../ocx/crates/ocx_sdkgen/src/{ir,rust,lib,main,subset,versions,command_traits}.rs` (read whole or the parts cited), `src/lint.rs` and `src/compat.rs` (headers, public items, tests' use); `../ocx/crates/ocx_sdkgen/templates/rust/{runtime,spawn,wire}.rs`; `../ocx/crates/ocx_sdkgen/tests/{sdk_rust,conformance,spawn_conformance,compat_gate,contract_lint}.rs` and `tests/fixtures/fake_ocx.sh`; `../ocx/crates/ocx_sdkgen/tests/golden/rust/*.rs`; `../ocx/crates/ocx_schema/tests/golden/{cli,reports,errors}.json` (parsed for counts only); `../ocx/crates/ocx_schema/contract/conformance/{README.md,spawn/cases.json}`; `../ocx/crates/ocx_sdk_consumer/{src/lib.rs,BUILD.bazel}`; `../ocx/crates/TEST_TARGET_MAP.toml`; `../ocx/crates/ocx_package_manager/src/launch.rs` (firewall test); `../ocx/crates/ocx_test_support/tests/workspace_structure.rs`; `../ocx/packaging/sdkgen/{metadata.json,trust-policy.toml}`; `../ocx/taskfiles/{release,ci,rust}.taskfile.yml`; `../ocx/taskfile.yml`; `../ocx/.github/workflows/{sdkgen-publish,release,canary,verify-basic,basic-repo}.yml`; `../ocx/AGENTS.md`, `../ocx/CLAUDE.md`, `../ocx/.claude/rules/{subsystem-interface-contract,workflow-git,rust-quality}.md`, `../ocx/.claude/artifacts/adr_ocx_interface_contract.md`; `../ocx/clippy.toml`, `../ocx/.licenserc.toml`, `../ocx/ocx.toml`; `../ocx/website/src/content/docs/integration/`; `../ocx-sdk-rust/{src/lib.rs,src/retry.rs,taskfiles/sdkgen.taskfile.yml,scripts/sdkgen_check.py,scripts/additive_contract.py,tests/conformance/PROVENANCE}`; `.claude/rules/ocx-sdk.md`; `.claude/skills/ocx-sdk-reference/{contract,languages}.md`; `.claude/skills/java-quality-reference/{api-and-evolution,data-and-patterns}.md` (rows quoted only). Read-only `gh api repos/ocx-sh/ocx/rulesets` and `gh pr view` for PR sizes.

Path shorthand used below. `SG` = `../ocx/crates/ocx_sdkgen`. `GOLD` = `SG/tests/golden/rust`. `OCX` = `../ocx`. `RSDK` = `../ocx-sdk-rust`. `JD` = `.agents/discussions/java-sdk-bootstrap.md`. `ADR` = `OCX/.claude/artifacts/adr_ocx_interface_contract.md`. A claim marked **(general knowledge)** is a JDK or Java-language fact not read from a file here; a claim marked **(inference)** is derived from files but not stated in one. Nothing was built, run or installed.

## 0. Headline facts (read these first)

1. The generator is `IR -> one monolithic Rust emitter`. `src/ir.rs` is neutral and small to reuse; `src/rust.rs` (2715 lines, ~1700 of emission) holds, besides Rust syntax, **contract policy a second backend needs too** (output-mode classification, success-status table, owned-globals table, minimum-ocx constant, required-vs-optional rule, argv push logic). That policy is not in the IR and not in a shared module (section 16).
2. `generate_sdk` writes `out.join(file.path)` after `create_dir_all(out)` only (`SG/src/lib.rs:186-189`): **a generated path with a subdirectory fails today**. A Java package tree needs a one-line fix in neutral code. The golden byte test compares directory entry names non-recursively (`SG/src/lib.rs:198-227`), so it also breaks on a nested layout.
3. Three Rust-hosted tests compile the Rust golden into themselves (`#[path = "golden/rust/lib.rs"] mod sdk;`): `tests/sdk_rust.rs`, `tests/conformance.rs`, `tests/spawn_conformance.rs`. A Java golden can be byte-compared by the existing pattern without a JDK; compiling it needs a JDK that `OCX` CI does not have (`OCX/ocx.toml` binds none).
4. A Java emitter cannot reproduce Rust's split `impl Ocx` (runtime in a template, 78 command methods in `commands.rs`): Java has no partial classes or extension methods **(general knowledge)**.
5. Golden regeneration is manual: no BLESS or UPDATE variable exists. The command is `cargo run -p ocx_sdkgen -- --lang rust --out crates/ocx_sdkgen/tests/golden/rust` (`SG/src/rust.rs:1797`, `OCX/.claude/artifacts/plan_interface_freeze_p4.md:859`).
6. `ocx-sdkgen` CLI "with its output layout" is a declared **interface** of `ocx` (`OCX/AGENTS.md:19`): the Java output layout, once published in a canary, is a contract the Java repo pins by digest.

## 1. Module map

`SG` = 6 neutral source modules, 1 Rust backend, 3 verbatim Rust templates, 5 test files, 1 golden tree, 1 compat corpus (~330 case dirs), fixtures. Sizes by `wc -l`.

| Path | Lines | Role | Neutral? |
|---|---|---|---|
| `src/lib.rs` | 239 | `Documents`, `ReadError`, `Lang`, `GenerateError`, `generate_sdk`, the `id_enum!` macro, golden byte tests | Neutral except `Lang::Rust` arm (`lib.rs:179-181`) and the Rust golden tests (`lib.rs:213-238`) |
| `src/main.rs` | 60 | clap CLI, embeds the three goldens (`main.rs:13-15`) | Neutral (`Lang` is a `ValueEnum`) |
| `src/ir.rs` | 1159 | the IR and the lowering of the three documents (tests from `ir.rs:922`) | Neutral, with naming policy in it (`pascal`, `variant_name`, `EnumEntry.name`) |
| `src/subset.rs` | 201 | keyword allowlist, `x-ocx-*` markers, vocabulary names, shape predicates | Neutral |
| `src/versions.rs` | 227 | reads `errors`/`reports`/`commands`/`vendor_manifest` version numbers | Neutral |
| `src/command_traits.rs` | 153 | `MUTATING` and `RETRYABLE` command tables plus tests that hold them to the golden command set | Neutral |
| `src/lint.rs` | 1858 | contract lint rules L01-L25, C01-C09 | Neutral, no emitter involvement |
| `src/compat.rs` | 1576 | structural differ B01-B08/D01/U01/R01-R03/G01-G08+, ledger gate | Neutral, no emitter involvement |
| `src/rust.rs` | 2715 | Rust backend, tests from `rust.rs:1717` | Rust-only (with leaks, section 16) |
| `templates/rust/runtime.rs` | 718 | `Ocx`, `Error`, `Outcome`, `Raw`, `Limits`, `CancelToken`, `Handshake`, decode and version checks | Rust text, contract-coupled |
| `templates/rust/spawn.rs` | 478 | child environment, process run, tree kill (unix and windows) | Rust text |
| `templates/rust/wire.rs` | 316 | `Unknowns` walker, `Secret`, `Argv`, `Invocation` | Rust text |
| `tests/golden/rust/` | 26501 total (types 15430, commands 7937, runtime 718, exit 681, env 557, spawn 478, contract 364, wire 316, lib 20) | committed output | - |
| `tests/fixtures/fake_ocx.sh` | POSIX sh | stand-in `ocx` child with modes (`stdin`, `env`, `flood`, `graceful`, `stubborn`, `daemon`, `selfkill`, `sleep`, `pgrp`, `tree`) | Language-neutral, but **not shipped** in the sdkgen package |
| `README.md` | 21 | describes only the lint half (`subset`, `lint::run`, `lint::cross`, `lint::reconcile`) | - |
| `ocx_sdkgen.cdx.json` | 1345 | cargo-cyclonedx SBOM; **gitignored** (`OCX/.gitignore:9` `*.cdx.json`), untracked | not a wiring point |

Note: `JD`/recon quote the golden total as 28013 lines; the nine files sum to 26501.

## 2. Dependency graph

```
documents (reports.json, errors.json, cli.json [, vendor-manifest.json])
   |  Documents::{parse,read_dir}                 lib.rs:103,117
   v
versions::read  -> Versions                       ir.rs:262, versions.rs:56
subset::{ALLOWLIST, X_ENUM, arm_tag, is_opaque,
         is_unknown_arm, ref_target}              ir.rs:14
   v
ir::load -> Ir                                    ir.rs:261
   |        (Lowering: defs -> roots -> reachable ; lower_cli)
   v
command_traits::is_mutating  --> rust::contract() only         rust.rs:18,1136
   v
rust::generate(&Ir) -> Vec<GeneratedFile>         rust.rs:191
   |  include_str!(templates/rust/{wire,spawn,runtime}.rs)      rust.rs:175-177
   v
lib::generate_sdk(lang, &Documents, out)          lib.rs:177   (match lang { Rust })
   v
main: clap --lang --out [--contract]              main.rs:19-30
```

`lint` and `compat` depend on `Documents`, `subset`, `versions`; nothing depends on them but tests (`tests/contract_lint.rs`, `tests/compat_gate.rs`) and ocx's own scripts. Crate has no `ocx_*` dependency (`SG/Cargo.toml:17-26`: clap, serde, serde_json[preserve_order], thiserror, toml; dev: tempfile). `serde_json` `preserve_order` is load-bearing: field order in the output follows document order, and the golden matches only with it (`Cargo.toml:19-23`). `scripts/crate_map.toml:120` pins the allowed edges to none; `workspace_structure.rs:447` holds `("ocx_sdkgen", &[])`.

## 3. Active patterns

- **One IR, one emitter per language, owned emission.** Doc comment `rust.rs:4-12`: not a schema-to-code tool; structs omit unset optionals, open enums and unions carry an `Unknown` arm, union decoder reads `type` first.
- **Verbatim templates + generated tables.** Fixed runtime text is `include_str!`-ed and written byte-identically (`rust.rs:199-202`); contract-dependent text is built by `format!` and `String::push_str`.
- **Deterministic output.** Types sorted by name in the IR (`ir.rs:552-557`), roots by name, commands by path, env by name; `generate` sorts files (`rust.rs:204`); test `two_runs_are_byte_identical` (`rust.rs:1766`). `serde_json::Map` order is document order.
- **Output formatted as the formatter would.** The emitter reproduces rustfmt line breaking (120 columns, `LINE_WIDTH`, `or_arm`, `braced`, `signature`, `call_expression`, `use_statement`) because the golden is `cargo fmt --check`ed through the `#[path]` modules (**inference**: `rustfmt` follows `#[path]` mods). Test `every_file_carries_the_license_header_and_stays_inside_the_line_width` (`rust.rs:1811`).
- **Lint-clean generated code.** The generator backticks code-like words in docs (`backtick_identifiers`, `rust.rs:888`), caps docs at 4 lines (`DOC_LINES`), adds item-level `#[allow(clippy::too_many_lines...)]` when a table passes 80 lines (`MAX_FN_LINES`, `TABLE_ARMS`), uses `allow` not `expect` (test `rust.rs:2372`).
- **Fail closed.** Success statuses are an allowlist; an unknown status, exit code or arm is never success (`SUCCESS_STATUSES`, `rust.rs:34-41`; `ExitCode::is_success` closed over `0` alone, test `rust.rs:2433`).
- **Table-driven classification by hand-kept lists** that tests hold to the contract: `command_traits` (`command_traits.rs:117-139` every published command is in exactly one list).
- **Generated files name each other as `super::module`** so the crate root may be a module of another crate (`rust.rs:10-11`); the Rust SDK repo mounts the output as `mod generated` (`RSDK/src/lib.rs:4-6`).

## 4. Reusable code (for a Java backend)

| Piece | Where | Reuse |
|---|---|---|
| The IR and `ir::load` | `SG/src/ir.rs:261-282` | as is |
| `pascal`, `variant_name` (public) | `ir.rs:228,247` | usable; `EnumEntry.name` is already PascalCase from the IR (`ir.rs:643-651`) |
| `command_traits::is_mutating` | `command_traits.rs:101` | as is |
| `classify` (Report/Outcome/Empty/Raw) and `is_passthrough` | `rust.rs:1220-1258,1233` | private; lift to a neutral module or duplicate |
| `SUCCESS_STATUSES`, `OWNED_GLOBALS`, `MINIMUM_OCX`, `ERROR_ROOT` | `rust.rs:28,31,34,1192` | private consts; same policy for any backend |
| `boxed_fields` cycle detector | `rust.rs:795-839` | not needed in Java (references); golden has no boxed field (no `Box<` in `GOLD/types.rs`) |
| Doc handling: first paragraph, wrap, cap, backtick | `rust.rs:847-942` | rustdoc-specific escaping; Javadoc needs its own |
| Byte-compare golden tests | `lib.rs:214-228`, `rust.rs:1781-1808` | pattern; both hard-code Rust and flat dirs |
| `fake_ocx.sh` | `SG/tests/fixtures/fake_ocx.sh` | child for runtime tests in any language (needs POSIX sh) |
| Conformance corpus (63 dirs) + `spawn/cases.json` (14 cases) | `OCX/crates/ocx_schema/contract/conformance/` | ships in the sdkgen package at `share/conformance`, env `SDKGEN_CORPUS` (`OCX/packaging/sdkgen/metadata.json`) |
| Vendoring and drift scripts | `RSDK/scripts/{sdkgen_check,corpus_check,additive_contract,version_records}.py`, `RSDK/taskfiles/sdkgen.taskfile.yml` | language-neutral except `--lang rust` and paths (recon section 2, 4) |
| Additive-proof technique | `RSDK/scripts/additive_contract.py:1-12` | mutate vendored `cli.json`/`reports.json` in a temp contract dir, regenerate with `ocx-sdkgen --contract`, run the API-diff tool; needs a Java API-diff (japicmp, per `JD:102`) |

## 5. Conventions (ocx side)

- Every source file starts with `// SPDX-License-Identifier: Apache-2.0` / `// Copyright 2026 The OCX Authors` (`LICENSE_HEADER`, `rust.rs:91`). `hawkeye check` enforces it for `crates/**/*.rs` only (`OCX/.licenserc.toml`), so `.java` templates and goldens are **not** checked, but emitting the header keeps the convention.
- Test names are sentences (`a_union_decoder_reads_the_tag_first_so_a_bad_payload_is_an_error_not_an_unknown_arm`, `rust.rs:2579`).
- Commit subjects `feat(sdkgen): <lowercase imperative>`; `!` for a break of generated output (many `feat(sdkgen)!:` rows, section 14).
- Comments say why; a lint suppression carries a `reason` (`#[allow(..., reason = "...")]` in the emitted text).
- `ocx` Rust edition 2024, rust-toolchain 1.95.0 (`OCX/rust-toolchain.toml`), `max_width = 120` (`OCX/rustfmt.toml`).

## 6. The IR, type by type (`SG/src/ir.rs`)

All types derive `Clone, Debug, PartialEq` (`ir.rs:18-202`). Roots for everything: `Ir`.

| Type | Lines | Fields | Models |
|---|---|---|---|
| `Ir` | 18-38 | `types: Vec<TypeDef>` (every named type reachable from a root or the error document, sorted by name); `roots: Vec<Root>` (sorted by name, error document included); `globals: Vec<Arg>` (the root command's own options, declaration order); `commands: Vec<Command>` (versioned, non-hidden, non-deprecated, sorted by path); `exit_codes`, `categories`, `details: Vec<EnumEntry>` (registries); `env: Vec<EnvVar>` (public only, sorted); `versions: Versions` | the whole contract |
| `TypeDef` | 42-47 | `name` (unique), `description`, `shape: Shape` | a `$defs` entry, or an inline scalar enum promoted to `<Owner><PascalField>` (`ir.rs:397-406`) |
| `Shape` | 51-60 | `Struct(Vec<Field>)`; `ScalarEnum{base: Scalar, entries}`; `Union(Vec<Variant>)`; `Alias(TypeRef)` | object with known properties (unknown properties ignored); open scalar enum; `type`-tagged union open to unknown tags; named alias such as `Digest` |
| `Field` | 64-71 | `name` (wire name), `description`, `ty: TypeRef`, `required: bool` | an object property; `required=false` means "absent from the wire when unset, never null" |
| `Variant` | 75-81 | `tag` (the `type` const), `description`, `fields: Vec<Field>` | a known union arm; fields = union's shared properties, then the `$ref`ed struct's, then the arm's own; the `type` property is removed (`ir.rs:476-477`); duplicates refused (`ir.rs:478-481`) |
| `TypeRef` | 85-96 | `Named(String)`, `String`, `Integer`, `Number`, `Boolean`, `Array(Box)`, `Map(Box)` (string-keyed), `Opaque` | a use-site type; `Opaque` = publisher JSON passed through (`x-ocx-opaque`, an untyped object, an unknown `type`, `additionalProperties:true` yields `Map<Opaque>`) |
| `Scalar` | 100-103 | `String`, `Integer` | base of an open enum |
| `EnumEntry` | 107-117 | `value: serde_json::Value`, `name` (PascalCase variant name), `description`, `category: Option<String>` (on an exit code), `exit_code: Option<i64>` (on a slug) | an `x-ocx-enum` entry; also the registry rows for exit code, error category, error detail slug |
| `Root` | 121-127 | `name` (key in `reports`, or `ErrorDocument`), `payload` (struct name without `Root`), `version: u32` | a published report root or the error document, with its `schema_version` |
| `Command` | 131-139 | `path: Vec<String>`, `version: u32`, `summary`, `args: Vec<Arg>` (global args an ancestor declares first, then own), `outputs: Vec<Output>` | one callable command; "retryable"/"mutating"/"passthrough" are NOT fields: passthrough derives from `outputs`, mutating from `command_traits` |
| `Arg` | 143-163 | `id` (clap id), `long: Option<String>`, `position: Option<u32>`, `value: ValueKind`, `required`, `multiple`, `after_terminator`, `terminated`, `allow_hyphen_values`, `stdin_secret`, `help` | a flag (`long`) or a positional (`position`), exactly one (`ir.rs:815-820`). `multiple` = not a switch and (`repeatable` or `num_args.max` is none or >1) (`ir.rs:843-844`); `after_terminator` = clap `last`; `terminated` = a `value_terminator` exists |
| `ValueKind` | 167-177 | `Switch`, `String`, `Path`, `Identifier`, `Platform`, `Integer`, `Choice(Vec<String>)` (visible choices only) | the argument value type |
| `Output` | 181-191 | `Report(root)`, `ReportThenFail(root)`, `Empty`, `Passthrough`, `ShellStream`, `RawDocument` | what a command prints under `--format json`; a named root must be in `reports` (`ir.rs:901-920`) |
| `EnvVar` | 194-201 | `name` (may carry one `{PLACEHOLDER}`), `value` (kind string as `cli.json` spells it), `summary`, `secret` | one Public env variable; other `cli.json` env fields (`propagation`, `accepts_reference`, `on_invalid`, choices) are not read (`ir.rs:765-774`) |
| `IrError` | 206-215 | `OutsideSubset{pointer,keyword}`, `Malformed{pointer,reason}`, `Versions(VersionError)` | refusal reasons |
| `Versions` | `versions.rs:16-25` | `errors: u32`, `reports: BTreeMap<String,u32>`, `vendor_manifest: Option<u32>`, `commands: BTreeMap<String,u32>` (key = words joined by one space) | schema/contract versions; `errors` is the major of the errors `$id` `.../vN.json`; `vendor_manifest` is read but no backend emits it |

Counts of the live goldens (from `ir.rs:957-964` test and my parse of `GOLD`): 63 roots (62 report roots + `ErrorDocument`), 78 commands, `ExitCode` 14 known entries (`Success`, `Failure`, `UsageError`, `DataError`, `Unavailable`, `IoError`, `TempFail`, `PermissionDenied`, `ConfigError`, `NotFound`, `AuthError`, `PolicyBlocked`, `Unsupported`, `PendingWork`), 11 error categories, ~586 error-detail slugs (`GOLD/types.rs` `ErrorDetail`), 57 public env variables (3 patterns), 298 named types = 190 structs + 90 enum-shaped (74 open string enums, 2 open integer enums, 14 unions) + ~18 aliases. `ExitCode` is integer-based (`ExitCode`, `BundleMetadataVersion`); all other scalar enums are string-based. cli.json `schema_version` 1; 191 distinct arg ids; arg value kinds: 209 switch, 113 string, 65 path, 42 identifier, 39 choice, 32 platform, 6 integer; 6 `stdin_secret` args, all `switch`-typed flags (`identity-token-stdin` x5, `password-stdin` x1).

### What the lowering enforces (so a backend need not)

- Keyword allowlist (`subset::ALLOWLIST`) and `enum` forbidden except in an unknown arm's `not` (`ir.rs:593-601`); `additionalProperties:false` refused (`ir.rs:425`); inline `oneOf` refused (`ir.rs:394-396`); a union needs distinct tags and exactly one well-formed unknown arm (`ir.rs:447-454`); two tags may not become the same variant name (`ir.rs:488-491`); `ExitCode`, `ErrorCategory`, `ErrorDetail` must exist as scalar enums (`ir.rs:267-269,666-671`).
- Dropped on lowering, so a backend cannot see them: `format`, `pattern`, `minimum`, `maximum`, `maxLength`, `uniqueItems`, `propertyNames`, `title`, `const` (integer bounds, `date-time`, `uri`, sizes). `Integer` is always "a 64-bit integer"; `Timestamp` and `ByteSize` surface as aliases of `String` and `Integer`. `Number` exists in the IR but no golden type uses it (no `f64` in `GOLD/types.rs`).
- Hidden or deprecated commands and args, hidden choices, and the root command's args in each subcommand are dropped (`ir.rs:813,831,885-894`).
- Enum entry name collisions: `unknown` becomes `UnknownValue` (`ir.rs:247-254`); integer entries without a `name` become `Code<n>` or `CodeNeg<n>` (`ir.rs:643-649`); a leading digit gets `V`.

## 7. How `SG/src/rust.rs` walks the IR

**Entry.** `generate(&Ir) -> Vec<GeneratedFile>` (`rust.rs:191-206`) builds a `Generator{ir, boxed}` (`rust.rs:215-230`) and returns 9 files sorted by path: `commands.rs contract.rs env.rs exit.rs lib.rs runtime.rs spawn.rs types.rs wire.rs`. `GeneratedFile{path: PathBuf, contents: String}` (`rust.rs:184-188`) is the only shared output type. `lib.rs` (`generate_sdk`) writes them (`lib.rs:187-190`).

**Per-file emitters** (all `impl Generator`): `types()` 246, `root()` 1003, `env()` 1012, `exit()` 1035, `contract()` 1110, `commands()` 1261. Helpers: `source(module_doc, uses, body)` 945 (license header, `//!` doc, grouped imports, body); `use_statement` 975.

**Naming transforms.** `type_name` (762) strips non-alphanumerics and appends `Type` if the result is in `RESERVED_TYPES` (`Argv BTreeMap Box Deserialize Deserializer Error Fields Option Result Self Serialize Serializer String Value Vec`, 44-60). `ident` (772) maps non-alnum to `_`, prefixes `_` to a leading digit, suffixes `_` to `Self crate self super`, raw-identifies keywords (`r#`). `args_name` = PascalCase of path words + `Args` (1430). `function_name` = path words joined by `_`, suffixed `_command` if it equals an `Ocx` method name (`OCX_METHODS`, 74-89, 1441). Env constant identifier = name with `{}` removed (`OCX_AUTH_{REGISTRY}_TOKEN` -> `OCX_AUTH_REGISTRY_TOKEN`, 1204-1215). Setter = `with_<arg id>`. Enum variant names come from the IR (`EnumEntry.name`).

**Doc comments.** `doc(text, indent)` (847): first paragraph only; whitespace collapsed; triple backticks to single; `[`/`]` escaped; code-looking words backticked; wrapped at `100 - indent - 4` (min 40); more than 4 lines keeps leading sentences (`leading_sentences`, 927) or cuts at a word with `...`. A command summary doc is followed by `Runs \`ocx <words>\`.` and a fixed `# Errors` block (`ERRORS_DOC`, 1414). Args help already contains rendering hints like `[env: OCX_CONFIG]` (visible escaped in `GOLD/commands.rs`).

**Structs** (`struct_type`, 294): `#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)] #[non_exhaustive] pub struct`, one `pub` field per IR field, `Option<T>` when not required (`field_type`, 442), serde attribute `rename` when the Rust identifier differs and `default, skip_serializing_if = "Option::is_none"` when optional (`serde_attribute`, 733). Unknown properties: serde's default (ignored, never preserved, not re-serialised). A field that closes a type cycle is `Box`ed (`boxed_fields`); none exists in the golden.

**Open scalar enums** (`scalar_enum`, 464): `enum` with one variant per known entry plus `Unknown(String)` or `Unknown(i64)`; `as_str()/value()` and `from_value()` (unknown wire value to `Unknown`), `Display` (string enums), hand `Serialize`/`Deserialize` that round-trips the carrier, and an `Unknowns` impl that reports the pointer when the value is `Unknown` (544-546).

**Unions** (`union_type`, 318-344): `enum` with a struct-variant per known tag plus `Unknown(Value)` (the whole object as sent). `Serialize` writes `type` first, then each field, skipping unset optionals (346-397); `Deserialize` reads the JSON value, takes `type` (string required, else error), and per known tag runs `payload::<Fields>` so a known tag with a bad payload is an **error**, not `Unknown` (399-440; test `rust.rs:2579`). An unknown tag or a non-string... a missing/non-string `type` is an error; an unknown string tag becomes `Unknown(value)`.

**Unknown tracking.** Every type implements sealed `Unknowns::collect_unknowns(pointer, out)` (`unknowns_impl`, 615; `union_unknowns`, 628): structs call `field(pointer,out,"name",&self.name)` per field; enums push the pointer when `Unknown`; a union's pointer addresses the whole object; JSON-pointer escaping `~0`/`~1` in `wire.rs:43-55`.

**Required vs optional arguments** (`options_struct`, 1483): per `Arg`, `is_required = arg.required && value != Switch` (a switch is a `bool` defaulting `false`, never a constructor parameter). Required args become `new(...)` parameters (`impl Into<String|PathBuf>`, `impl IntoIterator<Item=impl Into<_>>` for lists, `bool`/`i64`/`Secret` as themselves, `convert`, 1584); every other arg is a private field defaulting to `None`/`false`/`Vec::new()` (`default_value`, 1566) with a `#[must_use] with_<id>(mut self, value) -> Self` setter. `Default` is derived only when nothing is required. `push(&self, &mut Argv)` is `pub(crate)` and emits the argv builder calls (`bind`, 1618): `switch(long,bool)`; `secret(long,Option<&Secret>)` when `stdin_secret`; `flag(long, values, Presence, choices)` for a flag (choices validated against the visible list); `operand(id,values,presence)` when `after_terminator`; `positional(id,values,presence,Hyphen::{Allow,Refuse})` otherwise. A `terminator()` push precedes a positional that follows a `terminated` one (1505-1509; no current command needs it). Integers are pushed via `to_string`. Arg-id field and arg-id `long` can differ (id `self_view` pushes `--self`; id `dir` pushes `--records-dir`).
`GlobalOptions` is the same struct for `Ir.globals` minus `OWNED_GLOBALS = {format, json, quiet}` (the SDK always passes `--format=json`, never `--quiet`) (`rust.rs:31,1262-1272`).

**Command functions** (`command_function`, 1351; `classify`, 1237): per command, an `impl Ocx` method `fn <name>(&self[, arguments: &<Words>Args]) -> Result<Ret, Error>` that builds `argv = self.argv(&[words...])`, `arguments.push(&mut argv)`, and calls one of five runtime entries by output mode: one `Report(root)` only -> `call` (37 commands in the golden; return `<Payload>`); `Report`+`ReportThenFail` on the same root and exactly 2 outputs -> `call_outcome` -> `Outcome<Payload>` (10); only `[Empty]` -> `call_empty` -> `()` (7); anything else -> `call_raw`/`call_passthrough` -> `Raw` (17 + 7, passthrough when any output is `Passthrough`). Sum = 78 = `ir.commands.len()`.

**Exit codes and error details** (`exit()`, 1035-1094; `GOLD/exit.rs`): `impl ExitCode { is_success (matches only the entry whose value is 0), category() -> Option<ErrorCategory> }` and `impl ErrorDetail { exit_code() -> Option<ExitCode> }` as `match` tables with arms of equal result merged (`option_table`, 551; `or_arm`, 574), a value outside the registry falling to `Unknown` helper (`category_expr`, `exit_expr`, 1096-1108). Plus `impl <Status> { is_success }` for `AttestationStatus, CapabilityStatus, ListingStatus, ScriptStatus, SlotStatus, SweptStatus` where only the listed values are success (`SUCCESS_STATUSES`). Error surfacing at run time: see `runtime.rs` below (`Error::Ocx(Box<ErrorDocument>)` carries `exit_code`, `error.kind`, `error.detail`, `error.retryable`, `error.context`).

**Contract tables** (`contract()`, 1110-1188): `MINIMUM_OCX` (hard-coded `"0.6.4"`, `rust.rs:28`), `ERRORS` (u32), `COMMANDS: &[(&str,u32)]`, `PASSTHROUGH`, `MUTATING` (from `command_traits`), `REPORTS: &[(&str,u32)]` (without `ErrorDocument`), `command_version`, `report_version`, trait `Decoded` (`to_value`, `unknowns`), `decode_root(root,&Value) -> Option<Result<Box<dyn Decoded>,Error>>` with one arm per root (63), private `decode<T>` that checks `schema_version` first (`ERRORS` for the error root) then deserialises.

## 8. The emitted Rust crate, file by file (golden `GOLD`)

Public surface and clause map. Clause IDs are the eleven of `.claude/rules/ocx-sdk.md`.

### `lib.rs` (20 lines)
`pub(crate) mod commands; pub mod contract; pub mod env; mod exit; pub(crate) mod runtime; pub(crate) mod spawn; pub mod types; pub(crate) mod wire;` and `pub use commands::*; pub use runtime::{CancelToken, Error, Handshake, Limits, Ocx, Outcome, Raw}; pub use wire::{Secret, Unknowns};` (`GOLD/lib.rs`). Rule: one public path per item; the generator's own root decides the public surface and the SDK crate glob re-exports it (`RSDK/src/lib.rs:4-9`). Clause: SDK-API-01 (surface stability, commit `4d128fbdf`).

### `types.rs` (15430 lines)
190 structs, 74 open string enums, 2 open integer enums, 14 unions (`AliasState EntrySource HandoffFailure IndexFinding Metadata Note PriorReport PruneSelection Reason ScopeReport SelectionReport Unrepairable Var WriteOutcome`), ~18 aliases. Items per kind in section 7. Notable: `ErrorDocument{command, exit_code: ExitCode, error: ErrorBody}`; `ErrorBody{kind: ErrorCategory, detail: Option<ErrorDetail>, message, retryable: bool, context: ErrorContext}`; `ErrorContext{identifier?, source?, target?}` (PackageRef); `ContractVersions{errors, commands: Map<String,i64>, reports: Map<String,i64>}`; `VersionData{version, cargo_pkg_version?, channel?, commit?, build?, contract: ContractVersions}` (the runtime template names `VersionData` and `ContractVersions` by hand, `runtime.rs:22,478,481`; the generator never checks they exist). Clauses: SDK-DEC-01 (unknown enum/union kept as `Unknown`, unknown properties ignored, optional unset, 64-bit integers exact), SDK-ERR-01 (typed `ExitCode`/`ErrorDetail` open enums).

### `commands.rs` (7937 lines)
`GlobalOptions`, 76 `<Words>Args` structs, `impl Ocx` with 78 command methods (`GOLD/commands.rs`); counts of argv builder calls: 193 `switch`, 227 `flag`, 61 `positional`, 6 `operand`, 3 `secret` lines (6 secret args in 3 distinct field names). `Hyphen::Allow` and `terminator()` are exercised by no current command. Clauses: SDK-SPAWN-01 (argv rules: one `--long=value` token, hyphen refusal, `--` operands, secrets off argv), SDK-API-01 (`new` + `with_*`, private fields), SDK-VER-01 (each call goes through `verify(command, roots)`).

### `contract.rs` (364 lines)
Items in section 7 (Contract tables). Clauses: SDK-VER-01 (versions and minimum), SDK-RETRY-01 (`MUTATING`, `PASSTHROUGH`, `COMMANDS` are the generated command classes the hand layer reads: `RSDK/src/retry.rs:127-128`), SDK-DEC-01 (`decode_root`).

### `env.rs` (557 lines)
`EnvVar{name, value, summary, secret}` (non-exhaustive), `EnvName` (newtype, constructible only by the generated constants), `EnvPattern` (`pattern()`, `fill(segment)`: no case change, no character change; "the caller computes `docker_io`"), `PUBLIC: &[EnvVar]` (57, sorted), one constant per variable (57; 3 `EnvPattern`: `OCX_AUTH_REGISTRY_{TOKEN,TYPE,USER}`; 7 `secret: true` rows), `is_secret(name)` with `{...}` matching one or more characters, case-insensitive (`rust.rs:93-121`). Clause: SDK-SURF-01 (session names are typed over these constants; test in `RSDK` `session_names_are_public_env_vars`), SDK-SPAWN-01 (secret redaction).

### `exit.rs` (681 lines)
Section 7 (exit codes). Clause: SDK-ERR-01 (branch on code and slug; unknown tolerated; `is_success` fails closed).

### Template `wire.rs` (316 lines; `GOLD/wire.rs` identical)
| Item | Lines | Semantics | Clause |
|---|---|---|---|
| `sealed::Sealed`, `Unknowns` (sealed trait; `collect_unknowns`, `unknown_pointers()` returns sorted pointers) | 14-35 | walk a decoded model, RFC 6901 pointers; a union's pointer addresses its whole object | SDK-DEC-01 (corpus `unknown`) |
| `field`, `descend` | 38-55 | pointer escape `~0` `~1` | SDK-DEC-01 |
| `known_scalars!`, impls for `Option`, `Box`, `Vec`, `BTreeMap<String,_>` | 57-105 | index and key as pointer segments | SDK-DEC-01 |
| `payload<T,E>(tag, Value)` | 112-114 | known-tag payload decode with message naming the tag | SDK-DEC-01 |
| `Secret(Vec<u8>)`: `new`, `expose`, `Debug` prints `<redacted>` | 117-136 | stdin-only value | SDK-SPAWN-01 |
| `Presence{Optional,Required}`, `Hyphen{Refuse,Allow}`, `Invocation{arguments: Vec<OsString>, stdin: Option<Secret>}` | 140-172 | | SDK-SPAWN-01 |
| `Argv`: `word`, `switch`, `flag`, `secret`, `positional`, `terminator`, `operand`, `finish` | 177-316 | first refusal is kept and returned by `finish` as `Error::InvalidArgument{arg,reason}` (`required`, `not one of the accepted values`, `only one value can be sent on stdin`, `empty`, `starts with -`); `flag` = one `--long=value` token per value, empty value passes as `--long=`; `secret` pushes `--long` and stores the value for stdin; positionals collected, then `--` + operands appended at `finish` (flags first, then positionals, then `--` operands) | SDK-SPAWN-01 |

### Template `spawn.rs` (478 lines)
| Item | Lines | Semantics | Clause |
|---|---|---|---|
| `POLL` 5 ms, `DRAIN_FLOOR` 1 s | 20-22 | polling loop | SDK-SPAWN-01 |
| `Output{status: Option<i32>, stdout, stderr}` | 26-31 | `None` = ended by a signal | |
| `parent_environment()` | 39-41 | the one environment read, as a pair list | SDK-SPAWN-01 |
| `child_environment(parent, caller, binary)` | 48-63 | parent as is; for each caller pair remove the parent entry of the same key (case-insensitive on Windows only, `same_variable`, 66-72) and add the value unless `None`; then drop any `OCX_BINARY_PIN` in any letter case and append `OCX_BINARY_PIN=<binary>` last. This is what the 14 spawn cases test | SDK-SPAWN-01 |
| `run(command, binary, invocation, environment, limits, cancel, passthrough)` | 89-188 | `env_clear` then the environment; stdin null unless a secret is sent; stdout/stderr piped; each pipe read by a thread to a cap (`read_capped`, 203); a writer thread writes the secret; loop every 5 ms: overflow -> kill tree + `OutputTooLarge`; cancel -> interrupt, wait `cancel_grace`, kill tree + `Cancelled`; deadline -> same + `TimedOut{timeout,command}`; child exit -> `await_readers` (bound = max(`cancel_grace`, 1 s)); "output stayed open after ocx exited" -> `Error::Spawn(TimedOut)` | SDK-SPAWN-01 |
| Tree: unix `process_group(0)` + `kill(-pid, SIGINT/SIGKILL)` via a hand-declared `extern "C" kill`; windows kill-on-close Job Object via hand-declared kernel32 calls | 292-478 | a passthrough call without a deadline or cancel token stays in the caller's process group so the terminal's Ctrl-C reaches it (110) | SDK-SPAWN-01 |

### Template `runtime.rs` (718 lines)
| Item | Lines | Semantics | Clause |
|---|---|---|---|
| `Error` (non-exhaustive, 11 variants) | 28-72 | `BinaryNotFound`; `Spawn(io::Error)`; `Ocx(Box<ErrorDocument>)`; `Exited{status: Option<i32>, stderr, command}`; `ContractMismatch{subject, expected: u32, found: u32}`; `Unsupported{found, minimum}`; `InvalidArgument{arg, reason}`; `Decode(serde_json::Error)`; `OutputTooLarge{stream: "stdout"|"stderr", limit}`; `Cancelled`; `TimedOut{timeout, command}`. Each message names the fix; `Exited` shows at most 2000 bytes of stderr cut at a char boundary (75,150-156) | SDK-ERR-01, SDK-VER-01 |
| `Outcome<R>` = `Success(R)` / `Failed{report, exit_code}` | 168-179 | report-then-fail | SDK-ERR-01 |
| `Raw{exit_code, stdout: Vec<u8>, stderr: Vec<u8>, command}` with `decode::<R>(root)` and `into_outcome::<R>(root)` | 182-225 | `into_outcome`: exit 0 -> decode; non-zero and stdout is **not** an error document and not empty -> `Failed` carrying the decoded report; else the failure | SDK-ERR-01 |
| `Limits{max_stdout 64 MiB, max_stderr 4 MiB, cancel_grace 5 s, timeout: Option<Duration> = None}` | 229-252 | bounded output, optional deadline per attempt, grace after interrupt | SDK-SPAWN-01 |
| `CancelToken(Arc<AtomicBool>)`: `new`, `cancel`, `is_cancelled` | 257-273 | cooperative cancellation | SDK-SPAWN-01 |
| `Handshake{version, contract: ContractVersions}` | 278-281 | | SDK-VER-01 |
| `Ocx` (clone-able client): `new(path)` (absolute, must be a file), `discover()` (`OCX_BINARY_PIN` if non-empty, else the first absolute `PATH` entry holding the exact name; `ocx.exe` on Windows only; empty or relative PATH entries never searched, `locate` 700-718), `with_env`, `with_secret_env` (Debug redaction), `without_env`, `with_globals`, `with_limits`, `with_cancel`, `with_stderr_handler(fn(command, bytes))` called once per process that wrote stderr (including the handshake, as `"version"`), `binary()`, `handshake()` (cached in a `OnceLock`) | 290-454 | | SDK-SPAWN-01, SDK-SURF-01 |
| Handshake and refusal | 456-524 | runs `ocx --format=json version`; no `contract` key -> `Unsupported{found, minimum: contract::MINIMUM_OCX}`; `schema_version` of `VersionData` must equal the generated one (else `ContractMismatch`); then `verify(command, roots)` before **every** command: error-document version, the command's version, every output root's version, each compared with the generated tables (a missing entry counts as found 0). The check is a version equality, not a semver comparison against `MINIMUM_OCX` | SDK-VER-01 |
| `call`, `call_outcome`, `call_empty`, `call_raw`, `call_passthrough` | 559-628 | pass `argv` through `execute` (stdin null unless secret); `call_raw` returns a non-zero run only when stdout is a decodable report of one of `roots`; `call_passthrough` returns any exit as `Raw` unless stdout strictly decodes as the error document **of this command** (`own_error_document`, 632-637) | SDK-ERR-01 |
| `failure`, `parse_error_document`, `decode_report`, `check_version`, `expect_version` | 640-692 | an error document is recognised by the keys `command`, `exit_code`, `error`; its `schema_version` must be `contract::ERRORS`; otherwise `Exited` with `ExitCode::value()` as status | SDK-ERR-01, SDK-DEC-01 |

The runtime reaches the generated layer by name: `GlobalOptions`, `contract::{MINIMUM_OCX,ERRORS,report_version,command_version}`, `env::is_secret`, `ContractVersions`, `ErrorDocument`, `ExitCode`, `VersionData` (`runtime.rs:18-23`).

## 9. `lib.rs` and `main.rs`

- `Lang` (`lib.rs:155-158`): `#[derive(Clone, Copy, Debug, PartialEq, Eq, clap::ValueEnum)] pub enum Lang { Rust }`. clap spells it `rust`. A `Java` variant spells `java` (clap kebab-case default **(general knowledge)**), which matches the mandated `--lang java` (`JD:230`).
- Dispatch: `generate_sdk(lang, &Documents, out)` (`lib.rs:177-192`): `ir::load` -> `match lang { Lang::Rust => rust::generate(&ir) }` -> `create_dir_all(out)` -> `fs::write(out.join(&file.path), contents)` per file. There is no backend trait; `GenerateError{Ir, Write{path,source}}`. A file the generator no longer emits is left in place (doc, `lib.rs:172`).
- CLI (`main.rs:18-30`): `ocx-sdkgen --lang <rust> --out <dir> [--contract <dir>]`; `--out` created; `--contract` reads `reports.json`, `errors.json`, `cli.json` and optional `vendor-manifest.json` from a directory instead of the embedded documents (`Documents::read_dir`, `lib.rs:117-136`). Exit code 0 / 1 (failure prints `ocx-sdkgen: <error>`, `main.rs:42-51`). `--version` from clap.
- The embedded documents: `include_str!("../../ocx_schema/tests/golden/{reports,errors,cli}.json")` (`main.rs:13-15`); a Bazel build makes them `compile_data` of `ocx_sdkgen_bin` only (`BUILD.bazel:46-58`). There is **no** `--help`-visible switch for package name, output file layout, or any backend option; `--contract` is the only knob besides `--lang`/`--out`.
- The embedded contract documents and the vendored corpus both ship in the package (documents inside the binary; corpus at `share/conformance`).
- Leaks: the flat write (fact 2), `Lang::Rust` hard-coded in the golden test (`lib.rs:216`), `GenerateError::Write` test (`lib.rs:231-238`) uses `Lang::Rust`.

## 10. The neutral modules: guarantees and obligations for a backend

| Module | Guarantee | Backend must call or respect? |
|---|---|---|
| `subset.rs` | The one place that defines the representation subset and the shape predicates (`arm_tag`, `is_unknown_arm`, `is_opaque`, `ref_target`, `ALLOWLIST`, `X_*` markers, `VOCABULARY`) | Used only through `ir::load`; a backend never touches it |
| `versions.rs` | Reads versions or errors (`VersionError`) when a root, errors `$id` or command lacks one | Implicit via `ir::load`; the backend embeds `Ir.versions`/`Root.version`/`Command.version` |
| `command_traits.rs` | Every published command is in exactly one of `MUTATING` and `RETRYABLE` (test fails when a new upstream command is unclassified); "in doubt: mutating" (header, 3-11) | A backend that emits retry-class tables must read `is_mutating`. Only `MUTATING` is emitted today; `RETRYABLE` (38 commands incl. passthrough ones) is not emitted anywhere (the hand layer treats "not mutating, not passthrough, known" as retryable, `RSDK/src/retry.rs:127-128`) |
| `lint.rs` | The published documents conform to the subset and the naming/vocabulary rules; reconciled against exemptions and waivers | No. Runs in `ocx` CI via `tests/contract_lint.rs`; a backend's output never feeds it |
| `compat.rs` | Structural differ of baseline vs current documents; every break needs a ledger entry and a version bump; B08 "enum entry name changed, which renames the generated SDK variant" | No call. B08 is a **rename-protection for generated Rust variant names**: a Java backend that derives constant names from `EnumEntry.name` inherits it; one that derives from `value` does not |

## 11. Tests (SG) and the equivalent Java set

| Test file | How it works | Compiles generated code? | Toolchain |
|---|---|---|---|
| `src/lib.rs` tests (`lib.rs:195-238`) | `generate_sdk(Lang::Rust, goldens, tempdir)` then compares **set of top-level entry names** and each file's bytes with `tests/golden/rust` | no | cargo/Bazel only |
| `src/rust.rs` unit tests (`rust.rs:1717-2715`, ~45) | string asserts on emitted text: determinism, sorted files, golden == output, license header and 120 columns, `new`/`with_*` shape, `#[non_exhaustive]`, crate-private wire/spawn/push, `allow` not `expect`, success statuses, name uniqueness, keyword idents, cycle boxing, union decoder reads tag first, `PASSTHROUGH`/`MUTATING` set equality with the IR, env constants | no | |
| `tests/sdk_rust.rs` (1169, 37 cases) | compiles `GOLD/lib.rs` as `mod sdk`; modules: `argv_and_refusals`, `discovery`, `child_environment`, `secret_names`, `fake_child` (~40 tests against `fake_ocx.sh`: version refusal spawns nothing beyond the handshake, argv refusal never reaches the child, stdin null unless secret, output limit kills, cancel interrupts/kills tree, timeout, grandchild holding the pipe, outcomes, error documents carry the command), `decoding`, `real_binary` (needs `SDK_TEST_OCX_BINARY`, set only by the Bazel target via `rootpath //crates/ocx_cli:ocx`; fails without it) | **yes** | rustc |
| `tests/conformance.rs` (169, 1 test) | walks `crates/ocx_schema/contract/conformance/*/expect.json` (floor 35 cases), per case: `contract::decode_root(root, instance)`; `decode:refused` -> must be `ContractMismatch` on both `decode_root` and `Raw::into_outcome`; `ok` -> `decoded.unknowns()` equals `unknown` pointers, re-serialised value matches every `fields` pointer and has none of the `absent` pointers, `into_outcome` matches `outcome` (`success` / `failed_with_report` / `error_document`) | **yes** | rustc |
| `tests/spawn_conformance.rs` (89, 1 test) | reads `spawn/cases.json` (floor 8; 14 present), builds `child_environment(parent, caller, binary)` for each, compares sorted | **yes** | rustc |
| `tests/compat_gate.rs` (935, ~32 cases) | mutation corpus `tests/compat_corpus/**` (~110 case dirs of base/current/expect), ledger and version-bump verdicts, live goldens vs `crates/ocx_schema/contract/baseline` | no | |
| `tests/contract_lint.rs` (981, 28 cases) | lint over live goldens and red fixtures, waiver ceiling table `CEILING` (all 0) | no | |
| `crates/ocx_sdk_consumer` (`src/lib.rs`, `tests/{api,child}.rs`, 17 `child` cases) | compiles the golden as a dependent crate would (`#[path]` module + glob re-export), `compile_fail` doctests for what a caller must not be able to do, run at Rust 1.88 in CI job `sdk-floor` (`basic-repo.yml:109-125`) | **yes** | rustc 1.88 |

**How the golden is regenerated and compared.** No env var; run `ocx-sdkgen --lang rust --out <golden dir>` by hand (error text at `rust.rs:1797`). Two tests compare: the in-memory one (`rust.rs:1781`) and the on-disk one (`lib.rs:214`). A missing or extra committed file fails (`rust.rs:1801-1808`). Contract changes in `ocx` regenerate the goldens in the integration step of a work series (`OCX/.claude/artifacts/research_interface_freeze_p1_steps.md:363,453,531`).

**Tests that need a toolchain:** only the three Rust-hosted ones plus `ocx_sdk_consumer`. Everything else (IR, byte compares, text asserts, lint, compat) runs without compiling generated code.

**What an equivalent Java set needs** (each row says where it can live):

| Equivalent | Needs | Where (facts) |
|---|---|---|
| Java golden byte-compare, determinism, sorted/complete file list, license header, no-trailing-whitespace/line-width policy | recursive comparison of a package tree (current helper is flat) | `ocx` crate tests, no JDK. This also answers `JD:235-237` "compare only" |
| Conformance decode over the corpus (decode, `unknown` pointers, `fields`, `absent`, refusal, outcome) | a Java JSON reader and **writer** (the expectation is stated against the re-serialised model), a `decode_root` registry, `unknowns()` walker, `Raw.intoOutcome` | Java repo CI (JDK). Reads `SDKGEN_CORPUS` |
| Spawn conformance | `childEnvironment(parent, caller, binary)` reachable from a test, run over `spawn/cases.json` (14 cases incl. mixed-case keys, null removal, pin last) | Java repo |
| Runtime tests (version refusal spawns only the handshake, argv refusal, stdin null/secret, bounded output, cancel, timeout, tree kill, grandchild holding pipe, outcomes, error document with command) | a fake child: `fake_ocx.sh` is POSIX sh, not shipped in the package, so the Java repo must carry or vendor its own copy (the Rust SDK wrote `tests/support/fake_ocx.rs`, `RSDK/tests/support/fake_ocx.rs`) | Java repo |
| Real-binary suite per `ocx` binding (handshake equals generated tables; `about`; multiword `package exec` is not a usage error; failing command is a typed error document) | binary path input (Rust uses `SDK_TEST_OCX_BINARY`; Rust SDK repo uses `run_bindings.py`) | Java repo |
| Consumer-view/API-shape test (`ocx_sdk_consumer`: no struct literal of an args type, non-exhaustive, crate-private internals) | Java analogue = JPMS exports + japicmp + a compile-fail source set | Java repo |
| Additive proof | `RSDK/scripts/additive_contract.py` pattern with japicmp | Java repo |

## 12. Build and repo wiring a new backend touches (in `OCX`)

| File | Today | Java change | Evidence |
|---|---|---|---|
| `crates/ocx_sdkgen/src/lib.rs` | `Lang::Rust`; `pub mod rust;` (line 80) | `Java` variant, `pub mod java;`, match arm, mkdir of parent directories, a Java golden test | `lib.rs:80,155-158,177-192` |
| `crates/ocx_sdkgen/src/java.rs` | - | new | `JD:148-151` |
| `crates/ocx_sdkgen/templates/java/**` | - | new; `compile_data = glob(["templates/**"])` already covers any extension (`BUILD.bazel:15`), `include_str!` embeds in the binary | `BUILD.bazel:15` |
| `crates/ocx_sdkgen/tests/golden/java/**` | - | new; `ocx_sdkgen_test` has `data = glob(["tests/golden/**"])` (`BUILD.bazel:46-52`) so a nested golden is already data | |
| `crates/ocx_sdkgen/BUILD.bazel` | Rust-specific filegroup `golden_rust` (`glob(["tests/golden/rust/**/*.rs"])`, line ~108-112) and the three `rust_test` targets with `**/*.rs` globs | A `golden_java` filegroup only if a target consumes it; no new `rust_test` for a byte-compare in `src/lib.rs` (runs in `ocx_sdkgen_test`) | `BUILD.bazel:108-112,125-176` |
| `crates/TEST_TARGET_MAP.toml` | one `[[target]]` row per test target, counts "rise only", hand-copied from a run's `test.log` (header 1-23); `ocx_sdkgen_test` has `cases = 75` (row near line 290-296) | a new target needs a row; new tests in `ocx_sdkgen_test` raise `cases` | `TEST_TARGET_MAP.toml:1-23,278-304` |
| `crates/ocx_package_manager/src/launch.rs` firewall test | scans `.rs` only; `UNLINTED_ROOTS` = `ocx_sdkgen/templates/`, `ocx_sdkgen/tests/golden/` (`launch.rs:719`), spawn-capable files listed in `GENERATED_SDK_SPAWNERS` (`launch.rs:723-726`); `collect_rs` takes `.rs` only (`launch.rs:897-909`) | Java files are invisible to it. A **new Rust test file under `tests/` that spawns `java`/`javac`** must be added to the `EXEMPT` rows (`launch.rs:~816-834`, `workspace_structure.rs` `ocx_sdkgen/tests/{conformance,sdk_rust,spawn_conformance}.rs` rows) and use `#[expect(clippy::disallowed_types, reason=...)]` since `OCX/clippy.toml` bans `std::process::Command` | `launch.rs:694-770,825-834`; `OCX/clippy.toml:1-4` |
| `crates/ocx_test_support/tests/workspace_structure.rs` | `RAW_ENV_RESIDUE` counts `vars_os` use in `templates/rust/spawn.rs` and its golden (`:1144-1145`), crate edge table `("ocx_sdkgen", &[])` (`:447`) | none for Java files; adding a Cargo dependency would trip the edge table | |
| `crates/ocx_sdkgen/README.md` | lint-only text | add the generator half | |
| `crates/ocx_sdkgen/Cargo.toml` | clap, serde, serde_json, thiserror, toml | none (a JSON reader is emitted text, not a dependency) | |
| `ocx_sdkgen.cdx.json` | untracked SBOM | none | `.gitignore:9` |
| `scripts/crate_map.toml:120`, `test/scoped_rows.toml:187`, `crates/ocx_test_support/isolated.bzl:35` | name the crate only | none for a new file in an existing crate | |
| `packaging/sdkgen/metadata.json` | `PATH=${installPath}/bin`; `SDKGEN_CORPUS=${installPath}/share/conformance`; `binaries:["ocx-sdkgen"]` | none (no per-language field) | |
| `taskfiles/release.taskfile.yml:90-143` | `sdkgen:package` copies `crates/ocx_schema/contract/conformance` into `share/conformance` and refuses an archive without it; `sdkgen:check` asserts `id-token: write` only on `sign` and the signer regex | none; anything the Java SDK needs beside `bin/` and `share/conformance` (a fake child, a Java template tree to compile) is **not** shipped and would need a package change | |
| `.github/workflows/sdkgen-publish.yml` | builds `ocx_sdkgen` for 5 targets, pushes, signs; templates are in the binary | none | `sdkgen-publish.yml:51-99` |
| `.github/workflows/release.yml:597-616` (`post-sdkgen`), `:618-660` (`announce-sdkgen`), `canary.yml` | canary route: verify-basic green on a push to main -> `canary.yml` -> `release.yml mode=dev` -> `post-sdkgen` (runs when `track == canary`) -> `announce-sdkgen` | none | |
| `website/src/content/docs/integration/` | `rust.mdx`, `python.mdx`, `index.md` (links list and `[p-rust]` refs), `website/astro.config.mjs:149-150` sidebar rows | add `java.mdx`, an index entry and a sidebar row | |
| `crates/ocx_sdk_consumer`-like compile check | Rust only | none unless `ocx` CI is to compile Java | |

## 13. `OCX` contribution rules a pull request must satisfy

Authority: `OCX/AGENTS.md` (`CLAUDE.md` is two lines: `@AGENTS.md`).

- **Branches and push.** AGENTS: work on a branch, never on `main`; "never push to remote, human decides"; `.claude/rules/workflow-git.md:19-21`. `JD:76-78` grants this run the push and merge of the sdkgen PR; ruleset `protected main` (id 13466314) is active: PR required with 1 approving review, required signatures, no deletion, no non-fast-forward, org-admin bypass always (`gh api`; `allowed_merge_methods` not read). Local `OCX` is on `main` at `06ee5d391`, other worktrees exist (`git worktree list`: `~/.herdr/worktrees/ocx/*`, `.agents/worktrees/...`); AGENTS' "four fixed worktrees" table is stale against that list.
- **Commit format.** Conventional Commits, no `Co-Authored-By`, imperative lowercase subject <= 72 chars, `chore:` for tooling, `!` plus `BREAKING CHANGE:` footer for a break (`workflow-git.md:44-53`). The subject is the changelog entry (`cliff.toml` reads subjects only; **never edit `CHANGELOG.md`**, `AGENTS.md:24-30`). Earlier generator subjects: `feat(sdkgen): the generated SDK hands the stderr of a command to a handler` (`ed31c2162`), `feat(sdkgen)!: Outcome of the generated SDK is non_exhaustive`, `test(sdkgen): the golden Rust SDK is compiled and used from outside, as a dependent crate sees it` (`16420284e`), `feat(sdkgen): generated Rust SDK names every public environment variable as a typed constant` (`7b37425c8`). The Java subject names the backend, e.g. `feat(sdkgen): ...` (not breaking: new `--lang` value, no change to the Rust output).
- **Commit gate.** Every commit needs a verify mark: `commit-msg` hook runs `scripts/commit_gate.py`; `task verify:scoped --force` or `task verify:mark` (5-minute TTL); `--no-verify` is forbidden except inside a hex run on hex-owned branches (`AGENTS.md:Principle 2`, `workflow-git.md:19,68-90`). "Never run full `task verify` locally"; CI runs it sharded.
- **What `verify-basic` runs** (`OCX/.github/workflows/verify-basic.yml`): jobs `lint` (`task ci:lint`, `lock:check`, `baseline:check`, `secrets`, `workflows:lint`), `test` (`task ci:test`: `bazel:test:unit` + cargo-only workspace guards + website tests), `build` (`task ci:build`), `docs` (`task ci:docs`), `repo` (`basic-repo.yml`: `conventional-commits` via cocogitto on a PR, `scripts-tests`, `sdk-floor` Rust 1.88 on `ocx_sdk_consumer`, `binaries`, `unit-live-shells`, `acceptance`, `smoke-acceptance`, `cross`, `unit-native`, `junction-proof`, ...), then `basic-gate`. `task ci:lint` (`taskfiles/ci.taskfile.yml:32-60`) = git submodules/history, `rust:toolchain`, `agentic:check`, phase 1 (`rust:format:check`, `shell:verify`, `claude:verify`, `test:lint`, `test:lint:structure`, `bazel:pin:check`, `contract:lint`), `bazel:build:nobuild`/`drift`/`tag:guard`/`lint`/`mod:check`, `rust:license:{check,deps,notice:check}`, `scripts:suite-census`, `scripts:dead-path-sweep`, `rust:clippy:check`, `rust:doc:ratchet`.
- **`task verify`** (`taskfile.yml:165-185`, summary 166-232): phase 1 parallel lint, phase 2 sequential build and test, ends with a full verify mark. A Java backend touches: `rust:format:check` (`cargo fmt`, `max_width=120`), `clippy` ratcheted per file against `clippy-warn-baseline.json` (no `ocx_sdkgen` entries today; workspace `warnings = "deny"`, `-Wunreachable_pub` via the aspect), `rust:doc:ratchet` (`rustdoc-warn-baseline.json`, no sdkgen rows), `bazel:test:unit` (floors and `TEST_TARGET_MAP`), `hawkeye check` (Rust files only).
- **Licence / SBOM / deny.** A Java backend adds no Cargo dependency, so `cargo deny`, `LICENSE-THIRD-PARTY.md` (`license:notice:check`) and the `cdx.json` SBOM do not move. The generated Java text is licensed by the header it carries.
- **Changelog.** Generated by git-cliff from subjects only.
- **Interface rule.** `crates/ocx_sdkgen/**` auto-loads `subsystem-interface-contract.md`: a change to a program-observable surface moves its counterpart in the same commit. A new `--lang` value is additive. The "output layout" of `ocx-sdkgen` is an interface (`AGENTS.md:19`); `ADR:429` adds "Backends emit external syntax, so each keeps golden output and is compiled and integration-tested in its SDK's CI" (the Rust backend is compiled in `ocx` itself, so this sentence is not literally true of Rust).
- **Size of earlier generator PRs** (read-only `gh`): [#859](https://github.com/ocx-sh/ocx/pull/859) 2 commits, 9 files, +282/-45, open ~5 h (`2026-12-17T14:16Z` to `19:02Z`); [#856](https://github.com/ocx-sh/ocx/pull/856) merged 2026-12-15; the original [#580](https://github.com/ocx-sh/ocx/pull/580) merged 2026-10-08. Recon says #856 stood open 15 h with five red `verify-basic` runs (recon section "Assumptions"); I did not re-measure.
- **Docs that move with a new SDK page.** `integration/java.mdx`, `integration/index.md`, `website/astro.config.mjs` sidebar; `OCX/test/lint/test_docs_real_packages.py` lints package names in docs (a doc naming `ocx.sh/...` packages must use two-segment real names).

## 14. How earlier generator changes were committed (`git log --oneline -40 -- crates/ocx_sdkgen`)

40 commits since the original contract commit `6daf9a164` (`feat!: OCX machine-interface contract, the ocx-sdkgen Rust SDK generator`). Pattern: `feat(sdkgen)` / `feat(sdkgen)!` (generated output changes), `test(sdkgen)`, `fix(sdkgen)`, `chore:` for golden regeneration after a contract change. A runtime-template change touches `templates/rust/<file>` and `tests/golden/rust/<file>` together plus a consumer test and often an ADR line: `ed31c2162` = 4 files (`adr_ocx_interface_contract.md` +2, `ocx_sdk_consumer/tests/child.rs`, `templates/rust/runtime.rs`, `tests/golden/rust/runtime.rs`). The commit that added the consumer crate (`16420284e`) touched 18 files incl. `Cargo.lock`, `TEST_TARGET_MAP.toml`, `BUILD.bazel`, `isolated.bzl`, `workspace_structure.rs`, `scripts/bazel_*_proofs.py`, `scripts/crate_map.toml`, `test/scoped_rows.toml`: **a new crate costs ~18 files; a new backend in the existing crate costs far fewer**.

## 15. File-by-file proposal skeleton: what a Java backend must EMIT

Names are placeholders. The point is the mapping; where Java forces a decision the row says **forced** or **open**. Package root per `JD:91-92` is `sh.ocx.sdk`; the repo owns `module-info.java`, which is hand-written (JAVA-API-12) and must `exports` exactly the public packages the generator fills.

### 15.1 Output tree (generator writes under `--out`)

```
<out>/sh/ocx/sdk/            (package root; one decision: where the package text comes from, see 15.4)
  Ocx.java                   client: runtime (template) + 78 command methods
  OcxException.java ...      Error (11 variants) -> typed exception family
  Outcome.java  Raw.java  Limits.java  CancelToken.java  Handshake.java  Secret.java
  Unknowns.java  Decoded.java
  GlobalOptions.java  <Words>Args.java x76
  Contract.java  Env.java  Exit.java (or merged into the types)
  types/ ... one file per generated type (190 structs, 76 enums, 14 unions, aliases erased)
  internal/ Argv.java Invocation.java Spawn.java Json*.java   (template text; not exported)
```

Files count: ~190 + 76 + 14 + 76 args + ~20 = ~380 files, against 9 for Rust. Alternative of nested classes in few files is **open** (JVM limits below).

### 15.2 Mapping of every emitted Rust item

| Rust item (file) | Java counterpart | Note |
|---|---|---|
| `types.rs` struct, `#[non_exhaustive]`, `Option<T>` unset omitted | immutable value class (or record), nullable component for optional (annotated `@Nullable`), JSON writer omits null | **forced:** a record's canonical constructor changes when a component is added, which breaks callers; Rust used `#[non_exhaustive]` plus private fields for additivity (SDK-API-01) **(general knowledge on records)** |
| unknown properties ignored | reader skips unknown keys | corpus `synthetic_unknown_property` |
| scalar enum with `Unknown(String)`/`Unknown(i64)` | **forced non-`enum`:** a Java `enum` cannot hold an arbitrary value, so an open enum is a final class with static constants and a lookup, or a sealed interface; `value()`/`asString()`, `fromValue`, `toString` | `ErrorDetail` ~586 constants, `Unknown` kept verbatim, corpus `fields` pointer pins an unregistered value |
| union enum with `Unknown(Value)` | sealed interface (Java 17 floor allows `sealed`) + one record/class per known tag + `Unknown(JsonValue)` arm | pattern-matching `switch` is final only in Java 21 **(general knowledge)**; the floor is 17 (`JD:96`), so emitted code and helper methods cannot rely on it |
| union `Deserialize` (tag first, bad payload for a known tag = error, unknown tag = `Unknown`) | static `parse(JsonValue)` doing the same | test `rust.rs:2579` |
| `Unknowns` trait + `unknown_pointers()`, `Decoded` | interface with `collectUnknowns(pointer, out)` and `unknownPointers()`; sorted pointers; JSON pointer escaping | corpus `unknown` |
| `Alias(TypeRef)` (`Digest = String`, `ByteSize = i64`, `Dependencies = Vec<Dependency>`, `Integrations = Map<String,Value>`) | **forced:** Java has no type alias; erase to the underlying type, or a wrapper (open) | ~18 aliases |
| `TypeRef::Integer` -> `i64` | `long` / `Long`; the JSON reader must parse integers as exact 64-bit (never via `double`) | corpus `synthetic_size_max_safe_integer` (2^53-1) |
| `TypeRef::Opaque` -> `serde_json::Value` | the template's JSON value tree | requires a reader **and** writer in the template (SDK-IDIOM-01/JAVA-API-15: zero dependency) |
| `BTreeMap<String,T>` | `Map<String,T>` with deterministic order (sorted) | pointer order and golden stability |
| `env.rs`: `EnvVar`, `EnvName`, `EnvPattern`, `PUBLIC`, 57 constants, `is_secret` | `Env` class with constants of a name value type; `EnvPattern.fill`; `isSecret` | SDK-SURF-01: hand layer must only use these constants; keywords: none in env names |
| `exit.rs`: `ExitCode.is_success/category`, `ErrorDetail.exit_code`, `*Status.is_success` | methods inside the emitted open-enum classes (Java cannot add them from another file) or a static helper class | JAVA-API-14 asks for a "16-member sysexit enum"; generated `ExitCode` has 14 known entries (13 non-success) |
| `contract.rs`: `MINIMUM_OCX`, `ERRORS`, `COMMANDS`, `PASSTHROUGH`, `MUTATING`, `REPORTS`, `command_version`, `report_version`, `decode_root` | `Contract` final class with `List`/`Map` constants (initialiser size: 78/38 entries, fine) and a `decodeRoot(String, JsonValue)` switch with 63 arms | the only decode-by-name entry the conformance harness needs |
| `commands.rs`: `GlobalOptions`, `<Words>Args` (required in `new`, `with_*` setters, `push`) | `<Words>Args` class: required in the constructor (varargs/`Iterable<String>`), optional setters returning `this` or an immutable copy (**open**); `Secret` for the 6 stdin-secret args; `push` package-private | SDK-API-01 |
| `impl Ocx { fn <command>(&self, &Args) }` (78 methods) | methods of one class | **forced:** no partial classes. Options (open): emit the whole `Ocx` class from the generator with the runtime text spliced in; a verbatim `OcxBase`/runtime class plus a generated subclass or default-method interface; a static generated `Commands` over a runtime interface. Rust visibility `pub(crate)` for `call*`/`argv` has no Java twin except package-private or a non-exported package (**open**) |
| method-name collisions (`OCX_METHODS`, `_command` suffix) | same technique for `Ocx` methods; plus Java keywords | wire/arg names that are Java keywords: **properties** `short`, `package`, `interface`, `private` (in `CommitInfo`, `EnvEntry`, `BinaryAttribution`, `IntegrationAttribution`, `LazyAdvisoryReport`, `EnvVarAttribution`, `NamespaceAttribution`, `PruneOutcome`, `SurfacesOut`); **arg ids** `default`, `package`. A command whose snake_case path would be a keyword is none (checked: no command word is a keyword) |
| type-name collisions (`RESERVED_TYPES`) | no generated type name equals a `java.lang` class (checked: none of `Boolean Byte Character Class Double Enum Error Exception Float Integer Long Math Number Object Override Package Process Record Runnable Runtime Short String Thread Throwable Void` is a golden type name); generated `Paths` equals `java.nio.file.Paths`; hand-layer names `Error`, `Outcome`, `Raw`, `Limits`, `Handshake`, `Ocx`, `Secret` are free (none is a golden type) | **(inference)**, from a name scan of `GOLD/types.rs` |
| `wire.rs` `Argv`, `Presence`, `Hyphen`, `Invocation` | template `Argv` (internal) with the same refusal messages; `Invocation` holds `List<String>` + optional secret bytes | SDK-SPAWN-01 |
| `spawn.rs` `parent_environment`, `child_environment`, `run`, `Tree` | template `Spawn`: `ProcessBuilder`, `environment().clear()` then the computed pairs, explicit charsets, drain stdout and stderr concurrently with a byte cap, stdin closed/null unless secret, tree kill via `ProcessHandle.descendants()` + `destroyForcibly()`, cancel via a token | SDK-SPAWN-01. **Facts to carry to the architect (general knowledge, not in these files):** `Process.destroy()` is SIGTERM on Unix, not SIGINT; there is no process-group start without a native call; `ProcessBuilder.environment()` is a case-insensitive map on Windows only. The corpus cases have mixed-case keys and expect `OCX_BINARY_PIN` replacement in any case on every OS, with caller keys compared exactly except on Windows (`spawn.rs:60,66-72`); an environment modelled as an ordered pair list, not a `Map`, reproduces the 14 cases |
| `runtime.rs` `Error` | exception hierarchy (11 variants) with the same fields; `Ocx(ErrorDocument)` branch on `exit_code`/`detail`, never `message` (SDK-ERR-01) | JAVA-API-14 wants a hierarchy keyed by exit status |
| `Outcome<R>`, `Raw` (`decode`, `into_outcome`) | `Outcome<R>` sealed type with `Success`/`Failed`; `Raw` with `byte[]` (JAVA-DATA-02: no array record components) | |
| `Limits`, `CancelToken`, `Handshake`, `Secret` | same fields and defaults (64 MiB, 4 MiB, 5 s, no timeout); `Secret` never prints | |
| handshake + `verify` before each command, `Unsupported` when `contract` is missing, `ContractMismatch` | template runtime unchanged in logic; `MINIMUM_OCX` must come from the generator input | see 16 (the stale `0.6.4`) |
| `lib.rs` re-exports | none: Java has no re-export; the public API is `module-info.java` + public classes | JPMS exports are hand-written |
| `Cargo`-level `serde` dependency | **zero dependency**: JSON reader/writer is template text (`JD:98-101`) | `JAVA-API-15` |

### 15.3 Templates for Java (verbatim text, placeholders)

`templates/java/{Runtime,Spawn,Wire,Json}.java` (Rust has three; the fourth is the JSON reader/writer that `serde_json` provides in Rust). Rust templates carry no crate or module name (siblings are `super::x`). A Java template carries a `package` line and imports, so either the generator substitutes a package name, or the package is fixed in the template. No `--package` flag exists today (**open**, interface-visible).

### 15.4 JVM facts that bound the emitter (general knowledge; verify before use)

- A method's bytecode is limited to 64 KiB and a class's constant pool to 65535 entries; the golden's biggest tables are `ErrorDetail` (~586 string constants, a `value -> constant` table and a `exitCode` switch with ~586 arms merged by result), `contract::COMMANDS` (78), `decode_root` (63 arms). One class per type keeps the pools small; a single `Types` class with 300 nested classes does not exceed them but is a reading burden.
- Generated code that needs `@Nullable` needs JSpecify on the compile path (JAVA-API-15 says `compileOnly`); `@NullMarked` once in `module-info.java` (JAVA-API-09/10); the generator output would depend on that annotation, which the Rust output has no analogue for.
- Code style gates (`JD:102`: Spotless, Checkstyle, Error Prone + NullAway, `-Werror` with enumerated `-Xlint`) run over generated sources in the Java repo unless excluded; the Rust backend emits rustfmt-clean text, so the Java emitter either emits formatter-clean text or the repo excludes the generated tree from format checks (**open**).

## 16. Every place Rust-only assumptions leak into "neutral" code

| # | Where | Leak | Effect on a Java backend |
|---|---|---|---|
| L1 | `SG/src/lib.rs:186-190` | `create_dir_all(out)` only; `fs::write(out.join(path))` | a nested path fails with "No such file or directory" |
| L2 | `SG/src/lib.rs:198-211,221-227` | `names(directory)` lists one level and the loop reads each entry as a file | a package tree makes `fs::read` fail on a directory; the test also hard-codes `Lang::Rust` and `tests/golden/rust` |
| L3 | `SG/src/rust.rs:28` | `MINIMUM_OCX = "0.6.4"` constant inside the Rust file, emitted as `contract::MINIMUM_OCX` and used in `Error::Unsupported` | the mandate says 0.7.0 (`JD:31-32`) and `RSDK` records `minimum-ocx = 0.7.0` (recon section 2); a Java backend that copies the constant emits a stale number; there is no IR field for it |
| L4 | `rust.rs:34-41` | `SUCCESS_STATUSES` table (6 enums, their success values) | policy for fail-closed success; absent from the IR; Java must repeat it or it is lifted |
| L5 | `rust.rs:31` | `OWNED_GLOBALS = [format, json, quiet]` | the SDK's argv ownership; absent from the IR |
| L6 | `rust.rs:1220-1258` | `classify(outputs)`: the five-way mapping of output modes to return shapes | neutral logic in a Rust file; must be shared or the 37/10/7/17/7 split can diverge |
| L7 | `rust.rs:1485` | `is_required`: a required switch is not a constructor parameter | argument-surface rule (SDK-API-01) |
| L8 | `rust.rs:1190-1192,1137-1186` | `ERROR_ROOT = "ErrorDocument"`; `decode` uses `ERRORS` for it | same constant also in `ir.rs:521-529` |
| L9 | `runtime.rs:22,478-481` | the template names IR types `VersionData`, `ContractVersions`, `ErrorDocument`, `ExitCode`, `GlobalOptions` and the root `"VersionData"` | no generator-time check; breakage appears at Rust compile time. A Java template has the same coupling |
| L10 | `ir.rs:224-254,643-651` | `pascal`, `variant_name`, `CATCH_ALL = "Unknown"`, `Code<n>` names: PascalCase naming and the `Unknown` arm name are in the IR | a Java backend must either accept PascalCase constants or recompute names from `EnumEntry.value`; compat code B08 protects `EnumEntry.name`, not `value` |
| L11 | `rust.rs:847-942` | doc escaping/backticking is rustdoc/clippy specific | Javadoc needs `<`, `>`, `&`, `@`, `*/`, `{@` handling; `description`s are markdown and contain `[env: ...]` hints (visible in `GOLD/commands.rs`) |
| L12 | `rust.rs:74-89` | `OCX_METHODS` (reserved `Ocx` method names) | a Java `Ocx` has different member names and Java keywords |
| L13 | `ir.rs` `TypeRef::Integer/Number` | numeric width is not in the IR; `format`/`minimum`/`maximum` are dropped (`ir.rs:593-601` allowlist keeps them for lint but lowering ignores them) | a Java backend maps `Integer` to `long`; no 32-bit or unsigned information exists to refine it |
| L14 | `command_traits.rs` header | "the runtime never retries them anyway" (passthrough) | hand-layer rule; the table itself is neutral |
| L15 | `rust.rs:18-22,1136` | `contract()` is the only caller of `command_traits` | a Java contract class calls it too |
| L16 | `lib.rs:154-158` + `main.rs:20-23` | only `--lang` and `--out`/`--contract` exist | no way to pass a package name or options without a CLI/interface change |
| L17 | `SG/README.md` | describes the lint only | doc debt |
| L18 | `OCX/crates/ocx_package_manager/src/launch.rs:719-726`, `workspace_structure.rs:1144-1145` | spawn/env firewalls enumerate Rust templates/goldens by exact path | no effect on `.java`; a Rust test that spawns a JDK needs rows |

## 17. Contradictions, negatives, leads

- **Contradiction (min version).** `JD:31-32` "refuses an older ocx" at 0.7.0, `RSDK` `minimum-ocx = 0.7.0`; generator constant `MINIMUM_OCX = "0.6.4"` (`rust.rs:28`, `GOLD/contract.rs`) and the Rust SDK's generated `contract::MINIMUM_OCX` is that value. Actual refusal of a 0.6.x binary comes from version equality, not from the constant (**inference**: `subsystem-interface-contract.md` says the error document is at version 2 for 0.7.0, so a 0.6.8 handshake reports a different `errors` value and `verify` fails with `ContractMismatch`; the `Unsupported` arm fires only when the `contract` key is missing, i.e. a binary older than 0.6.4).
- **Contradiction (paths).** `JD:101,211` cite `../ocx/.agents/adrs/adr_ocx_interface_contract.md`; that directory does not exist. The file is `OCX/.claude/artifacts/adr_ocx_interface_contract.md`; line 439 is the "Java (later) | shaded, relocated JSON library" row; `JD:101` resolves the conflict with JAVA-API-15.
- **Contradiction (exit enum).** `JAVA-API-14` says 16 members, the ADR 13; the generated `ExitCode` has 14 entries including `Success` (13 failures) plus `Unknown` (`GOLD/types.rs:6157-6190`). Counted from the golden.
- **Contradiction (compile locus).** `ADR:429` puts compile and integration tests of a golden in the SDK repo's CI; for Rust `ocx` itself compiles and tests the golden (`tests/sdk_rust.rs`, `ocx_sdk_consumer`, `sdk-floor`). Whether Java is "compare only" in `ocx` (`JD:235-237`) is therefore a choice, not a precedent.
- **Contradiction (recon).** Recon says the Rust golden totals 28013 lines; the files sum to 26501. Recon says `website/src/content/docs/integration/` holds a Rust page "per plan E6": correct (`rust.mdx`, also `python.mdx`).
- **Negative.** No backend trait, no `--package`/option flags, no Java or Python code in `ocx_sdkgen`, no BLESS/UPDATE variable, no shared "backend policy" module, no language-neutral corpus runner (the corpus README describes cases; harnesses are per language), no `RETRYABLE` emission, no `vendor_manifest` emission, no unit test for `Lang` beyond Rust.
- **Negative.** `fake_ocx.sh` and any Java template are not in the sdkgen package; only `bin/ocx-sdkgen`, `LICENSE`, `LICENSE-THIRD-PARTY.md`, `share/conformance` (`release.taskfile.yml:121-129`).
- **Lead.** Nothing in `ocx` today decides how the Java SDK learns the minimum version of the binary it was generated for (`MINIMUM_OCX` vs the `tested-ocx`/`minimum-ocx` records of `RSDK/Cargo.toml:50-55`).
- **Lead.** Whether a JDK may be added to `OCX/ocx.toml` `[group.test.tools]` (catalog has `adoptium/temurin`) if `ocx` CI is to compile the Java golden; `ocx.lock` and `basic-repo.yml` would change.
- **Lead.** The recon's `ocx-sdk-python` sibling was not read here.
- **Not verified.** The ruleset's `allowed_merge_methods`; the exact `cases` increment rule of `TEST_TARGET_MAP.toml` (header says "counts rise only"); any JDK behaviour marked general knowledge.
