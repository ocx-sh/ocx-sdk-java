package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;

/**
 * A build that creates {@code ocx.capture} and {@code ocx.environment} and never reads them starts no tool. The binary
 * of the build is a recording stand-in, so a start at configuration time shows in its log.
 */
@Tag("configuration-cache")
@Timeout(1800)
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "RecordingOcx is a sh script")
class UnreadCaptureTest {

    private static final String KOTLIN_UNREAD =
            """

            val unread = ocx.capture {
                launcher = ocx.launcherFor("jq")
                args = listOf("--version")
            }
            val unreadText = unread.standardOutput.asText.map { it.trim() }
            val unreadBytes = unread.standardOutput.asBytes
            val unreadErr = unread.standardError.asText
            val unreadExit = unread.result.map { it.exitValue }
            val unreadEnv = ocx.environment(ocx.launcherFor("jq")).map { it.binaries }
            """;

    private static final String GROOVY_UNREAD =
            """

            def unread = ocx.capture {
                launcher = ocx.launcherFor('jq')
                args = ['--version']
            }
            def unreadText = unread.standardOutput.asText.map { it.trim() }
            def unreadBytes = unread.standardOutput.asBytes
            def unreadErr = unread.standardError.asText
            def unreadExit = unread.result.map { it.exitValue }
            def unreadEnv = ocx.environment(ocx.launcherFor('jq')).map { it.binaries }
            """;

    @TempDir Path tmp;

    @Test
    void aCaptureAndAnEnvironmentThatNobodyReadsStartNoTool() throws Exception {
        runIn(
                "kts-basic",
                "build.gradle.kts",
                KOTLIN_UNREAD,
                "println(unreadText.get())",
                "println(unreadEnv.get())");
        runIn(
                "groovy-basic",
                "build.gradle",
                GROOVY_UNREAD,
                "println unreadText.get()",
                "println unreadEnv.get()");
    }

    private void runIn(
            String fixture,
            String script,
            String unread,
            String readCapture,
            String readEnvironment)
            throws Exception {
        RecordingOcx recorder =
                RecordingOcx.create(
                        Files.createDirectories(tmp.resolve(fixture)),
                        Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY")));
        FixtureProject project = FixtureProject.create(fixture);
        String text = project.read(script);
        // Keep the header (the plugin, the extension and the launchers) and replace the tasks.
        String header = text.substring(0, text.indexOf("tasks.register"));
        project.write(script, header + unread);

        build(project, recorder);
        assertEquals(List.of(), started(recorder), fixture + ": an unread value started the tool");

        // The same build reads the capture at configuration: the log shows the start.
        project.write(script, header + unread + readCapture + "\n");
        recorder.clear();
        build(project, recorder);
        assertFalse(started(recorder).isEmpty(), fixture + ": reading a capture started no tool");

        project.write(script, header + unread + readEnvironment + "\n");
        recorder.clear();
        build(project, recorder);
        assertFalse(
                started(recorder).isEmpty(), fixture + ": reading the environment started no tool");
    }

    private static void build(FixtureProject project, RecordingOcx recorder) {
        FunctionalSupport.runner(
                        project.dir(),
                        Map.of(),
                        List.of(
                                "help",
                                "--configuration-cache",
                                "-Psh.ocx.binary=" + recorder.binary()))
                .build();
    }

    private static List<String> started(RecordingOcx recorder) {
        return recorder.calls().stream().filter(call -> !call.isBlank()).toList();
    }
}
