<!-- doc_type: reference -->

# Installer and setup inputs

This page lists every input that the `ocx` installer and `ocx self setup`
evaluate. It states what the library and the Gradle plugin do with each one. It
gives no steps.

The installer works in two steps. It downloads a verified binary, then hands off
to `ocx self setup`. The library does the first step with `Provision` and never
runs the second. A caller runs the second on purpose with the generated
commands. The plugin runs neither.

## Download inputs {#download}

A setter of `ProvisionOptions` beats the variable, which beats the default. In
the plugin, a Gradle property beats the variable in the environment of the
Gradle daemon, which beats the default. A blank property or an empty variable
counts as unset. A row with `none` has no installer input: the SDK adds it.

<!-- markdownlint-disable MD013 -->
| Input | Library | Gradle plugin |
| --- | --- | --- |
| `OCX_INSTALL_VERSION`, `--version` | `withVersion`, same variable | `sh.ocx.download.version`: an exact version only |
| none | `withChannel`: `STABLE` or `NEXT`, when no exact version is set | `sh.ocx.download.channel` |
| none | `withMinVersion`: the lowest acceptable core version | `sh.ocx.download.minVersion` |
| `OCX_INSTALL_DIST_URL` | `withDistUrl`, same variable. https only. | `sh.ocx.download.distUrl` |
| Pinned dist URL | A dist URL whose path ends in `<sha256>.json`: the SDK hashes the manifest and compares it with the name. Any other manifest is trusted as far as its https connection. | `sh.ocx.download.distUrl`, same rule |
| `OCX_INSTALL_MIRROR_URL` | `withMirrorUrl`, same variable. Archives come from `<mirror>/<tag>/<filename>`. | `sh.ocx.download.mirrorUrl` |
| `OCX_INSTALL_CA_BUNDLE` | `withCaBundle`, same variable. A PEM file or PEM text that replaces the trust roots. | `sh.ocx.download.caBundle` |
| `OCX_EXTRA_CA_CERTS` | No trust source. `Found.toOcx()` sets it from the bundle after a download, unless the environment names one. | The child gets it from the bundle when the binary is the downloaded one, unless the session or the daemon sets it. |
| `OCX_INSTALL_FORCE` | `withForce`, same variable. True: `1`, `true`, `yes` and their `TRUE`/`True` forms. | `sh.ocx.download.force`: `true` or `false` only |
| `OCX_BINARY_PIN` | `withBinary` beats the variable. The pin is an absolute path. | `sh.ocx.binary`, then the variable |
| `PATH`, `Path` | The directories searched for `ocx`. `Path` is the Windows spelling. | The environment of the daemon |
| `XDG_CACHE_HOME`, `HOME`, `LOCALAPPDATA` | The cache root. `withCacheDir` beats them. | none: the cache is `caches/sh.ocx` of the Gradle user home |
| `HTTPS_PROXY`, `https_proxy`, `ALL_PROXY`, `all_proxy`, `NO_PROXY`, `no_proxy`, `https.proxyHost`, `https.proxyPort`, `https.proxyUser`, `https.proxyPassword`, `http.nonProxyHosts`, `java.net.useSystemProxies` | The proxy of the download. `https.proxyHost` beats the variables and `NO_PROXY`. The other properties apply only when no variable names a proxy. `HTTP_PROXY` is not read. | The environment and the JVM properties of the daemon |
| `os.name`, `os.arch` | The JVM values pick the release target. | The JVM of the daemon |
| none | `withEnvironment`: the snapshot every variable is read from | none |
<!-- markdownlint-enable MD013 -->

The [options table](../library/provide-ocx.mdx#options) of the download guide
gives each default.

## Setup inputs {#setup}

`ocx config setup` writes only the managed-config seed and its snapshot, and
touches no profile. `ocx self setup` also writes the shell profiles and the
session `PATH`. With nothing configured, `config setup` is a usage error (exit
64) and `self setup` is a no-op. The SDK runs neither on its own. A caller
runs `Ocx.selfSetup(SelfSetupArgs)` or `Ocx.configSetup(ConfigSetupArgs)`.

A setter writes the input for that run, and the run keeps what it writes in the
file. A [session variable](#session) is the same input for one invocation. On a
setup run `ocx` reads it as the flag of the same name. On any other command it
persists nothing.

<!-- markdownlint-disable MD013 -->
| Input | What setup does with it | Library route |
| --- | --- | --- |
| `VERSION` | `self setup` installs this release: a tag, `sha256:<hex>` or `tag@sha256:<hex>`. The default is the latest. | `SelfSetupArgs.withVersion`. It is no `ProvisionOptions` setter. |
| `--managed-config`, `OCX_MANAGED_CONFIG` | Both commands fetch a snapshot, then write the `[managed]` seed to `config.toml`. An empty flag (`withManagedConfig("")`) clears both. An empty variable is unset. | `SelfSetupArgs.withManagedConfig`, `ConfigSetupArgs.withManagedConfig`, `PublicEnv.OCX_MANAGED_CONFIG` |
| `--hook`, `--no-hook`, `OCX_NO_HOOK` | `self setup` writes `[shell] hook` as true or false. With neither flag the key stays. | `SelfSetupArgs.withHook`, `SelfSetupArgs.withNoHook`, `PublicEnv.OCX_NO_HOOK` |
| `--completion`, `--no-completion`, `OCX_NO_COMPLETION` | `self setup` writes `[shell] completions` as true or false. With neither flag the key stays. | `SelfSetupArgs.withCompletion`, `SelfSetupArgs.withNoCompletion`, `PublicEnv.OCX_NO_COMPLETION` |
| `--toolchain-activate`, `OCX_TOOLCHAIN_ACTIVATE` | `self setup` writes `activate` (`env`, `bin` or `none`) to `$OCX_HOME/ocx.toml`. | `SelfSetupArgs.withToolchainActivate`, `PublicEnv.OCX_TOOLCHAIN_ACTIVATE` |
| `--profile` | `self setup` writes the managed block to these files, not the detected ones. Persisted as `[shell] profiles`. | `SelfSetupArgs.withProfile` |
| `--no-profile` | `self setup` writes no profile block. Env files and the session `PATH` are still written. | `SelfSetupArgs.withNoProfile` |
| `--no-modify-path`, `OCX_NO_MODIFY_PATH` | `self setup` touches neither a profile nor the session `PATH`. Persisted as `[shell] modify_path = false`. | `SelfSetupArgs.withNoModifyPath`, `PublicEnv.OCX_NO_MODIFY_PATH` |
| `--dry-run` | Both commands report the intended actions and write nothing. | `SelfSetupArgs.withDryRun`, `ConfigSetupArgs.withDryRun` |
| `--force` | Both commands overwrite a managed block that carries user edits. Without it both report `skipped_dirty`, and `self setup` exits 81. | `SelfSetupArgs.withForce`, `ConfigSetupArgs.withForce`. They are no `ProvisionOptions` setter. |
| `OCX_EXTRA_CA_CERTS` | `self setup` persists a corporate CA, a path or PEM text, as `extra_ca_certs_pem` before the bootstrap. `config setup` does not. | `PublicEnv.OCX_EXTRA_CA_CERTS`. No setter. |
| `OCX_HOME` | Both commands read and write `config.toml` below it. `self setup` also writes the env files and `ocx.toml`. | `PublicEnv.OCX_HOME`. No setter. |
<!-- markdownlint-enable MD013 -->

The managed config has three routes, and a flag beats the variable, which beats
an existing seed:

- A session variable for one invocation:
  `Session.empty().withVar(PublicEnv.OCX_MANAGED_CONFIG, ref)`.
- `ConfigSetupArgs.withManagedConfig` persists it and touches no profile.
- `SelfSetupArgs.withManagedConfig` adopts it as part of a full setup.

The plugin has no task for either command. Inside `ocx { session { ... } }`, the
call `put(PublicEnv.OCX_MANAGED_CONFIG, ref)` sets the variable. It reaches
every `ocx` call the plugin makes, as [the session section](plugin.md#session)
says.

## Session variables {#session}

A session sets these variables for one client, as [the session
guide](../library/session.mdx#apply) shows. Each is a constant of
[`PublicEnv`](api:sh.ocx.sdk.PublicEnv) with the same name. A download reads
none of them.

<!-- markdownlint-disable MD013 -->
| Variable | Effect |
| --- | --- |
| `OCX_HOME` | The data root of `ocx`, else `~/.ocx`. `Provision` keeps its own cache. |
| `OCX_MANAGED_CONFIG` | An OCI reference that overrides `[managed].source` for one invocation. |
| `OCX_OFFLINE`, `OCX_FROZEN`, `OCX_REMOTE` | No network, tag resolution frozen to the local index, or the remote index by default. |
| `OCX_PATCHES`, `OCX_PATCH_SNAPSHOT` | The resolved patches as JSON, and the snapshot whose digests win over tag lookups. |
| `OCX_BLOB_DIR`, `OCX_BLOB_CACHE_DIR` | Read-only blob directories searched first, and where fetched blobs are kept. |
| `OCX_ALLOW_YANKED` | Allows a tag that resolves to a yanked index entry. |
| `OCX_DEFAULT_REGISTRY` | The registry a bare identifier resolves under. |
| `OCX_TELEMETRY` | The switch for usage telemetry. |
<!-- markdownlint-enable MD013 -->

## Inputs with no effect {#ignored}

None of these changes a download: the installer or the JDK owns it, or the SDK
takes no value from it.

<!-- markdownlint-disable MD013 -->
| Variable | Why it changes nothing |
| --- | --- |
| `OCX_INSTALL_QUIET`, `NO_COLOR` | The SDK prints nothing. |
| `OCX_INSTALL_PRINT_PATH` | `download` returns a `Found`. |
| `OCX_INSTALL_NO_SMOKETEST` | The acceptance check always runs. |
| `OCX_INSTALL_DOWNLOADER` | The HTTP client of the JDK downloads. |
| `OCX_INSTALL_REPO` | The URLs come from the manifest. |
| `OCX_INSTALL_NO_SETUP`, `OCX_NO_MODIFY_PATH`, `GITHUB_PATH` | The SDK never runs setup, edits `PATH` or a profile, or writes outside its cache. A caller sets `OCX_NO_MODIFY_PATH` for a setup [run](#setup). |
| `TMPDIR` | Staging lives in the cache root. |
| `SSL_CERT_FILE` | The installer sets it for an `ocx` older than 0.7.0, which the SDK refuses. |
| `user.name` | A `-D` option could change it, so the SDK never takes the identity from it. |
| `jdk.http.auth.tunneling.disabledSchemes` | The JDK reads it. The `PROXY_AUTH` message only names it. |
<!-- markdownlint-enable MD013 -->

## Baked-in defaults {#embedded}

The installer can carry four baked-in values: the dist URL, the mirror URL, the
CA bundle and the managed config. It reads each in this order: the environment,
the baked-in value, the built-in default. The baked-in managed config applies
only when `OCX_MANAGED_CONFIG` is empty.

The SDK has no baked-in tier. An organisation sets the variables. It can also
set the Gradle properties in the `gradle.properties` of the Gradle user home,
or with `-P` on the command line. A third route wraps `ProvisionOptions` in
its own code.
