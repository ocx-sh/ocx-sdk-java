package sh.ocx.sdk.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.ExecArgs;
import sh.ocx.sdk.Limits;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxCancelledException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.OcxOutputTooLargeException;
import sh.ocx.sdk.OcxSpawnException;
import sh.ocx.sdk.OcxTimedOutException;
import sh.ocx.sdk.Stdio;

/** The wait loop, the limits and the stream pumps, run against a script that sleeps, floods or holds its pipes. */
@Timeout(60)
class ProcessCoverageTest {
    private static final ExecArgs TOOL = new ExecArgs(List.of("tool"));

    @TempDir Path dir;

    private Ocx sleeper(ScriptBinary script) throws IOException {
        return script.answering("", "", 0).withEnv("FAKE_SLEEP", "30");
    }

    private static Stdio discard() {
        return new Stdio(OutputStream.nullOutputStream(), OutputStream.nullOutputStream());
    }

    private static void after(long millis, Runnable action) {
        Thread thread =
                new Thread(() -> {
                    try {
                        Thread.sleep(millis);
                    } catch (InterruptedException e) {
                        return;
                    }
                    action.run();
                });
        thread.setDaemon(true);
        thread.start();
    }

    @Test
    void aCancelledTokenEndsABufferedCall() throws IOException {
        Ocx ocx = sleeper(ScriptBinary.in(dir));
        CancelToken token = new CancelToken();
        after(500, token::cancel);
        assertThrows(OcxCancelledException.class, () -> ocx.withCancel(token).exec(TOOL));
        assertTrue(token.isCancelled());
    }

    @Test
    void aCancelledTokenEndsAStreamedCall() throws IOException {
        Ocx ocx = sleeper(ScriptBinary.in(dir));
        CancelToken token = new CancelToken();
        after(500, token::cancel);
        assertThrows(
                OcxCancelledException.class, () -> ocx.withCancel(token).exec(TOOL, discard()));
    }

    @Test
    void theTimeoutEndsABufferedAndAStreamedCall() throws IOException {
        Ocx ocx =
                sleeper(ScriptBinary.in(dir))
                        .withLimits(Limits.defaults().withTimeout(Duration.ofMillis(500)));
        assertEquals(
                Duration.ofMillis(500),
                assertThrows(OcxTimedOutException.class, () -> ocx.exec(TOOL)).getTimeout());
        assertThrows(OcxTimedOutException.class, () -> ocx.exec(TOOL, discard()));
    }

    @Test
    void anInterruptEndsTheCallAndKeepsTheFlag() throws IOException {
        Ocx ocx = sleeper(ScriptBinary.in(dir));
        Thread caller = Thread.currentThread();
        try {
            after(500, caller::interrupt);
            assertThrows(OcxCancelledException.class, () -> ocx.exec(TOOL));
            assertTrue(Thread.interrupted(), "the interrupt flag is set again");
            after(500, caller::interrupt);
            assertThrows(OcxCancelledException.class, () -> ocx.exec(TOOL, discard()));
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void anOutputPastTheLimitIsRefused() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        Ocx big = script.answering("x".repeat(500), "y".repeat(500), 0);
        OcxOutputTooLargeException out =
                assertThrows(
                        OcxOutputTooLargeException.class,
                        () -> big.withLimits(Limits.defaults().withMaxStdout(10)).exec(TOOL));
        assertEquals("stdout", out.getStream());
        assertEquals(10, out.getLimit());
        OcxOutputTooLargeException err =
                assertThrows(
                        OcxOutputTooLargeException.class,
                        () -> big.withLimits(Limits.defaults().withMaxStderr(10)).exec(TOOL));
        assertEquals("stderr", err.getStream());
    }

    /**
     * The JDK swaps the pipe of an exited child for its buffered bytes unless a reader is blocked in a read at that
     * moment, so a child that exits before the SDK's reader threads block reports no held pipe. The script therefore
     * exits only after both readers block in a read, which {@link #releaseWhenTheReadersBlock} signals.
     */
    @Test
    void aPipeThatStaysOpenAfterTheExitIsAnError() throws IOException {
        Ocx buffered = heldPipe("buffered");
        OcxSpawnException held = assertThrows(OcxSpawnException.class, () -> buffered.exec(TOOL));
        assertTrue(held.getMessage().contains("stayed open"), held.getMessage());
        Ocx streamed = heldPipe("streamed");
        assertThrows(OcxSpawnException.class, () -> streamed.exec(TOOL, discard()));
    }

    /** A script that holds its pipes and exits when {@link #releaseWhenTheReadersBlock} releases it. */
    private Ocx heldPipe(String name) throws IOException {
        Path ready = dir.resolve(name + ".ready");
        Path release = dir.resolve(name + ".release");
        releaseWhenTheReadersBlock(ready, release);
        return ScriptBinary.in(dir)
                .answering("", "", 0)
                .withEnv("FAKE_BACKGROUND", "20")
                .withEnv("FAKE_READY", ready.toString())
                .withEnv("FAKE_RELEASE", release.toString());
    }

    /** Creates {@code release} once {@code ready} exists and the stdout and stderr readers are blocked in a read. */
    private static void releaseWhenTheReadersBlock(Path ready, Path release) {
        Thread watcher =
                new Thread(() -> {
                    long deadline = System.nanoTime() + 20_000_000_000L;
                    try {
                        while (System.nanoTime() < deadline
                                && !(Files.exists(ready)
                                        && blockedInRead("ocx-sdk-stdout-")
                                        && blockedInRead("ocx-sdk-stderr-"))) {
                            Thread.sleep(5); // a bounded poll, never the synchronisation itself
                        }
                        Files.createFile(release);
                    } catch (IOException | InterruptedException ended) {
                        // the script gives up waiting on its own, and the test then fails on the
                        // missing exception
                    }
                });
        watcher.setDaemon(true);
        watcher.start();
    }

    private static boolean blockedInRead(String threadNamePrefix) {
        return Thread.getAllStackTraces().entrySet().stream()
                .filter(entry -> entry.getKey().getName().startsWith(threadNamePrefix))
                .anyMatch(entry ->
                        java.util.Arrays.stream(entry.getValue())
                                .anyMatch(frame ->
                                        frame.getClassName().equals("java.io.FileInputStream")
                                                && frame.getMethodName().startsWith("read")));
    }

    @Test
    void aStreamedCallPassesOutputAndStdinThrough() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        Path received = dir.resolve("stdin-copy");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        Ocx ocx = script.answering("[1, 2]", "e", 0).withEnv("FAKE_STDIN_TO", received.toString());
        var done =
                ocx.exec(
                        TOOL,
                        new Stdio(out, err)
                                .withStdin(
                                        new ByteArrayInputStream(
                                                "hello".getBytes(StandardCharsets.UTF_8))));
        assertEquals(0, done.getExitCode().getValue());
        assertEquals("[1, 2]", out.toString(StandardCharsets.UTF_8));
        assertEquals("e", err.toString(StandardCharsets.UTF_8));
        assertEquals("hello", Files.readString(received));
    }

    @Test
    void aStreamedStdoutIsHeldWhenItCouldBeThisCommandsErrorDocument() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        String document =
                ScriptBinary.corpus("captured_error_not_found/instance.json")
                        .replace("package receipt", "exec");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThrows(
                OcxFailedException.class,
                () ->
                        script.answering(document, "", 79)
                                .exec(TOOL, new Stdio(out, OutputStream.nullOutputStream())));
        assertEquals(0, out.size(), "a withheld document is not written");

        ByteArrayOutputStream other = new ByteArrayOutputStream();
        script.answering(document, "", 80)
                .exec(TOOL, new Stdio(other, OutputStream.nullOutputStream()));
        assertEquals(
                document,
                other.toString(StandardCharsets.UTF_8),
                "another exit status passes it on");

        ByteArrayOutputStream foreign = new ByteArrayOutputStream();
        String notOurs = document.replace("\"exec\"", "\"env\"");
        script.answering(notOurs, "", 79)
                .exec(TOOL, new Stdio(foreign, OutputStream.nullOutputStream()));
        assertEquals(
                notOurs,
                foreign.toString(StandardCharsets.UTF_8),
                "another command's document passes it on");

        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        script.answering("{\"a\":1}", "", 3)
                .exec(TOOL, new Stdio(plain, OutputStream.nullOutputStream()));
        assertEquals("{\"a\":1}", plain.toString(StandardCharsets.UTF_8));
    }

    @Test
    void aFailingCallerStreamEndsTheCall() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        Ocx ocx = script.answering("output", "", 0);
        OutputStream broken =
                new OutputStream() {
                    @Override
                    public void write(int value) throws IOException {
                        throw new IOException("sink is full");
                    }
                };
        OcxSpawnException sink =
                assertThrows(
                        OcxSpawnException.class,
                        () -> ocx.exec(TOOL, new Stdio(broken, OutputStream.nullOutputStream())));
        assertInstanceOf(IOException.class, sink.getCause());
        InputStream source =
                new InputStream() {
                    @Override
                    public int read() throws IOException {
                        throw new IOException("source is gone");
                    }

                    @Override
                    public int read(byte[] buffer, int from, int length) throws IOException {
                        throw new IOException("source is gone");
                    }
                };
        Ocx slow = ocx.withEnv("FAKE_SLEEP", "30");
        OcxSpawnException input =
                assertThrows(
                        OcxSpawnException.class,
                        () -> slow.exec(TOOL, discard().withStdin(source)));
        assertFalse(input.getMessage().isEmpty());
    }
}
