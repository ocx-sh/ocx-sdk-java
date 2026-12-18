package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;
import sh.ocx.sdk.provision.support.TestPki;
import sh.ocx.sdk.provision.support.TlsServer;

/**
 * C-215, C-216, C-217, C-221: the download pipeline up to the reuse check (design 6 steps 1 to 9) against a local https
 * server. No test starts a binary: a {@link Smoke} subclass stands in for the acceptance. The timeout is a hang guard.
 */
@Timeout(60)
class ProvisionNetTest {
    private static final String ARCHIVE_PATH = "/a/ocx.tar.gz";
    private static final String ROW_DIGEST = "ab".repeat(32);
    private static final byte[] BINARY = "a binary of the cache".getBytes(StandardCharsets.UTF_8);

    private final List<Duration> waited = new CopyOnWriteArrayList<>();

    @TempDir Path temp;

    /** The acceptance of a test: it counts its calls, remembers the requirement and accepts or refuses. */
    private static final class TestSmoke extends Smoke {
        private final boolean accepts;
        private final List<Smoke.Requirement> requirements = new CopyOnWriteArrayList<>();

        TestSmoke(boolean accepts) {
            this.accepts = accepts;
        }

        @Override
        Found accept(Path binary, Smoke.Requirement requirement, Source source) {
            requirements.add(requirement);
            if (!accepts) {
                throw OcxProvisionException.incompatible(binary, "the test refuses it", null);
            }
            return new Found(binary, "0.7.0", source, Ocx.of(binary), null);
        }
    }

    /** The placement seams a test passes when no step under test moves anything. */
    private static final Installer.Moves NO_MOVES =
            new Installer.Moves() {
                @Override
                public void atomicMove(Path source, Path target) {
                    throw new AssertionError("no move is expected before step 15");
                }

                @Override
                public void rename(Path from, Path to) {
                    throw new AssertionError("no rename is expected before step 15");
                }

                @Override
                public void delete(Path path) {
                    throw new AssertionError("no delete is expected before step 15");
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

    private Installer installer(ProvisionOptions options, Smoke smoke, CallerIdentity identity) {
        return new Installer(
                Resolved.of(options),
                smoke,
                NO_MOVES,
                NO_WAITS,
                identity,
                waited::add,
                Fetch.Deadlines.defaults());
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
        return "{\"version\":\""
                + version
                + "\",\"target\":\""
                + hostTargets().host()
                + "\",\"url\":\""
                + url
                + "\",\"sha256\":\""
                + digest
                + "\",\"tag\":\"release\",\"filename\":\"ocx.tar.gz\"}";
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
        return manifest(
                "{\"version\":\"" + version + "\"}",
                row(version, server.url(ARCHIVE_PATH), ROW_DIGEST));
    }

    private static OcxProvisionException failure(Installer installer) {
        return assertThrows(OcxProvisionException.class, installer::download);
    }

    /**
     * A download that was not reused goes on to staging, which a later step of the pipeline fills. This is the one place
     * that knows the stub, so the next step replaces it.
     */
    private static void pastStep9(Installer installer) {
        UnsupportedOperationException stub =
                assertThrows(UnsupportedOperationException.class, installer::download);
        assertEquals("not implemented: P8", stub.getMessage());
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
        try (TlsServer server = TlsServer.start().body(ARCHIVE_PATH, new byte[] {1})) {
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
            server.body("/dist.json", manifestOf(server, "0.7.0"))
                    .body(ARCHIVE_PATH, new byte[] {1});
            Path entry = seed("0.7.0", ROW_DIGEST, BINARY);
            TestSmoke smoke = new TestSmoke(true);
            Found found = installer(options(server), smoke).download();
            assertEquals(Source.CACHE, found.getSource());
            assertEquals(entry.resolve(hostTargets().binaryName()), found.getPath());
            assertEquals(1, server.requestCount());
            assertEquals(List.of(new Smoke.Requirement("0.7.0", null)), smoke.requirements);
            assertTrue(Files.exists(entry.resolve("source.json")));
        }
    }

    /** Runs a download over an entry that must be moved aside and returns the acceptance it met. */
    private TestSmoke movedAside(
            String archiveDigest, byte[] binaryOnDisk, byte[] binaryRecorded, boolean accepts)
            throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0"))
                    .body(ARCHIVE_PATH, new byte[] {1});
            Path entry = seed("0.7.0", archiveDigest, binaryRecorded);
            Files.write(entry.resolve(hostTargets().binaryName()), binaryOnDisk);
            TestSmoke smoke = new TestSmoke(accepts);
            pastStep9(installer(options(server), smoke));
            assertFalse(Files.exists(entry), "the unusable entry was moved aside");
            assertEquals(List.of(), listTrash());
            assertEquals(0, server.requestCount(ARCHIVE_PATH));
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
        assertEquals(List.of(), smoke.requirements);
    }

    @Test
    void aBinaryThatDoesNotHashToItsRecordIsMovedAsideWithoutRunningIt() throws IOException {
        TestSmoke smoke =
                movedAside(ROW_DIGEST, "swapped".getBytes(StandardCharsets.UTF_8), BINARY, true);
        assertEquals(List.of(), smoke.requirements);
    }

    @Test
    void anEntryTheAcceptanceRefusesIsMovedAside() throws IOException {
        TestSmoke smoke = movedAside(ROW_DIGEST, BINARY, BINARY, false);
        assertEquals(1, smoke.requirements.size());
    }

    @Test
    void anEntryWithNoSourceRecordIsMovedAside() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            Path entry = seed("0.7.0", ROW_DIGEST, BINARY);
            Files.delete(entry.resolve("source.json"));
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server), smoke));
            assertFalse(Files.exists(entry));
            assertEquals(List.of(), smoke.requirements);
        }
    }

    @Test
    void aForcedInstallLeavesTheEntryForThePlacement() throws IOException {
        try (TlsServer server = TlsServer.start()) {
            server.body("/dist.json", manifestOf(server, "0.7.0"));
            Path entry = seed("0.7.0", ROW_DIGEST, BINARY);
            TestSmoke smoke = new TestSmoke(true);
            pastStep9(installer(options(server).withForce(true), smoke));
            assertTrue(Files.exists(entry.resolve("source.json")));
            assertEquals(List.of(), smoke.requirements);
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
