package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * C-115, C-116, C-118, C-119, C-120, C-121, C-131 over a real child process: {@link FakeOcx} runs in place of {@code ocx} through
 * {@link TestLaunchers}, so the whole spawn path is exercised.
 */
@Timeout(120) // a hang guard for every test; the longer ones below set their own
class FakeChildTest {
    private static final Path BINARY = Path.of("/opt/ocx").toAbsolutePath();
    private static final String SECRET_TEXT = "s3cr3t-bytes";
    private static final boolean WINDOWS =
            System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
    private static final Duration GRACE = Duration.ofSeconds(1);
    private static final long WAIT_MILLIS = 20_000L;

    /** How long the holder child outlives its fork, so the periodic refresh sees the grandchild. */
    private static final long LINGER_MILLIS = 1_500L;

    /**
     * Slack on every deadline. A bound only has to tell a call that ends from a call that hangs, so it is generous: a
     * machine under load schedules the polling thread and the reaper of the JDK seconds late.
     */
    private static final long SLACK_MILLIS = 5_000L;

    @Test
    void versionRefusalSpawnsOnlyTheHandshake() {
        TestLaunchers.Counting launcher =
                new TestLaunchers.Counting(TestLaunchers.raw("version", "old"));
        Ocx ocx = new Ocx(BINARY, launcher);
        assertThrows(OcxContractMismatchException.class, ocx::about);
        assertEquals(1, launcher.starts().size(), launcher.starts().toString());
        assertTrue(launcher.starts().get(0).isHandshake());

        TestLaunchers.Counting unsupported =
                new TestLaunchers.Counting(TestLaunchers.raw("version", "none"));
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
            assertFalse(
                    variable.getValue().contains(SECRET_TEXT),
                    "environment variable leaks: " + variable.getKey());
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
        Ocx ocx = new Ocx(BINARY, TestLaunchers.fakeWith("error-document", "79", "about"));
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
        Ocx ocx =
                new Ocx(BINARY, TestLaunchers.fakeWith("error-document", "79", "about"))
                        .withStderrHandler((command, bytes) ->
                                seen.add(
                                        command + ":" + new String(bytes, StandardCharsets.UTF_8)));
        assertThrows(OcxFailedException.class, ocx::about);
        assertEquals(List.of("version:handshake\n", "about:failed\n"), seen);
        assertThrows(OcxFailedException.class, ocx::about);
        assertEquals(List.of("version:handshake\n", "about:failed\n", "about:failed\n"), seen);
    }

    @Test
    void refusalsCarryTheirData() throws Exception {
        Ocx mismatch = new Ocx(BINARY, TestLaunchers.raw("version", "old"));
        OcxContractMismatchException schema =
                assertThrows(OcxContractMismatchException.class, mismatch::handshake);
        assertTrue(schema.getSubject().contains("VersionData"), schema.getSubject());
        assertEquals(2, schema.getExpected());
        assertEquals(1, schema.getFound());
        OcxContractMismatchException again = roundTrip(schema);
        assertEquals(schema.getSubject(), again.getSubject());
        assertEquals(schema.getExpected(), again.getExpected());
        assertEquals(schema.getFound(), again.getFound());

        Ocx unsupported = new Ocx(BINARY, TestLaunchers.raw("version", "none"));
        OcxUnsupportedException none =
                assertThrows(OcxUnsupportedException.class, unsupported::handshake);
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
        private final Map<Process, java.util.concurrent.CompletableFuture<Long>> exits =
                new ConcurrentHashMap<>();

        Keeping(Launcher delegate) {
            this.delegate = delegate;
        }

        @Override
        public Process start(
                List<String> argv, List<Map.Entry<String, String>> environment, boolean stdinPipe)
                throws IOException {
            return keep(delegate.start(argv, environment, stdinPipe));
        }

        @Override
        public Process start(
                List<String> argv,
                List<Map.Entry<String, String>> environment,
                boolean stdinPipe,
                Path directory)
                throws IOException {
            return keep(delegate.start(argv, environment, stdinPipe, directory));
        }

        private Process keep(Process process) {
            processes.add(process);
            exits.put(process, process.onExit().thenApply(ended -> System.nanoTime()));
            return process;
        }

        /** When the JDK learned that the process had exited, in {@link System#nanoTime} units. */
        long exitedAt(Process process) {
            try {
                return java.util.Objects.requireNonNull(exits.get(process))
                        .get(WAIT_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (java.util.concurrent.ExecutionException
                    | java.util.concurrent.TimeoutException e) {
                throw new AssertionError("no exit of process " + process.pid(), e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AssertionError("interrupted", e);
            }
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

    private static long pidOf(Path pidFile) throws IOException {
        assertTrue(Files.exists(pidFile), "the holder wrote no pid file " + pidFile);
        return Long.parseLong(Files.readString(pidFile).trim());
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
            thread =
                    new Thread(
                            () -> {
                                try {
                                    call.run();
                                } catch (Throwable t) {
                                    thrown.set(t);
                                } finally {
                                    flag.set(Thread.currentThread().isInterrupted());
                                    endedAt = System.nanoTime();
                                }
                            },
                            "fake-child-call");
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

    /**
     * A client whose handshake has run before a limit is set. The handshake runs under the limits of the client that
     * first needs it, so a test that caps the output below the 4 KiB version document warms the client first.
     */
    private static Ocx warmed(Launcher launcher) {
        Ocx base = new Ocx(BINARY, launcher);
        base.handshake();
        return base;
    }

    @Test
    void theLimitsBindTheHandshakeOfAClientThatHasNotRunIt() {
        // The 4 KiB version document does not fit a 1 KiB cap: a cold client fails on its
        // handshake.
        Keeping cold = new Keeping(TestLaunchers.fake("flood"));
        OcxOutputTooLargeException tooLarge =
                assertThrows(
                        OcxOutputTooLargeException.class,
                        new Ocx(BINARY, cold).withLimits(Limits.defaults().withMaxStdout(1024))
                                ::env);
        assertEquals("version", tooLarge.getCommand());
        assertEquals("stdout", tooLarge.getStream());
        assertEquals(1, cold.processes.size(), "only the handshake child ran");

        // withLimits keeps the cached handshake of its origin, so a warmed client runs its command.
        Ocx capped =
                warmed(TestLaunchers.fakeWith("tool", "json", "200", "0"))
                        .withLimits(Limits.defaults().withMaxStdout(1024));
        assertEquals(
                200, capped.callRaw("exec", List.of(), capped.argv("exec")).getStdout().length);
    }

    @Test
    void outputOverTheCapKillsTheTree() {
        // Warmed, so the 1 KiB cap applies to the command and not to the handshake.
        Keeping out = new Keeping(TestLaunchers.fake("flood"));
        Ocx over = warmed(out).withLimits(Limits.defaults().withMaxStdout(1024));
        OcxOutputTooLargeException stdout =
                assertThrows(OcxOutputTooLargeException.class, over::env);
        assertEquals("stdout", stdout.getStream());
        assertEquals(1024, stdout.getLimit());
        assertEquals(2, out.processes.size(), "the handshake child and the flood child");
        assertTrue(isDead(out.last()), "stdout flood: the child is still alive");

        Keeping err = new Keeping(TestLaunchers.fake("flood"));
        Ocx noisy = warmed(err).withLimits(Limits.defaults().withMaxStderr(2048));
        OcxOutputTooLargeException stderr =
                assertThrows(OcxOutputTooLargeException.class, noisy::env);
        assertEquals("stderr", stderr.getStream());
        assertEquals(2048, stderr.getLimit());
        assertEquals(2, err.processes.size(), "the handshake child and the flood child");
        assertTrue(isDead(err.last()), "stderr flood: the child is still alive");

        // The boundary: exactly the limit passes, one byte over fails. The json tool prints exactly
        // `size` bytes.
        int size = 200;
        Launcher json = TestLaunchers.fakeWith("tool", "json", "" + size, "0");
        List<String> argv = List.of(BINARY.toString(), "env");
        Raw fits =
                Spawn.run(
                        json,
                        argv,
                        List.of(),
                        null,
                        Limits.defaults().withMaxStdout(size),
                        null,
                        "env");
        assertEquals(size, fits.getStdout().length);
        OcxOutputTooLargeException one =
                assertThrows(
                        OcxOutputTooLargeException.class,
                        () ->
                                Spawn.run(
                                        json,
                                        argv,
                                        List.of(),
                                        null,
                                        Limits.defaults().withMaxStdout(size - 1),
                                        null,
                                        "env"));
        assertEquals(size - 1, one.getLimit());
    }

    @Test
    @Timeout(240)
    void cancelAndInterruptKillTheTree(@TempDir Path dir) {
        for (String mode : List.of("tree", "graceful", "stubborn")) {
            if (mode.equals("stubborn")) {
                Assumptions.assumeFalse(WINDOWS, "stubborn ignores SIGTERM: Unix only");
            }
            for (boolean interrupt : new boolean[] {false, true}) {
                String label = mode + (interrupt ? "/interrupt" : "/token");
                Path marker = dir.resolve(label.replace('/', '-'));
                CancelToken token = new CancelToken();
                Collect stdout = new Collect();
                Collect stderr = new Collect();
                Keeping launcher =
                        new Keeping(
                                mode.equals("graceful")
                                        ? TestLaunchers.fakeWith(mode, marker.toString())
                                        : TestLaunchers.fake(mode));
                Ocx ocx =
                        warmed(launcher)
                                .withLimits(Limits.defaults().withCancelGrace(GRACE))
                                .withCancel(token);
                Running call =
                        new Running(() ->
                                ocx.exec(new ExecArgs(List.of("x")), new Stdio(stdout, stderr)));
                // The child says it is ready: "tree" by the pid of its grandchild, the others by a
                // line.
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
                assertTrue(
                        call.millisSince(start) <= allowed,
                        label + ": took " + call.millisSince(start) + " ms, allowed " + allowed);
                assertEquals(interrupt, call.flag.get(), label + ": the thread's interrupt flag");
                assertTrue(isDead(child), label + ": the child is still alive");
                if (pid > 0) {
                    assertDead(label, pid);
                }
                if (mode.equals("graceful") && !WINDOWS) {
                    // The hook writes to stdout and stderr and creates the marker only when both
                    // writes
                    // reached an open pipe: the pipes stay open and drained through the grace
                    // period.
                    await(
                            label + ": the shutdown hook to write through open pipes",
                            () -> Files.exists(marker));
                }
            }
        }
    }

    @Test
    void aTimeoutEndsTheCall() {
        Keeping launcher = new Keeping(TestLaunchers.fake("sleep"));
        Ocx ocx =
                warmed(launcher)
                        .withLimits(
                                Limits.defaults()
                                        .withCancelGrace(GRACE)
                                        .withTimeout(Duration.ofMillis(500)));
        long start = System.nanoTime();
        OcxTimedOutException timed = assertThrows(OcxTimedOutException.class, ocx::env);
        long took = (System.nanoTime() - start) / 1_000_000L;
        assertEquals(Duration.ofMillis(500), timed.getTimeout());
        assertEquals(2, launcher.processes.size(), "the handshake child and the command child");
        assertTrue(took <= 500 + GRACE.toMillis() + 1000 + SLACK_MILLIS, "took " + took + " ms");
        assertTrue(isDead(launcher.last()), "the child is still alive");
    }

    /**
     * A child that exits at once while a grandchild keeps its pipes: the call throws {@code OcxSpawnException} within
     * {@code max(grace, 1 s)} of the child's exit, on a buffered and on a stream call. The bound runs from the exit
     * of the child, which the launcher records, so no JVM start sits inside it.
     *
     * <p>The grandchild is dead after the exception, awaited by pid with no fixed sleep. The {@link Holder} stays
     * alive for {@link #LINGER_MILLIS} after the fork, so the 100 ms refresh sees the grandchild however loaded the
     * machine is, and {@link #aRefreshInTheExitWindowKeepsTheSnapshot} covers the refresh in the child's exit window.
     */
    @Test
    void heldPipeKillsTheSnapshot(@TempDir Path dir) throws IOException {
        long allowed = Math.max(GRACE.toMillis(), 1000) + SLACK_MILLIS;
        Path bufferedPid = dir.resolve("buffered.pid");
        Path streamedPid = dir.resolve("streamed.pid");
        try {
            Keeping bufferedLauncher = new Keeping(holding(bufferedPid));
            Ocx buffered =
                    warmed(bufferedLauncher).withLimits(Limits.defaults().withCancelGrace(GRACE));
            assertThrows(OcxSpawnException.class, buffered::env);
            long bufferedEnd = System.nanoTime();
            Process bufferedChild = bufferedLauncher.last();
            long bufferedTook =
                    (bufferedEnd - bufferedLauncher.exitedAt(bufferedChild)) / 1_000_000L;
            assertTrue(
                    bufferedTook <= allowed,
                    "buffered: ended " + bufferedTook + " ms after the exit");
            assertEquals(0, bufferedChild.exitValue());
            assertDead("buffered", pidOf(bufferedPid));

            Keeping streamedLauncher = new Keeping(holding(streamedPid));
            Ocx streamed =
                    warmed(streamedLauncher).withLimits(Limits.defaults().withCancelGrace(GRACE));
            Running call =
                    new Running(() ->
                            streamed.exec(
                                    new ExecArgs(List.of("x")),
                                    new Stdio(new Collect(), new Collect())));
            Throwable thrown = call.finish();
            assertInstanceOf(OcxSpawnException.class, thrown, "stream");
            long streamedTook =
                    (call.endedAt - streamedLauncher.exitedAt(streamedLauncher.last()))
                            / 1_000_000L;
            assertTrue(
                    streamedTook <= allowed,
                    "stream: ended " + streamedTook + " ms after the exit");
            assertDead("stream", pidOf(streamedPid));
        } finally {
            for (Path pidFile : List.of(bufferedPid, streamedPid)) {
                if (Files.exists(pidFile)) {
                    ProcessHandle.of(Long.parseLong(Files.readString(pidFile).trim()))
                            .ifPresent(ProcessHandle::destroyForcibly);
                }
            }
        }
    }

    /**
     * A scripted handle: its {@code children()} pop one answer per call (the last one repeats), and a forcible kill
     * is logged and, by default, ends it.
     */
    private static final class FakeHandle implements ProcessHandle {
        final String name;
        final List<String> log;
        final java.util.ArrayDeque<List<ProcessHandle>> answers = new java.util.ArrayDeque<>();
        boolean alive = true;
        boolean diesOnKill = true;
        int childrenCalls;
        int kills;

        FakeHandle(String name, List<String> log) {
            this.name = name;
            this.log = log;
            answers.add(List.of());
        }

        FakeHandle children(ProcessHandle... kids) {
            answers.clear();
            answers.add(List.of(kids));
            return this;
        }

        /** What the JDK's {@code descendants()} would list: every handle reachable by parent id, alive or not. */
        List<ProcessHandle> reachable() {
            List<ProcessHandle> found = new ArrayList<>();
            java.util.ArrayDeque<ProcessHandle> queue = new java.util.ArrayDeque<>(List.of(this));
            while (!queue.isEmpty()) {
                ProcessHandle next = queue.poll();
                if (next instanceof FakeHandle fake) {
                    for (ProcessHandle kid : fake.answers.peekLast()) {
                        if (!found.contains(kid)) {
                            found.add(kid);
                            queue.add(kid);
                        }
                    }
                }
            }
            return found;
        }

        @Override
        public synchronized Stream<ProcessHandle> children() {
            childrenCalls++;
            return (answers.size() > 1 ? answers.poll() : answers.peek()).stream();
        }

        @Override
        public boolean destroyForcibly() {
            kills++;
            log.add(name);
            alive = alive && !diesOnKill;
            return true;
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public long pid() {
            return -1L;
        }

        @Override
        public java.util.Optional<ProcessHandle> parent() {
            return java.util.Optional.empty();
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            throw new UnsupportedOperationException(
                    "descendants() is the call the tree must not make");
        }

        @Override
        public Info info() {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.concurrent.CompletableFuture<ProcessHandle> onExit() {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean supportsNormalTermination() {
            return false;
        }

        @Override
        public boolean destroy() {
            return destroyForcibly();
        }

        @Override
        public int compareTo(ProcessHandle other) {
            return Integer.compare(System.identityHashCode(this), System.identityHashCode(other));
        }

        @Override
        public String toString() {
            return name;
        }
    }

    /**
     * A stand-in child over a {@link FakeHandle} root. Its own {@code descendants()} lists every handle reachable
     * from the root (and {@code extra}), as the JDK does after the root has exited; its {@code waitFor} returns at
     * once.
     */
    private static final class Scripted extends Process {
        final FakeHandle root;
        final List<ProcessHandle> extra;
        boolean alive = true;
        boolean diesOnKill = true;
        int kills;

        Scripted(FakeHandle root, ProcessHandle... extra) {
            this.root = root;
            this.extra = List.of(extra);
        }

        @Override
        public ProcessHandle toHandle() {
            return root;
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            List<ProcessHandle> all = new ArrayList<>(extra);
            all.addAll(root.reachable());
            return all.stream();
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public Process destroyForcibly() {
            kills++;
            root.log.add("root");
            alive = alive && !diesOnKill;
            return this;
        }

        @Override
        public boolean waitFor(long timeout, java.util.concurrent.TimeUnit unit) {
            return !alive;
        }

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public java.io.InputStream getInputStream() {
            return java.io.InputStream.nullInputStream();
        }

        @Override
        public java.io.InputStream getErrorStream() {
            return java.io.InputStream.nullInputStream();
        }

        @Override
        public int waitFor() {
            return 0;
        }

        @Override
        public int exitValue() {
            throw new IllegalThreadStateException("still running");
        }

        @Override
        public void destroy() {}
    }

    /** A process that only sleeps, standing in for a grandchild that holds the pipes. */
    private static Process sleeper() throws IOException {
        return new ProcessBuilder(
                        FakeOcx.javaBinary(),
                        "-cp",
                        System.getProperty("java.class.path"),
                        FakeOcx.class.getName(),
                        "sleep")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }

    @Test
    void killLeftoversKillsWhatTheLastSnapshotSaw() throws IOException {
        Process grandchild = sleeper();
        try {
            ProcessTree tree =
                    new ProcessTree(
                            new Scripted(
                                    new FakeHandle("root", new ArrayList<>())
                                            .children(grandchild.toHandle())),
                            false);
            tree.refresh();
            tree.killLeftovers();
            assertDead("killLeftovers", grandchild.pid());
        } finally {
            grandchild.destroyForcibly();
        }
    }

    /**
     * A refresh in the window where the child's descendants are already gone and {@code isAlive()} is still true
     * (the kernel reparented them, the JDK has not reaped the child) keeps what an earlier refresh saw.
     */
    @Test
    void aRefreshInTheExitWindowKeepsTheSnapshot() throws IOException {
        Process grandchild = sleeper();
        try {
            FakeHandle root = new FakeHandle("root", new ArrayList<>());
            root.answers.clear();
            root.answers.add(List.of(grandchild.toHandle()));
            root.answers.add(List.<ProcessHandle>of());
            ProcessTree tree = new ProcessTree(new Scripted(root), false);
            tree.refresh();
            tree.refresh();
            tree.killLeftovers();
            assertDead("refresh in the exit window", grandchild.pid());
        } finally {
            grandchild.destroyForcibly();
        }
    }

    private static FakeHandle fake(String name, List<String> log) {
        return new FakeHandle(name, log);
    }

    /** The JDK's {@code descendants()} lists a foreign process after the root exited; the walk must not adopt it. */
    @Test
    void aForeignProcessThatDescendantsListsIsNeverKilled() {
        List<String> log = new ArrayList<>();
        FakeHandle real = fake("real", log);
        FakeHandle foreign = fake("foreign", log);
        Scripted child = new Scripted(fake("rootHandle", log).children(real), foreign);
        new ProcessTree(child, false).kill();
        assertEquals(0, foreign.kills, "the foreign process was killed");
        assertTrue(real.kills > 0, "the real child was not killed");
    }

    /** The exit window: the process still reports alive, its handle no longer does. */
    @Test
    void aRootHandleThatIsDeadAdoptsNoChildren() {
        List<String> log = new ArrayList<>();
        FakeHandle foreign = fake("foreign", log);
        FakeHandle rootHandle = fake("rootHandle", log).children(foreign);
        rootHandle.alive = false;
        new ProcessTree(new Scripted(rootHandle), false).kill();
        assertEquals(0, rootHandle.childrenCalls, "the dead root was walked");
        assertEquals(0, foreign.kills, "the foreign process was killed");
    }

    @Test
    void aChildThatIsDeadIsNotWalked() {
        List<String> log = new ArrayList<>();
        FakeHandle grandchild = fake("grandchild", log);
        FakeHandle child = fake("child", log).children(grandchild);
        child.alive = false;
        new ProcessTree(new Scripted(fake("rootHandle", log).children(child)), false).kill();
        assertEquals(0, child.childrenCalls, "the dead child was walked");
        assertEquals(0, grandchild.kills, "the grandchild of a dead handle was killed");
    }

    @Test
    void theTreeNeverListsTheJvmOrItsAncestors() {
        List<String> log = new ArrayList<>();
        FakeHandle real = fake("real", log);
        List<ProcessHandle> listed = new ArrayList<>(List.of(ProcessHandle.current()));
        ProcessHandle.current().parent().ifPresent(listed::add);
        listed.add(real);
        FakeHandle rootHandle = fake("rootHandle", log);
        rootHandle.answers.clear();
        rootHandle.answers.add(listed);
        Scripted child = new Scripted(rootHandle);
        new ProcessTree(child, false).kill();
        assertTrue(real.kills > 0, "the real child was not killed");
        assertTrue(ProcessHandle.current().isAlive());
    }

    @Test
    void aGrandchildIsKilledBeforeItsParent() {
        List<String> log = new ArrayList<>();
        FakeHandle grandchild = fake("grandchild", log);
        FakeHandle child = fake("child", log).children(grandchild);
        new ProcessTree(new Scripted(fake("rootHandle", log).children(child)), false).kill();
        assertEquals(List.of("grandchild", "child", "root"), log);
    }

    @Test
    void aHandleListedTwiceOrInACycleIsKilledOncePerRound() {
        List<String> log = new ArrayList<>();
        FakeHandle b = fake("b", log);
        FakeHandle c = fake("c", log);
        FakeHandle d = fake("d", log);
        FakeHandle a = fake("a", log).children(b, c);
        b.children(d);
        c.children(d);
        d.children(b);
        for (FakeHandle each : List.of(a, b, c, d)) {
            each.diesOnKill = false;
        }
        Scripted child = new Scripted(fake("rootHandle", log).children(a));
        child.diesOnKill = false;
        new ProcessTree(child, false).kill();
        assertTrue(child.kills > 1, "the kill ran one round only");
        for (FakeHandle each : List.of(a, b, c, d)) {
            assertEquals(child.kills, each.kills, each.name + " per round");
        }
    }

    @Test
    void theChildGetsTheCallersEnvironmentWithThePinLast() throws IOException {
        TestLaunchers.Counting launcher = TestLaunchers.counting("env");
        Ocx ocx = new Ocx(BINARY, launcher).withEnv("FAKE_CALLER_VAR", "1").withoutEnv("PATH");
        Raw done = ocx.callRaw("exec", List.of(), ocx.argv("exec"));

        List<Map.Entry<String, String>> environment = launcher.commandStarts().get(0).environment();
        assertEquals(
                Map.entry("OCX_BINARY_PIN", BINARY.toString()),
                environment.get(environment.size() - 1),
                "the pin is last");
        assertTrue(
                environment.contains(Map.entry("FAKE_CALLER_VAR", "1")),
                "the caller's pair is missing");
        assertTrue(
                environment.stream().noneMatch(pair -> pair.getKey().equalsIgnoreCase("PATH")),
                "the removed name is still set");

        // The child saw the same, as the bytes its own environment holds.
        Map<String, String> seen = new java.util.HashMap<>();
        for (String entry : done.getStdoutText().split("\0", -1)) {
            if (entry.isEmpty()) {
                continue;
            }
            int equals = entry.indexOf('=', 1);
            seen.put(entry.substring(0, equals), entry.substring(equals + 1));
        }
        assertEquals("1", seen.get("FAKE_CALLER_VAR"));
        assertEquals(BINARY.toString(), seen.get("OCX_BINARY_PIN"));
        assertTrue(
                seen.keySet().stream().noneMatch(name -> name.equalsIgnoreCase("PATH")),
                "the child still has a PATH");
    }

    private static String cwdOf(Ocx ocx) throws IOException {
        Path seen = Path.of(ocx.callRaw("exec", List.of(), ocx.argv("exec")).getStdoutText());
        return seen.toRealPath().toString();
    }

    @Test
    void aChildStartsInTheWorkingDirectoryOfTheCall(@TempDir Path dir) throws IOException {
        Ocx ocx = warmed(TestLaunchers.fakeWith("cwd"));
        assertEquals(dir.toRealPath().toString(), cwdOf(ocx.withWorkingDir(dir)));
    }

    @Test
    void aChildWithoutAWorkingDirectoryStartsInTheDirectoryOfTheJvm() throws IOException {
        Ocx ocx = warmed(TestLaunchers.fakeWith("cwd"));
        assertEquals(Path.of("").toAbsolutePath().toRealPath().toString(), cwdOf(ocx));
    }

    @Test
    void aMissingWorkingDirectoryRefusesTheChild(@TempDir Path dir) {
        Ocx ocx = warmed(TestLaunchers.fakeWith("cwd")).withWorkingDir(dir.resolve("absent"));
        OcxSpawnException refused =
                assertThrows(
                        OcxSpawnException.class,
                        () -> ocx.callRaw("exec", List.of(), ocx.argv("exec")));
        assertInstanceOf(IOException.class, refused.getCause());
    }

    @Test
    void withWorkingDirLeavesTheReceiverUnchanged(@TempDir Path dir) throws IOException {
        Ocx ocx = warmed(TestLaunchers.fakeWith("cwd"));
        Ocx moved = ocx.withWorkingDir(dir);
        assertEquals(dir.toRealPath().toString(), cwdOf(moved));
        assertEquals(Path.of("").toAbsolutePath().toRealPath().toString(), cwdOf(ocx));
    }

    @Test
    void aRelativeWorkingDirectoryIsMadeAbsoluteAtTheCall(@TempDir Path dir) throws IOException {
        Path relative;
        try {
            relative = Path.of("").toAbsolutePath().relativize(dir);
        } catch (IllegalArgumentException differentRoots) {
            Assumptions.abort(
                    "the temporary directory has no relative path from the JVM directory: different roots");
            return;
        }
        Ocx moved = warmed(TestLaunchers.fakeWith("cwd")).withWorkingDir(relative);
        assertEquals(dir.toRealPath().toString(), cwdOf(moved));
    }

    @Test
    void anOperandReachesTheChildByteForByte() {
        List<String> operands = new ArrayList<>(List.of("-x", "", "--tag=", "--tag=-b", "a b"));
        if (!WINDOWS) {
            operands.addAll(List.of("q\"x", "back\\slash"));
        }
        TestLaunchers.Counting launcher = TestLaunchers.counting("argv");
        Ocx ocx = new Ocx(BINARY, launcher);
        Argv argv = ocx.argv("exec");
        argv.operand("rest", operands, Argv.Presence.OPTIONAL);
        Raw done = ocx.callRaw("exec", List.of(), argv);

        List<String> sent = launcher.commandStarts().get(0).argv();
        List<String> received = new ArrayList<>(List.of(done.getStdoutText().split("\0", -1)));
        received.remove(received.size() - 1); // the NUL after the last argument
        assertEquals(sent.subList(1, sent.size()), received);
        List<String> tail = new ArrayList<>(List.of("exec", "--"));
        tail.addAll(operands);
        assertEquals(tail, received.subList(received.size() - tail.size(), received.size()));
    }

    @Test
    void aSignalExitWithoutADocumentIsAnExitedError() {
        Ocx ocx = new Ocx(BINARY, TestLaunchers.fake("selfkill"));
        OcxExitedException exited = assertThrows(OcxExitedException.class, ocx::about);
        assertEquals("about", exited.getCommand());
        assertEquals(WINDOWS ? 1 : 137, exited.getStatus(), "128 plus SIGKILL on Unix");
        assertEquals("dying\n", new String(exited.getStderr(), StandardCharsets.UTF_8));
        assertFalse(exited.isRetryable());
    }

    @Test
    void aReportWithAFailedExitIsNotAnError() {
        Ocx ocx = new Ocx(BINARY, TestLaunchers.fake("report-then-fail"));
        Raw done = ocx.update();
        assertEquals(88, done.getExitCode().getValue());
        assertTrue(done.getStdoutText().contains("\"changes\""), done.getStdoutText());
    }

    @Test
    void inheritedBytesReachTheChild() throws Exception {
        Assumptions.assumeFalse(
                WINDOWS, "the byte-exact environment case needs /usr/bin/env: Unix only");
        ProcessBuilder fork =
                new ProcessBuilder(
                        "/bin/sh",
                        "-c",
                        "exec /usr/bin/env \"OCX_PROBE=a$(printf '\\351')b\" \"$0\" \"$@\"",
                        FakeOcx.javaBinary(),
                        "-cp",
                        System.getProperty("java.class.path"),
                        Probe.class.getName());
        fork.redirectErrorStream(
                true); // one pipe: reading stdout and stderr in turn could deadlock
        Process process = fork.start();
        byte[] out = FakeOcx.boundedOutput(process, 60);
        assertEquals(0, process.exitValue(), new String(out, StandardCharsets.UTF_8));
        byte[] wanted = {
            'O', 'C', 'X', '_', 'P', 'R', 'O', 'B', 'E', '=', 'a', (byte) 0xE9, 'b', '\n'
        };
        assertTrue(
                indexOf(out, wanted) >= 0,
                "the child did not read the inherited bytes: "
                        + new String(out, StandardCharsets.ISO_8859_1).replace('\0', '|'));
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
     * The held-pipe child: starts a grandchild that keeps the inherited pipes for far longer than the drain window,
     * writes its pid to the file named by the first argument, stays alive for {@link FakeChildTest#LINGER_MILLIS}, then exits 0.
     */
    public static final class Holder {
        private Holder() {}

        public static void main(String[] args) throws Exception {
            Process held =
                    new ProcessBuilder(
                                    FakeOcx.javaBinary(),
                                    "-cp",
                                    System.getProperty("java.class.path"),
                                    FakeOcx.class.getName(),
                                    "hold",
                                    "30000")
                            .inheritIO()
                            .start();
            Path pidFile = Path.of(args[0]);
            Path partial = pidFile.resolveSibling(pidFile.getFileName() + ".part");
            Files.writeString(partial, Long.toString(held.pid()));
            Files.move(partial, pidFile, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            Thread.sleep(LINGER_MILLIS);
        }
    }

    private static Launcher holding(Path pidFile) {
        ProcessLauncher real = new ProcessLauncher();
        return (argv, environment, stdinPipe) -> {
            List<String> line =
                    new ArrayList<>(
                            List.of(
                                    FakeOcx.javaBinary(),
                                    "-cp",
                                    System.getProperty("java.class.path")));
            boolean handshake = new TestLaunchers.Start(argv, environment, stdinPipe).isHandshake();
            if (handshake) {
                line.addAll(List.of(FakeOcx.class.getName(), "version", "--"));
            } else {
                line.addAll(List.of(Holder.class.getName(), pidFile.toString(), "--"));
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
            Launcher printing =
                    (argv, environment, stdinPipe) ->
                            new TestLaunchers.Start(argv, environment, stdinPipe).isHandshake()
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
        Ocx base =
                new Ocx(BINARY, TestLaunchers.fakeWith("chunks", marker.toString()))
                        .withStderrHandler((command, bytes) -> handled.add(command));
        base.handshake(); // the handshake runs before the 1 KiB cap is set
        Ocx ocx = base.withLimits(Limits.defaults().withMaxStdout(1024));
        Collect stdout = new Collect();
        Collect stderr = new Collect();
        AtomicReference<Streamed> result = new AtomicReference<>();
        Running call =
                new Running(() ->
                        result.set(
                                ocx.exec(new ExecArgs(List.of("x")), new Stdio(stdout, stderr))));
        await(
                "the first 64 KiB on stdout",
                () -> stdout.size() >= 64 * 1024 || !call.thread.isAlive());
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
        echo.exec(
                new ExecArgs(List.of("x")),
                new Stdio(stdout, new Collect()).withStdin(new ByteArrayInputStream(input)));
        assertArrayEquals(input, stdout.all());

        Collect none = new Collect();
        echo.exec(new ExecArgs(List.of("x")), new Stdio(none, new Collect()));
        assertEquals(0, none.size());

        TestLaunchers.Counting counting = TestLaunchers.counting("stdin");
        Ocx ocx = new Ocx(BINARY, counting);
        Argv argv = ocx.argv("exec");
        argv.secret("password-stdin", Secret.of(SECRET_TEXT));
        Stdio both =
                new Stdio(new Collect(), new Collect()).withStdin(new ByteArrayInputStream(input));
        assertThrows(
                OcxInvalidArgumentException.class,
                () -> ocx.callStream("exec", List.of(), argv, both));
        assertEquals(List.of(), counting.commandStarts());
    }

    @Test
    @Timeout(90)
    void streamHeadSeparatesOcxFromTool(@TempDir Path dir) throws IOException {
        Collect own = new Collect();
        Ocx failing = new Ocx(BINARY, TestLaunchers.fakeWith("error-document", "79", "exec"));
        OcxFailedException failed =
                assertThrows(
                        OcxFailedException.class,
                        () ->
                                failing.exec(
                                        new ExecArgs(List.of("x")), new Stdio(own, new Collect())));
        assertEquals(79, failed.getExitCode().getValue());
        assertEquals(0, own.size(), "an ocx error document reached the caller");

        Collect foreign = new Collect();
        Streamed streamed =
                new Ocx(BINARY, TestLaunchers.fakeWith("error-document", "3", "exec"))
                        .exec(new ExecArgs(List.of("x")), new Stdio(foreign, new Collect()));
        assertEquals(3, streamed.getExitCode().getValue());
        assertTrue(foreign.text().contains("build_receipt_not_found"), foreign.text());

        Collect json = new Collect();
        int size = 70 * 1024;
        Streamed big =
                new Ocx(BINARY, TestLaunchers.fakeWith("tool", "json", "" + size, "3"))
                        .exec(new ExecArgs(List.of("x")), new Stdio(json, new Collect()));
        assertEquals(3, big.getExitCode().getValue());
        assertEquals(size, json.size());

        String lines = "{\"n\":1}\n{\"n\":2}\n";
        Path ndMarker = dir.resolve("nd");
        Collect nd = new Collect();
        Ocx ndOcx =
                new Ocx(
                        BINARY,
                        TestLaunchers.fakeWith("tool", "ndjson", "0", "3", ndMarker.toString()));
        AtomicReference<Streamed> ndDone = new AtomicReference<>();
        Running ndCall =
                new Running(() ->
                        ndDone.set(
                                ndOcx.exec(
                                        new ExecArgs(List.of("x")), new Stdio(nd, new Collect()))));
        await("both ndjson lines", () -> nd.text().equals(lines));
        Files.createFile(ndMarker);
        streamEnds(ndCall, "the ndjson call");
        assertEquals(3, ndDone.get().getExitCode().getValue());

        int textSize = 100;
        int textBytes = ((textSize + 12) / 13) * 13;
        Path textMarker = dir.resolve("text");
        Collect text = new Collect();
        Ocx textOcx =
                new Ocx(
                        BINARY,
                        TestLaunchers.fakeWith(
                                "tool", "text", "" + textSize, "3", textMarker.toString()));
        AtomicReference<Streamed> textDone = new AtomicReference<>();
        Running textCall =
                new Running(() ->
                        textDone.set(
                                textOcx.exec(
                                        new ExecArgs(List.of("x")),
                                        new Stdio(text, new Collect()))));
        await("the text", () -> text.size() >= textBytes);
        Files.createFile(textMarker);
        streamEnds(textCall, "the text call");
        assertEquals(3, textDone.get().getExitCode().getValue());
        assertEquals(textBytes, text.size());
    }

    // ---- stream lifetime under a blocked or failing caller stream (C-130) ----

    /** A caller stream whose {@code write} blocks until released, and that records the threads that entered it. */
    private static final class Blocking extends OutputStream {
        final java.util.concurrent.CountDownLatch entered =
                new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release =
                new java.util.concurrent.CountDownLatch(1);
        final List<Thread> writers = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public void write(int b) {
            enter();
        }

        @Override
        public void write(byte[] b, int off, int len) {
            enter();
        }

        private void enter() {
            writers.add(Thread.currentThread());
            entered.countDown();
            boolean interrupted = false;
            while (true) {
                try {
                    release.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true; // blocked forever: an interrupt does not free it
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** A caller stream whose {@code write} throws, after {@code after} bytes, and that records when each call starts. */
    private static final class Recording extends OutputStream {
        final long after;
        final IOException failure = new IOException("caller stream failed");
        final List<Long> starts = new java.util.concurrent.CopyOnWriteArrayList<>();
        private long written;

        Recording(long after) {
            this.after = after;
        }

        @Override
        public void write(int b) throws IOException {
            write(new byte[] {(byte) b}, 0, 1);
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) throws IOException {
            starts.add(System.nanoTime());
            if (after >= 0 && written >= after) {
                throw failure;
            }
            written += len;
        }

        @Override
        public void flush() {
            starts.add(System.nanoTime());
        }

        @Override
        public void close() {
            starts.add(System.nanoTime());
        }
    }

    /** The deadline of the deadline legs: far above a JVM start, so the child has written before it fires. */
    private static final Duration DEADLINE = Duration.ofSeconds(8);

    @Test
    @Timeout(240)
    void streamSurvivesABlockedOrFailingCallerStream(@TempDir Path dir) throws IOException {
        for (boolean after : new boolean[] {false, true}) {
            for (String how : List.of("token", "interrupt", "deadline")) {
                String label = (after ? "after exit/" : "before exit/") + how;
                Blocking stdout = new Blocking();
                try {
                    CancelToken token = new CancelToken();
                    Keeping launcher =
                            new Keeping(
                                    after
                                            ? TestLaunchers.fakeWith("tool", "json", "1024", "0")
                                            : TestLaunchers.fakeWith(
                                                    "chunks",
                                                    dir.resolve("never-" + how).toString()));
                    Limits limits = Limits.defaults().withCancelGrace(GRACE);
                    if (how.equals("deadline")) {
                        limits = limits.withTimeout(DEADLINE);
                    }
                    Ocx base = new Ocx(BINARY, launcher);
                    base.handshake();
                    Ocx ocx = base.withLimits(limits).withCancel(token);
                    long start = System.nanoTime();
                    Running call =
                            new Running(() ->
                                    ocx.exec(
                                            new ExecArgs(List.of("x")),
                                            new Stdio(stdout, new Collect())));
                    await(
                            label + ": the pump to enter the caller write",
                            () -> stdout.entered.getCount() == 0 || !call.thread.isAlive());
                    assertEquals(
                            0,
                            stdout.entered.getCount(),
                            label
                                    + ": the call ended before the child's first write reached the caller: "
                                    + call.thrown.get());
                    if (after) {
                        assertTrue(
                                isDead(launcher.last()),
                                label + ": the child should already have exited");
                    }
                    long allowed = GRACE.toMillis() + 1000 + SLACK_MILLIS;
                    if (how.equals("token")) {
                        start = System.nanoTime();
                        token.cancel();
                    } else if (how.equals("interrupt")) {
                        start = System.nanoTime();
                        call.thread.interrupt();
                    } else {
                        allowed += DEADLINE.toMillis();
                    }
                    Throwable thrown = call.finish();
                    Class<? extends Throwable> expected =
                            how.equals("deadline")
                                    ? OcxTimedOutException.class
                                    : OcxCancelledException.class;
                    assertTrue(expected.isInstance(thrown), label + ": " + thrown);
                    assertTrue(
                            call.millisSince(start) <= allowed,
                            label
                                    + ": took "
                                    + call.millisSince(start)
                                    + " ms, allowed "
                                    + allowed);
                    assertEquals(
                            how.equals("interrupt"),
                            call.flag.get(),
                            label + ": the thread's interrupt flag");
                    assertFalse(
                            stdout.writers.contains(call.thread),
                            label + ": the calling thread entered a caller write");
                    assertTrue(isDead(launcher.last()), label + ": the child is still alive");
                } finally {
                    stdout.release.countDown();
                }
            }
        }
        for (boolean failAtOnce : new boolean[] {true, false}) {
            Recording stdout = new Recording(failAtOnce ? 0 : 64 * 1024);
            // the second case fails on a later write, so the child must be let past its marker
            Path go = dir.resolve("fail-" + failAtOnce);
            if (!failAtOnce) {
                Files.createFile(go);
            }
            Keeping launcher = new Keeping(TestLaunchers.fakeWith("chunks", go.toString()));
            Ocx base = new Ocx(BINARY, launcher);
            base.handshake();
            Ocx ocx = base.withLimits(Limits.defaults().withCancelGrace(GRACE));
            Running call =
                    new Running(() ->
                            ocx.exec(new ExecArgs(List.of("x")), new Stdio(stdout, new Collect())));
            Throwable thrown = call.finish();
            assertInstanceOf(OcxSpawnException.class, thrown, "failing stream " + failAtOnce);
            assertEquals(
                    stdout.failure,
                    thrown.getCause(),
                    "failing stream " + failAtOnce + ": the cause");
            assertTrue(
                    isDead(launcher.last()),
                    "failing stream " + failAtOnce + ": the child is still alive");
        }
    }

    /** A caller stdin whose {@code read} blocks until released, then returns one byte; counts the reads. */
    private static final class BlockingIn extends java.io.InputStream {
        final java.util.concurrent.CountDownLatch entered =
                new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch release =
                new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicInteger starts =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger finished =
                new java.util.concurrent.atomic.AtomicInteger();

        @Override
        public int read() {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0];
        }

        @Override
        public int read(byte[] b, int off, int len) {
            starts.incrementAndGet();
            entered.countDown();
            boolean interrupted = false;
            while (true) {
                try {
                    release.await();
                    break;
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
            b[off] = 'x';
            finished.incrementAndGet();
            return 1;
        }
    }

    /**
     * Waits until no pump thread of the SDK lives: a caller call that would start later has started by then, so what
     * the test reads next is final. No sleep stands in for that.
     */
    private static void awaitNoPumpThreads() {
        await(
                "the pump threads to end",
                () ->
                        Thread.getAllStackTraces().keySet().stream()
                                .noneMatch(thread ->
                                        thread.getName().startsWith("ocx-sdk-std")
                                                && thread.isAlive()));
    }

    @Test
    @Timeout(600)
    void noCallerIoStartsAfterReturn(@TempDir Path dir) throws IOException {
        Path marker = Files.createFile(dir.resolve("go")); // the child writes everything at once
        Ocx base = new Ocx(BINARY, TestLaunchers.fakeWith("chunks", marker.toString()));
        base.handshake();
        Ocx ocx = base.withLimits(Limits.defaults().withCancelGrace(GRACE));
        List<Recording> sinks = new ArrayList<>();
        List<Long> returned = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            Recording stdout = new Recording(-1);
            Recording stderr = new Recording(1024 * 1024);
            sinks.add(stdout);
            sinks.add(stderr);
            Throwable thrown =
                    assertThrows(
                            OcxSpawnException.class,
                            () -> ocx.exec(new ExecArgs(List.of("x")), new Stdio(stdout, stderr)),
                            "round " + i);
            assertEquals(stderr.failure, thrown.getCause(), "round " + i);
            long end = System.nanoTime();
            returned.add(end);
            returned.add(end);
        }
        awaitNoPumpThreads();
        for (int i = 0; i < sinks.size(); i++) {
            for (long started : sinks.get(i).starts) {
                assertTrue(
                        started <= returned.get(i),
                        "round "
                                + i / 2
                                + ": a caller call started "
                                + (started - returned.get(i)) / 1_000_000.0
                                + " ms after the call threw");
            }
        }

        // a caller stdin blocked in read: the read in progress finishes when released, and no
        // second read starts
        BlockingIn stdin = new BlockingIn();
        CancelToken token = new CancelToken();
        Ocx slow =
                new Ocx(BINARY, TestLaunchers.fake("sleep"))
                        .withLimits(Limits.defaults().withCancelGrace(GRACE))
                        .withCancel(token);
        Running call =
                new Running(() ->
                        slow.exec(
                                new ExecArgs(List.of("x")),
                                new Stdio(new Collect(), new Collect()).withStdin(stdin)));
        try {
            await("the stdin read to start", () -> stdin.entered.getCount() == 0);
            token.cancel();
            assertInstanceOf(OcxCancelledException.class, call.finish());
        } finally {
            stdin.release.countDown();
        }
        await("the blocked read to finish", () -> stdin.finished.get() == 1);
        awaitNoPumpThreads();
        assertEquals(1, stdin.starts.get(), "a second read started after the call returned");
    }

    @Test
    @Timeout(120)
    void oneClientServesManyThreads() throws Exception {
        // No warm-up: the 16 threads race on the first handshake, and all must end up with one
        // instance.
        Ocx ocx = new Ocx(BINARY, TestLaunchers.fakeWith("sleep", "100"));
        int threads = 16;
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(threads);
        try {
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            List<java.util.concurrent.Future<Object[]>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(
                        pool.submit(() -> {
                            go.await();
                            Handshake handshake = ocx.handshake();
                            Raw buffered = ocx.exec(new ExecArgs(List.of("x")));
                            Streamed streamed =
                                    ocx.exec(
                                            new ExecArgs(List.of("x")),
                                            new Stdio(new Collect(), new Collect()));
                            return new Object[] {
                                buffered.getExitCode().getValue(),
                                streamed.getExitCode().getValue(),
                                handshake
                            };
                        }));
            }
            go.countDown();
            Object first = null;
            for (java.util.concurrent.Future<Object[]> result : results) {
                Object[] seen = result.get();
                assertEquals(0L, seen[0]);
                assertEquals(0L, seen[1]);
                first = first == null ? seen[2] : first;
                assertSame(first, seen[2], "a second Handshake instance was built");
            }
        } finally {
            pool.shutdownNow();
        }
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
}
