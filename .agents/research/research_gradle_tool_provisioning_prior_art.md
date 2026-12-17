# Research: Gradle tool-provisioning prior art (JVM libraries and plugins that locate, download or run a native tool)

## Metadata

**Date:** 2026-12-17
**Domain:** packaging
**Triggered by:** Shaping a JVM SDK that wraps a native package-manager CLI, and a Gradle plugin on top of it that makes externally provisioned tools available to build tasks.
**Expires:** 2027-06-17 (Gradle 9.x/10 config-cache default, Isolated Projects, Kotlin toolchain DSL and Central publishing all move fast)

Scope: evidence only, no recommendation, per brief. Complements `research_java_sdk_stack_prior_art.md` (build tool, Java baseline, JSON, japicmp, Central publishing in general), which is not repeated here. Method note: the web-fetch tool summarises pages with a small model; claims taken from source files were read through the GitHub contents API (those URLs are the repo blob paths). Items marked `(unverified)` were not confirmed on a primary page. `[OLD]` = older than ~18 months (before 2025-06-17) or undated and likely old. Current Gradle at time of writing: 9.9.4 (docs URL `docs.gradle.org/9.9.4`).

## Direct Answer

No winner picked. Facts that most constrain the design:

- Three distinct ways to get a native tool into a Gradle build exist in the wild: (a) a Maven-style artifact with classifier + `@exe` extension resolved through the dependency cache (protobuf, buf); (b) a custom downloader writing to a tool-specific directory (Dagger, Selenium Manager, Kotlin/Native, Node in Kotlin toolchain, Playwright browsers); (c) a settings-level resolver SPI that returns only a URL (Gradle JDK toolchains, Kotlin Node toolchain service). Only (a) gets Gradle's checksum/signature verification, `--offline` and `--refresh-dependencies` semantics for free.
- The most evidence-backed task-input pattern is protobuf-gradle-plugin: for a released tool the version string is the `@Input` and the binary is not hashed; only a local `path` or a `-SNAPSHOT` artifact becomes `@InputFiles` with `PathSensitivity.NONE`. buf instead puts the executable in `@InputFiles` (RELATIVE) and disables caching on all exec tasks.
- No Gradle plugin integrating a general tool manager (mise, asdf, devbox, Nix, Hermit, aqua) was found. Bazel-style hermetic fetch (sha256 / SRI integrity on every `http_archive`) is the checksum-pinned counterpart, and only in a different build system.
- Gradle's own JDK download path has no checksum verification (source-confirmed). Dagger's Java SDK verifies SHA-256, but against a `checksums.txt` fetched from the same host.

## 1. Per-tool findings

### 1.1 Gradle JVM toolchains + toolchain resolver SPI (foojay)

- Declaration: `java { toolchain { languageVersion; vendor; implementation; nativeImageCapable } }`; download repositories come from settings plugins: `toolchainManagement { jvm { javaRepositories { repository("x") { resolverClass = ... } } } }`; "Gradle downloads from the first repository that provides a match". https://docs.gradle.org/current/userguide/toolchains.html
- SPI: `JavaToolchainResolver.resolve(JavaToolchainRequest)` returns `Optional<JavaToolchainDownload>`; the response "currently holds only a download URL"; only secure protocols (https) accepted; the resolver is a build service (abstract class); registered by an abstract settings plugin that injects `JavaToolchainResolverRegistry`. Since Gradle 7.6. https://docs.gradle.org/current/userguide/toolchain_plugins.html
- Where it lands: Gradle user home `jdks/`; only added when auto-detection finds no match; never auto-updated. https://docs.gradle.org/current/userguide/toolchains.html
- Verification: none in source. `SecureFileDownloader` downloads to `<file>.part`, then `ATOMIC_MOVE`; no hash call. https://github.com/gradle/gradle/blob/master/platforms/jvm/toolchains-jvm-shared/src/main/java/org/gradle/jvm/toolchain/internal/install/SecureFileDownloader.java
- Concurrency: `DefaultJdkCacheDirectory` takes an exclusive cross-process `FileLock` on `<install-folder>.reserved` and writes a `.ready` marker (legacy marker kept for Gradle <=8.8, described as "flaky"). https://github.com/gradle/gradle/blob/master/platforms/jvm/toolchains-jvm-shared/src/main/java/org/gradle/jvm/toolchain/internal/install/DefaultJdkCacheDirectory.java
- Task inputs: "The Java major version, the vendor ... and implementation ... will be tracked as an input for compilation and test execution"; custom tasks mark a `Property<JavaLauncher>` `@Nested`. The JDK path is not an input. https://docs.gradle.org/current/userguide/toolchains.html
- Offline: only `org.gradle.java.installations.auto-download=false` and pre-installed JDKs are documented; no `--offline` statement on the page. Same page.
- foojay resolver: Gradle 7.6+; v1.0.0+ needs Java 17 (earlier Java 8); plugin ids `org.gradle.toolchains.foojay-resolver-convention` and `...-resolver`; DiscoAPI based. https://github.com/gradle/foojay-toolchains . Real-world failure reports exist where the provisioner fails although JDKs are local (Docker, Gradle 8.12). https://discuss.gradle.org/t/java-toolchain-issue-in-docker-unpacked-jdk-archive-does-not-contain-a-java-home/50538
- Config cache: toolchain paths are cached with project configuration by the daemon; stop the daemon after toolchain changes. https://docs.gradle.org/current/userguide/toolchains.html

### 1.2 protobuf-gradle-plugin (`com.google.protobuf`)

- Declaration: `protoc { artifact = 'com.google.protobuf:protoc:3.0.0' }` or `path = '...'` or nothing (system PATH); last assignment wins; default classifier from `osdetector`, default extension `exe`; same `ExecutableLocator` for codegen plugins. https://github.com/google/protobuf-gradle-plugin ; https://github.com/google/protobuf-gradle-plugin/blob/master/src/main/groovy/com/google/protobuf/gradle/ExecutableLocator.groovy
- Landing and verification: a detached-style configuration `protobufToolsLocator_<name>` resolved through the normal dependency cache, so Gradle dependency verification, repository credentials, `--offline` and `--refresh-dependencies` apply (mechanism read in `ToolsLocator.groovy`). https://github.com/google/protobuf-gradle-plugin/blob/master/src/main/groovy/com/google/protobuf/gradle/ToolsLocator.groovy ; offline/refresh semantics: https://docs.gradle.org/current/userguide/dependency_caching.html
- Task inputs (`GenerateProtoTask`, `@CacheableTask`): `getExecutables()` is `@InputFiles @PathSensitive(NONE)` and contains only locators with a `path` or a `-SNAPSHOT` artifact; for released artifacts the `simplifiedArtifactName` list is an `@Input` string list instead. The Java executable path is an `@Input`. https://github.com/google/protobuf-gradle-plugin/blob/master/src/main/groovy/com/google/protobuf/gradle/GenerateProtoTask.groovy
- Runtime deps: `implementation 'com.google.gradle:osdetector-gradle-plugin:1.7.3'` (build.gradle). https://github.com/google/protobuf-gradle-plugin/blob/master/build.gradle
- Versions: 0.10.1 (2026-11-04) needs Gradle 7.6+ and Java 11; recent release notes fix Gradle 9.8 deprecations and mark an internal sync task non-cacheable. https://github.com/google/protobuf-gradle-plugin/releases
- README does not state config-cache support (not found on page).

### 1.3 buf-gradle-plugin (`build.buf`)

- Declaration: `buf { toolVersion = "..." }`; adds `build.buf:buf:<ver>:<os>-<arch>@exe` (and `com.google.protobuf:protoc:<ver>:...@exe`) to plugin-owned configurations `bufTool`/protoc. Platform classifier computed from `System.getProperty("os.name"/"os.arch")` and unsupported OS/arch is an `error()`. https://github.com/bufbuild/buf-gradle-plugin/blob/main/src/main/kotlin/build/buf/gradle/BufSupport.kt
- Inputs: all exec tasks are `@DisableCachingByDefault(because = "buf tasks execute external CLI processes with implicit dependencies not captured in declared inputs")`; `bufExecutable` is `@InputFiles @PathSensitive(RELATIVE)`; `workingDir` is `@Input`. https://github.com/bufbuild/buf-gradle-plugin/blob/main/src/main/kotlin/build/buf/gradle/AbstractBufExecTask.kt
- Execution: plain `ProcessBuilder` (not `ExecOperations`) at execution time; sets the executable bit if missing. https://github.com/bufbuild/buf-gradle-plugin/blob/main/src/main/kotlin/build/buf/gradle/ProcessRunner.kt
- Min Gradle 8; beta; v0.11.2 (2026-10-08); published to Maven Central (vanniktech `publishToMavenCentral`) and the Gradle Portal (release builds only); runtime deps jackson-dataformat-yaml, jackson-module-kotlin, versioncompare. https://github.com/bufbuild/buf-gradle-plugin ; https://github.com/bufbuild/buf-gradle-plugin/blob/main/build.gradle.kts
- Spotless can reuse the plugin's resolved binary: `buf().pathToExe(configurations.getByName(BUF_BINARY_CONFIGURATION_NAME).getSingleFile()...)`. https://github.com/diffplug/spotless/blob/main/plugin-gradle/README.md

### 1.4 gradle-node-plugin (`com.github.node-gradle.node`)

- Declaration: `node { download = true; version = "18.17.1"; distBaseUrl; workDir; npmWorkDir; yarnWorkDir; allowInsecureProtocol }`; default `download=false` (use system Node). https://github.com/node-gradle/gradle-node-plugin/blob/main/docs/usage.md
- Mechanism (source): adds an Ivy repository with pattern `v[revision]/[artifact](-v[revision]-[classifier]).[ext]`, resolves the archive via a non-transitive detached configuration (so it passes through Gradle's dependency cache), then `NodeSetupTask` unpacks it into `workDir` (default `<project>/.gradle/nodejs`). https://github.com/node-gradle/gradle-node-plugin/blob/master/src/main/kotlin/com/github/gradle/node/NodePlugin.kt
- Inputs: `nodeArchiveFile` `@InputFile`, `download` `@Input`, `nodeDir` `@OutputDirectory`; `deleteExistingNode()` removes sibling `node-v*` dirs and has no lock, so concurrent builds sharing the dir could collide. https://github.com/node-gradle/gradle-node-plugin/blob/main/src/main/kotlin/com/github/gradle/node/task/NodeSetupTask.kt
- Repository modes: with `PREFER_SETTINGS` / `FAIL_ON_PROJECT_REPOS` the plugin cannot add its repo and the build fails; workaround `distBaseUrl = null` plus an Ivy repo in `settings.gradle` (issue #134). https://github.com/node-gradle/gradle-node-plugin/blob/main/docs/faq.md
- Config cache: changelog shows repeated fixes across Gradle 6.8 to 8.4. https://github.com/node-gradle/gradle-node-plugin/blob/master/CHANGELOG.md . Release 7.1.0 is from 2024-09-27 `[OLD]` (latest release seen); repo still has commits (2026-10-28). https://github.com/node-gradle/gradle-node-plugin/releases
- No checksum verification of the archive documented (usage page silent); runtime dep `jackson-databind:2.14.2` on the plugin classpath. https://github.com/node-gradle/gradle-node-plugin/blob/master/build.gradle.kts

### 1.5 gradle-download-task (`de.undercouch.download`)

- Declaration: `download.run {}` or `Download` task; `overwrite` (default true), `onlyIfModified` (needs Last-Modified, `useETag`), `tempAndMove`; separate `Verify` task with checksum, MD5 default, `algorithm` configurable. https://github.com/michel-kraemer/gradle-download-task
- Up-to-date: `outputs.upToDateWhen { !(onlyIfModified || overwrite) }` so with default settings the task is never up to date; outputs `@OutputFiles`. https://github.com/michel-kraemer/gradle-download-task/blob/master/src/main/java/de/undercouch/gradle/tasks/download/Download.java
- Checksums are opt-in and live in a separate task, MD5 default (same README).
- Deps: bundles `httpclient5` 5.6.4 via shadow (relocates only the `mozilla` package in the visible config), `slf4j-nop`; Java 8 source level; tested Gradle 5.0 to 9.3.1; v5.7.0 (2026-02-03). https://github.com/michel-kraemer/gradle-download-task/blob/master/build.gradle ; https://github.com/michel-kraemer/gradle-download-task/releases
- README does not cover config cache, build cache or offline (not found).

### 1.6 Kotlin/Native and Kotlin/JS (Node, Yarn)

- Kotlin/Native: compiler + LLVM deps downloaded to `~/.konan` (`KONAN_DATA_DIR` override); dependencies under `dependencies/`, compiler cache under `cache/`. Evidence is community threads, weak: https://slack-chats.kotlinlang.org/t/9708433/what-is-konan-data-dir-incl-an-example-file-path-in-konan-pr `(unverified, forum-level)`.
- Concurrency (source): `DependencyProcessor` takes a cross-process `RandomAccessFile` channel lock on `<cache>/.lock` and a JVM-wide lock object stored in `System.getProperties()` because plugin classloaders differ (KT-39781). https://github.com/JetBrains/kotlin/blob/master/native/utils/src/org/jetbrains/kotlin/konan/util/DependencyProcessor.kt
- Kotlin Node: new settings-level DSL `toolchainManagement { nodeJs { toolchainService(DefaultNodeJsToolchainService::class) { downloadBaseUrl(...); installationDir(...) } } }` from plugin `org.jetbrains.kotlin.ecosystem`; defaults official nodejs.org, install dir `<user.home>/.kotlin/toolchains/nodejs`; alternatives `PreInstalledNodeJsToolchainService { nodeJsExecutable(...) }` and `disable()`; registered as a shared `BuildService` (only first registration kept). https://kotlinlang.org/api/kotlin-gradle-plugin/kotlin-gradle-plugin-api/org.jetbrains.kotlin.gradle.dsl.toolchain.nodejs/-node-js-toolchain-management-dsl/ . Stability/"since" not stated on page. Older project-level `NodeJsRootExtension`/`NodeJsEnvSpec` usages are reported deprecated (forum): https://slack-chats.kotlinlang.org/t/26824467/hi-i-see-that-a-bunch-of-methods-in-the-kotlin-gradle-plugin
- Yarn lock lives in `kotlin-js-store/` `(unverified; from model knowledge, page not retrievable)`.

### 1.7 Android Gradle Plugin (SDK, NDK, CMake)

- Declaration: `android { ndkVersion = "x.y.z"; externalNativeBuild { cmake { version = "..." } } }`; unspecified NDK = a version "known to be compatible" with the AGP; CMake default 3.10.2. https://developer.android.com/studio/projects/install-ndk
- Provisioning: AGP 4.2.0+ auto-installs NDK/CMake on first build if licences were pre-accepted (`sdkmanager --licenses`); installs side-by-side under `android-sdk/ndk/`. Same page. SDK download needs `ANDROID_HOME` and prior licence acceptance (forum, `[OLD]`, AGP 2.2 era): https://gerrit.googlesource.com/gerrit-ci-scripts/+/304265a5f29d7e8b5031239a89ed7a010235f522
- Escape hatches: `cmake.dir` in `local.properties`; PATH fallback. Same install-ndk page.
- Config-cache lesson: AGP 8.1 read files in `$GRADLE_USER_HOME` and cmake output through `File` APIs that Gradle 8.1 tracked as configuration inputs and invalidated the cache; fixed in 8.2/8.3. https://developer.android.com/build/optimize-your-build
- No checksum statements found on the fetched pages. Local `local.properties` / `ANDROID_HOME` model means the tool is a machine-level prerequisite, not a declared build input.

### 1.8 Spotless, detekt, GraalVM native-build-tools

- Spotless: version pinned in DSL per formatter; native/npm tools supported by `pathToExe(...)`, `npmExecutable/nodeExecutable`, `npmInstallCache()` (hardlinks); clang-format/black/shfmt "always check the version" and fail on mismatch; Biome binary downloaded to `~/.m2/repository/com/diffplug/spotless/spotless-data/biome` or `downloadDir(...)`. Claims "all of Gradle's built-in performance features (incremental build, remote and local buildcache, lazy configuration)"; custom steps disable up-to-date checks unless a bump number is given. Gradle 7.3+, JRE 17+. https://github.com/diffplug/spotless/blob/main/plugin-gradle/README.md
- Spotless config-cache history: "no-asterisk" support came late (several rounds 2023-2025), Node tasks only in a later release, a `ConfigurationCacheHack` exists so config cache and remote build cache work together, and an `external process started '/usr/bin/git --version'` configuration-time process call was a bug. Isolated Projects: partial; "predeclared dependencies" feature is incompatible. https://github.com/diffplug/spotless/blob/main/plugin-gradle/CHANGES.md ; https://github.com/diffplug/spotless/blob/main/CHANGES.md
- detekt: `toolVersion` pins the CLI; "When unspecified the latest detekt version found will be used"; Gradle 6.8.3+; optional `detekt.use.worker.api` (default false); `jdkHome` set from toolchain. No config/build-cache statement on the page. https://detekt.dev/docs/gettingstarted/gradle
- GraalVM native-build-tools: `toolchainDetection = true`; lookup order explicit `javaLauncher` (authoritative, no fallback), toolchain launcher with `bin/native-image`, `GRAALVM_HOME`, `JAVA_HOME`, Gradle JVM; may run `gu install native-image` for env-found installs only. No config/build-cache statement on the page. https://graalvm.github.io/native-build-tools/latest/gradle-plugin.html

### 1.9 Plain JVM libraries that drive a native binary

- Selenium Manager (Rust) + Java bindings: binary shipped inside the Selenium jar; since 4.15.0 the Java bindings extract it into `~/.cache/selenium/manager/<ver>`; run as a child process with `--output json`; `SE_MANAGER_PATH` override (4.13+); cache TTL 3600 s, prune after 30 days; `--offline`/`SE_OFFLINE`; config precedence CLI > `se-config.toml` > env. https://www.selenium.dev/documentation/selenium_manager/ . Source: extraction uses temp file with random UUID suffix + `Files.move` when target absent, falls back to a temp folder if the cache dir is unwritable, parses JSON via Selenium's own `Json`. https://github.com/SeleniumHQ/selenium/blob/trunk/java/src/org/openqa/selenium/manager/SeleniumManager.java . Page has no checksum statement for Selenium Manager's own downloads.
- Playwright for Java: separate `driver-bundle` artifact ("Node.js binaries ... Can be excluded when Node.js is preinstalled ... PLAYWRIGHT_NODEJS_PATH"); driver extracted to a fresh temp dir with `deleteOnExit` unless `PLAYWRIGHT_DRIVER_DIR` / `installDriverTo(...)` is used (issue #1268 cited in code); browsers to OS cache dir, `PLAYWRIGHT_BROWSERS_PATH`, `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD`, `PLAYWRIGHT_DOWNLOAD_HOST`. https://github.com/microsoft/playwright-java/blob/main/driver-bundle/pom.xml ; https://github.com/microsoft/playwright-java/blob/main/driver/src/main/java/com/microsoft/playwright/impl/driver/jar/DriverJar.java ; https://playwright.dev/java/docs/browsers . Runtime deps of core module: gson, jspecify, Java-WebSocket; Automatic-Module-Name set. https://github.com/microsoft/playwright-java/blob/main/playwright/pom.xml
- Dagger Java SDK: finds `dagger` on PATH or downloads from `dl.dagger.io` into `$XDG_CACHE_HOME/dagger`; fetches `checksums.txt` from the same host, computes SHA-256 while streaming, writes to a temp file in the cache dir then `Files.move`. https://github.com/dagger/dagger/blob/main/sdk/java/dagger-java-sdk/src/main/java/io/dagger/client/engineconn/CLIDownloader.java . Dependency list is large (smallrye-graphql client, vertx, jakarta json-b, json-path, commons-lang3/compress, okhttp, OpenTelemetry, slf4j, xdg-java, fluent-process). https://github.com/dagger/dagger/blob/main/sdk/java/dagger-java-sdk/pom.xml . Build tool for the SDK: Maven wrapper.
- Pulumi Automation API (Java): `LocalPulumiCommand.create()` runs `pulumi version`, enforces a hard-coded minimum (3.95; 3.205.0 for gRPC event log), opt-out via `PULUMI_AUTOMATION_API_SKIP_VERSION_CHECK`; no install method in the Java source (docs say install manually; other Pulumi SDKs install into `~/.pulumi/versions/<v>`). https://github.com/pulumi/pulumi-java/blob/main/sdk/java/pulumi/src/main/java/com/pulumi/automation/LocalPulumiCommand.java ; https://www.pulumi.com/docs/iac/using-pulumi/automation-api/getting-started-automation-api/
- Jib: plain `docker` from PATH for `jibDockerBuild`; `dockerClient { executable = File; environment = Map }`; plugin README mentions Gradle 5.1+ `[OLD]`; its core library depends on Google HTTP client, Guava, Jackson, ASM, commons-compress. https://github.com/GoogleContainerTools/jib/blob/master/jib-gradle-plugin/README.md ; https://github.com/GoogleContainerTools/jib/blob/master/jib-core/build.gradle
- Testcontainers: talks to the Docker daemon through docker-java (HTTP API), not a CLI binary; core uses a `shadowJar` and exposes slf4j-api, commons-compress, duct-tape, docker-java as `api` deps. https://github.com/testcontainers/testcontainers-java/blob/main/core/build.gradle (adjacent, not a binary-wrapper).

### 1.10 General tool managers with Gradle integration

- None found. `gh search repos` for gradle + mise/asdf/nix/hermit/devbox returned only asdf plugins that install Gradle itself (asdf-gradle, asdf-gradle-profiler) and a JetBrains IDE mise plugin, nothing that feeds tool paths to Gradle tasks. https://github.com/rfrancis/asdf-gradle ; https://github.com/134130/intellij-mise (search-level evidence only).
- Closest analogue by design: Gradle wrapper pins the Gradle distribution with `distributionSha256Sum`. https://docs.gradle.org/current/userguide/securing_build_tool.md
- Bazel analogue: `http_archive`/`http_file` pinned with `sha256` or SRI `integrity` (e.g. Coursier CLI in rules_jvm_external's MODULE.bazel). https://github.com/bazelbuild/rules_jvm_external/blob/master/MODULE.bazel . No hermetic-toolchain or remote-execution source retrieved for this report.

## 2. Gradle platform constraints that apply to every row above

- Config cache: process calls at configuration time are a problem; only `providers.exec`/`ValueSource` (injecting `ExecOperations`) may run them; tasks must not touch `Project` at execution time; build service instances are not cached and are recreated; parameter values are serialized. Reading system properties/env at configuration time is tracked. https://docs.gradle.org/current/userguide/configuration_cache_requirements.html . Config cache becomes the default in Gradle 10. https://docs.gradle.org/current/userguide/configuration_cache.md
- Build services: shared across tasks, must be thread-safe, optional `AutoCloseable`, `maxParallelUsages` caps concurrent users (indirect use must be declared via `usesService`), usable from workers only as a passed `Provider`, "Using services with ClassLoader or process isolation is currently impossible". https://docs.gradle.org/current/userguide/build_services.html
- Build cache: task types opt in with `@CacheableTask` (not inherited); wrong inputs "especially ... absolute paths" cause misses; Gradle suggests tests that outputs are relocatable via `@PathSensitive`; absolute path passed as system property "Breaks relocatability!" and the fix is a `CommandLineArgumentProvider` with `@InputDirectory @PathSensitive(RELATIVE)`. https://docs.gradle.org/current/userguide/build_cache.md ; https://docs.gradle.org/current/userguide/caching_java_projects.html
- Offline / refresh: `--offline` uses cached modules only and fails if missing; `--refresh-dependencies` re-checks, comparing checksums before re-downloading. https://docs.gradle.org/current/userguide/dependency_caching.html
- Isolated Projects: incubating as of 9.7.0; forbids cross-project mutable access; convention plugins applied per project are the recommended shape; guarding with `BuildFeatures` is "a last resort" and published plugins should avoid it. https://docs.gradle.org/current/userguide/isolated_projects.html
- Worker API: `noIsolation` (shares buildscript classpath), `classLoaderIsolation`, `processIsolation` for conflicting library versions; managed types (`Property`, `ConfigurableFileCollection`) keep config-cache and up-to-date support. https://docs.gradle.org/current/userguide/worker_api.html
- Kotlin DSL: plugins should expose `Action<T>`; closures and lambdas map automatically; type-safe accessors exist only for plugins applied via `plugins {}` (not `apply(plugin=)`, not script plugins), fallbacks `configure<T>()`/`named<T>()`. https://docs.gradle.org/current/userguide/kotlin_dsl.html
- TestKit: `withPluginClasspath()` needs `java-gradle-plugin`, breaks with `compileOnly` on another plugin's API; `withGradleVersion` for cross-version; page does not document `--configuration-cache` testing; recommends testing with `--configuration-cache` from the start in the config-cache doc. https://docs.gradle.org/current/userguide/test_kit.html ; https://docs.gradle.org/current/userguide/configuration_cache.md
- Publishing: `com.gradle.plugin-publish` 1.0+ applies `java-gradle-plugin` and `maven-publish`, signs when `signing` is applied, creates marker artifacts; portal needs API key and approval "can take a few days". Maven Central not covered on that page (see sibling research file). https://docs.gradle.org/current/userguide/publishing_gradle_plugins.html . Example of dual publish: buf plugin (above).

## 3. Cross-tool table per axis

Legend: "-" = not found in source or docs. IDs refer to section 1.

| Axis | Gradle toolchains (1.1) | protobuf (1.2) | buf (1.3) | node-gradle (1.4) | download-task (1.5) | Kotlin N/JS (1.6) | AGP (1.7) | Spotless/GraalVM (1.8) | Dagger/Selenium/Playwright/Pulumi/Jib (1.9) |
|---|---|---|---|---|---|---|---|---|---|
| 1 Version declared | DSL `languageVersion`; resolver in settings | `artifact = g:a:v` or `path`; no lock | `toolVersion` | `node.version` | URL + optional checksum in `Verify` | settings `toolchainManagement`; plugin default version | `ndkVersion`, cmake `version` | per-formatter version; GraalVM via `javaLauncher`/env | Dagger: SDK version picks CLI; Selenium: bundled per release; Pulumi: hard-coded minimum; Jib: PATH |
| 1b Pinned by digest | no | via Gradle dependency verification only (mechanism, not shown in plugin) | same | no | `Verify` task, MD5 default | - | - | version check by running tool | Dagger: SHA-256 vs same-host checksums.txt; others - |
| 2 Binary lands | Gradle user home `jdks/` | Gradle dependency cache | Gradle dependency cache | dep cache, then `<project>/.gradle/nodejs` | any path | `~/.konan`; `~/.kotlin/toolchains/nodejs` | `android-sdk/ndk/` | Biome `~/.m2/...`, npm cache in build dir | `~/.cache/selenium`, `$XDG_CACHE_HOME/dagger`, OS cache for browsers, temp dir for Playwright driver |
| 2b Verified | none (source) | Gradle verification (if enabled) | same | none documented | opt-in | - | - | version string check | Dagger yes; Selenium/Playwright - |
| 3 Task inputs | JDK major/vendor/impl as inputs; path not | version string `@Input`; exe `@InputFiles` NONE only for path/SNAPSHOT; cacheable | exe `@InputFiles` RELATIVE; caching disabled | archive `@InputFile`, `download` `@Input` | `upToDateWhen` flag; never up to date by default | - | - | custom steps disable caching | n/a (libraries) |
| 4 Config cache | daemon caches paths; resolver is build service | not stated | not stated; `ProcessBuilder` at execution | many fixes 6.8 to 8.4 | not stated | shared BuildService for Node | AGP 8.1 file-API invalidations fixed 8.2/8.3 | full support after multi-year work; IP partial | n/a |
| 5 Concurrency | exclusive file lock `.reserved` + `.ready` marker | via dep cache | via dep cache | no lock | - | `.lock` file channel + JVM-wide lock | - | - | Selenium: UUID temp + move; Dagger: temp + move |
| 6 Offline/refresh | `auto-download=false` only | dep cache semantics | same | via dep cache | `onlyIfModified` | - (forum: pre-populate `~/.konan`) | licence/SDK pre-install | `pathToExe` | Selenium `--offline`; Playwright skip-download env |
| 7 DSL | settings block + Action | `protoc {}` container, Groovy-first | Kotlin; `buf {}` | `node {}` Kotlin; Groovy and Kotlin DSL docs | Groovy-first DSL | Kotlin DSL | both DSL | both | n/a |
| 8 Testing | - | `GradleRunner.withPluginClasspath` in build (comment) | - | internal suite on Gradle 7 | tested 5.0 to 9.3.1 | - | - | - | - |
| 9 Distribution | built in | Gradle Portal (+ own signing note: portal forbids `.asc`) | Maven Central + Portal | Portal | Portal | Portal (bundled) | Google Maven | Portal | Maven Central (Selenium, Playwright, Dagger, Pulumi) |
| 10 JVM idiom | - | - | - | - | - | - | - | - | Playwright: jspecify; Dagger/Pulumi: jakarta/`@Nullable` (Pulumi uses `@Nullable`) |
| 11 Plugin/lib deps | in-core | osdetector plugin | jackson-yaml/kotlin, versioncompare | jackson-databind | httpclient5 bundled, relocates `mozilla` only | in-core | in-core | Spotless isolates formatters via its own jar state (lib) | see 1.9 |

Notes on table cells: protobuf "portal forbids signature files" comes from the build.gradle comment "The Gradle plugin portal doesn't allow signature files." https://github.com/google/protobuf-gradle-plugin/blob/master/build.gradle . Playwright jspecify: playwright pom. Pulumi `@Nullable` usage visible in `LocalPulumiCommand` (`@Nullable Version`). Row 8 "-" = no evidence fetched, not absence.

## 4. Axis 10 detail: one Java artifact for Java, Kotlin, Groovy

- Kotlin reads Java nullability annotations as real types in `strict` mode for JSpecify by default; JSR-305 defaults to `warn`; recognised packages include JSpecify, JetBrains, Android, JSR-305, Eclipse, FindBugs. Kotlin lambdas SAM-convert to Java single-abstract-method interfaces; `getX()/setX()` become properties. https://kotlinlang.org/docs/java-interop.html
- Gradle's own guidance for plugin APIs: expose `Action<T>`, closures and lambdas map automatically. https://docs.gradle.org/current/userguide/kotlin_dsl.html . Gradle Groovy-closure decoration page could not be retrieved (page text empty); the Gradle docs claim for `Action`+closure overloads is `(unverified)`.
- Observed in the plain libraries: Playwright core depends on `org.jspecify:jspecify`, gson, Java-WebSocket, no Kotlin stdlib (pom). Separate Kotlin extension artifacts for these libraries: not found in this research (no search made for each; treat as not established).
- Testcontainers Kotlin/Groovy story: not investigated.

## 5. Trends

| Pattern | Class | Evidence |
|---|---|---|
| Tool as classified Maven artifact (`@exe`) in dependency cache | established | protobuf, buf (1.2, 1.3) |
| Settings-level resolver/toolchain SPI returning a URL | emerging (stable for JDKs since 7.6; Kotlin Node new) | 1.1, 1.6 |
| Config-cache compatibility as release criterion, default in Gradle 10 | trending | configuration_cache.md; Spotless/node changelogs |
| Isolated Projects readiness | emerging (incubating 9.7) | isolated_projects.html; Spotless partial |
| Version via DSL string without digest pin | established | all rows |
| Hash verification of tool download | thin (Dagger only among sampled; Gradle JDKs none) | 1.1, 1.9 |
| Project-dir tool extraction (`.gradle/nodejs`) | declining (Kotlin moved to a shared dir via toolchain service) | 1.4, 1.6 |
| General tool-manager plugins for Gradle | not observed | 1.10 |

## negative:

- No Gradle plugin for mise/asdf/devbox/Nix/Hermit/aqua exists in search results. Absence evidence is search-level only.
- Gradle docs do not state checksum verification for toolchain downloads, and source confirms none. Do not assume the resolver SPI can carry a digest: "currently holds only a download URL".
- Official docs for protobuf, buf, download-task, detekt, GraalVM tools are silent on config-cache and build-cache support; the only statements are source annotations or changelogs.
- node-gradle-plugin: latest tagged release 7.1.0 is 2024-09-27 `[OLD]`; fails under `PREFER_SETTINGS` repository mode.
- Kotlin/Native download mechanics are only supported by forum threads and one source file; docs pages fetched were empty or unrelated. Kotlin `downloadFromMaven` and similar properties could not be confirmed.
- Pulumi Java has no CLI install path while other Pulumi SDKs do. Pulumi/Selenium/Playwright pages give no checksum verification detail.
- AGP provisioning is machine-level (licences, `ANDROID_HOME`), not a declared build input; docs fetched contain no checksum or build-cache statement.
- Gradle's page for `Action`/closure decoration (custom_gradle_types) could not be read; Kotlin DSL page says accessors do not exist for `apply(plugin=)` or script plugins.
- TestKit docs do not document config-cache testing; cross-version matrix practice for Gradle 8.x/9.x was not found in a primary source here. Plugin portal vs Central details beyond the Gradle page: see sibling file.
- Dependency-verification doc URL (`dependency_verification.html`) now returns "Page Not Found" in markdown form; content moved under `securing_dependencies`. Whether verification covers classified `@exe` artifacts is therefore not quoted from a primary page (it applies to resolved artifacts generally per that page's checksum text).

## leads:

- Read `ExecutableLocator`/`GenerateProtoTask` history for why released artifacts are not hashed (issue/PR archaeology).
- Check Gradle `ProviderFactory.exec`/`ValueSource` practice in one real plugin that probes a tool version at configuration time.
- Inspect IntelliJ Platform Gradle Plugin (downloads IDEs/tools via Gradle repositories) as another dependency-cache-based provisioner.
- Look at Develocity/remote-cache users' reports of absolute-path misses for exec-based tasks (Spotless `pathToExe`, buf RELATIVE exe).
- Survey Kotlin and Groovy ergonomics of Gradle's own managed `Property`/`Action` types and of AWS-style `Consumer<Builder>` overloads in plain JVM SDKs.
- Verify Kotlin Node toolchain service (ecosystem plugin) stability status and its checksum behaviour in `JetBrains/kotlin` source.
- Check Maven Central + Plugin Portal dual-publish setup and plugin-marker handling in buf and protobuf (release workflows).

## Sources

| Source | Type | Date | Relevance |
|---|---|---|---|
| https://docs.gradle.org/current/userguide/toolchains.html | Docs | current (9.9.4) | toolchains, auto-provisioning |
| https://docs.gradle.org/current/userguide/toolchain_plugins.html | Docs | current | resolver SPI |
| https://github.com/gradle/gradle (DefaultJdkCacheDirectory, SecureFileDownloader) | Source | trunk | locks, no checksum |
| https://github.com/gradle/foojay-toolchains | Repo | current | foojay resolver |
| https://github.com/google/protobuf-gradle-plugin | Repo/source | v0.10.1, 2026-11 | protoc locator, inputs |
| https://github.com/bufbuild/buf-gradle-plugin | Repo/source | v0.11.2, 2026-10 | buf locator, inputs |
| https://github.com/node-gradle/gradle-node-plugin | Repo/source | 7.1.0 `[OLD]` | Ivy repo, setup task |
| https://github.com/michel-kraemer/gradle-download-task | Repo/source | 5.7.0, 2026-02 | download/verify task |
| https://github.com/JetBrains/kotlin (DependencyProcessor.kt) | Source | master | konan locks |
| https://kotlinlang.org/api/kotlin-gradle-plugin/.../-node-js-toolchain-management-dsl/ | Docs | current | Kotlin Node toolchain |
| https://developer.android.com/studio/projects/install-ndk ; /build/optimize-your-build | Docs | current | AGP NDK/CMake, config cache |
| https://github.com/diffplug/spotless | Repo/docs | current | Spotless tools, config cache history |
| https://detekt.dev/docs/gettingstarted/gradle | Docs | current | detekt |
| https://graalvm.github.io/native-build-tools/latest/gradle-plugin.html | Docs | current | toolchain detection |
| https://github.com/SeleniumHQ/selenium ; https://www.selenium.dev/documentation/selenium_manager/ | Source/docs | current | Selenium Manager |
| https://github.com/microsoft/playwright-java ; https://playwright.dev/java/docs/browsers | Source/docs | current | driver bundle, browsers |
| https://github.com/dagger/dagger/tree/main/sdk/java | Source | main | CLI download, checksum |
| https://github.com/pulumi/pulumi-java | Source | main | Automation API CLI discovery |
| https://github.com/GoogleContainerTools/jib ; https://github.com/testcontainers/testcontainers-java | Source | main | docker CLI/API use |
| https://docs.gradle.org/current/userguide/configuration_cache_requirements.html ; configuration_cache.md ; build_cache.md ; build_services.html ; worker_api.html ; isolated_projects.html ; kotlin_dsl.html ; test_kit.html ; publishing_gradle_plugins.html ; dependency_caching.html ; securing_dependencies.md ; securing_build_tool.md ; caching_java_projects.html | Docs | current (9.9.4) | platform constraints |
| https://kotlinlang.org/docs/java-interop.html | Docs | current | nullability, SAM |
| https://github.com/bazelbuild/rules_jvm_external/blob/master/MODULE.bazel | Source | master | sha256-pinned fetch |
| https://slack-chats.kotlinlang.org/ threads (konan, Node) | Forum | undated | weak evidence |
