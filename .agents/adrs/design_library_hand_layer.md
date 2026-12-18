# Design: The hand-written layer of the Java SDK

- **Date:** 2026-12-18
- **Status:** Accepted, with ADR 0002
- **Related:** [ADR 0002, the hand-written layer](adr_0002_library_hand_layer.md) (contracts C-201 to C-226,
  scenarios S-201 to S-262); [ADR 0001, the generated layer](adr_0001_generated_java_layer.md) and its
  [design](design_generated_java_layer.md); [Gradle plugin design](design_gradle_plugin.md) section 13
- **Track:** T4 of `.agents/plans/program_java_sdk_bootstrap.md`

This is the working specification a builder implements from. Java below is a shape sketch: signatures and
Javadoc-level behaviour, never an implementation. Where a sketch and a contract disagree, the contract wins.

Path shorthand: `MAIN` = `ocx-sdk/src/main/java`, `TEST` = `ocx-sdk/src/test/java`, `OUT` =
`ocx-sdk/src/generated/java` (generated, ADR 0001), `RUST` = `../ocx-sdk-rust`.

Contents: [0 Sub-questions](#0-the-ten-sub-questions) · [1 Packages](#1-packages-and-files) · [2 Session](#2-session) · [3 Retry](#3-retry) ·
[4 Provision API](#4-provision-public-types) · [5 Discovery](#5-discovery-algorithm) ·
[6 Download](#6-download-algorithm) · [7 Archives](#7-archive-readers) · [8 Cache](#8-cache-layout-and-trust) ·
[9 Transport](#9-transport) · [10 Knobs](#10-knob-table) · [11 Errors](#11-errors) ·
[12 Three languages](#12-the-api-in-three-languages) · [13 Evolution](#13-evolution) · [14 Tests](#14-tests-and-gates) ·
[15 Family clauses](#15-family-clause-table) · [16 Plugin requirements](#16-plugin-requirements-l-1-to-l-15) ·
[17 Asks and divergences](#17-asks-of-adr-0001-and-named-divergences)

## 0. The ten sub-questions

ADR 0002 and this design answer ten sub-questions, labelled H1 to H10 in both files.

| Label | Sub-question | Answer | Section |
|---|---|---|---|
| H1 | Where does hand code live, and what does the module need? | `sh.ocx.sdk.session`, `.retry`, `.provision`; `requires java.net.http` and `requires jdk.security.auth` | 1 |
| H2 | How does a caller set session configuration? | `Session.empty().withVar(EnvName, String).withSecret(EnvName, String).applyTo(Ocx)` | 2 |
| H3 | How is a call retried? | `RetryPolicy.defaults().call(Supplier)` and `execute(Runnable)`; `shouldRetry`, `delay`; `Sleeper` | 3 |
| H4 | How is an existing binary adopted? | `Provision.discover(ProvisionOptions)`: explicit, pin, PATH, cache; full contract match | 4, 5 |
| H5 | How is a binary downloaded? | `Provision.download`, `Provision.ensure`: manifest, sha256, staging, one atomic rename | 6 |
| H6 | How is the archive read? | `TarGzMember`, `ZipMember`: one member, caps, no entry name joined to a path | 7 |
| H7 | Where is the cache, and when is it trusted? | Rust's `<root>/ocx-sdk/v1`; `CallerIdentity`, `Cache`, `Trusted`, `WindowsTrust` | 8 |
| H8 | How does provision reach the network? | `Transport`, `Fetch`, `ProxyChoice`, `Pem`, `DisplayUrl` over `java.net.http`, HTTP/1.1 | 9 |
| H9 | How does provision fail? | one `OcxProvisionException` with `Kind`; `Rejection` per refused candidate | 11 |
| H10 | How does the API grow without a break? | `withX` growth; japicmp with a self-test; `HandApiShapeTest` with a nullness snapshot | 13, 14 |

## 1. Packages and files

Serves C-201, C-202, C-203.

Three hand packages sit beside the three generated ones. The split mirrors the Rust crate's modules
`session`, `retry` and `bootstrap` (`RUST/src/lib.rs:14-18`). The provision package takes the clause's name
(SDK-PROV-01), because "bootstrap" in the JVM world means class loading.

| Package | Public types | Package-private types |
|---|---|---|
| `sh.ocx.sdk.session` | `Session` | none |
| `sh.ocx.sdk.retry` | `RetryPolicy`, `Sleeper` | none |
| `sh.ocx.sdk.provision` | `Provision`, `ProvisionOptions`, `Channel`, `Found`, `Source`, `Rejection`, `OcxProvisionException` | `ProvisionEnvironment`, `Resolved`, `Discovery`, `Installer`, `Smoke`, `Cache`, `Trusted`, `CallerIdentity`, `WindowsTrust`, `SourceRecord`, `Transport`, `Fetch`, `ProxyChoice`, `Manifest`, `Row`, `TarGzMember`, `ZipMember`, `CappedInput`, `Targets`, `Versions`, `Pem`, `DisplayUrl` |

That is 10 public and 22 package-private types, 32 in all.

```tree
ocx-sdk/src/main/java/
  module-info.java                       hand-written; exports six packages
  sh/ocx/sdk/session/
    package-info.java                    @NullMarked, package Javadoc
    Session.java
  sh/ocx/sdk/retry/
    package-info.java
    RetryPolicy.java
    Sleeper.java
  sh/ocx/sdk/provision/
    package-info.java
    Provision.java                       static entry points: discover, download, ensure
    ProvisionOptions.java
    Channel.java  Found.java  Source.java  Rejection.java  OcxProvisionException.java
    ProvisionEnvironment.java            the hand layer's one System.getenv() reader
    Resolved.java                        the options after setter, variable and default resolve
    Discovery.java  Installer.java  Smoke.java
    Cache.java  Trusted.java  SourceRecord.java
    CallerIdentity.java  WindowsTrust.java   the process identity; the Windows owner and ACL rules (pure)
    Transport.java  Fetch.java  ProxyChoice.java  Pem.java  DisplayUrl.java
    Manifest.java  Row.java
    TarGzMember.java  ZipMember.java  CappedInput.java
    Targets.java  Versions.java
```

Rules:

- No hand file lives in `sh.ocx.sdk`, `sh.ocx.sdk.types` or `sh.ocx.sdk.json` (ADR 0001 design section 1). The hand
  packages are other packages, so the compiler alone forbids them any package-private generated member: hand code
  reaches only the generated public API (SDK-IDIOM-01).
- `module-info.java` (JAVA-API-12) gains three `exports` lines: `sh.ocx.sdk.session`, `sh.ocx.sdk.retry`,
  `sh.ocx.sdk.provision`. No `opens`. The provision package needs `java.net.http`, and the process identity of
  section 8.3 needs `jdk.security.auth`, so the descriptor gains `requires java.net.http;` and
  `requires jdk.security.auth;`. Both are JDK modules, so the dependency gate is unchanged. Nothing else is
  required (`java.base` is implicit).
- Each hand package carries `package-info.java` with `@org.jspecify.annotations.NullMarked`, because package scope
  does not cascade and a classpath caller cannot see the module annotation (ADR 0001 deviation from JAVA-API-09
  and JAVA-NULL-02, extended here).
- Kotlin and Groovy see the hand layer as plain Java: `getX()` and `isX()` read as properties, every setter is a
  `withX` that returns a copy, every functional parameter is one standard or hand single-method interface, no
  overload differs only in a functional type, and no signature uses `Optional` or generic varargs. Kotlin sees
  non-null types through the package `@NullMarked`.
- No public hand method takes the name of a Kotlin standard-library scope or resource function: `run`, `apply`,
  `let`, `also`, `with`, `takeIf`, `takeUnless`, `use`. A member beats an extension in Kotlin, and a lambda
  converts to a `Runnable`, so `policy.run { }` would bind to the member with no receiver and no error
  ([Kotlin extensions](https://kotlinlang.org/docs/extensions.html)). `HandApiShapeTest` holds the list.

## 2. Session

Serves C-204, C-205, C-206. Clause SDK-SURF-01. Rust: `RUST/src/session.rs`, ADR D3.

```java
package sh.ocx.sdk.session;

/**
 * An ordered list of environment pairs for the children of an {@link Ocx}. Immutable and thread-safe;
 * every wither returns a new session and leaves the receiver unchanged.
 *
 * <p>Names come only from the generated {@code PublicEnv} constants or {@code EnvPattern.fill(segment)}, so a typo
 * is a compile error and no name outside the contract's public environment can be written. Values pass through
 * unparsed: the session never reads, trims, validates or converts a value. The generated {@code Ocx.withEnv}
 * checks each pair (NUL, encodability) when {@link #applyTo} runs.
 */
public final class Session {
    /** A session with no pair. */
    public static Session empty();

    /** Appends one pair. {@code toString} still redacts the value when {@code name.isSecret()} holds. */
    public Session withVar(EnvName name, String value);

    /** Appends one pair whose value is always redacted, in this session and in the client it is applied to. */
    public Session withSecret(EnvName name, String value);

    /**
     * Returns {@code ocx} with every pair applied in insertion order: {@code withSecretEnv} for a pair written by
     * {@link #withSecret}, {@code withEnv} for every other pair. A name written twice keeps the last value, because
     * the generated client replaces a caller pair of the same name.
     *
     * @throws OcxInvalidArgumentException from the generated client, for a value it refuses
     */
    public Ocx applyTo(Ocx ocx);

    /** {@code [NAME=value, SECRET=<redacted>]}; the value of a secret pair or a secret name never appears. */
    @Override public String toString();
}
```

- Storage: a `List` of `(String name, String value, boolean redact)` triples, copied on every wither.
- `redact` is true for `withSecret`, and for `withVar` when `name.isSecret()` (Rust: `env::is_secret`,
  `RUST/src/session.rs:27`).
- Name-level typing: the parameter type is `EnvName`, which has no public constructor (ADR 0001 C-123). A
  registry-scoped name is `PublicEnv.OCX_AUTH_REGISTRY_TOKEN.fill(slug)`; the caller supplies the slug and the
  generated `fill` inserts it verbatim. The session computes no slug (SDK-WRAP-01).
- Removal is not a session feature. A caller that must remove an inherited variable calls the generated
  `Ocx.withoutEnv(name)` (L-5).
- The environment is the carrier, not `GlobalOptions`, because `ocx` forwards `OCX_*` to child `ocx` processes and
  flags do not reach them (Rust ADR D3).
- Never: a `String`-named overload, a parse of a value, a default value, a read of the process environment, a slug.
- Values are `String`, where Rust takes `impl Into<OsString>` (`RUST/src/session.rs`). The generated
  `Ocx.withEnv` takes `String` and encodes it with the JDK's charset (ADR 0001 design section 7.2), so a value
  that is not valid text in that charset cannot be passed. Named in section 17.2.
- Per-child secret pattern: `session.withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token).applyTo(ocx)` builds a new
  client for one child and leaves `session` unchanged.

## 3. Retry

Serves C-207 to C-210. Clause SDK-RETRY-01. Rust: `RUST/src/retry.rs`, ADR D5.

### 3.1 Types

```java
package sh.ocx.sdk.retry;

/**
 * How often, and how long apart, a failed {@code ocx} call is retried. Immutable and thread-safe.
 *
 * <p>The defaults are the family's shared schedule: 3 attempts in total, a 1 s first wait that doubles up to a
 * 30 s cap, full jitter, no retry of a mutating command, no cancel token, real waiting.
 */
public final class RetryPolicy {
    public static RetryPolicy defaults();

    /** Total attempts, the first call included. A value below 1 counts as 1. */
    public RetryPolicy withAttempts(int attempts);
    /** The wait bound before the first retry. @throws IllegalArgumentException when negative */
    public RetryPolicy withInitialDelay(Duration delay);
    /** The largest wait bound. @throws IllegalArgumentException when negative */
    public RetryPolicy withMaxDelay(Duration delay);
    /** Whether a wait is drawn from [0, bound] (true) or is exactly the bound (false). */
    public RetryPolicy withJitter(boolean jitter);
    /** Whether a command the contract classes as mutating may be retried. Never a passthrough command. */
    public RetryPolicy withMutating(boolean mutating);
    /** A token that ends a wait early; the generated {@code CancelToken}. */
    public RetryPolicy withCancel(CancelToken token);
    /** Replaces the real wait, so a test runs without delay and can record the waits. */
    public RetryPolicy withSleeper(Sleeper sleeper);

    public int getAttempts();
    public Duration getInitialDelay();
    public Duration getMaxDelay();
    public boolean isJitter();
    public boolean isMutating();

    /** The exact decision {@link #call} makes after a failed attempt. Reads no message. */
    public boolean shouldRetry(Throwable failure);

    /** The wait before retry number {@code retry}, counted from 1. A value below 1 counts as 1. */
    public Duration delay(int retry);

    /**
     * Calls {@code call} until it returns, fails for good, or the attempts are spent.
     *
     * @return the value of the first attempt that returns
     * @throws RuntimeException the failure of the last attempt, the same instance, unchanged
     * @throws OcxCancelledException when the token fires or the thread is interrupted during a wait
     */
    public <T extends @Nullable Object> T call(Supplier<T> call);

    /** {@link #call} for a call that returns nothing, such as {@code ocx.init(args)}. */
    public void execute(Runnable call);
}

/** The wait between two attempts. The one hand interface a caller implements; it has one method forever. */
@FunctionalInterface
public interface Sleeper {
    void sleep(Duration delay) throws InterruptedException;
}
```

`call` and `execute` have different names, so no overload differs only in a functional-interface type (mandate).
`Supplier` and `Runnable` take a Kotlin lambda and a Groovy closure alike. The void entry is `execute`, not `run`,
because `run` is a Kotlin scope function (section 1).

### 3.2 Classification

`shouldRetry(failure)` is true exactly when all of these hold:

1. `failure instanceof OcxException` (generated, ADR 0001 section 8). Any other throwable is never retried.
2. `failure.isRetryable()`. The generated layer computes it from the wire: the error document's `retryable` flag
   for `OcxFailedException`, and an exit status whose `ExitCode` category is `TEMP_FAIL` (75) for
   `OcxExitedException`; every other exception class returns false, `OcxTimedOutException` and
   `OcxCancelledException` included (ADR 0001 C-121, design section 8).
3. `command = failure.getCommand()` is non-null and non-empty, and `Contract.isKnownCommand(command)`. An unknown or
   empty command fails closed.
4. `!Contract.isPassthrough(command)`: a child run through `exec`, `launcher exec`, `launcher shim`,
   `package exec`, `package test`, `patch test` or `shell` is never retried, even with `withMutating(true)`.
5. `mutating || !Contract.isMutating(command)`.

The command comes from the exception, never from the caller: a caller string could name one command and wrap
another (Rust ADR D5, option B rejected). Classification reads no `getMessage()` (SDK-ERR-01) and holds no hand
list of commands (the generated `Contract` tables are the only source).

### 3.3 Schedule

- `bound(retry) = min(maxDelay, initialDelay * 2^(retry-1))`, computed in nanoseconds with saturating arithmetic
  (`Math.multiplyHigh` or a shift guard), so `withAttempts(Integer.MAX_VALUE)` and a `Duration` of years never
  overflow. A `Duration` beyond `Long.MAX_VALUE` nanoseconds (about 292 years) saturates to it.
  `initialDelay` above `maxDelay` starts at `maxDelay`. A `retry` below 1 counts as 1, as Rust's
  `for _ in 1..retry` loop makes 0 and 1 equal (`RUST/src/retry.rs:115-117`).
- With jitter, the wait is a uniform draw from `[0, boundNanos]` nanoseconds (full jitter). The draw is
  `ThreadLocalRandom.current().nextLong(0, boundNanos + 1)`, except at `boundNanos == Long.MAX_VALUE`, where
  `+ 1` would wrap and the draw is `nextLong() & Long.MAX_VALUE`. Jitter only spreads retries, so a non-secure
  source is right; JAVA-SEC-07 binds tokens, keys and nonces, not jitter. Without jitter the wait is the bound.
- Testability: `withJitter(false)` makes every wait exact, and `withSleeper` records them. No clock is injected,
  because the policy has no deadline to measure.

### 3.4 Algorithm of `call`

```pseudo
attempts = max(1, policy.attempts)
attempt = 1
loop:
  try:
    return call.get()
  catch OcxException failure:
    if attempt >= attempts or not shouldRetry(failure): rethrow failure unchanged
    wait(delay(attempt))          # may throw OcxCancelledException
    attempt += 1
  # any other RuntimeException and every Error propagate at once, untouched
```

`wait(d)`:

1. If the token is cancelled, throw `OcxCancelledException.of(null)`.
2. With a sleeper: `sleeper.sleep(d)`. Without one: loop `Thread.sleep(min(remaining, 10 ms))`, recomputing the
   remainder from `System.nanoTime()`, and stop as soon as the token is cancelled.
3. `InterruptedException`: re-set the interrupt flag (JAVA-ERR-01) and throw `OcxCancelledException.of(e)`.
4. After the wait, if the token is cancelled, throw `OcxCancelledException.of(null)`.

A cancel during a wait therefore ends it within about 10 ms and starts no further attempt.
`OcxCancelledException.of` is a public factory of the generated layer (ADR 0001 C-134, section 17, ask A1).

### 3.5 Composition with cancellation and timeouts

- The policy's token cancels waits only. The token that cancels a running `ocx` child is the one on the client
  (`Ocx.withCancel`). A caller who wants one switch passes the same `CancelToken` to both.
- An interrupt of the calling thread ends a running attempt through the generated wait loop
  (`OcxCancelledException`, not retryable) and ends a wait through step 3 above. Gradle build cancellation and
  `Future.cancel(true)` therefore stop a retry loop with no token.
- `Limits.withTimeout` is per process, so per attempt. `OcxTimedOutException.isRetryable()` is false, so a
  timed-out attempt ends the loop. The longest total time is bounded by
  `attempts * timeout + (attempts - 1) * maxDelay`. A deadline across attempts is deferred, as in Rust (ADR D4).
- A passthrough command is never retried, whatever its result. Every stream overload of ADR 0001 C-128 belongs to a
  passthrough command, and the generated stream call never loops itself (C-130), so no stream is ever replayed.
- An async caller writes its own loop from `shouldRetry` and `delay`, which are the exact decisions `call` makes.

## 4. Provision public types

Serves C-211 to C-223. Clause SDK-PROV-01. Rust: `RUST/src/bootstrap/`, ADR D6.

```java
package sh.ocx.sdk.provision;

/**
 * Finds or downloads an {@code ocx} binary without changing the machine outside the SDK's own cache.
 * Holds no static mutable state; every call reads its environment snapshot afresh.
 */
public final class Provision {
    /** The ocx version this SDK release was tested against, downloaded when no version or channel is named. */
    public static String testedOcx();                  // "0.7.0"; a method, never an inlined constant

    /**
     * Adopts an acceptable binary: the explicit binary, else OCX_BINARY_PIN, else the first ocx on PATH, else the
     * cache, newest version first. Opens no connection, writes, renames and deletes nothing, hashes nothing.
     * Spawns only {@code ocx --format=json version}, once per candidate it checks.
     *
     * @throws OcxProvisionException kind PIN_REJECTED when the explicit binary or the pin is unusable,
     *         NOT_FOUND when no candidate is acceptable (each rejected candidate is listed)
     */
    public static Found discover(ProvisionOptions options);

    /**
     * Downloads, verifies and installs a binary into the cache, or reuses the cache entry built from the same
     * archive digest. Does not look at the explicit binary, the pin or PATH. The explicit call SDK-PROV-01 names.
     *
     * @throws OcxProvisionException every kind except NOT_FOUND and PIN_REJECTED
     */
    public static Found download(ProvisionOptions options);

    /**
     * {@link #discover}, then {@link #download} when discovery found nothing or force is set. A rejected
     * explicit binary or pin never reaches the network.
     */
    public static Found ensure(ProvisionOptions options);
}
```

```java
/**
 * What discovery and provision read besides the environment snapshot. Immutable; every setter returns a copy.
 * Each value resolves as the setter, then its variable in the snapshot, then the default; an empty variable is
 * unset. {@code toString} lists snapshot names only and shows URLs without userinfo, query or fragment.
 */
public final class ProvisionOptions {
    public static ProvisionOptions defaults();

    /** A binary to use; decisive like OCX_BINARY_PIN and checked before it. No variable names it. */
    public ProvisionOptions withBinary(Path binary);
    /** The exact version to accept and to download (OCX_INSTALL_VERSION). "latest" and "latest-next" name channels. */
    public ProvisionOptions withVersion(String version);
    /** Download the newest row of a channel when no exact version is set. No variable names it. */
    public ProvisionOptions withChannel(Channel channel);
    /** The dist manifest URL (OCX_INSTALL_DIST_URL); default https://setup.ocx.sh/dist.json. */
    public ProvisionOptions withDistUrl(String url);
    /** A mirror serving archives as {@code <mirror>/<tag>/<filename>} (OCX_INSTALL_MIRROR_URL). */
    public ProvisionOptions withMirrorUrl(String url);
    /** A PEM file path or inline PEM text that replaces the trust roots for downloads (OCX_INSTALL_CA_BUNDLE). */
    public ProvisionOptions withCaBundle(String pathOrPem);
    /** The lowest acceptable core version X.Y.Z. No variable names it. */
    public ProvisionOptions withMinVersion(String version);
    /** The cache root instead of the per-OS cache directory. No variable names it. */
    public ProvisionOptions withCacheDir(Path root);
    /** Install a fresh binary even when an acceptable one exists (OCX_INSTALL_FORCE). */
    public ProvisionOptions withForce(boolean force);
    /** The snapshot every variable is read from, instead of the process environment taken at call time. */
    public ProvisionOptions withEnvironment(Map<String, String> environment);

    @Override public String toString();
}

public enum Channel { STABLE, NEXT }

/** Where an accepted binary came from. A switch over it keeps a default branch (section 13). */
public enum Source { EXPLICIT, PIN, PATH, CACHE, DOWNLOAD }

/** An ocx binary that passed the acceptance checks. Immutable; not Serializable (it holds a client). */
public final class Found {
    /** The absolute path of the binary. */
    public Path getPath();
    /** The version the binary reported in its handshake. */
    public String getVersion();
    public Source getSource();
    /**
     * A client for the binary that reuses the handshake the acceptance check ran. When a download trusted a CA
     * bundle, the client carries it as OCX_EXTRA_CA_CERTS, unless the snapshot already named that variable.
     */
    public Ocx toOcx();
    @Override public String toString();          // path, version, source; never the bundle text
}

/** One candidate discovery turned down. Serializable, for Gradle worker isolation. */
public final class Rejection implements Serializable {
    public Path getPath();
    /** Prose for people; the SDK never reads it back. */
    public String getReason();
    /** The handshake failure, when there was one: a generated OcxException. */
    public @Nullable OcxException getCause();
}
```

- `withEnvironment` takes a `Map<String, String>`; the map is copied. On Windows a lookup in a caller map ignores
  letter case, as `System.getenv()` does there.
- `java.nio.file.Path` is not `Serializable`. `Rejection` and `OcxProvisionException` therefore hold a path as its
  `toString()` text in a private `String` field and rebuild it with `Path.of` in `getPath()`. A deserialized
  instance is read on the OS that wrote it (Gradle workers share the host).
- `withBinary` and `withCacheDir` make a relative path absolute against `user.dir` when the call runs. Their Javadoc
  says that a Gradle caller passes an absolute path, because a daemon's `user.dir` is not the project directory.
- Every option and value type is final and immutable, so one instance is safe in a Gradle `BuildService` and in
  parallel workers.

## 5. Discovery algorithm

Serves C-211 to C-214. Rust: `RUST/src/bootstrap/discover.rs`.

### 5.1 Order

1. **Explicit binary** (`withBinary`). Decisive: accepted, or `PIN_REJECTED` naming the path; nothing else runs.
2. **Pin** (`OCX_BINARY_PIN` in the snapshot). Decisive, as Rust. A relative pin is `PIN_REJECTED`
   ("OCX_BINARY_PIN must be an absolute path") before any process starts. Rust makes it absolute against the
   working directory (`discover.rs:62`); in a Gradle daemon `user.dir` is the directory that started the daemon,
   so that rule could run a binary from an unrelated tree. Named in section 17.2.
3. **PATH**: the first absolute entry of `PATH` (on Windows `Path` too, the name compared ignoring case) holding a
   regular file named `ocx` (`ocx.exe` on Windows, letter case ignored). Relative and empty entries are skipped.
   Unix also needs `Files.isExecutable`. No `PATHEXT` walk: a `.cmd` or `.bat` is never a candidate. A rejected
   PATH candidate is recorded and discovery goes on. The generated `Ocx.discover()` reads the process environment
   and takes no snapshot, so this walk is written again by hand. Rust reuses `runtime::locate`
   (`RUST/src/generated/runtime.rs:700`). The copy is named in section 17.2, and
   `DiscoveryTest.pathWalkAgreesWithGeneratedDiscover` compares both on the process environment, so a drift fails.
4. **Cache**: when `Cache.trustedVersions()` (section 8.3) passes, every `<root>/ocx-sdk/v1/<version>/<target>/`
   whose version directory name parses as `X.Y.Z[-pre][+build]` and holds the binary, sorted by core version
   newest first, then by the full name descending. An untrusted cache is skipped silently, like Rust.
5. Nothing accepted: `NOT_FOUND` with one `Rejection` per candidate tried, in order.

### 5.2 Acceptance of one candidate

1. A file name ending in `.bat` or `.cmd` (any case) is rejected before anything runs; on Windows any name not
   ending in `.exe` is rejected by the generated `Ocx.of` (ADR 0001 C-117), recorded with its exception.
2. `ocx = Ocx.of(path)`; `handshake = ocx.handshake()`. A generated exception (`OcxUnsupportedException`,
   `OcxContractMismatchException`, `OcxSpawnException`, `OcxFailedException` and others) rejects the candidate and
   becomes the `Rejection` cause. The reason text is built from the typed refusal data of ADR 0001 C-131
   (`getSubject()`, `getExpected()`, `getFound()`, `getMinimum()`), never from `getMessage()`.
   **Busy retry.** Off Windows, an `OcxSpawnException` whose cause is an `IOException` (the spawn itself failed) is
   retried up to 5 attempts, 50 ms apart, as Rust's `handshake_retrying_busy` (`RUST/src/bootstrap/discover.rs:171-184`).
   A binary another thread has only just closed can refuse to start for a moment (Linux `ETXTBSY`). Rust retries
   only `ExecutableFileBusy`; the JDK's spawn `IOException` carries that errno only in its message, which the hand
   layer never reads (SDK-ERR-01, C-203), so a binary that can never start costs 5 attempts (about 200 ms) where
   Rust costs one. Every caller of this acceptance gets the retry: discovery, download step 14 and step 16.
3. **Version**: `Versions.core(handshake.getVersion())` must parse. With an exact version requested, the cores must
   be equal (pre-release and build ignored, Rust `version.rs`); a requested `latest` or `latest-next` rejects every
   candidate ("a channel is resolved only by a download"). With `withMinVersion`, core >= minimum.
4. **Contract match** (adoption is compatibility, not presence; Rust ADR D6, `discover.rs:219-247`):
   `v = handshake.getContract()` is the generated struct `sh.ocx.sdk.types.ContractVersions`, whose getters follow
   the generated struct rule (ADR 0001 design section 3.1: one `getX()` per field, an integer as `Long`, a map as
   `Map<String, T>`): `Long getErrors()`, `Map<String, Long> getCommands()`, `Map<String, Long> getReports()`.
   `v.getErrors()` must equal `Contract.errorsVersion()`; `v.getCommands().get(c)` must equal
   `Contract.commandVersion(c)` for every `c` in `Contract.commands()`; `v.getReports().get(r)` must equal
   `Contract.reportVersion(r)` for every `r` in the report set. A missing entry counts as a mismatch; an extra
   entry is fine. Every mismatch is listed in the reason.
   **The report set** is the report roots without `ErrorDocument`: 62 names today. Rust's `contract::REPORTS` holds
   no `ErrorDocument`, whose version is the errors version (`RUST/src/generated/contract.rs:356`), and a binary's
   `reports` map holds none either. It comes from `Contract.reports()` (ADR 0001 C-135, ask A2). Counting
   `ErrorDocument` in would refuse every binary, the accept binding included.
5. Accepted: `Found(ocx, handshake.getVersion(), source)`. The `Ocx` keeps its handshake cell, so `toOcx()`
   starts no second `version` process.

### 5.3 Read-only, offline, cost

- Discovery never moves an unusable cache entry aside (Rust does, `discover.rs:137-155`), never hashes a binary,
  and creates no probe file. Owner checks compare against the process identity of section 8.3, which needs no
  file. It is therefore safe in a Gradle
  `ValueSource.obtain()` running in a long-lived daemon (L-1).
- Cost: one `ocx --format=json version` process per candidate checked, typically one to three, each tens of
  milliseconds; directory listings and attribute reads otherwise. No static cache of results: a later call sees
  a changed PATH or a new cache entry.

## 6. Download algorithm

Serves C-215 to C-223. Rust: `RUST/src/bootstrap/ensure.rs`, `manifest.rs`, `cache.rs`.

`download(options)` runs these steps in order. Every check before step 6 costs no request.

1. **Snapshot.** `ProvisionEnvironment.snapshot(options)`: the caller map, or `System.getenv()` taken now.
   It answers only the names of its allowlist (section 10); an unlisted name is a programming error
   (`IllegalArgumentException`).
2. **Wanted version.** `withVersion`, else `OCX_INSTALL_VERSION`: `Exact(v)`, where `latest` and `latest-next` act as
   channel sentinels exactly as the installer reads them; else `withChannel`: `Latest(channel)`; else
   `Exact(Provision.testedOcx())`. An exact version must pass `Cache.plainVersion` (below), else `CACHE`
   ("not a plain version") before any request, because it names a directory.
   **Plain version, one place.** `Cache.plainVersion(v)` accepts `[0-9A-Za-z][0-9A-Za-z.+-]*` only. `Cache.entry(version,
   target)`, the one method that builds `<v1>/<version>/<target>/`, calls it for every version, whatever its source:
   the caller, the variable, or a `latest` or `latest_next` pointer of the manifest. A manifest version such as
   `../x` or `C:\x` is therefore `CACHE` before the archive request, and no path outside the cache root is named,
   as Rust's `Cache::entry` (`RUST/src/bootstrap/cache.rs:194-207`).
3. **Target.** `Targets.host()` (section 6.1); `UNSUPPORTED_PLATFORM` when none.
4. **Cache root.** `withCacheDir`, else the per-OS default from the snapshot (section 8.1); made absolute.
   `Cache.prepare()` creates and checks `<root>/ocx-sdk/v1` (section 8.3). A refusal is `CACHE`. An unknown
   process identity (section 8.3) is `CACHE` here too.
5. **Sweep.** Best-effort removal of `.tmp-*` and `.trash-*` children of `v1` and of each version directory older
   than one hour; a link is deleted, never followed; every error is ignored.
6. **Transport.** `Transport.create(resolved)` (section 9): https only and no userinfo for the dist and mirror URLs,
   the trust roots, the proxy choice.
7. **Manifest.** Fetch the dist URL through the retry rule of section 9.4, at most 1 MiB, else `TOO_LARGE`. When the
   URL path ends in `<64 hex>.json`, the body's sha256 must equal that name, else `CHECKSUM_MISMATCH`. Parse with
   the generated strict `sh.ocx.sdk.json.Json.parse` (a duplicate key is refused, so a doubled `sha256` cannot
   decide by order). `schema` must be 1, else `MANIFEST`.
8. **Row.** The version is the exact one, or the `latest` or `latest_next` pointer's `version` for a channel (a null
   pointer is `NO_RELEASE`). The row is the first release with that `version` and the host target, else the
   fallback target of section 6.1, else `NO_RELEASE`. The row must have: an https `url` with no userinfo; a 64-hex
   `sha256` (lower-cased); a `tag` and a `filename` that are not empty, `.` or `..` and use only the characters `[0-9A-Za-z._+-]` (so no `/`, `\`, space or control character);
   a `filename` ending in `.tar.gz` or `.zip`, else `UNSUPPORTED_ARCHIVE`. With a mirror, the archive URL is
   `<mirror without trailing />/<tag>/<filename>`.
9. **Reuse.** The entry path is `Cache.entry(row.version, cacheTarget)` (step 2's plain-version rule).
   When `<v1>/<row.version>/<cacheTarget>/` exists and force is off, it is reused when its `source.json`
   names `archive_sha256` equal to the row digest, its binary hashes to the recorded `binary_sha256`, and the
   smoke handshake passes (L-2 "skip keyed on the expected sha256"). Otherwise it is moved aside (section 8.4).
10. **Stage.** Create `<v1>/.tmp-<token>/` owner-only. `token` is 16 hex characters from `SecureRandom`. The
    staging directory's owner must be one the identity of section 8.3 accepts, else `CACHE` ("the process
    identity could not be confirmed"); this is Rust's probe-file cross-check (`cache.rs:712-726`) on the download
    path.
11. **Fetch the archive** to `<staging>/ocx.download` through the streaming subscriber of section 9.3: at most
    256 MiB, else `TOO_LARGE`; sha256 computed while writing; a digest unlike the row's is `CHECKSUM_MISMATCH`, final,
    never retried. A failed fetch deletes the partial file.
12. **Extract** the single member to `<staging>/ocx` or `ocx.exe` (section 7), then delete `ocx.download`.
13. **Seal.** `FileChannel.force(true)` on the binary, compute its sha256, write `source.json` (section 8.2) and
    `force(true)` it. Re-check the trusted directory identity (section 8.3).
14. **Smoke.** `Ocx.of(binary).handshake()` with the busy retry of section 5.2 step 2. Any failure left after it is
    `INCOMPATIBLE` with the cause.
15. **Place.** `Files.move(staging, entry, ATOMIC_MOVE)`, after creating `<v1>/<version>/` owner-only.
    - Success: this call placed the entry.
    - Failure and `entry` exists: another installer won. Re-check trust; adopt the winner when it passes step 9's
      checks (`Source.CACHE`); otherwise move it aside once and try again; a second loss is `CACHE`.
    - `AccessDeniedException` with no entry (Windows: a scanner or indexer holds the staging directory): retry up
      to 10 attempts, waiting 50 ms and doubling to a 1 s cap (about 5 s in all), through an injectable wait. The
      last `AccessDeniedException` is the cause of the `CACHE` that follows, whose message names an antivirus
      exclusion for the cache root as the fix.
    - Otherwise `CACHE`.
    With force and an existing entry, the entry is moved aside before the move. On Windows a running `ocx.exe`
    blocks that rename, so the files are replaced in place in this order: delete `source.json`; rename the old
    binary to `.trash-<token>-ocx.exe` (a running image can be renamed, not deleted); move the new binary in;
    write `source.json` last. A reader sees no `source.json` until the end and treats the entry as unusable.
16. **Accept.** Run the discovery acceptance (section 5.2) on the placed binary as an explicit binary, with the
    version pinned to `row.version`. When another forcing installer replaced the entry between steps 15 and 16,
    adopt what is there now or install again, at most 3 rounds, never forcing again (Rust `ensure.rs:123-147`);
    then `CACHE` ("the cache entry kept changing; retry").
17. **Hand-off.** The `Found` carries the CA bundle for `toOcx()` unless the snapshot names `OCX_EXTRA_CA_CERTS`
    (section 9.2). Remove the staging directory on every failure path.

`ensure(options)`: run step 5's sweep when the cache is trusted; unless force, run `discover` and return its result
or its `PIN_REJECTED`; on `NOT_FOUND` (or with force) run `download`.

What provision never does: run any `ocx` command other than `--format=json version`; run `ocx self setup` or
`ocx config setup`; set, remove or export an environment variable; call `System.setProperty`; write PATH, a shell
profile, `GITHUB_PATH` or any file outside the cache root; follow a link out of the cache; print to `System.out` or
`System.err`; retry a checksum mismatch.

### 6.1 Targets

| `os.name` starts with | `os.arch` | Host target | Fallback row target | Cache directory target |
|---|---|---|---|---|
| `Linux` | `amd64`, `x86_64` | `x86_64-unknown-linux-gnu`, or `-musl` on musl evidence | none | the host target |
| `Linux` | `aarch64`, `arm64` | `aarch64-unknown-linux-gnu`, or `-musl` | none | the host target |
| `Mac` | `x86_64`, `amd64` | `x86_64-apple-darwin` | none | the host target |
| `Mac` | `aarch64`, `arm64` | `aarch64-apple-darwin` | none | the host target |
| `Windows` | `amd64`, `x86_64` | `x86_64-pc-windows-gnullvm` | `x86_64-pc-windows-msvc` | `x86_64-pc-windows-msvc` |
| `Windows` | `aarch64`, `arm64` | `aarch64-pc-windows-gnullvm` | `aarch64-pc-windows-msvc` | `aarch64-pc-windows-msvc` |

- Musl evidence: `/lib/ld-musl-*.so.1` or `/etc/alpine-release` exists. The installer's order is `ldd --version`
  first (`../www-setup/src/install.sh:315-343`); the SDK starts no host tool, so it uses the file evidence only.
- The Windows cache directory uses Rust's msvc spelling, so both SDKs find one entry (open question 1).
- Name comparisons use `Locale.ROOT`.

## 7. Archive readers

Serves C-218. JDK only: `java.util.zip.GZIPInputStream`, `java.util.zip.ZipFile`, `java.io`. The archive comes from
the network, so no entry name is ever joined to a directory: entries are visited, one regular file is matched by an
exact name, and only its bytes are copied, through a bounded stream, to one fixed destination. No directory, link or
other entry is ever created.

### 7.1 Member names and caps

- Accepted member names, after stripping every leading `./`: `ocx` (tar) or `ocx.exe` (zip), and
  `ocx-<target>/ocx` or `ocx-<target>/ocx.exe` for the row target and the host target. The installer accepts both
  the flat and the nested layout (`../www-setup/src/install.sh:1125-1138`); Rust accepts only the flat one.
- Exactly one entry may match. A second match is `ARCHIVE` ("holds more than one ocx file"); none is `ARCHIVE`.
- Caps and the kind of each failure. Every cap hit is `TOO_LARGE`, in tar and zip alike; every structural fault is
  `ARCHIVE`. Either deletes the partial output.

  | Case | Reader | Kind |
  |---|---|---|
  | member over 512 MiB decompressed | both | `TOO_LARGE` |
  | decompressed tar stream over 576 MiB (member plus 64 MiB of headers, padding and other members) | tar | `TOO_LARGE` |
  | more than 10,000 entries (tar: counted while reading; zip: `zip.size()` before any entry) | both | `TOO_LARGE` |
  | pax header body over 1 MiB | tar | `TOO_LARGE` |
  | GNU long-name body over 64 KiB | tar | `TOO_LARGE` |
  | a second accepted member; no accepted member | both | `ARCHIVE` |
  | truncated stream, bad header checksum, base-256 size, malformed pax record, pax `size` or `GNU.sparse.*` key | tar | `ARCHIVE` |
  | `ZipException` from the JDK | zip | `ARCHIVE` |

  Declared sizes are never trusted for allocation (JAVA-SEC-11): every copy is a loop of at most 64 KiB reads into
  a reused buffer.
- The output is created with `CREATE_NEW` in the staging directory; on Unix its permissions are then set to
  `rwxr-xr-x` explicitly, because the umask applies at creation.

### 7.2 tar.gz (`TarGzMember`)

```pseudo
in = CappedInput(GZIPInputStream(BufferedInputStream(file)), 576 MiB)   # GZIPInputStream reads concatenated members
pendingName = none
loop entries (count <= 10,000):
  block = readFully(in, 512)               # short read: ARCHIVE "truncated"
  if block is all zero: stop               # end of archive
  verify header checksum (octal field, unsigned sum, spaces in the field)   # else ARCHIVE "not a tar archive"
  name = ustar prefix + "/" + name only when magic is "ustar\0" and version "00" (POSIX); a GNU header
         (magic "ustar " version " \0") uses that area for other fields, so its name is the name field alone
  size = octal size field; a base-256 field (high bit set) is ARCHIVE "unsupported size encoding"
  type = typeflag
  if type == 'x':                          # body of at most 1 MiB
      parse records "<len> <key>=<value>\n" by their declared length; a non-decimal, zero, overflowing or
        overrunning length is ARCHIVE
      key "path": pendingName = value
      key "size" or any key starting "GNU.sparse.": ARCHIVE "pax size records are not supported"
      every other key (times, linkpath, uid, uname, charset) is skipped unparsed
      continue
  if type == 'g': skip body; continue
  if type in {'L', 'K'}: 'L' sets pendingName = NUL-trimmed body of at most 64 KiB; 'K' (long link name) is
      skipped through the same cap; continue
  if pendingName: name = pendingName; pendingName = none
  if type in {'0', '\0'} and normalize(name) is an accepted member:
      if matched: ARCHIVE duplicate
      copy exactly `size` bytes to the output through a 512 MiB cap; matched = true
  else: skip `size` bytes
  skip padding to the next 512-byte boundary
if not matched: ARCHIVE "no ocx file"
```

A link (`1`, `2`), a directory (`5`) and every other type are skipped, whatever their name. Hand-written because the
JDK has no tar reader; it reads only the fields above.

The reader advances by the header's octal size only. A pax `size` record would make another reader advance by a
different length, so two readers would see different entries from one stream: the desync class of CVE-2025-62518
([NVD](https://nvd.nist.gov/vuln/detail/CVE-2025-62518)). A release archive never needs a pax size (its member is
far below the 8 GiB octal limit), so the record is refused rather than honoured. The archive digest already pins
the input; this keeps the Java reader's view equal to `tar(1)` and to Rust. Time keys are never parsed, the class
of Commons Compress CVE-2023-42503 ([Commons Compress security](https://commons.apache.org/proper/commons-compress/security.html)).

### 7.3 zip (`ZipMember`)

- `new ZipFile(file)` reads the central directory; the JDK supports `STORED` and `DEFLATED`, and anything else
  raises `ZipException`, mapped to `ARCHIVE`.
- `zip.size()` above 10,000 is `TOO_LARGE` before any entry is read (table of section 7.1).
- Entries are enumerated with `entries()`, and every accepted name is counted, so a name repeated in the central
  directory is a second match and `ARCHIVE` (section 7.1). No count is compared with `zip.size()`: OpenJDK's
  `entries()` walks the same parsed central directory whose total `size()` returns, so that comparison could never
  fail. Rust's end-record check (`archive.rs:182-199`) has no JDK analogue. Whether `entries()` lists a repeated
  name twice on JDK 17, 21 and 25 is unverified (ADR nv-1); `ZipMemberTest` pins it.
- A match is an entry with `!isDirectory()` and an accepted name. `ZipEntry` exposes no external attributes, so a
  symlink entry cannot be told apart; its bytes (a link target text) would be written as a regular file that then
  fails the smoke test. No link is ever created, so this costs a refusal, not safety.
- The member is copied from `zip.getInputStream(entry)` through the 512 MiB cap, whatever size the entry declares.

Both readers are pure Java and run on every OS in the unit tier, unlike Rust, which reads tar only off Windows and
zip only on Windows.

## 8. Cache layout and trust

Serves C-214, C-219.

### 8.1 Layout

```tree
<root>/                                   the cache root (below the tree)
  ocx-sdk/                                no other user can write it, never a link (section 8.3)
    v1/                                   the same
      .tmp-<16 hex>/                      a staging directory; swept after 1 h
      .trash-<16 hex>/                    an entry moved aside; swept after 1 h
      <version>/                          e.g. 0.7.0
        <target>/                         e.g. x86_64-unknown-linux-gnu, x86_64-pc-windows-msvc
          ocx | ocx.exe                   the binary, rwxr-xr-x on Unix
          source.json                     {"archive_sha256", "binary_sha256", "url"}
          .trash-<16 hex>-ocx.exe         Windows only: an old binary replaced in place; swept later
```

`<root>` is `withCacheDir`, else `LOCALAPPDATA` (Windows), `$HOME/Library/Caches` (macOS), `$XDG_CACHE_HOME` or
`$HOME/.cache` (others); a relative variable value is unset.

This is Rust's layout byte for byte (`RUST/src/bootstrap/cache.rs:1-5`), so one entry serves both SDKs (open
question 1). With no root resolvable, `download` fails with `CACHE` ("name a cache directory with withCacheDir")
and `discover` skips the cache.

### 8.2 `source.json`

Written with the generated `sh.ocx.sdk.json.Json` writer, keys in this order: `archive_sha256` (lower-case hex, the
row digest), `binary_sha256` (lower-case hex), `url` (the display form, section 9.5). Read with
`Json.parseUtf8`, then through `JsonObject.get(key)` on the root object: absent, unreadable, malformed, or a digest
field that is not 64 hex characters, means unusable. An unknown property is ignored and `url` may be absent, so a
later writer of either SDK can add a field (SDK-DEC-01). `dist.json` is read the same way: `JsonObject.get` per
known key, unknown properties ignored, an optional field such as `latest_next` left unset when absent. The
`download` reuse check re-hashes the binary; `discover` does not (section 5.3).

### 8.3 Trust checks

`Cache.prepare()` (download path, may create) and `Cache.trustedVersions()` (discover path, creates nothing) apply
the same checks against one process identity.

**Process identity (`CallerIdentity`).** Never `System.getProperty("user.name")`: a `-Duser.name` or an
`org.gradle.jvmargs` line overrides it, a uid with no passwd entry gives the literal `?` (JDK
[java_props_md.c](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.base/unix/native/libjava/java_props_md.c)),
and on Windows an unqualified name can resolve to another account of the same name. The identity comes from the
JDK module `jdk.security.auth`, whose package `com.sun.security.auth.module` is exported and lists both classes on
every platform ([package summary](https://docs.oracle.com/en/java/javase/17/docs/api/jdk.security.auth/com/sun/security/auth/module/package-summary.html)).

- **Unix:** `new UnixSystem().getUid()`, compared with `Files.getAttribute(p, "unix:uid", NOFOLLOW_LINKS)`. It needs
  no passwd entry.
- **Windows:** `NTSystem nt = new NTSystem()`. The caller principal is
  `lookupPrincipalByName(nt.getUserSID())`; when that lookup fails, `lookupPrincipalByName(nt.getDomain() + "\\" +
  nt.getName())`, a qualified name. `SYSTEM` is `lookupPrincipalByName("S-1-5-18")` and Administrators is
  `lookupPrincipalByName("S-1-5-32-544")`, both locale-safe when the lookup takes a SID string; else
  `NT AUTHORITY\SYSTEM` and `BUILTIN\Administrators`; else unresolved, so only the caller is trusted.
  `UserPrincipal.equals` compares SIDs in OpenJDK's Windows principals. `isAdmin` is
  `nt.getGroupIDs()` holding `S-1-5-32-544`. Whether `LookupAccountName` takes a SID string is unverified
  (ADR nv-1); `CacheWindowsTest.wellKnownSidsResolve` pins it.
- **Unknown identity.** When `jdk.security.auth` is absent from a trimmed runtime (`LinkageError`) or a native call
  fails, the identity is unknown. `discover` then skips the cache without an error. `download` throws `CACHE`
  ("cannot determine the user this JVM runs as; run on a full JDK, or add module jdk.security.auth"). Nothing
  is created first.

**Checks.**

| Directory | Unix | Windows |
|---|---|---|
| `<root>` | Refused when world-writable without the sticky bit; when owned by a uid that is neither the caller nor 0; when group-writable without the sticky bit and not the caller's. Mode and uid from `Files.getAttribute(p, "unix:mode")` and `"unix:uid"` (OpenJDK's `unix` view, [source](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.base/unix/classes/sun/nio/fs/UnixFileAttributeViews.java)). A root that is a link is resolved once with `toRealPath()`. | Refused when an ALLOW entry grants `DELETE_CHILD`, `WRITE_ACL` or `WRITE_OWNER` to a principal outside the trusted set: those let another user rename or take over `ocx-sdk`. Rust checks nothing here (`cache.rs:706`). |
| `ocx-sdk`, `v1`, a version and a target directory | Read with `NOFOLLOW_LINKS`: must be a directory, not a link; `mode & 022 == 0`; owner uid equals the caller's. Created with `PosixFilePermissions` `rwx------` and set again after creation. | Must be a directory with no reparse point: `NOFOLLOW_LINKS`, not a link, not `isOther()`, and bit `0x400` clear in `dos:attributes`. **Owner** (`Files.getOwner`) is the caller, or Administrators when `isAdmin`: an elevated token creates objects owned by Administrators, as git's ownership check also accepts ([mingw.c](https://raw.githubusercontent.com/git/git/master/compat/mingw.c)). **ACL** (`AclFileAttributeView.getAcl()`): no ALLOW entry grants `WRITE_DATA`, `APPEND_DATA`, `ADD_SUBDIRECTORY`, `DELETE`, `DELETE_CHILD`, `WRITE_ACL` or `WRITE_OWNER` to a principal outside the trusted set. |

- The trusted set on Windows is the caller, `SYSTEM` and Administrators, each when resolved. An inherited
  `Authenticated Users` Modify entry, the default under a directory on `C:\`, is therefore refused; the default
  `LOCALAPPDATA` DACL (caller, `SYSTEM`, Administrators) passes, so a Rust-written entry there is trusted.
- Creation on Windows: `Files.createDirectory(ocxSdk)`, then `AclFileAttributeView.setAcl` with exactly one ALLOW
  entry for the caller (every `AclEntryPermission`, `FILE_INHERIT` and `DIRECTORY_INHERIT`), then the ACL is read
  back and checked as above. A creation-time `acl:acl` attribute is not used: the JDK never sets
  `SE_DACL_PROTECTED`, and Windows merges the parent's inheritable entries into a creator DACL that lacks it
  ([DACL for a new object](https://learn.microsoft.com/en-us/windows/win32/secauthz/dacl-for-a-new-object)).
  Whether `setAcl` leaves the DACL exactly as given is unverified (ADR nv-1); the read-back check holds either way,
  because it refuses a foreign write entry, whatever merged it in.
- The decisions are pure functions in `WindowsTrust` over plain values: `ownerProblem(UserPrincipal owner,
  CallerIdentity id)`, `aclProblem(List<AclEntry> acl, Set<UserPrincipal> trusted, boolean root)`, and
  `reparseProblem(int dosAttributes)`. `AclEntry` and a test `UserPrincipal` build on every OS, so the unit tier
  covers every branch on Linux (`WindowsTrustTest`); only the attribute reads run on the Windows host.
- A refused directory, an unknown identity, or a staging owner the identity does not accept is `CACHE` on the
  download path and a silent skip on the discover path.
- `Trusted` records `<root>/ocx-sdk`'s `fileKey()` when it passed (device and inode on Unix; `null` on Windows).
  `Trusted.recheck()` runs the checks again right before a binary below it runs or is returned, and on Unix also
  compares the key, so a directory swapped in between is caught (Rust `cache.rs:123-145`).

### 8.4 Move aside and sweep

- `moveAside(entry)`: `Files.move(entry, <version dir>/.trash-<token>, ATOMIC_MOVE)`, then a best-effort recursive
  delete that never follows a link. A failed delete is ignored: the rename already freed the name.
- Concurrency between processes uses no lock (Rust `cache.rs:4`): every installer stages privately and the one
  atomic rename decides; a loser adopts the winner. This holds between JVMs, between threads of one JVM (each call
  has its own token) and between the Java and the Rust SDK. `Files.move` with `ATOMIC_MOVE` onto an existing target
  is implementation-specific ([Files](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/file/Files.html));
  an entry directory is never empty, so on Unix `rename(2)` fails and on Windows the directory replace fails, and
  both read as a lost race.

## 9. Transport

Serves C-216, C-217, C-222, C-223. `java.net.http.HttpClient` only.

### 9.1 Client

- `HttpClient.newBuilder().followRedirects(Redirect.NEVER).connectTimeout(30 s).sslContext(ctx).proxy(selector)`
  plus `.authenticator(auth)` when proxy credentials exist. Redirects are followed by hand, so every hop is
  checked: at most 5 hops, and a sixth `Location` is a final `NETWORK` with no request; each `Location` resolved
  against the request URI must be https with no userinfo, else `NOT_HTTPS` or `URL_CREDENTIALS`. A redirect
  response body is discarded.
- `.version(HttpClient.Version.HTTP_1_1)`. One large GET gains nothing from HTTP/2 multiplexing, JDK 17 updates
  carried HTTP/2 flow-control fixes ([JDK-8342075](https://mail.openjdk.org/pipermail/net-dev/2024-October/024211.html)),
  and Rust's `ureq` speaks HTTP/1.1 only, so this also matches Rust. It removes a variable; it is not a proven cure
  for a stall, which the stall deadline of section 9.3 still ends.
- One client per `download` call, never a static one, so no state outlives a call in a Gradle daemon. JDK 17's
  `HttpClient` has no `close()`; JDK 21 made it `AutoCloseable`
  ([JDK-8304165](https://bugs.openjdk.org/browse/JDK-8304165)). In a `finally` block, after every response body is
  closed or its subscription cancelled and the file channel closed, the call runs
  `if (client instanceof AutoCloseable c) c.close()` and ignores any failure. This compiles under `--release 17`,
  frees the selector thread at once on 21 and later, and leaves 17 to the garbage collector. `close()` waits for
  in-flight exchanges, hence the order.

### 9.2 Trust roots and the CA bundle

- No bundle: the JDK default `SSLContext`.
- A bundle (`withCaBundle`, else `OCX_INSTALL_CA_BUNDLE`): a value containing `-----BEGIN` is inline PEM text;
  otherwise it is a file path read with a 4 MiB cap. `Pem` cuts each `-----BEGIN CERTIFICATE-----` to
  `-----END CERTIFICATE-----` block and decodes it with `CertificateFactory.getInstance("X.509")`; other blocks and
  comment lines are ignored. Zero certificates, an unreadable file or a bad block is `CA_BUNDLE`. The certificates
  go into an in-memory `KeyStore` feeding a `TrustManagerFactory` with `PKIX`: the bundle replaces the trust roots,
  as in Rust (`http.rs:150-177`) and the installer.
- Hand-off: when a bundle was used and the snapshot has no `OCX_EXTRA_CA_CERTS`, `Found.toOcx()` sets
  `PublicEnv.OCX_EXTRA_CA_CERTS` to the value as supplied: inline PEM text unchanged, a path made absolute. The
  installer hands the value as supplied too (`../www-setup/src/install.sh:963-981`); Rust hands an absolute path only.

### 9.3 Streaming download

The body is read by a hand `HttpResponse.BodySubscriber` (`Fetch`) that writes each delivered buffer to a
`FileChannel`, updates a `MessageDigest` (`SHA-256`), counts bytes against the cap, and requests one buffer at a
time. The calling thread waits on the response future in slices of at most 1 s and enforces:

- a response-header deadline of 30 s (`HttpRequest.timeout`);
- a stall deadline of 30 s since the last delivered buffer;
- a total deadline of 15 minutes for one transfer;
- the thread's interrupt, which cancels the transfer, re-sets the flag and surfaces as `NETWORK` with the
  `InterruptedException` as cause.

On any deadline or cap the subscription is cancelled and the partial file deleted. The manifest uses the same
subscriber into a capped byte buffer. Every response status of 400 or more, except a redirect, is `HTTP` with the
status; 407 is `PROXY_AUTH` (section 9.6).

### 9.4 Transport retry

Each fetch (manifest, archive) runs at most 3 times, waiting 1 s then 2 s, for an `IOException` from the client
(connection, TLS handshake, reset, stall) and for the statuses 408, 429 and 500 to 599. A checksum mismatch, a cap
hit, a non-https hop, a 4xx other than 408 and 429, and a TLS certificate refusal
(`SSLHandshakeException` whose cause chain holds a `CertificateException`, decided by type, not message) are final.
This is the installer's fixed rule (`discover_gradle_precedent_ocx_cli.md` 5.1) and Rust's (`manifest.rs:99-123`).
It is not the `RetryPolicy` of section 3, which governs `ocx` commands. `Retry-After` and jitter are not honoured:
the fixed schedule is shared by the installer and Rust, and changing it is a family change in all three at once
(driver "Rust parity"), not a Java one.

### 9.5 Display form of a URL

Every URL in an exception message, a `toString` and `source.json` has its userinfo, query and fragment removed
(`DisplayUrl`, Rust `error.rs:5-15`): a signed mirror URL never leaks its signature.

The same holds for the cause chain. A `URISyntaxException` or `IllegalArgumentException` from parsing a dist URL, a
mirror URL, a `Location` header or a proxy variable echoes its whole input, userinfo and query included. Such a
parse failure is therefore thrown with no cause; Rust drops the parser error for the same reason
(`http.rs:56-60`). Kinds `PROXY` and `URL_CREDENTIALS` never carry a cause. The causes that may ride are those whose
messages hold no input URL: `IOException` from the client, `SSLHandshakeException`, `ZipException`,
`InterruptedException`, `AccessDeniedException` and the generated `OcxException`.

### 9.6 Proxy

`ProxyChoice` picks one source, in this order:

1. **JVM properties.** When the system property `https.proxyHost` is non-empty: `ProxySelector.getDefault()`, which
   reads `https.proxyHost`, `https.proxyPort` and `http.nonProxyHosts`
   ([networking properties](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/net/doc-files/net-properties.html)).
   Credentials from the system properties `https.proxyUser` and `https.proxyPassword`, the names Gradle documents
   for `systemProp.*` ([Gradle networking](https://docs.gradle.org/current/userguide/networking.html)); the JDK
   itself defines no such property.
2. **Snapshot variables.** The first non-empty of `https_proxy`, `HTTPS_PROXY`, `all_proxy`, `ALL_PROXY` (Rust's
   precedence, `http.rs:13-16`; `HTTP_PROXY` is not read, every request is https). Its scheme must be `http`.
   An `https` scheme is `PROXY` ("java.net.http cannot use TLS to a proxy; use an http:// proxy URL"): the
   client always speaks a plaintext `CONNECT` to a proxy, so accepting it would send the tunnel target and any
   credentials in clear to a proxy the user configured as TLS. Rust's `ureq` speaks TLS to an https proxy
   (`http.rs:196-202`); named in section 17.2. Any other scheme is `PROXY` too. Host and port go to a hand
   `ProxySelector` that returns `DIRECT` for a host matched by
   `no_proxy` or `NO_PROXY` (`*`, or the host itself, or a label-boundary suffix; a port in an entry is ignored).
   Userinfo in the proxy URL becomes the proxy credentials. A value that does not parse is `PROXY`, whose message
   names the variable and never echoes the value.
3. **Default.** `ProxySelector.getDefault()`, which goes direct unless the JVM was started with
   `java.net.useSystemProxies=true`.

Credentials reach the client through an `Authenticator` that answers only `RequestorType.PROXY`. The JDK disables
Basic authentication for HTTPS tunnelling by default (`jdk.http.auth.tunneling.disabledSchemes=Basic` in JDK 17's
[net.properties](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.base/share/conf/net.properties),
read by `java.net.http`'s
[Utils](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.net.http/share/classes/jdk/internal/net/http/common/Utils.java)).
The SDK never changes that property; a 407 is `PROXY_AUTH`. `java.net.http` reads the property once, in `Utils`'
static initializer, so a value set after another library loaded the client has no effect. The message therefore
says: "the proxy demands Basic authentication, which the JDK disables for tunnels; start the JVM with
`-Djdk.http.auth.tunneling.disabledSchemes=` (for a Gradle build, in `org.gradle.jvmargs`, not a `systemProp`
line)". Whether JDK 17 reports a failed `CONNECT` as a 407 response or as an `IOException` is pinned by
`ProvisionNetTest.proxyDemandingBasicIsProxyAuth`; that the message's advice is true is pinned by
`ProvisionNetTest.tunnelingPropertyIsReadOnce`, which runs a child JVM that sets the property after the client
loaded and still sees the 407.

## 10. Knob table

Serves C-220, C-221. The 39 rows of the Rust fixture (`RUST/tests/fixtures/www-setup-knobs.toml`) are vendored
byte for byte as `ocx-sdk/src/test/resources/knobs/www-setup-knobs.toml` with a `PROVENANCE` line; the Java-only rows
live in `jvm-knobs.toml` beside it. Classes: **honoured** (provision reads it, so its name is in the provision
sources), **ignored** (accepted, changes nothing, its name is nowhere in the hand sources), **session** (the `ocx`
child reads it; the session may set it, provision never does), **named** (provision neither reads nor sets it;
its name appears in the hand sources only inside a message text, as the caller's fix). The parity scan treats a
named knob as allowed in a string literal and refuses it in a `System.getProperty`, `System.getenv`,
`System.setProperty` or snapshot read.

| Knob | Origin | Class | Java behaviour and reason |
|---|---|---|---|
| `OCX_INSTALL_VERSION` | www-setup | honoured | `withVersion`; `latest` and `latest-next` resolve a channel, as in the installer |
| `OCX_INSTALL_DIST_URL` | www-setup | honoured | `withDistUrl`; https only; a `<64 hex>.json` URL self-verifies |
| `OCX_INSTALL_MIRROR_URL` | www-setup | honoured | `withMirrorUrl`; `<mirror>/<tag>/<filename>`; https only |
| `OCX_INSTALL_CA_BUNDLE` | www-setup | honoured | `withCaBundle`; a path or inline PEM text, as the installer reads it; replaces the trust roots |
| `OCX_INSTALL_FORCE` | www-setup | honoured | `withForce`; truthy set `1 true yes TRUE YES True Yes`, anything else false |
| `OCX_INSTALL_QUIET` | www-setup | ignored | provision prints nothing |
| `OCX_INSTALL_PRINT_PATH` | www-setup | ignored | `Found.getPath()` returns the path; nothing is printed |
| `OCX_INSTALL_NO_SMOKETEST` | www-setup | ignored | the smoke handshake always runs: it decides whether an entry is usable |
| `OCX_INSTALL_DOWNLOADER` | www-setup | ignored | no curl or wget; `java.net.http` downloads |
| `OCX_INSTALL_REPO` | www-setup | ignored | URLs come from the manifest; the installer uses it only in an error link |
| `OCX_INSTALL_NO_SETUP` | www-setup | ignored | provision never runs `ocx self setup`, so it behaves as if set |
| `OCX_NO_MODIFY_PATH` | www-setup | ignored | provision edits no PATH or profile |
| `GITHUB_PATH` | www-setup | ignored | provision writes nothing outside the cache |
| `OCX_HOME` | www-setup | session | the child reads it; the SDK installs into its own cache, not below `OCX_HOME` |
| `OCX_MANAGED_CONFIG` | www-setup | session | reaches `ocx self setup` in the installer; the SDK never runs setup |
| `with_force` | python-sdk-gap | honoured | the setter `withForce` |
| `OCX_EXTRA_CA_CERTS` | python-sdk-gap | honoured | read for presence only: a set value suppresses the hand-off of section 9.2 |
| `OCX_OFFLINE` | python-sdk-gap | session | `Session.withVar(PublicEnv.OCX_OFFLINE, ...)` |
| `OCX_FROZEN` | python-sdk-gap | session | as above |
| `OCX_PATCHES` | python-sdk-gap | session | as above; the caller's JSON text, unparsed |
| `OCX_PATCH_SNAPSHOT` | python-sdk-gap | session | as above |
| `OCX_REMOTE` | python-sdk-gap | session | as above |
| `OCX_BLOB_DIR` | python-sdk-gap | session | as above |
| `OCX_BLOB_CACHE_DIR` | python-sdk-gap | session | as above |
| `OCX_ALLOW_YANKED` | python-sdk-gap | session | as above |
| `OCX_DEFAULT_REGISTRY` | python-sdk-gap | session | as above |
| `OCX_TELEMETRY` | python-sdk-gap | session | as above |
| `OCX_BINARY_PIN` | sdk | honoured | discovery step 2 |
| `PATH` | sdk | honoured | discovery step 3 |
| `Path` | sdk | honoured | the Windows spelling of `PATH` |
| `XDG_CACHE_HOME` | sdk | honoured | default cache root, Linux and others |
| `HOME` | sdk | honoured | default cache root, Linux and macOS |
| `LOCALAPPDATA` | sdk | honoured | default cache root, Windows |
| `HTTPS_PROXY` | proxy | honoured | section 9.6 step 2 |
| `https_proxy` | proxy | honoured | section 9.6 step 2, wins over `HTTPS_PROXY` |
| `ALL_PROXY` | proxy | honoured | section 9.6 step 2 |
| `all_proxy` | proxy | honoured | section 9.6 step 2 |
| `NO_PROXY` | proxy | honoured | section 9.6 step 2 |
| `no_proxy` | proxy | honoured | section 9.6 step 2, wins over `NO_PROXY` |

Rows of `jvm-knobs.toml`, the Java additions:

| Knob | Origin | Class | Java behaviour and reason |
|---|---|---|---|
| `NO_COLOR` | www-setup-shared | ignored | provision prints nothing; the child inherits it unchanged |
| `TMPDIR` | www-setup-shared | ignored | staging lives in the cache root, never in a temp directory |
| `SSL_CERT_FILE` | www-setup-shared | ignored | the installer exports it for an `ocx` older than 0.7.0, which this SDK refuses |
| `https.proxyHost` | jvm-property | honoured | section 9.6 step 1, through `ProxySelector.getDefault()` |
| `https.proxyPort` | jvm-property | honoured | as above |
| `http.nonProxyHosts` | jvm-property | honoured | as above |
| `https.proxyUser` | jvm-property | honoured | Gradle's documented name; becomes the proxy `Authenticator` |
| `https.proxyPassword` | jvm-property | honoured | as above; never in a message or `toString` |
| `java.net.useSystemProxies` | jvm-property | honoured | section 9.6 step 3, through the JDK default selector |
| `jdk.http.auth.tunneling.disabledSchemes` | jvm-property | named | read by the JDK only; named in the `PROXY_AUTH` message, never read or set by the SDK |
| `user.name` | jvm-property | ignored | never the identity: a `-D` override or a passwd-less uid would change it; section 8.3 uses `jdk.security.auth` |
| `os.name` | jvm-property | honoured | section 6.1 |
| `os.arch` | jvm-property | honoured | section 6.1 |

`ProvisionEnvironment` holds the honoured environment names as a code constant; `ProvisionParityTest` asserts it
equals the honoured environment rows of both files, minus `with_force`.

## 11. Errors

Serves C-224, C-225. Clause SDK-ERR-01.

The generated `OcxException` has a package-private constructor (ADR 0001 design section 8), so no hand exception can
join that family, and none tries. The hand layer has one exception class, and passes every generated exception
through unchanged:

| Hand surface | Throws |
|---|---|
| `Session.applyTo` | the generated `OcxInvalidArgumentException` from `Ocx.withEnv` or `withSecretEnv`, unchanged |
| `RetryPolicy.call`, `execute` | the last attempt's exception, the same instance; `OcxCancelledException` for a cancelled wait; `IllegalArgumentException` from a setter given a negative `Duration` |
| `Provision.*` | `OcxProvisionException`; a generated handshake exception rides as its cause or as a `Rejection` cause |

```java
/** Why provision could not provide an ocx binary. Unchecked and Serializable; no public constructor. */
public final class OcxProvisionException extends RuntimeException {
    public Kind getKind();
    /** The binary, cache path or file concerned, when one is. Stored as text; rebuilt with Path.of. */
    public @Nullable Path getPath();
    /** The URL concerned, in display form (no userinfo, query or fragment), when one is. */
    public @Nullable String getUrl();
    /** The HTTP status for kind HTTP or PROXY_AUTH, else 0. */
    public int getStatus();
    /** Every candidate discovery turned down, for NOT_FOUND; empty otherwise. */
    public List<Rejection> getRejected();

    /** A switch over Kind keeps a default branch: a later release may add a kind (section 13). */
    public enum Kind {
        NOT_FOUND, PIN_REJECTED, INCOMPATIBLE, NOT_HTTPS, URL_CREDENTIALS, NETWORK, PROXY, PROXY_AUTH, CA_BUNDLE,
        HTTP, MANIFEST, NO_RELEASE, CHECKSUM_MISMATCH, TOO_LARGE, UNSUPPORTED_PLATFORM, UNSUPPORTED_ARCHIVE,
        ARCHIVE, CACHE, IO
    }
}
```

- Kinds follow Rust's `bootstrap::Error` variants (`RUST/src/bootstrap/error.rs:37-95`) plus `PROXY_AUTH`. The
  explicit binary and the pin share `PIN_REJECTED`; `getPath()` tells them apart.
- `getMessage()` is built from the typed fields and names the next action, as Rust's `Display` does; nothing in the
  SDK reads it. Callers branch on `getKind()`.
- The cause chain keeps the JDK exception (`IOException`, `SSLHandshakeException`, `ZipException`) or the generated
  `OcxException` (JAVA-ERR-04), except a URL or proxy parse failure, which carries no cause (section 9.5).
  `serialVersionUID` is declared (JAVA-ERR-08); the JDK causes and the generated exceptions are serializable
  (ADR 0001 C-122).
- Serialized form: the path is a private `String` (its `toString()`), `getPath()` rebuilds it with `Path.of`; the
  rejections are a `List.copyOf` of `Rejection`, which stores its path the same way. This follows ADR 0001's
  `OcxFailedException`, which stores its document as JSON text (design section 8).
- No `isRetryable()`: transport retries run inside provision (section 9.4), and the `RetryPolicy` governs `ocx`
  commands only.

## 12. The API in three languages

One end-to-end use: find or download `ocx`, configure a session, run a command with retry, handle a failure.
These are the bodies of the consumer tests of section 14 (`ConsumerJavaTest`, `ConsumerKotlinTest`,
`ConsumerGroovyTest`), so they compile on every change and run against the accept binding.

```java
import java.nio.file.Path;
import java.util.List;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.PackagePullArgs;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.OcxProvisionException;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;
import sh.ocx.sdk.retry.RetryPolicy;
import sh.ocx.sdk.session.Session;
import sh.ocx.sdk.types.ExitCode;

Found found;
try {
    found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(Path.of("build/ocx")));
} catch (OcxProvisionException e) {
    if (e.getKind() == OcxProvisionException.Kind.UNSUPPORTED_PLATFORM) { /* ask for OCX_BINARY_PIN */ }
    throw e;
}
Ocx ocx = Session.empty()
        .withVar(PublicEnv.OCX_HOME, home.toString())
        .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token)
        .applyTo(found.toOcx());
try {
    var pulled = RetryPolicy.defaults().call(() -> ocx.packagePull(new PackagePullArgs(List.of("ocx.sh/jq:1.7"))));
} catch (OcxFailedException e) {
    if (ExitCode.NOT_FOUND.equals(e.getExitCode())) { /* the package does not exist */ }
    else throw e;
}
```

```kotlin
import java.nio.file.Path
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackagePullArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.provision.OcxProvisionException
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions
import sh.ocx.sdk.retry.RetryPolicy
import sh.ocx.sdk.session.Session
import sh.ocx.sdk.types.ExitCode

val found = try {
    Provision.ensure(ProvisionOptions.defaults().withCacheDir(Path.of("build/ocx")))
} catch (e: OcxProvisionException) {
    if (e.kind == OcxProvisionException.Kind.UNSUPPORTED_PLATFORM) { /* ask for OCX_BINARY_PIN */ }
    throw e
}
val ocx = Session.empty()
    .withVar(PublicEnv.OCX_HOME, home.toString())
    .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token)
    .applyTo(found.toOcx())
try {
    val pulled = RetryPolicy.defaults().call { ocx.packagePull(PackagePullArgs(listOf("ocx.sh/jq:1.7"))) }
} catch (e: OcxFailedException) {
    if (e.exitCode != ExitCode.NOT_FOUND) throw e
}
```

```groovy
import groovy.transform.CompileStatic
import java.nio.file.Path
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackagePullArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.provision.Found
import sh.ocx.sdk.provision.OcxProvisionException
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions
import sh.ocx.sdk.retry.RetryPolicy
import sh.ocx.sdk.session.Session
import sh.ocx.sdk.types.ExitCode

Found found
try {
    found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(Path.of('build/ocx')))
} catch (OcxProvisionException e) {
    if (e.kind == OcxProvisionException.Kind.UNSUPPORTED_PLATFORM) { /* ask for OCX_BINARY_PIN */ }
    throw e
}
def ocx = Session.empty()
    .withVar(PublicEnv.OCX_HOME, home.toString())
    .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token)
    .applyTo(found.toOcx())
try {
    def pulled = RetryPolicy.defaults().call { ocx.packagePull(new PackagePullArgs(['ocx.sh/jq:1.7'])) }
} catch (OcxFailedException e) {
    if (e.exitCode != ExitCode.NOT_FOUND) throw e
}
```

Notes: the methods are `applyTo`, not `apply`, and `execute`, not `run`, because a member named after a Kotlin
scope function wins over it silently at the call site (section 1). The Groovy consumer runs `@CompileStatic`, as ADR 0001's additive proof does. `PackagePullArgs` and the
return type of `packagePull` follow the generated output mode; the consumer tests use `var`, `val` and `def` so
the example does not depend on it.

## 13. Evolution

Serves C-226. Clause SDK-API-01.

- Public: the 10 types of section 1's public column and their public members. Everything else is package-private.
- Gate: japicmp on `:ocx-sdk` covers the hand packages with the generated ones, bound to `check` and ahead of every
  publish task (JAVA-API-02), with the loud skip line while no release exists (mandate). `HandApiShapeTest` covers
  what japicmp cannot see (section 14).
- japicmp configuration, pinned: `failOnModification = true` and `failOnSourceIncompatibility = true`. The plugin's
  defaults fail on nothing ([japicmp-gradle-plugin](https://github.com/melix/japicmp-gradle-plugin)), and the
  README's account of how the two flags interact was not run. So the flags are proved, not trusted:
  `:ocx-sdk:japicmpSelfTest`, bound to `check`, compares small fixture jar pairs with the same configuration. An
  added `withX` method must pass. Each of these must fail: a removed method, a changed return type, a new abstract
  method on an interface such as `Sleeper` (japicmp's `METHOD_ADDED_TO_INTERFACE` is source-incompatible). A pair
  whose jars both hold a `module-info.class` compiled with `--release 17` must run clean. Whether japicmp reports a
  removed `exports` line is not relied on: `ModuleExportsTest` asserts the exact export list (S-241).
- Nullness is invisible to japicmp: a return turned `@Nullable` or a parameter turned non-null is an annotation
  change it rates compatible, yet Kotlin reports JSpecify mismatches as errors by default
  ([Kotlin Java interop](https://kotlinlang.org/docs/java-interop.html)). `HandApiShapeTest.nullnessMatchesTheSnapshot`
  dumps each public hand member's `TYPE_USE` nullness, read through `getAnnotatedReturnType()` and
  `getAnnotatedParameterTypes()`, and compares it with the committed `src/test/resources/api/hand-nullness.txt`.
  A minor may only widen a parameter to `@Nullable` or narrow a return to non-null; the file changes in the same
  commit. The Kotlin consumer compiles with `allWarningsAsErrors`.
- Growth rules, each a minor release:
  - a new option is a new `withX` on `ProvisionOptions` or `RetryPolicy` with a default that keeps today's behaviour;
  - a new `Kind`, `Source` or `Channel` constant; each enum's Javadoc says a switch keeps a default branch, because
    a Java 21 exhaustive `switch` and a Kotlin `when` without `else` break at source level on a new constant, which
    japicmp reports as compatible;
  - a new getter on `Found`, `Rejection` or the exception;
  - a new static entry point on `Provision`.
- Never in a minor: a changed parameter or return type (JAVA-API-01), a public constructor on a final value type,
  a second method on `Sleeper`, an `Optional`, an overload that differs only in a functional type, an inlined
  `public static final` primitive or `String`, a narrowed nullness, a method named after a Kotlin scope function.
- A ledgered `ocx` contract break reaches the hand layer only through generated names (a removed `PublicEnv`
  constant fails a caller's compile), so it rides the generated layer's major release (ADR 0001 section 10).
- Deprecation: `@Deprecated(since = ...)` with a Javadoc `@deprecated`, kept at least one minor (JAVA-API-05).

## 14. Tests and gates

Serves every scenario. All under `TEST`, JUnit 6. White-box tests sit in the package they test; API-shape tests sit
in `sh.ocx.sdk.handshape` so they see only the public surface. Each suite counts its selected cases, and a run
that selects none fails (plan T1 C-018).

### 14.1 Tiers

| Tier | Gradle task | Needs | Runs on | Wired into |
|---|---|---|---|---|
| unit | `test` and the JDK legs | nothing | Linux, macOS, Windows (every leg of `testBasic`; all five legs in `testDeep`) | `check` |
| provision | `provisionTest` (tag `provision`) | `OCX_SDK_TEST_BINARY` (accept binding), `OCX_SDK_TEST_REFUSED_BINARY` (the `ocx-previous` binding) | Linux every change; macOS and Windows in the deep tier | `task test:integration`, accept pass only |
| integration | `integrationTest` (tag `integration`) | `OCX_SDK_TEST_BINARY`, `OCX_SDK_TEST_EXPECT`, `OCX_SDK_TEST_CORE` | once per `ocx.sh/ocx/cli` binding; Linux every change, three OS deep | `task test:integration` |
| consumer | `consumerTest` (Java, Kotlin, Groovy source sets on the classpath) | compile always; the run needs `OCX_SDK_TEST_BINARY` | Linux | `check` compiles; `task test:integration` runs |

A missing variable fails the suite with a message naming `task test:integration`, as Rust's suite panics. The two
binary-bound tiers are not attached to Gradle `check`, because only the task loop resolves the binding binaries
(named deviation from JAVA-TEST-06, section 17).

### 14.2 Fixtures

| Fixture | Where | What |
|---|---|---|
| `TestPki` | `TEST/sh/ocx/sdk/provision/support` | runs the JDK's own `keytool` (`<java.home>/bin/keytool[.exe]`) once per test JVM: a CA key pair with `-ext bc:c`, a leaf for `localhost` and `127.0.0.1` signed with `-gencert` and `-ext san=dns:localhost,ip:127.0.0.1`, exported as PEM and a PKCS12 server store into a temp directory. The JDK has no public certificate builder; keytool needs no dependency |
| `TlsServer` | same | `com.sun.net.httpserver.HttpsServer` on `127.0.0.1:0` (module `jdk.httpserver`, test only) serving a fixture `dist.json`, archives, redirects, slow and truncated bodies, and chosen statuses |
| `ConnectProxy` | same | a `ServerSocket` CONNECT proxy that records each tunnel's host and can answer 407 with `Proxy-Authenticate: Basic` |
| `Archives` | same | builds tar.gz (ustar, pax `path`, GNU `L`, links, directories, duplicates, a base-256 size, a truncated stream) and zip archives in memory around given bytes |
| `Binaries` | same | `accept()` and `refused()` copy the binding binaries into a temp tree; `garbage()` writes an executable named `ocx` or `ocx.exe` whose first line is `#!` and the path of an interpreter that does not exist, then fixed 0xff bytes (the kernel refuses it with "no such file", so the JDK never falls back to `/bin/sh`) |
| knob files | `ocx-sdk/src/test/resources/knobs/` | `www-setup-knobs.toml` (vendored), `jvm-knobs.toml`, `PROVENANCE`; a 40-line TOML-subset reader in test code |

No test uses a shell script as an `ocx` stand-in: discovery refuses `.cmd` and `.bat` on Windows, so every
binary-bound test runs the real binding binaries on every OS, and a binary that must fail to start is a file whose first line names an
interpreter that does not exist.

### 14.3 Unit tier (no binary; every OS)

| Test class | Scenarios | Asserts |
|---|---|---|
| `SessionTest` | S-201 to S-204 | `sessionNamesArePublicEnvVars` (every name a session can hold comes from `PublicEnv.all()` or a `PublicEnv` pattern's `fill`; reflection finds no `String`-named writer); insertion order and last-wins through a recording of `Ocx.toString()`; values unchanged byte for byte (non-ASCII, `=` in the value, JSON text); a secret value absent from `Session.toString()` and from the applied `Ocx.toString()`, under an ordinary and a secret name; the session reusable after `applyTo` |
| `RetryPolicyTest` | S-205 to S-214 | `mutatingNeedsOptIn`; `neverRetriesPassthrough` (every `Contract` passthrough command, with and without opt-in); `neverRetriesAnUnknownOrEmptyCommand`; `everyCommandFollowsItsSet` (all of `Contract.commands()`); `classificationReadsNoMessage` (two failures equal but for the message decide alike); `timedOutAndCancelledAreNotRetried`; `defaultsMatchTheSharedSchedule`; `delayWithoutJitterIsTheBound`; `delayWithJitterStaysInsideTheBound` (10,000 draws); `extremeValuesSaturate` (S-246: `withAttempts(0)` and `withAttempts(-5)` make one attempt; `delay(0)` and `delay(-1)` equal `delay(1)`; `delay(Integer.MAX_VALUE)` with `Duration.ofDays(200_000)` delays, jitter on and off, throws nothing and stays in `[0, Long.MAX_VALUE]` ns); `returnsTheSameInstanceWhenAttemptsRunOut`; `nonOcxExceptionPropagatesAtOnce`; `waitsOnlyBetweenAttempts` (recording sleeper); `cancelDuringWaitEndsTheWaitLongBeforeItsDelay` (a 30 s delay, real sleep, an exact bound of 10 s; the 10 ms slice is no longer measured); `interruptDuringWaitSetsTheFlag`. Failures come from `OcxFailedException.of(document)` with a fixture `ErrorDocument` (the generated public factory) |
| `TarGzMemberTest`, `ZipMemberTest` | S-225 to S-227, S-258 | flat and nested names; `./` prefix; a pax `path` and a GNU long name that rename an entry onto or away from `ocx`; symlink, hard link and directory named `ocx` skipped; duplicate refused; missing refused; member cap, stream cap and entry cap (tar and zip) each `TOO_LARGE` with no output left, per the table of section 7.1; a zip whose central directory repeats a name refused; `../ocx` and `/ocx` never matched; a refused pax size (header size 0 with pax `size=N`, and a `GNU.sparse.size` key, each `ARCHIVE`); a pax record with a non-decimal or overrunning length `ARCHIVE`; a GNU-format header whose prefix area holds other bytes reads the name field alone |
| `ManifestTest` | S-259 (C-216, C-217) | schema 1; channel pointers; null `latest_next` is `NO_RELEASE`; an absent `latest_next` left unset, not an error; an exact version absent; a pointer to a version with no row; gnullvm then msvc fallback; http row URL `NOT_HTTPS`; credentials in a row URL `URL_CREDENTIALS` and not echoed; a 63-hex digest `MANIFEST`; `../x` filename, a tag or filename outside `[0-9A-Za-z._+-]` and a `.` or `..` name `MANIFEST`; `.tar.xz` `UNSUPPORTED_ARCHIVE`; a duplicate key refused by the strict reader; `unknownPropertiesAreIgnored` (an unknown top-level, pointer and row key change nothing) |
| `DiscoveryRulesTest` | S-256, S-260 | no binary needed: `relativePinIsRejected` (a relative `OCX_BINARY_PIN` is `PIN_REJECTED` and no process starts); `reportSetExcludesErrorDocument` (the report set holds no `ErrorDocument`, and its size is the `Roots` count minus one, through `Contract.reports()`); the `.cmd` and `.bat` name rule |
| `TargetsTest`, `VersionsTest`, `DisplayUrlTest`, `PemTest` | none (C-212, C-216) | the table of section 6.1 from `os.name`, `os.arch` pairs and planted musl evidence; core version compare ignoring pre-release and build; userinfo, query and fragment removed; path versus inline PEM; comments before a block; zero certificates refused |
| `ProxyChoiceTest` | S-257 (C-222) | precedence JVM property, then snapshot, then default; `https_proxy` over `HTTPS_PROXY`; `NO_PROXY` label boundaries and `*`; a `socks5://` value is `PROXY` without the value in the message; `httpsProxySchemeIsRefused` (`https://user:pass@proxy:443` is `PROXY`, no cause, neither password nor host in the message) |
| `OptionsTest` | S-231 | setter over variable over default; empty variable unset; the `OCX_INSTALL_FORCE` truthy set; `toString` lists snapshot names only and display URLs |
| `ProvisionNetTest` | S-221 to S-224, S-234, S-235, S-247, S-255 | the download pipeline against `TlsServer` with a test `Smoke` that accepts (package-private seam), so no binary is needed: an http dist URL refused before any request (the server counts zero); the CA bundle as a path and as PEM text; the default trust store refusing the test CA as a final `NETWORK` with `SSLHandshakeException` cause and one request; a `<64 hex>.json` mismatch; an archive digest mismatch final after one request; 503 then 200 retried with 1 s and 2 s waits (injected); 404 final; `redirectHopsAreChecked` (five hops succeed; a sixth `Location` is final `NETWORK` with no request sent for it, as Rust's `max_redirects(5)` ends in `Network`, `http.rs:139`; an https-to-http hop `NOT_HTTPS`; a userinfo hop `URL_CREDENTIALS`); `versionThatIsNotPlainNamesNoDirectory` (a `latest` pointer and row with version `../x` are `CACHE`, no archive request, nothing created outside `v1`); a stalled body ended by the stall deadline (shortened through the seam); a body over the cap; a proxy through `ConnectProxy` named by `HTTPS_PROXY` and bypassed by `NO_PROXY`; `proxyDemandingBasicIsProxyAuth` (message names `org.gradle.jvmargs`); `tunnelingPropertyIsReadOnce` (child JVM) |
| `CacheTest` | S-219, S-229, S-252 | layout and names; `source.json` round trip, and an unknown property in it ignored; Unix: a group-writable `ocx-sdk` refused, a sticky world-writable root accepted, a link as `ocx-sdk` refused; discover skips an untrusted cache silently; download refuses it with `CACHE`; the sweep removes old `.tmp-` and `.trash-` entries and never follows a link; a swapped `ocx-sdk` caught by `recheck`; `adoptsARustWrittenEntry` (a fixture entry in Rust's exact `source.json` bytes is adopted); `entryRefusesAVersionThatIsNotPlain`; `identityIgnoresUserNameProperty` (Unix: child JVMs with `-Duser.name=?` and `-Duser.name=root` create, trust and adopt their own cache); an unknown identity (seam) is `CACHE` for download and a skip for discover |
| `WindowsTrustTest` | S-253, S-254 | every OS, pure functions over `AclEntry` lists and test principals: `foreignWriteEntryIsRefused` (an `Authenticated Users` Modify entry, and each write permission for a foreign principal, refused; `SYSTEM`, Administrators and the caller accepted; read-only foreign entries accepted); `administratorsOwnerAcceptedOnlyForAnAdmin`; the root rule (`DELETE_CHILD`, `WRITE_ACL`, `WRITE_OWNER` only); the reparse bit; unresolved well-known principals leave only the caller trusted |
| `CacheWindowsTest` | S-230 | Windows only (`@EnabledOnOs(WINDOWS)`): a junction as `ocx-sdk` refused; `createdDirectoryHasNoForeignWriter` (the created `ocx-sdk` ACL, read back through `AclFileAttributeView`, holds no ALLOW write entry outside caller, `SYSTEM`, Administrators, and its owner is accepted, on the runner's elevated token too); `wellKnownSidsResolve` (`lookupPrincipalByName` of `S-1-5-18` and `S-1-5-32-544`); an existing `ocx-sdk` given an inherited `Authenticated Users` Modify entry is skipped by discover and `CACHE` for download; `LOCALAPPDATA` default root |
| `ProvisionParityTest` | S-232, S-233 | `everyKnobHasAClassThatHolds`; `everyInstallerKnobIsHandledByTheTable`; `provisionReadsOnlyItsVariables` (the code allowlist equals the honoured rows; a source scan finds every `OCX_*`, `*_PROXY` and `*_proxy` literal of the hand sources in that set; no ignored name appears in any hand source); `anHonouredDistUrlReachesTheDownload`; `provisionNeverChangesTheEnvironmentOrRunsSetup` (scan: no `System.setProperty`, `self setup`, `config setup`, `ProcessBuilder`, `Runtime.getRuntime`) |
| `HandSourceScanTest` | S-240 | in `MAIN/sh/ocx/sdk/{session,retry,provision}`: `System.getenv` only in `ProvisionEnvironment`; no `System.out`, `System.err`, `printStackTrace`, `System.exit`; no `getMessage()` (extends ADR 0001's `ErrorFamilyTest.noMessageReadsOutsideGeneratedCode` to the hand packages); no `new ProcessBuilder` |
| `HandApiShapeTest` | S-239, S-249, S-251 | reflection over the three hand packages: no `Optional` anywhere in a signature; no two public methods of one class with one name and arity whose parameters differ only in functional-interface types; every public class final; every instance field of a public class `private final` and no public method named `set*`; no public constructor on `OcxProvisionException`, `Found`, `Rejection`, `Session`, `RetryPolicy`, `ProvisionOptions`; every `withX` returns a new instance and leaves the receiver unchanged; no public static final primitive or `String`; `Sleeper` has one abstract method; no public method named `run`, `apply`, `let`, `also`, `with`, `takeIf`, `takeUnless` or `use`; `onlyProvisionDefinesAnException` (the only `Throwable` subclass in the hand packages is `OcxProvisionException`); `nullnessMatchesTheSnapshot` (section 13) |
| `ModuleExportsTest` (ADR 0001) | S-241 | extended: `exports` equals the three generated plus the three hand packages; `requires java.net.http` and `requires jdk.security.auth` present |
| `InstallerPlaceTest` | none (C-219) | every OS through the move seam: an `AccessDeniedException` twice then success places the entry; ten in a row is `CACHE` with the last one as cause and a message naming an antivirus exclusion; the recorded waits are 50 ms doubling to a 1 s cap |
| `HandLayerPlacementTest` | S-242 | no file under `MAIN/sh/ocx/sdk/*.java`, `types/` or `json/`; every hand package has a `package-info.java` with `@NullMarked` |
| `OcxProvisionExceptionTest` | S-238, S-248 | one instance per `Kind` survives a serialization round trip with kind, path, URL, status and rejections equal, a `Rejection` path included; the OS's own path forms survive (Unix absolute; on Windows a drive letter and a UNC path); no public constructor; `noSecretInAnyMessageOrCause`: a planted proxy password, URL userinfo, query token and fragment appear in no `getMessage()`, `toString()` or `source.json`, walking `getCause()` and `getSuppressed()` recursively, before and after serialization |

### 14.4 Provision tier (binding binaries; accept pass)

| Test class | Scenarios | Asserts |
|---|---|---|
| `DiscoveryTest` | S-215 to S-218, S-261 | explicit binary wins over pin and PATH; `pathWalkAgreesWithGeneratedDiscover` (with the accept binary first on the test JVM's `PATH`, the hand walk over `System.getenv()` and `Ocx.discover()` name the same file); a rejected explicit binary is `PIN_REJECTED` even with a good PATH; a pin to the refused binary is `PIN_REJECTED` with an `OcxContractMismatchException` or `OcxUnsupportedException` cause; a `.cmd` pin refused before any process starts (Windows: process count; Unix: name rule); PATH skips the refused binary and adopts the cache; `garbage()` on PATH rejected with `OcxSpawnException`; an exact version unlike the binary's rejected; `latest` rejected by discover; min version above rejected; newest cache version first; discover leaves the cache tree byte-identical (snapshot of names, sizes and times before and after) and opens no socket (the snapshot's proxy points at a closed port and the dist URL at a counting server) |
| `ProvisionTest` | S-220, S-228, S-236, S-237 | end to end against `TlsServer` serving archives built around the accept binary (tar.gz on Unix, zip on Windows): `ensure` downloads when PATH is empty, `discover` then adopts the cache entry; a second `download` reuses it without fetching the archive; force replaces it; an archive around the refused binary is `INCOMPATIBLE` and leaves no entry; a nested `ocx-<target>/ocx` archive installs; `toOcx()` carries `OCX_EXTRA_CA_CERTS` unless the snapshot set it; 8 threads and 3 child JVMs downloading at once converge on one entry and every `Found` names it |
| `ProvisionWindowsTest` | none (C-219) | Windows only: force while the old `ocx.exe` is running replaces it in place; the zip member is `ocx.exe` |
| `SpawnBusyTest` | S-262 | Linux only: `acceptanceRetriesABusyBinary`, the shared acceptance of section 5.2 (as discovery runs it, and as download steps 14 and 16 run it) adopts a binary while another thread holds a write channel on it for 60 ms |

### 14.5 Integration tier (once per binding)

| Test | Expect | Asserts |
|---|---|---|
| `ProvisionIntegrationTest.discoverAcceptsTheTestedBinding` | accept | with the binding as `OCX_BINARY_PIN`, `discover` returns `Source.PIN`, a version whose core equals `OCX_SDK_TEST_CORE`, and a client whose `about()` decodes; every name of the report set is a key of the binding's `getContract().getReports()` |
| `ProvisionIntegrationTest.discoverRefusesTheOlderBindingAsAPin` and `discoverRefusesTheOlderBindingOnPath` | refuse | the pin is `PIN_REJECTED` with a generated refusal cause; with the binary only on PATH, `NOT_FOUND` lists it with its reason; no command process beyond `version` ran |
| `RetryIntegrationTest.aFailingCommandIsNotRetried` | accept | a command that fails with a non-retryable document runs once (a counting `StderrHandler` sees one process) |
| `ConsumerJavaTest`, `ConsumerKotlinTest`, `ConsumerGroovyTest` | accept | section 12 runs; the pulled package is absent in the test registry, so the `NOT_FOUND` branch is taken, or the registry-free subset stops after `found.toOcx().about()` |

### 14.6 Gates the layer joins

| Gate | Command | Hand-layer content |
|---|---|---|
| dependency gate | `task gradle:run -- :ocx-sdk:verifyNoRuntimeDependencies` (plan T1 C-020) and `task publish:check-metadata` | the hand layer uses only `java.base` and `java.net.http`; the POM keeps only the JSpecify line of ADR 0001 |
| API diff | `task gradle:run -- :ocx-sdk:japicmp` and `:ocx-sdk:japicmpSelfTest`, both bound to `check` | covers the hand packages; the self-test proves the pinned flags (section 13) |
| coverage | `jacocoTestCoverageVerification`, 90 % line and branch on the `test` task (Temurin 25), measured on the leg `check` runs, Linux in `verify-basic` (plan T1 C-019) | the unit tier must reach it without the binding tiers; the `provision` and `integration` tiers add evidence, not coverage. C-019 allows no `enabled =` or `onlyIf`, so nothing is excluded: every OS-specific decision is a pure function the unit tier drives on Linux (`WindowsTrust`, the move seam of `InstallerPlaceTest`, `Targets` from `os.name` pairs, both archive readers), and only the thin attribute reads and the in-place replace stay uncovered there |
| version records | `task scripts:records` | gains `Provision.java`'s tested-version literal, which must equal `ocx-sdk.tested-ocx` |
| Windows local | `scripts/wintest.sh` through `task test:windows` | the unit tier plus `provisionTest` on the Windows host before a push that fixes a Windows failure |

### 14.7 Which tests run where

| OS | Every change (`verify-basic`) | Deep tier (`verify-deep`) |
|---|---|---|
| Linux | unit (legs 25 and 17), provision, integration per binding with the registry, consumer | all five legs, everything |
| macOS | none | unit, provision, registry-free integration |
| Windows | none | unit, provision (`CacheWindowsTest`, `ProvisionWindowsTest`), registry-free integration |

## 15. Family clause table

This replaces the Java section of `languages.md` (via the `grimoire-lore` pull request of T8); ADR 0001's rows for
the generated layer are folded in. Every command runs from the repository root.

| Clause | Mechanism | Runnable check |
|---|---|---|
| SDK-WRAP-01 | Hand code calls generated public API only (separate packages); provision runs only `ocx --format=json version`; session inserts slugs verbatim through `EnvPattern.fill` | advisory `task lint:wrap` (ADR 0001 S-136); `HandSourceScanTest` finds no `ProcessBuilder`; review heuristic otherwise |
| SDK-GEN-01 | `OUT` is generated byte for byte; no hand file in a generated package | `task sdkgen:check`; `HandLayerPlacementTest` |
| SDK-DEC-01 | Generated strict reader over the corpus; the hand layer decodes only `dist.json` and `source.json`, through the same reader | `ConformanceTest.decodeCorpus`; `ManifestTest` |
| SDK-SPAWN-01 | Generated spawn by the table; the hand layer spawns only through `Ocx` | `SpawnConformanceTest.everyCase`; `HandSourceScanTest` |
| SDK-VER-01 | Generated handshake; discovery adopts only on a full contract match; `ocx-previous` binding expects refusal | `task test:integration` (`RealBinaryTest`, `ProvisionIntegrationTest`, `OCX_SDK_TEST_EXPECT=refuse`) |
| SDK-SURF-01 | `Session` takes only generated `EnvName`; provision reads only its allowlist through `ProvisionEnvironment` | `SessionTest.sessionNamesArePublicEnvVars`; `ProvisionParityTest.provisionReadsOnlyItsVariables` |
| SDK-PROV-01 | `Provision.discover` adopts first; `download` and `ensure` are the explicit calls; https, sha256, knob grammar; no setup, no PATH | `task test:integration` (provision tier) plus `ProvisionNetTest`, `ProvisionParityTest` in `check` |
| SDK-ERR-01 | Generated exceptions carry exit code and slug; hand code reads no message; provision branches on `Kind` | `ConformanceTest.decodeCorpus`; `ErrorFamilyTest.noMessageReadsOutsideGeneratedCode`; `HandSourceScanTest` |
| SDK-RETRY-01 | `RetryPolicy.shouldRetry` on `isRetryable()` and the exception's own command against `Contract.isMutating`, `isPassthrough`, `isKnownCommand`; shared defaults | `RetryPolicyTest.mutatingNeedsOptIn`, `neverRetriesPassthrough`, `defaultsMatchTheSharedSchedule`; shared cases: none yet upstream |
| SDK-IDIOM-01 | Zero runtime dependencies; three thin hand packages | `task gradle:run -- :ocx-sdk:verifyNoRuntimeDependencies`; `task publish:check-metadata` |
| SDK-API-01 | Required arguments as constructor parameters (generated), options as `withX` copies (both layers); japicmp with pinned flags; a nullness snapshot | `task gradle:run -- :ocx-sdk:japicmp`; `:ocx-sdk:japicmpSelfTest`; `HandApiShapeTest`; `task sdkgen:additive-proof` |

## 16. Plugin requirements L-1 to L-15

From `design_gradle_plugin.md` section 13. "Generated" rows are owned by ADR 0001 and listed for completeness.

| Req | Owner | Type and method |
|---|---|---|
| L-1 adopt-only discovery | hand | `Provision.discover(ProvisionOptions.defaults().withBinary(p).withCacheDir(dir))` returns `Found` with `getPath()`, `getSource()`; no network, no hashing, no writes, no static state (C-213); `.cmd` and `.bat` refused (C-212) |
| L-2 explicit provision | hand | `Provision.download(options.withCacheDir(dir))`: https only, sha256, `<64 hex>.json`, the four `OCX_INSTALL_*` value knobs, reuse keyed on the row digest (section 6 step 9), staging and atomic move, lockless across processes, `CHECKSUM_MISMATCH`, never setup or PATH; JVM proxy properties and `https.proxyUser`, 407 as `Kind.PROXY_AUTH` naming the tunnelling property |
| L-3 handshake and refusal | generated | `Ocx.handshake()`, `OcxContractMismatchException`, `OcxUnsupportedException`; the hand discovery surfaces them as `Rejection.getCause()` |
| L-4 global options | generated | `GlobalOptions`, `Ocx.withGlobals` |
| L-5 session over generated names | hand plus generated | `Session.withVar(EnvName, String)`, `withSecret`, `applyTo(Ocx)`; `PublicEnv.all()`, `isSecret`; removal through generated `Ocx.withoutEnv` |
| L-6 argument objects | generated | `ExecArgs`, `PackageExecArgs`, `EnvArgs`, `PackageEnvArgs`, `LockArgs`, `PullArgs` |
| L-7 streaming passthrough | generated (ADR 0001 C-128 to C-130) | the seven stream overloads, `Stdio`, `Streamed`; never retried: every stream command is passthrough (ADR 0001 C-130), so `RetryPolicy.shouldRetry` is false for its failures (C-207) |
| L-8 typed decode of raw commands | generated | `Raw.decode`, `Roots` |
| L-9 cancellation | generated plus hand | `CancelToken`, `Ocx.withCancel`; `RetryPolicy.withCancel(token)` ends a wait with the same token (C-210) |
| L-10 error model | generated plus hand | the generated family; `OcxProvisionException` unchecked and Serializable with `getKind()` (C-224) |
| L-11 retry | hand | `RetryPolicy.defaults().call(Supplier)` and `execute(Runnable)`; classification on `Contract.isMutating`, `isPassthrough`; `lock` and `pull` retried as the generator classes them |
| L-12 stderr hook | generated | `StderrHandler`, `Ocx.withStderrHandler` |
| L-13 thread safety and side effects | hand plus generated | every hand type immutable; no static mutable state; no `System.out`, `System.err`, `System.in` (C-203, `HandSourceScanTest`) |
| L-14 redacted argv rendering | generated | `Args.toString()`; the hand layer adds `Session.toString()` and `ProvisionOptions.toString()`, both redacting |
| L-15 packaging | hand plus generated | no dependency (`requires java.net.http` is a JDK module), `--release 17`, classpath-loadable, no `Optional`, `@NullMarked` per package (C-201, C-202) |

## 17. Asks of ADR 0001 and named divergences

### 17.1 Asks of the generated layer

ADR 0001's first amendment of 2026-12-18 (C-128 to C-133: stream mode, refusal data, log rendering, shared client)
carried none of A1 to A3. A1 and A2 are landed in ADR 0001 as C-134 and C-135, its second additive amendment of
2026-12-18, recorded in its changelog; A3 is applied in its design section 7.2 and its deviation table. The
reflection fallback this design once held for A2 is dropped from the plan of record. ADR 0001's C-131
getters (`OcxContractMismatchException.getExpected()`, `getFound()`, `OcxUnsupportedException.getFound()`,
`getMinimum()`) feed `Rejection.getReason()` with no message read.

| Ask | What | Why | Landed as |
|---|---|---|---|
| A1 | `public static OcxCancelledException of(@Nullable InterruptedException cause)` on the template class | a cancelled retry wait must throw the family's own cancel type; the constructor is package-private (design section 8) | ADR 0001 C-134, S-147; a hand cancel type was rejected, because it would split cancellation handling across two types |
| A2 | `public static SortedSet<String> reports()` on `Contract`: the report roots of Rust's `contract::REPORTS`, which excludes `ErrorDocument` (62 names today) | discovery compares every report version, as Rust iterates `contract::REPORTS` | ADR 0001 C-135, S-148 |
| A3 | ADR 0001 design section 7.2 says the hand provision class "reads only `OCX_INSTALL_*` names"; it reads the honoured rows of section 10 (pin, PATH, cache roots, proxies) | the Rust knob file classes these honoured, and SDK-SURF-01's test checks the knob list, not a prefix | applied: ADR 0001 design section 7.2 names the allowlist, and its JAVA-CONC-12 row names `sh.ocx.sdk.provision.ProvisionEnvironment` |

### 17.2 Named divergences and violations

| Rule or precedent | What this design does | Why |
|---|---|---|
| JAVA-CONC-14 placement | retry wraps the call and catches the constructed exception, outside the spawn | SDK-RETRY-01 classifies on the error's own command and wire flag; ADR 0001 already takes the wire flag (lore conflict C-3). CONC-14's two tests stand: `RetryPolicyTest.returnsTheSameInstanceWhenAttemptsRunOut` counts attempts, and ADR 0001's `ErrorFamilyTest` asserts `isRetryable()` per class |
| JAVA-CONC-12 one reader | `System.getenv()` has two readers in `MAIN`: generated `ChildEnvironment` and hand `ProvisionEnvironment` | as ADR 0001 records; no public snapshot member on `Ocx` |
| JAVA-TEST-06 | `provisionTest`, `integrationTest` and the consumer run sit outside Gradle `check` | they need the binding binaries the task loop resolves; `task test:integration` runs them in `ci:test` and `ci:deep` |
| Rust discover | discovery hashes nothing and moves nothing aside | L-1 forbids hashing and the plugin runs it in a `ValueSource`; owner-only directories, atomic placement and the handshake stand in; `download` still re-hashes |
| Rust archive layout | nested `ocx-<target>/ocx` accepted | the installer accepts it |
| Rust CA hand-off | inline PEM text handed as supplied | the installer does the same; `withCaBundle` takes PEM text |
| Rust Linux target | musl on file evidence | the installer picks musl on Alpine; Rust always picks gnu |
| Rust Windows trust | owner check (caller, or Administrators for an admin token), an ACL check on `ocx-sdk` and below, a root ACL check, and `setAcl` at creation | the JDK reads owners and ACLs with no dependency; Rust checks reparse points only (`cache.rs:653`), so a Rust entry under a widely writable root is refused by Java |
| Rust identity | `UnixSystem.getUid()` and `NTSystem` SIDs from `jdk.security.auth`, no probe file | discovery must create nothing (C-213), and `user.name` is spoofable; the download path still cross-checks a created directory's owner, as Rust's probe does |
| Rust pin | a relative `OCX_BINARY_PIN` is `PIN_REJECTED` | Rust resolves it against the working directory; a Gradle daemon's working directory is not the project |
| Rust proxy | an `https://` proxy URL is `PROXY` | `java.net.http` cannot speak TLS to a proxy; accepting it would downgrade silently |
| Rust transport | HTTP/1.1 pinned | `ureq` is HTTP/1.1 too, so this is parity with the HTTP/2 default switched off |
| Rust tar | a pax `size` or `GNU.sparse.*` record is `ARCHIVE` | one reader view (section 7.2); a release archive never needs one |
| Rust session values | `String` values, where Rust takes `OsString` | the generated `Ocx.withEnv` takes `String` (ADR 0001 design section 7.2) |
| Rust busy retry | any spawn `IOException` off Windows is retried, not only `ETXTBSY` | the errno is only in the JDK message, which the hand layer never reads |
| SDK-IDIOM-01 heuristic | the PATH walk of discovery copies the rule of the generated `Ocx.discover()` | `Ocx.discover()` takes no environment snapshot, and ADR 0001 rejected a public snapshot member for one hand caller (its design section 7.2); `DiscoveryTest.pathWalkAgreesWithGeneratedDiscover` catches drift |
| Rust reuse rule | reuse also needs `archive_sha256` equal to the row digest | L-2 keys the skip on the expected sha256 |
| SDK-WRAP-01 heuristic | hashing (`MessageDigest`) in provision | SDK-PROV-01 requires the sha256 check; the advisory WRAP grep covers `OUT` only |

### 17.3 Family-level questions left to the family

Each of these changes the installer, Rust and Java at once, so this SDK keeps parity and records them; none blocks T4.

| Topic | This SDK's decision | What a family change would need |
|---|---|---|
| Manifest authenticity beyond TLS | sha256 from an https manifest, as SDK-PROV-01 and the installer define it; a `<64 hex>.json` URL self-verifies | a detached signature over `dist.json` (JDK 15 and later verify Ed25519 with no dependency) and a release-pipeline change in `ocx-sh/ocx` |
| A caller-owned, group-writable `<root>` without the sticky bit | accepted, as Rust's `root_problem` (`cache.rs:685-703`); `Trusted.recheck()` narrows the window before each run | a family rule refusing it unless the group is user-private |
| `Retry-After` and jitter in the transport retry | fixed 1 s, 2 s (section 9.4) | the same rule in the installer, Rust and Java |
