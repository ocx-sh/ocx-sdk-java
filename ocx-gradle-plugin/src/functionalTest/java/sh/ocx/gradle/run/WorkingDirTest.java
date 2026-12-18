package sh.ocx.gradle.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The directory a tool starts in: the project directory of the task by default, the {@code workingDir} when it is set.
 * The tool reads a relative file, and each directory holds a file with its own name in it.
 */
@Timeout(1800)
class WorkingDirTest {
    private static final String TASKS =
            """

            fun readsName(task: String, dir: Directory?) =
                tasks.register<sh.ocx.gradle.OcxExec>(task) {
                    launcher = ocx.launcherFor("jq")
                    executable = "jq"
                    args("-r", ".name", "where.json")
                    if (dir != null) {
                        workingDir = dir
                    }
                    standardOutputFile = layout.buildDirectory.file(task + ".txt")
                }

            readsName("byDefault", null)
            readsName("explicit", layout.projectDirectory.dir("elsewhere"))
            readsName("missing", layout.projectDirectory.dir("no-such-dir"))
            """;

    private static FixtureProject project() {
        FixtureProject project = FixtureProject.create("kts-multi");
        Path basic = FunctionalSupport.fixturesDir().resolve("kts-basic");
        for (String file : List.of("ocx.toml", "ocx.lock")) {
            project.write(file, read(basic.resolve(file)));
        }
        project.write("a/build.gradle.kts", project.read("a/build.gradle.kts") + TASKS);
        project.write("a/where.json", "{\"name\": \"subproject\"}");
        project.write("a/elsewhere/where.json", "{\"name\": \"elsewhere\"}");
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

    @Test
    void toolStartsInTheProjectDirectoryOfItsTask() {
        FixtureProject project = project();

        FunctionalSupport.runner(project.dir(), Map.of(), List.of(":a:byDefault")).build();

        assertEquals("subproject", project.read("a/build/byDefault.txt").strip());
    }

    @Test
    void toolStartsInTheWorkingDirWhenSet() {
        FixtureProject project = project();

        FunctionalSupport.runner(project.dir(), Map.of(), List.of(":a:explicit")).build();

        assertEquals("elsewhere", project.read("a/build/explicit.txt").strip());
    }

    @Test
    void missingWorkingDirFailsNamingTheProperty() {
        FixtureProject project = project();

        BuildResult failed =
                FunctionalSupport.runner(
                                project.dir(), Map.of(), List.of("--stacktrace", ":a:missing"))
                        .buildAndFail();

        String output = failed.getOutput();
        assertTrue(output.contains("sh.ocx.gradle.OcxCommandException"), output);
        assertTrue(output.contains("the working directory does not exist"), output);
        assertTrue(output.contains("set the workingDir property"), output);
        assertTrue(output.contains("no-such-dir"), output);
        assertFalse(output.contains("OcxToolException"), output);
    }
}
