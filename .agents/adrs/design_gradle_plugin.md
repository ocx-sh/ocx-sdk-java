# Design: The sh.ocx Gradle plugin

- **Date:** 2026-12-18
- **Status:** Accepted
- **Related:** [adr_0003_gradle_plugin.md](adr_0003_gradle_plugin.md) (the decision, contracts C-301 to C-325),
  [adr_0001_generated_java_layer.md](adr_0001_generated_java_layer.md) (the generated library types this plugin calls)

This is the working specification for the module `:ocx-gradle-plugin`, plugin id `sh.ocx`, package `sh.ocx.gradle`,
written in Java with `--release 17`. Anchors `C-3xx` point to the ADR's contracts. Snippets are shape sketches,
not implementation.

Contents: [1 Module and packages](#1-module-and-packages) · [2 Public API](#2-public-api) ·
[3 The build in both DSLs](#3-the-build-in-both-dsls) · [4 One custom task in three languages](#4-one-custom-task-in-three-languages) ·
[5 Feature to ocx command](#5-feature-to-ocx-command) · [6 Task properties and annotations](#6-task-properties-and-annotations) ·
[7 Setting classes](#7-setting-classes) · [8 Configuration cache and isolated projects](#8-configuration-cache-and-isolated-projects) ·
[9 Concurrency model](#9-concurrency-model) · [10 Failure mapping](#10-failure-mapping) ·
[11 Gradle and JDK matrix](#11-gradle-and-jdk-matrix) · [12 TestKit tests](#12-testkit-tests) ·
[13 Required of the library](#13-required-of-the-library) · [14 Named violations and upstream asks](#14-named-violations-and-upstream-asks)

## 1 Module and packages

| Item | Value |
|---|---|
| Module | `:ocx-gradle-plugin`, `java-gradle-plugin`, one `gradlePlugin { plugins { create("ocx") { id = "sh.ocx"; implementationClass = "sh.ocx.gradle.OcxPlugin" } } }` |
| Bytecode | `--release 17`; Gradle module metadata publishes `org.gradle.jvm.version=17`, so an older daemon is refused at plugin resolution (C-303) |
| Compile API | the Gradle API of the wrapper (9.9.4); the 8.14.9 TestKit leg is the only guard against a newer call (conflict C-23 of the lore checklist) |
| Library | `api("sh.ocx:ocx-sdk")` at the plugin's own version, not shaded; `EnvName` and `PublicEnv` appear in the DSL (GRADLE-DEP-01) |
| Runtime dependencies | none besides the library (SDK-IDIOM-01) |
| Public package | `sh.ocx.gradle`, `@NullMarked` |
| Internal package | `sh.ocx.gradle.internal`, `@NullMarked`; excluded from japicmp |

Gradle supported: 8.14.9 to 9.x. Daemon JVM: 17 or newer. Floor reasons: `ProjectLayout.getSettingsDirectory()` is
since 8.13 ([javadoc](https://docs.gradle.org/current/javadoc/org/gradle/api/file/ProjectLayout.html)); the mandate
asks for the newest 8.x line (`.agents/discussions/java-sdk-bootstrap.md:238-239`); `@ServiceReference` (8.0) and
Kotlin DSL property assignment (8.2) predate it. Gradle 8.14 itself runs on Java 8 to 24
([compatibility](https://docs.gradle.org/current/userguide/compatibility.html)), so the docs state the Java 17
daemon requirement on the first page. A check inside `apply()` cannot help, because a Java 11 daemon fails to load
the `OcxPlugin` class before `apply()` runs. The floor has a documented end: "As soon as Gradle 10.0.0 ships, no
security or bug fixes will be made on any release of Gradle 8"
([upgrading to 9](https://docs.gradle.org/current/userguide/upgrading_major_version_9.html)). The first plugin
release after Gradle 10.0.0 GA drops the 8.x legs and raises the floor (a major release, section 8), after the
floor reasons (`layout.settingsDirectory`, Groovy 3 fixtures) are re-run.

## 2 Public API

### 2.1 Plugin

```java
package sh.ocx.gradle;

/** Applies the ocx extension, the shared service and four lifecycle tasks. Starts no process. */
public abstract class OcxPlugin implements Plugin<Project> {
    @Override public void apply(Project project);
}
```

`apply` does exactly this, all lazy (C-301):

1. `project.getExtensions().create("ocx", OcxExtension.class)` with conventions only.
2. Classloader guard: when `gradle.sharedServices.registrations.findByName(OcxService.NAME)` exists and its
   `getParameters()` is not an instance of this classloader's `OcxService.Parameters`, fail with "sh.ocx is loaded by
   more than one classloader. Declare it once in the root project: plugins { id("sh.ocx") version "…" }" (C-302, S-303).
3. `project.getGradle().getSharedServices().registerIfAbsent(OcxService.NAME, OcxService.class, spec -> spec.parameters(p -> ...))`
   with parameters set inline and never mutated (GRADLE-PLUG-26), read only from build-wide sources: the Gradle
   properties `sh.ocx.binary` and `sh.ocx.download` through `providers.gradleProperty`, `gradle.startParameter.isOffline()`,
   and `gradle.gradleUserHomeDir` for the download cache (C-302).
4. Only when `project.getPath().equals(":")`: `tasks.register` of `ocxVerify`, `ocxLock`, `ocxPull`, `ocxProvision`
   (internal types, addressed by name), as Gradle registers `wrapper` in the root project only. Every `OcxExec` of
   the root project `mustRunAfter` `ocxLock` and `ocxPull`. Other projects get no lifecycle task, so `check` runs
   `lock --check` once and `./gradlew ocxLock` relocks once.
5. Root only, `pluginManager.withPlugin("lifecycle-base", ...)`: `check` depends on `ocxVerify` (C-320).

It never reads `ocx.toml` or `ocx.lock`, checks no file, starts no process, downloads nothing, registers no task per
tool and touches no `OCX_HOME`. The lifecycle tasks handle the `projectFile` of the root extension only. A subproject
whose `projectFile` names another `ocx.toml`, and a launcher that sets its own `projectFile`, have no lifecycle task;
their author runs `ocx lock` there. Tool tasks outside the root project are not ordered after `:ocxLock`: reaching
another project's tasks breaks isolated projects (GRADLE-PLUG-27), so the docs say to run `./gradlew ocxLock` on
its own (ADR Risks).

### 2.2 Extension

```java
public abstract class OcxExtension {
    /** Convention: layout.settingsDirectory.file("ocx.toml"). Passed as --project; ocx.lock is always its sibling. */
    public abstract RegularFileProperty getProjectFile();
    /** Convention: empty, which means ocx's default group ([tools]). */
    public abstract ListProperty<String> getGroups();
    /** Convention: false. True drops os.name and os.arch from every launcher key (C-304). */
    public abstract Property<Boolean> getHostIndependent();

    public abstract OcxSession getSession();
    public void session(Action<? super OcxSession> action);

    /** Project mode: the named bindings of ocx.toml, composed together, in the extension's groups. */
    public Provider<OcxLauncher> launcherFor(String... bindings);
    /** Project mode with per-launcher groups. */
    public Provider<OcxLauncher> launcherFor(Action<? super OcxToolSpec> action);
    /** Ad-hoc mode: one identifier pinned by digest; checked by shape in this call, before the provider exists (C-306). */
    public Provider<OcxLauncher> launcherForPackage(String identifier);

    /** Configuration-time run, backed by one ValueSource per part read (C-318). */
    public OcxCapture capture(Action<? super OcxCaptureSpec> action);
    /** Configuration-time ocx env --pinned report, backed by a ValueSource (C-319). */
    public Provider<OcxEnvironment> environment(Provider<OcxLauncher> launcher);
}

public interface OcxToolSpec {
    ListProperty<String> getBindings();     // required, at least one
    RegularFileProperty getProjectFile();   // convention: the extension's projectFile; ocx.lock is its sibling
    ListProperty<String> getGroups();       // convention: the extension's groups
    Property<Boolean> getHostIndependent(); // convention: the extension's value
}

public interface OcxSession {
    /** Values pass to ocx unparsed. Refuses a secret name and the names the plugin owns (C-316). */
    void put(EnvName name, String value);
    void put(EnvName name, Provider<String> value);
}
```

`OcxToolSpec.projectFile` is read when the launcher is read, like the other conventions, so one project can mix files:
`launcherFor("jq")` uses the extension's file and `launcherFor { projectFile = ... }` its own. The launcher carries its
file, so `--project`, the two declaration files of the key and the displayed name all follow it. The build service
holds no project file: every call passes one. A package launcher has none. The change adds one member to an interface
that only Gradle implements, so a caller does not break; the baseline of the first release carries it from the start.

The two `launcherFor` overloads differ by `String...` against an `Action`, not by two functional types, so Kotlin
and Groovy resolve both. The two `put` overloads differ by `String` against `Provider`. `EnvName` and `PublicEnv`
are the generated library types (`sh.ocx.sdk`, ADR 0001 C-123).

Refused session names: every name whose generated `isSecret()` is true (`ocx` reads secrets from the inherited
environment instead), `OCX_BINARY_PIN` (owned by the library), `OCX_PROJECT` and `OCX_NO_PROJECT` (owned by
`projectFile`). The plugin removes `OCX_PROJECT` and `OCX_NO_PROJECT` from the environment of every `ocx` it starts,
through the library's `withoutEnv`.

### 2.3 Launcher

```java
/**
 * A tool as a task input, the counterpart of JavaLauncher. Obtain one from OcxExtension; do not implement.
 * The implementation is an immutable, Serializable final class in sh.ocx.gradle.internal.
 */
public interface OcxLauncher {
    @Input String getMode();                                   // "project" or "package"
    @Input List<String> getBindings();                         // empty in package mode
    @Input List<String> getGroups();                           // empty means ocx's default group
    @Input @Optional @Nullable String getIdentifier();         // package mode only, digest-pinned
    @InputFiles @PathSensitive(PathSensitivity.NAME_ONLY) @NormalizeLineEndings
    List<File> getDeclarationFiles();                          // ocx.toml and its sibling ocx.lock; empty in package mode
    @InputFiles @PathSensitive(PathSensitivity.NONE)
    List<File> getPatchSnapshot();                             // the file OCX_PATCH_SNAPSHOT names, or empty
    @Input String getHost();                                   // "<os.name>/<os.arch>", or "" when host-independent
    @Input Map<String, String> getSettings();                  // result-class OCX_* values, section 7
    @Internal @Nullable String getDefaultExecutable();         // the binding name when exactly one; else null
    @Internal Map<String, String> getTransportSettings();      // session values of transport class
    @Internal @Nullable File getProjectFile();                 // absolute, never a key
    @Internal String getDisplayName();                         // "jq (ocx.toml, group default)"
}
```

`getDeclarationFiles()` uses `@InputFiles` over `List<File>`, not `@InputFile`, so a missing `ocx.lock` reaches
`ocx` and comes back as `lock_missing` with its hint instead of a Gradle validation error. `NAME_ONLY` keeps the
key relocatable; `@NormalizeLineEndings` (since 7.2) removes the CRLF miss of a Windows checkout. The lock is
`<projectFile dir>/ocx.lock`, because `ocx` has no lock-path option (`cli.json` root args: only `--project`) and
writes and reads the lock beside the project file.

`LauncherImpl` also holds the project directory of the extension that created it, through `LauncherImpl#getProjectDir`
(`@Internal`, declared on the internal `OcxLauncherView`, not on the public interface). It is no task input and no
part of the key, so the key stays relocatable. It is a serialized field, so the configuration cache entry keeps it.
`OcxServiceState.exec` seeds the spec's working directory from it. `DefaultExecSpec` has no default of its own: a
spec without a working directory throws an `IllegalStateException` that names `workingDir`, and the daemon's
`user.dir` is never used. `OcxExec` keeps its own convention, the project directory of the task.
`ExecRunner.buffered`, which `ocx.capture` and `CaptureValueSource` use, runs the child in the same directory, so a
relative file argument of a capture resolves against the project directory wherever Gradle started. The launcher is a
parameter of the value source, so the directory is part of the parameters and of the configuration cache entry, which
already holds absolute paths. The directory stays out of the build
cache key and the task inputs. The other children are `ocx` calls that name the project file by an absolute
`--project` and take no relative argument (`EnvironmentValueSource`, `OcxServiceState.environment`, the lifecycle
tasks, the provision task), so the directory of the daemon does not reach them.

`getHost()` is the raw `os.name` and `os.arch` through `providers.systemProperty`, with no mapping to an `ocx`
platform (SDK-WRAP-01). The lock lists one digest per platform and the host runs its own leaf, so equal lock bytes
run different binaries on Linux and Windows, or on amd64 and arm64; jq on Windows writes CRLF unless given `-b`.
Raw strings split some entries that could be shared (`Windows 10` against `Windows 11`): a miss, never a wrong hit.
An author whose tool output is host-independent sets `hostIndependent = true`.

`getPatchSnapshot()` keys the content of the frozen patch snapshot, never its path string, which is absolute. A
`patches.snapshot.json` beside the lock is not keyed on its own: `ocx` reads it only when `OCX_PATCH_SNAPSHOT` names
it (`../ocx/website/src/content/docs/publishing/maintain-patches.mdx:211,236`).

The `Provider<OcxLauncher>` that `launcherFor` returns is built from declared providers only: the project file, the
groups, the host through `providers.systemProperty`, and the session values. Named static classes do the mapping, with
no lambdas. Gradle resolves a nested launcher while it configures the build and stores its value, so the value holds no
ambient `OCX_*` variable. The ambient part of the key is read each time Gradle calls a getter, and the three getters differ in when Gradle
calls them. `getSettings()` reads the whole process environment, lays the session values over it and keeps the result
classes of section 7. Gradle calls it only when it fingerprints a task, so no configuration input is recorded. A build
script that reads it while the build is configured makes Gradle record every environment variable as a configuration
input, and so store the values, secrets included. Gradle itself calls `getPatchSnapshot()` while it builds the task
graph, because it is a file input and Gradle unpacks the value to find build dependencies. It therefore reads the one
name `OCX_PATCH_SNAPSHOT` with `System.getenv(name)`, lays the session value over it, and never lists the
environment. Gradle records that one variable, a path, as a configuration input. A change of it configures the build
again; that is the price of a file input that reads the environment. `getTransportSettings()` reads no environment:
it holds the session values of the transport class, and the child inherits the ambient transport values when it
starts. The ambient names of `getSettings()` are classified before they enter the map: a Result name the manifest
lists keeps its plain value, and an ambient `OCX_*` name that the generated `PublicEnv` manifest does not list maps to
`sha256:` plus the hex SHA-256 of its value, never the value. An unknown name still changes the key, and its value
never reaches the execution history. Ambient secrets and ambient transport settings never enter a task input, the
build cache key or the configuration cache entry. Session values are declared in the build script: every non-secret
session value, transport values included, is stored in the configuration cache entry and is part of the launcher's
equality, so a credential never belongs in a non-secret name. Both 8.14.9 and 9.9.4 call `getPatchSnapshot()` from the task graph and the other two only at execution. Every
task that nests a launcher, a custom task included, reruns on a change of a result class while the configuration cache
entry stays, and a change of any other variable, a secret included, changes neither the entry nor the task. The launcher
is its own ambient-free view. S-312 proves this on 8.14.9 and 9.9.4, and `ConfigurationCacheTest` proves that a
variable the plugin does not read is in no file of the entry.

### 2.4 The exec-style task

```java
@DisableCachingByDefault(because = "declare the tool's inputs and outputs, then opt in with outputs.cacheIf")
public abstract class OcxExec extends DefaultTask {
    @Nested public abstract Property<OcxLauncher> getLauncher();
    @Input public abstract Property<String> getExecutable();          // convention: launcher.defaultExecutable
    @Input public abstract ListProperty<String> getArgs();
    public OcxExec args(Object... args);                              // String.valueOf, File to path
    public OcxExec args(Iterable<?> args);
    @Nested public abstract ListProperty<CommandLineArgumentProvider> getArgumentProviders();
    @Input public abstract MapProperty<String, String> getEnvironment();
    public OcxExec environment(String name, Object value);
    @Input public abstract SetProperty<String> getPassEnvironment();  // names only; values untracked
    public OcxExec passEnvironment(String... names);
    @Internal public abstract DirectoryProperty getWorkingDir();       // convention: project directory
    @InputFile @Optional @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getStandardInputFile();        // unset: stdin is empty
    @OutputFile @Optional public abstract RegularFileProperty getStandardOutputFile();
    @OutputFile @Optional public abstract RegularFileProperty getErrorOutputFile();
    @Input public abstract Property<Boolean> getIgnoreExitValue();    // convention: false
    @Internal public Provider<OcxExecResult> getExecutionResult();
    @ServiceReference(OcxService.NAME) @Optional
    public abstract Property<OcxService> getOcxService();             // absent: the action fails naming sh.ocx
    @TaskAction protected void exec();
}
```

It extends `DefaultTask`, not `AbstractExecTask`: that type takes an executable path, spawns through
`ExecOperations`, which bypasses the library's spawn table and `.cmd` refusal, and inherits the daemon environment.
Names follow `Exec` so a migration renames the type and swaps `executable` for `launcher`
([Exec DSL](https://docs.gradle.org/current/dsl/org.gradle.api.tasks.Exec.html)). The service property is
`ocxService`, never `ocx`: inside `tasks.register<OcxExec> { }` the task is the innermost receiver in Kotlin and
the delegate in Groovy, so a task property named `ocx` would shadow the project extension in
`launcher = ocx.launcherFor("jq")`. It is `@Optional` because with no registered service a mandatory property fails
validation with a generic message, while an optional one is absent until read
([ServiceReference](https://docs.gradle.org/current/javadoc/org/gradle/api/services/ServiceReference.html)); the
action then fails with "OcxExec needs the sh.ocx plugin. Apply it with pluginManager.apply(\"sh.ocx\")." (C-317).

Environment rules, checked at configuration (C-311): an `environment` or `passEnvironment` name starting with
`OCX_` fails, because `ocx` refuses such a key in `--env`; `PATH` in `environment` fails, because a bare `--env PATH`
replaces the composed `PATH` and drops every package directory (`ocx exec --help`). `passEnvironment("PATH")`
appends the daemon's `PATH` after the composed one as `--env=PATH:list:<separator>=<value>`, where the separator is
`:`, or `;` on Windows, because the default list separator of `ocx` is a space. A tool that runs `sh`, `git` or a
compiler finds it; its value is untracked like every passed value, and it is the one value in argv. On Windows the
plugin always passes `TEMP`, `TMP`, `PATHEXT`, `USERPROFILE` and `ComSpec` by name, untracked, because `--clean`
keeps only `SystemRoot` there. `executable` has no convention when the launcher has several bindings or is a
package launcher, so Gradle's missing-value validation names `executable`.

### 2.5 The action-style API

```java
/**
 * The shared ocx service of a build, and the operations object for custom tasks and workers.
 * Reach it with @ServiceReference(OcxService.NAME). Parameters are set by the plugin only.
 */
public abstract class OcxService implements BuildService<OcxService.Parameters>, AutoCloseable {
    public static final String NAME = "sh.ocx";

    /**
     * Runs a tool through ocx exec or ocx package exec. Thread-safe. Throws OcxToolException or OcxCommandException.
     * The spec's working directory starts as the project directory of the launcher (internal state of `LauncherImpl`,
     * no task input and no part of the key, stored with the configuration cache entry); the daemon directory is
     * never a default. A failure of this call names no task path, because it has none.
     */
    public OcxExecResult exec(OcxLauncher launcher, Action<? super OcxExecSpec> spec);
    /** The ocx env --pinned (or package env) report at execution time. */
    public OcxEnvironment environment(OcxLauncher launcher);
    @Override public void close();                                    // cancels every running child

    /** Internal: set by OcxPlugin; not for callers. */
    public interface Parameters extends BuildServiceParameters {
        Property<String> getBinary();          // sh.ocx.binary
        Property<Boolean> getDownload();       // sh.ocx.download
        Property<Boolean> getOffline();        // gradle --offline
        DirectoryProperty getCacheDirectory(); // <gradleUserHome>/caches/sh.ocx
    }
}

public interface OcxExecSpec {
    String getExecutable();                     void setExecutable(String executable);
    List<String> getArgs();                     OcxExecSpec args(Object... args);   OcxExecSpec args(Iterable<?> args);
    Map<String, String> getEnvironment();       OcxExecSpec environment(String name, Object value);
    Set<String> getPassEnvironment();           OcxExecSpec passEnvironment(String... names);
    File getWorkingDir();                       void setWorkingDir(File dir);
    InputStream getStandardInput();             void setStandardInput(InputStream in);     // default: empty
    OutputStream getStandardOutput();           void setStandardOutput(OutputStream out);  // default: task logger
    OutputStream getErrorOutput();              void setErrorOutput(OutputStream err);
    boolean isIgnoreExitValue();                void setIgnoreExitValue(boolean ignore);
}

public interface OcxExecResult extends Serializable {
    int getExitValue();
    OcxExecResult assertNormalExitValue();      // throws OcxToolException on non-zero
}
```

`OcxExecSpec` uses plain setters, as `ExecSpec` does; Kotlin reads them as properties, Groovy as properties. Its
environment rules are those of `OcxExec`.
`exec` takes the launcher as a separate required argument (SDK-API-01: required arguments are not setters). The
service class is public because `@ServiceReference` needs the registered type; its state lives in
`sh.ocx.gradle.internal.OcxServiceState`, and `Parameters` is documented internal. Workers receive
`Property<OcxService>` and `Property<OcxLauncher>` in their parameters and must use `noIsolation()`, because a
service cannot cross classloader or process isolation
([build services](https://docs.gradle.org/current/userguide/build_services.html)).

### 2.6 Configuration-time values

```java
public interface OcxCaptureSpec {
    Property<OcxLauncher> getLauncher();       // required
    Property<String> getExecutable();          // convention: launcher.defaultExecutable
    ListProperty<String> getArgs();
    MapProperty<String, String> getEnvironment();
    SetProperty<String> getPassEnvironment();
    Property<Boolean> getIgnoreExitValue();    // convention: false
}

/** Shaped like Gradle's ExecOutput. Each part is its own ValueSource, so only the parts read are fingerprinted. */
public interface OcxCapture {
    Content getStandardOutput();
    Content getStandardError();
    Provider<OcxExecResult> getResult();
    interface Content {
        Provider<String> getAsText();          // UTF-8
        Provider<byte[]> getAsBytes();         // a fresh copy mapped from the content-equal value
    }
}

/** Plugin-owned, Serializable copy of the EnvVars report; no path is computed, nothing is merged. */
public interface OcxEnvironment extends Serializable {
    List<Entry> getEntries();                  // the report's items[], in report order
    List<String> getBinaries();                // names only
    List<String> getEntrypoints();             // names only
    interface Entry extends Serializable {
        String getKey(); String getValue(); String getKind(); @Nullable String getSeparator();
        @Nullable String getPackage();         // absent for project [env] and --env rows
    }
}
```

The name `capture` avoids `exec`, because `providers.exec` that compiles and never runs is the most reported Gradle 9
migration confusion (`.agents/research/research_gradle_plugin_community_reports.md:40`). `OcxEnvironment` copies the
library's `EnvVars` into plugin types because a `ValueSource` result is stored in the configuration cache and the
generated types are not `Serializable`. The report's `integrations[]` is not copied in this release; adding it is
additive. `package` is optional on the wire (`reports.json` `$defs.EnvEntry.package`: "absent for project `[env]`
and `--env` rows").

Value equality. Gradle compares a recomputed `ValueSource` result with the stored one by `equals`
(`ConfigurationCacheFingerprintChecker.kt`, Gradle master, read for the fact only). So every result type is an
immutable final class or record in `sh.ocx.gradle.internal` with content-based `equals` and `hashCode`, nested
`Entry` lists included: `CapturedBytes` (compares by `Arrays.equals`), `ExecResultValue`, `EnvironmentValue`. No
raw `byte[]` is a result; `getAsBytes()` maps a copy out of `CapturedBytes`. `ApiShapeTest` asserts each result type
overrides `equals`.

Internal value sources, in `sh.ocx.gradle.internal`:

| Type | Parameters | `obtain()` runs and returns |
|---|---|---|
| `CaptureValueSource` | binary source, offline, launcher view, executable, args, environment, pass names, ignore flag, part (`STDOUT`, `STDERR`, `RESULT`) | adopt-only discovery, handshake, `exec` or `package exec`, buffered (`Raw`); only the one part |
| `EnvironmentValueSource` | binary source, offline, launcher view | adopt-only discovery, handshake, `env --pinned` or `package env`; `EnvironmentValue` |

One part per value source means a stderr line that varies (a warning, a timing) never invalidates a build that
reads only stdout. A build that reads two parts runs the tool twice per build. The launcher view is the launcher
value itself (section 2.3); `capture` and `environment` read it while the build is configured, and refuse only a
launcher provider the plugin did not create ("pass a launcher of ocx.launcherFor(...)").
`ConfigTime` gets the `ObjectFactory` and the `ProviderFactory` from `LauncherFactory.of(extension)`, which the
extension creates in its constructor. The view carries
no ambient `OCX_*`, so a rotating `OCX_AUTH_*_TOKEN` or a changed `OCX_LOG_LEVEL` neither invalidates the
configuration cache nor enters its fingerprint; `obtain()` inherits the ambient `OCX_*` at spawn, and its output is
the fingerprint, so nothing that shapes the output goes untracked.

Neither reads `OcxService` (GRADLE-PLUG-08: a `BuildServiceProvider` cannot drive a `ValueSource`), and neither
downloads or hashes (GRADLE-PLUG-23, -24). Adopt-only means: `sh.ocx.binary`, `OCX_BINARY_PIN`, `PATH`, then a
binary an earlier `ocxProvision` placed in the cache directory, taken by version directory without re-hashing.

### 2.7 Exceptions

```java
/** The tool ran and exited non-zero. */
public class OcxToolException extends GradleException {
    public int getExitValue();
    public String getExecutable();
    public String getToolDisplayName();
}

/** ocx itself failed, or no usable ocx was found. The library exception is the cause. */
public class OcxCommandException extends GradleException {
    public @Nullable String getCommand();      // "exec", "lock", null for a setup failure
    public int getExitCode();                  // -1 for a setup failure
    public @Nullable String getDetail();       // the slug; absent allowed
    public @Nullable String getCategory();
    public boolean isRetryable();
}
```

Both are `Serializable` (worker failures cross a thread boundary), carry only data getters, and keep the library's
`OcxException` as `getCause()`.

### 2.8 Internal types

| Type | Role |
|---|---|
| `OcxServiceState` | lazy client, handshake, live `CancelToken`, built once per build on first use |
| `LauncherImpl` | the `OcxLauncher` value |
| `LauncherFactory` | builds launchers from the extension; the shape check of C-306; named transformers; hands the object and provider factories to `ConfigTime` |
| `CapturedBytes`, `ExecResultValue`, `EnvironmentValue` | content-equal value-source results |
| `SettingClasses` | the transport table of section 7, keyed by generated `EnvName` constants |
| `ExecRunner` | argv assembly (C-310), environment (C-311), classification (C-312), shared by `OcxExec`, `OcxService` and `CaptureValueSource` |
| `HintTable` | slug to hint, then exit category to hint (C-323) |
| `OcxVerifyTask`, `OcxLockTask`, `OcxPullTask`, `OcxProvisionTask` | lifecycle tasks, addressed by name |
| `CaptureValueSource`, `EnvironmentValueSource` | section 2.6 |

## 3 The build in both DSLs

### 3.1 Apply and binary source

Gradle imports no `sh.ocx.gradle` class into a build script, so every snippet below that names a plugin type
imports it. Each snippet is a TestKit fixture verbatim (S-305).

Kotlin, root `build.gradle.kts`:

```kotlin
plugins { id("sh.ocx") version "0.1.0" }
```

Groovy, root `build.gradle`:

```groovy
plugins { id 'sh.ocx' version '0.1.0' }
```

Build-wide, in the root `gradle.properties`, the user's `gradle.properties` or on `-P` (same in both DSLs):

```properties
# Optional: the ocx binary to run; else OCX_BINARY_PIN, else PATH.
sh.ocx.binary=/opt/ocx/bin/ocx
# Optional: allow the task ocxProvision to download ocx.
sh.ocx.download=true
```

The download honours `OCX_INSTALL_VERSION`, `OCX_INSTALL_DIST_URL`, `OCX_INSTALL_MIRROR_URL` and
`OCX_INSTALL_CA_BUNDLE` from the environment, read by the library's provision code at execution (SDK-PROV-01).
It goes through the JVM proxy settings Gradle documents (`systemProp.https.proxyHost`, `…proxyPort`, `…proxyUser`,
`…proxyPassword` in `gradle.properties`, [networking](https://docs.gradle.org/current/userguide/networking.html)).
Behind a corporate proxy or mirror, the supported route is a pre-installed `ocx` named by `sh.ocx.binary`.
In a multi-project build, apply the plugin with its version in the root project (the line above), and without a
version in subprojects, so every project loads one `OcxService` class and the root holds the lifecycle tasks. A
version in each subproject fails configuration (S-303).

### 3.2 Project mode

Kotlin:

```kotlin
ocx {
    // A group of ocx.toml, as in [group.codegen.tools]. Unset, ocx uses the top-level [tools].
    // A named group does not add [tools]: list "default" too to keep them.
    groups = listOf("codegen")
    // projectFile defaults to the settings directory; ocx.lock is its sibling
}
val jq = ocx.launcherFor("jq")
val web = ocx.launcherFor {
    bindings = listOf("node", "pnpm")     // composed together, as `ocx exec node pnpm --`
    groups = listOf("web")
}
```

Groovy:

```groovy
ocx {
    // A group of ocx.toml, as in [group.codegen.tools]. Unset, ocx uses the top-level [tools].
    // A named group does not add [tools]: list "default" too to keep them.
    groups = ['codegen']
}
def jq = ocx.launcherFor('jq')
def web = ocx.launcherFor {
    bindings = ['node', 'pnpm']
    groups = ['web']
}
```

### 3.2a A project file per project or per launcher

Kotlin, snippet `project-file` (a subproject or the root project sets the file of its extension) and snippet
`launcher-project-file` (one launcher sets its own):

```kotlin
ocx {
    // ocx.lock must sit beside this file
    projectFile = layout.projectDirectory.file("tools/ocx.toml")
}
val runner = ocx.launcherFor("task")
```

```kotlin
val jq = ocx.launcherFor("jq")            // reads ocx.toml of the settings directory
val runner = ocx.launcherFor {
    bindings = listOf("task")
    // ocx.lock must sit beside this file
    projectFile = layout.projectDirectory.file("tools/ocx.toml")
}
```

The Groovy twins differ by quotes and `def`. The plugin never walks up from a directory: `--project` is always
passed. `ocx lock` for each extra file is the author's step, because the lifecycle tasks keep to the root file.

### 3.3 Ad-hoc package pinned by digest

Kotlin:

```kotlin
val shellcheck = ocx.launcherForPackage(
    "ocx.sh/koalaman/shellcheck:0.10.0@sha256:<64 hex>")
```

Groovy:

```groovy
def shellcheck = ocx.launcherForPackage(
    'ocx.sh/koalaman/shellcheck:0.10.0@sha256:<64 hex>')
```

A package launcher has no default executable; the task sets `executable`. A platform-manifest digest serves one
platform. An image-index digest serves every platform but `ocx` warns it may be reclaimed after a republish
(`../ocx/website/src/content/docs/explanation/dependencies.mdx:33-42`), so the docs steer multi-OS builds to
project mode.

### 3.4 Session settings

Kotlin:

```kotlin
import sh.ocx.sdk.PublicEnv

ocx {
    session {
        put(PublicEnv.OCX_MIRRORS, providers.environmentVariable("CORP_OCX_MIRRORS"))
        put(PublicEnv.OCX_PATCHES, """{"registry": "patches.example.com/rules"}""")
    }
}
```

Groovy:

```groovy
import sh.ocx.sdk.PublicEnv

ocx {
    session {
        put(PublicEnv.OCX_MIRRORS, providers.environmentVariable('CORP_OCX_MIRRORS'))
        put(PublicEnv.OCX_PATCHES, '{"registry": "patches.example.com/rules"}')
    }
}
```

Offline: Gradle `--offline` becomes `ocx --offline` on every call, and cannot be cleared from the DSL;
`put(PublicEnv.OCX_OFFLINE, "1")` adds it without Gradle offline. Frozen is the session setting `OCX_FROZEN`; under a
lock and a digest-pinned identifier it changes nothing for `exec`, so it has no dedicated knob.
`--refresh-dependencies` maps to nothing, because a digest never changes content.

### 3.5 Exec-style task

Kotlin:

```kotlin
import sh.ocx.gradle.OcxExec

tasks.register<OcxExec>("pretty") {
    launcher = ocx.launcherFor("jq")
    args("-S", ".")
    standardInputFile = layout.projectDirectory.file("src/data.json")
    standardOutputFile = layout.buildDirectory.file("pretty.json")
    outputs.cacheIf { true }
}
```

A second task with an ad-hoc package and extra arguments:

```kotlin
import sh.ocx.gradle.OcxExec

tasks.register<OcxExec>("lintScripts") {
    launcher = ocx.launcherForPackage("ocx.sh/koalaman/shellcheck:0.10.0@sha256:<64 hex>")
    executable = "shellcheck"
    argumentProviders.add(ScriptFiles(fileTree("scripts") { include("**/*.sh") }))
    passEnvironment("HOME", "PATH")       // PATH appends the system PATH after the package directories
    standardOutputFile = layout.buildDirectory.file("reports/shellcheck.txt")
}
```

Groovy:

```groovy
import sh.ocx.gradle.OcxExec

tasks.register('pretty', OcxExec) {
    launcher = ocx.launcherFor('jq')
    args '-S', '.'
    standardInputFile = layout.projectDirectory.file('src/data.json')
    standardOutputFile = layout.buildDirectory.file('pretty.json')
    outputs.cacheIf { true }
}
```

`ScriptFiles` is the author's `CommandLineArgumentProvider` with `@InputFiles @PathSensitive(RELATIVE)`, the
relocatable way to pass files as arguments. A data file goes in through `standardInputFile` or an argument
provider, never as a literal path in `args`, which Gradle would not track.

### 3.6 Host-independent output (opt-out of the host key)

Every launcher keys on the host's `os.name` and `os.arch` (section 2.3). An author who knows the tool's output does
not depend on the host shares entries across hosts:

```kotlin
val jq = ocx.launcherFor {
    bindings = listOf("jq")
    hostIndependent = true                // Linux entries then serve Windows: only when the bytes match
}
```

```groovy
def jq = ocx.launcherFor {
    bindings = ['jq']
    hostIndependent = true
}
```

### 3.6a Cacheable tool tasks and patches

Patch companions and managed configuration resolve live from rolling tags and are in no key
(`ocx exec --help`, `--frozen`: "patch companions and managed configuration still resolve live"). A build that caches
tool tasks runs `ocx patch freeze` and sets `OCX_PATCH_SNAPSHOT` to the written `patches.snapshot.json`, whose
content then keys every launcher (C-304). Without it, a companion that moves can serve a wrong hit (ADR Risks).

### 3.7 Configuration-time capture and environment

Kotlin:

```kotlin
val jqVersion = ocx.capture {
    launcher = ocx.launcherFor("jq")
    args = listOf("--version")
}.standardOutput.asText.map { it.trim() }

version = jqVersion.get()              // read at configuration: runs jq on every build

val jqEnv = ocx.environment(ocx.launcherFor("jq"))
tasks.register("printBinaries") {
    val names = jqEnv.map { it.binaries }
    doLast { println(names.get()) }    // wired, not read at configuration
}
```

Groovy:

```groovy
def jqVersion = ocx.capture {
    launcher = ocx.launcherFor('jq')
    args = ['--version']
}.standardOutput.asText.map { it.trim() }

version = jqVersion.get()              // read at configuration: runs jq on every build

def jqEnv = ocx.environment(ocx.launcherFor('jq'))
tasks.register('printBinaries') {
    def names = jqEnv.map { it.binaries }
    doLast { println names.get() }     // wired, not read at configuration
}
```

### 3.8 Lifecycle tasks

```console
$ ./gradlew ocxLock            # resolve and write ocx.lock; never implicit
$ ./gradlew ocxPull            # warm the store, e.g. before an --offline CI step
$ ./gradlew ocxProvision       # download ocx when sh.ocx.download=true
$ ./gradlew check              # includes ocxVerify (ocx lock --check)
```

## 4 One custom task in three languages

Java, in `build-logic`:

```java
import sh.ocx.gradle.OcxLauncher;
import sh.ocx.gradle.OcxService;

@CacheableTask
public abstract class FormatJson extends DefaultTask {
    @Nested
    public abstract Property<OcxLauncher> getTool();

    @ServiceReference(OcxService.NAME)
    public abstract Property<OcxService> getOcxService();

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getSource();

    @OutputFile
    public abstract RegularFileProperty getTarget();

    @TaskAction
    void format() throws IOException {
        try (OutputStream out = Files.newOutputStream(getTarget().get().getAsFile().toPath())) {
            getOcxService()
                    .get()
                    .exec(
                            getTool().get(),
                            spec -> {
                                spec.args("-S", ".", getSource().get().getAsFile().getPath());
                                spec.setStandardOutput(out);
                            });
        }
    }
}
```

Kotlin, in `build.gradle.kts` or `buildSrc`:

```kotlin
import sh.ocx.gradle.OcxLauncher
import sh.ocx.gradle.OcxService

@CacheableTask
abstract class FormatJson : DefaultTask() {
    @get:Nested abstract val tool: Property<OcxLauncher>
    @get:ServiceReference(OcxService.NAME) abstract val ocxService: Property<OcxService>
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val source: RegularFileProperty
    @get:OutputFile abstract val target: RegularFileProperty

    @TaskAction fun format() = target.get().asFile.outputStream().use { out ->
        ocxService.get().exec(tool.get()) {
            args("-S", ".", source.get().asFile.path)
            standardOutput = out
        }
    }
}
tasks.register<FormatJson>("formatJson") {
    tool = ocx.launcherFor("jq")
    source = layout.projectDirectory.file("src/data.json")
    target = layout.buildDirectory.file("data.json")
}
```

Groovy, in `build.gradle` or `buildSrc`:

```groovy
import sh.ocx.gradle.OcxLauncher
import sh.ocx.gradle.OcxService

@CacheableTask
abstract class FormatJson extends DefaultTask {
    @Nested abstract Property<OcxLauncher> getTool()
    @ServiceReference('sh.ocx') abstract Property<OcxService> getOcxService()
    @InputFile @PathSensitive(PathSensitivity.RELATIVE) abstract RegularFileProperty getSource()
    @OutputFile abstract RegularFileProperty getTarget()

    @TaskAction void format() {
        target.get().asFile.withOutputStream { out ->
            ocxService.get().exec(tool.get()) { spec ->
                spec.args('-S', '.', source.get().asFile.path)
                spec.standardOutput = out
            }
        }
    }
}
tasks.register('formatJson', FormatJson) {
    tool = ocx.launcherFor('jq')
    source = layout.projectDirectory.file('src/data.json')
    target = layout.buildDirectory.file('data.json')
}
```

Worker variant (Java), `noIsolation` only:

```java
public interface FormatParams extends WorkParameters {
    Property<OcxService> getOcxService();
    Property<OcxLauncher> getTool();
    RegularFileProperty getSource();
    RegularFileProperty getTarget();
}
// in the task action:
workerExecutor.noIsolation().submit(FormatAction.class, p -> {
    p.getOcxService().set(getOcxService()); p.getTool().set(getTool());
    p.getSource().set(getSource()); p.getTarget().set(getTarget());
});
```

A third-party plugin or a `build-logic` convention plugin that ships such a task applies `sh.ocx` itself with
`pluginManager.apply("sh.ocx")`, so the service is registered (GRADLE-PLUG-04). The custom tasks name their service
property `ocxService` for the reason of section 2.4.

## 5 Feature to ocx command

All calls carry the globals `--format=json`, `--log-level=warn`, `--color=never`, and `--offline` when Gradle is
offline. Project-mode calls carry `--project=<projectFile>`. Every command and flag below is `stable` in `cli.json`
(probe of the 0.7.0 canary).

| Plugin feature | ocx command | Report or fields used | Contract |
|---|---|---|---|
| Handshake, version refusal | `version` | `VersionData` contract versions (library C-115) | C-315 |
| Project-mode run | `exec --pinned --clean --no-consent --lazy-mode=never [--group=G]... [--env=NAME]... [--env=PATH:list:<separator>=V] <bindings> -- <cmd> <args>` | exit code; on failure the error document: `command`, `exit_code`, `error.kind`, `error.detail`, `error.retryable` | C-310, C-311, C-312 |
| Ad-hoc run | `package exec --clean --lazy-mode=never [--env=NAME]... [--env=PATH:list:<separator>=V] <identifier> -- <cmd> <args>` | same | C-310, C-312 |
| `capture` | the run above, buffered | the one part read: stdout, stderr or exit code | C-318 |
| `environment`, `OcxService.environment` | `env --pinned [--group=G]...` or `package env <identifier>` | `EnvVars`: `items[]` (`key`, `value`, `kind`, `separator`, optional `package`), `binaries[].name`, `entrypoints[].name`, `advisories`; `integrations[]` not copied | C-319 |
| `ocxVerify` | `lock --check` | exit 0, 88 (stale), 78 `lock_missing` | C-320 |
| `ocxLock` | `lock` | `LockReport` (logged at INFO) | C-321 |
| `ocxPull` | `pull --no-consent [--group=G]...` | `WarmedPaths` (logged at INFO; paths never stored) | C-321 |
| `ocxProvision` | none: the library downloads the `ocx` distribution | dist manifest sha256 | C-314 |

Flag reasons: `--pinned` composes digest paths, so a concurrent `ocx update` cannot move a running task, and
overrides an `ocx.toml` `pinned` key; `--clean` starts the tool from only the composed variables plus `SystemRoot` on
Windows; `--no-consent` keeps a build from granting shell activation as a side effect (`ocx exec --help`: consent is
the default); `--lazy-mode=never` overrides an `ocx.toml` lazy key, so no shim downloads inside the tool's own run.
`--project` is a root global, so `ocx` never walks from the daemon's working directory. Every flag value is one
`--long=value` token, as the generated layer emits it (`design_generated_java_layer.md` section 6.2); the long form
also avoids `-g`, which means `--global` before the subcommand.

What the tool sees under `--clean` (probe of the 0.7.0 canary): the composed variables, the passed names,
`SystemRoot` on Windows, and two variables `ocx` sets itself, `OCX_BINARY_PIN` (an absolute path, "set on every
spawn" in the `cli.json` environment manifest) and `__OCX_ENV_STATE` (plumbing, it encodes the `OCX_HOME` path).
The guides tell authors that a tool must not copy these into its outputs, because they are host paths.

The plugin reads no path from any report. `WarmedPaths` and `LocatedPaths` paths are discarded.

## 6 Task properties and annotations

### 6.1 `OcxLauncher` (nested in every tool task)

| Property | Annotation | Reason |
|---|---|---|
| `mode`, `bindings`, `groups` | `@Input` | select what `ocx` composes |
| `identifier` | `@Input @Optional` | the digest pin is the package's identity |
| `declarationFiles` | `@InputFiles @PathSensitive(NAME_ONLY) @NormalizeLineEndings` | their bytes carry every lock digest and every `[env]` table (C-304, C-305) |
| `patchSnapshot` | `@InputFiles @PathSensitive(NONE)` | the frozen companion digests, by content (C-304); Gradle reads it while it builds the task graph, so it reads the one name `OCX_PATCH_SNAPSHOT` (session value first) and never the whole environment; a change of that variable configures the build again |
| `host` | `@Input` | the host runs its own platform leaf of the lock (C-304) |
| `settings` | `@Input` | result-class `OCX_*` values change what the tool sees (section 7); the one getter that reads the whole process environment, with the session values laid over it; an ambient name the manifest does not list holds `sha256:` plus the hex SHA-256 of its value, never the value; Gradle calls it when it fingerprints a task, and a build script that reads it while the build is configured makes Gradle record every variable; never stored |
| `defaultExecutable`, `displayName` | `@Internal` | derived or cosmetic |
| `transportSettings` | `@Internal` | the session values of the transport class, secrets never; no environment is read, because the child inherits the ambient values; they change where bytes come from, never which bytes |
| `projectFile` | `@Internal` | absolute path |

### 6.2 `OcxExec`

| Property | Annotation | Reason |
|---|---|---|
| `launcher` | `@Nested` | as `JavaExec.javaLauncher` |
| `executable` | `@Input` | a name looked up in the composed `PATH`, never a path |
| `args` | `@Input` | literal arguments; files go through `argumentProviders` |
| `argumentProviders` | `@Nested` | relocatable file arguments |
| `environment` | `@Input` | tracked child variables |
| `passEnvironment` | `@Input` (names only) | the author asserts the values do not shape output (`HOME`, `TMPDIR`, `PATH`) |
| `workingDir` | `@Internal` | absolute path, `Exec` parity |
| `standardInputFile` | `@InputFile @Optional @PathSensitive(NONE)` | content only |
| `standardOutputFile`, `errorOutputFile` | `@OutputFile @Optional` | captured streams are cacheable outputs |
| `ignoreExitValue` | `@Input` | changes the outcome |
| `executionResult` | `@Internal` | produced, not consumed |
| `ocxService` | `@ServiceReference @Optional` | records the service use; absent fails naming `sh.ocx` |
| class | `@DisableCachingByDefault` | a generic tool may read undeclared files (C-308) |

An `OcxExec` with no declared output is never up to date, as Gradle defines it. A tool that mutates outside state
(a deploy, a `git` write) is untracked by its author with `doNotTrackState`.

### 6.3 Lifecycle tasks

| Task | Inputs | Outputs | Tracking | Reason |
|---|---|---|---|---|
| `ocxVerify` | `projectFile` and its sibling `ocx.lock` as `@InputFiles @SkipWhenEmpty @PathSensitive(NAME_ONLY) @NormalizeLineEndings` | marker `build/ocx/verify.ok` | up to date, `@DisableCachingByDefault` | `lock --check` is a pure, offline function of the two files; a 10 ms check is not worth a cache entry |
| `ocxLock` | none | none | `@UntrackedTask` | consults registries, rewrites `ocx.lock` in the source tree |
| `ocxPull` | none | none | `@UntrackedTask` | its state is the `ocx` store, outside Gradle |
| `ocxProvision` | none | none | `@UntrackedTask` | the library keys the skip on sha256, never on presence (GRADLE-PLUG-25) |

The four tasks exist in the root project only (section 2.1). `ocxLock` and `ocxPull` are `mustRunAfter`-ordered
before every `OcxExec` of the root project, so a root build that names both does not race its own relock. Tool
tasks of other projects, and custom tasks, are not ordered; the docs say to run `./gradlew ocxLock` on its own.
Concurrent `ocx lock` runs on one project all exit 0 (probe, 8 runs), so the residual is a stale key, not a failure.
Nothing depends on them (C-321). A no-op `ocx lock` rewrites the lock
byte-identically and keeps `generated_at` (`ocx lock --help`), so a habit `ocxLock` invalidates nothing.

### 6.4 When `ocx.lock` changes

Every task holding a project-mode launcher of that file reruns or misses the cache once, also when the edit concerns a
tool the task does not run: the whole file is one input (`ChainTest`). A launcher of another project file and a package
launcher keep their key. The configuration cache stays valid,
because no configuration-time code read the lock (C-309). A stale lock (`ocx.toml` edited, not relocked) fails the
tool task with `lock_stale` (ocx exit 65) and the hint "run ./gradlew ocxLock", and fails `check` through
`ocxVerify` with exit 88.

## 7 Setting classes

Every `OCX_*` value that can reach `ocx` (the session value, else the ambient one read from the
process environment: the whole map by `getSettings()` when the task is fingerprinted, the one name `OCX_PATCH_SNAPSHOT` by
`getPatchSnapshot()`; the transport class is the session value only) falls in one class. An ambient name is classified as a string:
first `PublicEnv.isSecret(String)`, which matches the generated `EnvPattern`s (so `OCX_AUTH_GHCR_IO_TOKEN` is
secret), then the rows below, where a pattern row matches every filled name.

| Class | Names | Annotation | Passed to ocx |
|---|---|---|---|
| Secret | every name `PublicEnv.isSecret(String)` accepts, patterns included | never stored | inherited only; refused in the session |
| Owned | `OCX_BINARY_PIN`, `OCX_PROJECT`, `OCX_NO_PROJECT` | never stored | set or removed by library and plugin |
| Transport | `OCX_HOME`, `OCX_BLOB_DIR`, `OCX_BLOB_CACHE_DIR`, `OCX_INDEX`, `OCX_MIRRORS`, `OCX_DEFAULT_REGISTRY`, `OCX_INSECURE_REGISTRIES`, `OCX_EXTRA_CA_CERTS`, `OCX_SIGSTORE_TRUSTED_ROOT`, `OCX_NO_VERIFY`, `OCX_JOBS`, `OCX_REMOTE`, `OCX_OFFLINE`, `OCX_FROZEN`, `OCX_LOG_CONSOLE`, `OCX_LOG_LEVEL`, `OCX_QUIET`, `OCX_RECORDS_DIR`, `OCX_RECORDS_NAME`, `OCX_TELEMETRY`, `OCX_NO_UPDATE_CHECK`, `OCX_UPDATE_CHECK_INTERVAL`, `OCX_NO_CONSENT`, `OCX_CONSENT_NAMESPACES`, `OCX_CONSENT_PATHS`, `OCX_LAZY_MODE`, `OCX_TOOLCHAIN_PINNED`, `OCX_TOOLCHAIN_DIR`, `OCX_TOOLCHAIN_ACTIVATE`, `OCX_TOOLCHAIN_UPDATE`, `OCX_CEILING_PATH`, `OCX_NO_HOOK`, `OCX_NO_MODIFY_PATH`, `OCX_NO_COMPLETION`, `OCX_SELF_UPDATE`, `OCX_ANNOUNCE_GIT_USERNAME`, the patterns `OCX_AUTH_{REGISTRY}_TYPE` and `OCX_AUTH_{REGISTRY}_USER` (they choose credentials, not bytes), and every `OCX_INSTALL_*` name (installer knobs, not in the manifest) | `@Internal` | session value through `withEnv`; ambient value inherited |
| Result, file | `OCX_PATCH_SNAPSHOT` | `@InputFiles` on the named file's content (`OcxLauncher.patchSnapshot`) | same |
| Result | every other name, known or unknown: today `OCX_PATCHES`, `OCX_CONFIG`, `OCX_NO_CONFIG`, `OCX_MANAGED_CONFIG`, `OCX_NO_CONFIG_REFRESH`, `OCX_ALLOW_YANKED`, `OCX_NO_CODESIGN`, `OCX_LAZY_REPORT`, `OCX_VENDOR_PATCHES` | `@Input` (in `OcxLauncher.settings`) | same |

The rule that decides a doubtful name: a setting is transport only when it can change whether a fetch succeeds but
not which bytes the tool sees, given digest pins and the flags of section 5. `OCX_LAZY_MODE` and
`OCX_TOOLCHAIN_PINNED` are transport because the plugin's flags override them. An unknown name is a result, so it can
cause a miss but never a wrong hit; its ambient value enters the key as `sha256:` plus the hex SHA-256 of the value, so the value never reaches the execution history. Because Result is the catch-all, `SettingClassesTest.everyPublicNameHasOneClass`
asserts over the 58 rows of `PublicEnv.all()` (names and patterns, `cli.json` environment manifest) that every
public name outside the Result list is matched by exactly one explicit row, that the Result list holds only its
documented names, and that filled pattern names classify right (`OCX_AUTH_GHCR_IO_TOKEN` secret,
`OCX_AUTH_GHCR_IO_USER` transport).

Hole H1, named: a result setting that names a file other than the snapshot (`OCX_CONFIG`, `OCX_MANAGED_CONFIG`)
keys on the string, not the file content; the user-tier and managed config under `OCX_HOME` (for example a
`[patches]` table) is not keyed at all; and without `OCX_PATCH_SNAPSHOT` live patch companions are in no key
(section 3.6a). Each can serve a wrong hit. Upstream ask U2 closes it.

## 8 Configuration cache and isolated projects

| Concern | Handling |
|---|---|
| Configuration-time processes | none, except `CaptureValueSource` and `EnvironmentValueSource` when the author asks by name |
| `ValueSource` cost | `obtain()` runs on every build to check the fingerprint ([requirements](https://docs.gradle.org/current/userguide/configuration_cache_requirements.html)): capture costs handshake (about 7 ms) plus `exec` (about 11 ms warm) plus the tool; environment costs handshake plus `env` |
| Read versus wired | a provider read at configuration is a configuration input; one only wired into a task input is evaluated when that task is fingerprinted; the docs say "wire it, do not `get()` it" |
| Service to value source | never; GRADLE-PLUG-08's direction holds |
| Service provider in a task input | never mapped; tasks use `@ServiceReference` |
| Launcher provider | built from declared providers (project file, groups, host, session values) through named transformer classes; it holds no lambda, no `Project` and no ambient `OCX_*`; value sources get it (section 2.6) |
| Value-source results | immutable, content-equal classes; Gradle compares them by `equals` (section 2.6) |
| Offline | `startParameter.isOffline()` is read into service and value-source parameters; it is part of the configuration-cache key (Gradle internal source `ConfigurationCacheKey.kt`, read for the fact only), pinned by S-316 |
| Task actions | no `Project`, no `Task.project`, only the task's own properties and the service |
| Ambient `OCX_*` | `System.getenv()` with no name is read in `LauncherImpl.getSettings()` (when Gradle fingerprints a task) and in the service's `PATH` lookup (at execution); `LauncherImpl.getPatchSnapshot()` reads one name, which Gradle records as a configuration input; `CaptureValueSource` reads `PATH` inside `obtain()`; `ApiShapeTest` fails on a second whole-map read in `LauncherImpl` |
| Isolated projects | each project has its own extension; the service uses `registerIfAbsent` with inline parameters; defaults come from `layout.settingsDirectory`; nothing reads another project |
| Parallel configuration | no shared mutable state at configuration |
| Declaration | `compatibility { features { configurationCache = true } }` only after the dedicated leg is green (GRADLE-PLUG-10); `isolatedProjects` only after a clean diagnostics run (GRADLE-PLUG-27) |

Kotlin and Groovy ergonomics: every value is a `Property`, `ListProperty`, `SetProperty`, `MapProperty`,
`RegularFileProperty` or `DirectoryProperty`; every block takes `Action<T>`, which Gradle decorates for Groovy
closures; no `Closure` overload, no `Optional`, no Kotlin-only or Groovy-only API. Kotlin accessors exist only for
plugins applied through `plugins {}`, so every guide uses it. Groovy fixtures avoid Groovy-4-only syntax, because
8.14 embeds Groovy 3.0.25.

Evolution: add properties and methods, never remove in a minor; deprecate for one major; a change to the key
composition is a cache invalidation noted in the changelog, not a break; flipping the environment default or raising
the Gradle floor is a major release. The floor rises in the first release after Gradle 10.0.0 GA (section 1).
`isolatedProjects` stays undeclared until R7 is clean on 9.x; no Gradle 10 requirement is claimed beyond the
upgrade guide. The guide's planned Groovy `is`-prefix change affects boxed `Boolean` getters only; the primitive
`isIgnoreExitValue` and `isRetryable` are unaffected.

## 9 Concurrency model

- **One service per build.** `OcxServiceState` builds one library client on first use: discovery or provision, the
  handshake, a per-build `CancelToken`. Gradle recreates the service each build from its parameters; nothing static
  outlives the build.
- **Per call.** `exec` derives a copy of the client with `withEnv` for the launcher's session values and the task's
  environment, `withoutEnv` for the owned names, `withCancel(token)` and `withStderrHandler`. The library client is
  immutable and thread-safe (ADR 0001 sub-choice "argument objects").
- **Parallelism.** `maxParallelUsages` stays unset. Tasks and `noIsolation` workers run tools in parallel. `ocx`
  serialises store and project writes on its own lock scope and answers exit 75 `project_locked`; pulls of one
  digest are safe concurrently (`.agents/research/discover_gradle_precedent_ocx_cli.md:113,154`). A probe ran 16
  concurrent cold-store `exec` and `pull` calls, all exit 0. The tool path (`exec --pinned`) writes nothing into the
  project directory.
- **Retry.** The library retries every known, non-mutating, non-passthrough command on a wire-retryable error by
  the shared schedule, classified through the generated `Contract.isMutating` and `Contract.isPassthrough`
  (SDK-RETRY-01). For this plugin that is `version`, `env`, `package env`, `lock` (with or without `--check`) and
  `pull`: the generator lists `lock` and `pull` as retryable, "a manifest and lock transaction that a rerun
  completes" (`../ocx/crates/ocx_sdkgen/src/command_traits.rs:11,58-97`). `exec` and `package exec` are
  passthrough and never retried. A `project_locked` (75) contention on `lock` is therefore retried, not failed.
- **`OCX_HOME`.** The user's store unless a session sets `OCX_HOME`. A developer's `ocx pull` warms Gradle builds
  and CI caches one store. The plugin never runs `ocx clean`, which must not run beside other `ocx` commands.
- **Provisioned binary.** Under `<gradleUserHome>/caches/sh.ocx/`, keyed by expected sha256, written by temp file and
  atomic move, safe across two daemons (GRADLE-PLUG-25); hash enforced by throwing at execution (GRADLE-PLUG-24).
- **Cancellation.** (1) If Gradle interrupts the task thread, the library maps the interrupt to its cancel ladder:
  `destroy`, the 5 s default grace, `destroyForcibly`, deepest descendant first (ADR 0001 C-120). On Unix `ocx exec`
  replaces itself with the tool, so the spawned pid is the tool. (2) `OcxService.close()` cancels the per-build
  token, but Gradle calls it only "between the completion of the last task that uses the build service and the end
  of the build" ([build services](https://docs.gradle.org/current/userguide/build_services.html)), so it ends
  children of tasks that already returned, never the tool a blocked task waits on. (3) No shutdown hook: a daemon
  killed outright leaves what the JDK leaves. Whether Gradle interrupts on build cancellation is undocumented, and
  no public cancellation signal reaches a task action. The R1 spike (a plain task and a sleeping child, cancelled
  through the Tooling API `CancellationTokenSource`, because TestKit's `GradleRunner` has no cancel API) records
  the answer. Without an interrupt, the plugin ships the weaker contract: the tool runs until it exits or Gradle
  stops the daemon, and a tool still running then is orphaned; the docs say so (C-322).
- **Residue, named.** A double-forked grandchild escapes the JDK's snapshot walk; the library's bounded drain turns it
  into an error, never a hang.

## 10 Failure mapping

The plugin branches only on the exit code and the detail slug (SDK-ERR-01). The message of `ocx` is shown, never read.

| Where | Signal | Gradle failure | Hint line |
|---|---|---|---|
| Before spawn | no binary, download off | `OcxCommandException` (setup) | "No ocx found. Install ocx 0.7, set sh.ocx.binary, or set sh.ocx.download=true." |
| Before spawn | Gradle offline, no binary, download on | `OcxCommandException` (setup) | "Gradle is offline and no ocx is installed. Run ./gradlew ocxProvision online once." |
| Handshake | `OcxContractMismatchException` (subject, expected, found) | `OcxCommandException` | "The ocx from <source> speaks <subject> v<found>; this plugin needs v<expected>. Install the ocx release the plugin's compatibility table names, or set sh.ocx.binary." |
| Handshake | `OcxUnsupportedException` (found, minimum) | `OcxCommandException` | "The ocx from <source> is <found>, older than <minimum>. Install a newer ocx, or set sh.ocx.binary." |
| Provision | sha256 mismatch | `OcxCommandException` | "The downloaded ocx does not match its manifest sha256; nothing was installed." |
| Provision | a downloaded binary fails acceptance (handshake or minimum version) | `OcxCommandException` | a download problem that names `sh.ocx.download` and the refusal reason, never `sh.ocx.binary or OCX_BINARY_PIN` |
| Provision | proxy authentication failure (HTTP 407) | `OcxCommandException` | "The proxy refused the ocx download. Set systemProp.https.proxyUser and proxyPassword, use OCX_INSTALL_MIRROR_URL, or install ocx and set sh.ocx.binary." |
| Run | error document, `lock_stale` (65) | `OcxCommandException` | "ocx.toml changed since ocx.lock was written. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit the lock." |
| Run | `lock_missing` (78) | `OcxCommandException` | "No ocx.lock. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit it." |
| Run | `package_not_found` (79) under offline | `OcxCommandException` | "Not in the local ocx store. Run ./gradlew ocxPull once without --offline." |
| Run | `offline_mode`, `offline_manifest_missing` (81) | `OcxCommandException` | same as above |
| Run | `command_not_found` (65) | `OcxCommandException` | "'<cmd>' is not on the tool's PATH. Check executable and the binding's binaries." |
| Run | `binding_not_selected` (64) | `OcxCommandException` | "'<binding>' is not in groups <groups>. Check ocx.groups or the launcher's groups." |
| Run | `registry_unreachable` (69), auth (80) | `OcxCommandException` | "Registry unreachable or credentials missing; check OCX_MIRRORS and OCX_AUTH_* in the environment." |
| Run | `project_locked` (75) | `OcxCommandException` | "Another ocx holds the project lock. Re-run the build." |
| Run | non-zero exit, no matching error document | `OcxToolException` | "Tool '<display>' (via ocx exec) finished with non-zero exit value N." |
| Run | `OcxCancelledException` | Gradle's own cancellation | none |
| `ocxVerify` | exit 88 | `OcxCommandException` | "ocx.lock is stale. Run ./gradlew ocxLock and commit it." |
| Any | unknown slug or code | `OcxCommandException` | the hint of the exit category from the generated table |

Message layout of `OcxCommandException`. `OcxExec` passes its own task path, as in the sample. A run through the
public `OcxService.exec` has no task path, and its message says `for task 'ocx.exec'`:

```text
Could not run ocx tool 'jq' for task ':pretty': lock_stale (ocx exit 65, data_error).
ocx.toml changed since ocx.lock was written. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit the lock.
ocx: <the error document's message, verbatim>
```

Classification (C-312, ADR 0001 C-129): the library holds back stdout while the bytes so far can still be the start
of an error document, at most 64 KiB, and forwards them the moment they cannot. On exit it strictly decodes the held
head as `Roots.ERROR_DOCUMENT`; a match on `command` (`exec` or `package exec`) and on `exit_code` equal to the
process exit means `ocx` failed: the library throws `OcxFailedException`, and the document is not forwarded. A tool that prints JSON and exits non-zero is delayed at most
until exit, then forwarded. Execution records were rejected: `--records-dir` would divert a user's audit sink, and a
locked system tier makes the flag ineffective (`../ocx/website/src/content/docs/explanation/execution-records.mdx:63`).

Logging:

| Source | Level |
|---|---|
| Tool stdout and stderr | the task's stdout and stderr (QUIET and ERROR), like `Exec`, unless redirected to files |
| `ocx` stderr during `exec` | the same stream as the tool's (one pipe); `--log-level=warn` keeps it to warnings |
| stderr of report commands (lock, pull, lock --check, verify) | INFO, unfiltered; the handler also runs on a failed attempt and once per retry attempt; quoted in the exception on failure |
| `advisories` of an `env` report | WARN |
| effective binary, its source and version | INFO, once per build (the S-302 marker) |
| argv of every call | INFO, `GlobalOptions.toString() + " " + args.toString()` (L-14); never `Ocx.toString()` |

The plugin classifies no stderr line, because plain-text output is not an interface.

## 11 Gradle and JDK matrix

| Job | Gradle | Daemon JDK | Linux | macOS | Windows |
|---|---|---|---|---|---|
| pull request | 8.14.9 (floor) | 17 | yes | no | no |
| pull request | 9.9.4 (current) | 17 | yes | no | no |
| pull request, configuration-cache leg (GRADLE-PLUG-10) | 8.14.9, 9.9.4 | 17, 21 | yes | no | no |
| verify-deep | 8.14.9 | 17, 21 | yes | 17 | 17 |
| verify-deep | newest patch of each 9.x minor, 9.0 to 9.8 (9.0 is the first 9 with Groovy 4 and Kotlin 2.2) | 17 | yes | no | no |
| verify-deep | 9.9.4 | 17, 21, 25, 26 | yes | 21 | 21 |
| verify-deep, vendor leg | 9.9.4 | the bound Corretto | yes | no | no |
| verify-deep, configuration-cache leg | 8.14.9, 9.9.4 | 17, 21 | yes | no | 21 |
| verify-deep, floor refusal (`FloorTest`) | 8.14.9 | Temurin 11 | yes | no | no |
| scheduled or dispatched only (GRADLE-PLUG-13) | next 9.x release candidate | 21 | yes | no | no |

This is C-325. "Every supported Gradle line" (`.agents/discussions/java-sdk-bootstrap.md:118-119`) means the newest
patch of every minor line from the floor to the newest release; the matrix generator reads the patch list from
Gradle's version service when the job is laid out, and a new 9.x minor joins the next run. The middle lines run on
Linux only, a named deviation in the ADR: no plugin code path that differs by OS also differs by Gradle minor.
8.14 stops at Java 24, so it never runs on 25 or 26; JDK 26 needs the newest Gradle line. JDKs come from `ocx.toml`
and Gradle toolchains select them (`.agents/discussions/java-sdk-bootstrap.md:113-115`): Temurin 17, 21, 25 and 26
and one Corretto as the vendor row. `FloorTest` needs a Java 11 daemon, which no mandate JDK gives, so the plugin
step adds `adoptium/temurin` 11 to a test-only `[group.plugin-floor]` of `ocx.toml` (the repository's `ocx.toml` is
empty today). The `ocx` under test is each binding of `ocx.toml`, passed as `-Psh.ocx.binary`, so the plugin suite
runs once per bound binary like the library's integration suite.

## 12 TestKit tests

Rules: functional tests assert only on `BuildResult`, outcomes and files (GRADLE-PLUG-15); `withTestKitDir` under
`build/` (GRADLE-PLUG-16), short on Windows for `MAX_PATH`; `withPluginClasspath()` is allowed because the plugin has
no `compileOnly` on another plugin's API (GRADLE-PLUG-14), except `FloorTest`, which resolves from a `file://`
repository.

**Where packages come from.** Every OS: the repository's `ocx.toml` has a `[group.plugin-fixtures]` that pins `jq`
and a second small tool by digest; a CI step runs `ocx pull -g plugin-fixtures` once into a job `OCX_HOME`, cached
by the CI cache keyed on `ocx.lock`. TestKit builds get that store through the session or environment and run with
`--offline`, which also proves the offline path and keeps macOS and Windows off the network during tests. Linux
only: a local `registry:2` with packages pushed in test setup covers the failure shapes (unreachable registry, auth,
unavailable digest) and a loopback https dist covers the hash case. On macOS and Windows those cases skip with a
stated assumption, never silently.

**Fixtures** (generated by the test from one template, identical in both DSLs). The build-script snippets of
section 3 and section 4 are the guide snippets, each bound by a doc-example key (DOC-EX-01, DOC-EX-02); the fixture
generator splices them verbatim, imports included, so S-305 compiles the exact text a reader copies, in both DSLs.

| Fixture | Contents |
|---|---|
| `kts-basic`, `groovy-basic` | `settings`, build script, `ocx.toml` with an `[env]` row, `ocx.lock` for four platforms, `src/data.json`, tasks `pretty`, `prettyAdHoc`, `printEnv` |
| `kts-multi`, `groovy-multi` | root plus `a` and `b`, all applying `sh.ocx`, the version in the root only |
| `kts-projects`, `groovy-projects` | `ocx.toml` with `jq`, `tools/ocx.toml` with `task` (both read by launchers of the root project), and a subproject `a` whose extension sets `projectFile` to its own `tools/ocx.toml`; no file lists the tool of the other. Each file has its sibling lock, and `plugin_fixtures.py check` reads every `ocx.lock` below a fixture |
| `kts-convention` | a `build-logic` convention plugin that registers `OcxExec` and never applies `sh.ocx` |
| `sh-tool` (Linux) | a small package pushed to the local registry whose entry point runs `sh` by name |
| `kts-custom`, `groovy-custom`, `java-custom` | `FormatJson` in the build script, in `buildSrc`, and in an included Java `build-logic`; plus the worker variant |
| `kts-capture`, `groovy-capture` | `version = ocx.capture { }.get()` |
| `kts-lifecycle` | stale-lock, missing-lock and no-`ocx.toml` variants |
| `fake-ocx` (Linux) | a script around the library's `FakeOcx` that answers the handshake and records argv |

**Test list** (every class runs both DSL fixtures where a fixture pair exists):

| Test | Fixture | Scenario | Contract |
|---|---|---|---|
| `ApplyTest.applyIsInert` | `kts-basic`, `groovy-basic` | S-301 | C-301 |
| `ApplyTest.serviceRegisteredOnce` | `kts-multi`, `groovy-multi` | S-302 | C-302 |
| `ApplyTest.separateClassloaders` | `kts-multi` with a version in each subproject; expects the classloader-guard failure | S-303 | C-302 |
| `ApplyTest.execWithoutPluginNamesIt` | `kts-convention` | S-331 | C-317 |
| `FloorTest.java11DaemonIsRefused` | `kts-basic`, `file://` repo, Temurin 11 from `[group.plugin-floor]` | S-304 | C-303 |
| `CacheTest.secondRunIsUpToDate` | `kts-basic`, `groovy-basic` | S-305 | C-307 |
| `CacheTest.relocatedCheckoutHitsCache` | two copies, two `OCX_HOME`, same host | S-306 | C-304, C-307 |
| `LauncherKeyTest.hostIsAnInputUnlessOptedOut` | unit over `LauncherImpl` | S-328 | C-304 |
| `CacheTest.lineEndingsDoNotMiss` | CRLF copy | S-307 | C-304, C-305 |
| `CacheTest.declarationEditsRerun` | `kts-basic` | S-308 | C-305 |
| `CacheTest.transportChangesStayUpToDate` | `kts-basic` | S-309 | C-305 |
| `ChainTest.aChainKeysTheBytesOfTheUpstreamOutput` | `kts-basic`, `groovy-basic` plus a task that reads the output file of `pretty` through a provider; both restore `FROM-CACHE` in a second checkout, the second is `UP-TO-DATE` after an upstream rerun with the same bytes and runs after other bytes | - | C-305, C-307 |
| `ChainTest.aLockEditForAnotherToolMissesEveryProjectLauncher` | `kts-basic`, `groovy-basic`; an edit of the `task` entry misses the build cache of the `jq` launcher and leaves the package launcher up to date (section 6.4) | - | C-305 |
| `ProjectFileTest.oneProjectRunsToolsOfTwoProjectFiles` | `kts-projects`, `groovy-projects` | - | C-304 |
| `ProjectFileTest.aSubprojectReadsItsOwnFileAndTheRootKeepsTheDefault` | `kts-projects`, `groovy-projects` | - | C-304 |
| `ProjectFileTest.theKeyFollowsTheFileOfTheLauncher` | `kts-projects`, `groovy-projects`; a lock edit of one file reruns only the tasks of that file | - | C-305 |
| `ProjectFileTest.theConfigurationCacheEntryIsReused` | `kts-projects`, tagged `configuration-cache` | - | C-309 |
| `ExtensionTest.aLauncherReadsItsOwnProjectFileAndInheritsTheExtensionOne` | unit | - | C-304 |
| `AdHocTest.unpinnedIdentifierIsRefused` | `kts-basic` | S-310 | C-306 |
| `CacheTest.execIsNotCacheableByDefault` | `kts-basic` | S-311 | C-308 |
| `ConfigurationCacheTest.lockAndAmbientEditsKeepTheEntry` | `kts-basic`, `groovy-basic`, on 8.14.9 and 9.9.4 | S-312 | C-309 |
| `ArgvTest.projectAndPackageArgv` | `fake-ocx` | S-313 | C-310 |
| `EnvironmentTest.toolSeesOnlyDeclaredVariables` | `kts-basic` (`jq -n 'env \| keys'`, names only, `OCX_BINARY_PIN` and `__OCX_*` filtered) | S-314 | C-311 |
| `EnvironmentTest.passedPathAppends` | `sh-tool` (Linux) | S-330 | C-311 |
| `FailureTest.toolAndOcxFailuresDiffer` | `kts-basic` (`jq -n 'halt_error(3)'`, unknown executable) | S-315 | C-312 |
| `OfflineTest.offlineReachesOcx` | cold and warm store, registry stopped | S-316 | C-313 |
| `ProvisionTest.binarySourceAndHash` | `kts-basic`, https dist and a local authenticating proxy (Linux) | S-317 | C-314 |
| `VersionTest.olderBinaryIsRefused` | 0.6.8 binding | S-318 | C-315 |
| `SessionTest.reservedNamesAreRefused` | `kts-basic` | S-319 | C-316 |
| `CustomTaskTest.launcherInCustomTask` | `kts-custom`, `groovy-custom`, `java-custom` | S-320 | C-317, C-307 |
| `CaptureTest.captureFingerprintsTheOutput` | `kts-capture`, `groovy-capture`; a tool whose stderr differs per run | S-321 | C-318 |
| `CancelTest.cancelKillsTheTool` | `kts-basic` with a sleeping tool, Tooling API; asserts the R1 spike's branch | S-322 | C-322 |
| `EnvironmentReportTest.rowsAreVerbatim` | `kts-basic`, including the `[env]` row with no package | S-323 | C-319 |
| `VerifyTest.lockCheckOutcomes` | `kts-lifecycle` | S-324 | C-320 |
| `LifecycleTest.buildNeverWritesTheLock` | `kts-basic` | S-325 | C-321 |
| `HintTableTest.slugThenCategory` | unit, synthetic error documents | S-326 | C-323 |
| `ApiShapeTest.publicSurfaceRules` | unit, reflection over `sh.ocx.gradle` and the value-source result types, plus japicmp | S-327 | C-324, C-318 |
| `SettingClassesTest.everyPublicNameHasOneClass` | unit over `PublicEnv.all()` and filled pattern names | section 7 | C-304 |
| CI job `verify-deep` | the matrix of section 11 | S-329 | C-325 |
| `IsolatedProjectsDiagnostics` (once per release, report only) | `kts-multi` | R7 | GRADLE-PLUG-27 |

The mandate's proofs map as: UP-TO-DATE on a second run (S-305), FROM-CACHE from a relocated checkout (S-306),
configuration-cache reuse (S-312, S-321), a custom task using the launcher (S-320), a configuration-time load (S-321).

## 13 Required of the library

Names of generated types follow `adr_0001_generated_java_layer.md` and its design `design_generated_java_layer.md`.
Every name below was checked there: `Ocx.of`, `Ocx.discover`, `Ocx.handshake`, `Handshake`, `GlobalOptions`,
`Ocx.withGlobals`, `Ocx.withEnv`, `Ocx.withoutEnv`, `EnvName`, `EnvPattern`, `PublicEnv.all()`,
`PublicEnv.isSecret(String)`, the `<Words>Args` classes, `Raw.decode`, `Roots.LOCK_REPORT`, `Roots.ERROR_DOCUMENT`,
`CancelToken`, `Ocx.withCancel`, `Limits` (grace 5 s), the exception family, `StderrHandler`,
`Ocx.withStderrHandler`, `Contract.isMutating`, `Contract.isPassthrough` (section 6 there), and from its amendment of
2026-12-18 `Ocx.exec(ExecArgs, Stdio)`, `Ocx.packageExec(PackageExecArgs, Stdio)`, `Stdio`, `Streamed` and the
refusal getters (C-128 to C-133 there). `Roots.ENV_VARS` and
`Roots.WARMED_PATHS` are not spelled out there; they follow its root-constant rule (section 4 there) for the roots
`EnvVars` and `WarmedPaths`. "Generated" means the `sdkgen` Java backend and its runtime templates (SDK-GEN-01);
"hand-written" means the library layer designed after this one.

- **L-1 Adopt-only discovery (hand-written `Provision.discover`, ADR 0002, over generated `Ocx.of(Path)`).** Find a
  binary in this order: an explicit path, `OCX_BINARY_PIN`, `PATH`, then a caller-given cache root; return the path
  and which source won (`Found.getPath()`, `Found.getSource()`); the hand layer reads the pin and `PATH` through its
  own allowlisted `ProvisionEnvironment`, so the generated `Ocx.discover()` needs no source getter; no network, no hashing, no static mutable state; safe inside `ValueSource.obtain()` in a long-lived
  daemon. Refuse `.cmd` and `.bat` (generated C-117).
- **L-2 Explicit provision (hand-written).** Download the `ocx` distribution into a caller-given directory: https
  only; sha256 from the dist manifest (with `<64hex>.json` self-verification); `OCX_INSTALL_VERSION`, `_DIST_URL`,
  `_MIRROR_URL`, `_CA_BUNDLE` honoured; skip keyed on the expected sha256; temp file plus atomic move; safe across
  processes; a mismatch throws; never `ocx self setup`, never PATH or profile edits (SDK-PROV-01). Callable from
  execution-time code only. Network: the JDK `HttpClient` with `ProxySelector.getDefault()`, which reads the
  `https.proxyHost` and `https.proxyPort` system properties Gradle sets from `systemProp.*`, and an `Authenticator`
  fed from `https.proxyUser` and `https.proxyPassword`; a 407 throws a typed provision failure. The JDK disables
  Basic authentication for HTTPS tunnelling by default (`jdk.http.auth.tunneling.disabledSchemes=Basic`,
  [JDK 17 networking properties](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/net/doc-files/net-properties.html));
  the writer of L-2 confirms that against the page and names the property in the 407 hint.
- **L-3 Handshake and refusal (generated `Ocx.handshake()`, `Handshake`; ADR 0001 C-115, C-131).** Once per client
  lineage, refusing on a contract difference before any command process, with `OcxContractMismatchException`
  (`getSubject()`, `getExpected()`, `getFound()`) and `OcxUnsupportedException` (`getFound()`, `getMinimum()`).
  `getMinimum()` is `0.7.0`; a 0.6.8 binary is refused by the `VersionData` contract mismatch in the handshake, so
  no exception carries a required binary version. The plugin prints the data the exceptions carry and never says
  "needs 0.7" (section 10).
- **L-4 Global options (generated `GlobalOptions`, `Ocx.withGlobals`).** Typed `project`, `offline`, `logLevel`,
  `color`; `--format` owned by the library.
- **L-5 Session over generated names (generated `EnvName`, `PublicEnv`; client `Ocx.withEnv`, `Ocx.withoutEnv`).**
  `PublicEnv.all()` with `isSecret()` per name; `withoutEnv` removes an inherited variable from the child
  (needed for `OCX_PROJECT`, `OCX_NO_PROJECT`); values unparsed.
- **L-6 Argument objects (generated).** `ExecArgs` with bindings, `--group` (repeatable), `--pinned`, `--clean`,
  `--no-consent`, `--lazy-mode`, repeatable `--env` taking a bare `NAME` or a typed `NAME:list=VALUE` (emitted as
  one `--env=…` token), and argv after `--`; `PackageExecArgs` with `--clean`, `--lazy-mode`, the same `--env`,
  identifier and argv; `EnvArgs` (`--group`, `--pinned`); `PackageEnvArgs`;
  `LockArgs` (`--check`); `PullArgs` (`--group`, `--no-consent`).
- **L-7 Streaming passthrough (generated `Ocx.exec(ExecArgs, Stdio)`, `Ocx.packageExec(PackageExecArgs, Stdio)`,
  `Stdio`, `Streamed`; ADR 0001 C-128 to C-130).** stdin from a caller `InputStream` through `Stdio.withStdin`, or
  empty; stdout and stderr streamed to the caller `OutputStream`s of `new Stdio(stdout, stderr)` without the 64 MiB
  kill of `Limits.maxStdout`; the stdout head held while it can still be an error document, at most 64 KiB. On exit
  the call returns `Streamed` with the tool's exit code; an error document of that command with a matching
  `exit_code` is not forwarded and throws `OcxFailedException` instead of riding in the result; never retried. The
  buffered `Ocx.exec(ExecArgs)` still returns `Raw`, which `capture` uses.
- **L-8 Typed decode of the Raw-mode commands (generated `Raw.decode`, `Roots`).** `Roots.ENV_VARS` for `env` and
  `package env`; `Roots.LOCK_REPORT` and `Roots.WARMED_PATHS` for logging; `Roots.ERROR_DOCUMENT` for L-7.
  `lock --check` exit 88 prints nothing on stdout (probe of the 0.7.0 canary), so `lock` throws
  `OcxExitedException` with `getStatus()` 88, the Rust `call_raw` rule (ADR 0001 C-114); `ocxVerify` branches on
  that status, and `lock_missing` arrives as `OcxFailedException`.
- **L-9 Cancellation (generated `CancelToken`, `Ocx.withCancel`).** One token cancels every call made through
  clients that carry it, from any thread; thread interrupt runs the same ladder and restores the flag; tree kill per
  generated C-120; for stream calls as well as buffered calls (C-130).
- **L-10 Error model (generated exception family).** `OcxFailedException` with exit code, category, detail slug
  (absent allowed, unknown preserved), command and `isRetryable()`; `OcxCancelledException`,
  `OcxTimedOutException`, `OcxSpawnException`, `OcxInvalidArgumentException`; all `Serializable` (generated C-122);
  no decision on the message.
- **L-11 Retry (hand-written).** The shared schedule for known, non-passthrough, non-mutating commands on a
  wire-retryable error, with cancellable waits, classified through generated `Contract.isMutating` and
  `Contract.isPassthrough` (SDK-RETRY-01); `lock` and `pull` included, as the generator classes them.
- **L-12 Stderr hook (generated `StderrHandler`, `Ocx.withStderrHandler`).** Per-process stderr of buffered commands
  to a caller callback for the Gradle logger; for passthrough, stderr goes to the caller stream (L-7).
- **L-13 Thread safety and side effects (ADR 0001 C-133).** One client used from parallel tasks and worker threads;
  the library never writes to `System.out` or `System.err` and never reads `System.in`.
- **L-14 Redacted argv rendering (generated `GlobalOptions.toString()` plus `<Words>Args.toString()`; ADR 0001
  C-132).** A string form of a call's argv for INFO logs, `globals + " " + args`: argv only, with no environment
  value, a stdin secret as its bare flag, `--` before the tool arguments, which appear verbatim. `Ocx.toString()` is
  never logged, because it shows `withEnv` values, and section 9 puts the task's `environment` values there.
- **L-15 Packaging.** Zero runtime dependencies, `--release 17`, loadable from Gradle's plain plugin classpath with
  `module-info` present but not required; no `Optional` in signatures; `@NullMarked`.

## 14 Named violations and upstream asks

Violations this design introduces, each also in the ADR's deviation slot:

| Rule | What the design does | Why | Exit |
|---|---|---|---|
| GRADLE-PLUG-23 (MUST) | registers the provisioning service from `Plugin<Project>` | one plugin id, build-wide parameters | a settings plugin is additive later |
| GRADLE-PLUG-07, -08 | value sources and tasks spawn through the library, not `ExecOperations` | the library owns the spawn table, `.cmd` refusal, tree kill (SDK-SPAWN-01) | none needed |
| SDK-WRAP-01 (heuristic) | shape check of `@sha256:<64 hex>` on an ad-hoc identifier | the mandate's digest pin; `../rules_ocx/ocx/private/set_repo.bzl:280-288` does the same | U3 |
| SDK-WRAP-01 (heuristic) | the transport table of section 7 | every result-changing setting must be an input | U4 |
| SDK-WRAP-01 (heuristic) | `ocx.toml` convention at the settings directory, `ocx.lock` as its sibling | Gradle conventions; `--project` is passed so `ocx` does no discovery; `ocx` itself reads the sibling lock | none needed |
| SDK-WRAP-01 (heuristic) | the default executable is the binding name when there is exactly one binding | a binding name is an `ocx.toml` key, not a binary name; the guess is right for the common one-binary tool, and `command_not_found` names `executable` when it is wrong | U1, then the report's binary name |
| SDK-WRAP-01 (heuristic) | the Windows base pass set `TEMP`, `TMP`, `PATHEXT`, `USERPROFILE`, `ComSpec` | `--clean` keeps only `SystemRoot`, and common tools fail without these | an `ocx` default for `--clean` on Windows |
| Mandate "digest is the task input" | the digests enter the key through `ocx.lock` bytes plus the host | no process before the action | U2 |
| Mandate "every supported Gradle line on three OS" | middle 9.x lines on Linux only | no OS-specific path varies by Gradle minor | none needed |
| GRADLE-PLUG-11, -12 pinned floor 8.11 | floor 8.14.9 | `layout.settingsDirectory`, mandate | the first release after Gradle 10.0.0 GA raises it |
| Gradle 8.14 daemon range | requires Java 17 or newer | `--release 17` | none needed |
| GRADLE-PLUG-27 direction | tool tasks outside the root project are not ordered after `:ocxLock` | reaching another project's tasks breaks isolated projects | docs: run `ocxLock` alone |
| Hole H1 | file-valued settings other than the snapshot, config tiers, and live patch companions without a snapshot are not keyed | no stable report exposes them | U2 |
| Key gap | another `ocx` release under the same contract versions | keying it needs a process before fingerprinting | U2 |

Upstream asks to `ocx-sh/ocx`, all additive under the contract ledger:

- **U1** an absolute `path` on `EnvVars.binaries[]` and `entrypoints[]`, closing gap G1, so `OcxLauncher` can gain
  `getExecutablePath()` for third-party plugins.
- **U2** a path-free composition fingerprint on `inspect --resolve` covering pins, declared `[env]`, patch
  companions, config tiers and the composing `ocx` release; the launcher key then becomes per tool with no plugin
  logic.
- **U3** a flag that refuses a non-pinned identifier in `package exec`, so the plugin drops its shape check.
- **U4** a per-variable class (content, transport, presentation) in the environment manifest, so section 7 is
  generated.
