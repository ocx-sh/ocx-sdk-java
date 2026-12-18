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

- `OCX_BINARY_PIN`: the absolute path of the binary to use.
- `OCX_INSTALL_VERSION`: the version to download. Discovery accepts only a
  binary of that version. `latest` and `latest-next` name channels that only a
  download resolves, so discovery refuses every binary while one is set.
- `OCX_INSTALL_DIST_URL`: the URL of the distribution.
- `OCX_INSTALL_MIRROR_URL`: the URL of a mirror.
- `OCX_INSTALL_CA_BUNDLE`: a CA bundle for the download.
- `OCX_INSTALL_FORCE`: whether to download again.
- `OCX_EXTRA_CA_CERTS`: not a trust source of the download. After a download
  that trusted a CA bundle, the client passes the bundle to the `ocx` child under
  this name, unless you set it.

The list also holds `PATH`, `XDG_CACHE_HOME`, `HOME`, `LOCALAPPDATA`,
`HTTPS_PROXY`, `ALL_PROXY` and `NO_PROXY`, and the lower case spellings of the
proxy names. A setter on `ProvisionOptions` wins over the variable of the same
job.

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
