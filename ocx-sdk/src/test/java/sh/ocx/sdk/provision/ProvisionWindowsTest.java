package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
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
 * C-219, S-228: the Windows only behaviour of a download, over a local https server. A running {@code ocx.exe} blocks
 * the rename of its directory, so a forced install replaces the files in place, and the zip member is {@code ocx.exe}.
 * These tests run on a Windows host only (the verify-deep leg on windows-latest); elsewhere they are reported as
 * skipped and not run.
 */
@Tag("provision")
@EnabledOnOs(value = OS.WINDOWS, disabledReason = "Windows only; verify-deep covers it")
@ExtendWith(Bindings.RequireBinary.class)
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ProvisionWindowsTest {
    private static final String VERSION = "0.7.0";
    private static final String DIST = "/dist.json";
    private static final String ARCHIVE = "/a/ocx-archive";

    @TempDir Path temp;

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    private static void serve(TlsServer server, byte[] archive) {
        Targets targets = Targets.host(ProvisionOptions.defaults());
        assertNotNull(targets, "the test host has an ocx target");
        server.body(ARCHIVE, archive);
        server.body(
                DIST,
                ("{\"schema\":1,\"latest\":{\"version\":\""
                                + VERSION
                                + "\"},\"latest_next\":null,\"releases\":[{\"version\":\""
                                + VERSION
                                + "\",\"target\":\""
                                + targets.host()
                                + "\",\"url\":\""
                                + server.url(ARCHIVE)
                                + "\",\"sha256\":\""
                                + sha256(archive)
                                + "\",\"tag\":\"release\",\"filename\":\"ocx.zip\"}]}")
                        .getBytes(StandardCharsets.UTF_8));
    }

    private ProvisionOptions options(TlsServer server) {
        return ProvisionOptions.defaults()
                .withCaBundle(TestPki.get().caPem().toString())
                .withDistUrl(server.url(DIST))
                .withCacheDir(temp.resolve("cache"))
                .withEnvironment(Map.of("PATH", ""));
    }

    @Test
    void theZipMemberIsOcxExe() throws IOException {
        byte[] bytes = Files.readAllBytes(Binaries.accept());
        try (TlsServer server = TlsServer.start()) {
            serve(server, Archives.zip().file("ocx.exe", bytes).build());
            Found found = Provision.download(options(server));
            assertEquals("ocx.exe", found.getPath().getFileName().toString());
            assertArrayEquals(bytes, Files.readAllBytes(found.getPath()));
        }
        try (TlsServer server = TlsServer.start()) {
            serve(server, Archives.zip().file("ocx", bytes).build());
            OcxProvisionException failure =
                    assertThrows(
                            OcxProvisionException.class,
                            () ->
                                    Provision.download(
                                            options(server).withCacheDir(temp.resolve("other"))));
            assertEquals(Kind.ARCHIVE, failure.getKind(), "a member named ocx is not ocx.exe");
        }
    }

    @Test
    void forceReplacesARunningBinaryInPlace() throws Exception {
        byte[] bytes = Files.readAllBytes(Binaries.accept());
        byte[] archive = Archives.zip().file("ocx.exe", bytes).build();
        try (TlsServer server = TlsServer.start()) {
            serve(server, archive);
            Found first = Provision.download(options(server));
            Path binary = first.getPath();
            Path entry = Objects.requireNonNull(binary.getParent());
            // Stand in a long running program for the old binary: its image stays locked while it
            // runs.
            Path system = Path.of(System.getenv("SystemRoot"), "System32", "ping.exe");
            Files.delete(binary);
            Files.copy(system, binary);
            Process running =
                    new ProcessBuilder(binary.toString(), "-n", "120", "127.0.0.1")
                            .redirectErrorStream(true)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .start();
            try {
                assertTrue(running.isAlive(), "the old binary is running");
                assertThrows(
                        IOException.class,
                        () -> Files.delete(binary),
                        "positive control: a running image cannot be deleted");
                Found forced = Provision.download(options(server).withForce(true));
                assertEquals(binary, forced.getPath());
                assertArrayEquals(
                        bytes, Files.readAllBytes(binary), "the new binary took the old path");
                SourceRecord record = SourceRecord.read(entry.resolve("source.json"));
                assertNotNull(record);
                assertEquals(sha256(archive), record.archiveSha256());
                try (var names = Files.list(entry)) {
                    List<String> moved =
                            names.map(p -> p.getFileName().toString())
                                    .filter(n -> n.startsWith(".trash-"))
                                    .toList();
                    assertEquals(1, moved.size(), "the running image was moved aside: " + moved);
                }
                assertTrue(running.isAlive(), "the old process was not disturbed");
            } finally {
                running.destroyForcibly();
                running.waitFor(30, TimeUnit.SECONDS);
            }
        }
    }
}
