<!-- doc_type: reference -->

# Plugin reference

This page lists the extension, the tasks, the properties and the exceptions
of the Gradle plugin. It states facts and gives no steps.

## Plugin id {#id}

The plugin id is <!-- fact: plugin-id --> `sh.ocx`. All classes are in the
package `sh.ocx.gradle`. The classes in `sh.ocx.gradle.internal` are not API.

The plugin has one runtime dependency, the library `ocx-sdk`. It starts no
process when it is applied.

## The extension {#extension}

The plugin adds the extension `ocx` to the project. It is the class
`sh.ocx.gradle.OcxExtension`.

Properties:

- `projectFile`: the project file, see [Project file](#project-file). The
  default is `ocx.toml` in the settings directory.
- `groups`: the groups of `ocx.toml`, the names `<name>` of the tables
  `[group.<name>.tools]`. The default is empty, which selects the top-level
  `[tools]`. A named group does not add them.
- `hostIndependent`: when true, a launcher leaves `os.name` and `os.arch` out
  of its key. The default is false.
- `session`: the session settings, see [Session](#session).

Methods:

- `launcherFor(String...)`: one launcher for the named bindings of
  `ocx.toml`, in the groups of the extension. At least one binding is
  required.
- `launcherFor(Action)`: the same with a block, the class `OcxToolSpec`. It sets
  `bindings`, `groups`, `projectFile` and `hostIndependent` for this launcher
  only. The default of each is the value of the extension.
- `launcherForPackage(String)`: one package, given as an identifier that ends
  in `@sha256:` and a digest. The shape is checked in the call.
- `capture(Action)`: runs a tool at configuration time and returns an
  `OcxCapture`. The block is an `OcxCaptureSpec` with `launcher`
  (required), `executable`, `args`, `environment`, `passEnvironment` and
  `ignoreExitValue`.
- `environment(Provider)`: returns a provider of an `OcxEnvironment`. `ocx`
  runs when the provider is read. The values hold absolute store paths, so they
  are no task input.
- `session(Action)`: configures the session.

Every launcher method returns a `Provider<OcxLauncher>`. Hand it to a task
as an input.

`OcxCapture` has `standardOutput` and `standardError`, each with
`asText` and `asBytes`, and `result`, a provider of an `OcxExecResult`.

`OcxEnvironment` has `entries`, `binaries` and `entrypoints`. Each entry has
`key`, `value`, `kind`, `separator` and `package`.

## Project file {#project-file}

- The default is `ocx.toml` in the settings directory, with `ocx.lock` as its
  sibling. The plugin never walks up the directory tree. It always passes the
  file as `--project`.
- `ocx { projectFile = ... }` points a project at another file. A subproject
  that sets nothing reads the file of the settings directory. A launcher block
  can set its own `projectFile`.
- The plugin never writes a lock. Each extra file needs its own `ocx lock`.
  `ocxLock`, `ocxPull` and `ocxVerify` handle only the file of the root extension.

Snippets: [Declare the tools a build uses](../plugin/tools.mdx#project-file).

## Session {#session}

`session.put(name, value)` sets one variable for `ocx`. The name is an
`EnvName` of the library. The value is a string or a provider of a string. It
passes to `ocx` unparsed.

The plugin refuses a secret name and a name it sets itself. Both raise an
`InvalidUserDataException`.

Session values reach every `ocx` call of the build: the tool runs, the
captures and the lifecycle tasks `ocxLock`, `ocxPull` and `ocxVerify`. A
session value that is not a secret is stored in the configuration cache entry.

## The task OcxExec {#ocxexec}

`OcxExec` runs a tool that `ocx` composes. It is the counterpart of the
Gradle task `Exec`. It is eligible for the build cache only after an opt-in with
`outputs.cacheIf`. Gradle stores or restores a result only when the build cache
is enabled. See [the cache page](../concepts/plugin-cache.mdx).

Properties:

- `launcher`: the launcher that composes the tool.
- `executable`: the name of the tool, looked up in the composed `PATH`. The
  default is the default executable of the launcher.
- `args`: literal arguments. The method `args(Object...)` appends to it.
- `argumentProviders`: the way to pass files that move with the project.
- `environment`: the variables of the child. The method
  `environment(name, value)` sets one.
- `passEnvironment`: names of daemon variables the child inherits. The values
  are not tracked.
- `workingDir`: the default is the project directory.
- `standardInputFile`, `standardOutputFile` and `errorOutputFile`.
- `ignoreExitValue`: tolerates a non-zero exit value. The default is false.
- `executionResult`: a provider of an `OcxExecResult`, set after the task
  ran. It is empty when the task did not run, as after `UP-TO-DATE` or
  `FROM-CACHE`.

The task refuses a name that starts with `OCX_` in `environment` and in
`passEnvironment`. It also refuses `PATH` in `environment`. Use
`passEnvironment("PATH")` to append the daemon `PATH`. The
[exceptions](#exceptions) list the other refused names.

## The service OcxService {#service}

`OcxService` is the shared service of the build. Its name is `sh.ocx`. A
custom task or a worker reaches it with `@ServiceReference(OcxService.NAME)`.

- `exec(launcher, action)`: runs a tool. The block is an `OcxExecSpec` with
  the same settings as `OcxExec`, and the call is thread-safe. The `workingDir`
  starts as the project directory of the launcher, not the directory Gradle
  started in. A failed run names no task, because the call has none, while
  `OcxExec` names its own.
- `environment(launcher)`: reads the `ocx` environment report at execution
  time and returns an `OcxEnvironment`.

## OcxExecResult {#result}

- `getExitValue()`: the exit value of the tool.
- `assertNormalExitValue()`: throws an `OcxToolException` when the exit value
  is not zero. It returns the result otherwise.

## Lifecycle tasks {#tasks}

The plugin registers four tasks in the root project. They are in the task group
`ocx`:

- `ocxVerify`: runs `ocx lock --check`. It fails when `ocx.lock` does not
  match `ocx.toml`. It is up to date while both files are unchanged. When the
  project has the `lifecycle-base` plugin, `check` depends on it.
- `ocxLock`: runs `ocx lock`, which resolves `ocx.toml` and writes
  `ocx.lock`.
- `ocxPull`: installs the locked tools into the `ocx` store, for the groups
  of the extension. It does not pull a package launcher or a group that only a
  launcher names.
- `ocxProvision`: downloads the `ocx` binary into the plugin cache when
  `sh.ocx.download` is true, see [Find or download ocx](#provision).

Every `OcxExec` task of the root project is ordered after `ocxLock` and
`ocxPull` with `mustRunAfter`. Neither is run by the task, and tasks of other
projects get no ordering. `ocxLock`, `ocxPull` and `ocxVerify` pass the session
values to `ocx`. The plugin logs the stderr of the commands `lock`, `pull` and
`lock --check` at INFO level, so `gradle --info` shows it.

## Gradle properties {#properties}

Put the properties in `gradle.properties` or pass them with `-P`.

```properties-run
# doc: binary-properties.properties
# Optional: the ocx binary to run; else OCX_BINARY_PIN, else PATH.
sh.ocx.binary=/opt/ocx/bin/ocx
# Optional: allow the task ocxProvision to download ocx.
sh.ocx.download=true
```

A relative path in `sh.ocx.binary` is refused. The plugin cache is
`caches/sh.ocx` in the Gradle user home.

## Find or download ocx {#provision}

<!-- markdownlint-disable MD013 -->
| Setting | Effect |
| --- | --- |
| `sh.ocx.binary` | Property: the absolute path of the binary. It wins. |
| `OCX_BINARY_PIN` | Variable: the binary when the property is unset. |
| `PATH` | The binary when neither of the two above is set. |
| Plugin cache | The binary that `ocxProvision` downloaded earlier. |
| `sh.ocx.download` | Property: lets `ocxProvision` download. The default is false. |
| `ocxProvision` | Task: downloads `ocx` into the cache. It fails without `sh.ocx.download` and with `--offline`. |
<!-- markdownlint-enable MD013 -->

The first four rows are the sources of the binary, in search order. A tool task
never downloads.

The plugin has no Gradle property for the mirror, the dist URL, the CA bundle or
the version. They reach a download only through the `OCX_INSTALL_*` variables in
the environment of the Gradle daemon: `OCX_INSTALL_MIRROR_URL`,
`OCX_INSTALL_DIST_URL`, `OCX_INSTALL_CA_BUNDLE`, `OCX_INSTALL_VERSION` and
`OCX_INSTALL_FORCE`. A value set with `ocx { session { ... } }` does not reach
the download. The [options table](../library/provide-ocx.mdx#options) of the
library lists each variable.

## Exceptions {#exceptions}

- `OcxCommandException` (a `GradleException`): `ocx` itself failed, or no
  usable `ocx` was found. It has `command`, `exitCode`, `detail`, `category`
  and `retryable`. For a failure before any command, `command` is null and
  `exitCode` is -1. The library exception is the cause. Branch on the
  exit code and the detail, not on the message.
- `OcxToolException` (a `GradleException`): the tool exited with a non-zero
  value and the task did not ignore it. It has `exitValue`, `executable` and
  `toolDisplayName`.
- `InvalidUserDataException`: the build script is wrong, for example
  `launcherFor` with no binding, a `capture` with no launcher, or a session
  name that is a secret.
- `IllegalArgumentException`: a name in `environment` or
  `passEnvironment` is refused (an `OCX_` name, `PATH` in `environment`, or an
  empty name or one with `=`, `:` or NUL), or `sh.ocx.binary` is not an
  absolute path.
