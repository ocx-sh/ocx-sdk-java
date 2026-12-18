<!-- doc_type: troubleshooting -->

# The ocx binary is too old

Use this page when the library or the plugin refuses an `ocx` binary because
of its version or its contract. The library refuses before it runs any
command. A word in angle brackets stands for a value that changes.

## Error: the ocx version is below the minimum {#too-old}

This issue occurs when the `ocx version` answer of the binary carries no
contract, as old releases do. The message names the minimum version of the
library (`ocx-sdk.minimum-ocx` in `gradle.properties`).

<!-- error: sdk:OcxUnsupportedException -->

The library throws `OcxUnsupportedException`. `getFound()` and `getMinimum()`
return the two versions. The message reads:

```text
`ocx version` reports ocx <found>, which predates the contract that starts at
<minimum>; update ocx to <minimum> or later
```

Check the binary by hand:

```console
$ ocx version
0.7.0
```

Install `ocx` at the minimum version or above. See the install page at
[ocx.sh](https://ocx.sh). Then put it on `PATH`, or set `OCX_BINARY_PIN` to
its path.

The plugin wraps the same failure in an `OcxCommandException`. The message
reads:

<!-- error: plugin:ExecRunner "the ocx is too old" -->

<!-- error: plugin:ExecRunner "ocx, or set sh.ocx.binary" -->

```text
Could not run ocx tool '<tool>' for task '<task>': the ocx is too old.
The ocx from <source> is <found>, older than <minimum>. Install a newer ocx,
or set sh.ocx.binary.
```

`<source>` names where the plugin took the binary from. Install `ocx` at the
minimum version or above, or set `sh.ocx.binary` to a supported binary.

## Error: the contract of the binary does not match {#contract}

This issue occurs when the binary speaks another version of the contract than
the library was generated from. A binary above or below that version can cause
it. See [Supported versions](../reference/compatibility.md#ocx).

<!-- error: sdk:OcxContractMismatchException -->

The library throws `OcxContractMismatchException`. `<subject>` names the
report or the error document that carries the other version. The message
reads:

```text
<subject> is at contract version <found>, this SDK expects <expected>; update
ocx or the SDK so the two agree
```

Use the `ocx` release that the library supports, or update the library.

<!-- error: sdk:INCOMPATIBLE -->

<!-- error: sdk:Smoke "a batch file is never run" -->

`Provision` throws an `OcxProvisionException` of the kind `INCOMPATIBLE` when
a binary is refused after it ran. The reason names the contract, the version
or the platform that does not fit. A batch file is never run, so its reason
is `a batch file is never run`. The message reads:

```text
<path> is incompatible: <reason>. Use an ocx release this SDK supports
```

Install a supported release and name it with `OCX_BINARY_PIN`.

<!-- error: sdk:OcxDecodeException -->

The library throws `OcxDecodeException` when `ocx` prints a document that the
contract does not describe. The cause is a `JsonException`. The output can be
invalid UTF-8, or a document that is no JSON object. The message reads:

```text
ocx printed output the contract does not describe: <reason>; update ocx or
the SDK
```

Check the binary with `ocx version` and use a supported release.

The plugin wraps a contract mismatch in an `OcxCommandException`. The message
reads:

<!-- error: plugin:ExecRunner "the ocx contract does not match" -->

<!-- error: plugin:ExecRunner "this plugin needs v" -->

```text
Could not run ocx tool '<tool>' for task '<task>': the ocx contract does not
match.
The ocx from <source> speaks <subject> v<found>; this plugin needs v<expected>.
Install the ocx release the plugin's compatibility table names, or set
sh.ocx.binary.
```

Install the release that [Supported versions](../reference/compatibility.md#ocx)
names, or set `sh.ocx.binary`.
