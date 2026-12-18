<!-- doc_type: troubleshooting -->

# The plugin does not apply

Use this page when the plugin `sh.ocx` cannot be applied or loaded, or when a
build script uses it in a way the plugin refuses. A word in angle brackets
stands for a value that changes.

## Error: Java or Gradle is below the floor {#floor}

This issue occurs when the build runs on a Java or a Gradle version that the
plugin does not support. Neither case has a message of its own in the plugin
sources.

- Java: the floor is Java <!-- fact: java-floor --> `17`. The plugin is built
  for it. A Gradle daemon on Java 11 is refused when it resolves the plugin,
  and the output names Java 17, in the words of Gradle. Run Gradle on Java 17
  or later.
- Gradle: the floor is Gradle <!-- fact: gradle-floor --> `8.14.9`. The plugin
  does not check the Gradle version, so no message is promised below it, and
  no test runs a Gradle below it. Use that version or a later one.

See [Supported versions](../reference/compatibility.md) for the tested lines
and the highest Java version of each.

## Error: the plugin is loaded twice or not at all {#loading}

This issue occurs when another class loader registered the build service of
the plugin. It also occurs when no plugin is applied to the project of a task.

<!-- error: plugin:ServiceRegistration "loaded by more than one" -->

Two class loaders. The plugin throws a `GradleException`. The message reads:

```text
sh.ocx is loaded by more than one classloader. Declare it once in the root
project: plugins { id("sh.ocx") version "…" }
```

Two projects of the build load their own copy of the plugin. The second copy
finds the build service of the first and cannot use it. Declare the plugin
once, in the root project, with its version. Apply it in the subprojects
without a version.

<!-- error: plugin:OcxExec "needs the sh.ocx plugin" -->

No plugin. A task of the type `OcxExec` runs in a build where the plugin was
not applied, so the task finds no `OcxService`. The plugin throws a
`GradleException`. The message reads:

```text
OcxExec needs the sh.ocx plugin. Apply it with pluginManager.apply("sh.ocx").
```

Apply the plugin in the project that registers the task:
`pluginManager.apply("sh.ocx")`.

## Error: the build script is refused {#script}

This issue occurs when the build script gives the plugin a value it refuses.
The plugin checks the value when the script runs, before any `ocx` call.

<!-- error: plugin:LauncherFactory "is not pinned by digest" -->

An identifier without a digest. `launcherForPackage` accepts only an
identifier that is pinned by digest. The plugin throws an
`InvalidUserDataException`. The message reads:

```text
'<identifier>' is not pinned by digest: it must end in @sha256: and 64
lowercase hex characters. Run 'ocx package inspect --resolve <identifier>' to
read the digest to pin.
```

Run the command the message names, and add the digest to the identifier. See
[the extension](../reference/plugin.md#extension).

<!-- error: plugin:DefaultSession "is a secret" -->

A refused session name. `session.put` gets a secret name, or a name that the
plugin sets itself. The plugin throws an `InvalidUserDataException`. The
messages read:

```text
<name> is a secret: it cannot be a session setting. ocx reads it from the
inherited environment.
```

<!-- error: plugin:DefaultSession "is set by the plugin from the launcher" -->

```text
<name> is set by the plugin from the launcher: it cannot be a session
setting.
```

Remove the setting. Put a secret in the environment of the Gradle daemon,
where `ocx` reads it. A session value is stored in the configuration cache
entry, which is one more reason to keep a credential out of it. See
[Session](../reference/plugin.md#session).

<!-- error: plugin:ExecRunner "is not a name of the ocx" -->

A name that is no variable of `ocx`. The plugin throws an
`IllegalArgumentException`. The message reads:

```text
session variable '<name>' is not a name of the ocx environment manifest
```

A refused environment name. A task sets a name that starts with `OCX_`, or
sets `PATH` with `environment`, or uses a name that is empty or holds `=`, `:`
or a NUL character. On Windows, names are compared without regard to case.

The plugin throws an `IllegalArgumentException`. `<where>` is `environment` or
`passEnvironment`. The messages read:

<!-- error: plugin:EnvRules "ocx owns every OCX_ name" -->

```text
<where> name '<name>' is refused: ocx owns every OCX_ name. Set it through
ocx.session instead.
```

<!-- error: plugin:EnvRules "replaces the composed PATH" -->

```text
environment("PATH", ...) is refused: it replaces the composed PATH and drops
every package directory. Use passEnvironment("PATH") to append the daemon PATH
after the composed one.
```

<!-- error: plugin:EnvRules "changes the meaning of" -->

```text
<where> name '<name>' is refused: a name must not be empty or hold '=', ':' or
a NUL, because it changes the meaning of the --env token.
```

Set an `OCX_` variable through `ocx.session`. Use `passEnvironment("PATH")` to
append the daemon `PATH`. Rename a name that is empty or holds `=`, `:` or NUL.

## Error: the tool finished with a non-zero exit value {#tool-exit}

This issue occurs when the tool ends with a non-zero exit value and the task
does not ignore it. The error is in the tool, not in `ocx`.

<!-- error: plugin:OcxToolException -->

The plugin throws `OcxToolException`. It has `exitValue`, `executable` and
`toolDisplayName`. The message reads:

```text
Tool '<tool>' (via ocx package exec) finished with non-zero exit value <n>.
```

The text in the parentheses reads `ocx exec` for a project launcher. The
stderr of the tool can follow the first line.

<!-- error: plugin:ExecResultValue "The tool finished with" -->

`assertNormalExitValue()` of a result throws the shorter `The tool finished
with non-zero exit value <n>.`

Read the stderr of the tool. Set `ignoreExitValue` on the task when the exit
value is expected.
