<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Run a tool as a cacheable build task

This page shows how to run a tool in a task that Gradle skips when nothing
changed and restores from the build cache.

The plugin needs Gradle 8.14.9 or later and Java 17 or later. For the first
working task, see [Run a pinned tool from a Gradle build](../start/plugin.mdx).
It holds the `exec-task` snippet, and this page does not repeat it. The launcher
in that snippet comes from [Declare the tools a build uses](tools.md).

## Use OcxExec

`OcxExec` is a task type. It runs one tool that `ocx` composes, as Gradle's
`Exec` does. It takes a launcher and no path to a binary. The launcher is also
an input of the task, so a change to the tool, to `ocx.toml` or to `ocx.lock`
makes the task run again.

- `launcher`: The tool handle from `ocx.launcherFor` or
  `ocx.launcherForPackage`.
- `executable`: A name looked up in the composed `PATH`. It defaults to the only
  binding of a project-mode launcher. Set it when the launcher has more than
  one binding, and always for a launcher from `ocx.launcherForPackage`.
- `args`: Literal arguments. A `File` renders as its path.
- `argumentProviders`: Files and other values that must stay relocatable.
- `standardInputFile`: The file that feeds standard input. Unset means empty
  input.
- `standardOutputFile`: The file that receives standard output. Unset means the
  task log.
- `errorOutputFile`: The file that receives the error output. Unset means the
  task log.
- `environment`: Variables of the child. Gradle tracks their values as inputs
  and stores them in the configuration cache entry. Pass a credential with
  `passEnvironment`.
- `passEnvironment`: Names of variables the child inherits from the Gradle
  daemon. Gradle does not track their values.
- `ignoreExitValue`: Tolerates a non-zero exit value. The default is `false`.
- `workingDir`: The working directory. It defaults to the project directory. It
  is not an input.

After the task runs, `executionResult` holds the result.

`environment` refuses `PATH` and every name that starts with `OCX_`. `ocx`
composes `PATH`, and the session sets the `OCX_*` values. See [Declare the tools
a build uses](tools.md). Both `environment` and `passEnvironment` also refuse a
name that is empty or holds `=`, `:` or a NUL character. On Windows, names are
compared without regard to case, so `environment` refuses `Path` and `ocx_home`
as well.

## Pass files as inputs

Pass a data file through `standardInputFile`, or through an argument provider.
Do not write its path into `args`. A literal path is a plain string. Gradle then
cannot see that the task reads the file, and it cannot tell when the file
changes. The task would skip when it should run.

`standardInputFile` is an input file, and Gradle compares it by content and not
by path. A task that reads the same bytes from another directory still hits the
cache. The same holds for `standardOutputFile`: the task declares it as an
output, so Gradle stores it and restores it after a clean.

## Opt in to the build cache

`OcxExec` is not cacheable by default. The plugin cannot know whether your tool
is deterministic or what it reads. You declare the inputs and outputs, then you
opt in with `outputs.cacheIf { true }`. The snippet on the
[quickstart](../start/plugin.mdx) does this.

Opt in only when the tool gives the same output for the same inputs. A tool that
reads the clock, the network or a file outside its declared inputs must stay
uncached.

## Share the cache across operating systems

The key of a launcher holds the host, as `<os.name>/<os.arch>`. A cached output
from Linux does not serve Windows, because the tool bytes can differ.

Set `hostIndependent` to leave the host out of the key. Do it only when the tool
gives the same bytes on every host. `jq` run on JSON text is such a tool. A tool
that prints its own platform, or a path, is not.

<!-- markdownlint-disable MD013 -->
```kotlin-run
// doc: host-independent.kotlin
val jq = ocx.launcherFor {
    bindings = listOf("jq")
    hostIndependent = true                // Linux entries then serve Windows: only when the bytes match
}
```
<!-- markdownlint-enable MD013 -->

```groovy-run
// doc: host-independent.groovy
def jq = ocx.launcherFor {
    bindings = ['jq']
    hostIndependent = true
}
```

The extension has the same property. Set it once to apply to every launcher of
the build. The default is `false`.

## What does not invalidate the task

The plugin tracks what changes the bytes the tool sees: the files of the
project, the result settings of the session, and the host. It does not track
what only changes how `ocx` fetches.

- `OCX_HOME` and the other store and cache paths.
- Mirrors and registry settings, such as `OCX_MIRRORS`.
- Offline and logging switches.
- Secrets, such as registry passwords. The plugin never stores them.
- `sh.ocx.binary` and `OCX_BINARY_PIN`. Another `ocx` binary does not change a
  locked tool.

A change to any of these keeps the cache entry. The digests in `ocx.lock` decide
which tool runs.

A change to a result setting is different. The plugin reads the ambient `OCX_*`
variables when Gradle fingerprints the task, so a new value of `OCX_PATCHES`
runs the task again. The configuration cache entry stays. See [Read a tool's
output while the build is configured](configuration-time.md#use-the-configuration-cache).
