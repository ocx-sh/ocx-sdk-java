# Design: The generated Java layer

- **Date:** 2026-12-18
- **Status:** Accepted, with ADR 0001; amended 2026-12-18 (stream mode, refusal data, log rendering, shared client), then a second time for two factories of the hand layer (`OcxCancelledException.of`, `Contract.reports()`)
- **Related:** [ADR 0001, the generated Java layer and the sdkgen Java backend](adr_0001_generated_java_layer.md)
  (contracts C-101 to C-136, scenarios S-101 to S-148)

This is the working specification a builder implements from, in `../ocx` (the backend) and in this repository
(the gates and tests around the committed output). Every section names the ADR contracts it serves. Java below is a
shape sketch: signatures, one example per shape. Where a sketch and a contract disagree, the contract wins.

Path shorthand: `SG` = `../ocx/crates/ocx_sdkgen`, `GOLD` = `SG/tests/golden/rust`, `TPL` = `SG/templates/rust`,
`OUT` = `ocx-sdk/src/generated/java` (the committed output in this repository).

Contents: [1 File tree](#1-emitted-file-tree) · [2 Rust to Java](#2-rust-item-to-java-counterpart) ·
[3 Type mapping](#3-type-mapping) · [4 Names](#4-identifier-mangling) · [5 JSON](#5-json-reader-and-writer) ·
[6 Client](#6-client-arguments-and-results) · [7 Process](#7-process-layer) · [8 Errors](#8-error-hierarchy) ·
[9 Tables](#9-contract-tables) · [10 Evolution](#10-evolution) · [11 Hygiene](#11-generated-code-hygiene) ·
[12 ocx changes](#12-changes-inside-ocx) · [13 Tests here](#13-tests-this-repository-owns) ·
[14 Rollout](#14-rollout)

## 1. Emitted file tree

Serves C-101, C-102, C-105.

- `--out` is a Java source root. The generator writes `<out>/sh/ocx/sdk/**` and nothing else. The package root is
  a literal in `java.rs` and in every template; there is no `--package` option.
- Three packages, all exported by this repository's hand-written `ocx-sdk/src/main/java/module-info.java`:

| Package | Holds | Plumbing kept package-private |
|---|---|---|
| `sh.ocx.sdk` | the client `Ocx` (template plus 116 spliced methods: 78 commands, 31 no-argument overloads and 7 stream overloads), 78 `<Words>Args`, the 16 `<Flag>Choice` enums (C-136), `GlobalOptions`, `Outcome`, `Raw`, `Streamed`, `Stdio`, `Limits`, `CancelToken`, `Handshake`, `Secret`, `StderrHandler`, `Root`, `Roots`, `Contract`, `PublicEnv`, `EnvName`, `EnvPattern`, `EnvVar`, the 12 exception classes | `Argv`, `Spawn`, `ChildEnvironment`, `Launcher`, `ProcessLauncher`, `ProcessTree`, `Capture`, `Pump`, `Generated`, every `push(Argv)`, `Contract.decodeRoot`, `Roots.byName` |
| `sh.ocx.sdk.types` | 280 contract types (190 structs, 74 open string enums, 2 open integer enums, 14 unions) and the `Model` base | `Wire`, `Unknowns`, `Generated`, `Model.walk` |
| `sh.ocx.sdk.json` | `JsonValue` and its six kinds, `Json` (parse and write), `JsonException` | `JsonReader`, `JsonWriter` |

- Why `Args` share the client's package: `push(Argv)` must not be callable by a caller, and JPMS non-export does
  not protect a classpath caller. Package-private access is the one protection that holds on both paths.
- Why types sit in their own package: their decode entry `fromJson` is public anyway (it lets callers build test
  fixtures), so nothing forces them into the client's package, and a separate package keeps the client's Javadoc
  index readable. The emitter fully qualifies cross-package references, so it needs no import logic beyond one
  JSpecify import (section 11).
- No hand-written file lives in `sh.ocx.sdk`, `sh.ocx.sdk.types` or `sh.ocx.sdk.json`. Hand code (session, retry,
  provision) lives in subpackages and calls only the public API (SDK-IDIOM-01). The generator owns its three
  directories outright, so the regenerate-and-diff gate compares one tree. One exception to "only the public API":
  the provision class reads its knob allowlist with its own `System.getenv` call (section 7.2).
- Nullness scope: each of the three packages has a template `package-info.java`,
  `@org.jspecify.annotations.NullMarked package sh.ocx.sdk.types;` with the package Javadoc. A classpath caller,
  where most Gradle builds run, does not see the module annotation, and Kotlin documents only class and package
  scope. Every hand package carries its own `package-info.java` too, because package scope does not cascade
  (JAVA-NULL-02). Recorded deviation from JAVA-API-09 and JAVA-NULL-02 (ADR, Architectural deviations).
- `module-info.java` (hand-written, JAVA-API-12):
  `@org.jspecify.annotations.NullMarked module sh.ocx.sdk { requires static org.jspecify; exports sh.ocx.sdk;
  exports sh.ocx.sdk.types; exports sh.ocx.sdk.json; exports <hand packages>; }`. No `requires java.compiler`.
  The JSpecify Gradle scope is ADR open question 2, run on its recommendation `compileOnlyApi`.

The tree, one line per file. Counts: `sh.ocx.sdk` 118 files (36 templates, 82 emitted), `types` 285 (5
templates), `json` 12 (all templates); 415 in total. Template files are copied byte for byte except for the
header (section 11) and the single splice in `Ocx.java`.

```tree
<out>/
  sh/
    ocx/
      sdk/
        AboutArgs.java                               emitted; public final
        AddArgs.java                                 emitted; public final
        Argv.java                                    template; package-private argv builder
        CancelToken.java                             template; public final
        Capture.java                                 template; package-private bounded pipe reader
        ChildEnvironment.java                        template; package-private, the generated layer's one System.getenv() reader
        CleanArgs.java                               emitted; public final
        ConfigPushArgs.java                          emitted; public final
        ConfigSetupArgs.java                         emitted; public final
        ConfigTestArgs.java                          emitted; public final
        ConfigUpdateArgs.java                        emitted; public final
        ConfigUpgradeArgs.java                       emitted; public final
        ConfigWhyArgs.java                           emitted; public final
        Contract.java                                emitted; public final tables
        DirenvExportArgs.java                        emitted; public final
        DirenvInitArgs.java                          emitted; public final
        EnvArgs.java                                 emitted; public final
        EnvName.java                                 template; public final
        EnvPattern.java                              template; public final
        EnvVar.java                                  template; public final
        ExecArgs.java                                emitted; public final
        ExportArgs.java                              emitted; public final
        Generated.java                               template; package-private CLASS-retention marker
        GlobalOptions.java                           emitted; public final
        Handshake.java                               template; public final
        ImportArgs.java                              emitted; public final
        IndexCatalogArgs.java                        emitted; public final
        IndexListArgs.java                           emitted; public final
        IndexRegenerateArgs.java                     emitted; public final
        IndexSignArgs.java                           emitted; public final
        IndexSyncArgs.java                           emitted; public final
        IndexUpdateArgs.java                         emitted; public final
        InitArgs.java                                emitted; public final
        InspectArgs.java                             emitted; public final
        Launcher.java                                template; package-private interface (test seam)
        LauncherExecArgs.java                        emitted; public final
        LauncherShimArgs.java                        emitted; public final
        Limits.java                                  template; public final, immutable
        LockArgs.java                                emitted; public final
        LoginArgs.java                               emitted; public final
        LogoutArgs.java                              emitted; public final
        Ocx.java                                     template + 116 spliced command methods (one marker line); public final
        OcxBinaryNotFoundException.java              template; public final
        OcxCancelledException.java                   template; public final
        OcxContractMismatchException.java            template; public final
        OcxDecodeException.java                      template; public final
        OcxException.java                            template; public abstract, package-private constructor
        OcxExitedException.java                      template; public final
        OcxFailedException.java                      template; public final
        OcxInvalidArgumentException.java             template; public final
        OcxOutputTooLargeException.java              template; public final
        OcxSpawnException.java                       template; public final
        OcxTimedOutException.java                    template; public final
        OcxUnsupportedException.java                 template; public final
        Outcome.java                                 template; public final, generic
        PackageAnnounceArgs.java                     emitted; public final
        PackageAttestArgs.java                       emitted; public final
        PackageCascadeCheckArgs.java                 emitted; public final
        PackageCascadeRepairArgs.java                emitted; public final
        PackageClaimArgs.java                        emitted; public final
        PackageCopyArgs.java                         emitted; public final
        PackageCreateArgs.java                       emitted; public final
        PackageDepsArgs.java                         emitted; public final
        PackageDescriptionPullArgs.java              emitted; public final
        PackageDescriptionPushArgs.java              emitted; public final
        PackageDeselectArgs.java                     emitted; public final
        PackageEnvArgs.java                          emitted; public final
        PackageExecArgs.java                         emitted; public final
        PackageExportArgs.java                       emitted; public final
        PackageImportArgs.java                       emitted; public final
        PackageInspectArgs.java                      emitted; public final
        PackageInstallArgs.java                      emitted; public final
        PackagePruneArgs.java                        emitted; public final
        PackagePullArgs.java                         emitted; public final
        PackagePushArgs.java                         emitted; public final
        PackageReceiptArgs.java                      emitted; public final
        PackageSbomArgs.java                         emitted; public final
        PackageSelectArgs.java                       emitted; public final
        PackageSignArgs.java                         emitted; public final
        PackageTestArgs.java                         emitted; public final
        PackageUninstallArgs.java                    emitted; public final
        PackageVendorArgs.java                       emitted; public final
        PackageVerifyArgs.java                       emitted; public final
        PackageWhichArgs.java                        emitted; public final
        PatchFreezeArgs.java                         emitted; public final
        PatchPublishArgs.java                        emitted; public final
        PatchPushArgs.java                           emitted; public final
        PatchSyncArgs.java                           emitted; public final
        PatchTestArgs.java                           emitted; public final
        PatchWhyArgs.java                            emitted; public final
        ProcessLauncher.java                         template; package-private, the one new ProcessBuilder
        ProcessTree.java                             template; package-private tree kill
        PublicEnv.java                               emitted; public final, 58 names
        PullArgs.java                                emitted; public final
        Pump.java                                    template; package-private stream pump, held-head scanner and write gate
        Raw.java                                     template; public final
        RemoveArgs.java                              emitted; public final
        Root.java                                    template; public final, generic decode key
        Roots.java                                   emitted; public final, one Root<T> per report root
        Secret.java                                  template; public final
        SelfActivateArgs.java                        emitted; public final
        SelfSetupArgs.java                           emitted; public final
        SelfUpdateArgs.java                          emitted; public final
        ShellAllowArgs.java                          emitted; public final
        ShellArgs.java                               emitted; public final
        ShellCompletionArgs.java                     emitted; public final
        ShellRevokeArgs.java                         emitted; public final
        ShellStateArgs.java                          emitted; public final
        Spawn.java                                   template; package-private run loop
        StatusArgs.java                              emitted; public final
        StderrHandler.java                           template; public @FunctionalInterface
        Stdio.java                                   template; public final, the caller streams of a stream call
        Streamed.java                                template; public final, the result of a stream call
        UpdateArgs.java                              emitted; public final
        UpgradeArgs.java                             emitted; public final
        VendorArgs.java                              emitted; public final
        VersionArgs.java                             emitted; public final
        package-info.java                            template; @NullMarked, package Javadoc
        types/
          About.java                                 emitted; struct
          ActivateMode.java                          emitted; open string enum
          AliasState.java                            emitted; union
          AnnotationRow.java                         emitted; struct
          AnnounceReport.java                        emitted; struct
          AppliedReport.java                         emitted; struct
          AssertionRecord.java                       emitted; struct
          AttestationOutcome.java                    emitted; struct
          AttestationReport.java                     emitted; struct
          AttestationReportSweep.java                emitted; struct
          AttestationReportSweptTag.java             emitted; struct
          AttestationStatus.java                     emitted; open string enum
          BeyondMajor.java                           emitted; struct
          BinaryAttribution.java                     emitted; struct
          BinaryPinReport.java                       emitted; struct
          BindingChange.java                         emitted; struct
          BindingState.java                          emitted; struct
          BlobCounts.java                            emitted; struct
          BootstrapEntry.java                        emitted; struct
          BootstrapStatus.java                       emitted; open string enum
          BranchRefUpdate.java                       emitted; open string enum
          BranchState.java                           emitted; open string enum
          BuildInfo.java                             emitted; struct
          BundleMetadataVersion.java                 emitted; open integer enum
          CandidateCounts.java                       emitted; struct
          CandidateOut.java                          emitted; struct
          Capability.java                            emitted; open string enum
          CapabilityCheckEntry.java                  emitted; struct
          CapabilityStatus.java                      emitted; open string enum
          CascadeReport.java                         emitted; struct
          Catalog.java                               emitted; struct
          CatalogEntry.java                          emitted; struct
          CatalogPreview.java                        emitted; struct
          CatalogPreviewEntry.java                   emitted; struct
          ChainOut.java                              emitted; struct
          CiInfo.java                                emitted; struct
          ClaimReport.java                           emitted; struct
          Clean.java                                 emitted; struct
          CleanEntry.java                            emitted; struct
          CleanKind.java                             emitted; open string enum
          CleanStatus.java                           emitted; open string enum
          ClosureDepOut.java                         emitted; struct
          ClosureEdgeOut.java                        emitted; struct
          ClosureOut.java                            emitted; struct
          CommitInfo.java                            emitted; struct
          ConditionList.java                         emitted; open string enum
          ConfigLayerOut.java                        emitted; struct
          ConfigSetupData.java                       emitted; struct
          ConfigSourceKind.java                      emitted; open string enum
          ConfigTestData.java                        emitted; struct
          ConfigTestLayer.java                       emitted; struct
          ConfigUpdateData.java                      emitted; struct
          ConfigUpdateStatus.java                    emitted; open string enum
          ConfigUpgradeReport.java                   emitted; struct
          ConfigUpgradeStatus.java                   emitted; open string enum
          ConfigWhyReport.java                       emitted; struct
          ConflictsOut.java                          emitted; struct
          ContractVersions.java                      emitted; struct
          CopiedPlatformRow.java                     emitted; struct
          CopyReport.java                            emitted; struct
          CopyStatus.java                            emitted; open string enum
          CredentialKind.java                        emitted; open string enum
          DecidingOut.java                           emitted; struct
          DeduplicatedOut.java                       emitted; struct
          DependenciesTrace.java                     emitted; struct
          Dependency.java                            emitted; struct
          DependencyNode.java                        emitted; struct
          DependencyTree.java                        emitted; struct
          DescriptionOutcome.java                    emitted; open string enum
          DiscoveryMethod.java                       emitted; open string enum
          Disposition.java                           emitted; open string enum
          DroppedPolicyOut.java                      emitted; struct
          DryRunEntry.java                           emitted; struct
          EntrySource.java                           emitted; union
          Entrypoint.java                            emitted; struct
          EntrypointConflictOut.java                 emitted; struct
          EnvEntry.java                              emitted; struct
          EnvStateReport.java                        emitted; struct
          EnvStateStatus.java                        emitted; open string enum
          EnvValueOut.java                           emitted; struct
          EnvVarAttribution.java                     emitted; struct
          EnvVars.java                               emitted; struct
          ErrorBody.java                             emitted; struct
          ErrorCategory.java                         emitted; open string enum
          ErrorContext.java                          emitted; struct
          ErrorDetail.java                           emitted; open string enum
          ErrorDocument.java                         emitted; struct
          ExitCode.java                              emitted; open integer enum
          ExportPlatformWord.java                    emitted; open string enum
          ExportReport.java                          emitted; struct
          ExportedPackageRow.java                    emitted; struct
          ExportedPlatformRow.java                   emitted; struct
          ExportedTag.java                           emitted; struct
          ExtraCaCertsEntry.java                     emitted; struct
          ExtraCaCertsStatusKind.java                emitted; open string enum
          FactOut.java                               emitted; struct
          FingerprintStatus.java                     emitted; open string enum
          FlatDependencies.java                      emitted; struct
          FlatDependency.java                        emitted; struct
          Forge.java                                 emitted; open string enum
          Generated.java                             template; package-private CLASS-retention marker
          Grant.java                                 emitted; open string enum
          GroupStatus.java                           emitted; struct
          HandoffFailure.java                        emitted; union
          HookEnabled.java                           emitted; open string enum
          HookStatus.java                            emitted; struct
          IdentitySource.java                        emitted; open string enum
          IgnoredKey.java                            emitted; struct
          IgnoredOut.java                            emitted; struct
          ImportPlatformWord.java                    emitted; open string enum
          ImportReport.java                          emitted; struct
          ImportedItem.java                          emitted; struct
          ImportedPlatformRow.java                   emitted; struct
          ImportedTag.java                           emitted; struct
          IndexFinding.java                          emitted; union
          IndexSignReport.java                       emitted; struct
          InspectReport.java                         emitted; struct
          InstallEntry.java                          emitted; struct
          Installs.java                              emitted; struct
          IntegrationAttribution.java                emitted; struct
          KeyBackendKind.java                        emitted; open string enum
          KeyOut.java                                emitted; struct
          Layer.java                                 emitted; struct
          LayerCounts.java                           emitted; struct
          LayerDrift.java                            emitted; open string enum
          LazyAdvisoryKind.java                      emitted; open string enum
          LazyAdvisoryReport.java                    emitted; struct
          LegacyRefreshOut.java                      emitted; struct
          LegacyRefreshStatus.java                   emitted; open string enum
          LintOut.java                               emitted; struct
          ListingStatus.java                         emitted; open string enum
          ListingVerification.java                   emitted; open string enum
          LocatedPath.java                           emitted; struct
          LocatedPaths.java                          emitted; struct
          LockEntry.java                             emitted; struct
          LockReport.java                            emitted; struct
          LockStatus.java                            emitted; struct
          LockVerdict.java                           emitted; open string enum
          LoginResult.java                           emitted; struct
          LogoutResult.java                          emitted; struct
          ManagedConfigEntry.java                    emitted; struct
          ManagedConfigStatusKind.java               emitted; open string enum
          ManagedView.java                           emitted; struct
          Metadata.java                              emitted; union
          Model.java                                 template; public abstract base, package-private constructor
          ModifierKind.java                          emitted; open string enum
          NamespaceAttribution.java                  emitted; struct
          NarrowingName.java                         emitted; open string enum
          Note.java                                  emitted; union
          Observation.java                           emitted; struct
          OriginReport.java                          emitted; open string enum
          OwnerEntry.java                            emitted; struct
          OwnerReport.java                           emitted; open string enum
          PackageCascadeCheck.java                   emitted; struct
          PackageCascadeRepair.java                  emitted; struct
          PackageDescription.java                    emitted; struct
          PackageDescriptions.java                   emitted; struct
          PackageInspect.java                        emitted; struct
          PackageReceipt.java                        emitted; struct
          PackageSettingsOut.java                    emitted; struct
          PatchFreezeReport.java                     emitted; struct
          PatchPublishReport.java                    emitted; struct
          PatchSourceOut.java                        emitted; struct
          PatchSyncReport.java                       emitted; struct
          PatchTestEntry.java                        emitted; struct
          PatchTestReport.java                       emitted; struct
          PatchWhyEntry.java                         emitted; struct
          PatchWhyReport.java                        emitted; struct
          PatchWorld.java                            emitted; open string enum
          PatchesView.java                           emitted; struct
          PathEntry.java                             emitted; struct
          PathKind.java                              emitted; open string enum
          Paths.java                                 emitted; struct
          PinOut.java                                emitted; struct
          PlannedWrite.java                          emitted; struct
          Platform.java                              emitted; struct
          PolicyReport.java                          emitted; struct
          PriorReport.java                           emitted; union
          PriorStatus.java                           emitted; struct
          ProfileEntry.java                          emitted; struct
          ProfileOutcomeKind.java                    emitted; open string enum
          PruneAction.java                           emitted; open string enum
          PruneIndexReport.java                      emitted; struct
          PruneOutcome.java                          emitted; struct
          PruneReason.java                           emitted; open string enum
          PruneSelection.java                        emitted; union
          PruneTag.java                              emitted; struct
          PullDryRun.java                            emitted; struct
          PullStatus.java                            emitted; open string enum
          PushCredentialKind.java                    emitted; open string enum
          PushKind.java                              emitted; open string enum
          PushReport.java                            emitted; struct
          PushStatus.java                            emitted; open string enum
          Reason.java                                emitted; union
          RefusedEntry.java                          emitted; struct
          RegenerateEntry.java                       emitted; struct
          RegenerateReport.java                      emitted; struct
          Removed.java                               emitted; struct
          RemovedEntry.java                          emitted; struct
          RemovedStatus.java                         emitted; open string enum
          RepairEntry.java                           emitted; struct
          RepairOutcome.java                         emitted; struct
          RepairStatus.java                          emitted; open string enum
          ReplayCounts.java                          emitted; struct
          RepositoryConflictOut.java                 emitted; struct
          RequiresChanged.java                       emitted; struct
          Resolution.java                            emitted; struct
          RuleOut.java                               emitted; struct
          RuleOutcome.java                           emitted; open string enum
          RuleSetOut.java                            emitted; struct
          RuleSetStatus.java                         emitted; open string enum
          RuleSetWhyOut.java                         emitted; struct
          RunSummary.java                            emitted; struct
          SbomEntry.java                             emitted; struct
          SbomListingReport.java                     emitted; struct
          SbomSummaryOut.java                        emitted; struct
          ScopeId.java                               emitted; open string enum
          ScopeIdReport.java                         emitted; open string enum
          ScopeReport.java                           emitted; union
          ScriptRunReport.java                       emitted; struct
          ScriptStatus.java                          emitted; open string enum
          SelectionReport.java                       emitted; union
          SelfSetupData.java                         emitted; struct
          SelfSetupStatus.java                       emitted; open string enum
          SelfUpdateData.java                        emitted; struct
          SelfUpdateStatus.java                      emitted; open string enum
          SessionPathEntry.java                      emitted; struct
          SessionPathOutcomeKind.java                emitted; open string enum
          ShadowedOut.java                           emitted; struct
          ShellStateReport.java                      emitted; struct
          SignatureEntry.java                        emitted; struct
          SignatureFormat.java                       emitted; open string enum
          SignatureLegReport.java                    emitted; struct
          SignatureReport.java                       emitted; struct
          SignatureReportSweep.java                  emitted; struct
          SignatureReportSweptTag.java               emitted; struct
          SignedPlatformReport.java                  emitted; struct
          SkipReason.java                            emitted; open string enum
          SkippedBinding.java                        emitted; struct
          SlotRow.java                               emitted; struct
          SlotStatus.java                            emitted; open string enum
          SourceLocation.java                        emitted; struct
          StatusReport.java                          emitted; struct
          SuccessorOut.java                          emitted; struct
          SuccessorStatus.java                       emitted; open string enum
          SupersededBase.java                        emitted; struct
          SurfaceOut.java                            emitted; struct
          SurfacesOut.java                           emitted; struct
          SweptStatus.java                           emitted; open string enum
          TagStatus.java                             emitted; open string enum
          TagUpgrade.java                            emitted; struct
          Tags.java                                  emitted; struct
          TagsEntry.java                             emitted; struct
          Tool.java                                  emitted; open string enum
          ToolStatus.java                            emitted; struct
          TracePath.java                             emitted; struct
          Transport.java                             emitted; open string enum
          TruncationReport.java                      emitted; open string enum
          Unknowns.java                              template; package-private pointer walker
          Unrepairable.java                          emitted; union
          UnsupportedRuleOut.java                    emitted; struct
          UpdateCheckData.java                       emitted; struct
          UpdateLayerOut.java                        emitted; struct
          UpdateReport.java                          emitted; struct
          UpgradeReport.java                         emitted; struct
          ValueKindReport.java                       emitted; open string enum
          Var.java                                   emitted; union
          VarVisibility.java                         emitted; open string enum
          VendorContentWord.java                     emitted; open string enum
          VendorReport.java                          emitted; struct
          VendoredPackageRow.java                    emitted; struct
          VerboseShellState.java                     emitted; struct
          VerboseUpdateReport.java                   emitted; struct
          VerboseUpgradeReport.java                  emitted; struct
          VerboseVersionData.java                    emitted; struct
          VerificationReport.java                    emitted; struct
          VersionData.java                           emitted; struct
          Visibility.java                            emitted; open string enum
          WarmedPath.java                            emitted; struct
          WarmedPaths.java                           emitted; struct
          WatchMember.java                           emitted; struct
          Wire.java                                  template; package-private decode and encode helpers
          WriteOutcome.java                          emitted; union
          WriteStatus.java                           emitted; open string enum
          package-info.java                          template; @NullMarked, package Javadoc
        json/
          Json.java                                  template; public final, parse and write
          JsonArray.java                             template; public record
          JsonBoolean.java                           template; public record
          JsonException.java                         template; public final, unchecked
          JsonNull.java                              template; public enum singleton
          JsonNumber.java                            template; public record, keeps the lexeme
          JsonObject.java                            template; public record
          JsonReader.java                            template; package-private strict parser
          JsonString.java                            template; public record
          JsonValue.java                             template; public sealed interface
          JsonWriter.java                            template; package-private compact writer
          package-info.java                          template; @NullMarked, Javadoc with the reader's limits
```

## 2. Rust item to Java counterpart

Every item the Rust backend emits (`GOLD/*.rs`), and where it goes.

| Rust item (file) | Java counterpart | Note |
|---|---|---|
| `lib.rs` module tree and `pub use` re-exports | none; three packages exported by the repo's `module-info.java` | Java has no re-export |
| `types.rs` struct, `#[non_exhaustive]`, `Option<T>` omitted when unset | `types/<Name>.java`, `public final class` extending `Model` | C-106 |
| `types.rs` open scalar enum with `Unknown(String)` or `Unknown(i64)` | `types/<Name>.java`, `public final class` with constants, `of`, `getValue`, `isKnown` | C-107 |
| `types.rs` union with `Unknown(Value)` | `types/<Name>.java`, `public abstract class`, nested arms, nested `Unknown` | C-108 |
| `types.rs` `pub type` alias (18) | erased to its target; the alias name appears in the getter's Javadoc | no file |
| hand `Serialize` / `Deserialize` impls | `public static T fromJson(JsonValue)` and `public JsonValue toJson()` per type | C-110 |
| `wire.rs` sealed `Unknowns`, `unknown_pointers()` | `Model.unknownPointers()` (public, final) plus package-private `walk(Unknowns)` | sorted RFC 6901 pointers |
| `wire.rs` `field`, `descend`, pointer escaping | `types/Unknowns.java` (package-private) | `~0`, `~1` |
| `wire.rs` `payload<T>(tag, value)` | inlined in each emitted union's `fromJson` | a bad payload names the tag |
| `wire.rs` `Secret` | `Secret.java` | `toString()` is `<redacted>` |
| `wire.rs` `Presence`, `Hyphen`, `Invocation`, `Argv` | `Argv.java` (package-private, nested enums) | same refusal reasons |
| `exit.rs` `ExitCode::is_success`, `category` | `ExitCode.isSuccess()`, `ExitCode.getCategory()` | inside the enum class |
| `exit.rs` `ErrorDetail::exit_code` | `ErrorDetail.getExitCode()`, the code a constructor argument of each constant | no 586-arm switch |
| `exit.rs` six `<Status>::is_success` | `isSuccess()` on those six classes, closed over `policy::SUCCESS_STATUSES` | D10 |
| `env.rs` `EnvVar`, `EnvName`, `EnvPattern` | `EnvVar.java`, `EnvName.java`, `EnvPattern.java` | no public constructors |
| `env.rs` `PUBLIC`, 58 constants, `is_secret` | `PublicEnv.java`: `all()`, 55 `EnvName` and 3 `EnvPattern` constants, `isSecret(String)` | C-123 |
| `contract.rs` `MINIMUM_OCX` | `Contract.MINIMUM_OCX`, package-private, `"0.7.0"` | used only in the `OcxUnsupportedException` message; section 12.4 raises it for both backends |
| `contract.rs` `ERRORS`, `COMMANDS`, `REPORTS` | `Contract.errorsVersion()`, `commandVersion(String)`, `reportVersion(String)`, `commands()`, `reports()` | methods, never compile-time constants (C-109); `reports()` lists the `REPORTS` names, section 9 (C-135) |
| `contract.rs` `PASSTHROUGH`, `MUTATING` | `Contract.isPassthrough(String)`, `isMutating(String)`, `isKnownCommand(String)` | read by the hand retry layer |
| `contract.rs` `Decoded`, `decode_root` | `Model` (public base); `Roots.byName` and `Contract.decodeRoot`, package-private | the corpus runner sits in the same package |
| `commands.rs` `GlobalOptions` | `GlobalOptions.java` | minus `format`, `json`, `quiet` |
| `commands.rs` 76 `<Words>Args` | 78 `<Words>Args.java`, including `AboutArgs` and `PatchFreezeArgs` | C-113 |
| `commands.rs` `impl Ocx` 78 methods | spliced into `Ocx.java` at one marker line | no partial classes in Java |
| `runtime.rs` `Error`, 11 variants | `OcxException` plus 11 final subclasses | C-121 |
| `runtime.rs` `Outcome`, `Raw`, `Limits`, `CancelToken`, `Handshake` | same names, one file each | |
| `runtime.rs` `Ocx` client, handshake, `verify`, `call*`, `failure`, `parse_error_document` | `Ocx.java` template; `call*` package-private | C-115 |
| `spawn.rs` `parent_environment`, `child_environment` | `ChildEnvironment.java`, the generated layer's only reader of `System.getenv()` | C-116 |
| `spawn.rs` `run`, `read_capped`, readers | `Spawn.java`, `Capture.java` | C-118, C-119 |
| `runtime.rs` `call_passthrough`, `own_error_document` | `callPassthrough`, returning `Raw`, same rule (`command` only) | buffered passthrough, Rust parity |
| none: Rust has no stream mode | the 7 stream overloads, `Stdio`, `Streamed`, `Pump.java`, `callStream` | C-128 to C-130, section 7.10; Java only, proposed upstream |
| `spawn.rs` process group, Job Object, `kill` | `ProcessTree.java` (descendants snapshot) | named divergence, section 7 |
| `serde_json` dependency | `json/*.java` templates | zero dependencies |

## 3. Type mapping

Serves C-106 to C-110, C-112.

### 3.1 Rules

| IR (`SG/src/ir.rs:51-96`) | Java | Notes |
|---|---|---|
| `Shape::Struct` | `public final class X extends Model`; private final fields; one private constructor; one `getX()` per field; `public static X fromJson(JsonValue)`; `public JsonObject toJson()`; `equals` and `hashCode` per class through `toJson()` | no public constructor ever, so a new field touches only private members |
| `Field.required = true` | getter returns the non-null type; scalars boxed | `Long`, `Boolean`, `BigDecimal`, `String` |
| `Field.required = false` | getter returns `@Nullable T`, `null` when absent or `null` on the wire | D4; serde `Option` parity |
| `Shape::ScalarEnum { base: String }` | `public final class X extends Model`; `public static final X <CONSTANT>` per entry; `static X of(String)`; `String getValue()`; `boolean isKnown()` | an unknown value is a fresh instance holding the value |
| `Shape::ScalarEnum { base: Integer }` | same over `long`: `static X of(long)`, `long getValue()` | `ExitCode`, `BundleMetadataVersion` |
| `Shape::Union` | `public abstract class X extends Model`, not sealed, package-private constructor; `public abstract String getType()`; one `public static final class <Arm> extends X` per tag; `public static final class Unknown extends X` with `JsonObject getJson()` | tag read first |
| `Shape::Alias(TypeRef)` | erased to the Java type of the target | `Digest` to `String`, `ByteSize` to `Long`, `Env` to `java.util.List<Var>` |
| `TypeRef::Named(n)` | the Java type of `n` in `sh.ocx.sdk.types` | |
| `TypeRef::String` | `String` | |
| `TypeRef::Integer` | `Long` | exact 64-bit, never through `double` |
| `TypeRef::Number` | `java.math.BigDecimal` | exact; no golden type uses it today |
| `TypeRef::Boolean` | `Boolean` | |
| `TypeRef::Array(t)` | `java.util.List<T>`, unmodifiable, copied once in `fromJson` | JAVA-DATA-01 spirit |
| `TypeRef::Map(t)` | `java.util.Map<String, T>`, unmodifiable, wire order kept | Rust sorts; the corpus compares by pointer |
| `TypeRef::Opaque` | `sh.ocx.sdk.json.JsonValue` | D7, byte-faithful |

Shared rules:

- `Model` (template, `types` package): `public abstract class Model { Model() {} public abstract JsonValue
  toJson(); public final java.util.List<String> unknownPointers(); public final String toString(); abstract void
  walk(Unknowns unknowns); }`. The package-private constructor and abstract `walk` close it to outside subclasses
  without `sealed`. `toString()` is the compact JSON of `toJson()`.
- Equality: each emitted class declares `equals` with `instanceof` (Error Prone `EqualsGetClass` is on by default)
  and `hashCode` beside it (JAVA-DATA-03), both through `toJson()`. Map equality ignores member order.
- `toString` does not redact: report types carry no secret mark in the contract, the same as the Rust `Debug`
  derive. Redaction applies to `Secret`, `Ocx.toString()` and every `Args.toString()` (section 6.6).
- Report types are not `Serializable`. An exception that must cross a Gradle worker boundary stores JSON text
  (section 8).

### 3.2 Worked example: struct

`ConfigUpdateData` (`GOLD/types.rs:2203`), abridged to four of its fields.

```java
// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 The OCX Authors
// Code generated by ocx-sdkgen. DO NOT EDIT.

package sh.ocx.sdk.types;

import org.jspecify.annotations.Nullable;

/** The result of <code>ocx config update</code>, on both the update and the check path. */
@Generated
public final class ConfigUpdateData extends Model {
    private final ConfigUpdateStatus status;
    private final @Nullable String digest;
    private final Boolean drift;
    private final java.util.@Nullable List<UpdateLayerOut> configLayers;

    private ConfigUpdateData(ConfigUpdateStatus status, @Nullable String digest, Boolean drift,
            java.util.@Nullable List<UpdateLayerOut> configLayers) { ... }

    /** What the run found or did. */
    public ConfigUpdateStatus getStatus() { return status; }

    /** The local snapshot's manifest digest. A <code>Digest</code>. */
    public @Nullable String getDigest() { return digest; }

    /** Whether the registry's current digest differs from the local snapshot. */
    public Boolean getDrift() { return drift; }

    /** One row per chain document after the refresh. */
    public java.util.@Nullable List<UpdateLayerOut> getConfigLayers() { return configLayers; }

    /** Decodes the value; {@code JsonException} names the first property that does not fit. */
    public static ConfigUpdateData fromJson(sh.ocx.sdk.json.JsonValue json) {
        sh.ocx.sdk.json.JsonObject o = Wire.object(json);
        return new ConfigUpdateData(
                Wire.required(o, "status", ConfigUpdateStatus::fromJson),
                Wire.optional(o, "digest", Wire::string),
                Wire.required(o, "drift", Wire::bool),
                Wire.optional(o, "config_layers", Wire.list(UpdateLayerOut::fromJson)));
    }

    @Override
    public sh.ocx.sdk.json.JsonObject toJson() {
        return Wire.build().put("status", status).putOptional("digest", digest).put("drift", drift)
                .putOptional("config_layers", configLayers).done();
    }

    @Override
    void walk(Unknowns u) { u.field("status", status); u.field("config_layers", configLayers); }

    @Override
    public boolean equals(@org.jspecify.annotations.Nullable Object other) {
        return other instanceof ConfigUpdateData that && toJson().equals(that.toJson());
    }

    @Override
    public int hashCode() { return toJson().hashCode(); }
}
```

Each field costs the emitter one field line, one constructor parameter, one getter, one decode argument, one encode
call and, when the field can hold an unknown, one walk call. The decode expression comes from one recursive
function over `TypeRef`: `Named(n)` gives `N::fromJson`, `Array(t)` gives `Wire.list(<t>)`, `Map(t)` gives
`Wire.map(<t>)`, `Opaque` gives `Wire::opaque`, each scalar its `Wire::` reference.

### 3.3 Worked example: open string enum

`ConfigUpdateStatus` (`GOLD/types.rs:2287`).

```java
/** What a <code>config update</code> run found or did. */
@Generated
public final class ConfigUpdateStatus extends Model {
    /** No managed-config tier is configured. */
    public static final ConfigUpdateStatus NOT_CONFIGURED = new ConfigUpdateStatus("not_configured", true);
    /** The registry was probed and its digest matches the local snapshot. */
    public static final ConfigUpdateStatus UNCHANGED = new ConfigUpdateStatus("unchanged", true);
    public static final ConfigUpdateStatus UPDATED = new ConfigUpdateStatus("updated", true);
    public static final ConfigUpdateStatus WOULD_UPDATE = new ConfigUpdateStatus("would_update", true);

    private static final java.util.Map<String, ConfigUpdateStatus> byValue =
            Wire.index(NOT_CONFIGURED, UNCHANGED, UPDATED, WOULD_UPDATE);

    private final String value;
    private final boolean known;

    private ConfigUpdateStatus(String value, boolean known) { ... }

    /** The constant for a known value, otherwise an instance that keeps the value as sent. */
    public static ConfigUpdateStatus of(String value) { ... }
    public static ConfigUpdateStatus fromJson(sh.ocx.sdk.json.JsonValue json) { return of(Wire.string(json)); }
    /** The wire value, verbatim. */
    public String getValue() { return value; }
    /** Whether this SDK was generated knowing the value. */
    public boolean isKnown() { return known; }
    @Override public sh.ocx.sdk.json.JsonString toJson() { ... }
    @Override void walk(Unknowns u) { if (!known) { u.here(); } }
    // equals and hashCode by value
}
```

- Constants are UPPER_SNAKE of `EnumEntry.name` (section 4), so compat rule B08 (`SG/src/compat.rs:37`) protects
  the Java names exactly as it protects Rust variants.
- The six status classes of `policy::SUCCESS_STATUSES` add `public boolean isSuccess()`, true for the listed
  values only, false for any other or unknown value (D10).
- `byValue` is built from a varargs call, not `Map.of` (whose iteration order is randomised, JAVA-PLAT-11). It is
  lowerCamel on purpose: no UPPER_SNAKE constant can ever equal it, so a future entry named `Known` cannot collide
  with the index field (section 4).

### 3.4 Worked example: open integer enum

`ExitCode` (`GOLD/types.rs:6157`), and `ErrorDetail` for the slug-to-code link.

```java
@Generated
public final class ExitCode extends Model {
    /** The command succeeded. */
    public static final ExitCode SUCCESS = new ExitCode(0L, ErrorCategory.INTERNAL, true);
    /** A transient failure; the same command may succeed on retry. */
    public static final ExitCode TEMP_FAIL = new ExitCode(75L, ErrorCategory.TEMP_FAIL, true);
    // ... 14 known codes in contract order
    public static ExitCode of(long value) { ... }
    public long getValue() { ... }
    public boolean isKnown() { ... }
    /** True for code 0 alone; any other known or unknown code is a failure. */
    public boolean isSuccess() { ... }
    /** The error category of a known code; {@code null} for an unknown one. */
    public @Nullable ErrorCategory getCategory() { ... }
}

public final class ErrorDetail extends Model {
    public static final ErrorDetail INDEX_RESOLUTION_BLOCKED =
            new ErrorDetail("index_resolution_blocked", ExitCode.POLICY_BLOCKED, true);
    // ... 586 slugs
    /** The exit code the slug ships under; {@code null} for an unknown slug. */
    public @Nullable ExitCode getExitCode() { ... }
}
```

- Static initialiser order `ErrorDetail` to `ExitCode` to `ErrorCategory` has no back edge. `java.rs` asserts the
  reference graph between enum classes is acyclic, because a cycle yields `null` constants at run time with no
  compile error.
- Size: `ErrorDetail.<clinit>` holds 586 constants at about 17 bytes each plus the index call, about 16 KiB of the
  64 KiB method limit, and about 3,000 constant-pool entries of 65,535. `java.rs` refuses an open enum of more
  than 2,000 entries with a message to split the initialiser, because `ocx` CI has no `javac` to report
  `code too large`.

### 3.5 Worked example: union

`HandoffFailure` (`GOLD/types.rs:6806`).

```java
/** Why the handoff to a new binary failed. */
@Generated
public abstract class HandoffFailure extends Model {
    HandoffFailure() {}

    /** The <code>type</code> tag as sent. */
    public abstract String getType();

    public static HandoffFailure fromJson(sh.ocx.sdk.json.JsonValue json) {
        // 1. the value must be an object, else JsonException
        // 2. "type" must be present and a string, else JsonException("a union object needs a string type")
        // 3. a known tag decodes its arm; any JsonException inside is rethrown naming the tag (D3)
        // 4. any other tag yields new Unknown(object), keeping the whole object
    }

    /** The new binary could not be started. */
    @Generated                                          // on every nested arm: each is its own class file
    public static final class SpawnFailed extends HandoffFailure {
        /** The underlying error. */
        public String getMessage() { ... }
        @Override public String getType() { return "spawn_failed"; }
    }

    /** The new binary's setup exited non-zero. */
    @Generated
    public static final class Exited extends HandoffFailure {
        /** The setup's exit code. */
        public Long getExitCode() { ... }
    }

    @Generated
    public static final class Signalled extends HandoffFailure { public Long getSignal() { ... } }

    /** A variant this SDK was not generated for: the whole object, as sent. */
    @Generated
    public static final class Unknown extends HandoffFailure {
        public sh.ocx.sdk.json.JsonObject getJson() { ... }
        @Override public String getType() { ... }      // the tag as sent
    }
}
```

- `toJson()` of a known arm writes `type` first, then the arm's fields in IR order (`SG/src/rust.rs:346-397`);
  of `Unknown`, the stored object unchanged. `walk` of `Unknown` reports the union's own pointer.
- An arm's fields are the IR `Variant.fields` (the union's shared properties, then the referenced struct's, then
  the arm's own; `type` removed, `SG/src/ir.rs:476-481`).
- Callers write `if (failure instanceof HandoffFailure.Exited e) { ... }` in Java 17, `is HandoffFailure.Exited ->`
  with a required `else` in Kotlin, and `instanceof` in Groovy.

### 3.6 Worked example: alias

`Digest = String`, `ByteSize = i64`, `Env = Vec<Var>`, `Entrypoints = BTreeMap<String, Entrypoint>`
(`GOLD/types.rs`, the 18 `pub type` lines). No file is written. A field of alias type gets the target's Java type
and its getter's Javadoc ends with "A <code>Digest</code>." so the contract name stays visible. A wrapper class
would add 18 public types and conversions for no check the wire enforces, and the alias name could only move to a
wrapper later as a break; erasing is the cheaper one-way door.

### 3.7 Worked example: opaque

`IntegrationAttribution.payload: OpaqueJson` and `Integrations = BTreeMap<String, Value>` (`GOLD/types.rs:7488`).

```java
/** The interpolated payload, emitted exactly as composed. */
public sh.ocx.sdk.json.JsonValue getPayload() { ... }

/** ... A <code>Integrations</code>. */
public java.util.Map<String, sh.ocx.sdk.json.JsonValue> getIntegrations() { ... }
```

The value is the parsed tree itself: number lexemes, member order and nested `null`s survive, and `toJson()` writes
it back unchanged (D7). `walk` never descends into opaque values.
A required opaque field refuses only an absent key: a JSON `null` there is a value (`Wire.requiredOpaque`),
as the Rust SDK's `Value` field accepts it.

## 4. Identifier mangling

Serves C-105, C-107. All rules are in `java.rs`; any collision left after them is a generation error
(`GenerateError::Backend`), never a silent suffix.

| Input | Rule | Examples and hazards |
|---|---|---|
| Type name | the IR name with non-alphanumerics removed (as `type_name`, `SG/src/rust.rs:762`); append `Type` when the result is in the frozen reserved set | reserved set = every public top-level type of `java.lang` in JDK 25 (materialised as a list in `java.rs`) plus the template names `Model`, `Wire`, `Unknowns`, `Generated`, `Json*`, `Ocx*`, `Root`, `Roots`, `Contract`, `PublicEnv`, `EnvName`, `EnvPattern`, `EnvVar`, `Outcome`, `Raw`, `Streamed`, `Stdio`, `Pump`, `Limits`, `CancelToken`, `Handshake`, `Secret`, `StderrHandler`, `GlobalOptions`; no golden type hits it today |
| Type name versus an emitted name in another package | a contract type equal to an emitted `<Words>Args` name, or to any public name in `sh.ocx.sdk` or `sh.ocx.sdk.json`, fails generation | the set is not frozen, so renaming either side would be a silent break |
| Case-folded path | two emitted paths equal ignoring case fail generation | a Windows or macOS checkout, and javac's `output-file-clash` lint |
| Getter | `get` + PascalCase of the wire name split on every non-alphanumeric run, booleans included | `os.version` to `getOsVersion`, `package` to `getPackage`, `short` to `getShort`, `interface` to `getInterface`, `private` to `getPrivate` |
| Getter equal to an `Object` member | `getClass` becomes `getClassValue` | no `class` property exists today |
| Two wire names mapping to one getter in a class | generation fails | none today |
| Private field, constructor parameter | lowerCamel of the wire name or arg id; a Java keyword, literal or `_` gets `_` appended | not API: Kotlin cannot pass Java arguments by name |
| Enum constant | UPPER_SNAKE of `EnumEntry.name`: split at lower-to-upper, letter-to-digit, digit-to-letter, and before the last capital of an acronym run | `UsageError` to `USAGE_ERROR`, `UnknownValue` to `UNKNOWN_VALUE`, `Code64` to `CODE_64`, `HTTPError` to `HTTP_ERROR` |
| Two constants with one UPPER_SNAKE name | generation fails | |
| Private static members of an emitted class | lowerCamel (`byValue`) | can never equal an UPPER_SNAKE constant, so no future entry collides with them |
| Union arm class | the IR `variant_name(tag)` (`SG/src/ir.rs:247-254`; tag `unknown` is already `UnknownValue`); an arm named like its union gets `Variant` | `Var.Path`, `Var.List`, `EntrySource.Package` |
| References inside a union file | a `java.lang` type the emitter uses (`String`, `Long`, `Boolean`, `Object`, `Override`) whose simple name equals an arm is written `java.lang.X`; a same-package type equal to an arm name is written `sh.ocx.sdk.types.X` | `EntrySource.Package` shadows `java.lang.Package`. An arm keeps its name when it equals a `java.lang` type (`EntrySource.Package`): the consumer build switches the Error Prone check `AvoidCommonTypeNames` off and records the reason in its deviation rule. |
| JDK types outside `java.lang` | always fully qualified (`java.util.List`, `java.nio.file.Path`, `java.math.BigDecimal`) | no import logic; `Var.List` cannot shadow `java.util.List` |
| Types of another SDK package | fully qualified (`sh.ocx.sdk.json.JsonValue`, `sh.ocx.sdk.types.ExitCode`) | Error Prone `UnnecessarilyFullyQualified` is off by default |
| Args class | PascalCase of the path words + `Args`, as `args_name` (`SG/src/rust.rs:1430`) | `PackageInstallArgs`, `ImportArgs`, `AboutArgs` |
| Setter | `with` + PascalCase of the arg id | `withPull`, `withNoProfile`, `withPackage`, `withDefault`, `withWith`, `withSelfView` |
| Command method | lowerCamel of the path words; `Command` appended when the result is a Java keyword or equals a frozen `Ocx` member name or an `Object` method | `packageInstall`, `import` to `importCommand` |
| Frozen `Ocx` members | `of`, `discover`, `withEnv`, `withSecretEnv`, `withoutEnv`, `withGlobals`, `withLimits`, `withCancel`, `withStderrHandler`, `getBinary`, `handshake`, plus `Object` members; a later template member must not equal any existing command method (a `java.rs` test) | |
| Env constant | the name with `{` and `}` removed (`SG/src/rust.rs:1204-1215`) | `OCX_AUTH_{REGISTRY}_TOKEN` to `OCX_AUTH_REGISTRY_TOKEN` |
| Root constant in `Roots` | UPPER_SNAKE of the root name's alphanumeric words | `LockReport` to `LOCK_REPORT`, `SweepReport<SignatureReport>` to `SWEEP_REPORT_SIGNATURE_REPORT`, `ErrorDocument` to `ERROR_DOCUMENT` |

Hazards checked against the live contract: keyword properties `interface`, `package`, `private`, `short`; dotted
properties `os.features`, `os.version`; keyword arg ids `default`, `package`; the command word `import`; type names
`Env` (an alias, no file) and `Platform` (a struct, no clash: no template is named `Platform`).

## 5. JSON reader and writer

Serves C-110, C-111, C-112. All template text in `sh.ocx.sdk.json`; the reader and writer are package-private.

### 5.1 API

```java
package sh.ocx.sdk.json;

/** A JSON value as ocx printed it. The six kinds are closed by RFC 8259, so the type is sealed. */
public sealed interface JsonValue
        permits JsonObject, JsonArray, JsonString, JsonNumber, JsonBoolean, JsonNull {
    /** RFC 6901; {@code null} when nothing is there. */
    default @Nullable JsonValue at(String pointer) { ... }
    /**
     * Compact JSON text, as {@code Json.writeUtf8} writes it. Strings and structure match serde_json's compact
     * form byte for byte; a number is its stored lexeme, which serde_json may rewrite (section 5.3).
     */
    @Override String toString();
}

// Each of the six kinds overrides toString() explicitly with the compact writer's text: a record's implicit
// toString and Enum.toString would satisfy the abstract redeclaration above without returning JSON.
public record JsonObject(java.util.Map<String, JsonValue> members) implements JsonValue {
    // compact constructor: copy into an unmodifiable LinkedHashMap, wire order kept
    public @Nullable JsonValue get(String key) { ... }   // null: absent; JsonNull.INSTANCE: null on the wire
    @Override public String toString() { ... }
}
public record JsonArray(java.util.List<JsonValue> items) implements JsonValue {}    // List.copyOf; toString too
public record JsonString(String value) implements JsonValue {}   // compact constructor refuses a lone surrogate
public record JsonNumber(String lexeme) implements JsonValue {   // compact constructor validates RFC 8259 text
    public static JsonNumber of(long value) { ... }                // and the 1,000-character cap
    public boolean isIntegral() { ... }
    public long longValueExact() { ... }                         // JsonException when not an exact long
    public java.math.BigDecimal decimalValue() { ... }           // JsonException when BigDecimal cannot hold it
}
public record JsonBoolean(boolean value) implements JsonValue {}
public enum JsonNull implements JsonValue { INSTANCE; @Override public String toString() { return "null"; } }

public final class Json {
    public static JsonValue parse(String text) { ... }
    public static JsonValue parseUtf8(byte[] utf8) { ... }
    public static byte[] writeUtf8(JsonValue value) { ... }
}

/** The input is not JSON, or not the shape a type expects; the message names the JSON pointer. */
public final class JsonException extends RuntimeException {
    public JsonException(String message) { ... }
    public JsonException(String message, @Nullable Throwable cause) { ... }
    private static final long serialVersionUID = 1L;
}
```

- Sealing and records are right here and nowhere else: JSON's six kinds never grow, so a Kotlin `when` over
  `JsonValue` is exhaustive for good, and a record's canonical constructor never changes.
- The package Javadoc (`json/package-info.java`) states that it reads `ocx` output, is not a general-purpose JSON
  library, and lists the reader's limits: depth 127, number lexeme 1,000 characters, duplicate keys refused.
- `Json.parse` from a caller has no input size cap; inside the SDK the input is already capped by `Limits`
  (JAVA-SEC-11). Strings and keys need no cap of their own: their decode is linear in the input, which is already
  in memory. The only superlinear step, `BigDecimal` and `BigInteger` parsing of a long digit run, is bounded by
  the lexeme cap (RFC 8259 §9 permits such limits).
- `JsonException` has public constructors so the `types` package can throw it; it is a leaf class.

### 5.2 Reader rules

| Concern | Rule | Why |
|---|---|---|
| Shape | a tree, recursive descent over `byte[]` | a union's `type` may come last; `Unknown` keeps the whole object |
| Encoding | strict UTF-8 (`CharsetDecoder` with `REPORT`); a BOM is refused | serde_json does the same |
| Strings | escapes per RFC 8259; `\uD83D\uDE00` pairs join; a lone surrogate escape is refused; a raw control character below U+0020 is refused | a Java `String` could hold a lone surrogate, which would not round-trip |
| Numbers | kept as the lexeme of any range; a lexeme longer than 1,000 characters refused; leading zeros, `+`, `NaN` and `Infinity` refused | opaque numbers survive any range; the cap bounds the quadratic `BigDecimal` parse (Jackson's `StreamReadConstraints` default is also 1,000) |
| Duplicate keys | refused; the message names the key and pointer; overrides JSONTestSuite's two `y_object_duplicated_key*` files | a doubled `retryable` must not be decided by order; proposed upstream as corpus case `synthetic_duplicate_key` |
| Depth | the 128th nested container refused, 127 accepted | serde_json's `remaining_depth` starts at 128 and fails on reaching 0 (`serde_json-1.0.157/src/de.rs:63,1493-1495`); never a `StackOverflowError` |
| Trailing content | anything after the value except whitespace refused | |

Deliberate divergences from `serde_json` without `arbitrary_precision` (`../ocx/Cargo.toml:104`), each pinned in
`JsonReaderTest`:

1. A duplicate key is refused; serde's `Value` keeps the last one.
2. A number of any range is kept as its lexeme; serde refuses `1e999` and a 400-digit integer as "number out of
   range".
3. A lexeme over 1,000 characters is refused; serde reads a long in-range lexeme such as `0.000...1`.

The writer keeps lexemes too, so `1.50`, `1E5` and `-0` are written unchanged where serde writes `1.5`, `100000.0`
and `-0.0`.

### 5.3 Writer rules

Compact, no whitespace, members in stored order. Escapes `"` and `\`; `\b`, `\f`, `\n`, `\r`, `\t`; other code points
below U+0020 as `\u00xx` with lowercase hex; everything else raw UTF-8; `/` never escaped; a number as its stored
lexeme. Strings and structure follow serde_json's compact form, so a cross-SDK byte comparison holds for a tree
whose numbers are already in serde's canonical form; any other number differs (section 5.2).

### 5.4 Decode algorithm per shape

- Root (`Root<T>.decode`, in `sh.ocx.sdk`): require an object; read `schema_version` (a missing or non-integer value
  counts as found 0); compare with the generated version (`Contract.errorsVersion()` for `ErrorDocument`); a
  difference throws `OcxContractMismatchException(subject = root name, expected, found)` before the payload is read
  (D8). Then `T.fromJson(object)`; `schema_version` is not a field of the payload and is ignored like any unknown key.
- Struct: require an object (else `JsonException`). Per IR field in order: required and absent, or present `null`,
  is an error naming the pointer (D5); optional and absent or `null` is unset (D4); present decodes through the
  field's decoder, and an inner error is rethrown with the pointer prefixed. Every other key is ignored and not
  kept (D1).
- Open string enum: require a string; `of(value)`. Open integer enum: require an integral number within `long`;
  `of(value)`. Any other kind is an error.
- Union: section 3.5. A union object's unknown properties beside a known tag are ignored by the arm.
- `Long` field: an integral lexeme `-?(0|[1-9][0-9]*)` that fits `long`; `1.0` and `1e3` are errors, as serde
  refuses a float for `i64` (D6).
- `Boolean`, `String`: the matching kind only. `BigDecimal`: any number lexeme `BigDecimal` can hold; its
  `NumberFormatException` (for example "Exponent overflow." on `1e99999999999`) becomes a `JsonException` naming
  the pointer.
- Array, map: element by element with the index or key as the pointer segment.
- Opaque: the subtree as is.

### 5.5 The `toJson` contract

For every type `T` and decoded `x`: `T.fromJson(x.toJson()).equals(x)` (C-110). Known fields in IR order, a union's
`type` first, unset optionals omitted, unknown enum values and unknown union objects verbatim, opaque values
unchanged. Unknown properties of a known struct are dropped, as in Rust. The corpus runner reads
`x.toJson().at(pointer)` for every `fields` and `absent` pointer (`discover_contract_corpus.md` §3.3).

## 6. Client, arguments and results

Serves C-113, C-114, C-115, C-126, C-128, C-132, C-133.

### 6.1 The client

```java
public final class Ocx {
    /** Absolute regular file; on Windows only a name ending in .exe, in any case. */
    public static Ocx of(java.nio.file.Path binary) { ... }
    /** OCX_BINARY_PIN when non-empty, else the first absolute PATH entry holding ocx (ocx.exe on Windows). */
    public static Ocx discover() { ... }

    public Ocx withEnv(String name, String value) { ... }        // a copy; refuses an invalid name or value
    public Ocx withSecretEnv(String name, String value) { ... }  // value redacted in toString()
    public Ocx withoutEnv(String name) { ... }                   // removes an inherited variable in the child
    public Ocx withGlobals(GlobalOptions globals) { ... }
    public Ocx withLimits(Limits limits) { ... }
    public Ocx withCancel(CancelToken token) { ... }
    public Ocx withStderrHandler(StderrHandler handler) { ... }
    public java.nio.file.Path getBinary() { ... }
    public Handshake handshake() { ... }                          // cached, shared by every copy

    Ocx(java.nio.file.Path binary, Launcher launcher) { ... }    // package-private test seam

    // sdkgen:commands
}
```

- Immutable and thread-safe (C-133): concurrent calls share no mutable state but the handshake cell, and each
  call owns its process, threads and buffers. Every wither returns a copy that shares one handshake cell, because the handshake
  depends on the binary alone. The fetch runs outside a lock; two threads may both run `version` once, and the
  first stored answer wins, as Rust's `OnceLock` (`TPL/runtime.rs:448-454`).
- The 78 command methods, their 31 no-argument overloads and the 7 stream overloads of the passthrough commands
  sit flat on `Ocx`, in path order, spliced at the marker line `    // sdkgen:commands`.
  `java.rs` runs one `replacen(marker, methods, 1)` and a unit test asserts the marker occurs exactly once. Grouped
  sub-clients (`ocx.packages().install()`) would add types and diverge from Rust and Python.

### 6.2 Argument objects

```java
@Generated
public final class PackageAttestArgs {
    /** Required arguments in contract order; a switch is never one (policy::is_required). */
    public PackageAttestArgs(java.nio.file.Path predicate, String predicateType, String identifier) { ... }
    /** Each optional argument has one setter; it returns a copy and leaves this object unchanged. */
    public PackageAttestArgs withPlatform(String platform) { ... }
    public PackageAttestArgs withTags(java.util.List<String> tags) { ... }    // replaces earlier values
    public PackageAttestArgs withIdentityTokenStdin(Secret value) { ... }     // stdin_secret: bytes to stdin
    public PackageAttestArgs withNoTty(boolean value) { ... }
    void push(Argv argv) { ... }                                              // package-private
    @Override public String toString() { ... }                                // the C-132 rendering through Argv.tokens(); a secret shows as its bare flag
}
```

| `ValueKind` (`SG/src/ir.rs:167-177`) | Java parameter type |
|---|---|
| `Switch` | `boolean` (never a constructor parameter) |
| `String`, `Identifier`, `Platform` | `String` |
| `Choice(values)` | the enum `<Flag>Choice` (C-136); `push` sends its `value()` |
| `Path` | `java.nio.file.Path` |
| `Integer` | `long` (Java `withJobs(4)` compiles; a boxed `Long` would need `4L`) |
| `multiple` | `java.util.List<T>` of the above; no varargs (a Kotlin caller cannot pass generic varargs cleanly) |
| `stdin_secret` (6 switch-typed flags) | `Secret`, as Rust's `with_identity_token_stdin(value: Secret)` (`GOLD/commands.rs:424`); the flag goes to argv, the bytes to stdin |

- Setters take non-null values (`@NullMarked`); there is no unset, as in Rust. A fresh `Args` is the unset state.
- An empty `Args` class has an explicit public no-argument constructor (lint `missing-explicit-ctor`).
- `push` emits the `Argv` calls of `bind` (`SG/src/rust.rs:1618`): `switch`, `secret`, `flag`, `operand`, `positional`,
  and `terminator` where needed. The grammar is ADR C-126, ported from `TPL/wire.rs:195-316`: argv order is
  `[binary, --format=json, globals..., words..., flags..., positionals..., --, operands...]`, the final `--` only
  when an operand follows; every flag value is one `--long=value` token, an empty value included; a switch and a
  stdin-secret flag are a bare `--long`. `ArgvTest.grammarAndRefusals` (S-133) pins it.
- `GlobalOptions` has the same shape over `Ir.globals` minus `policy::OWNED_GLOBALS` (`format`, `json`, `quiet`),
  set once with `Ocx.withGlobals`.

### 6.3 Commands, one per output mode

The mode comes from `policy::classify` (`SG/src/rust.rs:1237-1258`); the split is 37 report, 10 outcome, 7 empty
and 24 raw (17 plus 7 passthrough). Every command method carries the `@Generated` marker, so JaCoCo skips it.

```java
    /**
     * Show what ocx is and where it lives.
     *
     * <p>Runs <code>ocx about</code>.
     *
     * @throws OcxException when ocx fails or its output cannot be decoded
     */
    @Generated
    public sh.ocx.sdk.types.About about(AboutArgs arguments) {           // report mode
        Argv argv = argv("about");
        arguments.push(argv);
        return call("about", Roots.ABOUT, argv);
    }

    /** ... Runs <code>ocx about</code>. */
    @Generated
    public sh.ocx.sdk.types.About about() { return about(new AboutArgs()); }

    @Generated                                                            // outcome mode
    public Outcome<sh.ocx.sdk.types.ConfigUpdateData> configUpdate(ConfigUpdateArgs arguments) {
        Argv argv = argv("config", "update");
        arguments.push(argv);
        return callOutcome("config update", Roots.CONFIG_UPDATE_DATA, argv);
    }

    @Generated                                                            // empty mode
    public void init(InitArgs arguments) { ...; callEmpty("init", argv); }

    @Generated                                                            // raw, several roots
    public Raw update(UpdateArgs arguments) {
        ...; return callRaw("update", java.util.List.of(Roots.UPDATE_REPORT, Roots.VERBOSE_UPDATE_REPORT), argv);
    }

    @Generated                                                            // raw, passthrough
    public Raw exec(ExecArgs arguments) { ...; return callPassthrough("exec", argv); }

    /** ... Runs <code>ocx exec</code>, streaming the child's stdin, stdout and stderr through {@code stdio}. */
    @Generated                                                            // stream overload, passthrough only
    public Streamed exec(ExecArgs arguments, Stdio stdio) { ...; return callStream("exec", roots, argv, stdio); }
```

The stream overload is emitted for every command whose `policy::is_passthrough` holds, from the same `push` and the
same `verify` roots as its buffered method; only the call shape differs (section 7.10). It has no no-argument form,
because a `Stdio` is always required.

Callers:

```java
Streamed run = ocx.exec(new ExecArgs(java.util.List.of("jq", "-S", ".")).withPinned(true),
        new Stdio(taskStdout, taskStderr).withStdin(input));
if (!run.getExitCode().isSuccess()) { failTool(run.getExitCode().getValue()); }  // an ocx failure threw instead
LockReport lock = ocx.lock(new LockArgs().withPull(true)).decode(Roots.LOCK_REPORT);
Outcome<ConfigUpdateData> up = ocx.configUpdate(new ConfigUpdateArgs().withCheck(true));
if (!up.isSuccess()) { report(up.getReport().getDrift()); }
```
```kotlin
val lock = ocx.lock(LockArgs().withPull(true)).decode(Roots.LOCK_REPORT)
```
```groovy
def lock = ocx.lock(new LockArgs().withPull(true)).decode(Roots.LOCK_REPORT)
lock.items.each { println it.digest }
```

### 6.4 Result types

```java
public final class Outcome<T> {                 // both arms carry the report; only the exit differs
    public boolean isSuccess() { ... }
    public T getReport() { ... }
    public sh.ocx.sdk.types.ExitCode getExitCode() { ... }
}

public final class Raw {
    public sh.ocx.sdk.types.ExitCode getExitCode() { ... }
    public byte[] getStdout() { ... }           // a copy
    public String getStdoutText() { ... }       // strict UTF-8
    public byte[] getStderr() { ... }           // a copy
    public String getCommand() { ... }
    public <T extends sh.ocx.sdk.types.Model> T decode(Root<T> root) { ... }
    public <T extends sh.ocx.sdk.types.Model> Outcome<T> toOutcome(Root<T> root) { ... }
}

public final class Streamed {                   // package-private constructor; grows by getters only
    public sh.ocx.sdk.types.ExitCode getExitCode() { ... }   // the child's exit, never an ocx failure (C-129)
    public String getCommand() { ... }
}

public final class Root<T extends sh.ocx.sdk.types.Model> {   // package-private constructor
    public String getName() { ... }             // the root name as reports.json spells it
    public int getVersion() { ... }             // a method, never an inlined constant
}

@Generated
public final class Roots {                      // 63 handles, ErrorDocument included
    public static final Root<sh.ocx.sdk.types.LockReport> LOCK_REPORT = ...;
    static @Nullable Root<?> byName(String name) { ... }        // package-private, for the corpus runner
}
```

- `toOutcome` follows `Raw::into_outcome` (`TPL/runtime.rs:212-224`): exit 0 decodes the root as a success; a
  non-zero exit whose stdout carries `command`, `exit_code` and `error` throws `OcxFailedException` (or a contract
  mismatch when its version differs); a non-zero exit with other non-empty stdout decodes as a failed outcome;
  an empty stdout throws `OcxExitedException`.
- A typed key reads the same in all three languages, survives two roots sharing a payload type, and never changes a
  method signature when a command gains a root. Typed per-command result classes for `lock`, `pull`, `env` and
  `package env` are rejected: they would turn every output-mode change into a signature break.

### 6.5 Limits, cancel token, stderr handler, secret, handshake

```java
public final class Limits {
    public static Limits defaults() { ... }       // stdout 64 MiB, stderr 4 MiB, grace 5 s, no timeout
    public Limits withMaxStdout(long bytes) { ... }
    public Limits withMaxStderr(long bytes) { ... }
    public Limits withCancelGrace(java.time.Duration grace) { ... }
    public Limits withTimeout(java.time.@Nullable Duration timeout) { ... }   // per call, per attempt
    // getters
}
public final class CancelToken { public CancelToken() {} public void cancel() { ... } public boolean isCancelled() { ... } }
@FunctionalInterface
public interface StderrHandler { void accept(String command, byte[] stderr); }  // single method, never grows
public final class Secret {
    public static Secret of(String text) { ... }          // UTF-8
    public static Secret ofBytes(byte[] bytes) { ... }    // copied
    @Override public String toString() { return "<redacted>"; }
}
public final class Handshake {
    public String getVersion() { ... }
    public sh.ocx.sdk.types.ContractVersions getContract() { ... }
}
public final class Stdio {                       // immutable; grows by withX setters only
    public Stdio(java.io.OutputStream stdout, java.io.OutputStream stderr) { ... }
    public Stdio withStdin(java.io.InputStream stdin) { ... }   // a copy; unset: the child reads end of file at once
}
```

The `Stdio` Javadoc states three limits. First, a lone JSON object on stdout, finished or not, with only whitespace
after it, is held until exit, a further non-whitespace byte or 64 KiB (C-129), so a request-and-response tool whose
first reply is one such object stalls. Second, a background process the tool leaves on its inherited stdout or
stderr fails the call after the tool exits (C-130); redirect that process's output. The `withStdin` Javadoc states
the third: a `read` in progress when the call ends may finish later and its bytes are discarded, and its thread
lives until that `read` returns, so close or end a stdin that never reaches end of file.

`Stdio` follows SDK-API-01: the two sinks are required and so constructor parameters, the source is optional and a
setter. A caller that wants a stream discarded passes `java.io.OutputStream.nullOutputStream()`. It declares no
getter, because no caller reads it back; one can be added without a break. Rejected shapes: a `withStreams` setting
on `Ocx`, which would make one client's `Raw` results empty depending on configuration; one generic
`stream(command, ...)` method, which loses the typed `Args`; an `ErrorDocument` field on `Streamed`, which would give
the stream mode a second failure idiom beside C-121.

`StderrHandler` is the only type a caller implements, so it has one method forever; a Kotlin lambda and a Groovy
closure both convert to it, and no overload differs only in a functional type.

### 6.6 Redaction

`Ocx.toString()` shows the binary, the global options and the caller environment, with the values of
`withSecretEnv` pairs and of every name for which `PublicEnv.isSecret` holds replaced by `<redacted>`
(`TPL/runtime.rs:303-326`). A `withEnv` value shows verbatim, as in Rust's `Debug`, so `Ocx.toString()` is a
debugging form and never a log line: a caller's `withEnv` pair may hold a token the SDK cannot know is secret.

`<Words>Args.toString()` and `GlobalOptions.toString()` are the log rendering of C-132. The emitted `toString` pushes
into a fresh `Argv` and calls the package-private `Argv.tokens()`. `tokens()` and `finish` share one assembly
(arguments, then positionals, then `--` and the operands when an operand exists, `TPL/wire.rs:289-298`); only
`finish` checks the stored refusal, so `tokens()` never throws. `Argv` never stores a refused value
(`TPL/wire.rs:218-221`), so a refused value is absent from the rendering, as in Rust. A `Secret` reaches argv only
as its bare flag, so the rendering needs no redaction of its own. A token is written raw unless it is empty or holds
whitespace, `"` or `\`; then it is written as the JSON string `new JsonString(token).toString()`. Operands after
`--` are the child's arguments and appear verbatim; a caller that passes a secret there owns that choice. A log
line for a call is `globals.toString() + " " + args.toString()`, which holds argv only and no environment value.

### 6.7 JVM size limits

`Ocx` holds the template's members plus 116 command methods (78, plus 31 no-argument overloads: 29 `Args` types of
the Rust golden with no required argument, plus `about` and `patch freeze`, plus 7 stream overloads), all inside
the one splice, each a few
dozen bytes, and fewer than 2,000 constant-pool entries. `Contract` builds 78 plus 62 table rows in `<clinit>`,
a few KiB. `Roots` has 63 method-reference decoders. `ErrorDetail` is the largest class (section 3.4). Nothing
approaches 64 KiB per method or 65,535 pool entries; the `java.rs` budget test fails generation first.

## 7. Process layer

Serves C-116 to C-120, C-126, C-128 to C-130 and C-133. JDK 17 APIs only, no FFM, no JNI, no host tool. Sections
7.4 to 7.8 describe the buffered call; section 7.10 says what a stream call changes.

### 7.1 Seams

```java
interface Launcher {                                     // package-private (JAVA-CONC-09)
    Process start(java.util.List<String> argv,
            java.util.List<java.util.Map.Entry<String, String>> environment,
            boolean stdinPipe) throws java.io.IOException;
}
final class ProcessLauncher implements Launcher { ... }   // the only `new ProcessBuilder` in src/main
```

`Ocx.of` and `Ocx.discover` use `ProcessLauncher`. The package-private constructor `Ocx(Path, Launcher)` lets a
test in `sh.ocx.sdk` inject a launcher that replaces `argv[0]` with `java -cp <test classpath> sh.ocx.sdk.FakeOcx`
and then delegates to `ProcessLauncher`. The fake child is a real process, never a mock of `Process`.

### 7.2 Environment algorithm

`ChildEnvironment.build(parent, caller, binary, windowsNames)` is a pure function over ordered pair lists.

1. Start from the parent pairs, in order, unchanged. `OCX_*` and `__OCX_*` pass through.
2. For each caller pair in order: remove every entry whose name equals the caller's name (exactly, or with
   `String.equalsIgnoreCase` when `windowsNames`), then append the pair unless its value is `null`.
3. Remove every entry named `OCX_BINARY_PIN` in any letter case, on every OS.
4. Append `OCX_BINARY_PIN=<binary>`.

- `ChildEnvironment.parent()` is the one call of `System.getenv()` in the generated layer. `discover` reads
  `OCX_BINARY_PIN` and `PATH` from that snapshot too. The hand `sh.ocx.sdk.provision.ProvisionEnvironment` is the
  second reader in `src/main`; it answers only its knob allowlist, the pin, `PATH`, cache roots, proxies and
  `OCX_INSTALL_*` (ADR 0002, SDK-PROV-01, SDK-SURF-01). A public snapshot member on `Ocx` was rejected:
  it would freeze a caller-visible member for one hand caller. Recorded deviation from JAVA-CONC-12; its grep
  allowlists exactly these two classes.
- `ProcessLauncher` does not clear `pb.environment()`. On Unix the JDK keeps each inherited variable's original
  bytes (`ProcessEnvironment.Value.valueOf(byte[])`, shared by the clone `environment()` returns) and re-encodes a
  `put` value with the JDK's charset (`Value.valueOf(String)` calls `str.getBytes()`). Clearing and re-putting the
  `System.getenv()` strings would turn a non-ASCII value into `?` under a C locale and invalid bytes into EF BF BD
  under UTF-8, where Rust passes `OsString` unchanged (`TPL/spawn.rs:39-63`). The launcher therefore:
  1. removes every name of `pb.environment()` absent from the `build` result (exact name);
  2. puts each `build` pair whose value differs from the map's current value, which is every caller pair and the
     pin, and no untouched parent pair.
  `build` stays the pure function the 14 spawn cases test. The JDK's Windows map is a case-sensitive clone, so the
  case rule lives in step 2 of `build`, and step 1 here removes a differently cased parent duplicate. Recorded
  deviation from JAVA-CONC-12's `clear()` (ADR, Architectural deviations).
- `withoutEnv(name)` stores a `null` caller pair. Residual: on Windows the JDK re-inserts the parent's `SystemRoot`
  when the block lacks it, so `SystemRoot` cannot be removed; `withoutEnv`'s Javadoc says so.
- `withEnv`, `withSecretEnv` and `withoutEnv` refuse, when called, a name that is empty or holds `=` or NUL, and a
  value that holds NUL or cannot be encoded (section 7.3), with `OcxInvalidArgumentException`, never a JDK
  `IllegalArgumentException` at spawn. These checks apply to caller pairs only (C-117). Parent pairs are never
  checked and never re-put, so a Windows magic name such as `=C:`, which the JDK accepts on purpose, and a parent
  value that decoded to U+FFFD both reach the child unchanged.

### 7.3 Argv and the binary

- `ProcessBuilder(List<String>)` only; the binary is the absolute path `Ocx` holds (JAVA-SEC-06).
- Windows: `Ocx.of` accepts only a name ending in `.exe` in any case, because `CreateProcess` runs `.cmd` and
  `.bat` through `cmd.exe`. `Argv.finish` refuses any token holding `"`: under the default
  `jdk.lang.Process.allowAmbiguousCommands` the JDK takes its legacy path, quotes only on whitespace and copies
  inner quotes unescaped. A quote-free token round-trips exactly; the JDK doubles a trailing backslash inside quotes.
- Unix: the JDK encodes argv and `put` environment values with a charset that depends on its version. JDK 17
  uses the default charset (`file.encoding`): `ProcessImpl` calls `cmdarray[i].getBytes()` and `toCString` calls
  `s.getBytes()`. Later JDKs use `JNU_CHARSET` from `sun.jnu.encoding`, which follows the locale. `Argv.finish`
  and the caller-pair checks test encodability with the charset of the running JDK: `Charset.defaultCharset()`
  when `Runtime.version().feature() == 17`, else `sun.jnu.encoding` (falling back to `native.encoding`). A token
  that charset cannot encode is refused, naming the charset and the fix ("run the JVM under a UTF-8 locale"),
  instead of letting the JDK write `?`. `PlatformRefusalTest` runs a JDK 17 leg with `-Dfile.encoding=ISO-8859-1`
  under `LANG=C.UTF-8` and one with `-Dfile.encoding=UTF-8` under `LANG=C`.
- A NUL in any token is refused before the JDK would throw `IOException`.
- Every other `Argv` refusal keeps the Rust reasons (`TPL/wire.rs:177-316`): required missing, a flag value not an
  accepted choice, more than one stdin secret, and for a positional whose IR refuses a hyphen, empty or starting
  with `-`. The first refusal wins (C-126).

### 7.4 Stdin and capture

- No secret: stdin is `Redirect.from(new File(windows ? "NUL" : "/dev/null"))`, so the child reads end of file at once.
- A secret: a pipe; a daemon writer thread `ocx-sdk-stdin-<pid>` writes the bytes and closes it; a broken pipe is
  ignored, because the exit status reports it (`TPL/spawn.rs:133`). Only one secret per call.
- stdout and stderr: two daemon platform threads `ocx-sdk-stdout-<pid>` and `ocx-sdk-stderr-<pid>` (`Capture`) read
  8 KiB chunks into a buffer up to the limit. One byte more sets an overflow flag and stops reading (JAVA-CONC-10,
  JAVA-SEC-11). Never `readAllBytes()`.
- stderr becomes `String` only for exception text, through `StandardCharsets.UTF_8` with replacement (JAVA-PLAT-10).
- No template touches `System.in`, `System.out` or `System.err` (C-133); every byte goes to a pipe, a buffer, a
  caller stream or an exception.

### 7.5 Wait loop, timeout, cancellation

The calling thread loops on `process.waitFor(5, TimeUnit.MILLISECONDS)` (the Rust `POLL`, `TPL/spawn.rs:20`;
`waitFor(Duration)` is not on the 17 floor). Each turn checks, in order:

0. stream calls only: a stored caller-stream exception runs the ladder, then throws `OcxSpawnException` with it as
   the cause, or rethrows a stored `Error` unchanged (C-130);
1. overflow, buffered calls only: tree kill, then `OcxOutputTooLargeException(stream, limit)`;
2. the `CancelToken`: the ladder, then `OcxCancelledException`;
3. `Thread.interrupted()`, or `InterruptedException` from `waitFor`: the ladder, re-set the interrupt flag, then
   `OcxCancelledException` with the `InterruptedException` as cause (JAVA-ERR-01);
4. the deadline (`Limits.timeout`, counted from process start): the ladder, then `OcxTimedOutException(timeout,
   command)`.

An interrupt counts as a cancel so that Gradle build cancellation and `Future.cancel(true)` work with no token.
No method declares `InterruptedException`.

### 7.6 The kill ladder and the tree kill

0. While the child lives, the wait loop refreshes a `process.descendants()` snapshot every 100 ms (every 20th
   turn of the 5 ms loop), so the latest snapshot survives the child's exit for section 7.7.
1. Snapshot `process.descendants()` while the child is alive; a dead child's orphans fall out of the list.
2. When `process.supportsNormalTermination()` (Unix): `process.toHandle().destroy()` (SIGTERM, start-time checked)
   on the child and `destroy()` on every snapshot handle, mirroring Rust's group SIGINT. Never `Process.destroy()`
   here: on Unix `ProcessImpl.destroy(boolean)` closes the parent's stdin, stdout and stderr right after the
   signal, so a child flushing output while it shuts down would hit EPIPE and the readers would see "Stream
   closed". The readers keep draining through the grace period. Wait up to `cancelGrace` for the child. A second
   interrupt skips the wait.
3. Up to three rounds: take a fresh snapshot while the child lives, `destroyForcibly()` every live handle of both
   snapshots, deepest first, then `Process.destroyForcibly()` on the child; `waitFor()` the child. `ProcessHandle`
   checks the start time, so a reused pid is never signalled. `Capture` treats an `IOException` after a kill as
   end of stream.
4. Windows (`supportsNormalTermination()` false): steps 1 and 3 at once, as Rust kills at once there.

### 7.7 After exit

The readers get `max(cancelGrace, 1 s)` (`DRAIN_FLOOR`, `TPL/spawn.rs:22`). A reader still blocked means a
grandchild holds the pipe. Rust then kills the tree (`tree.kill(&mut child)`, `TPL/spawn.rs:162-171`), which
closes the pipes. Java cannot reach the orphans of a dead child through `ProcessHandle`, so it calls
`destroyForcibly()` on every live member of the last snapshot taken while the child lived (section 7.6, step 0),
then throws `OcxSpawnException("the output stayed open after ocx exited")`. A reader still blocked after that is
abandoned as a daemon thread. A descendant forked after the last snapshot survives (section 7.9).

### 7.8 stderr handler, passthrough

- The handler runs on the calling thread, once per process that wrote stderr, the handshake included as
  `"version"`, and never after a cancel, timeout or overflow (`TPL/runtime.rs:425-436`). An exception it throws
  propagates unchanged.
- The handler never runs for the child of a stream call, whose stderr goes to the caller's stream (C-128); the
  handshake of that call still reports to it as `"version"`.
- The handshake runs under the limits, the cancel token and the stderr handler of the client that first needs it.
  A stdout cap under the 4 KiB version document therefore fails the first command of a client that has not run its
  handshake, with `OcxOutputTooLargeException` for command `version`; `withLimits` keeps a cached handshake, so a
  client warmed first caps its commands only. The Rust SDK does the same (its `fetch_handshake` calls `execute` with
  `self.limits`). A change belongs to the generator for the whole family, not to this repository
  (`FakeChildTest.theLimitsBindTheHandshakeOfAClientThatHasNotRunIt`).
- The buffered method of a passthrough command spawns the same way as any call: output captured and bounded, and a
  non-zero exit whose stdout strictly decodes as this command's error document throws `OcxFailedException`
  (`own_error_document`, `TPL/runtime.rs:632-637`, `command` only). Rust's rule that a passthrough call without a
  deadline stays in the caller's process group (`TPL/spawn.rs:110`) has no Java counterpart, because the JDK starts
  no group; a terminal Ctrl-C reaches the JVM and the child alike.

### 7.9 Named divergences from the Rust template

| Rust | Java | Effect |
|---|---|---|
| SIGINT to the process group | SIGTERM to the child and the snapshot | `ocx` treats both alike on the exec path (`../ocx/crates/ocx_package_manager/src/launch/child_process.rs:168-174`); other paths unverified |
| process group, Job Object | descendants snapshot | a double-forked daemon, or a process forked between snapshot and kill, can survive; the bounded drain turns a held pipe into an error |
| drain timeout kills the group or Job Object | drain timeout kills the last 100 ms snapshot | a grandchild forked less than 100 ms before the child exited, or double-forked, survives and keeps its pipe; the call still fails, never hangs |
| SIGINT leaves the pipes open | `toHandle().destroy()` leaves them open | same; `Process.destroy()` would close them |
| `OsString` argv | `String` argv with refusals | no `"` on Windows, nothing outside the JDK's encoding charset on Unix |
| `OsString` environment | inherited entries untouched; caller pairs as `String` | parent bytes reach the child unchanged; caller pairs follow the argv refusals |
| passthrough in the caller's group | always captured | Ctrl-C reaches both anyway |
| no stream mode | a stream overload per passthrough command (section 7.10) | Java only; proposed upstream for the Rust template |
| `own_error_document` compares `command` | a stream call also compares `exit_code` (C-129) | ADR 0003 C-312; the buffered rule stays Rust's |

### 7.10 Stream mode

Serves C-128 to C-130. A stream overload calls `callStream(command, roots, argv, stdio)`, the sixth call shape
beside `call`, `callOutcome`, `callEmpty`, `callRaw` and `callPassthrough`. It runs `verify`, then `Argv.finish`
(the refusals of C-117 and C-126), then refuses a stdin secret together with a caller stdin, then starts the
child through the same `Launcher` with `stdinPipe` true when either is present. No `Limits.maxStdout` or
`maxStderr` applies; `timeout` and `cancelGrace` do.

Threads, all daemon platform threads (JDK 17 has no virtual threads in the floor's API):

| Thread | Reads | Writes | Ends |
|---|---|---|---|
| calling thread | the process status, in the wait loop of section 7.5 | no caller stream, ever (C-130) | returns or throws |
| `ocx-sdk-stdout-<pid>` (`Pump`) | child stdout, 8 KiB chunks | caller stdout, `flush()` after each chunk, once the head is released | end of stream, then the head verdict |
| `ocx-sdk-stderr-<pid>` (`Pump`) | child stderr, 8 KiB chunks | caller stderr, `flush()` after each chunk | end of stream |
| `ocx-sdk-stdin-<pid>` | the caller's stdin, or the secret bytes | child stdin, which this thread alone closes | end of file, a failed write, or abandoned |

Rules:

- **Held head.** The stdout `Pump` keeps a 65,536-byte buffer and feeds each byte to its package-private
  nested `Pump.HeadScanner`, with the states `LEAD`, `OBJECT`, `TRAIL` and `RELEASED`, needing no JSON parser. `LEAD` holds JSON
  whitespace; a `{` moves to `OBJECT` at depth one, any other byte releases. `OBJECT` holds and tracks `inString`,
  `escaped` and the depth: outside a string, `"` starts one, `{` and `[` add one, `}` and `]` subtract one, and
  depth zero moves to `TRAIL`; inside a string, `\` sets `escaped` and an unescaped `"` ends it. `TRAIL` holds JSON whitespace; any other byte releases. Byte 65,537 releases in
  every state. UTF-8 continuation bytes are 0x80 or above, so they never match a structural byte. Releasing writes
  the buffer, then every later chunk. Malformed JSON at worst releases early or holds to the bound; the strict decode
  below decides. At end of stream with bytes still held, the pump calls `process.waitFor()`, which waits on the
  child, never on an SDK thread, and the kill ladder ends it on a cancel. The pump then classifies. On a zero exit
  it releases. On a non-zero exit it runs `Json.parseUtf8`, `Roots.ERROR_DOCUMENT.decode`, then compares `command`
  and `exit_code` with the call. A match stores the document in a cell and writes nothing. A `JsonException` or
  `OcxContractMismatchException` means tool output, because the handshake already pinned the error-document
  version, and the pump releases. After both output pumps end, the calling thread throws
  `OcxFailedException.of(document)` when the cell holds one. A tool that prints one JSON object and exits non-zero is
  thus delayed until exit, and its stdout reaches the caller later than its stderr; the bound is the 64 KiB head.
  NDJSON is released at the second line.
- **Write gate.** Each pump has one `AtomicInteger` gate: `IDLE`, `BUSY` or `DONE`. Before each caller `write`,
  `flush` or `read`, the pump moves the gate from `IDLE` to `BUSY` by compare-and-set, and stops touching the
  caller stream when that fails. After the call it moves `BUSY` back to `IDLE`, and stops when that fails. Before
  it returns or throws, the calling thread sets each gate to `DONE` with `getAndSet`. A previous value `BUSY` marks
  the one call that may still finish later, which is the residue of C-130. A stdin pump discards what that `read`
  returns. An output pump past `DONE` keeps reading its pipe to end of stream and discards the bytes, so a surviving
  process never blocks on a full pipe. The held head is never written once its gate is `DONE`.
- **Caller failures.** The first exception a pump meets in the caller's `write`, `flush` or `read` is stored in one
  shared cell; an `Error` is stored too. An output pump then keeps reading its pipe and discards the bytes, so the
  child never blocks on a full pipe while the ladder runs. Step 0 of section 7.5 turns the stored exception into
  the kill ladder and `OcxSpawnException("a caller stream failed", cause)`, or rethrows the `Error`.
- **Blocking.** A pump blocked in the caller's `write` stops reading its pipe. Before exit, the child then blocks
  on a full pipe and does not exit; after exit, the pump holds the call open. In both cases the calling thread
  still runs its 5 ms turns, so the token, an interrupt and the deadline run the ladder and throw as C-120 says,
  without waiting for the blocked pump, which is abandoned. Without a token, a deadline or an interrupt, the call
  waits as long as the caller's stream blocks. That is the caller's back-pressure, not a deadlock: no SDK lock is
  held, and no SDK thread waits for another SDK thread without a bound.
- **After exit.** The calling thread keeps its 5 ms turns. Each turn runs steps 0, 2, 3 and 4 of section 7.5, then
  checks whether both output pumps have ended. Each output pump sums the time it waits inside pipe reads after the
  exit; time inside a caller `write` or `flush` is not counted. When either sum passes `max(cancelGrace, 1 s)`,
  the `DRAIN_FLOOR` of section 7.7, the call takes the held-pipe path of section 7.7, also after a zero exit. A
  slow caller stream therefore never fails a run, and a background process that keeps writing cannot hold the call
  open past the bound.
  Detaching instead, returning `Streamed` and leaving a process that holds the pipe, was rejected: it diverges from
  the Rust drain bound (`TPL/spawn.rs:162-171`), leaves an untracked process outside the caller's cancellation and
  a discarding pump thread per call, and a well-behaved server closes the streams it inherits. The `Stdio` Javadoc
  tells the tool author to redirect such a process's output.
- **Child stdin.** Only the stdin pump closes the child's stdin pipe: at the caller's end of file, or after a write
  fails. The calling thread never closes it and never joins the stdin pump. The JDK 17 pipe stream is a
  `BufferedOutputStream` whose `write` and `flush` are `synchronized`, and `close` calls `flush`
  ([BufferedOutputStream](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.base/share/classes/java/io/BufferedOutputStream.java)).
  A close from another thread would wait for a write blocked on a pipe that a tool's leftover process holds and
  never reads. For the same reason the kill ladder of a stream call signals the child through
  `process.toHandle().destroyForcibly()` in step 3, never `Process.destroyForcibly()`, whose Unix form closes the
  parent's stdin after the signal (`ProcessImpl.destroy(boolean)`,
  [ProcessImpl](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.base/unix/classes/java/lang/ProcessImpl.java)).
  A stdin pump still blocked when the call ends, in the caller's `read` or in that write, is abandoned. The SDK
  never closes a caller stream.
- **Retry.** `callStream` never loops; a caller stream cannot be replayed. `Contract.isPassthrough` holds for every
  command with a stream overload, so the hand retry layer excludes it (SDK-RETRY-01).
- **Memory.** At most 64 KiB of head plus one 8 KiB buffer for each of the three pumps, whatever the child writes.

## 8. Error hierarchy

Serves C-121, C-122, C-130, C-131, C-134. Unchecked, because Kotlin and Groovy ignore checked exceptions and neither a Gradle `Action`
nor a `java.util.function` lambda can throw one.

```java
public abstract class OcxException extends RuntimeException {
    OcxException(String message, @Nullable Throwable cause) { ... }   // package-private: no outside subclass
    /** The command words as ErrorDocument.command spells them; null when no command ran. */
    public @Nullable String getCommand() { ... }
    /** What the wire says; false unless a subclass overrides. */
    public boolean isRetryable() { return false; }
}
```

| Class (Rust variant, `TPL/runtime.rs:28-72`) | Carries | `isRetryable()` |
|---|---|---|
| `OcxBinaryNotFoundException` (`BinaryNotFound`) | the path or `PATH` searched | false |
| `OcxSpawnException` (`Spawn`) | an `IOException` cause, the output-stayed-open reason, or in a stream call the caller stream's exception or the no-progress reason (C-130) | false |
| `OcxFailedException` (`Ocx`) | `getDocument()`, `getExitCode()`, `getCategory()`, `@Nullable getDetail()`, `getCommand()`; `public static OcxFailedException of(ErrorDocument)` for callers' fakes | the document's `error.retryable` |
| `OcxExitedException` (`Exited`) | `@Nullable Integer getStatus()` (the JVM reports a signal as 128 plus its number; null only when the code does not fit an `int`), `getStderr()` (a copy, at most 2,000 bytes cut on a character boundary), `getCommand()` | true when the status's `ExitCode.getCategory()` is `TEMP_FAIL`, from the generated table; Rust's retry rule `Exited { status: Some(75) }` |
| `OcxContractMismatchException` (`ContractMismatch`) | `getSubject()`, display text in the Rust spelling, such as ``command `exec` `` or ``report `VersionData` of command `version` `` (`TPL/runtime.rs:477,505-518`), never a branch key; `int getExpected()`; `int getFound()`, 0 when the binary reports none (C-131) | false |
| `OcxUnsupportedException` (`Unsupported`) | `getFound()`, the `version` the binary printed or `unknown`; `getMinimum()`, which returns `Contract.MINIMUM_OCX` through a method, so nothing is inlined (C-109, C-131) | false |
| `OcxInvalidArgumentException` (`InvalidArgument`) | arg, reason | false |
| `OcxDecodeException` (`Decode`) | a `JsonException` cause | false |
| `OcxOutputTooLargeException` (`OutputTooLarge`) | stream, limit; buffered calls only | false |
| `OcxCancelledException` (`Cancelled`) | an `InterruptedException` cause when interrupted; `public static OcxCancelledException of(@Nullable InterruptedException cause)` for the hand retry wait (C-134) | false |
| `OcxTimedOutException` (`TimedOut`) | timeout, command | false |

- `OcxCancelledException.of` is the one public way to build a cancel outside the spawn. It builds the same instance an
  interrupted wait builds, with the given cause or none, and leaves the interrupt flag alone: the caller restores it
  (JAVA-ERR-01). A public constructor was rejected; it would open the family (C-121).
- Not sealed: the package-private constructor closes the family, and a new kind breaks no Java 21 switch.
- No per-exit-code subclasses: the contract has 14 codes and grows. An unknown code or slug arrives in
  `OcxFailedException` with `isKnown() == false`. Callers branch with
  `ExitCode.NOT_FOUND.equals(e.getExitCode())` and `ErrorDetail.LOCK_STALE.equals(e.getDetail())`.
- `getMessage()` is built from typed fields and names the fix, as Rust's messages do; nothing parses it. The
  SDK-ERR-01 grep bans `getMessage()` outside `OUT` and tests.
- Serialization (Gradle process-isolated workers): every class declares `serialVersionUID` (JAVA-ERR-08).
  `OcxFailedException` stores the document as JSON text and decodes it again lazily into a `transient` field.
- An intermediate parent (for example "nothing was spawned") can be inserted later without breaking a catch block.

## 9. Contract tables

Serves C-109, C-115, C-123, C-127, C-135.

```java
@Generated
public final class Contract {
    static final String MINIMUM_OCX = "0.7.0";     // package-private; feeds OcxUnsupportedException only
    public static int errorsVersion() { ... }
    public static int commandVersion(String command) { ... }   // 0 when unknown; no binary reports 0
    public static int reportVersion(String root) { ... }
    public static java.util.SortedSet<String> commands() { ... }
    public static java.util.SortedSet<String> reports() { ... }   // report roots without ErrorDocument, unmodifiable, 62 today (C-135)
    public static boolean isKnownCommand(String command) { ... }
    public static boolean isMutating(String command) { ... }   // command_traits::is_mutating
    public static boolean isPassthrough(String command) { ... } // policy::is_passthrough
    static sh.ocx.sdk.types.Model decodeRoot(String root, sh.ocx.sdk.json.JsonValue document) { ... }
}

@Generated
public final class PublicEnv {
    /** Run without network access. */
    public static final EnvName OCX_OFFLINE = ...;
    /** The registry token; secret. */
    public static final EnvPattern OCX_AUTH_REGISTRY_TOKEN = ...;
    public static java.util.List<EnvVar> all() { ... }           // 57, sorted by name
    public static boolean isSecret(String name) { ... }          // {..} matches one or more characters, ASCII case-insensitive
}

public final class EnvName { public String getName(); public boolean isSecret(); }              // no public constructor
public final class EnvPattern { public String getPattern(); public EnvName fill(String segment); public boolean isSecret(); }
public final class EnvVar { public String getName(); public String getValue(); public String getSummary(); public boolean isSecret(); }
```

- No public static final primitive or `String` holds a contract value: javac inlines compile-time constants into
  the caller's class file, so an upgraded SDK would be read stale. Object-typed constants are never inlined.
- `reports()` returns the root names of Rust's `contract::REPORTS`: the IR roots whose name is not `ERROR_ROOT`
  (`SG/src/rust.rs:1141-1143`). The Contract emitter filters the same IR list with `policy::ERROR_ROOT`, so the two
  backends agree by construction. `ErrorDocument` is out because its version is the errors version and a binary's
  `reports` map holds none. The set is built once in a static initialiser and wrapped unmodifiable; sorted, like
  `commands()`. The hand discovery layer compares every name's version against the handshake (ADR 0002).
- `fill` inserts the segment verbatim; the SDK never computes a registry slug (SDK-WRAP-01).
- `RETRYABLE` is not emitted: the hand retry layer derives "known, not mutating, not passthrough", as Rust does
  (`../ocx-sdk-rust/src/retry.rs:127-128`).
- Handshake and refusal, ported from `TPL/runtime.rs:456-524`: run `ocx --format=json version` with no globals;
  require exit 0; read `version` (default `"unknown"`); no `contract` key throws
  `OcxUnsupportedException(found, MINIMUM_OCX)`; `VersionData`'s `schema_version` must equal the generated one;
  decode `VersionData`. Before every command, `verify(command, roots)` compares the errors version, the command
  version and each output root version by equality, a missing key counting as 0. A 0.6.8 binary is refused in the
  handshake (`VersionData` v1 against v2), before any command process.
- `MINIMUM_OCX` is `"0.7.0"`: the mandate supports no `ocx` older than 0.7.0, so the `OcxUnsupportedException`
  message must not name 0.6.4. Commit 1 of section 12 moves `"0.6.4"` into `policy.rs` unchanged, and commit 4
  raises it for both backends before the first canary. Refusal itself still comes from version equality; no code
  compares a version string with the minimum, as in Rust.

## 10. Evolution

Serves C-124. Each additive change of the ledger (`../ocx/.claude/artifacts/adr_ocx_interface_contract.md:283`).

| Additive change | What is emitted | Why callers survive |
|---|---|---|
| New optional report field | private field, new `@Nullable` getter, private constructor parameter, decode, encode and walk lines | no public constructor exists to change; a new method is binary-compatible; `equals` now includes it |
| Optional field made required (unledgered, `SG/src/compat.rs:32` flags only the reverse) | `@Nullable` removed | boxed scalars keep the descriptor; Kotlin `?.` turns into a warning |
| New enum value, exit code, error slug, category | new `public static final` constant | no Java `enum`, so no exhaustive switch exists; a value that was unknown becomes known (behaviour) |
| New union variant | new nested `public static final class` | the base is not sealed, so Java and Kotlin already need `default` or `else`; the tag stops landing in `Unknown` (behaviour) |
| New command | new `Ocx` method or two, new `<Words>Args`, new `Contract` rows, maybe new `Roots` and types | `Ocx` is final; method names avoid the frozen template set |
| New optional argument | new `withX` on its `Args` or on `GlobalOptions` | every command already has an `Args` class (Rust breaks here for `about` and `patch freeze`) |
| New choice value | new constant on `<Flag>Choice` | the enum is input only (C-136), so no caller has to switch over it |
| New public env name | new `PublicEnv` constant and `all()` row | |
| New report root | new `Roots` constant and type | |
| Version numbers move (ledgered) | methods return new values | nothing inlined |
| A command gains the passthrough mode | a new stream overload beside its method | a new method is binary-compatible; the buffered method's return type is H1's case |
| SDK-side stream options or result data (not a contract change) | a new `Stdio.withX` or `Streamed.getX` | both final, `Streamed` has no public constructor, `Stdio` grows by setters only (C-128) |

Residual hazards, named:

| Hazard | Status |
|---|---|
| H1 A command gains an output mode; `classify` moves it, say from report to raw; the return type changes | open in both SDKs: G12 flags only removed modes (`SG/src/compat.rs:54,804-811`); the additive proof keeps it as a negative control; ADR open question 1 |
| H2 A required argument widened to optional (ledger additive, G04 flags only the reverse) drops a constructor parameter | the shared `ic-sdkgen-kept-required` follow-up (Rust D2); Java can then emit the old constructor as a `@Deprecated` delegate; until then a negative control of the additive proof and an ADR Risk |
| H3 An argument becomes repeatable (`String` to `List<String>`) | a G06 value-type change, ledgered as a break |
| H4 Record constructors and deconstruction | avoided: no contract type is a record |
| H5 Exhaustive switch over sealed types or enums | avoided for every value read from the wire: no such type is sealed or an enum; a `<Flag>Choice` enum is input only (C-136) |
| H6 Constant inlining | avoided (section 9) |
| H7 A new type colliding with an emitted name | generation fails (section 4); a human picks the name |
| H8 Kotlin reading nullness on the classpath | package-scoped `@NullMarked` (section 1) and the classpath compile-fail fixture (section 13); JSpecify scope is ADR open question 2 |
| H9 A star import of two wildcard static imports becoming ambiguous | the same for any library; accepted |
| H10 A command loses the passthrough mode, so its stream overload disappears | a removed output mode, which G12 flags as a ledgered break (`SG/src/compat.rs:54`) |

## 11. Generated-code hygiene

Serves C-102, C-105, C-125.

- **Header.** Templates in `SG/templates/java/` start with the two `ocx` licence lines. The emitter writes every
  file, template or emitted, with exactly these first three lines (the census pattern matches line 3 within the
  first 7 lines, `.claude/skills/code-docs-reference/checks/comment_census.py:193-195`):

  ```java
  // SPDX-License-Identifier: Apache-2.0
  // Copyright 2026 The OCX Authors
  // Code generated by ocx-sdkgen. DO NOT EDIT.
  ```

  No generator version and no date, so the bytes do not churn per release. A unit test asserts every template
  starts with the two licence lines.
- **`@Generated`.** A package-private annotation `@Retention(CLASS) @Target({TYPE, METHOD}) @interface Generated`
  exists once in `sh.ocx.sdk` and once in `sh.ocx.sdk.types` (template text). The emitter puts it on every emitted
  class (types, `Args`, `GlobalOptions`, `Contract`, `Roots`, `PublicEnv`), on every nested union arm and
  `Unknown` (each nested class is its own class file and JaCoCo reads only that file's annotations; about 80 arms
  in 14 unions), and on every spliced command method, never on templates. JaCoCo 0.8.3 and later skips classes
  and methods carrying it, so the 90 percent floor (JAVA-TEST-10) measures the templates and the hand code.
  CLASS retention hides it from reflection, so `every_emitted_class_carries_generated` (section 12.3) checks the
  emitted text, not a test here. Not `javax.annotation.processing.Generated`: it is
  SOURCE-retained, JaCoCo cannot see it, and it needs `requires static java.compiler`.
- **Imports.** A file imports `org.jspecify.annotations.Nullable` when it uses it, and nothing else. A type-use
  annotation on a qualified name sits before the simple name: `java.util.@Nullable List<String>`, never
  `@Nullable java.util.List<String>` (a compile error). `java.rs` has one function that renders a nullable type
  and a unit test for both forms.
- **Javadoc** from contract descriptions: the first paragraph, whitespace collapsed, wrapped at 100 columns minus
  the indent, no line cap. Escaping, in this order: `\` to `&#92;` (javac reads `\u` escapes inside comments, so a
  description holding `\u000a` would end the comment and inject code); `&` to `&amp;`; `<` to `&lt;`; `>` to
  `&gt;`; `*/` to `*&#47;`; `@` to `&#64;` (no forged block or inline tag); a backtick span to `<code>...</code>`
  with the same escapes inside; a non-ASCII character to `&#x<hex>;`. `{@link}` is never emitted. Command methods
  add `Runs <code>ocx <words></code>.` and one `@throws OcxException` line. Every public type and member gets a
  summary sentence (Error Prone `MissingSummary` is on by default); a field without a description gets
  "The <code>name</code> property." No ISO dates, file names or process IDs (SRF-01).
- **String literals** (wire names, words, choices, slugs): `\` to `\\`, `"` to `\"`, `\b \t \n \f \r` as escapes,
  other code points below U+0020 and U+007F as three-digit octal escapes, code points above U+007F as `\uXXXX`
  (surrogate pairs as two escapes). A `\u` escape is never written for a code point below U+0080, because javac
  processes it before lexing and `\u0022` or `\u000a` would break the literal.
- **Determinism.** Files sorted by path; members in IR order (types and roots by name, commands by path, fields in
  document order, constants in entry order); no `HashMap` or `HashSet` iteration in the emitter (JAVA-PLAT-11).
  ASCII only, LF only, one trailing newline, no tabs, no trailing whitespace, four-space indent. No line-width rule:
  the emitter does not imitate google-java-format.
- **Error Prone and javac rules the emitter must honour**, because `-Werror` makes every warning fatal: `@Override`
  on every override; `instanceof` in `equals`; `equals` and `hashCode` side by side; an explicit constructor on
  every class (`missing-explicit-ctor`); nested arms `static`; no public array field (`MutablePublicArray`); public
  signatures name `java.util.List` and `java.util.Map`, never an implementation type (`NonApiType`); no unused
  private member; no `this` escape from a constructor; `Javadoc` directly above its declaration
  (`dangling-doc-comments`).
- **Lint position.** In this repository `OUT` is a second `srcDir` of the `main` source set.
  - Exempt, with one reason each in `agentic/rules/java-library.md` and beside the exclusion in `build-logic`:
    Spotless and Checkstyle exclude `ocx-sdk/src/generated/**` ("bytes owned by `ocx-sdkgen`; SDK-GEN-01's
    regenerate-and-diff is the format gate, and a reformat would turn it red"); JaCoCo skips `@Generated` code.
  - Not exempt: javac `--release 17` with the enumerated `-Xlint` keys under `-Werror`, Error Prone, NullAway
    (`OnlyNullMarked`, which sees the package-level and module-level `@NullMarked`), and Javadoc doclint. No
    `-XepDisableWarningsInGeneratedCode`, no `@SuppressWarnings` in generated code. A finding there is fixed in
    `java.rs` or a template.
  - Doclint runs the groups `syntax`, `html`, `reference` and `accessibility` on the whole module; `missing` is off
    for the module with its reason recorded, because generated getters carry a summary but no `@return`.
- **Line endings in this repository.** `.gitattributes` gains `ocx-sdk/src/generated/** text eol=lf` (the file is
  repository-owned, plan C-006), so a Windows checkout with `autocrlf` keeps the diff gate green.

## 12. Changes inside `ocx`

Serves C-101 to C-105. The smallest change set that keeps every Rust output byte identical through commit 3. Four
commits in one pull request; commit 4 moves one Rust golden line on purpose (section 12.4).

### 12.1 Commit 1: `refactor(sdkgen): move contract policy into a neutral module`

| File | Change | Rust bytes |
|---|---|---|
| `SG/src/policy.rs` (new) | moved verbatim, `pub(crate)`: `MINIMUM_OCX`, `OWNED_GLOBALS`, `SUCCESS_STATUSES` (`rust.rs:28,31,34-41`), `ERROR_ROOT` (`:1192`), `Mode`, `is_passthrough`, `classify` (`:1220-1258`); the closure `is_required` (`:1485`) becomes `pub(crate) fn is_required(arg: &Arg) -> bool` with the same body | unchanged |
| `SG/src/rust.rs` | the moved items deleted; `use crate::policy::{...}`; the closure call sites call `policy::is_required`; `GeneratedFile` moves to `lib.rs` and `rust.rs` keeps `pub use crate::GeneratedFile;` so the public path stays | unchanged |
| `SG/src/lib.rs` | `mod policy;` and `pub struct GeneratedFile` | unchanged |

Proof: the existing tests `the_sdk_written_to_disk_is_the_committed_golden` (`lib.rs:214`) and the in-memory golden
test (`rust.rs:1781`) compare every byte of all nine Rust files. `git diff --color-moved` shows a pure move.

### 12.2 Commit 2: `feat(sdkgen): write nested output paths and compare goldens recursively`

| File | Change | Rust bytes |
|---|---|---|
| `SG/src/lib.rs` | `generate_sdk` calls `create_dir_all(path.parent())` per file (fixes leak L1); `names()` becomes a recursive walk returning relative paths (fixes L2); the golden test is parameterised over `Lang` | unchanged: a flat file's parent is `out`, and the recursive walk of a flat tree equals today's set |

### 12.3 Commit 3: `feat(sdkgen): generate the Java SDK from the contract`

| File | Change |
|---|---|
| `SG/src/lib.rs` | `Lang::Java` (clap spells it `java`); `pub mod java;`; the match arm becomes `Lang::Rust => Ok(rust::generate(&ir))`, `Lang::Java => java::generate(&ir)`; new `GenerateError::Backend { reason: String }` with message `cannot generate the SDK: {reason}`, for name collisions, budgets and missing template types |
| `SG/src/java.rs` (new) | `pub fn generate(ir: &Ir) -> Result<Vec<GeneratedFile>, String>`; constants `PACKAGE_ROOT = "sh/ocx/sdk"`, `HEADER`, `RESERVED_TYPES`, `OCX_MEMBERS`, `KEYWORDS`, `COMMANDS_MARKER`; emitters `struct_type`, `open_enum`, `union_type`, `args_class` (its `toString` is the C-132 rendering), `global_options`, `command_method` (plus the stream overload when `policy::is_passthrough` holds, C-128), `contract` (its `reports()` filters `ir.roots` with `policy::ERROR_ROOT`, as `rust.rs:1143` does for `REPORTS`, C-135), `roots`, `public_env`; naming `type_name`, `getter`, `constant`, `method`, `setter`, `field`; text `javadoc`, `string_literal`, `nullable_type`; checks: collisions, case-folded paths, enum budget (2,000 entries), enum reference acyclicity, template types (`VersionData`, `ContractVersions`, `ErrorDocument`, `ErrorBody`, `ExitCode`, `ErrorCategory`, `ErrorDetail` must exist, because `ocx` CI cannot compile Java) |
| `SG/templates/java/sh/ocx/sdk/**` (new) | 53 template files (section 1), three `package-info.java` included, `Stdio`, `Streamed` and `Pump` among them, each starting with the two licence lines; covered by `compile_data = glob(["templates/**"])` (`SG/BUILD.bazel:19`) |
| `SG/tests/golden/java/sh/ocx/sdk/**` (new) | 415 files, compare-only; covered by `data = glob(["tests/golden/**"])` (`SG/BUILD.bazel:50`) |
| `crates/TEST_TARGET_MAP.toml` | raise `cases` of `//crates/ocx_sdkgen:ocx_sdkgen_test` (75 today, line 295) by the number of new tests, from a run's `test.log`; no new target |
| `SG/README.md` | the generator half, both backends, the Java layout as an interface |
| `.claude/artifacts/adr_ocx_interface_contract.md:439` | the Java row becomes "zero-dependency reader and writer emitted as templates", moved in the same commit as the interface rule asks |

The second amendment (C-134, C-135) adds no template file and no emitted file, and splices no method: the 53, 415 and 116
counts stand. `OcxCancelledException.java` gains one static method in its template, and `Contract.java` gains one in the emitter.

Not changed: `main.rs` (clap derives `java`), `Cargo.toml` (no dependency), `BUILD.bazel`, `ir.rs`, `subset.rs`,
`versions.rs`, `command_traits.rs`, `lint.rs`, `compat.rs`, `packaging/sdkgen/*`, workflows, the `launch.rs`
firewall (it scans `.rs` only) and `workspace_structure.rs`. No `--package` or other new option. No JDK in `ocx` CI.

Tests added in `java.rs` and `lib.rs`, all inside `ocx_sdkgen_test`, none needing a JDK:

| Test | Asserts | Contract |
|---|---|---|
| `java_output_has_three_packages_and_one_type_per_file` | every path under `sh/ocx/sdk/{,types/,json/}`; class name equals file name; `package` line equals directory | C-101 |
| `java_two_runs_are_byte_identical` | determinism | C-102 |
| `the_sdk_written_to_disk_is_the_committed_golden` (now per language) | output equals the golden, no missing or extra file | C-102, C-103 |
| `every_java_file_carries_the_generated_header` | lines 1 to 3; ASCII; LF; no tab; no trailing whitespace; one final newline | C-102 |
| `every_java_template_starts_with_the_licence_lines` | template hygiene | C-102 |
| `java_and_rust_classify_every_command_alike` | per command, the Java return shape equals the Rust one; counts 37, 10, 7, 24 | C-104 |
| `java_names_avoid_keywords_and_reserved_types` | no emitted identifier is a keyword; a fixture contract with `Object`, `class`, `import` yields `ObjectType`, `getClassValue`, `importCommand` | C-105 |
| `java_generation_refuses_a_case_folded_duplicate` | a fixture with two types differing in case fails with `GenerateError::Backend` | C-105 |
| `java_generation_refuses_a_name_shared_across_packages` | a fixture type named `PackageInstallArgs` fails | C-105 |
| `the_ocx_marker_is_spliced_exactly_once` | the marker occurs once in the template and never in output | C-101 |
| `every_command_has_one_args_class` | 78 `Args` files, `AboutArgs` and `PatchFreezeArgs` included | C-113 |
| `java_contract_tables_equal_the_ir` | mutating and passthrough sets and the env count equal the IR | C-123 |
| `java_enum_budget_and_init_order_hold` | no enum over 2,000 entries; the enum reference graph is acyclic | C-107 |
| `a_java_union_decoder_reads_the_tag_first` | the emitted union decoder text reads `type` before any arm | C-108 |
| `javadoc_text_renders_inert` | a fixture description holding `\u000a`, `*/`, `@param`, `<b>` and a backtick yields only entities and `<code>` | C-125 |
| `java_string_literals_never_escape_ascii_with_u` | no `\u` escape below U+0080 in any emitted literal | C-102 |
| `java_nullable_types_place_the_annotation_before_the_simple_name` | `java.util.@Nullable List` form | C-125 |
| `every_emitted_class_carries_generated` | every emitted top-level and nested `class` declaration line is preceded by `@Generated`; no template class carries it | C-125 |
| `java_package_info_marks_every_package_null_marked` | each of the three packages has one `package-info.java` with `@org.jspecify.annotations.NullMarked` | C-101 |
| `java_stream_overloads_exist_exactly_for_passthrough` | the emitted `Ocx.java` holds a `(<Words>Args, Stdio)` method returning `Streamed` for each of the 7 commands `policy::is_passthrough` names and for no other; each sits beside its buffered method and carries `@Generated` (S-137) | C-128, C-130 |
| `java_templates_never_touch_the_standard_streams` | no emitted or template file holds `System.in`, `System.out` or `System.err` (S-144) | C-133 |
| `java_contract_reports_excludes_the_error_document` | the emitted `reports()` lists exactly the IR roots except `ERROR_ROOT`, in sorted order, and holds no `ErrorDocument`; the count is the IR root count minus one (62 today); the `OcxCancelledException` template holds the public `of(@Nullable InterruptedException)` beside its package-private constructor (S-148) | C-134, C-135 |

Follow-ups, each its own pull request: the Java SDK page in `website/src/content/docs/integration/` with its index
entry and sidebar row; the compat check of H1 (ADR open
question 1); corpus case `synthetic_duplicate_key`; reporting the Rust `about` and `patch_freeze` leak.

### 12.4 Commit 4: `fix(sdkgen): raise the minimum ocx to 0.7.0`

| File | Change |
|---|---|
| `SG/src/policy.rs` | `MINIMUM_OCX` from `"0.6.4"` to `"0.7.0"` |
| `GOLD/contract.rs` | line 26 only: `pub const MINIMUM_OCX: &str = "0.7.0";` |
| `SG/tests/golden/java/sh/ocx/sdk/Contract.java` | the `MINIMUM_OCX` line only |

The same pull request, after commit 3, so the first canary that carries the Java backend already names 0.7.0.
C-103 covers commits 1 to 3; this commit moves one Rust golden line on purpose, and the Rust SDK picks it up on
its next generator bump (its own `sdkgen:check` stays green on its pinned digest until then).

## 13. Tests this repository owns

All under `ocx-sdk/src/test/java`; white-box tests sit in package `sh.ocx.sdk` (Gradle patches the module), the
API-shape tests in a different package so they see only the public surface. Every suite counts its selected cases,
and a run that selects none fails.

| Test | Clause | Input | Asserts | Scenarios |
|---|---|---|---|---|
| `task sdkgen:check` | SDK-GEN-01 | the pinned generator digest | regenerate into a fresh temp dir and `diff -r` both ways against `OUT`; a hand edit and a stale extra file are both red | S-102 |
| `ConformanceTest.decodeCorpus` | SDK-DEC-01, SDK-ERR-01 | `SDKGEN_CORPUS` (declared as a Gradle `@InputDirectory`; unset is a failure, never a fallback) | the Rust algorithm step for step: `Contract.decodeRoot`; `refused` must throw `OcxContractMismatchException` from both `decodeRoot` and `Raw.toOutcome`; `unknownPointers()` equals `unknown` as an ordered list; every `fields` pointer equal by `JsonValue` equality (`9007199254740991` exact); every `absent` pointer missing; the outcome (`success`, `failed_with_report` with the exit code, `error_document` as `OcxFailedException` with the exit code); one aggregate failure lists every failing case; floor 35 | S-109 to S-112, S-119, S-120, S-128 |
| `ConformanceTest.capturedCasesRoundTrip` | SDK-DEC-01 | every `captured_*` case | `fromJson(toJson(m)).equals(m)`, and the re-serialised tree equals the instance minus `/schema_version` (catches a dropped field the sparse `fields` pointers miss) | S-113 |
| `task sdkgen:corpus-check` | SDK-DEC-01 | the vendored copy plus `PROVENANCE` | byte-equal to `SDKGEN_CORPUS` | R5 |
| `SpawnConformanceTest.everyCase` | SDK-SPAWN-01 | `spawn/cases.json` | `ChildEnvironment.build` for every case under both name rules on every OS, multiset equality, floor 14 | S-123 |
| `JsonReaderTest.jsonTestSuite` | SDK-DEC-01 | JSONTestSuite, test-scope data, MIT, vendored at a pinned commit with provenance (its last commit is 2024-11-22, so the pin is the record of what ran) | every `y_` accepted except `y_object_duplicated_key.json` and `y_object_duplicated_key_and_value.json`, refused by policy (C-111) and asserted as exactly that set; every `n_` refused; each `i_` pinned (lone surrogate, BOM, depth refused; a 400-digit number, `i_number_huge_exp.json` and `i_number_neg_int_huge_exp.json` kept as lexemes) | S-114 |
| `JsonReaderTest.duplicateKeyIsRefused`, `nullOnRequiredIsAnError` | SDK-DEC-01 | fixtures | section 5.2 and 5.4 | S-115, S-116 |
| `JsonReaderTest.limitsAndSerdeDivergences` | SDK-DEC-01 | fixtures | depth 127 accepted and 128 refused; a 1,000-character lexeme kept and 1,001 refused; `1e999` and a 400-digit integer kept as lexemes (serde refuses both); `1.50`, `1E5` and `-0` written back unchanged; `1e99999999999` through `decimalValue()` and a `BigDecimal` field gives `JsonException`, never `NumberFormatException` | S-114 |
| `JsonWriterTest.matchesSerdeCompactForm` | SDK-DEC-01 | a fixture made once with `serde_json::to_vec` | byte equality for control characters, non-ASCII and surrogate pairs; `String.valueOf(v)` equals the compact writer's text for each of the six kinds | |
| `ArgsTest.settersReturnACopy` | SDK-API-01 | every `Args` class by reflection | a setter returns a new instance; the receiver is unchanged | S-117 |
| `ApiShapeTest.contractTypesAreOpenFinalClasses` | SDK-API-01 | every public class of the three packages | no record, Java `enum` or `sealed` contract type; no public or protected constructor on a type, union or table; no public static final primitive or `String`; unions abstract; scalar getters boxed; `JsonValue` the only sealed type | S-108 |
| `ApiShapeTest.everyCommandTakesItsArgs` | SDK-API-01 | `Ocx` by reflection | one method per command taking its `Args`; a no-argument overload iff no required argument; a `(Args, Stdio)` overload returning `Streamed` iff `Contract.isPassthrough`; no `Optional` in any signature | S-118 |
| `ApiShapeTest.plumbingIsNotPublic` | SDK-IDIOM-01 | reflection | `Argv`, `Spawn`, `ChildEnvironment`, `Launcher`, `Pump`, `Wire`, `Unknowns`, `JsonReader`, `JsonWriter` are not public; `Streamed` has no public constructor | |
| `ModuleExportsTest.exportsEveryGeneratedPackage` | JAVA-API-12 | `module-info` and `OUT` | `exports` equals the three generated packages plus the hand packages; replaces the single-export assertion of T1's `ModuleDescriptorTest` (plan C-013), which keeps its name and `@NullMarked` count checks | |
| `ArgvTest.grammarAndRefusals` | SDK-SPAWN-01 | a fixture `Args` per argument kind, in package `sh.ocx.sdk` | the token order and forms of C-126; each refusal reason as `OcxInvalidArgumentException` naming the argument; the first refusal wins; a refused call starts no process | S-133 |
| `ArgvTest.renderingMatchesTheTokens` | SDK-SPAWN-01 | the same fixtures, one holding an operand, one a refused choice value, one a stdin secret, and tokens that are empty or hold a space, `"` or `\` | `toString()` equals the token list of `finish` on the valid fixtures, `--` before the operand included, joined by one space and JSON-quoted exactly where C-132 says; the secret shows as its bare flag; the refused value is absent and nothing throws; `GlobalOptions.toString()` likewise | S-143 |
| `PumpTest.headScannerReleasesOnlyWhenTheShapeBreaks` | SDK-ERR-01 | byte fixtures fed to `Pump.HeadScanner` | the cases of S-146, plus a multi-byte UTF-8 string holding `}` and an escaped quote before the close | S-146 |
| `task lint:wrap` | SDK-WRAP-01 | `OUT` | advisory grep for `MessageDigest` and `HexFormat`; reports a hit and never fails `check` | S-136 |
| `ClassInitTest.everyGeneratedClassInitialises` | C-107 | every generated class | `Class.forName(name, true, loader)` on JDK 17, 21 and 25; catches initialiser cycles and verifier errors javac misses | |
| `FakeChildTest.*` | SDK-SPAWN-01, SDK-VER-01 | `FakeOcx`, a Java main class in test sources, launched through the `Launcher` seam; modes from `SG/tests/fixtures/fake_ocx.sh`: `version` (current or old contract), `stdin`, `argv`, `env` (prints its environment as raw bytes), `flood`, `graceful` (a shutdown hook writes to stdout and stderr, then writes a marker), `stubborn` (ignores SIGTERM, Unix only), `daemon` (starts a grandchild that holds stdout and prints its pid, lives 300 ms more so the 100 ms snapshot sees it, then exits), `tree` (prints the grandchild pid), `selfkill`, `sleep`, `error-document` (optional argument: the process exit, default the document's `exit_code`), `report-then-fail`; plus two modes only this repository needs, `chunks` (writes 64 KiB of ASCII `a` to each stream, so nothing is held, waits for the marker file its argument names, then writes 4 MiB more to each) and `tool <kind> <size> <exit> [marker]` (writes `json`, one object of the given size, `ndjson`, two one-line objects, or `text`, ASCII lines, then waits for the marker file when one is named, then exits with the given code) | a version refusal spawns only the handshake; an argv refusal never spawns; stdin at end of file without a secret; a secret on stdin, never in argv or env; one byte over the cap gives `OcxOutputTooLargeException` and a dead child; cancel by token and by interrupt gives the graceful marker on Unix with both shutdown writes succeeding, a dead grandchild (`ProcessHandle.of(pid)` not alive) and, for interrupt, the flag set; timeout gives `OcxTimedOutException`; a daemon holding the pipe after a zero exit fails within `max(grace, 1 s)` plus slack and its grandchild is dead, on a buffered and on a stream call (S-135); on Unix a parent variable holding non-UTF-8 bytes, set by forking the test JVM through `/usr/bin/env`, reaches the `env` child byte for byte (S-134); the stderr handler runs once per process, `"version"` included; an error document carries its command; passthrough returns the child's exit | S-121, S-125 to S-127, S-134, S-135 |
| `PlatformRefusalTest.unalterableTokensAreRefused` | SDK-SPAWN-01 | Windows: `"` in a token, `.cmd`, `.bat` and extensionless binaries, and a parent `=C:` variable; Unix: a non-ASCII token or caller pair in a forked JVM under `LANG=C`, and two JDK 17 legs with `file.encoding` unlike the locale; NUL in a name or value; `=` in a caller name | `OcxInvalidArgumentException` before spawn; the parent `=C:` variable passes and the spawn succeeds | S-124 |
| `FakeChildTest.streamForwardsWhileTheChildRuns` | SDK-SPAWN-01 | `chunks`, `Limits.withMaxStdout(1024)` | the test creates the marker only after the caller's stdout received the first 64 KiB, so the call completes only if bytes flow while the child runs; then 4 MiB plus 64 KiB per stream arrive byte for byte; no `OcxOutputTooLargeException`; the stderr handler saw only `"version"`; neither caller stream was closed | S-138 |
| `FakeChildTest.streamStdinReachesTheChild` | SDK-SPAWN-01 | `stdin` | a caller stdin of 1 MiB echoes back whole; without one the child reads end of file at once; a fixture `Args` with a stdin secret plus a caller stdin gives `OcxInvalidArgumentException`, no command process, and at most the handshake ran | S-139 |
| `FakeChildTest.streamHeadSeparatesOcxFromTool` | SDK-ERR-01 | `error-document` with its own exit, then with exit 3; `tool json 70KiB 3`; `tool ndjson 1KiB 3 <marker>`; `tool text 1KiB 3 <marker>` | `OcxFailedException` with the document and an empty caller stdout; then `Streamed` exit 3 with the document forwarded; the 70 KiB object forwarded whole; for `ndjson` and `text` the test creates the marker only after the caller's stdout received both lines or the text, so the call completes only if they flow before exit | S-140 |
| `FakeChildTest.streamSurvivesABlockedOrFailingCallerStream` | SDK-SPAWN-01 | `chunks` with a caller stdout whose `write` blocks forever; `tool json 1KiB 0` with the same stdout, so the pump blocks writing the released head after exit; then `chunks` with a stdout whose `write` throws `IOException` | before and after exit, the token, an interrupt and a 2 s deadline each end the call within grace plus 1 s plus slack with the C-120 exception, the flag set after the interrupt; the calling thread never entered a caller `write`; the throwing stream gives `OcxSpawnException` with that cause; each child dead | S-141 |
| `FakeChildTest.noCallerIoStartsAfterReturn` | SDK-SPAWN-01 | `chunks` with a stderr whose `write` throws after 1 MiB and a stdout that records the start time of every `write`, `flush` and `read`, repeated 200 times; then a caller stdin that blocks in `read` | no recorded call starts after the call threw; a `read` in progress at return finishes once the test unblocks it, and no second `read` starts | S-141 |
| `FakeChildTest.refusalsCarryTheirData` | SDK-VER-01 | `version` with an old `VersionData` schema, then without `contract` | `getSubject()` names `VersionData`, `getExpected()` 2 and `getFound()` 1; then `getFound()` is the printed version and `getMinimum()` is `0.7.0`; both survive serialization | S-142 |
| `FakeChildTest.oneClientServesManyThreads` | SDK-SPAWN-01 | `sleep` (100 ms) | 16 threads share one `Ocx`, each running a buffered call and a stream call; every call returns its own exit; every thread sees one `Handshake` instance after the first call | S-145 |
| `ErrorFamilyTest.exceptionsSurviveSerialization` | SDK-ERR-01 | one instance per class | typed fields equal after a serialization round trip, the C-131 getters included; `isRetryable()` true only for a retryable document and a `TEMP_FAIL` status | S-129 |
| `ErrorFamilyTest.cancelledOfCarriesItsCause` | SDK-ERR-01 | `OcxCancelledException.of(e)` and `of(null)` | `getCause()` is `e`, then `null`; `isRetryable()` false; `getCommand()` null; the interrupt flag of the test thread unchanged; fields equal after a serialization round trip; the constructor not public | S-147 |
| `ContractTablesTest.reportsMatchRootsWithoutErrorDocument` | SDK-API-01 | the generated `Contract` and `Roots`, by reflection over the public static `Root` fields of `Roots` | `reports()` equals the `Roots` names minus `ErrorDocument`, is in natural order, has 62 names, throws `UnsupportedOperationException` on `add`; each name has a positive `reportVersion` | S-148 |
| `ErrorFamilyTest.noMessageReadsOutsideGeneratedCode` | SDK-ERR-01 | a grep over hand sources | no `getMessage()` outside `OUT` and tests | |
| `RealBinaryTest.*` | SDK-VER-01 | every `ocx.sh/ocx/cli` binding of `ocx.toml` | 0.7.0 canary: the handshake tables equal `Contract`, `about` decodes, a multi-word `package exec` is no usage error, a failing command is `OcxFailedException`; 0.6.8: every probe refused with `OcxContractMismatchException` or `OcxUnsupportedException` before a command process | S-122 |
| `task sdkgen:additive-proof` | SDK-API-01 | vendored `cli.json` and `reports.json` mutated in a temp dir, regenerated with `ocx-sdkgen --lang java --contract` (`../ocx-sdk-rust/scripts/additive_contract.py` pattern) | one mutation per section 10 row; japicmp reports only additions; a caller corpus in Java, Kotlin and Groovy compiled against the old jar compiles against the new one, including a Kotlin `when` over an open enum and a union and a Java 21 `switch` over a union written as the guide shows; the Groovy corpus is `@CompileStatic`, because dynamic Groovy resolves members at run time and would compile against a removed getter; negative controls: a new required argument, a new output mode on a report command (H1) and a required argument widened to optional (H2) are each flagged | S-131 |
| `KotlinNullnessFixture.nullnessHoldsOnTheClasspath` | JAVA-NULL-01 | a Kotlin consumer source set that puts the jar on the classpath, not the module path, with `-Werror` | `val d: ErrorDetail = body.detail` does not compile; `Secret.of(null)` and `PackageInstallArgs(null)` do not compile; a safe call on a non-null getter fails as an unnecessary safe call. If the non-null side fails, the emitter adds `@NullMarked` to every generated top-level class; if the nullable side fails, ADR open question 2 reopens | S-132 |
| `task publish:check-metadata` | SDK-IDIOM-01, JAVA-API-15 | `publishToMavenLocal` output | the POM lists only `org.jspecify:jspecify` (compile scope, ADR open question 2) and no other dependency; the Gradle module metadata lists it in the API variant only | |

## 14. Rollout

1. **R1, `ocx` branch.** Commits 1 and 2 of section 12 land first on a branch of `ocx-sh/ocx`; `cargo test -p
   ocx_sdkgen` shows the Rust golden unchanged.
2. **R2, local generator, here.** Build the branch's generator and run
   `cargo run -p ocx_sdkgen -- --lang java --out ../ocx-sdk-java/ocx-sdk/src/generated/java`. Compile and test it in
   this repository under the full gate; feed every Error Prone, NullAway, doclint or conformance finding back into
   `java.rs` or a template on the `ocx` branch. `PROVENANCE` records "local build of `<ocx commit>`". This step
   runs before the `ocx` pull request is marked ready, so the canary never carries a red layer. The change that
   first commits `OUT` here also replaces T1's single-export `ModuleDescriptorTest` assertion (plan C-013) with
   `ModuleExportsTest` (section 13), because `module-info.java` now exports the three generated packages.
3. **R3, merge in `ocx`.** Commit 3 joins the branch with its golden, then commit 4 raises `MINIMUM_OCX`
   (section 12.4). The pull request merges once `verify-basic` is green (the run holds that grant).
4. **R4, the published canary.** A push to `ocx` main publishes a signed `sdkgen` canary on its own. Bind its tag
   and digest in `ocx.toml`; `task sdkgen:check` regenerates byte-identically and joins `check`.
5. **R5, the corpus.** Vendor `share/conformance` with `PROVENANCE`; `task sdkgen:corpus-check` joins `check`.
6. **R6, the API gates.** japicmp is bound to `check` with a loud skip until a release exists; the additive proof
   runs in `check`.
7. **Follow-ups**, each its own pull request: section 12's list.
8. **Rollback.** Reverting commits 4 and 3 in `ocx` removes `--lang java` and restores `0.6.4`; this repository keeps the pinned digest and its
   committed tree, so nothing here breaks. Commits 1 and 2 are behaviour-neutral and stay.
