package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxSpawnException;
import sh.ocx.sdk.OcxUnsupportedException;
import sh.ocx.sdk.provision.support.Binaries;
import sh.ocx.sdk.provision.support.TlsServer;

/**
 * C-211, C-212, C-213, S-215 to S-218, S-261: discovery against the real bindings. The accepted binary is the tested
 * {@code ocx}; the refused one is an older release whose handshake the contract check turns away.
 */
@Tag("provision")
@DisabledOnOs(
        value = OS.WINDOWS,
        disabledReason = "the cache is built with POSIX modes; verify-deep covers Windows")
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class DiscoveryTest {
    @TempDir Path rawTemp;

    /** The real path of the temp directory: macOS keeps it under a link, and the cache reports real paths. */
    Path temp;

    @BeforeEach
    void realTemp() throws IOException {
        temp = rawTemp.toRealPath();
    }

    private static ProvisionOptions options(
            Map<String, String> environment, Path cacheRoot, @Nullable Path explicit) {
        ProvisionOptions options =
                ProvisionOptions.defaults().withEnvironment(environment).withCacheDir(cacheRoot);
        return explicit == null ? options : options.withBinary(explicit);
    }

    private ProvisionOptions options(Map<String, String> environment) {
        return options(environment, temp.resolve("no-cache"), null);
    }

    private static Map<String, String> env(@Nullable String pin, @Nullable Path pathDirectory) {
        Map<String, String> variables = new HashMap<>();
        if (pin != null) {
            variables.put("OCX_BINARY_PIN", pin);
        }
        if (pathDirectory != null) {
            variables.put("PATH", pathDirectory.toString());
        }
        return variables;
    }

    private static Path dir(Path file) {
        return java.util.Objects.requireNonNull(file.getParent());
    }

    private Path cacheRoot() throws IOException {
        Path root = Files.createDirectories(temp.resolve("cache"));
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwx------"));
        return root;
    }

    /** Copies a real binary into {@code <root>/ocx-sdk/v1/<version>/<target>/} as a trusted cache entry. */
    private static Path cacheEntry(Path root, String version, Path binary) throws IOException {
        Targets targets =
                java.util.Objects.requireNonNull(Targets.host(ProvisionOptions.defaults()));
        Path dir = root;
        for (String part : new String[] {"ocx-sdk", "v1", version, targets.cacheTarget()}) {
            dir = dir.resolve(part);
            Files.createDirectories(dir);
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
        }
        Path file = dir.resolve(targets.binaryName());
        Files.copy(binary, file);
        assertTrue(file.toFile().setExecutable(true));
        return file;
    }

    private static OcxProvisionException refusal(ProvisionOptions options) {
        return assertThrows(OcxProvisionException.class, () -> Provision.discover(options));
    }

    @Test
    void explicitAndPinAreDecisive() {
        Path good = Binaries.accept();
        Path bad = Binaries.refused();
        // a refused explicit binary is PIN_REJECTED although the pin and PATH are good
        OcxProvisionException explicit =
                refusal(options(env(good.toString(), dir(good)), temp.resolve("c"), bad));
        assertEquals(OcxProvisionException.Kind.PIN_REJECTED, explicit.getKind());
        assertEquals(bad, explicit.getPath());
        // the explicit binary wins over a refused pin and a refused PATH entry
        Found won =
                Provision.discover(options(env(bad.toString(), dir(bad)), temp.resolve("c"), good));
        assertEquals(Source.EXPLICIT, won.getSource());
        assertEquals(good, won.getPath());
        // a pin to the refused binary is PIN_REJECTED with a generated refusal, with a good PATH
        OcxProvisionException pinned = refusal(options(env(bad.toString(), dir(good))));
        assertEquals(OcxProvisionException.Kind.PIN_REJECTED, pinned.getKind());
        assertEquals(bad, pinned.getPath());
        Throwable cause = pinned.getCause();
        assertTrue(
                cause instanceof OcxContractMismatchException
                        || cause instanceof OcxUnsupportedException,
                "cause: " + cause);
        // the pin wins over PATH when it is good
        Found pin = Provision.discover(options(env(good.toString(), dir(bad))));
        assertEquals(Source.PIN, pin.getSource());
        assertEquals(good, pin.getPath());
    }

    @Test
    void adoptsOnlyAContractMatch() throws IOException {
        Path good = Binaries.accept();
        Path bad = Binaries.refused();
        Path root = cacheRoot();
        // a refused entry in the newest cache version is skipped, the older match is adopted
        cacheEntry(root, "9.0.0", bad);
        Path older = cacheEntry(root, "0.7.0", good);
        Found found = Provision.discover(options(env(null, dir(bad)), root, null));
        assertEquals(Source.CACHE, found.getSource());
        assertEquals(older, found.getPath());
        // without the match anywhere, nothing is adopted and each refusal is listed with its reason
        OcxProvisionException none =
                refusal(options(env(null, dir(bad)), temp.resolve("empty-cache"), null));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, none.getKind());
        assertEquals(1, none.getRejected().size());
        Rejection rejected = none.getRejected().get(0);
        assertEquals(bad, rejected.getPath());
        assertFalse(rejected.getReason().isEmpty());
        OcxException generated = rejected.getCause();
        assertTrue(
                generated instanceof OcxContractMismatchException
                        || generated instanceof OcxUnsupportedException,
                "cause: " + generated);
    }

    @Test
    void batchFileIsRefusedBeforeSpawn() throws IOException {
        // a copy of the accepted binary under a batch name: only the name rule can refuse it
        // one directory per name: macOS file systems fold case, so ocx.cmd and OCX.CMD are one file
        int index = 0;
        for (String name : List.of("ocx.cmd", "ocx.bat", "OCX.CMD")) {
            Path batch = Files.createDirectories(temp.resolve("batch-" + index++)).resolve(name);
            Files.copy(Binaries.accept(), batch);
            assertTrue(batch.toFile().setExecutable(true));
            OcxProvisionException failure = refusal(options(env(batch.toString(), null)));
            assertEquals(OcxProvisionException.Kind.PIN_REJECTED, failure.getKind(), name);
            assertNull(failure.getCause(), name);
        }
        // the same bytes under the plain name are accepted, so the name was the reason
        Found control = Provision.discover(options(env(Binaries.accept().toString(), null)));
        assertEquals(Source.PIN, control.getSource());
    }

    private static void assertNull(@Nullable Object value, String message) {
        org.junit.jupiter.api.Assertions.assertNull(value, message);
    }

    @Test
    void leavesTheCacheUntouchedAndOffline() throws IOException {
        Path root = cacheRoot();
        Path entry = cacheEntry(root, "0.7.0", Binaries.accept());
        int closedPort;
        try (ServerSocket probe = new ServerSocket(0)) {
            closedPort = probe.getLocalPort();
        }
        try (TlsServer server = TlsServer.start()) {
            Map<String, String> variables = new HashMap<>();
            variables.put("PATH", "");
            variables.put("HTTPS_PROXY", "http://127.0.0.1:" + closedPort);
            variables.put("OCX_INSTALL_DIST_URL", server.url("/dist.json"));
            Map<String, String> before = snapshot(root);
            assertTrue(
                    before.size() >= 5, "the snapshot holds the entry and its parents: " + before);
            Found found = Provision.discover(options(variables, root, null));
            assertEquals(Source.CACHE, found.getSource());
            assertEquals(entry, found.getPath());
            assertEquals(before, snapshot(root));
            assertEquals(0, server.requestCount(), "discover opened a connection");
        }
    }

    /** Names, kinds, sizes, modification times and contents of the tree, one entry per path. */
    private static Map<String, String> snapshot(Path root) throws IOException {
        Map<String, String> found = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : (Iterable<Path>) walk::iterator) {
                boolean directory = Files.isDirectory(path);
                found.put(
                        root.relativize(path).toString(),
                        (directory ? "dir " : "file ")
                                + (directory ? 0 : Files.size(path))
                                + " "
                                + Files.getLastModifiedTime(path)
                                + " "
                                + Files.getPosixFilePermissions(path)
                                + " "
                                + (directory
                                        ? ""
                                        : java.util.Arrays.hashCode(Files.readAllBytes(path))));
            }
        }
        return found;
    }

    @Test
    void pathWalkAgreesWithGeneratedDiscover() throws Exception {
        // two accepted binaries on PATH: only the entry order tells which one a walk names
        Path first = Binaries.accept();
        Path second = Binaries.accept();
        assertNotEquals(dir(first), dir(second));
        ProcessBuilder builder =
                new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        "-cp",
                        System.getProperty("java.class.path"),
                        Child.class.getName());
        builder.redirectErrorStream(true);
        Map<String, String> childEnvironment = builder.environment();
        childEnvironment.remove("OCX_BINARY_PIN");
        String inherited = childEnvironment.getOrDefault("PATH", "");
        childEnvironment.put(
                "PATH",
                dir(first) + ":" + dir(second) + (inherited.isEmpty() ? "" : ":" + inherited));
        Process child = builder.start();
        String out = new String(child.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertTrue(child.waitFor(110, TimeUnit.SECONDS), out);
        assertEquals(0, child.exitValue(), out);
        Map<String, String> reported = new HashMap<>();
        for (String line : out.lines().toList()) {
            int cut = line.indexOf('=');
            if (cut > 0) {
                reported.put(line.substring(0, cut), line.substring(cut + 1));
            }
        }
        assertEquals(first.toString(), reported.get("GENERATED"), out);
        assertEquals(reported.get("GENERATED"), reported.get("HAND"), out);
    }

    private static void assertNotEquals(Object left, Object right) {
        org.junit.jupiter.api.Assertions.assertNotEquals(left, right);
    }

    /** The child JVM of {@code pathWalkAgreesWithGeneratedDiscover}: names the file each walk picks. */
    static final class Child {
        private Child() {}

        public static void main(String[] args) {
            System.out.println("HAND=" + Provision.discover(ProvisionOptions.defaults()).getPath());
            System.out.println("GENERATED=" + Ocx.discover().getBinary());
        }
    }

    @Test
    void garbageOnPathIsRejected() {
        Path garbage = Binaries.garbage();
        OcxProvisionException failure =
                refusal(options(env(null, dir(garbage)), temp.resolve("empty-cache"), null));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, failure.getKind());
        assertEquals(1, failure.getRejected().size());
        Rejection rejected = failure.getRejected().get(0);
        assertEquals(garbage, rejected.getPath());
        // the kernel finds no interpreter, so the spawn fails and no shell runs the file
        assertInstanceOf(OcxSpawnException.class, rejected.getCause());
    }

    @Test
    void anExactVersionUnlikeTheBinarysIsRejected() {
        Path good = Binaries.accept();
        String version = Provision.discover(options(env(null, dir(good)))).getVersion();
        // the positive control: the binary's own version is adopted
        assertEquals(
                Source.PATH,
                Provision.discover(options(env(null, dir(good))).withVersion(version)).getSource());
        OcxProvisionException other = refusal(options(env(null, dir(good))).withVersion("99.0.0"));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, other.getKind());
        assertEquals(1, other.getRejected().size());
        OcxProvisionException pinned =
                refusal(options(env(good.toString(), null)).withVersion("99.0.0"));
        assertEquals(OcxProvisionException.Kind.PIN_REJECTED, pinned.getKind());
    }

    @Test
    void latestIsRejectedByDiscover() {
        Path good = Binaries.accept();
        for (String channel : List.of("latest", "latest-next")) {
            OcxProvisionException failure =
                    refusal(options(env(null, dir(good))).withVersion(channel));
            assertEquals(OcxProvisionException.Kind.NOT_FOUND, failure.getKind(), channel);
            assertEquals(1, failure.getRejected().size(), channel);
        }
    }

    @Test
    void aMinimumAboveTheBinarysIsRejected() {
        Path good = Binaries.accept();
        String version = Provision.discover(options(env(null, dir(good)))).getVersion();
        // the positive control: the binary's own version satisfies itself as a minimum
        assertEquals(
                Source.PATH,
                Provision.discover(options(env(null, dir(good))).withMinVersion(version))
                        .getSource());
        OcxProvisionException failure =
                refusal(options(env(null, dir(good))).withMinVersion("99.0.0"));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, failure.getKind());
        assertEquals(1, failure.getRejected().size());
    }

    @Test
    void theNewestCacheVersionComesFirst() throws IOException {
        Path root = cacheRoot();
        Path good = Binaries.accept();
        cacheEntry(root, "0.6.9", good);
        Path newest = cacheEntry(root, "0.10.0", good);
        cacheEntry(root, "0.7.0", good);
        Found found = Provision.discover(options(env(null, null), root, null));
        assertEquals(Source.CACHE, found.getSource());
        assertEquals(newest, found.getPath());
    }
}
