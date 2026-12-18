# ADR: The hand-written layer of the Java SDK

## Metadata

**Status:** Accepted
**Status note:** accepted by the planning run under the owner's goal of 2026-12-18; open questions proceed on their recommendations
**Date:** 2026-12-18
**Deciders:** the repository owner (ratified the mandate on 2026-12-18) and this run
**Tier:** xhigh
**Conventions:** deviates
**Domain Tags:** api, security, integration
**Related:** `[adr_0001](adr_0001_generated_java_layer.md)` · `[design](design_library_hand_layer.md)` · `[plugin design](design_gradle_plugin.md)` · `[program](../plans/program_java_sdk_bootstrap.md)`
**Supersedes:** none
**Superseded By:** N/A

One-way door: medium (package and type names are caller-visible on the first release; the cache layout is shared on disk)

## Context

The mandate asks for parity with the Rust SDK: a generated wire and process layer, and a hand-written layer for
session configuration, retry and provision of the `ocx` binary (`.agents/discussions/java-sdk-bootstrap.md`,
Requirements 6 to 8). ADR 0001 fixes the generated layer: the client `Ocx` with immutable `withX` copies, the
`Contract` and `PublicEnv` tables, and an unchecked `OcxException` family whose constructor is package-private,
so no hand exception can join it (`design_generated_java_layer.md` sections 6, 8, 9).

The family contract binds the hand layer: two separate surfaces (SDK-SURF-01), adopt first and download only on an
explicit call with sha256 and https (SDK-PROV-01), retry by the wire flag and the error's own command
(SDK-RETRY-01), and a thin idiom layer with no dependency (SDK-IDIOM-01). The Gradle plugin needs adopt-only
discovery inside a `ValueSource`, an explicit download and a retry schedule (`design_gradle_plugin.md` 13, L-1, L-2,
L-11). The JDK has `java.net.http`, `MessageDigest`, `java.util.zip`, and in module `jdk.security.auth` the
process uid (`UnixSystem`) and SIDs (`NTSystem`), but no tar reader and no certificate builder. `UserPrincipal`
exposes no SID, so a Windows principal is compared by `equals`, which OpenJDK bases on the SID.

The design answers ten sub-questions, H1 to H10 (design section 0): H1 layout and module, H2 session, H3 retry,
H4 discovery, H5 download, H6 archives, H7 cache and trust, H8 transport, H9 errors, H10 evolution.

```mermaid
flowchart TB
  accTitle: Where the hand layer sits
  accDescr: Callers and the Gradle plugin use three hand packages that compose over the generated client, which alone spawns ocx; provision also reaches the dist host over https.
  U["Java, Kotlin, Groovy callers<br/>[library users]"] -->|"Session, RetryPolicy, Provision"| H["sh.ocx.sdk.session, .retry, .provision<br/>[hand-written Java]"]
  P["Gradle plugin sh.ocx<br/>[Java]"] -->|"discover, then download"| H
  H -->|"public API only"| G["sh.ocx.sdk, .types, .json<br/>[generated Java]"]
  G -->|"ProcessBuilder, no shell"| X["ocx binary<br/>[Rust CLI]"]
  H -->|"https, sha256"| D["setup.ocx.sh dist.json and archives<br/>[HTTPS]"]
  H -->|"atomic rename"| C["ocx-sdk/v1 cache<br/>[local disk]"]
```

## Decision Drivers

- Family clauses hold with a runnable check each: SURF, PROV, RETRY, IDIOM, ERR, API (`.claude/rules/ocx-sdk.md`).
- Parity with the Rust SDK's behaviour and defaults, so both SDKs answer the same question the same way.
- Safety on untrusted input: network bytes, archives and a shared cache directory, with JDK APIs only.
- Gradle fitness: discovery safe in a `ValueSource`, no static mutable state, serializable failures (L-1, L-13).
- Caller ergonomics in Java, Kotlin and Groovy: properties, lambdas, no `Optional`, no functional-type overloads.
- Additive growth without a break, gated by japicmp and a shape test.

## Industry Context & Research

**Research artifact:** `.agents/research/discover_rust_sdk_parity.md`, with `discover_gradle_precedent_ocx_cli.md`
and `discover_jvm_lore_checklist.md`.
**Key insight:** every behaviour has a Rust precedent; the JVM-specific work is the transport, the tar reader and
the trust checks, and each has a pure-JDK form.

Facts verified for this record:
- An `HttpClient` built without `proxy()` uses the default proxy selector, and without `followRedirects()` never
  redirects ([HttpClient.Builder](https://docs.oracle.com/en/java/javase/17/docs/api/java.net.http/java/net/http/HttpClient.Builder.html)).
- The JDK documents `https.proxyHost`, `https.proxyPort`, `http.nonProxyHosts` and `java.net.useSystemProxies`, and
  no `https.proxyUser` ([net properties](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/net/doc-files/net-properties.html)).
- JDK 17 ships `jdk.http.auth.tunneling.disabledSchemes=Basic`, and `java.net.http` reads it
  ([net.properties](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.base/share/conf/net.properties),
  [Utils](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.net.http/share/classes/jdk/internal/net/http/common/Utils.java)).
- `Files.move` with `ATOMIC_MOVE` onto an existing target is implementation-specific
  ([Files](https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/nio/file/Files.html)).
- OpenJDK's `unix` view exposes `mode`, `uid`, `ino`, `dev`, and Windows accepts an `acl:acl` creation attribute
  ([unix view](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.base/unix/classes/sun/nio/fs/UnixFileAttributeViews.java),
  [WindowsSecurityDescriptor](https://raw.githubusercontent.com/openjdk/jdk17u/master/src/java.base/windows/classes/sun/nio/fs/WindowsSecurityDescriptor.java)).

## Considered Options

::::choice[How is the hand layer shaped around the generated client]{#decision}

:::option[A facade client that wraps Ocx]{#o1 value=o1 effort=L door=one-way}
A hand `OcxClient` holds a found binary, a session and a retry policy and re-declares every command.

- Effect: callers call `client.packagePull(args)` and get retry and session settings with no extra line.
- Pro: one object to configure; retry is on by default for every safe command.
- Con: 78 command methods and their overloads are written twice, by hand or by a second generator template, and
  drift on every contract change; the facade hides `Ocx` features unless it mirrors each one.
- Cost: large, and a growing maintenance cost per contract release.
- Risk: violates SDK-IDIOM-01 (hand code beyond cross-cutting behaviour) and SDK-GEN-01 if generated.

```java {title="sh/ocx/sdk/client, sketch" hl="1,4"}
OcxClient client = OcxClient.builder()
        .provision(ProvisionOptions.defaults())
        .session(s -> s.var(PublicEnv.OCX_OFFLINE, "1"))
        .retry(RetryPolicy.defaults())
        .build();
client.packagePull(new PackagePullArgs(List.of("ocx.sh/jq:1.7")));
```
:::

:::option[Hooks inside the generated client]{#o2 value=o2 effort=M door=one-way}
The generated `Ocx` gains `withRetry` and `ensure` methods whose policy code lives in its runtime template.

- Effect: callers write `Ocx.ensure(options).withRetry(policy).packagePull(args)` with no wrapper.
- Pro: no second client type; every command is retried by one switch.
- Con: hand policy (backoff, download, archive reading, trust checks) moves into generated templates owned by
  `ocx-sh/ocx`, so every fix needs an `ocx` release; Rust D5 rejected the same hook for its layering cost.
- Cost: medium here, large upstream: templates, goldens and a second review loop per change.
- Risk: the template grows `java.net.http` and zip code into a layer whose spec has no such clause.

```java {title="sh/ocx/sdk, sketch" hl="1,2"}
Ocx ocx = Ocx.ensure(ProvisionOptions.defaults())
        .withRetry(RetryPolicy.defaults())
        .withEnv("OCX_OFFLINE", "1");
ocx.packagePull(new PackagePullArgs(List.of("ocx.sh/jq:1.7")));
```
:::

:::option[Composable values over the generated client]{#o3 value=o3 recommended=true effort=M door=one-way}
Recommended because each concern is one small immutable value that takes or returns the generated Ocx, as in Rust.

- Effect: callers find a binary with `Provision`, configure it with `Session.applyTo`, and wrap a call in
  `RetryPolicy.call`; the generated client stays the only command surface.
- Pro: thin and cross-cutting only (SDK-IDIOM-01); every surface maps to a Rust item; no change to the generated
  command set; each concern is tested alone.
- Con: three lines where o1 has one; retry is opt-in per call.
- Cost: medium; three packages, 32 classes, most of them provision.

```java {title="sh/ocx/sdk/session, retry, provision, sketch" hl="1,3,5"}
Found found = Provision.ensure(ProvisionOptions.defaults());
Ocx ocx = Session.empty()
        .withVar(PublicEnv.OCX_OFFLINE, "1")
        .applyTo(found.toOcx());
RetryPolicy.defaults().call(
        () -> ocx.packagePull(new PackagePullArgs(List.of("ocx.sh/jq:1.7"))));
```
:::

::::

:::matrix[Shapes against the drivers, weighted]{#decision-matrix for=decision}
| Criterion | Weight | o1 | o2 | o3 |
|---|---|---|---|---|
| Family clauses hold with a check | 0.30 | 2 | 3 | 5 |
| Rust parity | 0.20 | 2 | 3 | 5 |
| Safety on untrusted input | 0.15 | 4 | 4 | 4 |
| Gradle fitness | 0.15 | 3 | 4 | 5 |
| Caller ergonomics | 0.10 | 5 | 4 | 4 |
| Additive growth | 0.10 | 2 | 3 | 5 |
:::

## Decision Outcome

**Chosen Option:** o3

Safety on untrusted input scores the same for every option: the download, archive and trust code is identical in
all three and differs only in where it lives.

**Rationale:** o3 is the only shape that keeps the hand layer cross-cutting (driver 1) while matching Rust item for
item (driver 2): `Session.applyTo` is `Session::apply`, `RetryPolicy.call` is `retry::run`, and `Provision.discover`,
`download` and `ensure` are `bootstrap::discover` and `ensure` plus the explicit download L-2 asks for. Immutable
values with no static state suit a `ValueSource` and a `BuildService` (driver 4), and each type grows by `withX`
setters (driver 6). o1 duplicates the command surface; o2 moves hand policy into upstream templates.

**Generated asks (decided 2026-12-18):** the two members this layer needs from the generated one, A1
`OcxCancelledException.of` and A2 `Contract.reports()`, land as a second, additive amendment of ADR 0001: C-134 and
C-135, scenarios S-147 and S-148. A hand cancel type was rejected, because two cancel types would split every
caller's catch. A reflection walk over `Roots` for A2 was dropped from the plan of record: it would copy the
`REPORTS` filter by hand and could drift from it.

### Consequences

**Positive:**
- The generated client remains the single command surface; a contract release changes no hand file.
- Retry classification reads the generated wire flag and tables only, so Java and Rust retry the same commands.
- Provision runs on Linux, macOS and Windows with JDK APIs only, including a hand tar reader with caps.

**Negative:**
- 32 hand classes, 10 public and 22 package-private provision internals, and a test PKI built with `keytool`.
- Retry is per call, so a caller who forgets `call` gets no retry.
- Two `System.getenv()` readers in `src/main` (deviation below).

**Risks:**
- A1 and A2 are landed in ADR 0001 as C-134 and C-135, its second amendment of 2026-12-18. T4's retry wait and
  discovery call them, so they need the generated tree that carries them.
- A shared cache lets one SDK's bug break the other's entries. Mitigation: open question 1, and a fixture test
  that adopts an entry in Rust's exact `source.json` form.
- Three Windows facts are unverified (nv-1): `setAcl` leaving the DACL as given, a SID string accepted by the
  principal lookup, and an elevated token's default owner. Mitigation: the read-back check refuses a foreign writer
  whatever merged it in, the lookup has a named fallback, and `CacheWindowsTest` runs on the Windows host before
  T4 lands.

**Confirmation:** S-201 to S-262 pass in `check` and in `task test:integration` on Linux, and the deep tier passes
on macOS and Windows.
Reversibility: one-way for the public names after the first release; the internals and the cache sharing are two-way.

## Sub-choices

| H | Axis | Chosen | Alternatives | Why |
|---|---|---|---|---|
| H1 | Packages | `sh.ocx.sdk.session`, `.retry`, `.provision` | one `idiom` package; `bootstrap` name | mirrors Rust modules; "bootstrap" means class loading on the JVM |
| H2 | Session names | `withVar`, `withSecret`, `applyTo` | `var`, `secret`, `apply` | `var` is a Kotlin keyword; a member named `apply` silently beats Kotlin's scope function |
| H3 | Retry entry | `policy.call(Supplier)`, `policy.execute(Runnable)`; `ThreadLocalRandom` full jitter | `run(Runnable)`; static `Retry.run` overloads; `SecureRandom` | distinct names, so no functional-type overload (mandate); `run` is a Kotlin scope function a member would shadow; jitter is not a secret (JAVA-SEC-07) |
| H4 | Discovery cost | no hashing, no writes | Rust's re-hash and move-aside | L-1 runs it in a `ValueSource` |
| H5 | Provision entries | `discover`, `download`, `ensure` | `discover`, `ensure` only | L-2 needs a download that skips pin and PATH |
| H5 | Concurrency | lockless staging plus one atomic rename | `FileChannel.lock` | Rust's proven rule; a JVM file lock also needs an in-process lock |
| H6 | Archive members | flat `ocx` and nested `ocx-<target>/ocx` | flat only | the installer accepts both |
| H7 | Cache location | Rust's `<root>/ocx-sdk/v1` layout | private `ocx-sdk-java/v1` | one download serves both SDKs; open question 1 |
| H7 | Process identity | `UnixSystem.getUid()`, `NTSystem` SIDs (`jdk.security.auth`) | `user.name` lookup; a probe file | `user.name` is spoofable and `?` for a passwd-less uid; discovery creates no file |
| H7 | Windows trust | owner (caller, or Administrators for an admin), ACL with no foreign writer, root ACL | owner only; reparse only, as Rust | an inherited `Authenticated Users` Modify would let another user swap `ocx.exe` |
| H8 | Proxy source | JVM `https.proxyHost`, then `HTTPS_PROXY` family (http scheme only), then JVM default | snapshot only | Gradle documents `systemProp`; family parity keeps the variables; open question 3 |
| H8 | CA bundle | path or inline PEM | path only | the installer's grammar |
| H9 | Hand error type | one `OcxProvisionException` with a `Kind` enum | one class per Rust variant | 19 kinds; the generated family is closed |
| H10 | API gate | japicmp with pinned flags and a self-test, plus a nullness snapshot | japicmp defaults | the defaults fail on nothing; japicmp cannot see nullness |
| H10 | Process stand-ins | the binding binaries and a random-bytes file | shell or `.cmd` scripts; jpackage images | discovery refuses scripts on Windows; real binaries need no fixture build |
## Architectural deviations

| Rule | Deviation | Why |
|---|---|---|
| JAVA-CONC-14 | retry catches the constructed exception outside the spawn | SDK-RETRY-01 needs the error's own command; lore conflict C-3, as ADR 0001 |
| JAVA-CONC-12 | `ProvisionEnvironment` is a second `System.getenv()` reader | provision reads its knob allowlist only; ADR 0001 names it |
| ADR 0001 section 7.2 | the provision reader takes the honoured knob rows, not only `OCX_INSTALL_*` | pin, PATH, cache roots and proxies are honoured in the Rust knob file (ask A3) |
| JAVA-TEST-06 | binding-bound suites run in `task test:integration`, not Gradle `check` | only the task loop resolves the binding binaries |
| Rust parity | no hash or move-aside in discovery; nested archives; inline PEM; musl evidence; Windows owner and ACL; identity from `jdk.security.auth`; relative pin, `https` proxy and pax `size` refused; HTTP/1.1; `String` session values; busy retry on any spawn `IOException` | L-1, the installer's grammar and the JDK's limits; design section 17.2 |
| SDK-IDIOM-01 heuristic | discovery's PATH walk copies the generated `Ocx.discover()` rule | `Ocx.discover()` takes no snapshot; a drift test compares both (design 5.1) |
| Simpler alternative | a hand cancel exception instead of ask A1 | rejected: two cancel types would split every caller's catch |

## Interface changes

::::interface-change[Public hand API of sh.ocx.sdk]{#ic-hand-api surface=java-api kind=added compat=compatible option=o3}
| Package | Public types |
|---|---|
| `sh.ocx.sdk.session` | `Session` |
| `sh.ocx.sdk.retry` | `RetryPolicy`, `Sleeper` |
| `sh.ocx.sdk.provision` | `Provision`, `ProvisionOptions`, `Channel`, `Found`, `Source`, `Rejection`, `OcxProvisionException` |

:::example[Find, configure and retry from Kotlin]{#ex-hand-api-kotlin mode=pseudo side=only shape=code}
```kotlin
val found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(Path.of("build/ocx")))
val ocx = Session.empty().withVar(PublicEnv.OCX_HOME, home).applyTo(found.toOcx())
val pulled = RetryPolicy.defaults().call { ocx.packagePull(PackagePullArgs(listOf("ocx.sh/jq:1.7"))) }
```
:::
::::

::::interface-change[Provision cache on disk]{#ic-cache-layout surface=sdk-cache kind=added compat=compatible option=o3}
| Path | Holds |
|---|---|
| `<root>/ocx-sdk/v1/<version>/<target>/` | `ocx` or `ocx.exe`, and `source.json` |
| `source.json` | `archive_sha256`, `binary_sha256`, `url` in display form |

:::example[One installed entry]{#ex-cache-entry mode=pseudo side=only shape=config}
```tree
~/.cache/ocx-sdk/v1/0.7.0/x86_64-unknown-linux-gnu/
  ocx
  source.json
```
:::
::::

::::interface-change[Factories of the generated layer, landed in ADR 0001]{#ic-generated-asks surface=java-api kind=added compat=compatible option=o3}
| Ask | Member | Landed as |
|---|---|---|
| A1 | `OcxCancelledException.of(InterruptedException cause)`, cause nullable | ADR 0001 C-134, S-147 |
| A2 | `Contract.reports()` returning the sorted report root names of Rust's `REPORTS`, without `ErrorDocument` | ADR 0001 C-135, S-148 |

:::example[Retry wait cancelled]{#ex-cancel-factory mode=pseudo side=only shape=code}
```java
if (token.isCancelled()) throw OcxCancelledException.of(null);
```
:::
::::

:::not-verified{#nv-1}
- No hand code exists yet; every example is a sketch until T4 builds it.
- Whether a JDK 17 `HttpClient` reports a refused proxy `CONNECT` as a 407 response or an `IOException`;
  `ProvisionNetTest.proxyDemandingBasicIsProxyAuth` pins it.
- Whether `AclFileAttributeView.setAcl` after `createDirectory` leaves the DACL exactly as given, with no inherited
  entry merged in; `CacheWindowsTest.createdDirectoryHasNoForeignWriter` reads it back. Sources conflict on the
  creation-time merge, which is why the design uses `setAcl` and a read-back check.
- Whether the owner of a directory the SDK just created is the caller or Administrators on an elevated token (a
  GitHub Windows runner, an admin shell); the same test asserts the owner is accepted either way.
- Whether `lookupPrincipalByName` accepts a SID string such as `S-1-5-32-544`;
  `CacheWindowsTest.wellKnownSidsResolve` pins it, and the English qualified names are the fallback.
- Whether `ZipFile.entries()` lists a name repeated in the central directory twice on JDK 17, 21 and 25.
- How japicmp's `failOnModification` and `failOnSourceIncompatibility` interact, and whether it reads a
  `module-info.class`; `:ocx-sdk:japicmpSelfTest` proves both.
- That `java.net.http` reads `jdk.http.auth.tunneling.disabledSchemes` once; `ProvisionNetTest.tunnelingPropertyIsReadOnce`.
- The real 0.7.0 release archive layout (flat or nested); both are accepted.
:::

## Non-Functional Requirements

| Axis | Impact of this decision |
|---|---|
| Scalability | Lockless install converges for any number of parallel processes; one entry per version and target. |
| Availability | Discovery needs no network; a download retries transport failures 3 times (1 s, 2 s). |
| Latency | Discovery costs one `ocx version` process per candidate checked; a download streams with a 15 min ceiling. |
| Security | https only on every hop, sha256 from the manifest, self-verifying snapshot URLs, single-member extraction with caps, a cache no other user can write (Unix mode and owner; Windows owner and ACL), identity that no property overrides, redaction of secrets and URL credentials in messages and causes. |
| Cost | No dependency; a test PKI from `keytool`; the archive readers run in the unit tier on every OS. |
| Operability | Every provision failure is one `OcxProvisionException` with a `Kind`, a display URL and a message naming the fix. |

## Contracts

### 1. Layout and surface

**C-201 Packages.** Hand code lives only in `sh.ocx.sdk.session`, `sh.ocx.sdk.retry` and `sh.ocx.sdk.provision`;
no hand file sits in a generated package. `module-info.java` exports the three generated and the three hand
packages and requires `java.net.http` and `jdk.security.auth`. Each hand package has a `package-info.java` with
`@NullMarked`.

**C-202 Caller-safe surface.** No public signature uses `Optional` or generic varargs. No class has two public
methods of one name and arity whose parameters differ only in functional-interface types. Every public class is
final; every instance field of a public class is `private final` and no public method is named `set*`; each
`withX` returns a new instance and leaves the receiver unchanged. No public static final primitive or `String`
exists. No public method is named `run`, `apply`, `let`, `also`, `with`, `takeIf`, `takeUnless` or `use`. `Sleeper`
has one abstract method. A Java, a Kotlin and a `@CompileStatic` Groovy consumer compile against the jar on the
classpath.

**C-203 Allowed calls.** Hand sources call no `ProcessBuilder`, `Runtime.exec`, `System.setProperty`, `System.exit`,
`printStackTrace`, `System.out`, `System.err` or `getMessage()`. `System.getenv` appears only in
`ProvisionEnvironment`. The only `ocx` command provision runs is `--format=json version`, through `Ocx.handshake()`.

### 2. Session

**C-204 Typed names, raw values.** `Session.withVar` and `withSecret` take a generated `EnvName` only. After
`applyTo`, the child environment holds each value byte-equal to the `String` given, with no trim, parse or default,
except a value the generated client refuses (NUL, not encodable), for which `applyTo` throws the generated
`OcxInvalidArgumentException`.

**C-205 Order.** `applyTo` applies pairs in insertion order; a name written twice ends with the last value; the
session is unchanged by `applyTo` and reusable.

**C-206 Redaction.** A value written by `withSecret`, or written by `withVar` under a name whose `isSecret()` holds,
never appears in `Session.toString()` or in the applied `Ocx.toString()`.

### 3. Retry

**C-207 Classification.** `shouldRetry(t)` is true exactly when `t` is an `OcxException`, `t.isRetryable()` holds,
`t.getCommand()` is a known command, the command is not passthrough, and it is not mutating unless the policy
opts in. Two failures equal but for their message are decided alike.

**C-208 Shared schedule.** `RetryPolicy.defaults()` has 3 attempts, 1 s initial delay, 30 s cap, factor 2, full
jitter, mutating off. `delay(n)` without jitter equals `min(max, initial * 2^(n-1))`; with jitter it lies in
`[0, that bound]`. Attempts below 1 count as 1; `delay(n)` for `n` below 1 equals `delay(1)`; extreme attempts
and durations saturate at `Long.MAX_VALUE` nanoseconds without an exception, the jitter draw included.

**C-209 Outcome.** `call` returns the first value returned, and `execute` behaves as `call` for a `Runnable`; it rethrows the last attempt's exception as the same
instance; it rethrows a non-retryable `OcxException` at once and any other `RuntimeException` untouched; it waits
only between attempts.

**C-210 Cancellation.** A cancelled policy token, or an interrupt, during a wait ends the wait within 50 ms, starts no
further attempt, and throws `OcxCancelledException`; after an interrupt the thread's interrupt flag is set.

### 4. Discovery

**C-211 Order.** Discovery tries the explicit binary, then `OCX_BINARY_PIN`, then the first `ocx` on `PATH`, then the
cache newest version first. An explicit binary or a pin that is rejected ends discovery with `PIN_REJECTED`; a
relative pin is rejected before any process starts. With no acceptable candidate the result is `NOT_FOUND`
listing each rejected candidate with its reason. The PATH walk finds the same file as the generated
`Ocx.discover()` for the same environment.

**C-212 Adoption is a contract match.** A candidate is accepted only when its handshake succeeds, its version fits
the exact and minimum versions, and its errors, every command and every report version equal the generated
`Contract`. The report set excludes `ErrorDocument`. A binary whose contract versions differ is never accepted. A
name ending in `.bat` or `.cmd` is rejected before any process starts. Off Windows, a spawn `IOException` during
the handshake is retried up to 5 attempts, 50 ms apart, in discovery and in both download acceptance steps.

**C-213 Read-only and offline.** `discover` opens no socket, creates, renames, writes or deletes no file, computes no
digest, and keeps no static state; the cache tree is byte-identical before and after.

**C-214 Cache trust when reading.** The cache is read only when `<root>` and every directory from `ocx-sdk` down pass
the trust checks of design section 8.3; otherwise discovery skips the cache without an error. The process identity
comes from `jdk.security.auth` (`UnixSystem` uid, `NTSystem` SIDs), never from `user.name`, so a `-Duser.name`
override or a uid with no passwd entry changes nothing. An unknown identity skips the cache. On Windows an owner
is accepted when it is the caller, or Administrators for a token in that group, and no ALLOW entry grants a write
permission to a principal outside the caller, `SYSTEM` and Administrators.

### 5. Provision

**C-215 Explicit only.** Only `download` and `ensure` open a connection. `ensure` downloads only after `NOT_FOUND` or
with force; a `PIN_REJECTED` makes no request.

**C-216 Transport.** Every URL and every redirect hop is https with no userinfo, at most 5 hops; any other URL fails
before its request, and a sixth hop is a final `NETWORK`. Requests use HTTP/1.1. A CA bundle, as a path or inline
PEM, replaces the trust roots. No message, `toString`, `source.json` or exception in the cause or suppressed chain
holds a URL's userinfo, query or fragment, before or after serialization.

**C-217 Integrity.** An archive whose sha256 differs from the manifest row installs nothing and is not fetched again.
A manifest URL named `<64 hex>.json` must hash to that name. The manifest is capped at 1 MiB and the archive at
256 MiB, and the manifest must declare schema 1. `dist.json` and `source.json` ignore unknown properties and leave
an absent optional field unset.

**C-218 Single-member extraction.** Extraction writes exactly one regular-file member named `ocx`, `ocx.exe` or
`ocx-<target>/` plus that name, to one fixed path, and creates no other file, directory or link. Every failure
leaves no output, and its kind is fixed:

| Case | Kind |
|---|---|
| member over 512 MiB, tar stream over 576 MiB, more than 10,000 entries (tar or zip), pax body over 1 MiB, GNU long name over 64 KiB | `TOO_LARGE` |
| duplicate member, missing member, truncated or malformed tar, a pax `size` or `GNU.sparse.*` record, a JDK `ZipException` | `ARCHIVE` |

**C-219 Placement.** An entry appears only through one atomic rename of a staged, fsynced, smoke-tested directory.
Directories from `ocx-sdk` down are never links and no other user can write them: on Unix created `0700`, never
group- or world-writable, and owned by the caller's uid; on Windows no ALLOW write entry outside the caller, `SYSTEM` and Administrators, read back after
`setAcl`. N parallel `download` calls, threads or processes, end with one entry, and every returned `Found` names
it.

**C-220 Knob grammar.** Each option resolves as setter, then snapshot variable, then default; an empty variable is
unset; `OCX_INSTALL_FORCE` is true only for `1 true yes TRUE YES True Yes`. Provision reads exactly the honoured
names of the two knob files. No ignored name appears in a hand source. A named knob appears only inside a string
literal and is never read or set.

**C-221 Never.** Provision runs no `ocx self setup` or `config setup`, changes no environment variable or system
property, and writes nothing outside the cache root. Every version that names a cache directory, whether from the
caller or from a manifest pointer, matches `[0-9A-Za-z][0-9A-Za-z.+-]*`, else `CACHE` before the archive request.

**C-222 Proxy.** With `https.proxyHost` set the JVM selector is used; else the first of `https_proxy`, `HTTPS_PROXY`,
`all_proxy`, `ALL_PROXY` with `NO_PROXY` bypass, whose scheme must be `http` (an `https` or other scheme is
`PROXY`, with no cause and no echo of the value); else the JVM default. A proxy answering 407 yields `PROXY_AUTH`,
whose message says the tunnelling property must be on the JVM command line (`org.gradle.jvmargs` for Gradle).

**C-223 CA hand-off.** After a download that used a CA bundle, `Found.toOcx()` sets `OCX_EXTRA_CA_CERTS` to the bundle
as supplied, a path made absolute, unless the snapshot already names that variable.

### 6. Errors and evolution

**C-224 Provision errors.** Every provision failure is an `OcxProvisionException`: unchecked, without a public
constructor, serializable with its kind, path, URL, status and rejections intact, and carrying a generated handshake
exception as its cause where one occurred. A path, its own and each `Rejection`'s, is stored as text and rebuilt
with `Path.of`. A URL or proxy parse failure carries no cause.

**C-225 No wrapping.** `Session` and `RetryPolicy` throw the generated exceptions unchanged. The only `Throwable`
subclass in the three hand packages is `OcxProvisionException`.

**C-226 Additive growth.** japicmp over `:ocx-sdk` runs in `check` with `failOnModification` and
`failOnSourceIncompatibility` set, and `:ocx-sdk:japicmpSelfTest` proves that an added method passes and a removed
method, a changed return type and a new interface method fail. The public nullness of every hand member equals a
committed snapshot, which a minor changes only to widen a parameter or narrow a return. A new option is a new
`withX` whose default keeps the old behaviour; a new enum constant is documented as one needing a default branch.

## Scenarios

| ID | Given | When | Then | Contracts | Test |
|---|---|---|---|---|---|
| S-201 | every name a session can hold | reflection reads the session's writers | each takes `EnvName`; every name is in `PublicEnv` | C-204 | `SessionTest.sessionNamesArePublicEnvVars` |
| S-202 | values with non-ASCII, `=` and JSON text | `applyTo` runs | the child pairs equal them exactly | C-204 | `SessionTest.valuesPassUnchanged` |
| S-203 | a name written twice | `applyTo` runs twice | last value wins; session unchanged | C-205 | `SessionTest.applyKeepsOrderAndLastWins` |
| S-204 | a secret pair and a secret name | `toString` of session and client | no secret value appears | C-206 | `SessionTest.secretNeverAppearsInToString` |
| S-205 | a retryable failure of a mutating command | `call` runs, then with opt-in | one attempt, then three | C-207 | `RetryPolicyTest.mutatingNeedsOptIn` |
| S-206 | every passthrough command | `shouldRetry` with and without opt-in | false | C-207 | `RetryPolicyTest.neverRetriesPassthrough` |
| S-207 | an unknown and an empty command | `shouldRetry` runs | false | C-207 | `RetryPolicyTest.neverRetriesAnUnknownOrEmptyCommand` |
| S-208 | two failures differing only in message | `shouldRetry` runs | equal answers | C-207 | `RetryPolicyTest.classificationReadsNoMessage` |
| S-209 | `RetryPolicy.defaults()` | its getters and `delay` are read | the shared schedule | C-208 | `RetryPolicyTest.defaultsMatchTheSharedSchedule` |
| S-210 | jitter on | `delay(n)` is drawn 10,000 times | every draw inside the bound | C-208 | `RetryPolicyTest.delayWithJitterStaysInsideTheBound` |
| S-211 | three retryable failures | `call` runs | the third instance is thrown; two recorded waits | C-209 | `RetryPolicyTest.returnsTheSameInstanceWhenAttemptsRunOut` |
| S-212 | an `IllegalStateException` from the call | `call` runs | thrown at once, one attempt | C-209, C-225 | `RetryPolicyTest.nonOcxExceptionPropagatesAtOnce` |
| S-213 | a 30 s wait | the token cancels | `OcxCancelledException` within 50 ms; no further attempt | C-210 | `RetryPolicyTest.cancelDuringWaitEndsWithin50ms` |
| S-214 | a 30 s wait | the thread is interrupted | `OcxCancelledException`; flag set | C-210 | `RetryPolicyTest.interruptDuringWaitSetsTheFlag` |
| S-215 | a refused explicit binary and a good PATH | `discover` runs | `PIN_REJECTED`; PATH never tried | C-211 | `DiscoveryTest.explicitAndPinAreDecisive` |
| S-216 | the refused binary on PATH and a good cache entry | `discover` runs | the cache entry is `Found` | C-212 | `DiscoveryTest.adoptsOnlyAContractMatch` |
| S-217 | a pin ending in `.cmd` | `discover` runs | rejected; no process started | C-212 | `DiscoveryTest.batchFileIsRefusedBeforeSpawn` |
| S-218 | a cache with an unusable entry | `discover` runs | tree unchanged; no socket opened | C-213 | `DiscoveryTest.leavesTheCacheUntouchedAndOffline` |
| S-219 | a group-writable `ocx-sdk` | `discover` runs | cache skipped, no error | C-214 | `CacheTest.untrustedCacheIsSkippedByDiscover` |
| S-220 | an empty PATH, then an adoptable binary | `ensure` runs | one download, then none | C-215 | `ProvisionTest.ensureDownloadsOnlyWhenNothingIsFound` |
| S-221 | an http dist URL | `download` runs | `NOT_HTTPS`; the server saw no request | C-216 | `ProvisionNetTest.httpUrlRefusedBeforeAnyRequest` |
| S-222 | the test CA as a path, as PEM, and absent | `download` runs | the first two succeed; the third fails TLS | C-216 | `ProvisionNetTest.caBundleReplacesTrustRoots` |
| S-223 | an archive with a wrong digest | `download` runs | `CHECKSUM_MISMATCH`; one request; no entry | C-217 | `ProvisionNetTest.archiveDigestMismatchIsFinal` |
| S-224 | a `<64 hex>.json` URL with other bytes | `download` runs | `CHECKSUM_MISMATCH` | C-217 | `ProvisionNetTest.snapshotManifestVerifiesItsName` |
| S-225 | links, directories and `../ocx` beside `ocx` | the tar reader runs | only the member's bytes are written | C-218 | `TarGzMemberTest.onlyTheMemberIsWritten` |
| S-226 | a member over 512 MiB; separately, 10,001 tar entries and a 10,001-entry zip | each reader runs | `TOO_LARGE` for each; no output | C-218 | `TarGzMemberTest.capsEndTheRead`, `ZipMemberTest.capsEndTheRead` |
| S-227 | a zip repeating `ocx.exe` in its central directory | the zip reader runs | `ARCHIVE` | C-218 | `ZipMemberTest.repeatedCentralNameIsRefused` |
| S-228 | 8 threads and 3 child JVMs | each calls `download` | one entry; every `Found` names it | C-219 | `ProvisionTest.parallelInstallersConverge` |
| S-229 | a group-writable `ocx-sdk` on Unix | `download` runs | `CACHE` | C-219 | `CacheTest.groupWritableDirectoryIsRefused` |
| S-230 | Windows, a fresh root, the runner's token (elevated or not) | `download` creates `ocx-sdk` | no ALLOW write entry outside caller, `SYSTEM`, Administrators; the owner is accepted | C-219 | `CacheWindowsTest.createdDirectoryHasNoForeignWriter` |
| S-231 | a setter, a variable and an empty variable | options resolve | setter, then variable, then default | C-220 | `OptionsTest.setterBeatsVariableBeatsDefault` |
| S-232 | the knob files and the hand sources | the parity scan runs | honoured names equal the code allowlist; no ignored name appears; a named knob appears only in a string literal | C-220 | `ProvisionParityTest.provisionReadsOnlyItsVariables` |
| S-233 | the hand sources | the never-scan runs | no setup, property write or environment write | C-221 | `ProvisionParityTest.provisionNeverChangesTheEnvironmentOrRunsSetup` |
| S-234 | `HTTPS_PROXY` and a `NO_PROXY` entry | two downloads run | one tunnel recorded, one direct | C-222 | `ProvisionNetTest.proxyFromSnapshotHonoursNoProxy` |
| S-235 | a proxy answering 407 Basic | `download` runs | `PROXY_AUTH` naming the tunnelling property and `org.gradle.jvmargs` | C-222 | `ProvisionNetTest.proxyDemandingBasicIsProxyAuth` |
| S-236 | a download with a CA bundle | `toOcx()` runs | `OCX_EXTRA_CA_CERTS` set; kept when preset | C-223 | `ProvisionTest.downloadHandsTheBundleToTheChild` |
| S-237 | an archive around the refused binary | `download` runs | `INCOMPATIBLE` with a generated cause; no entry | C-224 | `ProvisionTest.refusedArchiveIsIncompatible` |
| S-238 | one exception per kind, with a `Rejection` | serialized and read back | kind, path, URL, status, rejections equal; a `Path` survives | C-224 | `OcxProvisionExceptionTest.survivesSerialization` |
| S-239 | the compiled hand packages | reflection walks them | C-202 holds, the Kotlin scope-function names included | C-202, C-226 | `HandApiShapeTest.surfaceIsKotlinAndGroovySafe` |
| S-240 | the hand sources | the scan runs | C-203 holds | C-203 | `HandSourceScanTest.handSourcesUseOnlyAllowedCalls` |
| S-241 | the compiled `module-info.class` | it is read | six exports, `requires java.net.http` and `requires jdk.security.auth` | C-201 | `ModuleExportsTest.exportsEveryGeneratedAndHandPackage` |
| S-242 | the source tree | the placement scan runs | no hand file in a generated package; `@NullMarked` per hand package | C-201 | `HandLayerPlacementTest.noHandFileInAGeneratedPackage` |
| S-243 | the accept binding as pin | `discover` runs | `Source.PIN`, the tested core, `about()` decodes | C-211, C-212 | `ProvisionIntegrationTest.discoverAcceptsTheTestedBinding` |
| S-244 | the 0.6.8 binding as pin, then on PATH | `discover` runs | `PIN_REJECTED`, then `NOT_FOUND` listing it | C-212 | `ProvisionIntegrationTest.discoverRefusesTheOlderBinding` |
| S-245 | the Groovy consumer, `@CompileStatic` | it compiles and runs | the three-language example works | C-202 | `ConsumerGroovyTest.endToEndRuns` |
| S-246 | attempts 0 and -5; `delay(0)`, `delay(-1)`; `delay(Integer.MAX_VALUE)` with 200,000-day delays | read with jitter on and off | one attempt; equal to `delay(1)`; no exception, inside `[0, Long.MAX_VALUE]` ns | C-208 | `RetryPolicyTest.extremeValuesSaturate` |
| S-247 | five redirects; six; an https-to-http hop; a hop with userinfo | `download` runs | success; `NETWORK` with no sixth request; `NOT_HTTPS`; `URL_CREDENTIALS` | C-216 | `ProvisionNetTest.redirectHopsAreChecked` |
| S-248 | a planted proxy password, URL userinfo, query token and fragment | each exception and `source.json` are rendered, before and after serialization | none appears in any message, `toString`, cause or suppressed exception | C-216, C-224 | `OcxProvisionExceptionTest.noSecretInAnyMessageOrCause` |
| S-249 | the compiled hand packages | reflection lists `Throwable` subclasses | only `OcxProvisionException` | C-225 | `HandApiShapeTest.onlyProvisionDefinesAnException` |
| S-250 | fixture jar pairs: an added `withX`; a removed method; a changed return type; a new interface method; both jars with `module-info.class` | the configured japicmp compares each | the first and last pass; the other three fail | C-226 | `task gradle:run -- :ocx-sdk:japicmpSelfTest` |
| S-251 | the public hand members | their `TYPE_USE` nullness is dumped | equal to `hand-nullness.txt` | C-226 | `HandApiShapeTest.nullnessMatchesTheSnapshot` |
| S-252 | child JVMs with `-Duser.name=?` and `-Duser.name=root` (Unix) | each downloads, then discovers | each trusts and adopts its own cache entry | C-214 | `CacheTest.identityIgnoresUserNameProperty` |
| S-253 | an ACL with an `Authenticated Users` Modify entry, and with only caller, `SYSTEM`, Administrators | the Windows ACL rule runs (every OS) | refused; accepted | C-214, C-219 | `WindowsTrustTest.foreignWriteEntryIsRefused` |
| S-254 | an Administrators owner, for an admin token and for a non-admin token | the Windows owner rule runs (every OS) | accepted; refused | C-214 | `WindowsTrustTest.administratorsOwnerAcceptedOnlyForAnAdmin` |
| S-255 | a `latest` pointer and row with version `../x` | `download` runs | `CACHE`; no archive request; nothing created outside `v1` | C-221 | `ProvisionNetTest.versionThatIsNotPlainNamesNoDirectory` |
| S-256 | a relative `OCX_BINARY_PIN` | `discover` runs | `PIN_REJECTED`; no process started | C-211 | `DiscoveryRulesTest.relativePinIsRejected` |
| S-257 | `HTTPS_PROXY=https://user:pass@proxy:443` | the proxy choice runs | `PROXY`, no cause, neither password nor host in the message | C-222 | `ProxyChoiceTest.httpsProxySchemeIsRefused` |
| S-258 | a tar entry with header size 0 and pax `size=N`; a `GNU.sparse.size` key | the tar reader runs | `ARCHIVE`; no output | C-218 | `TarGzMemberTest.paxSizeIsRefused` |
| S-259 | `dist.json` with unknown keys at top level, in a pointer and in a row, and no `latest_next` | the manifest is read | the same row is chosen; `latest_next` unset | C-217 | `ManifestTest.unknownPropertiesAreIgnored` |
| S-260 | the generated `Contract` and `Roots` | the report set is read from `Contract.reports()` (ADR 0001 C-135) | no `ErrorDocument`; size is the `Roots` count minus one | C-212 | `DiscoveryRulesTest.reportSetExcludesErrorDocument` |
| S-261 | the accept binary first on the test JVM's `PATH` | the hand walk and `Ocx.discover()` run | both name the same file | C-211 | `DiscoveryTest.pathWalkAgreesWithGeneratedDiscover` |
| S-262 | another thread holding a write channel on the binary for 60 ms (Linux) | the shared acceptance runs | the binary is adopted | C-212 | `SpawnBusyTest.acceptanceRetriesABusyBinary` |

## Validation

- [ ] `ocx exec -- task verify` passes S-201 to S-214, S-219, S-221 to S-227, S-229, S-231 to S-235, S-238 to S-242
  and S-246 to S-260 in the unit tier on Linux.
- [ ] `ocx exec -- task test:integration` passes S-215 to S-218, S-220, S-228, S-236, S-237, S-243 to S-245, S-261
  and S-262, with S-244 under `OCX_SDK_TEST_EXPECT=refuse`.
- [ ] A dispatched `verify-deep` passes the unit and provision tiers on macOS and Windows, S-230 included.
- [ ] `task gradle:run -- :ocx-sdk:verifyNoRuntimeDependencies`, `:ocx-sdk:japicmp` and
  `:ocx-sdk:japicmpSelfTest` pass (C-226).
- [ ] `task scripts:records` reads `Provision.testedOcx()`'s literal and agrees with `ocx-sdk.tested-ocx`.
- [ ] Rollback: delete the three hand packages and their exports; the generated layer stands alone.

## Open questions

- [NEEDS CLARIFICATION: Should the Java SDK share Rust's cache at `<root>/ocx-sdk/v1`?] Recommended: share it — the layout, `source.json` and the lockless rename rule are identical, one download serves both SDKs, and `CacheTest.adoptsARustWrittenEntry` pins Rust's exact bytes.
- [NEEDS CLARIFICATION: When both the JVM proxy properties and `HTTPS_PROXY` are set, which wins?] Recommended: the JVM properties — Gradle documents `systemProp.https.proxyHost` as its route, and the variables still apply when no property is set.

## Links

- `design_library_hand_layer.md` — the working specification a builder implements from.
- `adr_0001_generated_java_layer.md` — the generated layer this one composes over.
- `../../../ocx-sdk-rust/.agents/adrs/adr_ocx_sdk_rust_architecture.md` — Rust D3, D5, D6, D7.
- `design_gradle_plugin.md` section 13 — requirements L-1 to L-15.

## Changelog

| Date | Author | Change |
|---|---|---|
| 2026-12-18 | architect run | Initial draft |
| 2026-12-18 | architect run | Design review applied: process identity from `jdk.security.auth` and a Windows owner and ACL check; `execute` replaces `run`; saturating jitter; report set without `ErrorDocument`; serializable paths as text; shared busy retry; cap kinds; plain version at the cache join; `https` proxy and relative pin refused; redacted causes; pax `size` refused; HTTP/1.1; pinned japicmp flags with a self-test; nullness snapshot; H1 to H10 labelled; S-246 to S-262 added. Accepted. |
| 2026-12-18 | architect run | A1 and A2 landed in ADR 0001 as C-134 and C-135 (its second amendment); the reflection fallback for A2 dropped from the plan of record; the decision is recorded under Decision Outcome and the open question about a second amendment is closed |
