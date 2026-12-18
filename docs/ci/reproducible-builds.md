<!-- doc_type: how-to -->
<!-- doc_tier: integration -->

# Keep a CI build on the tested tool versions

This page shows how to fail a build when the lock drifts from the declaration
and how to run the build with no network.

## Before you start

- A build that applies the Gradle plugin `sh.ocx`, or a JVM program that uses
  the library.
- An `ocx.toml` that declares the tools, and an `ocx.lock` that records their
  digests.

## Commit the declaration and the lock

Commit `ocx.toml` and `ocx.lock` together. The lock pins every tool to a digest,
so CI installs the same bytes as your machine.

## Fail the build when the lock drifts

The plugin registers `ocxVerify` once, on the root project. It runs `ocx lock
--check`. The task `check` depends on it, so this command fails on a stale lock:

```sh
./gradlew check
```

`ocxVerify` fails in two cases:

- `ocx.toml` changed after `ocx.lock` was written. `ocx` reports the slug
  `lock_stale` and exit code 88.
- There is no `ocx.lock`. `ocx` reports the slug `lock_missing`.

The failure message names the fix: run `ocxLock` and commit the new `ocx.lock`.
The task `ocxLock` rewrites the lock only when you run it by name. No other task
runs it:

```sh
./gradlew ocxLock
```

For the messages and their causes, see [The lock is stale or the network is
off](../troubleshooting/lock-and-offline.md).

## Run the build with no network

Warm the `ocx` store once while the network is on, then run the rest of the job
offline:

```sh
./gradlew ocxPull
./gradlew check --offline
```

`ocxPull` installs the locked tools into the `ocx` store. With the Gradle switch
`--offline`, the plugin passes `--offline` to every `ocx` call. A tool that is
not in the store then fails, and the message tells you to run `ocxPull` once
without `--offline`.

The page [Run behind a proxy, a mirror or with no
network](offline-and-mirrors.md) covers mirrors and a binary that is already
installed.

## Run the library with no network

Set `OCX_OFFLINE` in a session. The session passes the value to every `ocx` call
of the client unchanged. Add it with `Session.withVar(PublicEnv.OCX_OFFLINE,
"true")` and apply it with `Session.applyTo`. The classes are
`sh.ocx.sdk.session.Session` and `sh.ocx.sdk.PublicEnv`.

The library refuses an `ocx` binary below 0.7.0. The client throws
`sh.ocx.sdk.OcxUnsupportedException` before it runs a command. If you see it,
see [The ocx binary is too old](../troubleshooting/ocx-version.md).

## Which commands need a network

| Command | Needs a network |
| --- | --- |
| `ocxVerify` | No. It reads `ocx.toml` and `ocx.lock` only. |
| `ocxLock` | Yes. It resolves `ocx.toml` and writes `ocx.lock`. |
| `ocxPull` | Yes, for a package that is not in the store yet. |
| `ocxProvision` | Yes. It downloads `ocx`; it fails with `--offline`. |
