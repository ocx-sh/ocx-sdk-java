package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * C-115, C-118, C-121, C-131 over a real child process: {@link FakeOcx} runs in place of {@code ocx} through
 * {@link TestLaunchers}, so the whole spawn path is exercised.
 */
class FakeChildTest {
    private static final Path BINARY = Path.of("/opt/ocx").toAbsolutePath();
    private static final String SECRET_TEXT = "s3cr3t-bytes";

    @Test
    void versionRefusalSpawnsOnlyTheHandshake() {
        TestLaunchers.Counting launcher = new TestLaunchers.Counting(TestLaunchers.raw("version", "old"));
        Ocx ocx = new Ocx(BINARY, launcher);
        assertThrows(OcxContractMismatchException.class, ocx::about);
        assertEquals(1, launcher.starts().size(), launcher.starts().toString());
        assertTrue(launcher.starts().get(0).isHandshake());

        TestLaunchers.Counting unsupported = new TestLaunchers.Counting(TestLaunchers.raw("version", "none"));
        Ocx old = new Ocx(BINARY, unsupported);
        assertThrows(OcxUnsupportedException.class, old::about);
        assertEquals(1, unsupported.starts().size(), unsupported.starts().toString());
    }

    @Test
    void anArgvRefusalNeverSpawns() {
        TestLaunchers.Counting launcher = TestLaunchers.counting("sleep", "1");
        Ocx ocx = new Ocx(BINARY, launcher);
        assertThrows(OcxInvalidArgumentException.class, () -> ocx.exec(new ExecArgs(List.of())));
        assertEquals(List.of(), launcher.commandStarts());
    }

    @Test
    void secretGoesToStdinOnly() throws IOException {
        TestLaunchers.Counting launcher = TestLaunchers.counting("stdin");
        Ocx ocx = new Ocx(BINARY, launcher);
        Argv argv = ocx.argv("login");
        new LoginArgs().withPasswordStdin(Secret.of(SECRET_TEXT)).push(argv);
        Raw done = ocx.callRaw("login", List.of(), argv);
        assertEquals(SECRET_TEXT, done.getStdoutText(), "the child read the secret on stdin");
        TestLaunchers.Start start = launcher.commandStarts().get(0);
        assertTrue(start.stdinPipe());
        assertFalse(String.join(" ", start.argv()).contains(SECRET_TEXT), "argv leaks the secret");
        for (Map.Entry<String, String> variable : start.environment()) {
            assertFalse(variable.getValue().contains(SECRET_TEXT), "environment variable leaks: " + variable.getKey());
        }
    }

    @Test
    void stdinEndsAtOnceWithoutASecret() {
        TestLaunchers.Counting launcher = TestLaunchers.counting("stdin");
        Ocx ocx = new Ocx(BINARY, launcher);
        Raw done = ocx.callRaw("about", List.of(), ocx.argv("about"));
        assertArrayEquals(new byte[0], done.getStdout());
        assertFalse(launcher.commandStarts().get(0).stdinPipe());
    }

    @Test
    void anErrorDocumentCarriesItsCommand() {
        Ocx ocx = new Ocx(BINARY, TestLaunchers.fake("error-document"));
        OcxFailedException failed = assertThrows(OcxFailedException.class, ocx::about);
        assertEquals("about", failed.getCommand());
        assertEquals("about", failed.getDocument().getCommand());
        assertEquals(79, failed.getExitCode().getValue());
        assertFalse(failed.isRetryable());
    }

    @Test
    void passthroughReturnsTheChildsExit() {
        Ocx ocx = new Ocx(BINARY, TestLaunchers.fakeWith("tool", "text", "10", "3"));
        Raw done = ocx.callPassthrough("exec", ocx.argv("exec"));
        assertEquals(3, done.getExitCode().getValue());
        assertTrue(done.getStdoutText().startsWith("line of text"));
    }

    @Test
    void theStderrHandlerRunsOncePerProcess() {
        List<String> seen = new ArrayList<>();
        Ocx ocx = new Ocx(BINARY, TestLaunchers.fake("error-document"))
                .withStderrHandler((command, bytes) -> seen.add(command + ":" + new String(bytes, StandardCharsets.UTF_8)));
        assertThrows(OcxFailedException.class, ocx::about);
        assertEquals(List.of("version:handshake\n", "about:failed\n"), seen);
        assertThrows(OcxFailedException.class, ocx::about);
        assertEquals(List.of("version:handshake\n", "about:failed\n", "about:failed\n"), seen);
    }

    @Test
    void refusalsCarryTheirData() throws Exception {
        Ocx mismatch = new Ocx(BINARY, TestLaunchers.raw("version", "old"));
        OcxContractMismatchException schema = assertThrows(OcxContractMismatchException.class, mismatch::handshake);
        assertTrue(schema.getSubject().contains("VersionData"), schema.getSubject());
        assertEquals(2, schema.getExpected());
        assertEquals(1, schema.getFound());
        OcxContractMismatchException again = roundTrip(schema);
        assertEquals(schema.getSubject(), again.getSubject());
        assertEquals(schema.getExpected(), again.getExpected());
        assertEquals(schema.getFound(), again.getFound());

        Ocx unsupported = new Ocx(BINARY, TestLaunchers.raw("version", "none"));
        OcxUnsupportedException none = assertThrows(OcxUnsupportedException.class, unsupported::handshake);
        assertEquals("0.6.9", none.getFound());
        assertEquals("0.7.0", none.getMinimum());
        OcxUnsupportedException copy = roundTrip(none);
        assertEquals(none.getFound(), copy.getFound());
        assertEquals(none.getMinimum(), copy.getMinimum());
    }

    private static <T> T roundTrip(T value) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            @SuppressWarnings("unchecked")
            T copy = (T) in.readObject();
            return copy;
        }
    }
}
