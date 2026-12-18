package sh.ocx.gradle.apply;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The plugin needs Java 17, and a Gradle daemon on Java 11 is refused when it resolves the plugin.
 *
 * <p>The test needs a Temurin 11 daemon. Only {@code scripts/gradle_run.py --legs 17,11} resolves that JDK, and only the
 * deep tier runs this class, on the floor row of the matrix.
 */
@Tag("deep")
@Tag("floor")
@Timeout(1800)
class FloorTest {
    private static final String JDK_11 = "JDK_TEMURIN_11";

    @Test
    void java11DaemonIsRefused() {
        String home = System.getenv(JDK_11);
        if (home == null || home.isBlank()) {
            throw new IllegalStateException(
                    "the environment variable '"
                            + JDK_11
                            + "' is not set; run python3 scripts/gradle_run.py --legs 17,11 (or scripts/plugin_run.py"
                            + " on the floor row) so that it names a Temurin 11");
        }
        FixtureProject project = FixtureProject.create("kts-smoke");

        BuildResult result =
                FunctionalSupport.buildAndFail(
                        project.dir(), Map.of(), "help", "-Dorg.gradle.java.home=" + home);

        assertTrue(result.getOutput().contains("Java 17"), result.getOutput());
    }
}
