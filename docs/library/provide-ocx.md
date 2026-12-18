<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Make sure an ocx binary exists {#provide-ocx}

This page shows how to find an installed ocx binary and how to download one on
request.

`Provision.ensure` adopts a binary that exists. It never edits `PATH` or a
profile, and it never runs `ocx self setup`. The SDK writes only to its own
cache directory.

## Find the binary {#find}

`Provision.ensure` looks for a binary in this order and takes the first one that
works:

1. The binary set with `ProvisionOptions.withBinary`.
2. The path in `OCX_BINARY_PIN`.
3. The first `ocx` on `PATH`.
4. An entry of the SDK cache that an earlier download wrote, newest version
   first.

A binary set with `withBinary` or `OCX_BINARY_PIN` is decisive. If it is
unusable, the call fails with kind `PIN_REJECTED` and does not try the other
places. If nothing works, `ensure` downloads one (see [Download a
binary](#download)).

The examples print the source and the version of the binary they adopt. The test
environment sets `OCX_BINARY_PIN`, so the source is `PIN`.

### Adopt in Java

```java-run
// doc: provide-adopt-java
import java.nio.file.Path;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;

public class ProvideAdopt {
    public static void main(String[] args) {
        Path cache = Path.of("build", "ocx-cache").toAbsolutePath();
        Found found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache));
        System.out.println(found.getSource() + " " + found.getVersion());
    }
}
```

### Adopt in Kotlin

```kotlin-run
// doc: provide-adopt-kotlin
import java.nio.file.Path
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions

fun main() {
    val cache = Path.of("build", "ocx-cache").toAbsolutePath()
    val found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache))
    println("${found.source} ${found.version}")
}
```

### Adopt in Groovy

```groovy-run
// doc: provide-adopt-groovy
import java.nio.file.Path
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions

def cache = Path.of('build', 'ocx-cache').toAbsolutePath()
def found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache))
println "${found.source} ${found.version}"
```

The output has the source and the version, for example:

```text
PIN 0.7.0
```

The source is one of `EXPLICIT`, `PIN`, `PATH`, `CACHE` or `DOWNLOAD`. Keep a
default branch in a `switch` over it, because a later release may add a value.

## Download a binary {#download}

A download happens only when you call `Provision.ensure` and no binary is found,
or when you call `Provision.download`. `Provision.discover` never opens a
connection. The download:

- uses https only. A URL or redirect that is not https fails with kind
  `NOT_HTTPS`.
- verifies the sha256 digest of the archive against the dist manifest before it
  installs anything.
- installs into the SDK cache and reuses an entry built from the same archive.

The cache root is the directory you pass to `withCacheDir`. Without it, the root
is `XDG_CACHE_HOME` or `~/.cache` on Linux, `~/Library/Caches` on macOS and
`%LOCALAPPDATA%` on Windows. The SDK writes below `<root>/ocx-sdk/v1`.

<!-- doc-norun: downloads ocx over https, ProvisionTest in ocx-sdk covers it -->

### Download in Java

```java-no-run
Path cache = Path.of("build", "ocx-cache").toAbsolutePath();
try {
    Found found = Provision.download(ProvisionOptions.defaults().withCacheDir(cache));
    System.out.println(found.getPath());
} catch (OcxProvisionException e) {
    if (e.getKind() == OcxProvisionException.Kind.CHECKSUM_MISMATCH) {
        System.out.println("the archive is corrupt");
    }
}
```

### Download in Kotlin

```kotlin-no-run
val cache = Path.of("build", "ocx-cache").toAbsolutePath()
try {
    val found = Provision.download(ProvisionOptions.defaults().withCacheDir(cache))
    println(found.path)
} catch (e: OcxProvisionException) {
    if (e.kind == OcxProvisionException.Kind.CHECKSUM_MISMATCH) {
        println("the archive is corrupt")
    }
}
```

### Download in Groovy

```groovy-no-run
def cache = Path.of('build', 'ocx-cache').toAbsolutePath()
try {
    def found = Provision.download(ProvisionOptions.defaults().withCacheDir(cache))
    println found.path
} catch (OcxProvisionException e) {
    if (e.kind == OcxProvisionException.Kind.CHECKSUM_MISMATCH) {
        println 'the archive is corrupt'
    }
}
```

<!-- /doc-norun -->

## Handle a failure {#failure}

Branch on `OcxProvisionException.getKind()`, never on the message. A later
release may add a kind, so keep a default branch. The kinds are listed in [the
download troubleshooting page](../troubleshooting/download.md). To use a mirror
or a CA bundle, or to run without a network, read [Offline builds and
mirrors](../ci/offline-and-mirrors.md).
