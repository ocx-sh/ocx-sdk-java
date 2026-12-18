package sh.ocx.gradle.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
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
 * The two kinds of failure of a tool task: the tool's own non-zero exit, and a failure of {@code ocx} that carries a
 * slug and a hint. The build output of a failed task shows the exception type after {@code --stacktrace}.
 */
@Timeout(1800)
class FailureTest {
    private static final String TASKS =
            """

            tasks.register<sh.ocx.gradle.OcxExec>("toolFails") {
                launcher = ocx.launcherFor("jq")
                executable = "jq"
                args("-n", "halt_error(3)")
                standardOutputFile = layout.buildDirectory.file("tool-fails.txt")
            }

            tasks.register<sh.ocx.gradle.OcxExec>("toolFailsIgnored") {
                launcher = ocx.launcherFor("jq")
                executable = "jq"
                args("-n", "halt_error(3)")
                ignoreExitValue = true
                standardOutputFile = layout.buildDirectory.file("tool-ignored.txt")
            }

            tasks.register<sh.ocx.gradle.OcxExec>("noSuchTool") {
                launcher = ocx.launcherFor("jq")
                executable = "no-such-tool-7f3a"
                standardOutputFile = layout.buildDirectory.file("no-such-tool.txt")
            }
            """;

    private static BuildResult fail(FixtureProject project, String task) {
        return FunctionalSupport.runner(project.dir(), Map.of(), List.of("--stacktrace", task))
                .buildAndFail();
    }

    private static String contentOf(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void toolAndOcxFailuresDiffer() {
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write("build.gradle.kts", project.read("build.gradle.kts") + TASKS);

        BuildResult tool = fail(project, "toolFails");
        String toolOutput = tool.getOutput();
        assertTrue(
                toolOutput.contains("sh.ocx.gradle.OcxToolException"),
                "not a tool failure: " + toolOutput);
        assertFalse(toolOutput.contains("OcxCommandException"), toolOutput);
        assertTrue(toolOutput.contains("finished with non-zero exit value 3"), toolOutput);

        BuildResult ignored =
                FunctionalSupport.runner(project.dir(), Map.of(), List.of("toolFailsIgnored"))
                        .build();
        FunctionalSupport.assertExecuted(ignored, ":toolFailsIgnored");

        BuildResult ocx = fail(project, "noSuchTool");
        String ocxOutput = ocx.getOutput();
        assertTrue(
                ocxOutput.contains("sh.ocx.gradle.OcxCommandException"),
                "not an ocx failure: " + ocxOutput);
        assertFalse(ocxOutput.contains("OcxToolException"), ocxOutput);
        assertTrue(ocxOutput.contains("command_not_found"), ocxOutput);
        assertTrue(ocxOutput.contains("executable"), "the hint names executable: " + ocxOutput);

        Path out = project.path("build/no-such-tool.txt");
        String written = Files.exists(out) ? contentOf(out) : "";
        assertEquals("", written, "the output file of the failed task holds a document");
    }
}
