package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * A capture runs the tool in the project directory of its launcher, wherever Gradle was started. The capture sits in a
 * subproject script and reads a relative file; the root and the subproject each hold a file with their own name in it.
 */
@Timeout(1800)
class CaptureWorkingDirTest {
    private static final String SCRIPT =
            """

            val capture = ocx.capture {
                launcher = ocx.launcherFor("jq")
                args = listOf("-r", ".name", "where.json")
            }
            println("captured=" + capture.standardOutput.asText.get().trim())
            """;

    private static FixtureProject project() {
        FixtureProject project = FixtureProject.create("kts-multi");
        Path basic = FunctionalSupport.fixturesDir().resolve("kts-basic");
        for (String file : List.of("ocx.toml", "ocx.lock")) {
            project.write(file, read(basic.resolve(file)));
        }
        project.write("a/build.gradle.kts", project.read("a/build.gradle.kts") + SCRIPT);
        project.write("a/where.json", "{\"name\": \"subproject\"}");
        project.write("where.json", "{\"name\": \"root\"}");
        return project;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void assertCaptured(BuildResult result, String where) {
        assertTrue(
                result.getOutput().contains("captured=subproject"),
                where + ": " + result.getOutput());
    }

    @Test
    void theCaptureRunsInTheProjectDirectoryWhereverGradleStarted() {
        FixtureProject project = project();

        assertCaptured(
                FunctionalSupport.runner(project.dir(), Map.of(), List.of(":a:help")).build(),
                "started from the root");
        assertCaptured(
                FunctionalSupport.runner(project.dir(), Map.of(), List.of("-p", "a", "help"))
                        .build(),
                "started with -p");
        assertCaptured(
                FunctionalSupport.runner(project.dir().resolve("a"), Map.of(), List.of("help"))
                        .build(),
                "started from the subproject directory");
    }

    @Test
    @Tag("configuration-cache")
    void theConfigurationCacheEntryIsReused() {
        FixtureProject project = project();
        List<String> args = List.of("--configuration-cache", ":a:help");

        BuildResult stored = FunctionalSupport.runner(project.dir(), Map.of(), args).build();
        BuildResult reused = FunctionalSupport.runner(project.dir(), Map.of(), args).build();

        assertCaptured(stored, "first run");
        assertTrue(reused.getOutput().contains("Reusing configuration cache."), reused.getOutput());
    }
}
