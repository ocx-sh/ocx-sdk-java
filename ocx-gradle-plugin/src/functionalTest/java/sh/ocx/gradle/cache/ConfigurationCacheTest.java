package sh.ocx.gradle.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The configuration cache entry of a build that runs {@code pretty} survives an edit of {@code ocx.lock} and a change
 * of an ambient {@code OCX_*} variable: both reuse the entry and rerun the task. A changed auth token reuses it too and
 * leaves the task up to date and cacheable. The rows tagged
 * {@code configuration-cache} run it on both build script languages.
 */
@Tag("configuration-cache")
@Timeout(1800)
class ConfigurationCacheTest {

    private static final String PRETTY = ":pretty";
    private static final String REUSED = "Reusing configuration cache.";
    private static final String PROBLEMS = "Configuration cache problems";
    private static final String TOKEN = "OCX_AUTH_PATCHES_INVALID_TOKEN";
    private static final String PATCHES = "{\"registry\": \"patches.invalid/rules\"}";

    @Test
    void lockAndAmbientEditsKeepTheEntryKts() {
        lockAndAmbientEditsKeepTheEntry("kts-basic");
    }

    @Test
    void lockAndAmbientEditsKeepTheEntryGroovy() {
        lockAndAmbientEditsKeepTheEntry("groovy-basic");
    }

    private static void lockAndAmbientEditsKeepTheEntry(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);
        BuildResult first = run(project, Map.of(), "first");
        BuildResult second = run(project, Map.of(), "second");
        project.write("ocx.lock", project.read("ocx.lock") + "# edited\n");
        BuildResult third = run(project, Map.of(), "third");
        BuildResult fourth = run(project, Map.of("OCX_PATCHES", PATCHES), "fourth");

        assertFalse(first.getOutput().contains(REUSED), "the first run has no entry to reuse");
        FunctionalSupport.assertExecuted(first, PRETTY);
        assertReused(second, "second run, nothing changed");
        assertReused(third, "third run, after the edit of ocx.lock");
        assertReused(fourth, "fourth run, after the change of OCX_PATCHES");
        FunctionalSupport.assertExecuted(third, PRETTY);
        FunctionalSupport.assertExecuted(fourth, PRETTY);
        assertTrue(
                project.read("build/pretty.json").contains("\"a\""),
                "the rerun wrote the tool's output");
        assertEquals(
                0,
                second.getOutput().lines().filter(l -> l.contains(PROBLEMS)).count(),
                second.getOutput());
    }

    @Test
    void anAuthTokenChangeKeepsTheEntryAndTheTaskUpToDate() {
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts") + "\napply(plugin = \"base\")\n");
        String args = "--configuration-cache";

        BuildResult first = FunctionalSupport.build(project.dir(), "pretty", args, "--build-cache");
        BuildResult second =
                FunctionalSupport.build(
                        project.dir(),
                        Map.of(TOKEN, "first-secret"),
                        "pretty",
                        args,
                        "--build-cache");
        BuildResult third =
                FunctionalSupport.build(
                        project.dir(),
                        Map.of(TOKEN, "second-secret"),
                        "clean",
                        "pretty",
                        args,
                        "--build-cache");

        FunctionalSupport.assertExecuted(first, PRETTY);
        assertReused(second, "second run, after OCX_AUTH_*_TOKEN was set");
        FunctionalSupport.assertUpToDate(second, PRETTY);
        FunctionalSupport.assertFromCache(third, PRETTY);
        for (BuildResult result : List.of(first, second, third)) {
            assertFalse(result.getOutput().contains(PROBLEMS), result.getOutput());
            assertFalse(result.getOutput().contains("secret"), "the token is never printed");
        }
    }

    private static BuildResult run(FixtureProject project, Map<String, String> env, String name) {
        BuildResult result =
                FunctionalSupport.build(project.dir(), env, "pretty", "--configuration-cache");
        assertFalse(result.getOutput().contains(PROBLEMS), name + " run: " + result.getOutput());
        return result;
    }

    private static void assertReused(BuildResult result, String which) {
        assertTrue(result.getOutput().contains(REUSED), which + ": " + result.getOutput());
    }
}
