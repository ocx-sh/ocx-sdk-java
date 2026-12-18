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

## Download from a mirror

Point the download at your own copy of the release files. Each options setter
and its variable do the same job. The setter wins.

- `withDistUrl` or `OCX_INSTALL_DIST_URL`: the URL of the dist manifest. The
  default is `https://setup.ocx.sh/dist.json`.
- `withMirrorUrl` or `OCX_INSTALL_MIRROR_URL`: archives come from
  `<mirror>/<tag>/<filename>`.
- `withCaBundle` or `OCX_INSTALL_CA_BUNDLE`: a PEM file path or PEM text. It
  replaces the trust store for the download.
- `withVersion` or `OCX_INSTALL_VERSION`: the version to install.
- `withForce` or `OCX_INSTALL_FORCE`: install a fresh binary even when an
  acceptable one exists.

Rules for every URL:

- It must use `https`. Any other scheme fails before a connection opens.
- It must carry no user name or password.
- The library checks the sha256 of the archive against the manifest. A
  mismatch installs nothing.

After a download that trusted a CA bundle, the library hands the bundle to the
`ocx` child as `OCX_EXTRA_CA_CERTS`. It does so unless your environment
already sets that variable.

The library reads no other `OCX_INSTALL_*` variable. The installer script
accepts `OCX_INSTALL_QUIET`, `OCX_INSTALL_PRINT_PATH`,
`OCX_INSTALL_NO_SMOKETEST`, `OCX_INSTALL_DOWNLOADER`, `OCX_INSTALL_REPO` and
`OCX_INSTALL_NO_SETUP`, and they change nothing here. The library never runs
`ocx self setup` and never edits `PATH` or a profile.

For the plugin, export the variables in the environment of the Gradle daemon.
`ocxProvision` reads them from there.

## Set a proxy

The library picks the proxy in this order:

1. The JVM properties `https.proxyHost` and `https.proxyPort`. With
   `https.proxyUser` and `https.proxyPassword` it answers proxy challenges.
   The JDK selector applies `http.nonProxyHosts`.
2. The first variable that is set, in the order `https_proxy`, `HTTPS_PROXY`,
   `all_proxy`, `ALL_PROXY`. The value must be an `http://` URL. An
   `https://` proxy URL is refused, because the JDK client cannot use TLS to
   a proxy. `no_proxy` or `NO_PROXY` lists the hosts that bypass it.
3. The JDK default selector, which honours `java.net.useSystemProxies`.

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
