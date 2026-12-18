package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * {@code ocx.capture} runs the tool at configuration time, and each part of its output is fingerprinted on its own: a
 * changed part that the build does not read keeps the configuration cache entry, and a changed part it reads does not.
 * The fixtures run {@code jq}, which prints the content of {@code out.txt} on stdout and a new time stamp on stderr.
 */
@Tag("configuration-cache")
@Timeout(1800)
class CaptureTest {
    private static final String STORED = "Configuration cache entry stored.";
    private static final String REUSED = "Reusing configuration cache.";
    private static final String TOKEN = "OCX_AUTH_EXAMPLE_COM_TOKEN";

    @TempDir Path tmp;

    @Test
    void captureFingerprintsTheOutput() {
        for (String fixture : new String[] {"kts-capture", "groovy-capture"}) {
            FixtureProject project = FixtureProject.create(fixture);

            // Stderr differs between the first two runs, and the build reads stdout only.
            BuildResult first = cached(project);
            assertTrue(first.getOutput().contains(STORED), fixture + ": " + first.getOutput());
            assertTrue(
                    first.getOutput().contains("captured=alpha"),
                    fixture + ": the capture did not run: " + first.getOutput());
            BuildResult second = cached(project);
            assertTrue(second.getOutput().contains(REUSED), fixture + ": " + second.getOutput());

            // A secret or transport variable of ocx never enters the fingerprint.
            BuildResult third = cached(project, Map.of(TOKEN, "changed-" + fixture));
            assertTrue(third.getOutput().contains(REUSED), fixture + ": " + third.getOutput());

            // A changed stdout is a miss, and the new value is the one the build reads.
            project.write("out.txt", "beta\n");
            BuildResult fourth = cached(project);
            assertFalse(fourth.getOutput().contains(REUSED), fixture + ": " + fourth.getOutput());
            assertTrue(fourth.getOutput().contains(STORED), fixture + ": " + fourth.getOutput());
            assertTrue(
                    fourth.getOutput().contains("captured=beta"),
                    fixture + ": " + fourth.getOutput());
        }
    }

    @Test
    void aStderrThatIsReadIsFingerprinted() {
        for (String fixture : new String[] {"kts-capture", "groovy-capture"}) {
            FixtureProject project = FixtureProject.create(fixture);

            BuildResult first = cached(project, "-Pcapture.part=stderr");
            assertTrue(first.getOutput().contains(STORED), fixture + ": " + first.getOutput());
            BuildResult second = cached(project, "-Pcapture.part=stderr");

            assertFalse(second.getOutput().contains(REUSED), fixture + ": " + second.getOutput());
            assertTrue(second.getOutput().contains(STORED), fixture + ": " + second.getOutput());
        }
    }

    @Test
    void downloadModeWithNoAdoptedBinaryNamesOcxProvision() throws IOException {
        FixtureProject project = FixtureProject.create("kts-capture");
        Path empty = Files.createDirectories(tmp.resolve("empty-path"));
        // The runner passes the environment of the test on, and ocx sets a pin in the environment
        // of its children.

        BuildResult failed =
                FunctionalSupport.buildAndFail(
                        project.dir(),
                        Map.of("PATH", empty.toString(), "OCX_BINARY_PIN", ""),
                        "help",
                        "--configuration-cache",
                        "-Psh.ocx.binary=",
                        "-Psh.ocx.download=true");

        assertTrue(failed.getOutput().contains("ocxProvision"), failed.getOutput());
        assertTrue(failed.getOutput().contains("no ocx binary was found"), failed.getOutput());
    }

    private static BuildResult cached(FixtureProject project, String... extra) {
        return cached(project, Map.of(), extra);
    }

    private static BuildResult cached(
            FixtureProject project, Map<String, String> environment, String... extra) {
        String[] arguments = new String[extra.length + 2];
        arguments[0] = "help";
        arguments[1] = "--configuration-cache";
        System.arraycopy(extra, 0, arguments, 2, extra.length);
        return FunctionalSupport.build(project.dir(), environment, arguments);
    }
}
