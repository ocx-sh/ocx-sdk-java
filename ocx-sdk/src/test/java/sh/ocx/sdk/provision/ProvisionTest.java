package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;
import sh.ocx.sdk.provision.support.Archives;
import sh.ocx.sdk.provision.support.Binaries;
import sh.ocx.sdk.provision.support.Bindings;
import sh.ocx.sdk.provision.support.TestPki;
import sh.ocx.sdk.provision.support.TlsServer;

/**
 * C-215, C-223, C-224, S-220, S-236, S-237: the public {@link Provision} calls end to end. A local https server serves an
 * archive built around the accepted {@code ocx} binary, and the real {@link Smoke} starts the binary the download
 * installs. The timeout is a hang guard.
 */
@Tag("provision")
@ExtendWith(Bindings.RequireBinary.class)
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ProvisionTest {
    private static final String VERSION = "0.7.0";
    private static final String DIST = "/dist.json";
    private static final String ARCHIVE = "/a/ocx-archive";

    @TempDir Path temp;

    /** The cache root is resolved to its real path, so the paths the SDK returns compare equal to the test's. */
    @BeforeEach
    void realTemp() throws IOException {
        temp = temp.toRealPath();
    }

    private static boolean windows() {
        return Binaries.binaryName().endsWith(".exe");
    }

    private static String extension() {
        return windows() ? ".zip" : ".tar.gz";
    }

    /** An archive that holds the bytes under the member name: a zip on Windows, a tar.gz elsewhere. */
    private static byte[] archive(String member, byte[] bytes) {
        return windows()
                ? Archives.zip().file(member, bytes).build()
                : Archives.tar().file(member, bytes).tgz();
    }

    private static byte[] binaryBytes(Path binary) {
        try {
            return Files.readAllBytes(binary);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static Targets hostTargets() {
        Targets targets = Targets.host(ProvisionOptions.defaults());
        assertNotNull(targets, "the test host has an ocx target");
        return targets;
    }

    /** Serves a manifest with one row for the host that points at the archive path of the server. */
    private static void serve(
            TlsServer server, String distPath, String archivePath, byte[] archive) {
        server.body(archivePath, archive);
        server.body(
                distPath,
                ("{\"schema\":1,\"latest\":{\"version\":\""
                                + VERSION
                                + "\"},\"latest_next\":null,\"releases\":[{\"version\":\""
                                + VERSION
                                + "\",\"target\":\""
                                + hostTargets().host()
                                + "\",\"url\":\""
                                + server.url(archivePath)
                                + "\",\"sha256\":\""
                                + sha256(archive)
                                + "\",\"tag\":\"release\",\"filename\":\"ocx"
                                + extension()
                                + "\"}]}")
                        .getBytes(StandardCharsets.UTF_8));
    }

    private static String flatName() {
        return Binaries.binaryName();
    }

    private static String nestedName() {
        return "ocx-" + hostTargets().host() + "/" + Binaries.binaryName();
    }

    /** The options of a download from the server: an empty {@code PATH}, its own cache and its CA. */
    private ProvisionOptions options(TlsServer server, String distPath, Path cache) {
        return ProvisionOptions.defaults()
                .withCaBundle(TestPki.get().caPem().toString())
                .withDistUrl(server.url(distPath))
                .withCacheDir(cache)
                .withEnvironment(Map.of("PATH", ""));
    }

    private ProvisionOptions options(TlsServer server) {
        return options(server, DIST, temp.resolve("cache"));
    }

    private Path entry(Path cache) {
        return cache.resolve("ocx-sdk")
                .resolve("v1")
                .resolve(VERSION)
                .resolve(hostTargets().cacheTarget());
    }

    @Test
    void ensureDownloadsOnlyWhenNothingIsFound() {
        byte[] archive = archive(flatName(), binaryBytes(Binaries.accept()));
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            ProvisionOptions options = options(server);
            Found first = Provision.ensure(options);
            assertEquals(Source.DOWNLOAD, first.getSource());
            assertEquals(1, server.requestCount(ARCHIVE), "nothing was found: one download");
            assertTrue(first.getVersion().startsWith(VERSION), first.getVersion());
            Found adopted = Provision.discover(options);
            assertEquals(Source.CACHE, adopted.getSource());
            assertEquals(first.getPath(), adopted.getPath());
            int requests = server.requestCount();
            Found second = Provision.ensure(options);
            assertEquals(Source.CACHE, second.getSource());
            assertEquals(first.getPath(), second.getPath());
            assertEquals(requests, server.requestCount(), "the cache entry answers: no request");
            assertEquals(1, server.requestCount(ARCHIVE), "no second archive request");
        }
    }

    @Test
    void aSecondDownloadReusesTheEntryWithoutTheArchive() {
        byte[] archive = archive(flatName(), binaryBytes(Binaries.accept()));
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            ProvisionOptions options = options(server);
            Found first = Provision.download(options);
            assertEquals(1, server.requestCount(ARCHIVE));
            Found second = Provision.download(options);
            assertEquals(first.getPath(), second.getPath());
            assertEquals(1, server.requestCount(ARCHIVE), "the same archive digest is reused");
            assertEquals(2, server.requestCount(DIST), "the manifest names the digest each time");
        }
    }

    @Test
    void forceReplacesTheEntry() throws IOException {
        byte[] archive = archive(flatName(), binaryBytes(Binaries.accept()));
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            Path cache = temp.resolve("cache");
            Found first = Provision.download(options(server));
            Path record = entry(cache).resolve("source.json");
            Files.setLastModifiedTime(record, FileTime.fromMillis(0));
            assertEquals(1, server.requestCount(ARCHIVE));
            Files.setLastModifiedTime(first.getPath(), FileTime.fromMillis(0));
            Found forced = Provision.download(options(server).withForce(true));
            assertEquals(first.getPath(), forced.getPath());
            assertNotEquals(
                    0L,
                    Files.getLastModifiedTime(forced.getPath()).toMillis(),
                    "the binary was written again");
            assertEquals(2, server.requestCount(ARCHIVE), "force fetches the archive again");
            assertNotEquals(
                    0L,
                    Files.getLastModifiedTime(record).toMillis(),
                    "the record of the entry was written again");
            assertTrue(Files.isRegularFile(forced.getPath()));
            assertEquals(Source.DOWNLOAD, forced.getSource());
        }
    }

    private static final int THREADS = 8;
    private static final int CHILDREN = 3;

    @Test
    void parallelInstallersConverge() throws Exception {
        byte[] archive = archive(flatName(), binaryBytes(Binaries.accept()));
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            Path cache = temp.resolve("cache");
            List<Process> children = new ArrayList<>();
            List<BufferedReader> outputs = new ArrayList<>();
            List<PrintWriter> inputs = new ArrayList<>();
            ExecutorService pool = Executors.newFixedThreadPool(THREADS);
            try {
                for (int i = 0; i < CHILDREN; i++) {
                    Process child =
                            new ProcessBuilder(
                                            Path.of(System.getProperty("java.home"), "bin", "java")
                                                    .toString(),
                                            "-cp",
                                            System.getProperty("java.class.path"),
                                            ProvisionChildMain.class.getName(),
                                            TestPki.get().caPem().toString(),
                                            server.url(DIST),
                                            cache.toString())
                                    .redirectError(ProcessBuilder.Redirect.INHERIT)
                                    .start();
                    children.add(child);
                    outputs.add(
                            new BufferedReader(
                                    new InputStreamReader(
                                            child.getInputStream(), StandardCharsets.UTF_8)));
                    inputs.add(
                            new PrintWriter(child.getOutputStream(), true, StandardCharsets.UTF_8));
                }
                for (BufferedReader out : outputs) {
                    assertEquals("READY", out.readLine(), "every child is warm before the start");
                }
                CountDownLatch start = new CountDownLatch(1);
                ProvisionOptions options = options(server, DIST, cache);
                List<Future<Found>> calls = new ArrayList<>();
                for (int i = 0; i < THREADS; i++) {
                    calls.add(
                            pool.submit(() -> {
                                start.await();
                                return Provision.download(options);
                            }));
                }
                start.countDown();
                inputs.forEach(in -> in.println("go"));
                Set<Path> paths = new java.util.HashSet<>();
                for (Future<Found> call : calls) {
                    paths.add(call.get(100, TimeUnit.SECONDS).getPath());
                }
                for (BufferedReader out : outputs) {
                    String line = out.readLine();
                    assertNotNull(line, "a child printed no result");
                    assertTrue(line.startsWith("RESULT "), line);
                    assertFalse(line.startsWith("RESULT FAILED"), line);
                    paths.add(Path.of(line.substring("RESULT ".length())));
                }
                for (Process child : children) {
                    assertTrue(child.waitFor(100, TimeUnit.SECONDS), "a child did not exit");
                    assertEquals(0, child.exitValue());
                }
                assertEquals(
                        Set.of(entry(cache).resolve(Binaries.binaryName())),
                        paths,
                        "every installer names the one entry");
                assertEquals(THREADS + CHILDREN, calls.size() + children.size());
                try (var versions = Files.list(entry(cache).getParent())) {
                    assertEquals(
                            List.of(hostTargets().cacheTarget()),
                            versions.map(p -> p.getFileName().toString()).toList(),
                            "one entry results");
                }
                try (var root = Files.list(cache.resolve("ocx-sdk").resolve("v1"))) {
                    assertEquals(
                            List.of(),
                            root.map(p -> p.getFileName().toString())
                                    .filter(n -> n.startsWith(".tmp-"))
                                    .toList(),
                            "no staging directory is left");
                }
            } finally {
                children.forEach(Process::destroyForcibly);
                pool.shutdownNow();
            }
        }
    }

    @Test
    void refusedArchiveIsIncompatible() throws IOException {
        byte[] archive = archive(flatName(), binaryBytes(Binaries.refused()));
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            Path cache = temp.resolve("cache");
            OcxProvisionException failure =
                    assertThrows(
                            OcxProvisionException.class,
                            () -> Provision.download(options(server, DIST, cache)));
            assertEquals(Kind.INCOMPATIBLE, failure.getKind());
            assertNotNull(failure.getCause(), "a generated error is the cause");
            assertEquals(1, server.requestCount(ARCHIVE), "the archive was fetched and judged");
            assertFalse(Files.exists(entry(cache)), "no entry is left");
            if (Files.exists(cache.resolve("ocx-sdk").resolve("v1"))) {
                try (var left = Files.list(cache.resolve("ocx-sdk").resolve("v1"))) {
                    assertEquals(
                            List.of(),
                            left.map(p -> p.getFileName().toString())
                                    .filter(n -> n.startsWith(".tmp-"))
                                    .toList(),
                            "no staging directory is left");
                }
            }
        }
    }

    @Test
    void aNestedArchiveInstalls() {
        byte[] archive = archive(nestedName(), binaryBytes(Binaries.accept()));
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            Found found = Provision.download(options(server));
            assertEquals(Source.DOWNLOAD, found.getSource());
            assertTrue(found.getVersion().startsWith(VERSION), found.getVersion());
            assertTrue(Files.isRegularFile(found.getPath()));
            assertEquals(Binaries.binaryName(), found.getPath().getFileName().toString());
        }
    }

    @Test
    void aRejectedPinMakesNoRequest() {
        byte[] archive = archive(flatName(), binaryBytes(Binaries.accept()));
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            ProvisionOptions pinned = options(server).withBinary(Binaries.refused());
            OcxProvisionException failure =
                    assertThrows(OcxProvisionException.class, () -> Provision.ensure(pinned));
            assertEquals(Kind.PIN_REJECTED, failure.getKind());
            assertEquals(0, server.requestCount(), "a rejected pin never reaches the network");
            ProvisionOptions environmentPin =
                    options(server)
                            .withEnvironment(
                                    Map.of("OCX_BINARY_PIN", Binaries.refused().toString()));
            assertEquals(
                    Kind.PIN_REJECTED,
                    assertThrows(
                                    OcxProvisionException.class,
                                    () -> Provision.ensure(environmentPin))
                            .getKind());
            assertEquals(0, server.requestCount());
        }
    }

    @Test
    void downloadHandsTheBundleToTheChild() {
        byte[] archive = archive(flatName(), binaryBytes(Binaries.accept()));
        String bundle = TestPki.get().caPem().toString();
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            Found found = Provision.download(options(server));
            assertTrue(
                    found.toOcx().toString().contains("OCX_EXTRA_CA_CERTS=" + bundle),
                    found.toOcx().toString());
            Found named =
                    Provision.download(
                            options(server, DIST, temp.resolve("named"))
                                    .withEnvironment(
                                            Map.of("PATH", "", "OCX_EXTRA_CA_CERTS", "/mine.pem")));
            assertFalse(
                    named.toOcx().toString().contains("OCX_EXTRA_CA_CERTS=" + bundle),
                    "the snapshot names the variable: the bundle is not added");
        }
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "POSIX identity and modes; verify-deep covers Windows")
    void identityIgnoresUserNameEndToEnd() throws Exception {
        byte[] archive = archive(flatName(), binaryBytes(Binaries.accept()));
        try (TlsServer server = TlsServer.start()) {
            serve(server, DIST, ARCHIVE, archive);
            for (String name : List.of("?", "root")) {
                Path cache = temp.resolve("cache-" + name.replace('?', 'q'));
                String line = runChild(name, server.url(DIST), cache);
                String[] parts = line.split(" ", -1);
                assertEquals(
                        List.of("RESULT", "DOWNLOAD", "CACHE"),
                        List.of(parts[0], parts[1], parts[2]),
                        line);
                assertEquals(
                        entry(cache).resolve(Binaries.binaryName()).toString(),
                        parts[3],
                        "the child adopted its own entry: " + line);
                assertEquals(parts[3], parts[4], line);
            }
            assertEquals(2, server.requestCount(ARCHIVE), "each child downloaded once");
        }
    }

    /** Runs {@link Child} under the given {@code user.name} and returns its {@code RESULT} line. */
    private String runChild(String userName, String distUrl, Path cache) throws Exception {
        Path out = Files.createTempFile(temp, "child", ".out");
        Process child =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                                "-Duser.name=" + userName,
                                "-cp",
                                System.getProperty("java.class.path"),
                                Child.class.getName(),
                                TestPki.get().caPem().toString(),
                                distUrl,
                                cache.toString())
                        .redirectErrorStream(true)
                        .redirectOutput(out.toFile())
                        .start();
        boolean exited = child.waitFor(100, TimeUnit.SECONDS);
        if (!exited) {
            child.destroyForcibly();
        }
        String text = Files.readString(out);
        assertTrue(exited, "the child did not exit: " + text);
        assertEquals(0, child.exitValue(), text);
        return text.lines()
                .filter(line -> line.startsWith("RESULT "))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the child printed no result: " + text));
    }

    /**
     * The child JVM of {@code identityIgnoresUserNameEndToEnd}. Arguments: the CA bundle path, the manifest URL and the
     * cache root. It downloads, then discovers with an empty {@code PATH}, and prints {@code RESULT <download source>
     * <discover source> <download path> <discover path>} or {@code RESULT FAILED <kind> <message>}, and exits 0.
     */
    static final class Child {
        private Child() {}

        public static void main(String[] args) {
            ProvisionOptions options =
                    ProvisionOptions.defaults()
                            .withCaBundle(args[0])
                            .withDistUrl(args[1])
                            .withCacheDir(Path.of(args[2]))
                            .withEnvironment(Map.of("PATH", ""));
            String result;
            try {
                Found downloaded = Provision.download(options);
                Found adopted = Provision.discover(options);
                result =
                        "RESULT "
                                + downloaded.getSource()
                                + " "
                                + adopted.getSource()
                                + " "
                                + downloaded.getPath()
                                + " "
                                + adopted.getPath();
            } catch (OcxProvisionException e) {
                result =
                        "RESULT FAILED "
                                + e.getKind()
                                + " "
                                + String.valueOf(e.getMessage()).replace('\n', ' ');
            }
            System.out.println(result);
            System.out.flush();
            System.exit(0);
        }
    }
}
