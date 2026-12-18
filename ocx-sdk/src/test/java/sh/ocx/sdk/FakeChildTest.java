package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * C-115, C-116, C-118, C-119, C-120, C-121, C-131 over a real child process: {@link FakeOcx} runs in place of {@code ocx} through
 * {@link TestLaunchers}, so the whole spawn path is exercised.
 */
class FakeChildTest {
    private static final Path BINARY = Path.of("/opt/ocx").toAbsolutePath();
    private static final String SECRET_TEXT = "s3cr3t-bytes";
    private static final boolean WINDOWS = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
    private static final Duration GRACE = Duration.ofSeconds(1);
    private static final long WAIT_MILLIS = 20_000L;
    /** Slack on every deadline: a loaded runner schedules the polling thread late. */
    private static final long SLACK_MILLIS = 750L;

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

    // ---- output cap, cancel, interrupt, timeout, tree kill, environment bytes ----

    /** A launcher that keeps the processes it started. */
    private static final class Keeping implements Launcher {
        private final Launcher delegate;
        private final List<Process> processes = new java.util.concurrent.CopyOnWriteArrayList<>();

        Keeping(Launcher delegate) {
            this.delegate = delegate;
        }

        @Override
        public Process start(List<String> argv, List<Map.Entry<String, String>> environment, boolean stdinPipe)
                throws IOException {
            Process process = delegate.start(argv, environment, stdinPipe);
            processes.add(process);
            return process;
        }

        /** The one child of the command, after the handshake child. */
        Process last() {
            return processes.get(processes.size() - 1);
        }
    }

    /** A caller stream that keeps what the child wrote. */
    private static final class Collect extends OutputStream {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        volatile boolean closed;

        @Override
        public synchronized void write(int b) {
            bytes.write(b);
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) {
            bytes.write(b, off, len);
        }

        synchronized String text() {
            return bytes.toString(StandardCharsets.UTF_8);
        }

        synchronized int size() {
            return bytes.size();
        }

        synchronized byte[] all() {
            return bytes.toByteArray();
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    private static void await(String what, BooleanSupplier condition) {
        long deadline = System.nanoTime() + WAIT_MILLIS * 1_000_000L;
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                fail("timed out waiting for " + what);
            }
            Thread.onSpinWait();
            try {
                Thread.sleep(5); // a bounded poll, never the synchronisation itself
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                fail("interrupted while waiting for " + what);
            }
        }
    }

    private static boolean isDead(Process process) {
        try {
            return process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean alive(long pid) {
        return ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false);
    }

    private static void assertDead(String mode, long pid) {
        await(mode + " grandchild " + pid + " to die", () -> !alive(pid));
        assertFalse(alive(pid), mode + ": leaked pid " + pid);
    }

    private static long firstPid(Collect stdout) {
        await("the grandchild pid", () -> stdout.text().contains("\n"));
        return Long.parseLong(stdout.text().lines().findFirst().orElseThrow().trim());
    }

    /** The outcome of one call run on its own thread. */
    private static final class Running {
        final Thread thread;
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        final AtomicReference<Boolean> flag = new AtomicReference<>();
        volatile long endedAt;

        Running(Runnable call) {
            thread = new Thread(() -> {
                try {
                    call.run();
                } catch (Throwable t) {
                    thrown.set(t);
                } finally {
                    flag.set(Thread.currentThread().isInterrupted());
                    endedAt = System.nanoTime();
                }
            }, "fake-child-call");
            thread.setDaemon(true);
            thread.start();
        }

        Throwable finish() {
            await("the call to end", () -> !thread.isAlive());
            assertTrue(thrown.get() != null, "the call returned normally");
            return thrown.get();
        }

        long millisSince(long start) {
            return (endedAt - start) / 1_000_000L;
        }
    }

    @Test
    void outputOverTheCapKillsTheTree() {
        Keeping out = new Keeping(TestLaunchers.fake("flood"));
        Ocx over = new Ocx(BINARY, out).withLimits(Limits.defaults().withMaxStdout(1024));
        OcxOutputTooLargeException stdout = assertThrows(OcxOutputTooLargeException.class, over::env);
        assertEquals("stdout", stdout.getStream());
        assertEquals(1024, stdout.getLimit());
        assertTrue(isDead(out.last()), "stdout flood: the child is still alive");

        Keeping err = new Keeping(TestLaunchers.fake("flood"));
        Ocx noisy = new Ocx(BINARY, err).withLimits(Limits.defaults().withMaxStderr(2048));
        OcxOutputTooLargeException stderr = assertThrows(OcxOutputTooLargeException.class, noisy::env);
        assertEquals("stderr", stderr.getStream());
        assertEquals(2048, stderr.getLimit());
        assertTrue(isDead(err.last()), "stderr flood: the child is still alive");

        // The boundary: exactly the limit passes, one byte over fails. The json tool prints exactly `size` bytes.
        int size = 200;
        Launcher json = TestLaunchers.fakeWith("tool", "json", "" + size, "0");
        List<String> argv = List.of(BINARY.toString(), "env");
        Raw fits = Spawn.run(json, argv, List.of(), null, Limits.defaults().withMaxStdout(size), null, "env");
        assertEquals(size, fits.getStdout().length);
        OcxOutputTooLargeException one = assertThrows(OcxOutputTooLargeException.class,
                () -> Spawn.run(json, argv, List.of(), null, Limits.defaults().withMaxStdout(size - 1), null, "env"));
        assertEquals(size - 1, one.getLimit());
    }

    @Test
    void cancelAndInterruptKillTheTree() {
        for (String mode : List.of("tree", "graceful", "stubborn")) {
            if (mode.equals("stubborn")) {
                Assumptions.assumeFalse(WINDOWS, "stubborn ignores SIGTERM: Unix only");
            }
            for (boolean interrupt : new boolean[] {false, true}) {
                String label = mode + (interrupt ? "/interrupt" : "/token");
                CancelToken token = new CancelToken();
                Collect stdout = new Collect();
                Collect stderr = new Collect();
                Keeping launcher = new Keeping(TestLaunchers.fake(mode));
                Ocx ocx = new Ocx(BINARY, launcher)
                        .withLimits(Limits.defaults().withCancelGrace(GRACE))
                        .withCancel(token);
                Running call = new Running(() -> ocx.exec(new ExecArgs(List.of("x")), new Stdio(stdout, stderr)));
                long pid = mode.equals("tree") ? firstPid(stdout) : -1;
                if (!mode.equals("tree")) {
                    await(label + " ready", () -> stdout.text().contains("ready"));
                }
                Process child = launcher.last();
                long start = System.nanoTime();
                if (interrupt) {
                    call.thread.interrupt();
                } else {
                    token.cancel();
                }
                Throwable thrown = call.finish();
                assertInstanceOf(OcxCancelledException.class, thrown, label);
                long allowed = GRACE.toMillis() + 1000 + SLACK_MILLIS;
                assertTrue(call.millisSince(start) <= allowed, label + ": took " + call.millisSince(start) + " ms, allowed " + allowed);
                assertEquals(interrupt, call.flag.get(), label + ": the thread's interrupt flag");
                assertTrue(isDead(child), label + ": the child is still alive");
                if (pid > 0) {
                    assertDead(label, pid);
                }
                if (mode.equals("graceful") && !WINDOWS) {
                    String text = stdout.text() + stderr.text();
                    assertTrue(stderr.text().contains("hook-stderr"), label + ": the shutdown hook did not finish its writes: " + text);
                }
            }
        }
    }

    @Test
    void aTimeoutEndsTheCall() {
        Keeping launcher = new Keeping(TestLaunchers.fake("sleep"));
        Ocx ocx = new Ocx(BINARY, launcher)
                .withLimits(Limits.defaults().withCancelGrace(GRACE).withTimeout(Duration.ofMillis(500)));
        long start = System.nanoTime();
        OcxTimedOutException timed = assertThrows(OcxTimedOutException.class, ocx::env);
        long took = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(Duration.ofMillis(500), timed.getTimeout());
        assertTrue(took <= 500 + GRACE.toMillis() + 1000 + SLACK_MILLIS, "took " + took + " ms");
        assertTrue(isDead(launcher.last()), "the child is still alive");
    }

    @Test
    void heldPipeKillsTheSnapshot() {
        long allowed = Math.max(GRACE.toMillis(), 1000) + SLACK_MILLIS;
        // buffered call
        Collect pidLine = new Collect();
        Ocx buffered = new Ocx(BINARY, holding()).withLimits(Limits.defaults().withCancelGrace(GRACE));
        long start = System.nanoTime();
        OcxSpawnException held = assertThrows(OcxSpawnException.class, buffered::env);
        long took = (System.nanoTime() - start) / 1_000_000L;
        assertTrue(took <= allowed + 1000, "buffered: took " + took + " ms");
        assertTrue(held.getMessage() != null);

        // stream call
        Ocx streamed = new Ocx(BINARY, holding()).withLimits(Limits.defaults().withCancelGrace(GRACE));
        Running call = new Running(() -> streamed.exec(new ExecArgs(List.of("x")), new Stdio(pidLine, new Collect())));
        long begun = System.nanoTime();
        Throwable thrown = call.finish();
        assertInstanceOf(OcxSpawnException.class, thrown, "stream");
        assertTrue(call.millisSince(begun) <= allowed + 1000, "stream: took " + call.millisSince(begun) + " ms");
        assertDead("daemon/stream", firstPid(pidLine));
    }

    @Test
    void inheritedBytesReachTheChild() throws Exception {
        Assumptions.assumeFalse(WINDOWS, "the byte-exact environment case needs /usr/bin/env: Unix only");
        ProcessBuilder fork = new ProcessBuilder("/bin/sh", "-c",
                "exec /usr/bin/env \"OCX_PROBE=a$(printf '\\351')b\" \"$0\" \"$@\"",
                FakeOcx.javaBinary(), "-cp", System.getProperty("java.class.path"), Probe.class.getName());
        fork.redirectErrorStream(false);
        Process process = fork.start();
        byte[] out = process.getInputStream().readAllBytes();
        byte[] err = process.getErrorStream().readAllBytes();
        assertEquals(0, process.waitFor(), new String(err, StandardCharsets.UTF_8));
                byte[] wanted = {'O', 'C', 'X', '_', 'P', 'R', 'O', 'B', 'E', '=', 'a', (byte) 0xE9, 'b', '\n'};
        assertTrue(indexOf(out, wanted) >= 0, "the child did not read the inherited bytes: " + new String(out, StandardCharsets.ISO_8859_1).replace('\0', '|'));
    }

    private static int indexOf(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    /**
     * The held-pipe child: prints the pid of a grandchild that keeps the inherited pipes for far longer than the
     * drain window, then exits 0.
     */
    public static final class Holder {
        private Holder() {}

        public static void main(String[] args) throws Exception {
            Process held = new ProcessBuilder(FakeOcx.javaBinary(), "-cp", System.getProperty("java.class.path"),
                    FakeOcx.class.getName(), "hold", "30000").inheritIO().start();
            System.out.println(held.pid());
            System.out.flush();
        }
    }

    private static Launcher holding() {
        ProcessLauncher real = new ProcessLauncher();
        return (argv, environment, stdinPipe) -> {
            List<String> line = new ArrayList<>(List.of(FakeOcx.javaBinary(), "-cp", System.getProperty("java.class.path")));
            boolean handshake = new TestLaunchers.Start(argv, environment, stdinPipe).isHandshake();
            if (handshake) {
                line.addAll(List.of(FakeOcx.class.getName(), "version", "--"));
            } else {
                line.addAll(List.of(Holder.class.getName(), "--"));
            }
            line.addAll(argv.subList(1, argv.size()));
            return real.start(line, environment, stdinPipe);
        };
    }

    /**
     * Runs in the forked JVM: the command child is {@code /usr/bin/env}, which prints the bytes it received. The JDK
     * decodes every name as text, so only a child that is not a JVM shows the bytes unchanged.
     */
    public static final class Probe {
        private Probe() {}

        public static void main(String[] args) throws IOException {
            Launcher handshake = TestLaunchers.fake("env");
            ProcessLauncher real = new ProcessLauncher();
            Launcher printing = (argv, environment, stdinPipe) -> new TestLaunchers.Start(argv, environment, stdinPipe).isHandshake()
                    ? handshake.start(argv, environment, stdinPipe)
                    : real.start(List.of("/usr/bin/env"), environment, stdinPipe);
            Ocx ocx = new Ocx(BINARY, printing);
            System.out.write(ocx.callRaw("env", List.of(), ocx.argv("env")).getStdout());
            System.out.flush();
        }
    }

    // ---- stream forwarding, stdin and the held head ----

    private static void streamEnds(Running call, String label) {
        await(label + " to end", () -> !call.thread.isAlive());
        assertEquals(null, call.thrown.get(), label);
    }

    @Test
    @Timeout(90)
    void streamForwardsWhileTheChildRuns(@TempDir Path dir) throws IOException {
        Path marker = dir.resolve("go");
        List<String> handled = new ArrayList<>();
        Ocx base = new Ocx(BINARY, TestLaunchers.fakeWith("chunks", marker.toString()))
                .withStderrHandler((command, bytes) -> handled.add(command));
        base.handshake(); // the 4 KiB version document would pass a 1 KiB cap; the derived client shares this cache
        Ocx ocx = base.withLimits(Limits.defaults().withMaxStdout(1024));
        Collect stdout = new Collect();
        Collect stderr = new Collect();
        AtomicReference<Streamed> result = new AtomicReference<>();
        Running call = new Running(() -> result.set(ocx.exec(new ExecArgs(List.of("x")), new Stdio(stdout, stderr))));
        await("the first 64 KiB on stdout", () -> stdout.size() >= 64 * 1024 || !call.thread.isAlive());
        assertEquals(null, call.thrown.get(), "the call ended before the marker");
        Files.createFile(marker);
        streamEnds(call, "the stream call");
        int expected = 64 * 1024 + 64 * 64 * 1024;
        for (Collect sink : List.of(stdout, stderr)) {
            byte[] bytes = sink.all();
            assertEquals(expected, bytes.length);
            for (byte b : bytes) {
                if (b != 'a') {
                    fail("a forwarded byte differs");
                }
            }
            assertFalse(sink.closed, "the caller's stream was closed");
        }
        assertEquals(List.of("version"), handled);
        assertEquals(0, result.get().getExitCode().getValue());
    }

    @Test
    @Timeout(60)
    void streamStdinReachesTheChild() {
        byte[] input = new byte[1024 * 1024];
        new java.util.Random(7).nextBytes(input);
        Ocx echo = new Ocx(BINARY, TestLaunchers.fake("stdin"));
        Collect stdout = new Collect();
        echo.exec(new ExecArgs(List.of("x")), new Stdio(stdout, new Collect()).withStdin(new ByteArrayInputStream(input)));
        assertArrayEquals(input, stdout.all());

        Collect none = new Collect();
        echo.exec(new ExecArgs(List.of("x")), new Stdio(none, new Collect()));
        assertEquals(0, none.size());

        TestLaunchers.Counting counting = TestLaunchers.counting("stdin");
        Ocx ocx = new Ocx(BINARY, counting);
        Argv argv = ocx.argv("exec");
        argv.secret("password-stdin", Secret.of(SECRET_TEXT));
        Stdio both = new Stdio(new Collect(), new Collect()).withStdin(new ByteArrayInputStream(input));
        assertThrows(OcxInvalidArgumentException.class, () -> ocx.callStream("exec", List.of(), argv, both));
        assertEquals(List.of(), counting.commandStarts());
    }

    @Test
    @Timeout(90)
    void streamHeadSeparatesOcxFromTool(@TempDir Path dir) throws IOException {
        Collect own = new Collect();
        Ocx failing = new Ocx(BINARY, TestLaunchers.fake("error-document"));
        OcxFailedException failed = assertThrows(OcxFailedException.class,
                () -> failing.exec(new ExecArgs(List.of("x")), new Stdio(own, new Collect())));
        assertEquals(79, failed.getExitCode().getValue());
        assertEquals(0, own.size(), "an ocx error document reached the caller");

        Collect foreign = new Collect();
        Streamed streamed = new Ocx(BINARY, TestLaunchers.fakeWith("error-document", "3"))
                .exec(new ExecArgs(List.of("x")), new Stdio(foreign, new Collect()));
        assertEquals(3, streamed.getExitCode().getValue());
        assertTrue(foreign.text().contains("build_receipt_not_found"), foreign.text());

        Collect json = new Collect();
        int size = 70 * 1024;
        Streamed big = new Ocx(BINARY, TestLaunchers.fakeWith("tool", "json", "" + size, "3"))
                .exec(new ExecArgs(List.of("x")), new Stdio(json, new Collect()));
        assertEquals(3, big.getExitCode().getValue());
        assertEquals(size, json.size());

        String lines = "{\"n\":1}\n{\"n\":2}\n";
        Path ndMarker = dir.resolve("nd");
        Collect nd = new Collect();
        Ocx ndOcx = new Ocx(BINARY, TestLaunchers.fakeWith("tool", "ndjson", "0", "3", ndMarker.toString()));
        AtomicReference<Streamed> ndDone = new AtomicReference<>();
        Running ndCall = new Running(() -> ndDone.set(ndOcx.exec(new ExecArgs(List.of("x")), new Stdio(nd, new Collect()))));
        await("both ndjson lines", () -> nd.text().equals(lines));
        Files.createFile(ndMarker);
        streamEnds(ndCall, "the ndjson call");
        assertEquals(3, ndDone.get().getExitCode().getValue());

        int textSize = 100;
        int textBytes = ((textSize + 12) / 13) * 13;
        Path textMarker = dir.resolve("text");
        Collect text = new Collect();
        Ocx textOcx = new Ocx(BINARY, TestLaunchers.fakeWith("tool", "text", "" + textSize, "3", textMarker.toString()));
        AtomicReference<Streamed> textDone = new AtomicReference<>();
        Running textCall = new Running(
                () -> textDone.set(textOcx.exec(new ExecArgs(List.of("x")), new Stdio(text, new Collect()))));
        await("the text", () -> text.size() >= textBytes);
        Files.createFile(textMarker);
        streamEnds(textCall, "the text call");
        assertEquals(3, textDone.get().getExitCode().getValue());
        assertEquals(textBytes, text.size());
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
