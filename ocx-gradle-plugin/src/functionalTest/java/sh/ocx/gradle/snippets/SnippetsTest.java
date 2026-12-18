package sh.ocx.gradle.snippets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;
import sh.ocx.gradle.support.SnippetLibrary;

/**
 * The guide snippets {@code session}, {@code host-independent}, {@code capture}, {@code environment} and {@code
 * binary-properties}, spliced verbatim into a build script of each DSL (or written verbatim into {@code
 * gradle.properties}) and run.
 */
@Tag("configuration-cache")
@Timeout(1800)
class SnippetsTest {
    private static final String[] FIXTURES = {"kts-snippets", "groovy-snippets"};
    private static final String STORED = "Configuration cache entry stored.";
    private static final String REUSED = "Reusing configuration cache.";
    private static final String MIRRORS = "CORP_OCX_MIRRORS";
    private static final String SAMPLE_BINARY = "/opt/ocx/bin/ocx";

    @TempDir Path tmp;

    @Test
    void theSnippetsConfigureAndRunInBothDsls() throws IOException {
        for (String fixture : FIXTURES) {
            FixtureProject project = FixtureProject.create(fixture);
            Map<String, String> env = Map.of(MIRRORS, "{\"mirror.invalid\": \"mirror2.invalid\"}");

            BuildResult first =
                    FunctionalSupport.build(
                            project.dir(),
                            env,
                            "hostIndependent",
                            "printBinaries",
                            "--configuration-cache");

            String output = first.getOutput();
            assertTrue(output.contains(STORED), fixture + ": " + output);
            // The capture snippet sets the version at configuration from the stdout of jq.
            assertTrue(output.contains("captured=jq-1.8.2"), fixture + ": " + output);
            // The environment snippet prints the binaries of the pinned environment at execution.
            assertTrue(output.contains("[jq]"), fixture + ": " + output);
            assertEquals(
                    "jq-1.8.2",
                    Files.readString(project.path("build/host-independent.txt")).strip(),
                    fixture + ": the host-independent launcher ran jq");

            BuildResult second =
                    FunctionalSupport.build(
                            project.dir(),
                            env,
                            "hostIndependent",
                            "printBinaries",
                            "--configuration-cache");
            assertTrue(second.getOutput().contains(REUSED), fixture + ": " + second.getOutput());
            assertTrue(second.getOutput().contains("[jq]"), fixture + ": " + second.getOutput());
        }
    }

    @Test
    void theSessionSnippetPassesItsValuesToOcx() {
        for (String fixture : FIXTURES) {
            FixtureProject project = FixtureProject.create(fixture);

            // ocx refuses a malformed OCX_MIRRORS, so the failure shows the value reached it.
            BuildResult failed =
                    FunctionalSupport.buildAndFail(
                            project.dir(), Map.of(MIRRORS, "not-json"), "help");

            assertTrue(
                    failed.getOutput().contains("OCX_MIRRORS"),
                    fixture + ": " + failed.getOutput());
        }
    }

    @Test
    void theBinaryPropertiesAreReadFromGradleProperties() throws IOException {
        assumeFalse(
                System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win"),
                "the recording ocx is a sh script, so no Windows run reads sh.ocx.binary or sh.ocx.download from gradle.properties");
        String text = SnippetLibrary.load().text("binary-properties", "properties");
        assertTrue(text.contains("sh.ocx.binary=" + SAMPLE_BINARY + "\n"), text);
        assertTrue(text.contains("sh.ocx.download=true\n"), text);

        // sh.ocx.binary names the recording ocx: the capture of the build runs through it.
        RecordingOcx recorder =
                RecordingOcx.create(
                        Files.createDirectory(tmp.resolve("recorder")),
                        Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY")));
        FixtureProject adopted = FixtureProject.create("kts-snippets");
        adopted.write(
                "gradle.properties", text.replace(SAMPLE_BINARY, recorder.binary().toString()));
        withoutBinaryArgument(FunctionalSupport.runner(adopted.dir(), Map.of(), List.of("help")))
                .build();
        assertFalse(
                recorder.calls().isEmpty(), "the build did not run the binary of sh.ocx.binary");

        // No binary and sh.ocx.download=true: the message names ocxProvision. The same text without
        // the download line gives the message that names the property.
        Path emptyPath = Files.createDirectory(tmp.resolve("no-ocx-on-path"));
        Map<String, String> noOcx = Map.of("PATH", emptyPath.toString(), "OCX_BINARY_PIN", "");
        String noBinary = text.replace(SAMPLE_BINARY, "");
        FixtureProject download = FixtureProject.create("kts-snippets");
        download.write("gradle.properties", noBinary);
        String withDownload =
                withoutBinaryArgument(
                                FunctionalSupport.runner(download.dir(), noOcx, List.of("help")))
                        .buildAndFail()
                        .getOutput();
        assertTrue(withDownload.contains("ocxProvision"), withDownload);
        assertFalse(withDownload.contains("set sh.ocx.download=true"), withDownload);

        FixtureProject plain = FixtureProject.create("kts-snippets");
        plain.write("gradle.properties", noBinary.replace("sh.ocx.download=true\n", ""));
        String withoutDownload =
                withoutBinaryArgument(FunctionalSupport.runner(plain.dir(), noOcx, List.of("help")))
                        .buildAndFail()
                        .getOutput();
        assertTrue(withoutDownload.contains("set sh.ocx.download=true"), withoutDownload);
        assertFalse(withoutDownload.contains("ocxProvision"), withoutDownload);
    }

    /** The support class passes the binary on the command line, which would win over gradle.properties. */
    private static GradleRunner withoutBinaryArgument(GradleRunner runner) {
        return runner.withArguments(
                runner.getArguments().stream()
                        .filter(argument -> !argument.startsWith("-Psh.ocx.binary="))
                        .toList());
    }
}
