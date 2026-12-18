package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;

/**
 * C-219 and C-224: steps 15 to 17 of the download pipeline (placement, a lost race, force, the accept loop, the
 * hand-off) driven through the move and wait seams on every OS. Nothing starts a binary and nothing sleeps. The timeout
 * is a hang guard.
 */
@Timeout(60)
class InstallerPlaceTest {
    private static final String VERSION = "0.7.0";
    private static final byte[] NEW = "the new binary".getBytes(StandardCharsets.UTF_8);
    private static final byte[] OLD = "the old binary".getBytes(StandardCharsets.UTF_8);
    private static final String ROW_DIGEST = "ab".repeat(32);
    private static final Targets LINUX = targets("Linux", "amd64");
    private static final Targets WINDOWS = targets("Windows 11", "amd64");

    @TempDir Path temp;

    /** Holds the file the client of a found binary is built on: the tests place a Linux binary, which Windows refuses. */
    @TempDir static Path standIn;

    private final List<Duration> waited = new ArrayList<>();
    private final List<String> operations = new ArrayList<>();
    private final Deque<IOException> denials = new ArrayDeque<>();
    private final AtomicInteger stagings = new AtomicInteger();
    private Runnable beforeMove = () -> {};

    /** The move seam of a test: it records every operation, fails on demand and otherwise acts on the real files. */
    private final Installer.Moves moves =
            new Installer.Moves() {
                private final Installer.Moves real = Installer.Moves.real();

                @Override
                public void atomicMove(Path source, Path target) throws IOException {
                    operations.add("move " + label(source) + " " + label(target));
                    beforeMove.run();
                    IOException denial = denials.poll();
                    if (denial != null) {
                        throw denial;
                    }
                    real.atomicMove(source, target);
                }

                @Override
                public void rename(Path from, Path to) throws IOException {
                    operations.add("rename " + label(from) + " " + label(to));
                    real.rename(from, to);
                }

                @Override
                public void delete(Path path) throws IOException {
                    operations.add("delete " + label(path));
                    real.delete(path);
                }
            };

    /** The acceptance of a test: the answer of each call comes from {@code answer}. */
    private static final class TestSmoke extends Smoke {
        private final List<Source> calls = new ArrayList<>();
        private final java.util.function.BiPredicate<Source, Integer> accepts;

        TestSmoke(java.util.function.BiPredicate<Source, Integer> accepts) {
            this.accepts = accepts;
        }

        @Override
        Found accept(Path binary, Smoke.Requirement requirement, Source source) {
            calls.add(source);
            assertEquals(new Smoke.Requirement(VERSION, null), requirement);
            if (!accepts.test(source, calls.size())) {
                throw OcxProvisionException.incompatible(binary, "the test refuses it", null);
            }
            return new Found(binary, VERSION, source, Ocx.of(standInBinary()), null);
        }
    }

    private static Path standInBinary() {
        Path file = standIn.resolve("ocx.exe");
        try {
            if (!Files.exists(file)) {
                Files.writeString(file, "stand-in", StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return file;
    }

    private static Targets targets(String osName, String osArch) {
        Targets targets = Targets.of(osName, osArch, path -> false);
        assertNotNull(targets);
        return targets;
    }

    private String label(Path path) {
        Path name = path.getFileName();
        Path parent = path.getParent();
        String parentName =
                parent == null || parent.getFileName() == null
                        ? ""
                        : parent.getFileName().toString();
        String base = name == null ? "" : name.toString();
        return (parentName.startsWith(".tmp-") ? ".tmp-*" : parentName) + "/" + base;
    }

    private Path cacheRoot() {
        return temp.resolve("cache");
    }

    private Path versions() {
        return cacheRoot().resolve("ocx-sdk").resolve("v1");
    }

    private Cache cache() {
        return Cache.openForWrite(cacheRoot(), CallerIdentity.current());
    }

    private static Row row(Targets targets) {
        return new Row(
                VERSION,
                targets.host(),
                "https://example.invalid/ocx.tar.gz",
                ROW_DIGEST,
                "release",
                "ocx.tar.gz");
    }

    private Installer installer(ProvisionOptions options, Smoke smoke) {
        return new Installer(
                Resolved.of(options.withCacheDir(cacheRoot())),
                smoke,
                moves,
                waited::add,
                CallerIdentity.current(),
                delay -> {
                    throw new AssertionError("no transport wait is expected");
                },
                Fetch.Deadlines.defaults());
    }

    private static ProvisionOptions options(Targets targets, boolean force) {
        ProvisionOptions options = ProvisionOptions.defaults().withEnvironment(Map.of());
        options =
                targets == WINDOWS
                        ? options.withPlatform("Windows 11", "amd64")
                        : options.withPlatform("Linux", "amd64");
        return options.withForce(force);
    }

    /** What steps 10 to 14 leave: a staging directory with the binary and its record. */
    private Supplier<Path> staged(Cache cache, Targets targets, byte[] binary) {
        return () -> {
            stagings.incrementAndGet();
            Path staging = cache.newStaging();
            try {
                Files.write(staging.resolve(targets.binaryName()), binary);
                new SourceRecord(ROW_DIGEST, sha256(binary), "https://example.invalid/ocx.tar.gz")
                        .write(staging.resolve("source.json"));
            } catch (IOException e) {
                throw new AssertionError(e);
            }
            return staging;
        };
    }

    /** Seeds an entry the way a finished install leaves it; {@code archive} is the digest its record names. */
    private Path seed(Cache cache, Targets targets, byte[] binary, String archive)
            throws IOException {
        Path entry = cache.createVersionDir(VERSION).resolve(targets.cacheTarget());
        assertEquals(null, Trusted.createOwned(entry, CallerIdentity.current()));
        Files.write(entry.resolve(targets.binaryName()), binary);
        new SourceRecord(archive, sha256(binary), "https://example.invalid/ocx.tar.gz")
                .write(entry.resolve("source.json"));
        return entry;
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static Path entryOf(Cache cache, Targets targets) {
        return cache.entry(VERSION, targets.cacheTarget());
    }

    private List<String> leftovers() throws IOException {
        try (Stream<Path> children = Files.list(versions())) {
            return children.map(p -> p.getFileName().toString())
                    .filter(n -> n.startsWith(".tmp-") || n.startsWith(".trash-"))
                    .sorted()
                    .toList();
        }
    }

    private static String content(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    private static String message(Exception e) {
        return String.valueOf(e.getMessage());
    }

    private static AccessDeniedException denied(String name) {
        return new AccessDeniedException(name);
    }

    // ---- step 15: place ---------------------------------------------------------------------

    @Test
    void placesTheStagedDirectoryAsTheEntry() throws IOException {
        Cache cache = cache();
        TestSmoke smoke = new TestSmoke((source, call) -> true);
        Found found =
                installer(options(LINUX, false), smoke)
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        Path entry = entryOf(cache, LINUX);
        assertEquals("the new binary", content(entry.resolve(LINUX.binaryName())));
        assertTrue(Files.isRegularFile(entry.resolve("source.json")));
        assertEquals(Source.DOWNLOAD, found.getSource());
        assertEquals(entry.resolve(LINUX.binaryName()), found.getPath());
        assertEquals(List.of(Source.DOWNLOAD), smoke.calls, "step 16 accepted the placed binary");
        assertEquals(List.of(), leftovers(), "no staging directory is left");
        assertEquals(List.of(), waited);
    }

    @Test
    void accessDeniedTwiceThenSuccessPlacesTheEntry() throws IOException {
        Cache cache = cache();
        denials.add(denied("scanner 1"));
        denials.add(denied("scanner 2"));
        Found found =
                installer(options(LINUX, false), new TestSmoke((source, call) -> true))
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        assertEquals(Source.DOWNLOAD, found.getSource());
        assertEquals("the new binary", content(entryOf(cache, LINUX).resolve("ocx")));
        assertEquals(List.of(Duration.ofMillis(50), Duration.ofMillis(100)), waited);
        assertEquals(3, operations.stream().filter(o -> o.startsWith("move")).count());
        assertEquals(List.of(), leftovers());
    }

    @Test
    void tenAccessDeniedInARowIsCacheWithTheLastAsCause() throws IOException {
        Cache cache = cache();
        for (int i = 1; i <= 10; i++) {
            denials.add(denied("scanner " + i));
        }
        denials.add(denied("an eleventh would be a bug"));
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                installer(options(LINUX, false), new TestSmoke((s, c) -> true))
                                        .placeAndAccept(
                                                cache,
                                                row(LINUX),
                                                LINUX,
                                                staged(cache, LINUX, NEW)));
        assertEquals(Kind.CACHE, e.getKind());
        assertTrue(e.getCause() instanceof AccessDeniedException);
        assertEquals("scanner 10", ((AccessDeniedException) e.getCause()).getFile());
        assertTrue(message(e).contains("antivirus"), message(e));
        assertTrue(message(e).contains("cache root"), message(e));
        assertEquals(10, operations.stream().filter(o -> o.startsWith("move")).count());
        assertEquals(1, denials.size(), "the eleventh denial was never asked for");
        assertEquals(List.of(), leftovers(), "the staging directory is removed on a failure");
        assertFalse(Files.exists(entryOf(cache, LINUX)));
    }

    @Test
    void theWaitsDoubleFromFiftyMillisecondsToAOneSecondCap() {
        Cache cache = cache();
        for (int i = 1; i <= 10; i++) {
            denials.add(denied("scanner " + i));
        }
        assertThrows(
                OcxProvisionException.class,
                () ->
                        installer(options(LINUX, false), new TestSmoke((s, c) -> true))
                                .placeAndAccept(
                                        cache, row(LINUX), LINUX, staged(cache, LINUX, NEW)));
        assertEquals(
                List.of(50L, 100L, 200L, 400L, 800L, 1000L, 1000L, 1000L, 1000L),
                waited.stream().map(Duration::toMillis).toList(),
                "ten attempts wait nine times");
    }

    @Test
    void aFailureThatIsNotAccessDeniedIsCacheAtOnce() throws IOException {
        Cache cache = cache();
        IOException disk = new IOException("disk full");
        denials.add(disk);
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                installer(options(LINUX, false), new TestSmoke((s, c) -> true))
                                        .placeAndAccept(
                                                cache,
                                                row(LINUX),
                                                LINUX,
                                                staged(cache, LINUX, NEW)));
        assertEquals(Kind.CACHE, e.getKind());
        assertSame(disk, e.getCause());
        assertEquals(List.of(), waited, "only access denied is waited out");
        assertEquals(List.of(), leftovers());
    }

    // ---- step 15: a lost race ---------------------------------------------------------------

    @Test
    void aLostRaceAdoptsAWinnerThatPassesTheChecksOfStepNine() throws IOException {
        Cache cache = cache();
        seed(cache, LINUX, OLD, ROW_DIGEST);
        TestSmoke smoke = new TestSmoke((source, call) -> source == Source.CACHE);
        Found found =
                installer(options(LINUX, false), smoke)
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        assertEquals(Source.CACHE, found.getSource());
        assertEquals("the old binary", content(entryOf(cache, LINUX).resolve("ocx")));
        assertEquals(List.of(Source.CACHE), smoke.calls);
        assertEquals(1, stagings.get());
        assertEquals(List.of(), leftovers());
    }

    @Test
    void aLostRaceAgainstAnUnusableWinnerMovesItAsideAndPlacesOnce() throws IOException {
        Cache cache = cache();
        seed(cache, LINUX, OLD, "cd".repeat(32));
        Found found =
                installer(options(LINUX, false), new TestSmoke((source, call) -> true))
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        assertEquals(Source.DOWNLOAD, found.getSource());
        assertEquals("the new binary", content(entryOf(cache, LINUX).resolve("ocx")));
        assertEquals(2, operations.stream().filter(o -> o.startsWith("move")).count());
        assertEquals(List.of(), leftovers(), "the loser's entry is deleted");
    }

    @Test
    void aSecondLossIsCache() throws IOException {
        Cache cache = cache();
        Path entry = entryOf(cache, LINUX);
        beforeMove =
                () -> {
                    try {
                        // another installer wins every time, with an entry that fails step 9
                        Files.createDirectories(entry);
                        Files.writeString(entry.resolve("ocx"), "foreign");
                    } catch (IOException e) {
                        throw new AssertionError(e);
                    }
                };
        denials.add(new IOException("exists 1"));
        denials.add(new IOException("exists 2"));
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                installer(options(LINUX, false), new TestSmoke((s, c) -> true))
                                        .placeAndAccept(
                                                cache,
                                                row(LINUX),
                                                LINUX,
                                                staged(cache, LINUX, NEW)));
        assertEquals(Kind.CACHE, e.getKind());
        assertEquals(2, operations.stream().filter(o -> o.startsWith("move")).count());
        assertEquals(List.of(), leftovers());
    }

    // ---- step 15: force ---------------------------------------------------------------------

    @Test
    void forceMovesAnExistingEntryAsideBeforeTheMove() throws IOException {
        Cache cache = cache();
        Path entry = seed(cache, LINUX, OLD, ROW_DIGEST);
        TestSmoke smoke = new TestSmoke((source, call) -> true);
        Found found =
                installer(options(LINUX, true), smoke)
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        assertEquals(Source.DOWNLOAD, found.getSource());
        assertEquals("the new binary", content(entry.resolve("ocx")));
        assertEquals(List.of(Source.DOWNLOAD), smoke.calls, "a forced install never adopts");
        assertEquals(1, operations.size(), operations.toString());
        assertEquals(List.of(), leftovers());
    }

    @Test
    void onWindowsForceReplacesTheFilesInPlaceInOrder() throws IOException {
        Cache cache = cache();
        Path entry = seed(cache, WINDOWS, OLD, ROW_DIGEST);
        Found found =
                installer(options(WINDOWS, true), new TestSmoke((source, call) -> true))
                        .placeAndAccept(cache, row(WINDOWS), WINDOWS, staged(cache, WINDOWS, NEW));
        assertEquals(4, operations.size(), operations.toString());
        assertEquals("delete " + WINDOWS.cacheTarget() + "/source.json", operations.get(0));
        assertTrue(
                operations
                        .get(1)
                        .matches(
                                "rename "
                                        + WINDOWS.cacheTarget()
                                        + "/ocx\\.exe "
                                        + WINDOWS.cacheTarget()
                                        + "/\\.trash-[0-9a-f]{16}-ocx\\.exe"),
                operations.get(1));
        assertEquals(
                "move .tmp-*/ocx.exe " + WINDOWS.cacheTarget() + "/ocx.exe", operations.get(2));
        assertEquals(
                "move .tmp-*/source.json " + WINDOWS.cacheTarget() + "/source.json",
                operations.get(3),
                "the record is written last");
        assertEquals("the new binary", content(entry.resolve("ocx.exe")));
        try (Stream<Path> files = Files.list(entry)) {
            List<Path> trash =
                    files.filter(p -> p.getFileName().toString().startsWith(".trash-")).toList();
            assertEquals(1, trash.size());
            assertEquals("the old binary", content(trash.get(0)));
        }
        assertEquals(Source.DOWNLOAD, found.getSource());
        assertEquals(List.of(), leftovers(), "the emptied staging directory is removed");
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "the test plants a symbolic link, which needs a privilege on Windows")
    void onWindowsForceNeverWritesThroughALinkedEntry() throws IOException {
        Cache cache = cache();
        Path outside = Files.createDirectory(temp.resolve("outside"));
        Path outsideBinary = Files.write(outside.resolve("ocx.exe"), OLD);
        Path outsideRecord = Files.write(outside.resolve("source.json"), OLD);
        Path entry = cache.createVersionDir(VERSION).resolve(WINDOWS.cacheTarget());
        Files.createSymbolicLink(entry, outside);
        Found found =
                installer(options(WINDOWS, true), new TestSmoke((source, call) -> true))
                        .placeAndAccept(cache, row(WINDOWS), WINDOWS, staged(cache, WINDOWS, NEW));
        assertEquals(Source.DOWNLOAD, found.getSource());
        assertEquals("the old binary", content(outsideBinary));
        assertEquals("the old binary", content(outsideRecord));
        assertEquals(List.of(), operations.stream().filter(o -> !o.startsWith("move")).toList());
        assertFalse(Files.isSymbolicLink(entry), "the link was moved aside, not followed");
        assertEquals("the new binary", content(entry.resolve("ocx.exe")));
        assertEquals(List.of(), leftovers());
    }

    // ---- step 16: accept --------------------------------------------------------------------

    @Test
    void theAcceptLoopRunsAtMostThreeRoundsAndNeverForcesAgain() throws IOException {
        Cache cache = cache();
        seed(cache, WINDOWS, OLD, ROW_DIGEST);
        TestSmoke smoke = new TestSmoke((source, call) -> false);
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                installer(options(WINDOWS, true), smoke)
                                        .placeAndAccept(
                                                cache,
                                                row(WINDOWS),
                                                WINDOWS,
                                                staged(cache, WINDOWS, NEW)));
        assertEquals(Kind.CACHE, e.getKind());
        assertTrue(message(e).contains("kept changing"), message(e));
        assertEquals(3, stagings.get(), "three rounds, each with its own staging directory");
        assertEquals(
                1,
                operations.stream().filter(o -> o.startsWith("delete")).count(),
                "only the first round forced: " + operations);
        assertEquals(List.of(), leftovers());
        assertFalse(Files.exists(entryOf(cache, WINDOWS)));
    }

    @Test
    void anEntryAnotherForcingInstallerReplacedIsAdopted() throws IOException {
        Cache cache = cache();
        TestSmoke smoke = new TestSmoke((source, call) -> source == Source.CACHE);
        Found found =
                installer(options(LINUX, false), smoke)
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        assertEquals(Source.CACHE, found.getSource());
        assertEquals(List.of(Source.DOWNLOAD, Source.CACHE), smoke.calls);
        assertEquals(1, stagings.get());
        assertEquals(List.of(), leftovers());
    }

    @Test
    void anEntryNoLongerUsableIsInstalledAgainInTheNextRound() throws IOException {
        Cache cache = cache();
        TestSmoke smoke = new TestSmoke((source, call) -> call > 2);
        Found found =
                installer(options(LINUX, false), smoke)
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        assertEquals(Source.DOWNLOAD, found.getSource());
        assertEquals(List.of(Source.DOWNLOAD, Source.CACHE, Source.DOWNLOAD), smoke.calls);
        assertEquals(2, stagings.get());
        assertEquals(List.of(), leftovers());
    }

    // ---- step 17: hand-off ------------------------------------------------------------------

    @Test
    void foundCarriesTheCaBundleUnlessTheSnapshotNamesTheVariable() {
        Cache cache = cache();
        Path bundle = temp.resolve("ca.pem");
        ProvisionOptions withBundle = options(LINUX, false).withCaBundle(bundle.toString());
        Found carried =
                installer(withBundle, new TestSmoke((s, c) -> true))
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        assertTrue(
                carried.toOcx().toString().contains("OCX_EXTRA_CA_CERTS=" + bundle),
                carried.toOcx().toString());
        Cache other = Cache.openForWrite(temp.resolve("other"), CallerIdentity.current());
        ProvisionOptions named =
                withBundle.withEnvironment(Map.of("OCX_EXTRA_CA_CERTS", "/mine.pem"));
        Found left =
                new Installer(
                                Resolved.of(named.withCacheDir(temp.resolve("other"))),
                                new TestSmoke((s, c) -> true),
                                moves,
                                waited::add)
                        .placeAndAccept(other, row(LINUX), LINUX, staged(other, LINUX, NEW));
        assertFalse(
                left.toOcx().toString().contains("OCX_EXTRA_CA_CERTS"), left.toOcx().toString());
    }

    @Test
    void aWinnerCarriesTheCaBundleToo() throws IOException {
        Cache cache = cache();
        seed(cache, LINUX, OLD, ROW_DIGEST);
        Path bundle = temp.resolve("ca.pem");
        Found found =
                installer(
                                options(LINUX, false).withCaBundle(bundle.toString()),
                                new TestSmoke((source, call) -> source == Source.CACHE))
                        .placeAndAccept(cache, row(LINUX), LINUX, staged(cache, LINUX, NEW));
        assertEquals(Source.CACHE, found.getSource());
        assertTrue(found.toOcx().toString().contains("OCX_EXTRA_CA_CERTS=" + bundle));
    }

    @Test
    void theRealSeamsActOnTheFileSystem() throws IOException, InterruptedException {
        Installer.Moves real = Installer.Moves.real();
        Path from = Files.writeString(temp.resolve("a"), "x");
        Path to = temp.resolve("b");
        real.rename(from, to);
        assertTrue(Files.exists(to));
        real.delete(to);
        real.delete(to);
        assertFalse(Files.exists(to), "deleting a missing file is no error");
        Installer.Waits.real().sleep(Duration.ZERO);
    }
}
