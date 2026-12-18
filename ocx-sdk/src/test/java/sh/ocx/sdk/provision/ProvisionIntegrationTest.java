package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.extension.TestWatcher;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.Handshake;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxUnsupportedException;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;
import sh.ocx.sdk.provision.support.Binaries;
import sh.ocx.sdk.provision.support.Bindings;

/**
 * C-211, C-212: discovery against the binary of one binding. {@code OCX_SDK_TEST_EXPECT} says which side runs: the
 * accepted test runs under {@code accept} and the refused tests under {@code refuse}, and the other side is skipped.
 * Each side counts its cases against a floor, so a side that silently runs nothing fails.
 */
@Tag("integration")
@ExtendWith(Bindings.RequireBinary.class)
class ProvisionIntegrationTest {
    private static final String VERSION_ARGS = "--format=json version";
    private static final int ACCEPT_FLOOR = 1;
    private static final int REFUSE_FLOOR = 2;
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    private static final AtomicInteger RAN = new AtomicInteger();
    private static String expect;
    private static String core;

    @BeforeAll
    static void readTheBinding() {
        expect = required("OCX_SDK_TEST_EXPECT");
        core = required("OCX_SDK_TEST_CORE");
        if (!expect.equals("accept") && !expect.equals("refuse")) {
            fail("OCX_SDK_TEST_EXPECT must be accept or refuse, found: " + expect);
        }
    }

    @BeforeEach
    void runsOnItsOwnSide(TestInfo info) {
        boolean refusedSide = info.getTestMethod().orElseThrow().getName().contains("Refuses");
        assumeTrue(
                expect.equals(refusedSide ? "refuse" : "accept"),
                "this test describes the other binding side");
    }

    /** A case counts only when its body completed: an aborted assumption is not a case that ran. */
    @RegisterExtension
    static final TestWatcher COUNTER =
            new TestWatcher() {
                @Override
                public void testSuccessful(ExtensionContext context) {
                    RAN.incrementAndGet();
                }
            };

    @AfterAll
    static void eachSideRanItsFloor() {
        assertNotNull(expect, "the binding was never read: OCX_SDK_TEST_EXPECT is unset");
        int floor = expect.equals("accept") ? ACCEPT_FLOOR : REFUSE_FLOOR;
        assertTrue(
                RAN.get() >= floor,
                () -> expect + " side ran " + RAN.get() + " cases, the floor is " + floor);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            fail(name + " is not set: run the binding through `task test:integration`, never skip");
        }
        return value;
    }

    private static ProvisionOptions options(Path cache, Map<String, String> environment) {
        return ProvisionOptions.defaults().withCacheDir(cache).withEnvironment(environment);
    }

    /** A script that logs the arguments of every process it starts, then runs the binary of the binding. */
    private static Path countingLauncher(Path dir, Path log) throws IOException {
        if (WINDOWS) {
            // No shell script runs as a binary on Windows: the refusal is checked on the copied
            // binary itself, and
            // the count of started processes is checked on the other hosts (assertOnlyVersionRan).
            return Binaries.accept();
        }
        Path directory = Files.createDirectories(dir.resolve("launcher"));
        Path script = directory.resolve("ocx");
        Files.writeString(
                script,
                "#!/bin/sh\nprintf '%s\\n' \"$*\" >> '"
                        + log
                        + "'\nexec '"
                        + Binaries.accept()
                        + "' \"$@\"\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        return script;
    }

    private static void assertOnlyVersionRan(Path log) throws IOException {
        if (WINDOWS) {
            return; // skipped on Windows: no counting launcher there, see countingLauncher
        }
        List<String> starts = Files.readAllLines(log);
        assertFalse(
                starts.isEmpty(), "the launcher logged no process start: discover never ran it");
        for (String start : starts) {
            assertEquals(VERSION_ARGS, start);
        }
    }

    @Test
    void discoverAcceptsTheTestedBinding(@TempDir Path dir) {
        Path binary = Binaries.accept();
        Found found =
                Provision.discover(
                        options(dir, Map.of("OCX_BINARY_PIN", binary.toString(), "PATH", "")));
        assertEquals(Source.PIN, found.getSource());
        assertTrue(
                Versions.sameCore(found.getVersion(), core),
                () -> "binary reports " + found.getVersion() + ", the tested core is " + core);
        Ocx ocx = found.toOcx();
        assertEquals(found.getVersion(), ocx.about().getVersion());
        Map<String, Long> reports = ocx.handshake().getContract().getReports();
        List<String> names = List.copyOf(Contract.reports());
        assertFalse(names.isEmpty(), "the contract lists its report roots");
        for (String name : names) {
            assertTrue(reports.containsKey(name), () -> "the binding reports no " + name);
        }
        Handshake handshake = ocx.handshake();
        assertEquals(found.getVersion(), handshake.getVersion());
    }

    @Test
    void discoverRefusesTheOlderBindingAsAPin(@TempDir Path dir) throws IOException {
        Path log = dir.resolve("starts.log");
        Files.writeString(log, "");
        Path launcher = countingLauncher(dir, log);
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                Provision.discover(
                                        options(
                                                dir.resolve("cache"),
                                                Map.of(
                                                        "OCX_BINARY_PIN",
                                                        launcher.toString(),
                                                        "PATH",
                                                        ""))));
        assertEquals(Kind.PIN_REJECTED, failure.getKind());
        Throwable cause = failure.getCause();
        assertNotNull(cause, "the pin refusal carries the generated cause");
        assertTrue(
                cause instanceof OcxContractMismatchException
                        || cause instanceof OcxUnsupportedException,
                () -> "expected a generated refusal, found " + cause);
        assertOnlyVersionRan(log);
    }

    @Test
    void discoverRefusesTheOlderBindingOnPath(@TempDir Path dir) throws IOException {
        Path log = dir.resolve("starts.log");
        Files.writeString(log, "");
        Path launcher = countingLauncher(dir, log);
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                Provision.discover(
                                        options(
                                                dir.resolve("cache"),
                                                Map.of(
                                                        "PATH",
                                                        java.util.Objects.requireNonNull(
                                                                        launcher.getParent())
                                                                .toString()))));
        assertEquals(Kind.NOT_FOUND, failure.getKind());
        List<Rejection> rejected = failure.getRejected();
        assertEquals(1, rejected.size());
        assertEquals(launcher, rejected.get(0).getPath());
        assertFalse(rejected.get(0).getReason().isBlank());
        assertInstanceOf(
                sh.ocx.sdk.OcxException.class,
                rejected.get(0).getCause(),
                "the rejection carries the generated refusal");
        assertOnlyVersionRan(log);
    }
}
