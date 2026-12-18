<!-- doc_type: reference -->

# Library reference

This page lists the names, defaults and variables of the library `ocx-sdk`.
It states facts and gives no steps.

## Coordinates and module name {#coordinates}

| Item | Value |
| --- | --- |
| Maven coordinates | <!-- fact: coordinates --> `sh.ocx:ocx-sdk` |
| Module name | `sh.ocx.sdk` |
| Java floor | <!-- fact: java-floor --> `17` |
| Tested `ocx` | <!-- fact: tested-ocx --> `0.7.0` |

No release exists yet, so this page states no version of the coordinates.

The module requires `java.net.http` and `jdk.security.auth`. The JSpecify
annotations are compile-time only. The library has no other runtime
dependency.

## Packages {#packages}

The module exports six packages. Every package is null-marked: a value is
never null unless its declaration says `@Nullable`.

- `sh.ocx.sdk` holds the client `Ocx` with one method per command, the `Args`
  classes, `Outcome`, `Raw`, `Streamed`, `Limits`, `CancelToken` and the
  exception classes that start with `Ocx`. Generated.
- `sh.ocx.sdk.types` holds the structs, open enums and unions of the `ocx`
  contract. Generated.
- `sh.ocx.sdk.json` holds the JSON tree the types decode from and write to:
  `Json`, `JsonValue`, `JsonObject`, `JsonArray` and the scalar classes.
  Generated.
- `sh.ocx.sdk.session` holds `Session`, an ordered list of environment pairs
  for the children of an `Ocx`. Hand-written.
- `sh.ocx.sdk.retry` holds `RetryPolicy` and `Sleeper`, the retry of a failed
  call. Hand-written.
- `sh.ocx.sdk.provision` holds `Provision` and `ProvisionOptions`, which find
  or download an `ocx` binary. Hand-written.

## Generated commands {#commands}

`Ocx` has one method for each `ocx` command. Fixed rules give the names.

- The path words of the command, in lower camel case, are the method name:
  `package install` becomes `packageInstall`.
- The same words in Pascal case plus `Args` are the argument class:
  `PackageInstallArgs`.
- A required argument is a constructor parameter of the `Args` class:
  `new PackageInstallArgs(packages)`.
- An optional argument is a `with` setter named after the argument:
  `withSelect(true)`.
- A command with no required argument also has a method without parameters:
  `status()` next to `status(StatusArgs)`.
- A command that runs a child process has a second method that takes a
  `Stdio` and returns a `Streamed`: `packageExec(args, stdio)`.
- When the lower camel case name is a Java keyword or equals a member of
  `Ocx`, `Command` is appended: `import` becomes `importCommand`.

These members belong to the client and are not commands: `of`, `discover`,
`withEnv`, `withSecretEnv`, `withoutEnv`, `withGlobals`, `withLimits`,
`withCancel`, `withStderrHandler`, `withWorkingDir`, `getBinary` and
`handshake`.

The generator writes this layer and the repository commits it. The check
`sdkgen:check` fails on any difference between the committed tree and a fresh
run of the generator.

## Environment variables {#environment}

Two readers of the process environment exist, one for each job.

### The child process {#environment-child}

The client starts `ocx` with the environment of the parent process. It then
applies the changes of the caller (`withEnv`, `withSecretEnv` and
`withoutEnv`) in order. Last, it writes `OCX_BINARY_PIN` with the path of the
binary it started. That write replaces an entry of the same name in any letter
case.

A `Session` also sets variables for the child. Each name comes from the
generated `PublicEnv` class, which lists the public variables of the `ocx`
contract, for example `PublicEnv.OCX_CONFIG`. The session never reads, trims
or converts a value.

### Provisioning {#environment-provision}

`Provision` reads only the variables of a fixed list. It copies them at the
moment of the call. On Windows it looks names up without regard to letter case.
A setter on `ProvisionOptions` wins over the variable of the same job.

The list is the column Variable of the options table in [Choose where the
binary comes from](../library/provide-ocx.mdx#options). The same table gives
the setter, the default and the effect of each variable. [A second
table](../library/provide-ocx.mdx#ignored) names the installer variables that
the SDK ignores.

## The dist manifest {#dist-manifest}

A download reads one JSON document, the dist manifest, from the dist URL. The
SDK reads schema 1 and ignores properties it does not know:

```json
{
  "schema": 1,
  "latest": { "version": "0.7.0" },
  "latest_next": null,
  "releases": [
    {
      "version": "0.7.0",
      "target": "x86_64-unknown-linux-gnu",
      "url": "https://downloads.example.com/v0.7.0/ocx-x86_64-unknown-linux-gnu.tar.gz",
      "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
      "tag": "v0.7.0",
      "filename": "ocx-x86_64-unknown-linux-gnu.tar.gz"
    }
  ]
}
```

- A schema other than 1, a document that is no object and a `releases` value
  that is no array fail with kind `MANIFEST`.
- `latest` and `latest_next` hold an object with a `version`. A download with a
  channel follows the pointer. A pointer that is null or missing fails with
  kind `NO_RELEASE`.
- A row is picked by its exact `version` and its `target`. The targets are
  `x86_64` and `aarch64` with `unknown-linux-gnu`, `unknown-linux-musl`,
  `apple-darwin` or `pc-windows-gnullvm`. On Windows, `pc-windows-msvc` is the
  fallback.
- A row needs the strings `target`, `url`, `sha256`, `tag` and `filename`. The
  `url` uses https. The `sha256` has 64 hex characters. `tag` and `filename`
  are plain names of letters, digits, `.`, `_`, `+` and `-`.
- The `filename` ends in `.tar.gz` or `.zip`, or the download fails with kind
  `UNSUPPORTED_ARCHIVE`. The archive holds one `ocx` file, or `ocx.exe` on
  Windows, at the top or below `ocx-<target>/`.
- The manifest may not pass 1 MiB and the archive may not pass 256 MiB.

### What the sha256 check covers {#sha256}

The SDK hashes the archive it downloaded and compares the digest with the
`sha256` of the row. A difference fails with kind `CHECKSUM_MISMATCH` and
installs nothing. The check holds for a mirror too, because the digest comes
from the manifest and not from the mirror.

The check does not cover the manifest. One case differs: a dist URL whose file
name is `<sha256>.json`. The SDK hashes the body and compares it with the name,
so the digests of its rows are pinned with it. Any other manifest is trusted as
far as its https connection.

A cache entry holds a record of the archive digest and of the binary digest.
The SDK reuses the entry only when both still match.

## Stability policy {#stability}

- An API-diff gate compares the library with the last release. While no
  release exists, the key `ocx-sdk.api-baseline` of `gradle.properties` is
  empty and the gate skips.
- A contract change that the `ocx` ledger calls additive gives a non-breaking
  release. A ledgered break gives a major release.
- A value the library was not generated for does not fail a decode. An unknown
  enum value or union variant is kept, and `unknownPointers()` reports it. An
  unknown property is ignored.
- The library refuses a binary whose `ocx version` answer carries no
  contract, and a binary whose contract version differs from its own. It
  compares no version number.

## API of single items {#api}

This page does not list single classes or methods. The Javadoc jar of each
release holds them: the file `ocx-sdk-<version>-javadoc.jar` next to the
library jar. Unpack it and open `index.html`.

To build the same pages from a checkout, run:

```sh
ocx exec -- task gradle:run -- :ocx-sdk:javadoc
```

Gradle writes the pages under `ocx-sdk/build/docs/javadoc`. No external URL
for the API exists yet.
