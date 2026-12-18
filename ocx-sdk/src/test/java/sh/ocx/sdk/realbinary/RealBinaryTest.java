package sh.ocx.sdk.realbinary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.Handshake;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.PackageExecArgs;
import sh.ocx.sdk.PackageWhichArgs;
import sh.ocx.sdk.types.About;
import sh.ocx.sdk.types.ErrorDetail;
import sh.ocx.sdk.types.ExitCode;

/**
 * The SDK against a real {@code ocx} binary (C-114, C-115, S-122). The binary, the expectation and the tested core
 * version come from three variables of {@code scripts/run_bindings.py}; a missing or malformed one fails the run.
 * This class holds the accepted side: it expects {@code OCX_SDK_TEST_EXPECT=accept}.
 */
@Tag("real-binary")
class RealBinaryTest {
    private static Ocx ocx;
    private static String core;
    private static String expect;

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
    void expectsAnAcceptedBinding() {
        assertEquals("accept", expect, "these tests describe an accepted binding");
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
            table.put(name, (long) (commands ? Contract.commandVersion(name) : Contract.reportVersion(name)));
        }
        return table;
    }

    @Test
    void binaryReportsTheTestedCoreVersion() {
        String version = ocx.handshake().getVersion();
        assertTrue(
                version.equals(core) || version.startsWith(core + "-") || version.startsWith(core + "+"),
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
        // Offline mode refuses an unpinned reference without a network: a known non-usage failure of the command itself.
        Ocx offline = ocx.withGlobals(new GlobalOptions().withOffline(true));
        OcxFailedException failure = assertThrows(
                OcxFailedException.class,
                () -> offline.packageExec(new PackageExecArgs(List.of("nosuch/none:1"), List.of("true"))));
        assertNotEquals(ExitCode.USAGE_ERROR, failure.getExitCode());
        assertEquals(ExitCode.POLICY_BLOCKED, failure.getExitCode());
        assertEquals("package exec", failure.getCommand());
    }

    @Test
    void aFailingCommandIsOcxFailedException() {
        Ocx offline = ocx.withGlobals(new GlobalOptions().withOffline(true));
        OcxFailedException failure = assertThrows(
                OcxFailedException.class, () -> offline.packageWhich(new PackageWhichArgs(List.of("nosuch/none:1"))));
        assertEquals(ExitCode.POLICY_BLOCKED, failure.getExitCode());
        assertEquals(ErrorDetail.INDEX_RESOLUTION_BLOCKED, failure.getDetail());
        assertEquals("package which", failure.getCommand());
        assertTrue(!failure.isRetryable());
    }
}
