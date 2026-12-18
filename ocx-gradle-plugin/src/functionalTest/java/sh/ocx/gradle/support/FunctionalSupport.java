package sh.ocx.gradle.support;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.BuildTask;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;

/**
 * The one place that builds a {@link GradleRunner}, and the readers of the properties and variables the driver sets.
 *
 * <p>A required value that is missing fails with a message that names it. Nothing falls back to a default, because a
 * default would let a test pass on a row it did not run.
 */
public final class FunctionalSupport {

    /**
     * Gradle encrypts a configuration cache entry by default, which would make every search of it pass. The switch is
     * internal and a boolean: {@code false} stores the entry as plain bytes. Gradle 9.5 renamed it, so a build passes
     * both spellings and each Gradle reads the one it knows.
     */
    public static final String PLAIN_ENTRY =
            "-Dorg.gradle.internal.configuration-cache.encryption=false";

    /** The spelling of {@link #PLAIN_ENTRY} that Gradle 8.14 and 9.0 to 9.4 read. */
    public static final String PLAIN_ENTRY_BEFORE_9_5 =
            "-Dorg.gradle.configuration-cache.internal.encryption=false";

    private static final String DIST = "ocx.plugin.dist";
    private static final String GRADLE = "ocx.plugin.gradle";

    private FunctionalSupport() {}

    /** Returns a required system property, or fails naming it. */
    public static String property(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "the system property '"
                            + name
                            + "' is not set; run the functional tests through scripts/plugin_run.py");
        }
        return value;
    }

    /** Returns a required environment variable, or fails naming it. */
    public static String environment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "the environment variable '"
                            + name
                            + "' is not set; run the functional tests through scripts/plugin_run.py");
        }
        return value;
    }

    /** Returns the Gradle version of the row. */
    public static String gradleVersion() {
        return property(GRADLE);
    }

    /** Returns the directory below which every project, the TestKit home and the Gradle caches of a run live. */
    public static Path testkitDir() {
        return Paths.get(property("ocx.testkit.dir"));
    }

    /** Returns the repository of the published plugin as a file URI. */
    public static URI pluginRepository() {
        return URI.create(property("ocx.test.repo"));
    }

    /** Returns the directory of the fixture templates. */
    public static Path fixturesDir() {
        return Paths.get(property("ocx.fixtures.dir"));
    }

    /** Returns the directory of the guide snippets. */
    public static Path snippetsDir() {
        return Paths.get(property("ocx.snippets.dir"));
    }

    /** Fails unless the run is the deep tier; a deep test that ran in the basic tier is a mis-tag, never a skip. */
    public static void requireDeepTier() {
        requireDeepTier(System.getProperty("ocx.plugin.tier", "basic"));
    }

    static void requireDeepTier(String tier) {
        if (!"deep".equals(tier)) {
            throw new IllegalStateException(
                    "this test belongs to the deep tier; the tier is '"
                            + tier
                            + "' (-Pocx.plugin.tier=deep)");
        }
    }

    /**
     * Builds the runner of one row: the Gradle distribution of the row, the shared TestKit home, the environment of the
     * ocx under test and the arguments every build gets.
     *
     * @param project the project directory
     * @param extraEnvironment variables added to the build environment, after the defaults
     * @param arguments the Gradle arguments of this build
     * @return a runner that has not run yet
     */
    public static GradleRunner runner(
            Path project, Map<String, String> extraEnvironment, List<String> arguments) {
        String version = gradleVersion();
        URI dist = URI.create(property(DIST));
        String zip = dist.getPath().substring(dist.getPath().lastIndexOf('/') + 1);
        if (!zip.contains("gradle-" + version + "-")) {
            throw new IllegalStateException(
                    DIST
                            + " names '"
                            + zip
                            + "', which is not Gradle "
                            + version
                            + " of "
                            + GRADLE);
        }
        String binary = environment("OCX_SDK_TEST_BINARY");
        Map<String, String> env = new LinkedHashMap<>(System.getenv());
        // The daemon of a build runs on the JVM of the test, so the JDK leg of the row is the JDK
        // the plugin runs on.
        env.put("JAVA_HOME", System.getProperty("java.home"));
        env.put("OCX_HOME", environment("OCX_SDK_TEST_OCX_HOME"));
        env.putAll(extraEnvironment);
        List<String> args = new ArrayList<>();
        args.add("--offline");
        args.add("--console=plain");
        args.add("-Psh.ocx.binary=" + binary);
        args.addAll(arguments);
        return GradleRunner.create()
                .withProjectDir(project.toFile())
                .withGradleDistribution(dist)
                .withTestKitDir(testkitHome().toFile())
                .withEnvironment(env)
                .withArguments(args);
    }

    private static Path testkitHome() {
        Path home = testkitDir().resolve("home");
        try {
            return Files.createDirectories(home);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot create the TestKit home " + home, e);
        }
    }

    /** Runs a build that must succeed. */
    public static BuildResult build(Path project, String... arguments) {
        return runner(project, Map.of(), List.of(arguments)).build();
    }

    /** Runs a build that must succeed, with extra environment variables. */
    public static BuildResult build(
            Path project, Map<String, String> environment, String... arguments) {
        return runner(project, environment, List.of(arguments)).build();
    }

    /** Runs a build that must fail. */
    public static BuildResult buildAndFail(Path project, String... arguments) {
        return runner(project, Map.of(), List.of(arguments)).buildAndFail();
    }

    /** Runs a build that must fail, with extra environment variables. */
    public static BuildResult buildAndFail(
            Path project, Map<String, String> environment, String... arguments) {
        return runner(project, environment, List.of(arguments)).buildAndFail();
    }

    /** Returns the outcome of a task by path, or fails listing the tasks that did run. */
    public static TaskOutcome outcomeOf(BuildResult result, String taskPath) {
        BuildTask task = result.task(taskPath);
        if (task == null) {
            String ran =
                    result.getTasks().stream()
                            .map(BuildTask::getPath)
                            .collect(Collectors.joining(", "));
            throw new AssertionError(
                    "task " + taskPath + " did not run; the tasks that ran: [" + ran + "]");
        }
        return task.getOutcome();
    }

    /** Asserts that the task ran its action and succeeded. */
    public static void assertExecuted(BuildResult result, String taskPath) {
        assertEquals(TaskOutcome.SUCCESS, outcomeOf(result, taskPath), "outcome of " + taskPath);
    }

    /** Asserts that the task was skipped because its inputs and outputs are unchanged. */
    public static void assertUpToDate(BuildResult result, String taskPath) {
        assertEquals(TaskOutcome.UP_TO_DATE, outcomeOf(result, taskPath), "outcome of " + taskPath);
    }

    /** Asserts that the task restored its outputs from the build cache. */
    public static void assertFromCache(BuildResult result, String taskPath) {
        assertEquals(TaskOutcome.FROM_CACHE, outcomeOf(result, taskPath), "outcome of " + taskPath);
    }
}
