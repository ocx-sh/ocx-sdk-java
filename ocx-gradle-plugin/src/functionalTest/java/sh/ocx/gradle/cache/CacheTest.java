package sh.ocx.gradle.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The up-to-date check and the build cache of an {@code OcxExec} task that runs {@code jq} from the guide snippets: a
 * second run is up to date, a run after {@code clean} comes from the cache, a copy of the project whose {@code ocx.lock}
 * has other line endings hits the same cache entry, and a task without {@code outputs.cacheIf} never does. The tool's
 * output is read from the files the task writes, and the verdicts are task outcomes.
 */
@Timeout(1800)
class CacheTest {

    private static final String PRETTY = ":pretty";
    private static final String CACHE_IF = "    outputs.cacheIf { true }\n";

    @Test
    void secondRunIsUpToDate() {
        FixtureProject project = prettyProject();

        BuildResult first = FunctionalSupport.build(project.dir(), "pretty", "--build-cache");
        String output = project.read("build/pretty.json");
        BuildResult second = FunctionalSupport.build(project.dir(), "pretty", "--build-cache");
        BuildResult third =
                FunctionalSupport.build(project.dir(), "clean", "pretty", "--build-cache");

        FunctionalSupport.assertExecuted(first, PRETTY);
        assertTrue(
                output.indexOf("\"a\"") < output.indexOf("\"b\""),
                "jq -S sorts the keys of src/data.json: " + output);
        FunctionalSupport.assertUpToDate(second, PRETTY);
        FunctionalSupport.assertFromCache(third, PRETTY);
        assertEquals(
                output, project.read("build/pretty.json"), "the cache restores the same bytes");
    }

    @Test
    void lineEndingsDoNotMiss() {
        FixtureProject lf = prettyProject();
        FunctionalSupport.assertExecuted(
                FunctionalSupport.build(lf.dir(), "pretty", "--build-cache"), PRETTY);

        FixtureProject crlf = prettyProject();
        shareCache(lf, crlf);
        String lock = crlf.read("ocx.lock");
        assertFalse(lock.contains("\r"), "the fixture lock starts with LF line endings");
        crlf.write("ocx.lock", lock.replace("\n", "\r\n"));
        assertTrue(crlf.read("ocx.lock").contains("\r\n"), "the copy of the lock has CRLF");

        BuildResult result = FunctionalSupport.build(crlf.dir(), "pretty", "--build-cache");

        FunctionalSupport.assertFromCache(result, PRETTY);
    }

    @Test
    void execIsNotCacheableByDefault() {
        FixtureProject cacheable = prettyProject();
        FunctionalSupport.assertExecuted(
                FunctionalSupport.build(cacheable.dir(), "pretty", "--build-cache"), PRETTY);

        FixtureProject plain = prettyProject();
        String script = plain.read("build.gradle.kts");
        assertTrue(script.contains(CACHE_IF), "the snippet opts in with outputs.cacheIf");
        plain.write("build.gradle.kts", script.replace(CACHE_IF, ""));
        shareCache(cacheable, plain);

        BuildResult result = FunctionalSupport.build(plain.dir(), "pretty", "--build-cache");

        assertNotEquals(
                TaskOutcome.FROM_CACHE,
                FunctionalSupport.outcomeOf(result, PRETTY),
                "a task without outputs.cacheIf never loads an entry");
        FunctionalSupport.assertExecuted(result, PRETTY);
    }

    /** The {@code kts-basic} fixture with the {@code base} plugin, which brings {@code clean}. */
    private static FixtureProject prettyProject() {
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts") + "\napply(plugin = \"base\")\n");
        return project;
    }

    /** Points the build cache of {@code to} at the one of {@code from}, so both builds share their entries. */
    private static void shareCache(FixtureProject from, FixtureProject to) {
        String relative = "file(\"build-cache\")";
        String settings = to.read("settings.gradle.kts");
        assertTrue(
                settings.contains(relative), "the generated settings name the cache: " + settings);
        String absolute = from.path("build-cache").toString().replace('\\', '/');
        to.write("settings.gradle.kts", settings.replace(relative, "file(\"" + absolute + "\")"));
        try (Stream<Path> entries = Files.list(from.path("build-cache"))) {
            assertTrue(entries.findAny().isPresent(), "the first build stored an entry");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
