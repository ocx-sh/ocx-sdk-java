package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonException;
import sh.ocx.sdk.types.ErrorDocument;

/** C-121, C-122, C-131, C-134 over the twelve exception classes, built through their package-private constructors. */
class ErrorFamilyTest {
    private static ErrorDocument document(String exitCode, String retryable) {
        return ErrorDocument.fromJson(
                Json.parse(
                        "{\"schema_version\":2,\"command\":\"about\",\"exit_code\":"
                                + exitCode
                                + ",\"error\":{\"kind\":\"not_found\",\"detail\":\"build_receipt_not_found\","
                                + "\"message\":\"gone\",\"retryable\":"
                                + retryable
                                + ",\"context\":{}}}"));
    }

    private static <T> T roundTrip(T value) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            @SuppressWarnings("unchecked")
            T copy = (T) in.readObject();
            return copy;
        }
    }

    @Test
    void exceptionsSurviveSerialization() throws Exception {
        OcxFailedException failed = OcxFailedException.of(document("79", "false"));
        OcxFailedException failedCopy = roundTrip(failed);
        assertEquals(failed.getExitCode(), failedCopy.getExitCode());
        assertEquals(failed.getCategory(), failedCopy.getCategory());
        assertEquals(failed.getDetail(), failedCopy.getDetail());
        assertEquals(failed.getDocument(), failedCopy.getDocument());
        assertEquals("about", failedCopy.getCommand());
        assertFalse(failedCopy.isRetryable());
        OcxFailedException retryable = roundTrip(OcxFailedException.of(document("75", "true")));
        assertTrue(retryable.isRetryable());
        assertEquals(failed.getMessage(), failedCopy.getMessage());

        OcxContractMismatchException mismatch =
                new OcxContractMismatchException("VersionData", "version", 2, 1);
        OcxContractMismatchException mismatchCopy = roundTrip(mismatch);
        assertEquals("VersionData", mismatchCopy.getSubject());
        assertEquals(2, mismatchCopy.getExpected());
        assertEquals(1, mismatchCopy.getFound());
        assertEquals("version", mismatchCopy.getCommand());
        assertFalse(mismatchCopy.isRetryable());

        OcxUnsupportedException unsupported = new OcxUnsupportedException("0.6.9");
        OcxUnsupportedException unsupportedCopy = roundTrip(unsupported);
        assertEquals("0.6.9", unsupportedCopy.getFound());
        assertEquals(unsupported.getMinimum(), unsupportedCopy.getMinimum());

        OcxExitedException exited =
                new OcxExitedException(75, "oops".getBytes(StandardCharsets.UTF_8), "about");
        OcxExitedException exitedCopy = roundTrip(exited);
        assertEquals(75, exitedCopy.getStatus());
        assertArrayEquals(exited.getStderr(), exitedCopy.getStderr());
        assertEquals("about", exitedCopy.getCommand());
        assertTrue(exitedCopy.isRetryable());
        assertFalse(roundTrip(new OcxExitedException(1, new byte[0], "about")).isRetryable());
        assertNull(roundTrip(new OcxExitedException(null, new byte[0], "about")).getStatus());

        OcxBinaryNotFoundException missing = roundTrip(new OcxBinaryNotFoundException("/a:/b"));
        assertEquals("/a:/b", missing.getSearched());

        OcxInvalidArgumentException invalid =
                roundTrip(new OcxInvalidArgumentException("arg", "why"));
        assertEquals("arg", invalid.getArg());
        assertEquals("why", invalid.getReason());

        OcxTimedOutException timedOut =
                roundTrip(new OcxTimedOutException(Duration.ofSeconds(3), "exec"));
        assertEquals(Duration.ofSeconds(3), timedOut.getTimeout());
        assertEquals("exec", timedOut.getCommand());

        OcxOutputTooLargeException large =
                roundTrip(new OcxOutputTooLargeException("stderr", 10L, "exec"));
        assertEquals("stderr", large.getStream());
        assertEquals(10L, large.getLimit());

        OcxSpawnException spawn =
                roundTrip(new OcxSpawnException("no exec", "exec", new java.io.IOException("io")));
        assertEquals("exec", spawn.getCommand());
        assertEquals("io", Objects.requireNonNull(spawn.getCause()).getMessage());

        OcxDecodeException decode =
                roundTrip(new OcxDecodeException("about", new JsonException("bad")));
        assertEquals("about", decode.getCommand());
        assertEquals(JsonException.class, Objects.requireNonNull(decode.getCause()).getClass());

        OcxCancelledException cancelled = roundTrip(OcxCancelledException.of(null));
        assertNull(cancelled.getCause());
    }

    @Test
    void cancelledOfCarriesItsCause() throws Exception {
        InterruptedException cause = new InterruptedException("stop");
        OcxCancelledException cancelled = OcxCancelledException.of(cause);
        assertSame(cause, cancelled.getCause());
        assertNull(OcxCancelledException.of(null).getCause());
        assertFalse(cancelled.isRetryable());

        assertFalse(Thread.currentThread().isInterrupted());
        OcxCancelledException.of(cause);
        assertFalse(Thread.currentThread().isInterrupted());
        Thread.currentThread().interrupt();
        try {
            OcxCancelledException.of(cause);
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }

        OcxCancelledException copy = roundTrip(cancelled);
        assertEquals(
                InterruptedException.class, Objects.requireNonNull(copy.getCause()).getClass());
        assertEquals("stop", Objects.requireNonNull(copy.getCause()).getMessage());
        assertNull(roundTrip(OcxCancelledException.of(null)).getCause());

        assertEquals(0, OcxCancelledException.class.getConstructors().length);
    }

    /** Every read form of the message field: a call, a method reference, the localized variant. */
    private static final Pattern MESSAGE_READ =
            Pattern.compile("getMessage\\s*\\(|::\\s*getMessage|getLocalizedMessage");

    private static List<Path> javaFiles(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        }
    }

    private static List<String> messageReads(Path root) throws IOException {
        List<String> hits = new ArrayList<>();
        for (Path file : javaFiles(root)) {
            if (MESSAGE_READ.matcher(Files.readString(file)).find()) {
                hits.add(file.toString());
            }
        }
        return hits;
    }

    @Test
    void noMessageReadsOutsideGeneratedCode() throws IOException {
        String property = System.getProperty("ocx.main.java.dir");
        assertTrue(
                property != null && !property.isEmpty(),
                "ocx.main.java.dir is not set by the build");
        Path main = Path.of(property);
        assertTrue(Files.isDirectory(main), main.toAbsolutePath().toString());
        // Floor: an empty or moved tree is not a pass. The scan covers the module descriptor today
        // and
        // grows with the hand-written session, retry and provision packages of T4.
        assertTrue(
                javaFiles(main).stream().anyMatch(p -> p.endsWith("module-info.java")),
                "the scan did not reach module-info.java under " + main.toAbsolutePath());
        assertEquals(List.of(), messageReads(main));
    }

    @Test
    void messageScanFindsEveryReadForm(@TempDir Path root) throws IOException {
        List<String> forms =
                List.of(
                        "e.getMessage()",
                        "e.getMessage ()",
                        "map(Throwable::getMessage)",
                        "map(Throwable :: getMessage)",
                        "e.getLocalizedMessage()");
        for (int i = 0; i < forms.size(); i++) {
            Files.writeString(
                    root.resolve("F" + i + ".java"),
                    "class F" + i + " { Object m(Throwable e) { return " + forms.get(i) + "; } }");
        }
        Files.writeString(
                root.resolve("Clean.java"), "class Clean { int code(int c) { return c; } }");
        assertEquals(forms.size(), messageReads(root).size());
    }
}
