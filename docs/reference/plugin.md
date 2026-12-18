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

- `projectFile`: the project file. The default is `ocx.toml` in the settings
  directory. The plugin passes it to `ocx` as `--project`. The lock file
  `ocx.lock` is always its sibling.
- `groups`: the groups of `ocx.toml`. The default is empty, which means the
  default group.
- `hostIndependent`: when true, a launcher leaves `os.name` and `os.arch` out
  of its key. The default is false.
- `session`: the session settings, see [Session](#session).

Methods:

- `launcherFor(String...)`: one launcher for the named bindings of
  `ocx.toml`, in the groups of the extension. At least one binding is
  required.
- `launcherFor(Action)`: the same with a block. The block sets `bindings`,
  `groups` and `hostIndependent` for this launcher only. The class is
  `OcxToolSpec`.
- `launcherForPackage(String)`: one package, given as an identifier that ends
  in `@sha256:` and a digest. The shape is checked in the call.
- `capture(Action)`: runs a tool at configuration time and returns an
  `OcxCapture`. The block is an `OcxCaptureSpec` with `launcher`
  (required), `executable`, `args`, `environment`, `passEnvironment` and
  `ignoreExitValue`. The tool runs in the project directory, wherever Gradle
  started.
- `environment(Provider)`: reads the report of `ocx env --pinned` at
  configuration time. It returns a provider of an `OcxEnvironment`.
- `session(Action)`: configures the session.

Every launcher method returns a `Provider<OcxLauncher>`. Hand it to a task
as an input.

`OcxCapture` has `standardOutput` and `standardError`, each with
`asText` and `asBytes`, and `result`, a provider of an `OcxExecResult`.

`OcxEnvironment` has `entries`, `binaries` and `entrypoints`. Each entry has
`key`, `value`, `kind`, `separator` and `package`.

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
Gradle task `Exec`. It is not cached unless you opt in with
`outputs.cacheIf`.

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
  ran.

The task refuses a name that starts with `OCX_` in `environment` and in
`passEnvironment`. It also refuses `PATH` in `environment`. Use
`passEnvironment("PATH")` to append the daemon `PATH`. Both refuse a name that
is empty or holds `=`, `:` or a NUL character. On Windows, names are compared
without regard to case.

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
  of the extension.
- `ocxProvision`: downloads the `ocx` binary into the plugin cache when
  `sh.ocx.download` is true. A downloaded binary that fails the acceptance
  check is reported as a download problem that names `sh.ocx.download`.

Every `OcxExec` task runs after `ocxLock` and `ocxPull` when they are in the
build. `ocxLock`, `ocxPull` and `ocxVerify` pass the session values to `ocx`.
The plugin logs the stderr of the commands `lock`, `pull` and `lock --check` at
INFO level, so `gradle --info` shows it.

## Gradle properties {#properties}

- `sh.ocx.binary`: the absolute path of the `ocx` binary. A relative path is
  refused. The search order is this property, then `OCX_BINARY_PIN`, then
  `PATH`, then the plugin cache.
- `sh.ocx.download`: when true, `ocxProvision` downloads `ocx`. The
  default is to not download.

The plugin cache is `caches/sh.ocx` in the Gradle user home.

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
