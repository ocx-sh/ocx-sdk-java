package sh.ocx.sdk.realbinary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.EnvArgs;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.Handshake;
import sh.ocx.sdk.InitArgs;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.OcxUnsupportedException;
import sh.ocx.sdk.PackageExecArgs;
import sh.ocx.sdk.PackageWhichArgs;
import sh.ocx.sdk.types.About;
import sh.ocx.sdk.types.ErrorDetail;
import sh.ocx.sdk.types.ExitCode;

/**
 * The SDK against a real {@code ocx} binary (C-114, C-115, S-122). The binary, the expectation and the tested core
 * version come from three variables of {@code scripts/run_bindings.py}; a missing or malformed one fails the run.
 * The accepted tests run under {@code OCX_SDK_TEST_EXPECT=accept} and are skipped under {@code refuse}; {@code
 * olderBindingIsRefused} is the reverse. Each side counts the cases it ran against its floor, so a side that silently
 * runs nothing fails.
 */
@Tag("real-binary")
class RealBinaryTest {
    private static Ocx ocx;
    private static String core;
    private static String expect;
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");
    private static final int ACCEPT_FLOOR = 5;
    private static final int REFUSE_FLOOR = 1;
    private static final AtomicInteger ran = new AtomicInteger();

    @BeforeAll
    static void readTheBinding() {
        String binary = required("OCX_SDK_TEST_BINARY");
        expect = required("OCX_SDK_TEST_EXPECT");
        core = required("OCX_SDK_TEST_CORE");
        if (!expect.equals("accept") && !expect.equals("refuse")) {
            fail("OCX_SDK_TEST_EXPECT must be accept or refuse, found: " + expect);
        }
        ocx = Ocx.of(Path.of(binary));
    }

    @BeforeEach
    void runsOnItsOwnSide(org.junit.jupiter.api.TestInfo info) {
        boolean refusedSide =
                info.getTestMethod().orElseThrow().getName().equals("olderBindingIsRefused");
        assumeTrue(
                expect.equals(refusedSide ? "refuse" : "accept"),
                "this test describes the other binding side");
        ran.incrementAndGet();
    }

    @AfterAll
    static void eachSideRanItsFloor() {
        assertNotNull(
                expect,
                "the binding was never read: OCX_SDK_TEST_EXPECT is unset or readTheBinding failed");
        int floor = expect.equals("accept") ? ACCEPT_FLOOR : REFUSE_FLOOR;
        assertTrue(
                ran.get() >= floor,
                () -> expect + " side ran " + ran.get() + " cases, the floor is " + floor);
    }

    /** Wraps the binary in a launcher that logs the arguments of every process it starts, then runs the binary. */
    private static Path countingLauncher(Path dir, String binary, Path log) throws IOException {
        if (WINDOWS) {
            // No shell script runs as a binary on Windows: the refusal is checked on the binary
            // itself, and the
            // count of started processes is checked on the other hosts.
            return Path.of(binary);
        }
        Path script = dir.resolve("counting-ocx");
        Files.writeString(
                script,
                "#!/bin/sh\nprintf '%s\\n' \"$*\" >> '"
                        + log
                        + "'\nexec '"
                        + binary
                        + "' \"$@\"\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        return script;
    }

    @Test
    void olderBindingIsRefused(@TempDir Path dir) throws IOException {
        Path log = dir.resolve("starts.log");
        Files.writeString(log, "");
        Ocx counted = Ocx.of(countingLauncher(dir, required("OCX_SDK_TEST_BINARY"), log));
        List<Runnable> probes =
                List.of(
                        counted::about, // a report command
                        counted::configUpdate, // an outcome command
                        () -> counted.init(new InitArgs()), // an empty command
                        () -> counted.env(new EnvArgs()), // a raw command
                        () ->
                                counted.packageExec(
                                        new PackageExecArgs(
                                                List.of("nosuch/none:1"),
                                                List.of("true")))); // passthrough
        for (Runnable probe : probes) {
            OcxException refusal = assertThrows(OcxException.class, probe::run);
            assertTrue(
                    refusal instanceof OcxContractMismatchException
                            || refusal instanceof OcxUnsupportedException,
                    () -> "expected a refusal, found " + refusal);
        }
        // Every process the launcher saw is the handshake: no command process started.
        if (WINDOWS) {
            return; // skipped on Windows: no counting launcher there, see countingLauncher
        }
        List<String> starts = Files.readAllLines(log);
        assertFalse(
                starts.isEmpty(),
                "the launcher logged no process start: the probes never ran through it");
        for (String start : starts) {
            assertEquals("--format=json version", start);
        }
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            fail(name + " is not set: run the binding through `task test:integration`, never skip");
        }
        return value;
    }

    @Test
    void handshakeTablesEqualTheContract() {
        Handshake handshake = ocx.handshake();
        assertEquals((long) Contract.errorsVersion(), handshake.getContract().getErrors());
        assertEquals(tableOf(Contract.commands(), true), handshake.getContract().getCommands());
        assertEquals(tableOf(Contract.reports(), false), handshake.getContract().getReports());
    }

    private static Map<String, Long> tableOf(Iterable<String> names, boolean commands) {
        Map<String, Long> table = new java.util.TreeMap<>();
        for (String name : names) {
            table.put(
                    name,
                    (long)
                            (commands
                                    ? Contract.commandVersion(name)
                                    : Contract.reportVersion(name)));
        }
        return table;
    }

    @Test
    void binaryReportsTheTestedCoreVersion() {
        String version = ocx.handshake().getVersion();
        assertTrue(
                version.equals(core)
                        || version.startsWith(core + "-")
                        || version.startsWith(core + "+"),
                () -> "binary reports " + version + ", the tested core is " + core);
        assertEquals(version, ocx.about().getVersion());
    }

    @Test
    void aboutDecodesIntoItsPayloadType() {
        About about = ocx.about();
        assertEquals(ocx.handshake().getVersion(), about.getVersion());
        assertTrue(!about.getDefaultRegistry().isEmpty());
        assertTrue(!about.getPlatforms().isEmpty());
    }

    @Test
    void multiWordPackageExecIsNoUsageError() {
        // Offline mode refuses an unpinned reference without a network: a known non-usage failure
        // of the command itself.
        Ocx offline = ocx.withGlobals(new GlobalOptions().withOffline(true));
        OcxFailedException failure =
                assertThrows(
                        OcxFailedException.class,
                        () ->
                                offline.packageExec(
                                        new PackageExecArgs(
                                                List.of("nosuch/none:1"), List.of("true"))));
        assertNotEquals(ExitCode.USAGE_ERROR, failure.getExitCode());
        assertEquals(ExitCode.POLICY_BLOCKED, failure.getExitCode());
        assertEquals("package exec", failure.getCommand());
    }

    @Test
    void aFailingCommandIsOcxFailedException() {
        Ocx offline = ocx.withGlobals(new GlobalOptions().withOffline(true));
        OcxFailedException failure =
                assertThrows(
                        OcxFailedException.class,
                        () -> offline.packageWhich(new PackageWhichArgs(List.of("nosuch/none:1"))));
        assertEquals(ExitCode.POLICY_BLOCKED, failure.getExitCode());
        assertEquals(ErrorDetail.INDEX_RESOLUTION_BLOCKED, failure.getDetail());
        assertEquals("package which", failure.getCommand());
        assertTrue(!failure.isRetryable());
    }
}
