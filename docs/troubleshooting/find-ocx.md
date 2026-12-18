<!-- doc_type: troubleshooting -->

# The ocx binary is not found

Use this page when no `ocx` binary is found, or when a binary is found and
refused. Each block starts with the message as the library or the plugin
prints it. A word in angle brackets stands for a value that changes.

## Error: no ocx binary was found {#not-found}

This issue occurs when discovery finds no usable `ocx`. Discovery looks at
four places in this order. They are the binary set with
`ProvisionOptions.withBinary`, the path in `OCX_BINARY_PIN`, the first `ocx` on
`PATH`, and an entry of the SDK cache that an earlier download wrote. It never
downloads a binary.

<!-- error: sdk:OcxBinaryNotFoundException -->

`Ocx.discover` throws `OcxBinaryNotFoundException` when `PATH` holds no `ocx`
and `OCX_BINARY_PIN` is empty. `<where>` is `PATH (not set)` or the value of
`PATH`. The message reads:

```text
no ocx binary found in <where>; set OCX_BINARY_PIN to the binary or put ocx
on PATH
```

Install `ocx`, or set `OCX_BINARY_PIN` to the absolute path of a binary. To
download one on request, see
[Make sure an ocx binary exists](../library/provide-ocx.mdx).

<!-- error: sdk:NOT_FOUND -->

`Provision.discover` throws an `OcxProvisionException` of the kind
`NOT_FOUND` when no candidate is acceptable. One `; <path>: <reason>` part
follows for each candidate it turned down. `getRejected()` returns the same
list. The message reads:

```text
no acceptable ocx binary was found; <path>: <reason>. Install ocx, name a
binary with ProvisionOptions.withBinary or OCX_BINARY_PIN, or call
Provision.download
```

Read the reason of each path. A reason can be a version below the minimum, see
[the ocx binary is too old](ocx-version.md). It can also be `could not be
started`, or `exited with code <n>`. A set `OCX_INSTALL_VERSION` refuses every
binary of another version, and `latest` refuses all of them. Install a
supported `ocx`, name a binary, or call `Provision.download`.

<!-- error: plugin:OcxCommandException -->

<!-- error: plugin:OcxServiceState "No ocx found. Install ocx 0.7" -->

<!-- error: plugin:ExecRunner "no ocx binary was found" -->

<!-- error: plugin:CaptureValueSource "no ocx binary was found" -->

<!-- error: plugin:EnvironmentValueSource "no ocx binary was found" -->

The plugin throws an `OcxCommandException` when it finds no binary through
`sh.ocx.binary`, `OCX_BINARY_PIN`, `PATH` or the plugin cache and downloading
is off. `command` is null and `exitCode` is -1. The message reads:

```text
Could not run ocx tool '<tool>' for task '<task>': no ocx binary was found.
No ocx found. Install ocx 0.7, set sh.ocx.binary, or set sh.ocx.download=true.
```

<!-- error: plugin:OcxServiceState "ocxProvision to download it" -->

With `sh.ocx.download=true`, the second line reads:

```text
No ocx found. Run ./gradlew ocxProvision to download it, or install ocx and
set sh.ocx.binary.
```

<!-- error: plugin:OcxServiceState "Gradle is offline and no ocx" -->

With `--offline` and `sh.ocx.download=true`, it reads:

```text
Gradle is offline and no ocx is installed. Run ./gradlew ocxProvision online
once.
```

One code path shows this text whenever Gradle is offline, whatever
`sh.ocx.download` says.

Install `ocx`, or set `sh.ocx.binary` to its absolute path. See
[Gradle properties](../reference/plugin.md#properties).

## Error: a named ocx binary is refused {#rejected}

This issue occurs when you name a binary and it is not usable. A named binary
is the one of `ProvisionOptions.withBinary`, of `Ocx.of` or of
`OCX_BINARY_PIN`. Discovery does not look further when it is refused.

<!-- error: sdk:PIN_REJECTED -->

<!-- error: sdk:Discovery "OCX_BINARY_PIN must be an absolute path" -->

`Provision.discover` throws an `OcxProvisionException` of the kind
`PIN_REJECTED`. The reason can be that the value is not a path, that
`OCX_BINARY_PIN must be an absolute path`, or that the binary failed its
check. The message reads:

```text
<path> is rejected: <reason>. Name an acceptable ocx binary, or remove the
setting
```

Fix the value, or remove the setting so that discovery searches `PATH`.

<!-- error: sdk:OcxInvalidArgumentException -->

<!-- error: sdk:Ocx "the value is not a valid path" -->

`OcxInvalidArgumentException` reports every argument the library refuses
before it starts `ocx`. `getArg()` names the argument and `getReason()` says
why. For a value of `OCX_BINARY_PIN` that is not a path, the message reads:

```text
argument `OCX_BINARY_PIN` refused before ocx ran: the value is not a valid
path: <reason>
```

On Windows, `Ocx.of` also refuses a binary that is not a file named `*.exe`.
Set the variable to the absolute path of a binary, or unset it.

<!-- error: sdk:OcxSpawnException -->

<!-- error: sdk:Ocx "the ocx binary is not a file" -->

`Ocx.of(path)` throws `OcxSpawnException` when the path is no regular file.
The same exception reports other reasons after the text `cannot run ocx:`, for
example that the process could not be started. The message reads:

```text
cannot run ocx: the ocx binary is not a file: <path>
```

Pass the path of the binary, not of its directory.
