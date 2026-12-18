package sh.ocx.gradle.custom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.SnippetLibrary;

/**
 * A custom task that takes an {@code OcxLauncher} as a nested input and the {@code OcxService} as a service reference,
 * written as a Kotlin class in the build script, a Groovy class in the build script, a Java class in an included
 * {@code build-logic} and a Java {@code noIsolation} worker. Each variant runs {@code formatJson}, then is up to date,
 * and writes what {@code jq -S .} writes for {@code src/data.json}. Parallel tasks share one client, and an ambient
 * {@code OCX_*} change reruns a custom task while the configuration cache entry stays.
 */
@Timeout(1800)
class CustomTaskTest {

    /** The output of {@code jq -S .} for {@code src/data.json} of the fixtures. */
    private static final String SORTED =
            """
            {
              "a": [
                3,
                1
              ],
              "b": 2,
              "c": {
                "y": true,
                "z": null
              }
            }
            """;

    private static final String USING_OCX = "sh.ocx: using ocx";
    private static final String REUSED = "Reusing configuration cache.";
    private static final String PATCHES = "{\"registry\": \"patches.invalid/rules\"}";

    @Test
    void launcherInCustomTaskKotlin() {
        runsThenUpToDate(FixtureProject.create("kts-custom"), "formatJson", "build/data.json");
    }

    @Test
    void launcherInCustomTaskGroovy() {
        runsThenUpToDate(FixtureProject.create("groovy-custom"), "formatJson", "build/data.json");
    }

    @Test
    void launcherInCustomTaskJava() {
        runsThenUpToDate(javaProject(), "formatJson", "build/data.json");
    }

    @Test
    void launcherInCustomTaskWorker() {
        runsThenUpToDate(javaProject(), "formatJsonWorker", "build/worker.json");
    }

    @Test
    void parallelTasksShareOneService() {
        FixtureProject project = FixtureProject.create("kts-custom");

        BuildResult result =
                FunctionalSupport.build(
                        project.dir(),
                        "formatJsonA",
                        "formatJsonB",
                        "prettyExec",
                        "--parallel",
                        "--info");

        for (String task : new String[] {":formatJsonA", ":formatJsonB", ":prettyExec"}) {
            FunctionalSupport.assertExecuted(result, task);
        }
        assertEquals(SORTED, project.read("build/a.json"));
        assertEquals(SORTED, project.read("build/b.json"));
        assertEquals(SORTED, project.read("build/pretty.json"));
        long lines = result.getOutput().lines().filter(l -> l.contains(USING_OCX)).count();
        assertEquals(1, lines, "one client for the parallel tasks: " + result.getOutput());
    }

    @Test
    void anAmbientChangeRerunsACustomTaskAndKeepsTheEntry() {
        FixtureProject project = FixtureProject.create("kts-custom");
        String cache = "--configuration-cache";

        BuildResult first = FunctionalSupport.build(project.dir(), "formatJson", cache);
        BuildResult second = FunctionalSupport.build(project.dir(), "formatJson", cache);
        BuildResult third =
                FunctionalSupport.build(
                        project.dir(), Map.of("OCX_PATCHES", PATCHES), "formatJson", cache);

        FunctionalSupport.assertExecuted(first, ":formatJson");
        assertFalse(first.getOutput().contains(REUSED), "the first run has no entry to reuse");
        assertTrue(second.getOutput().contains(REUSED), "the second run reuses the entry");
        FunctionalSupport.assertUpToDate(second, ":formatJson");
        assertTrue(
                third.getOutput().contains(REUSED),
                "an ambient OCX_PATCHES change keeps the entry: " + third.getOutput());
        assertNotEquals(
                TaskOutcome.UP_TO_DATE,
                FunctionalSupport.outcomeOf(third, ":formatJson"),
                "an ambient OCX_PATCHES change reruns the custom task");
        FunctionalSupport.assertExecuted(third, ":formatJson");
        assertEquals(SORTED, project.read("build/data.json"));
    }

    private static void runsThenUpToDate(FixtureProject project, String task, String output) {
        String path = ":" + task;

        BuildResult first = FunctionalSupport.build(project.dir(), task);
        String text = project.read(output);
        BuildResult second = FunctionalSupport.build(project.dir(), task);

        FunctionalSupport.assertExecuted(first, path);
        assertEquals(SORTED, text, "the task wrote what jq -S . writes");
        FunctionalSupport.assertUpToDate(second, path);
        assertEquals(SORTED, project.read(output));
    }

    /**
     * Creates {@code java-custom}: fills the repository of its {@code build-logic}, includes it as a build, and splices
     * the snippets into the Java sources.
     */
    private static FixtureProject javaProject() {
        FixtureProject project = FixtureProject.create("java-custom");
        String settingsName = "settings.gradle.kts";
        String settings = project.read(settingsName);
        String include = "include(\"build-logic\")";
        assertTrue(
                settings.contains(include),
                "the generated settings include build-logic: " + settings);
        project.write(settingsName, settings.replace(include, "includeBuild(\"build-logic\")"));

        String buildFile = "build-logic/build.gradle.kts";
        project.write(
                buildFile,
                project.read(buildFile)
                        .replace("@@REPO@@", FunctionalSupport.pluginRepository().toString()));

        SnippetLibrary library = SnippetLibrary.load();
        String[] worker = library.text("worker", "java").split("(?m)^// in the task action:\\R", 2);
        assertEquals(
                2, worker.length, "the worker snippet has a parameter part and an action part");
        splice(project, "FormatJson", "custom-task", library.text("custom-task", "java"));
        splice(project, "FormatParams", "worker-params", worker[0]);
        splice(project, "FormatWorkerTask", "worker-submit", worker[1]);
        return project;
    }

    private static void splice(FixtureProject project, String type, String marker, String text) {
        String file = "build-logic/src/main/java/fixture/" + type + ".java";
        String source = project.read(file);
        String line = "//@snippet " + marker;
        assertTrue(source.contains(line), file + " has the marker " + line);
        project.write(file, source.replace(line, text.stripTrailing()));
    }
}
