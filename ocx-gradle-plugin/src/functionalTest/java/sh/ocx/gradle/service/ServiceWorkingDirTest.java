package sh.ocx.gradle.service;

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
 * The directory of a run through {@code OcxService.exec} is the project directory of its launcher, wherever Gradle was
 * started. The task reads a relative file, and the root and the subproject each hold a file with their own name in it.
 * A failure of an {@code OcxExec} task names its task path.
 */
@Timeout(1800)
class ServiceWorkingDirTest {
    private static final String TASKS =
            """

            abstract class ReadsName : DefaultTask() {
                @get:Nested abstract val tool: Property<sh.ocx.gradle.OcxLauncher>
                @get:ServiceReference(sh.ocx.gradle.OcxService.NAME)
                abstract val ocxService: Property<sh.ocx.gradle.OcxService>
                @get:OutputFile abstract val target: RegularFileProperty

                @TaskAction fun read() = target.get().asFile.outputStream().use { out ->
                    ocxService.get().exec(tool.get()) {
                        args("-r", ".name", "where.json")
                        standardOutput = out
                    }
                }
            }

            tasks.register<ReadsName>("readsName") {
                tool = ocx.launcherFor("jq")
                target = layout.buildDirectory.file("name.txt")
            }

            tasks.register<sh.ocx.gradle.OcxExec>("noSuchTool") {
                launcher = ocx.launcherFor("jq")
                executable = "no-such-tool"
            }
            """;

    private static FixtureProject project() {
        FixtureProject project = FixtureProject.create("kts-multi");
        Path basic = FunctionalSupport.fixturesDir().resolve("kts-basic");
        for (String file : List.of("ocx.toml", "ocx.lock")) {
            project.write(file, read(basic.resolve(file)));
        }
        project.write("a/build.gradle.kts", project.read("a/build.gradle.kts") + TASKS);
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

    private static String nameOf(FixtureProject project) {
        return project.read("a/build/name.txt").strip();
    }

    @Test
    void theRunStartsInTheProjectDirectoryWhereverGradleStarted() {
        FixtureProject project = project();

        FunctionalSupport.runner(project.dir(), Map.of(), List.of(":a:readsName")).build();
        assertEquals("subproject", nameOf(project), "started from the root");

        project.write("a/build/name.txt", "");
        FunctionalSupport.runner(
                        project.dir(), Map.of(), List.of("-p", "a", "readsName", "--rerun-tasks"))
                .build();
        assertEquals("subproject", nameOf(project), "started with -p");

        project.write("a/build/name.txt", "");
        FunctionalSupport.runner(project.dir().resolve("a"), Map.of(), List.of("readsName"))
                .build();
        assertEquals("subproject", nameOf(project), "started from the subproject directory");
    }

    @Test
    void theLauncherKeepsTheDirectoryInTheConfigurationCache() {
        FixtureProject project = project();
        List<String> args = List.of("--configuration-cache", ":a:readsName", "--rerun-tasks");

        FunctionalSupport.runner(project.dir(), Map.of(), args).build();
        project.write("a/build/name.txt", "");
        BuildResult reused = FunctionalSupport.runner(project.dir(), Map.of(), args).build();

        assertTrue(reused.getOutput().contains("Reusing configuration cache."), reused.getOutput());
        assertEquals("subproject", nameOf(project));
    }

    @Test
    void anOcxExecFailureNamesItsTaskPath() {
        FixtureProject project = project();

        BuildResult failed =
                FunctionalSupport.runner(project.dir(), Map.of(), List.of(":a:noSuchTool"))
                        .buildAndFail();

        String output = failed.getOutput();
        assertTrue(output.contains("for task ':a:noSuchTool'"), output);
        assertFalse(output.contains("for task 'ocx.exec'"), output);
    }
}
