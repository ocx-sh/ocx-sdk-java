package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;
import sh.ocx.sdk.provision.support.Archives;
import sh.ocx.sdk.provision.support.TestPki;
import sh.ocx.sdk.provision.support.TlsServer;

/**
 * C-215, C-216, C-217, C-219, C-221: the download pipeline from the options to the smoke test of the staged binary
 * (design 6 steps 1 to 14) against a local https server. No test starts a binary: a {@link Smoke} subclass stands in for
 * the acceptance. The timeout is a hang guard.
 */
@Timeout(60)
class ProvisionNetTest {
    private static final String ARCHIVE_PATH = "/a/ocx.tar.gz";
    private static final byte[] BINARY = "a binary of the cache".getBytes(StandardCharsets.UTF_8);
    private static final byte[] ARCHIVE = Archives.tar().file("ocx", BINARY).tgz();
    private static final String ROW_DIGEST = sha256(ARCHIVE);
    private static final String WRONG_DIGEST = "ef".repeat(32);
    private static final Pattern STAGING = Pattern.compile("\\.tmp-[0-9a-f]{16}");
    private static final long ARCHIVE_CAP = 256L << 20;

    private final List<Duration> waited = new CopyOnWriteArrayList<>();

    @TempDir Path temp;

    /** What the acceptance of a downloaded binary found in the staging directory. */
    private record StagedView(
            Path binary,
            List<String> names,
            String content,
            Optional<SourceRecord> record,
            boolean executable) {}

    /** One call of the acceptance. */
    private record Call(Path binary, Smoke.Requirement requirement, Source source) {}

    /**
     * The acceptance of a test: it records its calls and what the staging directory held at a download. {@code accepts}
     * decides the calls on a cache entry; a download is refused only with {@code downloadFailure}.
     */
    private static final class TestSmoke extends Smoke {
        private final boolean accepts;
        private final Optional<RuntimeException> downloadFailure;
        private final List<Call> calls = new CopyOnWriteArrayList<>();
        private final List<StagedView> staged = new CopyOnWriteArrayList<>();

        TestSmoke(boolean accepts) {
            this(accepts, Optional.empty());
        }

        TestSmoke(boolean accepts, Optional<RuntimeException> downloadFailure) {
            this.accepts = accepts;
            this.downloadFailure = downloadFailure;
        }

        /** The requirements of the calls on a cache entry. */
        List<Smoke.Requirement> cached() {
            return calls.stream()
                    .filter(call -> call.source() == Source.CACHE)
                    .map(Call::requirement)
                    .toList();
        }

        @Override
        Found accept(Path binary, Smoke.Requirement requirement, Source source) {
            calls.add(new Call(binary, requirement, source));
            if (source == Source.DOWNLOAD) {
                view(binary);
                if (downloadFailure.isPresent()) {
                    throw downloadFailure.get();
                }
            } else if (!accepts) {
                throw OcxProvisionException.incompatible(binary, "the test refuses it", null);
            }
            return new Found(binary, "0.7.0", source, Ocx.of(binary), null);
        }

        private void view(Path binary) {
            try (Stream<Path> children = Files.list(Objects.requireNonNull(binary.getParent()))) {
                staged.add(
                        new StagedView(
                                binary,
                                children.map(p -> p.getFileName().toString()).sorted().toList(),
                                Files.readString(binary),
                                Optional.ofNullable(
                                        SourceRecord.read(binary.resolveSibling("source.json"))),
                                Files.isExecutable(binary)));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /** The marker the placement seam throws: the download reached the move of step 15. */
    private static final class ReachedPlacement extends RuntimeException {
        private static final long serialVersionUID = 1L;

        ReachedPlacement() {
            super("the download reached the placement");
        }
    }

    /** The placement seams a test passes when no step under test moves anything: the first move stops the run. */
    private static final Installer.Moves NO_MOVES =
            new Installer.Moves() {
                @Override
                public void atomicMove(Path source, Path target) {
                    throw new ReachedPlacement();
                }

                @Override
                public void rename(Path from, Path to) {
                    throw new AssertionError("no rename is expected before the move of step 15");
                }

                @Override
                public void delete(Path path) {
                    throw new AssertionError("no delete is expected before the move of step 15");
                }
            };

    private static final Installer.Waits NO_WAITS =
            delay -> {
                throw new AssertionError("no placement wait is expected before step 15");
            };

    private Path cacheRoot() {
        return temp.resolve("cache");
    }

    private ProvisionOptions options(TlsServer server) {
        return ProvisionOptions.defaults()
                .withCaBundle(TestPki.get().caPem().toString())
                .withDistUrl(server.url("/dist.json"))
                .withCacheDir(cacheRoot())
                .withEnvironment(Map.of());
    }

    private Installer installer(
            ProvisionOptions options,
            Smoke smoke,
            CallerIdentity identity,
            Fetch.Deadlines deadlines) {
        return new Installer(
                Resolved.of(options), smoke, NO_MOVES, NO_WAITS, identity, waited::add, deadlines);
    }

    private Installer installer(ProvisionOptions options, Smoke smoke, CallerIdentity identity) {
        return installer(options, smoke, identity, Fetch.Deadlines.defaults());
    }

    private Installer installer(ProvisionOptions options, Smoke smoke) {
        return installer(options, smoke, CallerIdentity.current());
    }

    private static Targets hostTargets() {
        Targets targets = Targets.host(ProvisionOptions.defaults());
        assertNotNull(targets, "the test host has an ocx target");
        return targets;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static String row(String version, String url, String digest) {
        return row(version, url, digest, "ocx.tar.gz");
    }

    private static String row(String version, String url, String digest, String filename) {
        return "{\"version\":\""
                + version
                + "\",\"target\":\""
                + hostTargets().host()
                + "\",\"url\":\""
                + url
                + "\",\"sha256\":\""
                + digest
                + "\",\"tag\":\"release\",\"filename\":\""
                + filename
                + "\"}";
    }

    private static byte[] manifest(String latest, String... rows) {
        return ("{\"schema\":1,\"latest\":"
                        + latest
                        + ",\"latest_next\":null,\"releases\":["
                        + String.join(",", rows)
                        + "]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] plainManifest() {
        return manifest(
                "{\"version\":\"0.7.0\"}",
                row("0.7.0", "https://localhost:1" + ARCHIVE_PATH, ROW_DIGEST));
    }

    private static byte[] manifestOf(TlsServer server, String version) {
        return manifestOf(server, version, ROW_DIGEST);
    }

    private static byte[] manifestOf(TlsServer server, String version, String digest) {
        return manifest(
                "{\"version\":\"" + version + "\"}",
                row(version, server.url(ARCHIVE_PATH), digest));
    }

    private static OcxProvisionException failure(Installer installer) {
        return assertThrows(OcxProvisionException.class, installer::download);
    }

    /**
     * A download that was not reused is staged and smoke-tested, and then reaches the move of step 15, where the seam of
     * {@code NO_MOVES} stops it. {@code InstallerPlaceTest} drives the placement itself.
     */
    private static void pastStep9(Installer installer) {
        assertThrows(ReachedPlacement.class, installer::download);
    }

    /** The names of the staging directories the cache holds. */
    private List<String> stagingLeft() throws IOException {
        Path v1 = cacheRoot().resolve("ocx-sdk").resolve("v1");
        if (!Files.exists(v1)) {
            return List.of();
        }
        try (Stream<Path> children = Files.list(v1)) {
            return children.map(p -> p.getFileName().toString())
                    .filter(n -> n.startsWith(".tmp-"))
                    .toList();
        }
    }

    private Path entryPath(String version) {
        return cacheRoot()
                .resolve("ocx-sdk")
                .resolve("v1")
                .resolve(version)
                .resolve(hostTargets().cacheTarget());
    }

    /** The checks every failed download shares: no staging directory and no entry are left. */
    private void assertNothingLeft(String version) throws IOException {
        assertEquals(List.of(), stagingLeft());
        assertFalse(Files.exists(entryPath(version)));
    }

    private static List<String> tree(Path root) throws IOException {
        if (!Files.exists(root)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.map(path -> root.relativize(path).toString()).sorted().toList();
        }
    }

    /** Seeds {@code <v1>/<version>/<target>/} with a binary and a source record, and returns the entry. */
    private Path seed(String version, String archiveDigest, byte[] binary) throws IOException {
        CallerIdentity identity = CallerIdentity.current();
        Cache cache = Cache.openForWrite(cacheRoot(), identity);
        Path versionDir = cache.createVersionDir(version);
        Path entry = versionDir.resolve(hostTargets().cacheTarget());
        assertEquals(null, Trusted.createOwned(entry, identity));
        Files.write(entry.resolve(hostTargets().binaryName()), binary);
        new SourceRecord(archiveDigest, sha256(binary), "https://example.invalid/ocx.tar.gz")
                .write(entry.resolve("source.json"));
        return entry;
    }

    // ---- C-216: transport -------------------------------------------------------------------

    @Test
    void httpUrlRefusedBeforeAnyRequest() {
        try (TlsServer server = TlsServer.start().body("/dist.json", plainManifest())) {
            ProvisionOptions http =
                    options(server)
                            .withDistUrl(server.url("/dist.json").replace("https:", "http:"));
            OcxProvisionException e = failure(installer(http, new TestSmoke(true)));
            assertEquals(Kind.NOT_HTTPS, e.getKind());
            assertEquals(0, server.requestCount());
        }
    }

    @Test
    void aMirrorThatIsNotHttpsIsRefusedBeforeAnyRequest() {
        try (TlsServer server = TlsServer.start().body("/dist.json", plainManifest())) {
            ProvisionOptions http = options(server).withMirrorUrl("http://localhost:1/mirror");
            assertEquals(Kind.NOT_HTTPS, failure(installer(http, new TestSmoke(true))).getKind());
            assertEquals(0, server.requestCount());
        }
    }

    // ---- C-217: integrity -------------------------------------------------------------------

    @Test
    void snapshotManifestVerifiesItsName() {
        byte[] body = null;
        try (TlsServer server = TlsServer.start()) {
            body = manifestOf(server, "0.7.0");
            String wrongName = "/" + "0".repeat(64) + ".json";
            server.body(wrongName, body);
            ProvisionOptions options = options(server).withDistUrl(server.url(wrongName));
            OcxProvisionException e = failure(installer(options, new TestSmoke(true)));
            assertEquals(Kind.CHECKSUM_MISMATCH, e.getKind());
            assertEquals(1, server.requestCount());
        }
    }

    @Test
    void aSnapshotNamedByItsDigestIsAccepted() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            byte[] body = manifestOf(server, "0.7.0");
            String name = "/" + sha256(body) + ".json";
            server.body(name, body);
            seed("0.7.0", ROW_DIGEST, BINARY);
            TestSmoke smoke = new TestSmoke(true);
            Found found =
                    installer(options(server).withDistUrl(server.url(name)), smoke).download();
            assertEquals(Source.CACHE, found.getSource());
        }
    }

    @Test
    void aManifestOverOneMiBIsTooLarge() {
        try (TlsServer server = TlsServer.start().body("/dist.json", new byte[(1 << 20) + 1])) {
            OcxProvisionException e = failure(installer(options(server), new TestSmoke(true)));
            assertEquals(Kind.TOO_LARGE, e.getKind());
            assertEquals(1, server.requestCount());
        }
    }

    @Test
    void aManifestOfExactlyOneMiBIsReadAndThenJudged() {
        try (TlsServer server = TlsServer.start().body("/dist.json", new byte[1 << 20])) {
            OcxProvisionException e = failure(installer(options(server), new TestSmoke(true)));
            assertEquals(Kind.MANIFEST, e.getKind());
        }
    }

    // ---- C-221: nothing outside the cache, a plain version at the cache join ----------------

    @Test
    void versionThatIsNotPlainNamesNoDirectory() throws IOException {
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, ARCHIVE)) {
            server.body("/dist.json", manifestOf(server, "../x"));
            ProvisionOptions pointer = options(server).withChannel(Channel.STABLE);
            OcxProvisionException e = failure(installer(pointer, new TestSmoke(true)));
            assertEquals(Kind.CACHE, e.getKind());
            assertEquals(1, server.requestCount(), "only the manifest was requested");
            assertEquals(0, server.requestCount(ARCHIVE_PATH));
            assertEquals(List.of("", "ocx-sdk", "ocx-sdk/v1"), tree(cacheRoot()));
            assertEquals(List.of(), tree(temp.resolve("x")));
        }
    }

    @Test
    void anExactVersionThatIsNotPlainIsRefusedBeforeAnyRequest() throws IOException {
        try (TlsServer server = TlsServer.start().body("/dist.json", plainManifest())) {
            ProvisionOptions options = options(server).withVersion("..\\x");
            OcxProvisionException e = failure(installer(options, new TestSmoke(true)));
            assertEquals(Kind.CACHE, e.getKind());
            assertEquals(0, server.requestCount());
            assertEquals(List.of(), tree(cacheRoot()));
        }
    }

    // ---- C-216: the CA bundle replaces the trust roots ---------------------------------------

    @Test
    void caBundleReplacesTrustRoots() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            seed("0.7.0", ROW_DIGEST, BINARY);
            for (String bundle :
                    List.of(TestPki.get().caPem().toString(), TestPki.get().caPemText())) {
                Found found =
                        installer(options(server).withCaBundle(bundle), new TestSmoke(true))
                                .download();
                assertEquals(Source.CACHE, found.getSource());
            }
            int served = server.requestCount();
            assertEquals(2, served, "one manifest request for each accepted bundle");
            ProvisionOptions bundleless =
                    ProvisionOptions.defaults()
                            .withDistUrl(server.url("/dist.json"))
                            .withCacheDir(cacheRoot())
                            .withEnvironment(Map.of());
            OcxProvisionException e = failure(installer(bundleless, new TestSmoke(true)));
            assertEquals(Kind.NETWORK, e.getKind());
            assertEquals(served, server.requestCount(), "the handshake failed before any request");
            assertEquals(List.of(), waited, "a refused certificate is final");
        }
    }

    // ---- steps 10 to 12: stage, fetch, extract ----------------------------------------------

    @Test
    void archiveDigestMismatchIsFinal() throws IOException {
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, ARCHIVE)) {
            server.body("/dist.json", manifestOf(server, "0.7.0", WRONG_DIGEST));
            TestSmoke smoke = new TestSmoke(true);
            OcxProvisionException e = failure(installer(options(server), smoke));
            assertEquals(Kind.CHECKSUM_MISMATCH, e.getKind());
            assertEquals(
                    1, server.requestCount(ARCHIVE_PATH), "a wrong digest is never fetched again");
            assertEquals(List.of(), waited);
            assertEquals(List.of(), smoke.calls);
            assertNothingLeft("0.7.0");
        }
    }

    @Test
    void aTarGzArchiveInstallsIntoTheStagingDirectory() throws IOException {
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, ARCHIVE)) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server), smoke));
            assertEquals(1, smoke.staged.size());
            StagedView view = smoke.staged.get(0);
            assertEquals(new String(BINARY, StandardCharsets.UTF_8), view.content());
            assertEquals(List.of(hostTargets().binaryName(), "source.json"), view.names());
            assertTrue(view.executable() || hostTargets().windows(), "the binary can run");
            Path staging = Objects.requireNonNull(view.binary().getParent());
            assertTrue(
                    STAGING.matcher(staging.getFileName().toString()).matches(),
                    staging.toString());
            assertEquals(cacheRoot().resolve("ocx-sdk").resolve("v1"), staging.getParent());
            assertEquals(
                    List.of(
                            new Call(
                                    view.binary(),
                                    new Smoke.Requirement("0.7.0", null),
                                    Source.DOWNLOAD)),
                    smoke.calls);
            assertNothingLeft("0.7.0");
        }
    }

    @Test
    void theSourceRecordIsSealedBeforeTheSmokeTest() throws IOException {
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, ARCHIVE)) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server), smoke));
            SourceRecord record = smoke.staged.get(0).record().orElseThrow();
            assertEquals(ROW_DIGEST, record.archiveSha256());
            assertEquals(sha256(BINARY), record.binarySha256());
            assertEquals(DisplayUrl.of(server.url(ARCHIVE_PATH)), record.url());
        }
    }

    @Test
    void aZipWithANestedMemberInstalls() throws IOException {
        String nested = "ocx-" + hostTargets().host() + "/" + hostTargets().binaryName();
        byte[] zip = Archives.zip().dir("ocx-" + hostTargets().host()).file(nested, BINARY).build();
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, zip)) {
            server.body(
                    "/dist.json",
                    manifest(
                            "{\"version\":\"0.7.0\"}",
                            row("0.7.0", server.url(ARCHIVE_PATH), sha256(zip), "ocx.zip")));
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server), smoke));
            StagedView view = smoke.staged.get(0);
            assertEquals(new String(BINARY, StandardCharsets.UTF_8), view.content());
            assertEquals(List.of(hostTargets().binaryName(), "source.json"), view.names());
            assertTrue(view.executable() || hostTargets().windows(), "the binary can run");
            assertNothingLeft("0.7.0");
        }
    }

    @Test
    void aMirrorServesTheArchiveUnderTagAndFilename() throws IOException {
        try (TlsServer server = TlsServer.start().body("/mirror/release/ocx.tar.gz", ARCHIVE)) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server).withMirrorUrl(server.url("/mirror/")), smoke));
            assertEquals(0, server.requestCount(ARCHIVE_PATH));
            assertEquals(1, server.requestCount("/mirror/release/ocx.tar.gz"));
            assertEquals(1, smoke.staged.size());
        }
    }

    @Test
    void anArchiveThatCannotBeExtractedLeavesNoStagingDirectory() throws IOException {
        byte[] notAnArchive = "not a gzip stream".getBytes(StandardCharsets.UTF_8);
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, notAnArchive)) {
            server.body("/dist.json", manifestOf(server, "0.7.0", sha256(notAnArchive)));
            TestSmoke smoke = new TestSmoke(true);
            OcxProvisionException e = failure(installer(options(server), smoke));
            assertEquals(Kind.ARCHIVE, e.getKind());
            assertEquals(List.of(), smoke.calls);
            assertNothingLeft("0.7.0");
        }
    }

    @Test
    void a503ThenA503ThenA200IsRetriedAfterOneAndTwoSeconds() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0"))
                    .sequence(ARCHIVE_PATH, new int[] {503, 503, 200}, ARCHIVE);
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server), smoke));
            assertEquals(3, server.requestCount(ARCHIVE_PATH));
            assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), waited);
            assertEquals(1, smoke.staged.size());
        }
    }

    @Test
    void a404IsFinalAndLeavesNoStagingDirectory() throws IOException {
        try (TlsServer server = TlsServer.start().status(ARCHIVE_PATH, 404)) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            OcxProvisionException e = failure(installer(options(server), new TestSmoke(true)));
            assertEquals(Kind.HTTP, e.getKind());
            assertEquals(1, server.requestCount(ARCHIVE_PATH));
            assertEquals(List.of(), waited);
            assertNothingLeft("0.7.0");
        }
    }

    @Test
    void aStalledBodyIsEndedByTheShortenedDeadline() throws IOException {
        CountDownLatch release = new CountDownLatch(1);
        Fetch.Deadlines shortStall =
                new Fetch.Deadlines(
                        Duration.ofSeconds(30), Duration.ofSeconds(1), Duration.ofMinutes(15));
        try (TlsServer server =
                TlsServer.start().stall(ARCHIVE_PATH, new byte[] {1, 2, 3}, 100, release)) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            OcxProvisionException e =
                    failure(
                            installer(
                                    options(server),
                                    new TestSmoke(true),
                                    CallerIdentity.current(),
                                    shortStall));
            assertEquals(Kind.NETWORK, e.getKind());
            assertEquals(3, server.requestCount(ARCHIVE_PATH));
            assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), waited);
            assertNothingLeft("0.7.0");
        } finally {
            release.countDown();
        }
    }

    @Test
    void aBodyOverTheArchiveCapIsTooLargeAndLeavesNothing() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0"))
                    .handle(
                            ARCHIVE_PATH,
                            exchange -> {
                                exchange.sendResponseHeaders(200, 0);
                                byte[] chunk = new byte[1 << 20];
                                try (OutputStream out = exchange.getResponseBody()) {
                                    for (long sent = 0; sent <= ARCHIVE_CAP; sent += chunk.length) {
                                        out.write(chunk);
                                    }
                                } catch (IOException stopped) {
                                    // the client stops reading at the cap
                                }
                            });
            OcxProvisionException e = failure(installer(options(server), new TestSmoke(true)));
            assertEquals(Kind.TOO_LARGE, e.getKind());
            assertEquals(1, server.requestCount(ARCHIVE_PATH));
            assertNothingLeft("0.7.0");
        }
    }

    // ---- step 14: the smoke test of the staged binary ---------------------------------------

    @Test
    void aSmokeTestThatRejectsIsIncompatibleWithTheCauseAndLeavesNoEntry() throws IOException {
        IllegalStateException cause = new IllegalStateException("the handshake said no");
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, ARCHIVE)) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            TestSmoke smoke =
                    new TestSmoke(
                            true,
                            Optional.of(
                                    OcxProvisionException.incompatible(
                                            Path.of("ocx"), "the test refuses it", cause)));
            OcxProvisionException e = failure(installer(options(server), smoke));
            assertEquals(Kind.INCOMPATIBLE, e.getKind());
            assertEquals(cause, e.getCause());
            assertEquals(1, smoke.calls.size());
            assertNothingLeft("0.7.0");
        }
    }

    @Test
    void anyOtherFailureOfTheSmokeTestIsIncompatibleWithTheCause() throws IOException {
        IllegalStateException cause = new IllegalStateException("the binary crashed");
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, ARCHIVE)) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            TestSmoke smoke = new TestSmoke(true, Optional.of(cause));
            OcxProvisionException e = failure(installer(options(server), smoke));
            assertEquals(Kind.INCOMPATIBLE, e.getKind());
            assertEquals(cause, e.getCause());
            assertNothingLeft("0.7.0");
        }
    }

    @Test
    void theMinimumVersionReachesTheSmokeTest() throws IOException {
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, ARCHIVE)) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server).withMinVersion("0.6.0"), smoke));
            assertEquals(new Smoke.Requirement("0.7.0", "0.6.0"), smoke.calls.get(0).requirement());
        }
    }

    // ---- steps 3 and 4: target and cache root -----------------------------------------------

    @Test
    void anUnsupportedPlatformIsRefusedBeforeAnyRequest() throws IOException {
        try (TlsServer server = TlsServer.start().body("/dist.json", plainManifest())) {
            ProvisionOptions options = options(server).withPlatform("Plan 9", "mips");
            OcxProvisionException e = failure(installer(options, new TestSmoke(true)));
            assertEquals(Kind.UNSUPPORTED_PLATFORM, e.getKind());
            assertEquals(0, server.requestCount());
            assertEquals(List.of(), tree(cacheRoot()));
        }
    }

    @Test
    void noCacheRootNamesWithCacheDir() {
        try (TlsServer server = TlsServer.start().body("/dist.json", plainManifest())) {
            ProvisionOptions options =
                    ProvisionOptions.defaults()
                            .withCaBundle(TestPki.get().caPem().toString())
                            .withDistUrl(server.url("/dist.json"))
                            .withEnvironment(Map.of());
            OcxProvisionException e = failure(installer(options, new TestSmoke(true)));
            assertEquals(Kind.CACHE, e.getKind());
            assertTrue(String.valueOf(e.getMessage()).contains("withCacheDir"), e.getMessage());
            assertEquals(0, server.requestCount());
        }
    }

    @Test
    void anUnknownIdentityIsACacheFailureBeforeAnyRequest() throws IOException {
        try (TlsServer server = TlsServer.start().body("/dist.json", plainManifest())) {
            OcxProvisionException e =
                    failure(
                            installer(
                                    options(server),
                                    new TestSmoke(true),
                                    CallerIdentity.unknown()));
            assertEquals(Kind.CACHE, e.getKind());
            assertEquals(0, server.requestCount());
            assertEquals(List.of(), tree(cacheRoot()));
        }
    }

    // ---- step 2: the wanted version ---------------------------------------------------------

    /** Runs a download against a manifest with no release and returns the text of the refusal. */
    private String noReleaseMessage(ProvisionOptions options, byte[] manifest) {
        try (TlsServer server = TlsServer.start().body("/dist.json", manifest)) {
            OcxProvisionException e =
                    failure(
                            installer(
                                    options.withDistUrl(server.url("/dist.json")),
                                    new TestSmoke(true)));
            assertEquals(Kind.NO_RELEASE, e.getKind());
            return String.valueOf(e.getMessage());
        }
    }

    private ProvisionOptions bare() {
        return ProvisionOptions.defaults()
                .withCaBundle(TestPki.get().caPem().toString())
                .withCacheDir(cacheRoot())
                .withEnvironment(Map.of());
    }

    private static final byte[] EMPTY = manifest("null");

    @Test
    void theSetterWinsOverTheVariable() {
        ProvisionOptions options =
                bare().withVersion("0.7.1").withEnvironment(Map.of("OCX_INSTALL_VERSION", "0.7.2"));
        assertTrue(noReleaseMessage(options, EMPTY).contains("version 0.7.1 "));
    }

    @Test
    void theVariableWinsOverTheChannel() {
        ProvisionOptions options =
                bare().withChannel(Channel.NEXT)
                        .withEnvironment(Map.of("OCX_INSTALL_VERSION", "0.7.2"));
        assertTrue(noReleaseMessage(options, EMPTY).contains("version 0.7.2 "));
    }

    @Test
    void theChannelFollowsItsPointer() {
        assertTrue(
                noReleaseMessage(bare().withChannel(Channel.NEXT), EMPTY).contains("latest_next"));
        assertTrue(
                noReleaseMessage(bare().withChannel(Channel.STABLE), EMPTY)
                        .contains("no latest release"));
    }

    @Test
    void theSentinelsOfTheVariableAreChannels() {
        ProvisionOptions next =
                bare().withEnvironment(Map.of("OCX_INSTALL_VERSION", "latest-next"));
        assertTrue(noReleaseMessage(next, EMPTY).contains("latest_next"));
        ProvisionOptions stable = bare().withVersion("latest");
        assertTrue(noReleaseMessage(stable, EMPTY).contains("no latest release"));
    }

    @Test
    void theTestedVersionIsTheDefault() {
        assertTrue(
                noReleaseMessage(bare(), EMPTY).contains("version " + Provision.testedOcx() + " "));
    }

    // ---- step 9: reuse ----------------------------------------------------------------------

    @Test
    void anEntryOfTheSameArchiveIsReusedWithNoArchiveRequest() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0")).body(ARCHIVE_PATH, ARCHIVE);
            Path entry = seed("0.7.0", ROW_DIGEST, BINARY);
            TestSmoke smoke = new TestSmoke(true);
            Found found = installer(options(server), smoke).download();
            assertEquals(Source.CACHE, found.getSource());
            assertEquals(entry.resolve(hostTargets().binaryName()), found.getPath());
            assertEquals(1, server.requestCount());
            assertEquals(List.of(new Smoke.Requirement("0.7.0", null)), smoke.cached());
            assertTrue(Files.exists(entry.resolve("source.json")));
        }
    }

    /** Runs a download over an entry that must be moved aside and returns the acceptance it met. */
    private TestSmoke movedAside(
            String archiveDigest, byte[] binaryOnDisk, byte[] binaryRecorded, boolean accepts)
            throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0")).body(ARCHIVE_PATH, ARCHIVE);
            Path entry = seed("0.7.0", archiveDigest, binaryRecorded);
            Files.write(entry.resolve(hostTargets().binaryName()), binaryOnDisk);
            TestSmoke smoke = new TestSmoke(accepts);
            pastStep9(installer(options(server), smoke));
            assertFalse(Files.exists(entry), "the unusable entry was moved aside");
            assertEquals(List.of(), listTrash());
            assertEquals(1, server.requestCount(ARCHIVE_PATH), "the archive replaces the entry");
            assertEquals(List.of(), stagingLeft());
            return smoke;
        }
    }

    private List<String> listTrash() throws IOException {
        Path v1 = cacheRoot().resolve("ocx-sdk").resolve("v1");
        try (Stream<Path> children = Files.list(v1)) {
            List<String> names = new ArrayList<>();
            children.map(p -> p.getFileName().toString())
                    .filter(n -> n.startsWith("."))
                    .forEach(names::add);
            return names;
        }
    }

    @Test
    void anEntryOfAnotherArchiveIsMovedAsideWithoutRunningIt() throws IOException {
        TestSmoke smoke = movedAside("cd".repeat(32), BINARY, BINARY, true);
        assertEquals(List.of(), smoke.cached());
    }

    @Test
    void aBinaryThatDoesNotHashToItsRecordIsMovedAsideWithoutRunningIt() throws IOException {
        TestSmoke smoke =
                movedAside(ROW_DIGEST, "swapped".getBytes(StandardCharsets.UTF_8), BINARY, true);
        assertEquals(List.of(), smoke.cached());
    }

    @Test
    void anEntryTheAcceptanceRefusesIsMovedAside() throws IOException {
        TestSmoke smoke = movedAside(ROW_DIGEST, BINARY, BINARY, false);
        assertEquals(1, smoke.cached().size());
    }

    @Test
    void anEntryWithNoSourceRecordIsMovedAside() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0")).body(ARCHIVE_PATH, ARCHIVE);
            Path entry = seed("0.7.0", ROW_DIGEST, BINARY);
            Files.delete(entry.resolve("source.json"));
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server), smoke));
            assertFalse(Files.exists(entry));
            assertEquals(List.of(), smoke.cached());
        }
    }

    @Test
    void aForcedInstallSkipsTheReuseAndMovesTheEntryAsideAtThePlacement() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0")).body(ARCHIVE_PATH, ARCHIVE);
            Path entry = seed("0.7.0", ROW_DIGEST, BINARY);
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server).withForce(true), smoke));
            assertFalse(Files.exists(entry), "the placement moved the old entry aside first");
            assertEquals(List.of(), smoke.cached());
        }
    }

    @Test
    void aMirrorDoesNotChangeTheEntryThatIsReused() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            seed("0.7.0", ROW_DIGEST, BINARY);
            ProvisionOptions mirrored = options(server).withMirrorUrl(server.url("/mirror/"));
            assertEquals(
                    Source.CACHE, installer(mirrored, new TestSmoke(true)).download().getSource());
            assertEquals(1, server.requestCount());
        }
    }

    // ---- step 5: the sweep ------------------------------------------------------------------

    private Path staleStaging() throws IOException {
        Cache.openForWrite(cacheRoot(), CallerIdentity.current());
        Path stale = cacheRoot().resolve("ocx-sdk").resolve("v1").resolve(".tmp-" + "0".repeat(16));
        Files.createDirectory(stale);
        Files.setLastModifiedTime(stale, FileTime.from(Instant.now().minus(Duration.ofHours(2))));
        return stale;
    }

    @Test
    void aStaleStagingDirectoryIsSweptBeforeTheManifestIsFetched() throws IOException {
        try (TlsServer server = TlsServer.start().status("/dist.json", 404)) {
            Path stale = staleStaging();
            Path fresh = stale.resolveSibling(".tmp-" + "1".repeat(16));
            Files.createDirectory(fresh);
            assertEquals(
                    Kind.HTTP, failure(installer(options(server), new TestSmoke(true))).getKind());
            assertFalse(Files.exists(stale));
            assertTrue(
                    Files.exists(fresh),
                    "a recent staging directory may belong to a running install");
        }
    }

    @Test
    void ensureSweepsATrustedCacheAndIgnoresAMissingOne() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            Installer none = installer(options(server), new TestSmoke(true));
            none.sweepIfTrusted();
            assertEquals(List.of(), tree(cacheRoot()), "a missing cache is not created");
            Path stale = staleStaging();
            none.sweepIfTrusted();
            assertFalse(Files.exists(stale));
            assertEquals(0, server.requestCount());
        }
    }

    @Test
    void aSweepNeverRunsForAnUnknownIdentity() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            Path stale = staleStaging();
            installer(options(server), new TestSmoke(true), CallerIdentity.unknown())
                    .sweepIfTrusted();
            assertTrue(Files.exists(stale));
        }
    }
}
