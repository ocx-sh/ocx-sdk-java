<!-- doc_type: troubleshooting -->

# A download failed

Use this page when `Provision.download`, `Provision.ensure` or the plugin task
`ocxProvision` fails. A word in angle brackets stands for a value that changes.

The library never downloads on its own. A download happens only when you call
`Provision.download`. It also happens when `Provision.ensure` finds no binary
or force is set (`ProvisionOptions.withForce` or `OCX_INSTALL_FORCE`), and when
the plugin property `sh.ocx.download` is true and you run `ocxProvision`.
Failures of finding a binary are on
[the binary is not found](find-ocx.md). Version checks are on
[the binary is too old](ocx-version.md).

Every option and variable that a download reads is in the table [Choose where
the binary comes from](../library/provide-ocx.mdx#options).

<!-- error: sdk:OcxProvisionException -->

Every failure of the library on this page is an `OcxProvisionException`. It
is unchecked and has no public constructor. Its message is the reason followed
by the next action, and every URL in it shows no user info, query or fragment.
`getKind()` returns the reason, `getPath()` the file, `getUrl()` the URL,
`getStatus()` the HTTP status and `getRejected()` the candidates that
discovery turned down.

Branch on the kind, never on the message. A `switch` over the kind keeps a
default branch, because a later release can add a kind.

## Error: the request failed {#request}

This issue occurs when the library cannot reach the distribution, or the
server refuses the request. The kinds below say why.

<!-- error: sdk:NOT_HTTPS -->

The kind is `NOT_HTTPS`. A URL, a redirect or a row of the manifest is not
https. Use an https URL for `OCX_INSTALL_DIST_URL` and
`OCX_INSTALL_MIRROR_URL`. The message reads:

```text
<url> is not an https URL. Use an https URL
```

<!-- error: sdk:URL_CREDENTIALS -->

The kind is `URL_CREDENTIALS`. A URL holds user info. Remove the user name and
the password from it. The message reads:

```text
<url> carries a user name or a password. Remove the user name and password
from the URL
```

<!-- error: sdk:NETWORK -->

The kind is `NETWORK`. The network failed, for example by a refused
connection, a timeout or a trust error. Check the connection, the proxy and
the trust roots, then retry. A mirror can be set as [the mirror
example](../ci/offline-and-mirrors.md#mirror) shows. The message reads:

```text
the request to <url> failed: <reason>. Check the connection, the proxy and
the trust roots, then retry
```

<!-- error: sdk:PROXY -->

The kind is `PROXY`. A proxy variable holds a value the library cannot use.
One cause is a value that is no proxy URL. Another is an `https://` proxy URL,
because only an `http://` proxy URL is supported. The message reads:

```text
the proxy setting is unusable: <reason>. Fix the proxy setting
```

<!-- error: sdk:PROXY_AUTH -->

The kind is `PROXY_AUTH`. The proxy demands Basic authentication, which the
JDK does not offer for tunnels. `getStatus()` returns 407. The message reads:

```text
the proxy answered 407 for <url>. The proxy demands Basic authentication,
which the JDK disables for tunnels; start the JVM with
-Djdk.http.auth.tunneling.disabledSchemes= (for a Gradle build, in
org.gradle.jvmargs, not a systemProp line)
```

Start the JVM with the option the message names. For a Gradle build, set it
in `org.gradle.jvmargs`, not in a `systemProp` line.

<!-- error: sdk:CA_BUNDLE -->

The kind is `CA_BUNDLE`. `OCX_INSTALL_CA_BUNDLE` or `withCaBundle` names a
file or text that holds no usable certificate. Name a PEM file, or PEM text,
with at least one certificate. The message reads:

```text
the CA bundle is unusable: <reason>. Name a PEM file or PEM text with at
least one certificate
```

<!-- error: sdk:HTTP -->

The kind is `HTTP`. The server answered with an error status. `getStatus()`
returns it. Check the URL and the server. The message reads:

```text
<url> answered with status <status>. Check the URL and the server
```

## Error: the manifest or the download is not usable {#manifest}

This issue occurs when the distribution manifest or the file it names is not
what the library expects.

<!-- error: sdk:MANIFEST -->

The kind is `MANIFEST`. The manifest is malformed. The reason can be that it
is not valid JSON, that its schema is not 1 or that a row has no sha256. Check
the dist URL against [the shape the SDK reads](../reference/library.md#dist-manifest).
The message reads:

```text
the manifest at <url> is unusable: <reason>. Check the dist URL; the manifest
is not one this SDK reads
```

<!-- error: sdk:NO_RELEASE -->

The kind is `NO_RELEASE`. The manifest holds no release for the version and
the platform. Name a version that has one with `OCX_INSTALL_VERSION`. The
message reads:

```text
no release matches: <reason>. Name a version that has a release for this
platform
```

<!-- error: sdk:CHECKSUM_MISMATCH -->

The kind is `CHECKSUM_MISMATCH`. The sha256 of the download differs from the
one the manifest names. Nothing is installed. Do not use the file. The message
reads:

```text
<url> has sha256 <actual> where <expected> was expected. The download is not
what the manifest names; do not use it
```

Check the distribution URL and the mirror. [What the check
covers](../reference/library.md#sha256) says which bytes the digest holds.

<!-- error: sdk:TOO_LARGE -->

The kind is `TOO_LARGE`. A response body, an archive entry count or a member
is larger than the cap. Do not use the input. Check the URL and the mirror.
The message reads:

```text
<what> exceeds the cap of <cap> bytes. The input is larger than the SDK
accepts; do not use it
```

<!-- error: sdk:UNSUPPORTED_PLATFORM -->

The kind is `UNSUPPORTED_PLATFORM`. The library knows no release target for
this operating system and architecture. Install `ocx` yourself and name it
with `OCX_BINARY_PIN`. The message reads:

```text
no ocx release exists for <os> on <arch>. Name a binary with OCX_BINARY_PIN
```

<!-- error: sdk:UNSUPPORTED_ARCHIVE -->

The kind is `UNSUPPORTED_ARCHIVE`. The file the manifest names is neither a
tar.gz nor a zip archive. Install `ocx` yourself and name it with
`OCX_BINARY_PIN`. The message reads:

```text
the archive <file> is neither tar.gz nor zip. The release uses an archive
format this SDK does not read
```

## Error: the archive or the cache is not usable {#cache}

This issue occurs when the library cannot unpack the download or cannot use
its cache directory.

<!-- error: sdk:ARCHIVE -->

<!-- error: sdk:TarGzMember "it holds no ocx file" -->

<!-- error: sdk:TarGzMember "it holds more than one ocx file" -->

<!-- error: sdk:ZipMember "it holds no ocx file" -->

<!-- error: sdk:ZipMember "it holds more than one ocx file" -->

The kind is `ARCHIVE`. The archive is malformed or holds no single `ocx`
member. The reason can be `it holds no ocx file` or `it holds more than one
ocx file`. Do not use the archive. Try the download again, or install `ocx`
yourself. The message reads:

```text
the archive is unusable: <reason>. The archive is not a release archive; do
not use it
```

<!-- error: sdk:CACHE -->

The kind is `CACHE`. The cache directory is untrusted, unusable or changed
under the call. Name a private directory that only your user can write with
`ProvisionOptions.withCacheDir`. The message reads:

```text
the cache is unusable: <reason>. Name a private cache directory with
ProvisionOptions.withCacheDir
```

<!-- error: sdk:IO -->

The kind is `IO`. Another file system step failed, for example the extraction
of the archive. Check the file system and the permissions of the cache
directory. The message reads:

```text
a file operation failed: <reason>. Check the file system and the permissions
```

## Error: the plugin could not download ocx {#plugin}

This issue occurs when the plugin task `ocxProvision` or a tool task fails
with a download error. The plugin throws an `OcxCommandException`, and the
`OcxProvisionException` is the cause. The message reads:

<!-- error: plugin:ExecRunner "the ocx download failed (" -->

```text
Could not run ocx tool '<tool>' for task '<task>': the ocx download failed
(<kind>).
<hint>
```

`<kind>` is the kind in lower case, for example `network`. Find the kind
above and follow its fix. The hint depends on the kind.

<!-- error: plugin:ExecRunner "The downloaded ocx does not match" -->

For `CHECKSUM_MISMATCH`:

```text
The downloaded ocx does not match its manifest sha256; nothing was installed.
```

<!-- error: plugin:ExecRunner "The proxy refused the ocx download" -->

For `PROXY_AUTH`:

```text
The proxy refused the ocx download. Set systemProp.https.proxyUser and
proxyPassword, use OCX_INSTALL_MIRROR_URL, or install ocx and set
sh.ocx.binary.
```

The plugin reads these credentials, but they do not lift the 407 alone. A
proxy that wants Basic authentication also needs
`-Djdk.http.auth.tunneling.disabledSchemes=` in `org.gradle.jvmargs`, as the
`PROXY_AUTH` entry above says.

<!-- error: plugin:ExecRunner "The ocx download failed. Install ocx" -->

For every other kind:

```text
The ocx download failed. Install ocx and set sh.ocx.binary, or fix the network
and run ./gradlew ocxProvision again.
```

A downloaded binary can fail the acceptance check, for example on its
version or contract. The plugin then names `sh.ocx.download` and not
`sh.ocx.binary`. The message reads:

<!-- error: plugin:ExecRunner "cannot be used" -->

```text
Could not run ocx tool '<tool>' for task '<task>': the ocx binary from
sh.ocx.download cannot be used.
Check the path <path>, or unset sh.ocx.download to let ocx be found elsewhere.
```

You can also install `ocx` and set `sh.ocx.binary`. See
[Gradle properties](../reference/plugin.md#properties).
