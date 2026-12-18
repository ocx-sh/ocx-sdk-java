package sh.ocx.gradle.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * Launchers that read other project files than the default one. The fixtures hold {@code ocx.toml} with {@code jq},
 * {@code tools/ocx.toml} with {@code task} and a subproject {@code a} that sets {@code projectFile} on its extension
 * to its own {@code tools/ocx.toml}. No file lists the tool of the other, so a launcher that reads a wrong file fails.
 * The cases run on both build script languages, except the configuration cache case, which runs on Kotlin.
 */
@Timeout(1800)
class ProjectFileTest {

    private static final String KTS = "kts-projects";
    private static final String GROOVY = "groovy-projects";
    private static final String JQ = ":jqVersion";
    private static final String TASK = ":taskVersion";
    private static final String SUB = ":a:taskVersion";
    private static final String REUSED = "Reusing configuration cache.";
    private static final String PROBLEMS = "Configuration cache problems";

    @ParameterizedTest
    @ValueSource(strings = {KTS, GROOVY})
    void oneProjectRunsToolsOfTwoProjectFiles(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);

        BuildResult result = FunctionalSupport.build(project.dir(), JQ, TASK);

        FunctionalSupport.assertExecuted(result, JQ);
        FunctionalSupport.assertExecuted(result, TASK);
        assertEquals("jq-1.8.2", project.read("build/jq.txt").strip(), "ocx.toml holds jq");
        assertEquals("3.53.1", project.read("build/task.txt").strip(), "tools/ocx.toml holds task");
    }

    @ParameterizedTest
    @ValueSource(strings = {KTS, GROOVY})
    void aSubprojectReadsItsOwnFileAndTheRootKeepsTheDefault(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);

        BuildResult result = FunctionalSupport.build(project.dir(), "jqVersion", SUB);

        FunctionalSupport.assertExecuted(result, JQ);
        FunctionalSupport.assertExecuted(result, SUB);
        assertEquals("jq-1.8.2", project.read("build/jq.txt").strip(), "the root reads ocx.toml");
        assertEquals(
                "3.53.1",
                project.read("a/build/task.txt").strip(),
                "the subproject reads its tools/ocx.toml");
    }

    @ParameterizedTest
    @ValueSource(strings = {KTS, GROOVY})
    void theKeyFollowsTheFileOfTheLauncher(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);
        String[] tasks = {"jqVersion", "taskVersion"};
        FunctionalSupport.assertExecuted(FunctionalSupport.build(project.dir(), tasks), TASK);
        BuildResult idle = FunctionalSupport.build(project.dir(), tasks);
        FunctionalSupport.assertUpToDate(idle, JQ);
        FunctionalSupport.assertUpToDate(idle, TASK);
        FunctionalSupport.assertUpToDate(idle, SUB);

        project.write("tools/ocx.lock", project.read("tools/ocx.lock") + "# edited\n");
        BuildResult second = FunctionalSupport.build(project.dir(), tasks);

        FunctionalSupport.assertExecuted(second, TASK);
        FunctionalSupport.assertUpToDate(second, JQ);
        FunctionalSupport.assertUpToDate(second, SUB);

        project.write("ocx.lock", project.read("ocx.lock") + "# edited\n");
        BuildResult third = FunctionalSupport.build(project.dir(), tasks);

        FunctionalSupport.assertExecuted(third, JQ);
        FunctionalSupport.assertUpToDate(third, TASK);
        FunctionalSupport.assertUpToDate(third, SUB);
    }

    @Tag("configuration-cache")
    @ParameterizedTest
    @ValueSource(strings = {KTS})
    void theConfigurationCacheEntryIsReused(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);
        String cache = "--configuration-cache";
        String[] tasks = {"jqVersion", "taskVersion", cache};

        BuildResult first = FunctionalSupport.build(project.dir(), tasks);
        BuildResult second = FunctionalSupport.build(project.dir(), tasks);
        project.write("tools/ocx.lock", project.read("tools/ocx.lock") + "# edited\n");
        BuildResult third = FunctionalSupport.build(project.dir(), tasks);

        assertFalse(first.getOutput().contains(REUSED), "the first run has no entry to reuse");
        FunctionalSupport.assertExecuted(first, TASK);
        assertReused(second, "second run, nothing changed");
        FunctionalSupport.assertUpToDate(second, JQ);
        FunctionalSupport.assertUpToDate(second, TASK);
        FunctionalSupport.assertUpToDate(second, SUB);
        assertReused(third, "third run, after the edit of tools/ocx.lock");
        FunctionalSupport.assertExecuted(third, TASK);
        FunctionalSupport.assertUpToDate(third, JQ);
        for (BuildResult result : new BuildResult[] {first, second, third}) {
            assertFalse(result.getOutput().contains(PROBLEMS), result.getOutput());
        }
    }

    private static void assertReused(BuildResult result, String which) {
        assertTrue(result.getOutput().contains(REUSED), which + ": " + result.getOutput());
    }
}
