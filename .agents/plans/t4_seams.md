# T4 seams: the package-private signatures of the hand layer

Written by the contract wave of `plan_t4_hand_layer.md`. Every signature below exists in `ocx-sdk/src/main/java/sh/ocx/sdk/provision`
and compiles under the full gate. A pipeline fills the bodies of its own types and keeps these signatures. A change to a
signature is a change to this file in the same commit, and names every user. No stub remains: every body below is
filled.

The generated names the design assumed were read in T3's tree and all exist as the design writes them:
`Handshake.getVersion()`, `Handshake.getContract()`, `ContractVersions.getErrors()` (`Long`), `getCommands()` and
`getReports()` (`Map<String, Long>`), `Contract.reports()`, `OcxCancelledException.of(@Nullable InterruptedException)`,
`OcxFailedException.of(ErrorDocument)`, `EnvName.getName()`, `EnvName.isSecret()`, `PublicEnv.OCX_EXTRA_CA_CERTS`,
`Ocx.withEnv(String, String)`, `Ocx.of(Path)`, `Ocx.handshake()`.

## Done in the wave (final unless a pipeline needs a change)

| Type | Signatures | Users |
|---|---|---|
| `ProvisionEnvironment` | `static final Set<String> NAMES` (18 names), `static snapshot(ProvisionOptions)`, `static of(Map, boolean windows)`, `get(String) : @Nullable String` (raw, may be empty), `value(String) : @Nullable String` (empty is unset), `static sameIgnoringCase(String, String)`, `static startsWithIgnoringCase(String, String)`; an unlisted name is `IllegalArgumentException` | `Resolved`, `Targets`, P3 (cache root), P5 (proxy), P7 (PATH) |
| `Resolved` | `static of(ProvisionOptions)`, `options()`, `environment()`, `binary() : @Nullable Path` (absolute), `pin() : @Nullable String` (raw text), `version()`, `channel()`, `distUrl()` (default `https://setup.ocx.sh/dist.json`), `mirrorUrl()`, `caBundle()`, `minVersion()`, `cacheDir() : @Nullable Path` (absolute), `force()`, `caHandoff() : @Nullable String` | every pipeline |
| `ProvisionOptions` | package-private `withPlatform(osName, osArch)`, `osName()`, `osArch()`, `environment()`, and one accessor per option | `Resolved`, `Targets` |
| `OcxProvisionException` | `detail() : String` (the reason text, no next action); factories `notFound(List<Rejection>)`, `pinRejected(Path, String, @Nullable Throwable)`, `incompatible(Path, String, @Nullable Throwable)`, `notHttps(String url)`, `urlCredentials(String url)`, `network(String url, String reason, @Nullable Throwable)`, `proxy(String reason)`, `proxyAuth(String url)`, `caBundle(String reason, @Nullable Throwable)`, `http(String url, int status)`, `manifest(String url, String reason)`, package-private `manifest(String url, String reason, @Nullable Throwable cause)`, `noRelease(String reason)`, `checksumMismatch(String url, String expected, String actual)`, `tooLarge(String what, long cap, @Nullable String url)`, `unsupportedPlatform(String os, String arch)`, `unsupportedArchive(String filename)`, `archive(@Nullable Path, String reason, @Nullable Throwable)`, `cache(String reason, @Nullable Path, @Nullable Throwable)`, `io(String reason, @Nullable Path, @Nullable Throwable)`. A factory whose URL could carry a secret takes no cause, except the package-private `manifest` overload, which `Manifest.parse` calls with the JSON parse failure. Factories that take a URL never take a cause, so a parse failure carries none | every pipeline |
| `Rejection` | `Rejection(Path, String reason, @Nullable OcxException cause)`, `static of(Path, OcxProvisionException)` (reason from `detail()`, cause when the failure's cause is an `OcxException`) | P7 |
| `Found` | `Found(Path, String version, Source, Ocx, @Nullable String caBundle)`; the last argument is `Resolved.caHandoff()` | P7, P8 |
| `DisplayUrl` | `static of(String)` | every message |
| `Versions` | `record Core(long major, long minor, long patch)`, `static core(String) : @Nullable Core`, `sameCore`, `atLeast(version, minimum)`, `newestFirst() : Comparator<String>` | P3, P7, P8 |
| `Targets` | `static host(ProvisionOptions) : @Nullable Targets`, `static of(osName, osArch, Predicate<String> exists)`, `host()`, `fallback()`, `cacheTarget()`, `windows()`, `binaryName()`, `acceptedNames(String rowTarget)` | P3, P5, P7, P8 |
| `Row` | `record Row(String version, String target, String url, String sha256, String tag, String filename)` | P5, P8 |
| `Provision` | `testedOcx()` returns `"0.7.0"`; `discover`, `download`, `ensure` are final and call `Discovery.discover`, `Installer.sweepIfTrusted` and `Installer.download` | P9 |

## Filled by the pipelines

### P3 trust and cache (owner of `CallerIdentity`, `Trusted`, `WindowsTrust`, `Cache`, `SourceRecord`)

| Signature | Meaning | Users |
|---|---|---|
| `CallerIdentity.current()`, `unknown()`, `unix(long uid)`, `windows(UserPrincipal caller, @Nullable UserPrincipal system, @Nullable UserPrincipal administrators, boolean admin)` | the identity factories; `current()` never throws | P3 tests, P7, P8 |
| `CallerIdentity.isKnown()`, `acceptsOwner(long uid)`, `acceptsOwner(UserPrincipal)`, `trusted() : Set<UserPrincipal>` | what the checks ask | `Trusted`, `Cache`, `WindowsTrust` |
| `WindowsTrust.ownerProblem(UserPrincipal, CallerIdentity)`, `aclProblem(List<AclEntry>, Set<UserPrincipal> trusted, boolean root)`, `reparseProblem(int dosAttributes)` | pure; the text of the problem, or null | `Trusted`, `WindowsTrustTest` |
| `Trusted.problem(Path, CallerIdentity, Trusted.Level)` with `enum Level { ROOT, OWNED }`, `static record(Path ocxSdk, CallerIdentity)`, `recheck()` | the per-directory checks of design 8.3 and the file-key record | `Cache` |
| `Cache.openForRead(Path root, CallerIdentity) : @Nullable Cache` | null when untrusted or the identity is unknown; never throws for trust; creates nothing | `Discovery` |
| `Cache.openForWrite(Path root, CallerIdentity) : Cache` | creates `ocx-sdk` and `v1` owner-only; `CACHE` for a refusal or an unknown identity | `Installer` |
| `Cache.defaultRoot(Resolved) : @Nullable Path` | the caller's directory, else `LOCALAPPDATA`, `$HOME/Library/Caches`, `$XDG_CACHE_HOME`, `$HOME/.cache` (a relative value is unset) | `Discovery`, `Installer` |
| `Cache.plainVersion(String) : boolean` | `[0-9A-Za-z][0-9A-Za-z.+-]*` | `Cache.entry`, `Installer` |
| `trustedVersions() : List<String>` | version directory names that hold an entry for the host target, newest first by `Versions.newestFirst()`; a name that does not parse as a version is left out | `Discovery` |
| `entry(String version, String target) : Path` | the one place that joins a version to a path; `CACHE` when the version is not plain | `Discovery`, `Installer` |
| `newStaging() : Path` | creates `<v1>/.tmp-<16 hex from SecureRandom>/` owner-only and cross-checks its owner: `CACHE` "the process identity could not be confirmed" for an owner the identity does not accept | `Installer` |
| `createVersionDir(String version) : Path` | creates `<v1>/<version>/` owner-only, owned like the staging directory | `Installer` |
| `recheck()`, `sweep()`, `moveAside(Path entry)` | design 8.3 and 8.4 | `Discovery`, `Installer` |
| `SourceRecord(String archiveSha256, String binarySha256, @Nullable String url)`, `static read(Path) : @Nullable SourceRecord`, `write(Path)`, `archiveSha256()`, `binarySha256()`, `url()` | `source.json` through the generated `Json` reader and writer | `Installer` |

### P4 archives

`TarGzMember.extract(Path archive, Path out, Set<String> acceptedNames)` and `ZipMember.extract(...)`: throw
`OcxProvisionException` (`ARCHIVE`, `TOO_LARGE`), leave no output on failure. `CappedInput(InputStream, long cap)` extends
`FilterInputStream` and throws `TOO_LARGE` past the cap. Users: `Installer`.

### P5 transport and manifest

| Signature | Meaning |
|---|---|
| `Transport.create(Resolved, Fetch.Waits) : Transport`, `create(Resolved, Fetch.Waits, Fetch.Deadlines)` | one client per call; `AutoCloseable`, `close()` closes the client when the JDK has a close and ignores a failure |
| `Transport.client() : HttpClient`, `waits()`, `deadlines()` | read by `Fetch` |
| `Fetch.toBytes(Transport, URI, long cap) : byte[]`, `Fetch.toFile(Transport, URI, Path, long cap) : Fetch.Result` | `record Result(String sha256, long size)`; the transport retry of design 9.4 |
| `Fetch.Waits` | `void sleep(Duration) throws InterruptedException`; the waits between attempts |
| `Fetch.Deadlines` | `record Deadlines(Duration header, Duration stall, Duration total)`, `static defaults()` (30 s, 30 s, 15 min) |
| `ProxyChoice.choose(Resolved)`, `selector() : ProxySelector`, `authenticator() : @Nullable Authenticator` | design 9.6 |
| `Pem.context(String pathOrPem) : SSLContext` | design 9.2; `CA_BUNDLE` for a failure |
| `Manifest.parse(byte[], URI source) : Manifest`, `pick(@Nullable String exactVersion, Channel, Targets) : Row` | design 6 steps 7 and 8; the sentinels `latest` and `latest-next` are resolved by the caller into a `Channel` before `pick` |

### P7 acceptance and discovery

| Signature | Meaning |
|---|---|
| `Smoke` (non-final, package-private; constructors `Smoke()`, `Smoke(Fetch.Waits)` and `Smoke(Fetch.Waits, Duration)`) | a test subclasses it or passes its own waits and timeout |
| `Smoke.accept(Path binary, Smoke.Requirement, Source) : Found` | the acceptance of design 5.2 with the busy retry; throws `OcxProvisionException` `INCOMPATIBLE` whose cause is the generated refusal and whose `detail()` is the reason text built from the typed refusal data |
| `record Smoke.Requirement(@Nullable String exactVersion, @Nullable String minVersion)`, `Requirement.none()` | `latest` and `latest-next` as `exactVersion` reject every candidate |
| `Smoke.judge(String version, ContractVersions, Smoke.Requirement) : List<String>` | pure; the list of mismatches, empty when acceptable |
| `Discovery.discover(Resolved, Smoke) : Found` | design 5.1; `PIN_REJECTED` or `NOT_FOUND`; read-only and offline |

### P8 installer

| Signature | Meaning |
|---|---|
| `Installer(Resolved, Smoke, Installer.Moves, Installer.Waits)` | the constructor `Provision` calls with the real seams |
| `Installer(Resolved, Smoke, Installer.Moves, Installer.Waits, CallerIdentity, Fetch.Waits, Fetch.Deadlines)` | the constructor of a test: the process identity, the waits of the transport retry and its deadlines are seams |
| `Installer.Moves` | `static real()`, `atomicMove(Path source, Path target)`, `rename(Path from, Path to)`, `delete(Path)`, each `throws IOException` |
| `Installer.Waits` | `static real()`, `sleep(Duration) throws InterruptedException` |
| `sweepIfTrusted()` | design 6 step 5 before discovery in `ensure`; every error is ignored |
| `download() : Found` | design 6 steps 1 to 17 |

## Spotbugs

- `config/spotbugs/exclude.xml` holds five `Match` entries, each with its reason: `Rejection.getCause` (`EI_EXPOSE_REP`), `RetryPolicy.delay` (`PREDICTABLE_RANDOM`), `TarGzMember.extract` and `Installer.seal` (`OVERLY_PERMISSIVE_FILE_PERMISSION`), `ProxyChoice` (`fromVariable` and the bypass selector) and the URL scheme checks of `Transport` and `Manifest` (`IMPROPER_UNICODE`).
