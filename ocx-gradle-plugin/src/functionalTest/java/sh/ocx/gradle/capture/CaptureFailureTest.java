package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The edges of {@code ocx.capture} and {@code ocx.environment} at configuration time: a tool that exits non-zero, a
 * tolerated exit value, the result part, the bytes of a stream, and a build with no ocx binary.
 */
@Tag("configuration-cache")
@Timeout(1800)
class CaptureFailureTest {
    private static final String KOTLIN =
            """

            val bad = ocx.capture {
                launcher = ocx.launcherFor("jq")
                executable = "sh"
                args = listOf("-c", "exit 3")
                passEnvironment = setOf("PATH")
            }
            val failure = runCatching { bad.standardOutput.asText.get() }.exceptionOrNull()
            val tool = generateSequence(failure) { it.cause }
                .filterIsInstance<sh.ocx.gradle.OcxToolException>().firstOrNull()
            println("tool-exit=${tool?.exitValue}")
            println("tool-executable=${tool?.executable}")
            val tolerated = ocx.capture {
                launcher = ocx.launcherFor("jq")
                executable = "sh"
                args = listOf("-c", "cat '" + layout.projectDirectory.file("payload.bin").asFile.absolutePath + "'; echo oops >&2; exit 3")
                ignoreExitValue = true
                passEnvironment = setOf("PATH")
            }
            println("result-exit=${tolerated.result.get().exitValue}")
            println("bytes=" + tolerated.standardOutput.asBytes.get().joinToString("") { "%02x".format(it) })
            println("stderr=" + tolerated.standardError.asText.get().trim())
            """;

    private static final String GROOVY =
            """

            def bad = ocx.capture {
                launcher = ocx.launcherFor('jq')
                executable = 'sh'
                args = ['-c', 'exit 3']
                passEnvironment = ['PATH']
            }
            def failure = null
            try {
                bad.standardOutput.asText.get()
            } catch (Throwable t) {
                failure = t
            }
            def tool = null
            for (def cause = failure; cause != null && tool == null; cause = cause.cause) {
                if (cause instanceof sh.ocx.gradle.OcxToolException) {
                    tool = cause
                }
            }
            println "tool-exit=${tool?.exitValue}"
            println "tool-executable=${tool?.executable}"
            def tolerated = ocx.capture {
                launcher = ocx.launcherFor('jq')
                executable = 'sh'
                args = ['-c', "cat '" + layout.projectDirectory.file('payload.bin').asFile.absolutePath + "'; echo oops >&2; exit 3"]
                ignoreExitValue = true
                passEnvironment = ['PATH']
            }
            println "result-exit=${tolerated.result.get().exitValue}"
            println 'bytes=' + tolerated.standardOutput.asBytes.get().collect { String.format('%02x', it & 0xff) }.join('')
            println 'stderr=' + tolerated.standardError.asText.get().trim()
            """;

    @TempDir Path tmp;

    @Test
    void aFailingToolAToleratedExitAndTheBytesOfAStream() {
        check("kts-capture", "build.gradle.kts", KOTLIN);
        check("groovy-capture", "build.gradle", GROOVY);
    }

    private static void check(String fixture, String script, String addition) {
        FixtureProject project = FixtureProject.create(fixture);
        project.write(script, project.read(script) + addition);
        // Not valid UTF-8, so the bytes differ from the text.
        try {
            Files.write(project.path("payload.bin"), new byte[] {(byte) 0xff, 0, 'a'});
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }

        String output = FunctionalSupport.build(project.dir(), "help").getOutput();

        assertTrue(output.contains("tool-exit=3"), fixture + ": " + output);
        assertTrue(output.contains("tool-executable=sh"), fixture + ": " + output);
        assertTrue(output.contains("result-exit=3"), fixture + ": " + output);
        assertTrue(output.contains("bytes=ff0061"), fixture + ": " + output);
        assertTrue(output.contains("stderr=oops"), fixture + ": " + output);
    }

    @Test
    void aFailingToolStopsTheBuildWithItsExitValue() {
        FixtureProject project = FixtureProject.create("kts-capture");
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts")
                        + """

                        ocx.capture {
                            launcher = ocx.launcherFor("jq")
                            executable = "sh"
                            args = listOf("-c", "echo broken >&2; exit 3")
                            passEnvironment = setOf("PATH")
                        }.standardOutput.asText.get()
                        """);

        String output = FunctionalSupport.buildAndFail(project.dir(), "help").getOutput();

        assertTrue(output.contains("non-zero exit value 3"), output);
        assertTrue(output.contains("broken"), output);
    }

    @Test
    void aMissingBinaryNamesTheNextStep() throws IOException {
        Path emptyPath = Files.createDirectories(tmp.resolve("empty-path"));
        Map<String, String> noOcx = Map.of("PATH", emptyPath.toString(), "OCX_BINARY_PIN", "");

        // No download mode: the message names the property.
        String plain = missing(noOcx, true, "-Psh.ocx.binary=");
        assertTrue(plain.contains("no ocx binary was found"), plain);
        assertTrue(plain.contains("task 'ocx.capture'"), plain);
        assertTrue(plain.contains("set sh.ocx.download=true"), plain);

        // Download mode while offline: the message asks for one online run.
        String offline = missing(noOcx, true, "-Psh.ocx.binary=", "-Psh.ocx.download=true");
        assertTrue(offline.contains("offline"), offline);
        assertTrue(offline.contains("ocxProvision online once"), offline);
        assertFalse(offline.contains("set sh.ocx.download=true"), offline);

        // Download mode online: the message names the task that downloads.
        String online = missing(noOcx, false, "-Psh.ocx.binary=", "-Psh.ocx.download=true");
        assertTrue(online.contains("Run ./gradlew ocxProvision to download it"), online);
        assertFalse(online.contains("online once"), online);
    }

    @Test
    void anEnvironmentReportWithNoBinaryFailsTheSameWay() throws IOException {
        Path emptyPath = Files.createDirectories(tmp.resolve("empty-path"));
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts")
                        + "\nprintln(ocx.environment(ocx.launcherFor(\"jq\")).get().binaries)\n");

        String output =
                FunctionalSupport.buildAndFail(
                                project.dir(),
                                Map.of("PATH", emptyPath.toString(), "OCX_BINARY_PIN", ""),
                                "help",
                                "-Psh.ocx.binary=")
                        .getOutput();

        assertTrue(output.contains("task 'ocx.environment'"), output);
        assertTrue(output.contains("no ocx binary was found"), output);
        assertTrue(output.contains("set sh.ocx.download=true"), output);
    }

    private String missing(Map<String, String> environment, boolean offline, String... properties) {
        FixtureProject project = FixtureProject.create("kts-capture");
        List<String> arguments = new java.util.ArrayList<>(List.of("help"));
        arguments.addAll(List.of(properties));
        GradleRunner runner = FunctionalSupport.runner(project.dir(), environment, arguments);
        if (!offline) {
            runner =
                    runner.withArguments(
                            runner.getArguments().stream()
                                    .filter(argument -> !argument.equals("--offline"))
                                    .toList());
        }
        return runner.buildAndFail().getOutput();
    }
}
