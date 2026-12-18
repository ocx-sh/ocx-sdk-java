package sh.ocx.gradle.run;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.tooling.CancellationTokenSource;
import org.gradle.tooling.GradleConnectionException;
import org.gradle.tooling.GradleConnector;
import org.gradle.tooling.ProjectConnection;
import org.gradle.tooling.ResultHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The R1 spike: does Gradle interrupt the thread of a running task when a Tooling API client cancels the build?
 *
 * <p>It is not part of the suite. It runs only when {@code OCX_CANCEL_SPIKE=1}, once per Gradle version, and writes
 * what it saw to {@code <testkit dir>/cancel-spike-<gradle>.properties}. The value of {@code
 * cancel/branch.properties} is copied from those files by hand. Run it with
 * {@code OCX_CANCEL_SPIKE=1 python3 scripts/plugin_run.py --tier basic --rows floor --tests '*CancelSpike'} and the
 * same with {@code --rows current}.
 */
@Timeout(1800)
@EnabledIfEnvironmentVariable(
        named = "OCX_CANCEL_SPIKE",
        matches = "1",
        disabledReason = "the spike runs by hand, once per Gradle version")
class CancelSpike {
    private static final String SLEEPER =
            """
            public class Sleeper {
                public static void main(String[] arguments) throws Exception {
                    Thread.sleep(Long.parseLong(arguments[0]));
                }
            }
            """;

    @TempDir Path temp;

    @Test
    void recordWhetherGradleInterruptsTheTaskThread() throws Exception {
        Path project = Files.createDirectories(FunctionalSupport.testkitDir().resolve("projects"));
        project = Files.createTempDirectory(project, "cancel-spike-");
        Files.writeString(project.resolve("Sleeper.java"), SLEEPER, StandardCharsets.UTF_8);
        Files.writeString(project.resolve("settings.gradle"), "rootProject.name = 'spike'\n");
        Path started = project.resolve("started.txt");
        Path outcome = project.resolve("outcome.txt");
        String java = Paths.get(System.getProperty("java.home"), "bin", "java").toString();
        // The child lives two minutes; the task waits for it the way the plugin waits for a tool.
        Files.writeString(
                project.resolve("build.gradle"),
                """
                tasks.register('hold') {
                    doLast {
                        def child = new ProcessBuilder('%s', 'Sleeper.java', '120000')
                                .directory(projectDir).inheritIO().start()
                        new File('%s').text = child.pid().toString()
                        try {
                            child.waitFor()
                            new File('%s').text = 'finished'
                        } catch (InterruptedException e) {
                            new File('%s').text = 'interrupted'
                            child.destroyForcibly()
                            throw e
                        }
                    }
                }
                """
                        .formatted(
                                slashes(java),
                                slashes(started),
                                slashes(outcome),
                                slashes(outcome)));

        GradleRunner reference =
                FunctionalSupport.runner(project, Map.of(), List.of("hold", "--stacktrace"));
        Path home = FunctionalSupport.testkitDir().resolve("home");
        URI dist = URI.create(FunctionalSupport.property("ocx.plugin.dist"));
        GradleConnector connector =
                GradleConnector.newConnector()
                        .useDistribution(dist)
                        .useGradleUserHomeDir(home.toFile())
                        .forProjectDirectory(project.toFile());
        CancellationTokenSource source = GradleConnector.newCancellationTokenSource();
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        CompletableFuture<Throwable> done = new CompletableFuture<>();
        long cancelledAt;
        try (ProjectConnection connection = connector.connect()) {
            List<String> arguments = new ArrayList<>(List.of("--offline", "--console=plain"));
            arguments.add("--stacktrace");
            connection
                    .newBuild()
                    .forTasks("hold")
                    .withArguments(arguments)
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
            long deadline = System.nanoTime() + Duration.ofMinutes(5).toNanos();
            while (!Files.exists(started)) {
                if (done.isDone() || System.nanoTime() > deadline) {
                    throw new AssertionError("the child never started: " + log);
                }
                TimeUnit.MILLISECONDS.sleep(20);
            }
            cancelledAt = System.nanoTime();
            source.cancel();
            Throwable failure = done.get(5, TimeUnit.MINUTES);
            long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - cancelledAt);
            long child = Long.parseLong(Files.readString(started).trim());
            boolean alive = ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false);
            String seen = Files.exists(outcome) ? Files.readString(outcome) : "none";
            Properties result = new Properties();
            result.setProperty("gradle", FunctionalSupport.gradleVersion());
            result.setProperty("date", LocalDate.now(ZoneOffset.UTC).toString());
            result.setProperty("taskOutcome", seen);
            result.setProperty("interrupts", Boolean.toString(seen.equals("interrupted")));
            result.setProperty("secondsToReturn", Long.toString(seconds));
            result.setProperty("childAliveAfterReturn", Boolean.toString(alive));
            result.setProperty("buildFailure", String.valueOf(failure));
            Path file =
                    FunctionalSupport.testkitDir()
                            .resolve(
                                    "cancel-spike-"
                                            + FunctionalSupport.gradleVersion()
                                            + ".properties");
            try (var out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
                result.store(out, "R1 spike");
            }
            System.out.println("SPIKE " + result);
            ProcessHandle.of(child).ifPresent(ProcessHandle::destroyForcibly);
        }
    }

    private static String slashes(Object path) {
        return path.toString().replace('\\', '/');
    }
}
