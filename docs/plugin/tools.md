<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Declare the tools a build uses

This page shows how to declare tools by project file or by one pinned package.

The plugin needs Gradle 8.14.9 or later and Java 17 or later. If the build does
not apply the plugin yet, start with [Run a pinned tool from a Gradle
build](../start/plugin.mdx). If the plugin fails to apply, see [The plugin does
not apply](../troubleshooting/plugin-setup.md).

## Choose a mode

- Project mode, declared with `ocx.launcherFor`: the build has an `ocx.toml`, or
  it runs on more than one OS.
- Ad-hoc mode, declared with `ocx.launcherForPackage`: one tool is enough and
  you want to pin it by digest in the build file.

Both calls return a provider of a launcher. The launcher is the tool handle you
pass to a task. No process starts while Gradle configures the build.

## Declare tools in the project file

Project mode reads `ocx.toml` from the settings directory. The lock file
`ocx.lock` is always its sibling. The plugin composes the bindings you name.

The extension property `groups` picks the groups of `ocx.toml`. It is empty by
default, which means the default group. Set `projectFile` to use another file.

`ocx.launcherFor("jq")` returns a launcher for one binding. The block form takes
`bindings` and its own `groups`. A call with no binding fails with an error.

The snippet to copy is on [Run a pinned tool from a Gradle
build](../start/plugin.mdx).

## Pin one package

Ad-hoc mode takes one package identifier with its digest. The plugin checks the
shape of the identifier in the call, before the provider exists.

Replace `<64 hex>` with the digest of the package. A launcher from
`launcherForPackage` has no binding, so set `executable` on `OcxExec`.

```kotlin-run
// doc: adhoc.kotlin
val shellcheck = ocx.launcherForPackage(
    "ocx.sh/koalaman/shellcheck:0.10.0@sha256:<64 hex>")
```

```groovy-run
// doc: adhoc.groovy
def shellcheck = ocx.launcherForPackage(
    'ocx.sh/koalaman/shellcheck:0.10.0@sha256:<64 hex>')
```

Pin an image-index digest only for a tool that is the same on every platform. An
image-index digest serves every platform, and the registry may reclaim it after
a republish. For a build that runs on more than one OS, use project mode.

## Set where the ocx binary comes from

Two Gradle properties choose the binary. Put them in `gradle.properties` or pass
them with `-P`.

<!-- markdownlint-disable MD013 -->
```properties-run
# doc: binary-properties.properties
# Optional: the ocx binary to run; else OCX_BINARY_PIN, else PATH.
sh.ocx.binary=/opt/ocx/bin/ocx
# Optional: allow the task ocxProvision to download ocx.
sh.ocx.download=true
```
<!-- markdownlint-enable MD013 -->

The plugin adopts a binary in this order: `sh.ocx.binary`, then
`OCX_BINARY_PIN`, then `PATH`, then the cache of the plugin. The value of
`sh.ocx.binary` must be an absolute path. With `sh.ocx.download` set to `true`,
the task `ocxProvision` downloads `ocx` into the plugin cache. A tool task
never downloads: when it finds no binary, it fails and names `ocxProvision`.
Without `sh.ocx.download`, the plugin never downloads.

If a downloaded binary fails the acceptance check, the error names
`sh.ocx.download`.

## Set session values

Session values are `OCX_*` variables that every `ocx` call of the build carries.
You set them by generated name, so a misspelled name does not compile. The value
passes to `ocx` unparsed. A value that is a provider is read when the launcher
is read.

<!-- markdownlint-disable MD013 -->
```kotlin-run
// doc: session.kotlin
import sh.ocx.sdk.PublicEnv

ocx {
    session {
        put(PublicEnv.OCX_MIRRORS, providers.environmentVariable("CORP_OCX_MIRRORS"))
        put(PublicEnv.OCX_PATCHES, """{"registry": "patches.example.com/rules"}""")
    }
}
```
<!-- markdownlint-enable MD013 -->

<!-- markdownlint-disable MD013 -->
```groovy-run
// doc: session.groovy
import sh.ocx.sdk.PublicEnv

ocx {
    session {
        put(PublicEnv.OCX_MIRRORS, providers.environmentVariable('CORP_OCX_MIRRORS'))
        put(PublicEnv.OCX_PATCHES, '{"registry": "patches.example.com/rules"}')
    }
}
```
<!-- markdownlint-enable MD013 -->

The plugin refuses two kinds of name in the session and throws an error when you
call `put`:

- A secret, such as a registry password. `ocx` reads secrets from the inherited
  environment only.
- A name the plugin owns: `OCX_BINARY_PIN`, `OCX_PROJECT` and `OCX_NO_PROJECT`.
  The plugin sets them from the launcher.

Session values reach every `ocx` call of the build. That includes the lifecycle
tasks `ocxLock`, `ocxPull` and `ocxVerify`. A session value that is not a
secret is stored in the configuration cache entry, so never put a credential in
one.

## Apply the plugin in a multi-project build

Apply the plugin with its version in the root project only. A subproject applies
it by id, with no version. When two copies of the plugin load from different
classpaths, configuration fails with a message that names the `plugins` line of
the root project. The lifecycle tasks
`ocxVerify`, `ocxLock`, `ocxPull` and `ocxProvision` exist in the root project
only. They are in the task group `ocx`, so `gradle tasks` lists them.
