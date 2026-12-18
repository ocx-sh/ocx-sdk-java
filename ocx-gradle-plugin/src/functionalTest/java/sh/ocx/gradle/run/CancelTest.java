package sh.ocx.gradle.run;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.tooling.CancellationTokenSource;
import org.gradle.tooling.GradleConnectionException;
import org.gradle.tooling.GradleConnector;
import org.gradle.tooling.ProjectConnection;
import org.gradle.tooling.ResultHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * A cancelled build ends the tool it runs (C-322). The branch the test asserts is the one the R1 spike recorded in
 * {@code cancel/branch.properties} (C-357): {@code interrupts=true} when Gradle interrupts the task thread of a
 * cancelled build, so the plugin cancels the child; {@code interrupts=false} when it does not, so the build waits for
 * the tool and a stopped daemon is the only way to end a tool that does not exit.
 *
 * <p>The tool is the {@code jq} of the warm store with a filter that computes for hours. The build runs through the
 * Tooling API, because TestKit has no cancel call. A process counts as the tool when its executable lies below the store
 * of the test, and the test judges only the processes that were not there before the build. When the test fails, it
 * destroys the tool: the processes it found, and the children of the daemon whose pid the fixture build wrote.
 */
@Timeout(1800)
class CancelTest {
    private static final String RECORD = "/cancel/branch.properties";
    private static final long GENEROUS_SECONDS = 300;
    private static final long OBSERVE_SECONDS = 10;

    /**
     * Ends a tool that dies on a signal in milliseconds; two orders of magnitude over that, so a loaded machine cannot
     * miss it, and far under the hours the tool would otherwise run.
     */
    private static final long CANCEL_RETURN_SECONDS = 60;

    @Test
    void cancelKillsTheTool() throws Exception {
        boolean interrupts = recordedInterrupts();
        String store =
                Path.of(FunctionalSupport.environment("OCX_SDK_TEST_OCX_HOME"))
                        .toRealPath()
                        .toString();
        FixtureProject project = FixtureProject.create("kts-cancel");
        Set<ProcessHandle> before = processesIn(store);
        GradleRunner reference =
                FunctionalSupport.runner(project.dir(), Map.of(), List.of("hold", "--stacktrace"));
        Path home = FunctionalSupport.testkitDir().resolve("home");
        GradleConnector connector =
                GradleConnector.newConnector()
                        .useDistribution(URI.create(FunctionalSupport.property("ocx.plugin.dist")))
                        .useGradleUserHomeDir(home.toFile())
                        .forProjectDirectory(project.dir().toFile());
        CancellationTokenSource source = GradleConnector.newCancellationTokenSource();
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        CompletableFuture<Throwable> done = new CompletableFuture<>();
        Set<ProcessHandle> started = new HashSet<>();
        Set<ProcessHandle> daemonChildren = new HashSet<>();
        boolean passed = false;
        try {
            try (ProjectConnection connection = connector.connect()) {
                connection
                        .newBuild()
                        .forTasks("hold")
                        .withArguments(reference.getArguments())
                        .setJavaHome(new File(System.getProperty("java.home")))
                        .setEnvironmentVariables(reference.getEnvironment())
                        .setJvmArguments("-Dorg.gradle.daemon.idletimeout=120000")
                        .setStandardOutput(log)
                        .setStandardError(log)
                        .withCancellationToken(source.token())
                        .run(
                                new ResultHandler<Void>() {
                                    @Override
                                    public void onComplete(Void result) {
                                        done.complete(null);
                                    }

                                    @Override
                                    public void onFailure(GradleConnectionException failure) {
                                        done.complete(failure);
                                    }
                                });
                try {
                    started.addAll(awaitNewProcesses(store, before, done, log));
                    assertFalse(
                            started.isEmpty(),
                            "the control: the tool runs from the store " + store);

                    long cancelledAt = System.nanoTime();
                    source.cancel();
                    if (!interrupts) {
                        // Only runs when branch.properties says interrupts=false: Gradle does not
                        // reach the tool, so a cancel alone must not end the build. The wait ends
                        // the test only if the cancel does end the build, never by being slow.
                        try {
                            Throwable early = done.get(OBSERVE_SECONDS, TimeUnit.SECONDS);
                            throw new AssertionError(
                                    "the cancel ended the build although the record says Gradle does not interrupt: "
                                            + early
                                            + log);
                        } catch (TimeoutException expected) {
                            // The build still waits for the tool; once the tool ends the build must
                            // too.
                        }
                        started.forEach(ProcessHandle::destroy);
                    }
                    Throwable failure = done.get(GENEROUS_SECONDS, TimeUnit.SECONDS);
                    long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - cancelledAt);
                    assertNotNull(failure, "the cancelled build succeeded: " + log);
                    if (interrupts) {
                        assertTrue(
                                seconds < CANCEL_RETURN_SECONDS,
                                "the cancelled build took " + seconds + " s to return: " + log);
                    }
                } finally {
                    Path pidFile = project.path("build/daemon.pid");
                    daemonChildren.addAll(daemonDescendants(pidFile));
                    stopDaemon(pidFile);
                }
            }
            for (ProcessHandle handle : started) {
                try {
                    handle.onExit().get(GENEROUS_SECONDS, TimeUnit.SECONDS);
                } catch (TimeoutException e) {
                    throw new AssertionError(
                            "the tool " + handle.pid() + " is still alive: " + log, e);
                }
            }
            Set<ProcessHandle> left = processesIn(store);
            left.retainAll(started);
            assertTrue(left.isEmpty(), "processes of the tool after the cancel: " + left);

            passed = true;
        } finally {
            if (!passed) {
                // A failed test must not leave the tool computing for hours.
                started.forEach(ProcessHandle::destroyForcibly);
                daemonChildren.forEach(ProcessHandle::destroyForcibly);
            }
        }
    }

    /** Reads the record of the R1 spike; a missing or unreadable record fails the test. */
    static boolean recordedInterrupts() throws IOException {
        try (InputStream stream = CancelTest.class.getResourceAsStream(RECORD)) {
            assertNotNull(stream, "the spike record " + RECORD + " is missing");
            Properties record = new Properties();
            record.load(new java.io.InputStreamReader(stream, StandardCharsets.UTF_8));
            String value = record.getProperty("interrupts");
            assertTrue(
                    "true".equals(value) || "false".equals(value),
                    "interrupts in " + RECORD + " is '" + value + "', not true or false");
            return Boolean.parseBoolean(value);
        }
    }

    private static Set<ProcessHandle> awaitNewProcesses(
            String store,
            Set<ProcessHandle> before,
            CompletableFuture<Throwable> done,
            ByteArrayOutputStream log)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(GENEROUS_SECONDS);
        while (System.nanoTime() < deadline) {
            Set<ProcessHandle> found = processesIn(store);
            found.removeAll(before);
            if (!found.isEmpty()) {
                return found;
            }
            if (done.isDone()) {
                throw new AssertionError("the build ended before the tool started: " + log);
            }
            TimeUnit.MILLISECONDS.sleep(20);
        }
        throw new AssertionError("the tool never started: " + log);
    }

    /** The daemon the fixture build announced in its pid file; empty when the build never got that far. */
    private static Optional<ProcessHandle> daemonOf(Path pidFile) throws IOException {
        if (!Files.isRegularFile(pidFile)) {
            return Optional.empty();
        }
        long pid = Long.parseLong(Files.readString(pidFile, StandardCharsets.UTF_8).trim());
        return ProcessHandle.of(pid);
    }

    /** The processes below the daemon, read before the daemon stops and its children are reparented. */
    private static List<ProcessHandle> daemonDescendants(Path pidFile) throws IOException {
        return daemonOf(pidFile).map(daemon -> daemon.descendants().toList()).orElse(List.of());
    }

    /** Stops the daemon the test started, so no tool outlives the test; the daemon is the test's own. */
    private static void stopDaemon(Path pidFile) throws Exception {
        ProcessHandle daemon = daemonOf(pidFile).orElse(null);
        if (daemon == null) {
            return;
        }
        daemon.destroy();
        try {
            daemon.onExit().get(GENEROUS_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            daemon.destroyForcibly();
        }
    }

    /** The live processes whose executable lies below a directory. */
    private static Set<ProcessHandle> processesIn(String directory) {
        Set<ProcessHandle> found = new HashSet<>();
        ProcessHandle.allProcesses()
                .filter(handle ->
                        handle.info()
                                .command()
                                .map(command -> command.startsWith(directory))
                                .orElse(false))
                .forEach(found::add);
        return found;
    }
}
