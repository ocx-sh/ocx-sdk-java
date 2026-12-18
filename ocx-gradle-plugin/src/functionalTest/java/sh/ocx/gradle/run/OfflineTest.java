package sh.ocx.gradle.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * An offline build reaches {@code ocx}: a cold store is exit 79 with a hint that names {@code ocxPull}, and a warm
 * store runs. The support class passes {@code --offline} to every build, so no registry is needed.
 */
@Timeout(1800)
class OfflineTest {
    @TempDir Path temp;

    @Test
    void offlineReachesOcx() throws IOException {
        FixtureProject project = FixtureProject.create("kts-basic");
        Path cold = Files.createDirectories(temp.resolve("cold-ocx-home"));

        BuildResult refused =
                FunctionalSupport.runner(
                                project.dir(),
                                Map.of("OCX_HOME", cold.toString()),
                                List.of("--stacktrace", "pretty"))
                        .buildAndFail();
        String output = refused.getOutput();
        assertTrue(output.contains("sh.ocx.gradle.OcxCommandException"), output);
        assertTrue(output.contains("(ocx exit 79,"), "the exit code 79 is missing: " + output);
        assertTrue(output.contains("ocxPull"), "the hint does not name ocxPull: " + output);
        Path out = project.path("build/pretty.json");
        assertEquals(
                "",
                Files.exists(out) ? Files.readString(out, StandardCharsets.UTF_8) : "",
                "the cold run wrote output");

        BuildResult warm =
                FunctionalSupport.runner(project.dir(), Map.of(), List.of("pretty")).build();
        FunctionalSupport.assertExecuted(warm, ":pretty");
        assertTrue(Files.exists(project.path("build/pretty.json")), "the warm run wrote no output");
    }
}
