<!-- doc_type: how-to -->
<!-- doc_tier: integration -->

# Run behind a proxy, a mirror or with no network

This page shows how to point downloads at an approved source or use a binary
that is already installed.

## Before you start

- A JVM program that uses the library, or a build that applies the Gradle
  plugin `sh.ocx`.
- For a mirror: the URL of a copy of the `ocx` release files. The URL must use
  `https`.

## Which commands need a network

Only a download of the `ocx` binary uses the settings on this page. Your `ocx`
binary reaches the registry for its own commands, and these settings do not
change that.

- `Provision.discover` needs no network. It opens no connection.
- `Provision.download` needs the network. It fetches the dist manifest and one
  archive.
- `Provision.ensure` needs the network only when `discover` finds no binary,
  or when force is set.
- `ocxProvision` needs the network. It refuses to run when Gradle is offline.
- `ocxLock` and `ocxPull` call the registry.
- `ocxVerify` runs `ocx lock --check`. For the offline run, see [Keep a CI
  build on the tested tool versions](reproducible-builds.md).

## Use an ocx binary that is already installed

This route needs no download and works behind any proxy. Install `ocx` on the
machine, then name it:

- Library: set `OCX_BINARY_PIN` to the absolute path of the binary, or call
  `withBinary` on the options. Without either, `discover` takes the first
  `ocx` on `PATH`, then the cache.
- Plugin: set the Gradle property `sh.ocx.binary` to the path, for example in
  `gradle.properties`.

A binary that is named and unusable is an error. The library does not fall
back to a download then. This is the supported route for the plugin behind a
proxy or a mirror.

## Download from a mirror {#mirror}

Point the download at your own copy of the release files. Three options do
the job: the dist manifest URL, the mirror URL and the CA bundle of your
organization. Each has a setter and a variable, and the setter wins. The table
in [Choose where the binary comes from](../library/provide-ocx.mdx#options)
lists them with every other option.

The recipe has three steps:

1. Copy the archives of the release to `<mirror>/<tag>/<filename>`. The `tag`
   and the `filename` come from the rows of the dist manifest.
2. Publish a dist manifest that lists the rows. The `url` of a row may name
   any https address, because the mirror replaces it. The `sha256` must be
   the digest of the archive. [The dist manifest](../reference/library.md#dist-manifest)
   gives the shape.
3. Set `OCX_INSTALL_DIST_URL` and `OCX_INSTALL_MIRROR_URL`. Add
   `OCX_INSTALL_CA_BUNDLE` when the mirror uses a certificate of your own
   authority.

The example sets the same three options with the setters. It reads the values
from system properties. A test points them at a local https server, so the
example runs for real. The manifest row of that server names an address that
resolves nowhere, so the archive can only come from the mirror.

```java-run
// doc: provide-mirror-java
import java.nio.file.Path;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;

public class ProvideMirror {
    public static void main(String[] args) {
        String dist = System.getProperty("docs.dist", "https://dist.example.com/dist.json");
        String mirror = System.getProperty("docs.mirror", "https://mirror.example.com/ocx");
        String ca = System.getProperty("docs.ca", "/etc/ssl/internal-ca.pem");
        Path cache = Path.of(System.getProperty("docs.cache", "build/ocx-cache")).toAbsolutePath();
        ProvisionOptions options = ProvisionOptions.defaults()
                .withDistUrl(dist)
                .withMirrorUrl(mirror)
                .withCaBundle(ca)
                .withCacheDir(cache);
        Found found = Provision.download(options);
        System.out.println(found.getSource() + " " + found.getVersion());
    }
}
```

Kotlin and Groovy call the same methods.

The output has the source and the version:

```text
DOWNLOAD 0.7.0
```

The library checks the sha256 of the archive against the manifest. A mismatch
installs nothing. [What the check covers](../reference/library.md#sha256) says
which bytes the digest holds.

Rules for every URL:

- It must use `https`. Any other scheme fails before a connection opens.
- It must carry no user name or password.

The library never runs `ocx self setup` and never edits `PATH` or a profile.
The installer variables it ignores are in [the inputs
page](../reference/setup-inputs.md#ignored). The managed config and the offline
switch are session variables, and a download never reads them. [Set them on a
session](../library/session.mdx#managed-config).

For the plugin, set the Gradle properties of [the plugin
reference](../reference/plugin.md#provision). They beat the variables. Or export
the variables in the environment of the Gradle daemon, where `ocxProvision`
reads them.

## Set a proxy {#proxy}

The library picks the proxy in this order:

1. A non-empty JVM property `https.proxyHost`. Only with it do
   `https.proxyPort`, `https.proxyUser` and `https.proxyPassword` apply. The
   user and password answer proxy challenges. The JDK selector applies
   `http.nonProxyHosts`.
2. Otherwise the first variable that is set, in the order `https_proxy`,
   `HTTPS_PROXY`, `all_proxy`, `ALL_PROXY`. The value must be an `http://`
   URL. An `https://` proxy URL is refused, because the JDK client cannot use
   TLS to a proxy. `no_proxy` or `NO_PROXY` lists the hosts that bypass it.
3. Otherwise the JDK default selector, which reads `http.nonProxyHosts` and
   `java.net.useSystemProxies`.

`HTTP_PROXY` is not read.

In a Gradle build, set the JVM properties in `gradle.properties`:

```properties
systemProp.https.proxyHost=proxy.example.com
systemProp.https.proxyPort=3128
```

A proxy that refuses the download gives a hint. Set
`systemProp.https.proxyUser` and `systemProp.https.proxyPassword`, use
`OCX_INSTALL_MIRROR_URL`, or set `sh.ocx.binary`.
The credentials alone do not lift a 407 from a proxy that wants Basic
authentication. [The plugin could not download ocx](../troubleshooting/download.md#plugin)
names the JVM option that does.

## If the download still fails

See [A download failed](../troubleshooting/download.md) for the messages and
their causes.
