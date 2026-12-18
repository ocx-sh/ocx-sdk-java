package sh.ocx.sdk.integration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.ConfigUpdateArgs;
import sh.ocx.sdk.EnvArgs;
import sh.ocx.sdk.ExecArgs;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.InitArgs;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxDecodeException;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxExitedException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.OcxInvalidArgumentException;
import sh.ocx.sdk.OcxSpawnException;
import sh.ocx.sdk.OcxUnsupportedException;
import sh.ocx.sdk.Outcome;
import sh.ocx.sdk.Raw;
import sh.ocx.sdk.Stdio;
import sh.ocx.sdk.Streamed;

/** The client facade over a script standing in for {@code ocx}: handshake, call shapes and failure mapping. */
class OcxClientCoverageTest {
    @TempDir Path dir;

    @Test
    void aMissingBinaryIsRefused() {
        assertThrows(OcxSpawnException.class, () -> Ocx.of(dir.resolve("absent.exe")));
    }

    @Test
    void theBinaryPathIsAbsolute() throws IOException {
        Ocx ocx = ScriptBinary.in(dir).current();
        assertTrue(ocx.getBinary().isAbsolute());
    }

    @Test
    void environmentNamesAndValuesAreChecked() throws IOException {
        Ocx ocx = ScriptBinary.in(dir).current();
        assertThrows(OcxInvalidArgumentException.class, () -> ocx.withEnv("", "v"));
        assertThrows(OcxInvalidArgumentException.class, () -> ocx.withEnv("A=B", "v"));
        assertThrows(OcxInvalidArgumentException.class, () -> ocx.withEnv("A\0B", "v"));
        assertThrows(OcxInvalidArgumentException.class, () -> ocx.withEnv("A", "v\0"));
        assertThrows(OcxInvalidArgumentException.class, () -> ocx.withoutEnv(""));
        assertThrows(OcxInvalidArgumentException.class, () -> ocx.withSecretEnv("A", "\ud800"));
    }

    @Test
    void theCharsetOfTheJvmDecidesWhatIsRefused() throws IOException {
        Assumptions.assumeFalse(
                Runtime.version().feature() == 17, "JDK 17 encodes with the default charset");
        Ocx ocx = ScriptBinary.in(dir).current();
        String jnu = System.getProperty("sun.jnu.encoding");
        String nativeName = System.getProperty("native.encoding");
        boolean defaultFitsEuro = Charset.defaultCharset().newEncoder().canEncode("\u20ac");
        try {
            System.setProperty("sun.jnu.encoding", "US-ASCII");
            assertThrows(OcxInvalidArgumentException.class, () -> ocx.withEnv("A", "\u00e9"));
            System.setProperty("sun.jnu.encoding", "ISO-8859-1");
            ocx.withEnv("A", "\u00e9");
            assertThrows(OcxInvalidArgumentException.class, () -> ocx.withEnv("A", "\u20ac"));
            // A name the JVM does not know falls back to the default charset, as does no name.
            System.setProperty("sun.jnu.encoding", "no-such-charset");
            assertEquals(defaultFitsEuro, accepts(ocx, "\u20ac"));
            System.clearProperty("sun.jnu.encoding");
            System.clearProperty("native.encoding");
            assertEquals(defaultFitsEuro, accepts(ocx, "\u20ac"));
            // Without sun.jnu.encoding the JVM falls back to native.encoding.
            System.setProperty("native.encoding", "US-ASCII");
            assertThrows(OcxInvalidArgumentException.class, () -> ocx.withEnv("A", "\u00e9"));
        } finally {
            restore("sun.jnu.encoding", jnu);
            restore("native.encoding", nativeName);
        }
    }

    private static boolean accepts(Ocx ocx, String value) {
        try {
            ocx.withEnv("A", value);
            return true;
        } catch (OcxInvalidArgumentException e) {
            return false;
        }
    }

    @Test
    void aNonAsciiValueReachesTheChildInTheNativeEncoding() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        String jnu = System.getProperty("sun.jnu.encoding");
        Charset nativeCharset =
                Runtime.version().feature() == 17 || jnu == null
                        ? Charset.defaultCharset()
                        : Charset.forName(jnu);
        Assumptions.assumeTrue(
                nativeCharset.newEncoder().canEncode("\u00e9"),
                "the JVM encodes for a child in " + nativeCharset + ", which has no e-acute");
        Path out = dir.resolve("probe.bin");
        script.answering("", "", 0)
                .withEnv("FAKE_PROBE", "\u00e9")
                .withEnv("FAKE_PROBE_TO", out.toString())
                .init(new InitArgs());
        assertArrayEquals("\u00e9".getBytes(nativeCharset), Files.readAllBytes(out));
    }

    private static void restore(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    @Test
    void toStringHidesSecretsAndShowsRemovals() throws IOException {
        Ocx ocx =
                ScriptBinary.in(dir)
                        .current()
                        .withEnv("PLAIN", "shown")
                        .withSecretEnv("HIDDEN", "s3cret")
                        .withEnv("OCX_AUTH_X_TOKEN", "tok")
                        .withoutEnv("GONE")
                        .withGlobals(new GlobalOptions())
                        .withEnv("PLAIN", "again");
        String text = ocx.toString();
        assertTrue(text.contains("PLAIN=again"), text);
        assertTrue(text.contains("HIDDEN=<redacted>"), text);
        assertTrue(text.contains("OCX_AUTH_X_TOKEN=<redacted>"), text);
        assertTrue(text.contains("GONE=<removed>"), text);
        assertFalse(text.contains("s3cret"), text);
        assertFalse(ocx.withEnv("HIDDEN", "now-plain").toString().contains("HIDDEN=<redacted>"));
    }

    @Test
    void theHandshakeIsFetchedOnceAndShared() throws IOException {
        Ocx ocx = ScriptBinary.in(dir).current();
        assertEquals(ocx.handshake().getVersion(), ocx.withEnv("X", "y").handshake().getVersion());
    }

    @Test
    void aFailingHandshakeIsAnExitError() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        Ocx ocx = script.current().withEnv("FAKE_VERSION_EXIT", "3");
        OcxExitedException failed = assertThrows(OcxExitedException.class, ocx::handshake);
        assertEquals(3, failed.getStatus());
    }

    @Test
    void aHandshakeThatIsNoJsonIsADecodeError() throws IOException {
        Ocx ocx = ScriptBinary.in(dir).client("not json");
        assertThrows(OcxDecodeException.class, ocx::handshake);
    }

    @Test
    void aHandshakeWithoutAContractIsUnsupported() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        assertEquals(
                "unknown",
                assertThrows(OcxUnsupportedException.class, script.client("[1]")::handshake)
                        .getFound());
        assertEquals(
                "0.6.9",
                assertThrows(
                                OcxUnsupportedException.class,
                                script.client("{\"version\":\"0.6.9\"}")::handshake)
                        .getFound());
        assertEquals(
                "unknown",
                assertThrows(
                                OcxUnsupportedException.class,
                                script.client("{\"version\":7}")::handshake)
                        .getFound());
    }

    @Test
    void aContractOfAnotherVersionRefusesTheCommand() throws IOException {
        String current = ScriptBinary.currentVersion();
        ScriptBinary script = ScriptBinary.in(dir);
        Ocx command = script.client(current.replace("\"about\": 1", "\"about\": 9"));
        OcxContractMismatchException wrong =
                assertThrows(OcxContractMismatchException.class, command::about);
        assertEquals(9, wrong.getFound());
        Ocx errors = script.client(current.replaceFirst("\"errors\": 2", "\"errors\": 5"));
        assertThrows(OcxContractMismatchException.class, errors::about);
        Ocx missing = script.client(current.replace("\"about\": 1", "\"gone\": 1"));
        assertEquals(
                0, assertThrows(OcxContractMismatchException.class, missing::about).getFound());
        for (String value : List.of("-3", "99999999999")) {
            Ocx outOfRange = script.client(current.replace("\"about\": 1", "\"about\": " + value));
            assertEquals(
                    0,
                    assertThrows(OcxContractMismatchException.class, outOfRange::about).getFound(),
                    value);
        }
    }

    @Test
    void aReportDecodesAndAnErrorDocumentBecomesAnException() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        assertEquals(
                "0.7.0",
                script.answering(ScriptBinary.corpus("captured_about/instance.json"), "", 0)
                        .about()
                        .getVersion());
        Ocx failing =
                script.answering(
                        ScriptBinary.corpus("captured_error_not_found/instance.json"), "", 79);
        OcxFailedException failed = assertThrows(OcxFailedException.class, failing::about);
        assertEquals(79, failed.getExitCode().getValue());
    }

    @Test
    void aBareExitCarriesItsStderr() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        OcxExitedException silent =
                assertThrows(OcxExitedException.class, script.answering("", "", 5)::about);
        assertEquals(5, silent.getStatus());
        assertTrue(
                silent.getMessage().contains("printed no error document or stderr"),
                silent.getMessage());
        assertFalse(silent.isRetryable());

        OcxExitedException shown =
                assertThrows(
                        OcxExitedException.class, script.answering("junk", "boom\n", 1)::about);
        assertTrue(shown.getMessage().contains("stderr: boom"), shown.getMessage());
        assertArrayEquals("boom\n".getBytes(StandardCharsets.UTF_8), shown.getStderr());

        String euros = "\u20ac".repeat(1500);
        OcxExitedException cut =
                assertThrows(OcxExitedException.class, script.answering("junk", euros, 75)::about);
        assertTrue(cut.getMessage().contains("(cut, 4500 bytes in all)"), cut.getMessage());
        assertEquals(1998, cut.getStderr().length);
        assertTrue(cut.isRetryable());
    }

    @Test
    void anErrorDocumentThatDoesNotDecodeIsADecodeError() throws IOException {
        String broken = "{\"command\":\"about\",\"exit_code\":79,\"error\":7,\"schema_version\":2}";
        assertThrows(
                OcxDecodeException.class, ScriptBinary.in(dir).answering(broken, "", 79)::about);
    }

    @Test
    void anErrorDocumentOfAnotherSchemaIsAContractMismatch() throws IOException {
        String text =
                ScriptBinary.corpus("captured_error_not_found/instance.json")
                        .replace("\"schema_version\": 2", "\"schema_version\": 9");
        assertThrows(
                OcxContractMismatchException.class,
                ScriptBinary.in(dir).answering(text, "", 79)::about);
    }

    @Test
    void anEnvReportReturnsRawEvenWhenTheChildFailed() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        String report = ScriptBinary.corpus("captured_env_empty/instance.json");
        assertEquals(0, script.answering(report, "", 0).env().getExitCode().getValue());
        Raw failed = script.answering(report, "", 1).env(new EnvArgs());
        assertEquals(1, failed.getExitCode().getValue());
        assertEquals(report, failed.getStdoutText());
        assertThrows(OcxExitedException.class, script.answering("junk", "", 1)::env);
        assertThrows(
                OcxFailedException.class,
                script.answering(
                                ScriptBinary.corpus("captured_error_not_found/instance.json"),
                                "",
                                79)
                        ::env);
    }

    @Test
    void passthroughKeepsTheChildsExitUnlessItPrintedItsOwnErrorDocument() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        ExecArgs args = new ExecArgs(List.of("tool"));
        assertEquals(3, script.answering("out", "", 3).exec(args).getExitCode().getValue());
        String foreign = ScriptBinary.corpus("captured_error_not_found/instance.json");
        assertEquals(79, script.answering(foreign, "", 79).exec(args).getExitCode().getValue());
        assertEquals(0, script.answering("{\"a\":1}", "", 0).exec(args).getExitCode().getValue());
        assertEquals(1, script.answering("{\"a\":1}", "", 1).exec(args).getExitCode().getValue());
        assertEquals(1, script.answering("[]", "", 1).exec(args).getExitCode().getValue());
        String own = foreign.replace("package receipt", "exec");
        assertThrows(OcxFailedException.class, () -> script.answering(own, "", 79).exec(args));
    }

    @Test
    void anOutcomeCarriesAReportOnFailureToo() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        String report = ScriptBinary.corpus("captured_config_update_not_configured/instance.json");
        Outcome<?> ok = script.answering(report, "", 0).configUpdate(new ConfigUpdateArgs());
        assertTrue(ok.isSuccess());
        Outcome<?> bad = script.answering(report, "", 78).configUpdate(new ConfigUpdateArgs());
        assertFalse(bad.isSuccess());
        assertEquals(78, bad.getExitCode().getValue());
        assertThrows(
                OcxExitedException.class,
                () -> script.answering("", "", 78).configUpdate(new ConfigUpdateArgs()));
        assertThrows(
                OcxFailedException.class,
                () ->
                        script.answering(
                                        ScriptBinary.corpus(
                                                "captured_error_not_found/instance.json"),
                                        "",
                                        79)
                                .configUpdate(new ConfigUpdateArgs()));
    }

    @Test
    void aCommandWithoutAReportIsDoneOnExitZero() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        script.answering("", "", 0).init(new InitArgs());
        assertThrows(
                OcxExitedException.class, () -> script.answering("", "", 2).init(new InitArgs()));
    }

    @Test
    void aStreamedCallWritesTheChildsOutputToTheCallersStreams() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        Ocx ocx = script.answering("streamed-out", "streamed-err", 4);
        Streamed done =
                ocx.exec(
                        new ExecArgs(List.of("tool")),
                        new Stdio(out, err).withStdin(new ByteArrayInputStream(new byte[0])));
        assertEquals(4, done.getExitCode().getValue());
        assertEquals("exec", done.getCommand());
        assertEquals("streamed-out", out.toString(StandardCharsets.UTF_8));
        assertEquals("streamed-err", err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void theStderrHandlerSeesTheHandshakeAndTheCommand() throws IOException {
        List<String> seen = new ArrayList<>();
        Ocx ocx =
                ScriptBinary.in(dir)
                        .answering("{}", "warn", 0)
                        .withEnv("FAKE_VERSION_STDERR", "hello")
                        .withStderrHandler((command, bytes) ->
                                seen.add(
                                        command + ":" + new String(bytes, StandardCharsets.UTF_8)));
        ocx.env();
        assertEquals(List.of("version:hello", "env:warn"), seen);
    }

    @Test
    void aSchemaVersionThatIsNoIntIsAMismatchWithNothingFound() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        String about = ScriptBinary.corpus("captured_about/instance.json");
        for (String version :
                List.of("99999999999", "-1", "1.5", "\"2\"", "null", "99999999999999999999")) {
            Ocx ocx =
                    script.answering(
                            about.replace(
                                    "\"schema_version\": 2", "\"schema_version\": " + version),
                            "",
                            0);
            assertEquals(
                    0,
                    assertThrows(OcxContractMismatchException.class, ocx::about).getFound(),
                    version);
        }
        assertThrows(OcxDecodeException.class, script.answering("[]", "", 0)::about);
    }

    @Test
    void aDocumentThatOnlyLooksLikeAnErrorDocumentIsNeverTakenForOne() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        for (String stdout :
                List.of(
                        "[1]",
                        "{\"command\":\"x\"}",
                        "{\"command\":\"x\",\"exit_code\":1}",
                        "{\"exit_code\":1,\"error\":{}}",
                        "{\"command\":\"x\",\"exit_code\":1,\"error\":{},\"schema_version\":2}")) {
            Ocx ocx = script.answering(stdout, "", 78);
            assertThrows(OcxException.class, () -> ocx.configUpdate(), stdout);
            assertThrows(OcxException.class, () -> ocx.about(), stdout);
        }
    }

    @Test
    void aRawCommandReturnsAFailedRunWhenAnyOfItsReportsDecodes() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        String drift = ScriptBinary.corpus("captured_update_check_drift/instance.json");
        assertEquals(88, script.answering(drift, "", 88).update().getExitCode().getValue());
        assertThrows(
                OcxException.class, script.answering("{\"schema_version\":2}", "", 88)::update);
        assertThrows(OcxException.class, script.answering("not json", "", 88)::update);
    }

    @Test
    void twoThreadsMayRaceForTheHandshake() throws Exception {
        ScriptBinary script = ScriptBinary.in(dir);
        for (int round = 0; round < 8; round++) {
            Ocx ocx = script.current();
            CyclicBarrier start = new CyclicBarrier(2);
            Callable<String> ask =
                    () -> {
                        start.await();
                        return ocx.handshake().getVersion();
                    };
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<String> first = pool.submit(ask);
                Future<String> second = pool.submit(ask);
                assertEquals(first.get(), second.get());
            } finally {
                pool.shutdownNow();
            }
        }
    }
}
