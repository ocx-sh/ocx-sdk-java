<!-- doc_type: explanation -->

# How the plugin works with the Gradle cache

This page explains how a tool run becomes a Gradle task that can be up to date
or restored from the cache.

## The idea

An `OcxExec` task is not cached by default. The build declares the inputs and
outputs of the tool, then opts in with `outputs.cacheIf`. The plugin supplies
the part of the input key that comes from `ocx`: the launcher.

A launcher is a value, `OcxLauncher`. It describes which tool runs and in which
conditions. It holds paths, but they are never part of the cache key.

## What the launcher adds to the key

| Input | Meaning |
| --- | --- |
| Mode | `project` or `package`. |
| Bindings | The bindings of `ocx.toml`; empty in package mode. |
| Groups | The groups of `ocx.toml`; empty means the default group. |
| Identifier | The identifier pinned by digest; package mode only. |
| Declaration files | `ocx.toml` and `ocx.lock`, with line endings normalised. |
| Host | `<os.name>/<os.arch>`; empty if the launcher is host-independent. |
| Patch snapshot | The content of the file that `OCX_PATCH_SNAPSHOT` names. |
| Settings | The `OCX_*` values that change what the tool sees. |

A line ending alone does not change the key. A checkout with CRLF and one with
LF give the same key.

A host-independent launcher leaves the host out. Use it when the tool output is
the same on every platform.

## What is never an input

These values change where bytes come from, never which bytes. They stay out of
the key:

- absolute paths, such as the location of `ocx.toml`,
- `OCX_HOME` and the blob directories,
- mirrors, the index and the default registry,
- the path of the `ocx` binary,
- credentials.

The plugin sorts every `OCX_*` name into a class. A name that no row matches
counts as a result setting. A new name can then cause a cache miss, but never a
wrong hit.

## Up to date and from cache

Gradle compares the key of a task with the key of its last run. An equal key and
unchanged outputs give `UP-TO-DATE`.

When the task opts in to the cache, an equal key also lets Gradle restore the
outputs from the build cache. The key holds no absolute path, so another
checkout, another user or another machine of the same host gets `FROM-CACHE`.
The key is relocatable.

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
These sources adopt an existing binary and never download one.

See [Read a tool's output while the build is
configured](../plugin/configuration-time.mdx) for how to use them.
