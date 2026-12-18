package sh.ocx.gradle.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * An {@code ocx} that is older than the plugin needs is refused before any tool starts, and the message names the
 * binary source, the refused subject, what was expected and what was found.
 */
@Timeout(1800)
class VersionTest {
    // Either the contract subject with both versions, or the plain version floor.
    private static final Pattern MISMATCH =
            Pattern.compile("speaks (.+?) v(\\d\\S*); this plugin needs v(\\d\\S*?)\\.");
    private static final Pattern OLD = Pattern.compile("is (\\S+), older than (\\S+?)\\.");

    @Test
    void olderBinaryIsRefused() throws IOException {
        String previous = FunctionalSupport.environment("OCX_SDK_TEST_PREVIOUS_BINARY");
        FixtureProject project = FixtureProject.create("kts-basic");

        for (String task : List.of("pretty", "prettyAdHoc", "printEnv")) {
            String output =
                    FunctionalSupport.runner(
                                    project.dir(),
                                    Map.of(),
                                    List.of("-Psh.ocx.binary=" + previous, task))
                            .buildAndFail()
                            .getOutput();

            assertTrue(output.contains("sh.ocx.binary"), task + ": no source: " + output);
            Matcher mismatch = MISMATCH.matcher(output);
            Matcher old = OLD.matcher(output);
            assertTrue(
                    mismatch.find() || old.find(),
                    task + ": no subject, expected and found: " + output);
            // The task opens its output file before the call, so the file may exist; a tool that
            // ran leaves text in it.
            Path file = project.path("build/" + outputOf(task));
            assertEquals(
                    "",
                    Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "",
                    task + ": the tool started and wrote its output");
        }
    }

    @Test
    void aMissingVariableFailsNamingIt() {
        // The reader of the variable is the shared support class: no default stands in for a
        // missing one.
        IllegalStateException failure =
                assertThrows(
                        IllegalStateException.class,
                        () -> FunctionalSupport.environment("OCX_SDK_TEST_NO_SUCH_VARIABLE"));
        assertTrue(
                failure.getMessage().contains("OCX_SDK_TEST_NO_SUCH_VARIABLE"),
                failure.getMessage());
    }

    private static String outputOf(String task) {
        return switch (task) {
            case "pretty" -> "pretty.json";
            case "prettyAdHoc" -> "pretty-adhoc.json";
            default -> "env.txt";
        };
    }
}
