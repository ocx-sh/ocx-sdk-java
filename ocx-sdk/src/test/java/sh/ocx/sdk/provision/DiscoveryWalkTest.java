package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.provision.support.Binaries;

/** C-211, C-213, S-256: the order, the PATH and cache walks of discovery, with an acceptance that starts no process. */
@Timeout(60)
@DisabledOnOs(
        value = OS.WINDOWS,
        disabledReason = "the cache is built with POSIX modes; verify-deep covers Windows")
class DiscoveryWalkTest {
    @TempDir Path rawTemp;

    /** The real path of the temp directory: macOS keeps it under a link, and the cache reports real paths. */
    Path temp;

    @BeforeEach
    void realTemp() throws IOException {
        temp = rawTemp.toRealPath();
    }

    private final List<Path> tried = new ArrayList<>();

    /** Accepts a candidate whose directory name starts with "good"; rejects every other, and records each. */
    private Smoke smoke(Predicate<Path> accepts) {
        return new Smoke() {
            @Override
            Found accept(Path binary, Requirement requirement, Source source) {
                tried.add(binary);
                if (!accepts.test(binary)) {
                    throw OcxProvisionException.incompatible(binary, "refused by the test", null);
                }
                return new Found(binary, "0.7.0", source, Ocx.of(binary), null);
            }
        };
    }

    private static Path dir(Path file) {
        return java.util.Objects.requireNonNull(file.getParent());
    }

    private Smoke goodOnly() {
        return smoke(p ->
                java.util.Objects.requireNonNull(dir(p).getFileName())
                        .toString()
                        .startsWith("good"));
    }

    /** Creates {@code <temp>/<name>/ocx} holding the stand-in bytes, executable. */
    private Path bin(String name) throws IOException {
        Path dir = Files.createDirectories(temp.resolve(name));
        Path file = dir.resolve("ocx");
        Files.write(file, Binaries.standIn());
        assertTrue(file.toFile().setExecutable(true));
        return file;
    }

    private static Resolved resolved(
            String os, @Nullable Path binary, @Nullable Path cache, Map<String, String> variables) {
        ProvisionOptions options =
                ProvisionOptions.defaults().withPlatform(os, "amd64").withEnvironment(variables);
        if (binary != null) {
            options = options.withBinary(binary);
        }
        if (cache != null) {
            options = options.withCacheDir(cache);
        }
        return Resolved.of(options);
    }

    private Resolved linux(
            @Nullable Path binary,
            @Nullable String pin,
            @Nullable String path,
            @Nullable Path cache) {
        Map<String, String> variables = new HashMap<>();
        if (pin != null) {
            variables.put("OCX_BINARY_PIN", pin);
        }
        if (path != null) {
            variables.put("PATH", path);
        }
        return resolved("Linux", binary, cache, variables);
    }

    private Path cacheEntry(Path root, String version) throws IOException {
        // the same platform the walk resolves with, so the entry is found on every host
        Targets targets =
                java.util.Objects.requireNonNull(
                        Targets.host(ProvisionOptions.defaults().withPlatform("Linux", "amd64")));
        Path dir = root;
        for (String part : new String[] {"ocx-sdk", "v1", version, targets.cacheTarget()}) {
            dir = dir.resolve(part);
            Files.createDirectories(dir);
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
        }
        Path file = dir.resolve(targets.binaryName());
        Files.write(file, Binaries.standIn());
        file.toFile().setExecutable(true);
        return file;
    }

    private Path cacheRoot() throws IOException {
        Path root = Files.createDirectories(temp.resolve("cache"));
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
        return root;
    }

    @Test
    void explicitBinaryBeatsPinPathAndCache() throws IOException {
        Path explicit = bin("good-explicit");
        Path pin = bin("good-pin");
        Found found =
                Discovery.discover(
                        linux(explicit, pin.toString(), dir(bin("good-path")).toString(), null),
                        goodOnly());
        assertEquals(Source.EXPLICIT, found.getSource());
        assertEquals(List.of(explicit), tried);
    }

    @Test
    void pinBeatsPathAndCache() throws IOException {
        Path pin = bin("good-pin");
        Found found =
                Discovery.discover(
                        linux(null, pin.toString(), dir(bin("good-path")).toString(), null),
                        goodOnly());
        assertEquals(Source.PIN, found.getSource());
        assertEquals(List.of(pin), tried);
    }

    @Test
    void pathBeatsCache() throws IOException {
        Path root = cacheRoot();
        cacheEntry(root, "0.7.0");
        Path onPath = bin("good-path");
        Found found =
                Discovery.discover(
                        linux(null, null, dir(onPath).toString(), root), smoke(p -> true));
        assertEquals(Source.PATH, found.getSource());
        assertEquals(List.of(onPath), tried);
    }

    @Test
    void cacheIsWalkedNewestVersionFirst() throws IOException {
        Path root = cacheRoot();
        Path older = cacheEntry(root, "0.6.9");
        Path newest = cacheEntry(root, "0.10.0");
        Path middle = cacheEntry(root, "0.7.0");
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () -> Discovery.discover(linux(null, null, null, root), smoke(p -> false)));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, failure.getKind());
        assertEquals(List.of(newest, middle, older), tried);
    }

    @Test
    void cacheAcceptedWhenNothingElseIs() throws IOException {
        Path root = cacheRoot();
        Path entry = cacheEntry(root, "0.7.0");
        Found found = Discovery.discover(linux(null, null, null, root), smoke(p -> true));
        assertEquals(Source.CACHE, found.getSource());
        assertEquals(entry, found.getPath());
    }

    @Test
    void untrustedCacheIsSkippedSilently() throws IOException {
        Path root = cacheRoot();
        cacheEntry(root, "0.7.0");
        Files.setPosixFilePermissions(
                root.resolve("ocx-sdk"), PosixFilePermissions.fromString("rwxrwxrwx"));
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () -> Discovery.discover(linux(null, null, null, root), smoke(p -> true)));
        assertEquals(List.of(), failure.getRejected());
        assertEquals(List.of(), tried);
    }

    /** A smoke that makes {@code ocx-sdk} writable for everyone while it runs the first candidate. */
    private Smoke loosening(Path root, boolean accepts) {
        return new Smoke() {
            @Override
            Found accept(Path binary, Requirement requirement, Source source) {
                tried.add(binary);
                try {
                    Files.setPosixFilePermissions(
                            root.resolve("ocx-sdk"), PosixFilePermissions.fromString("rwxrwxrwx"));
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                if (!accepts) {
                    throw OcxProvisionException.incompatible(binary, "refused by the test", null);
                }
                return new Found(binary, "0.7.0", source, Ocx.of(binary), null);
            }
        };
    }

    @Test
    void aCacheThatChangesDuringTheWalkIsNotTriedAgain() throws IOException {
        Path root = cacheRoot();
        Path older = cacheEntry(root, "0.6.9");
        Path newest = cacheEntry(root, "0.7.0");
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                Discovery.discover(
                                        linux(null, null, null, root), loosening(root, false)));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, failure.getKind());
        assertEquals(List.of(newest), tried, "the second entry is never run");
        assertEquals(2, failure.getRejected().size());
        Rejection stopped = failure.getRejected().get(1);
        assertEquals(older, stopped.getPath());
        assertTrue(
                stopped.getReason().contains("the cache changed while it was in use"),
                stopped.getReason());
    }

    @Test
    void aCacheEntryIsNotReturnedWhenTheCacheChangedWhileItRan() throws IOException {
        Path root = cacheRoot();
        Path entry = cacheEntry(root, "0.7.0");
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                Discovery.discover(
                                        linux(null, null, null, root), loosening(root, true)));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, failure.getKind());
        assertEquals(1, failure.getRejected().size());
        Rejection stopped = failure.getRejected().get(0);
        assertEquals(entry, stopped.getPath());
        assertTrue(
                stopped.getReason().contains("the cache changed while it was in use"),
                stopped.getReason());
    }

    @Test
    void rejectedExplicitBinaryEndsDiscoveryAndPathIsNeverTried() throws IOException {
        Path explicit = bin("bad-explicit");
        Path onPath = bin("good-path");
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                Discovery.discover(
                                        linux(explicit, null, dir(onPath).toString(), null),
                                        goodOnly()));
        assertEquals(OcxProvisionException.Kind.PIN_REJECTED, failure.getKind());
        assertEquals(List.of(explicit), tried);
    }

    @Test
    void rejectedPinEndsDiscoveryAndPathIsNeverTried() throws IOException {
        Path pin = bin("bad-pin");
        Path onPath = bin("good-path");
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                Discovery.discover(
                                        linux(null, pin.toString(), dir(onPath).toString(), null),
                                        goodOnly()));
        assertEquals(OcxProvisionException.Kind.PIN_REJECTED, failure.getKind());
        assertEquals(List.of(pin), tried);
    }

    @Test
    void pathTakesTheFirstAbsoluteEntryWithTheBinary() throws IOException {
        Path first = bin("good-first");
        Path second = bin("good-second");
        Files.createDirectories(temp.resolve("empty"));
        String path =
                String.join(
                        ":",
                        temp.resolve("empty").toString(),
                        dir(first).toString(),
                        dir(second).toString());
        Found found = Discovery.discover(linux(null, null, path, null), goodOnly());
        assertEquals(first, found.getPath());
        assertEquals(List.of(first), tried);
    }

    @Test
    void pathSkipsRelativeAndEmptyEntries() throws IOException {
        Path onPath = bin("good-path");
        // a relative entry that would resolve to a binary from the working directory
        String relative =
                Path.of(System.getProperty("user.dir")).relativize(dir(onPath)).toString();
        String path = ":" + relative + "::.:" + dir(onPath);
        Found found = Discovery.discover(linux(null, null, path, null), goodOnly());
        assertEquals(onPath, found.getPath());
        assertEquals(List.of(onPath), tried);
    }

    @Test
    void pathNeedsAnExecutableRegularFile() throws IOException {
        Path notExecutable = bin("bad-mode");
        assertTrue(notExecutable.toFile().setExecutable(false));
        Files.createDirectories(temp.resolve("dirs").resolve("ocx"));
        Path good = bin("good-path");
        String path =
                String.join(
                        ":",
                        dir(notExecutable).toString(),
                        temp.resolve("dirs").toString(),
                        dir(good).toString());
        Found found = Discovery.discover(linux(null, null, path, null), smoke(p -> true));
        assertEquals(good, found.getPath());
        assertEquals(List.of(good), tried);
    }

    @Test
    void rejectedPathCandidateIsRecordedAndDiscoveryGoesOn() throws IOException {
        Path bad = bin("bad-path");
        Path good = bin("good-path");
        String path = dir(bad) + ":" + dir(good);
        Found found = Discovery.discover(linux(null, null, path, null), goodOnly());
        assertEquals(good, found.getPath());
        assertEquals(List.of(bad, good), tried);
    }

    @Test
    void notFoundListsOneRejectionPerCandidateInOrder() throws IOException {
        Path root = cacheRoot();
        Path cached = cacheEntry(root, "0.7.0");
        Path one = bin("bad-one");
        Path two = bin("bad-two");
        String path = dir(one) + ":" + dir(two);
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () -> Discovery.discover(linux(null, null, path, root), goodOnly()));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, failure.getKind());
        List<Path> paths =
                failure.getRejected().stream().map(Rejection::getPath).collect(Collectors.toList());
        assertEquals(List.of(one, two, cached), paths);
        assertEquals(paths, tried);
    }

    @Test
    void notFoundWithNothingToTryHasNoRejections() {
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () -> Discovery.discover(linux(null, null, null, null), goodOnly()));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, failure.getKind());
        assertEquals(List.of(), failure.getRejected());
    }

    @Test
    void windowsPathAcceptsOnlyExeIgnoringCaseAndReadsPathAnyCase() throws IOException {
        Path batch = Files.createDirectories(temp.resolve("batch"));
        Files.writeString(batch.resolve("ocx.cmd"), "x");
        Files.writeString(batch.resolve("ocx.bat"), "x");
        Files.writeString(batch.resolve("ocx"), "x");
        Path exe = Files.createDirectories(temp.resolve("good-exe")).resolve("OCX.EXE");
        Files.write(exe, Binaries.standIn());
        Resolved resolved =
                resolved("Windows 11", null, null, Map.of("Path", batch + ";" + dir(exe)));
        Found found = Discovery.discover(resolved, smoke(p -> true));
        assertEquals(exe, found.getPath());
        assertEquals(List.of(exe), tried);
    }

    @Test
    void windowsWithOnlyBatchFilesFindsNothing() throws IOException {
        Path batch = Files.createDirectories(temp.resolve("batch"));
        Files.writeString(batch.resolve("ocx.cmd"), "x");
        Resolved resolved = resolved("Windows 11", null, null, Map.of("PATH", batch.toString()));
        assertThrows(
                OcxProvisionException.class, () -> Discovery.discover(resolved, smoke(p -> true)));
        assertEquals(List.of(), tried);
    }

    @Test
    void discoveryChangesNothingOnDisk() throws IOException {
        Path root = cacheRoot();
        cacheEntry(root, "0.7.0");
        Path bad = bin("bad-path");
        Resolved resolved = linux(null, null, dir(bad).toString(), root);
        List<String> before = snapshot();
        assertTrue(before.size() > 5, "the scan saw the fixture tree");
        assertThrows(OcxProvisionException.class, () -> Discovery.discover(resolved, goodOnly()));
        assertEquals(before, snapshot());
        assertEquals(2, tried.size());
    }

    @Test
    void noStateSurvivesBetweenCalls() throws IOException {
        Path good = bin("good-path");
        Path bad = bin("bad-path");
        Found first = Discovery.discover(linux(null, null, dir(good).toString(), null), goodOnly());
        assertEquals(good, first.getPath());
        assertThrows(
                OcxProvisionException.class,
                () -> Discovery.discover(linux(null, null, dir(bad).toString(), null), goodOnly()));
        Found third = Discovery.discover(linux(null, null, dir(good).toString(), null), goodOnly());
        assertNotEquals(null, third);
        assertFalse(tried.isEmpty());
    }

    private List<String> snapshot() throws IOException {
        try (Stream<Path> walk = Files.walk(temp)) {
            return walk.sorted()
                    .map(p -> {
                        try {
                            return temp.relativize(p)
                                    + "|"
                                    + Files.size(p)
                                    + "|"
                                    + Files.getLastModifiedTime(p);
                        } catch (IOException e) {
                            throw new java.io.UncheckedIOException(e);
                        }
                    })
                    .collect(Collectors.toList());
        }
    }
}
