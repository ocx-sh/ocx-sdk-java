<!-- doc_type: explanation -->

# How the plugin works with the Gradle cache

This page explains how a tool run becomes a Gradle task that can be up to date
or restored from the cache.

## The idea

An `OcxExec` task is not cached by default. The build declares the inputs and
outputs of the tool, then opts in with `outputs.cacheIf`. The plugin supplies
the part of the input key that comes from `ocx`: the launcher.

The opt-in makes the task eligible and forces nothing. `outputs.cacheIf { true }`
does not turn caching on. Gradle stores or restores a result only when the build
cache is enabled, through `--build-cache` or `org.gradle.caching=true`, and only
when the task declares its outputs. Without the opt-in, a task still skips as
`UP-TO-DATE` when its inputs are unchanged.

A launcher is a value, `OcxLauncher`. It describes which tool runs and in which
conditions. It holds file paths, but only the file contents and the names
`ocx.toml` and `ocx.lock` enter the key.

## What enters the cache key

The key of an `OcxExec` task holds the executable, the arguments and the
argument providers. It also holds the values of `environment`, the names of
`passEnvironment`, the flag `ignoreExitValue` and the content of the standard
input file. Gradle adds the implementation of the task and the names of its
outputs.

The launcher adds its own part:

| Input | Meaning |
| --- | --- |
| Mode | `project` or `package`. |
| Bindings | The bindings of `ocx.toml`; empty in package mode. |
| Groups | The groups of `ocx.toml`; empty means the default group. |
| Identifier | The identifier pinned by digest; package mode only. |
| Declaration files | `ocx.toml` and `ocx.lock` in full; project mode only. |
| Host | `<os.name>/<os.arch>`; empty if the launcher is host-independent. |
| Patch snapshot | The content of the file that `OCX_PATCH_SNAPSHOT` names. |
| Settings | The `OCX_*` values that change what the tool sees. |

In project mode the digest of the tool enters the key only through `ocx.lock`.
The lock file holds the digests of every tool, group and platform.

An edit of the lock for another tool therefore changes the key of every
project-mode launcher that reads the file. Each of those tasks misses the cache
once. A package launcher has no declaration files. Its identifier digest is its
tool identity, so a lock edit does not touch it.

A line ending alone does not change the key. A checkout with CRLF and one with
LF give the same key.

A host-independent launcher leaves the host out. Use it when the tool output is
the same on every platform.

### What is left out

These values change where bytes come from, never which bytes. They stay out of
the key:

- absolute paths, such as the location of `ocx.toml`, and the working directory,
- `OCX_HOME` and the blob directories,
- mirrors, the index and the default registry,
- the path and the release of the `ocx` binary,
- credentials,
- the values behind `passEnvironment`.

The plugin sorts every `OCX_*` name into a class. A name that no row matches
counts as a result setting. A new name can then cause a cache miss, but never a
wrong hit.

One thing breaks the rule that these values never change the bytes. Patch
companions and the content of managed configuration are in no key. Freeze the
companions with `ocx patch freeze` and set `OCX_PATCH_SNAPSHOT`: the snapshot
file then enters the key. The user configuration under `OCX_HOME` stays out.

### Up to date and from cache

Gradle compares the key of a task with the key of its last run. An equal key and
unchanged outputs give `UP-TO-DATE`.

When the task opts in and the build cache is on, an equal key also lets Gradle
restore the outputs from the build cache. The key holds no absolute path, so
another checkout, another user or another machine of the same host gets
`FROM-CACHE`. The key is relocatable.

## Where the tool comes from

The plugin never pulls a tool and never calls `ocx vendor`. `ocx` installs a
missing locked package into its own store when a task runs, as part of
`ocx exec` for project mode and `ocx package exec` for package mode. Gradle does
not fetch anything.

The tool is not an input or an output of the task. Its bytes never enter the
Gradle build cache. The digests of `ocx.lock` or the digest identifier of the
package stand for it, and both are content addressed.

A restored task starts no `ocx` process, so the machine that restores it needs
no tool in its store. A test restores a task in a copy of the project with an
empty `OCX_HOME` and a shared cache directory.

The task `ocxPull` is optional warm-up. It installs the locked tools of the
extension groups and is no input of any task. It does not pull a package
launcher.

## What a remote cache carries

A remote build cache carries task outputs only: the files that
`standardOutputFile` and `errorOutputFile` name. It never carries the tool, the
`ocx` store or `ocx.lock`. The plugin does nothing special for a local or a
remote cache. The tests of the plugin use a local directory cache.

Two machines share an entry when their keys are equal. The key has no path, so
the machines can differ in checkout location, user and `OCX_HOME`. They must
agree on the host, unless the launcher is host-independent, and on the content
of `ocx.toml` and `ocx.lock`.

## How strict the model is

Gradle does not sandbox a task. An `OcxExec` task can read any file the tool can
open. The working directory is not an input. A file that the tool reads and the
build does not declare is not in the key, so declaring every input is the
author's job. A task with an undeclared input can hit the cache with a stale
result.

The plugin makes the identity of the tool strict, not the reads of the tool. The
digest in `ocx.lock` pins the package, and the key holds that digest. The bytes
of the package are not tracked.

A chain of two tasks is ordinary Gradle content hashing. Task `B` reads the
output file of task `A` through a provider. Gradle then runs `A` first and adds
the content of that file to the key of `B`.

If `A` runs again and writes the same bytes, `B` stays up to date. If the bytes
differ, `B` runs. In a second checkout both tasks restore from the cache. A tool
that `ocx` pulled for `A` is no input or output of `B`.

A tool that a later task needs, such as a compiler, is not a Gradle toolchain,
and the plugin exposes no path to it. Give that task the launcher and run it
through `OcxExec` or `OcxService.exec`. A path from `ocx.environment` holds an
absolute store location. As a task input it breaks relocation, and as an
untracked value it leaves the tool out of the key.

Three gaps remain. Patch companions and managed configuration resolve live and
are in no key, unless `OCX_PATCH_SNAPSHOT` names a frozen snapshot. The values
behind `passEnvironment` are untracked, so a `PATH` that changes between
machines gives equal keys. The release of `ocx` is in no key either: a new
release under the same contract version may compose the environment differently
under an unchanged key. The plugin version is in the key through the task
implementation.

## The configuration cache

The launcher holds declared state only. The ambient `OCX_*` environment is read
when Gradle fingerprints a task, not when the build is configured. A change of a
result setting runs the task again and keeps the configuration cache entry. A
change of a transport or secret variable keeps both.

`OCX_PATCH_SNAPSHOT` is the one variable the plugin reads while it builds the
task graph, and only when the session holds no value for it. A change of it
configures the build again.

An ambient `OCX_*` name that the SDK does not list enters the key as a SHA-256
hash of its value, never as text. A session value that is not a secret is
stored in the configuration cache entry, so a credential never belongs in one.

Two features read a tool while the build is configured: `capture` and
`environment`. Each one is a Gradle value source. Gradle compares the new result
with the stored one. An unchanged result keeps the configuration cache entry.

These sources never download the `ocx` binary. `ocx` still installs a missing
tool package into its store while they run. With `--offline`, a missing package
fails the build, see [the offline
error](../troubleshooting/lock-and-offline.md#offline).

See [Read a tool's output while the build is
configured](../plugin/configuration-time.mdx) for how to use them.
