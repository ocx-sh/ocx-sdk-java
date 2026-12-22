package sh.ocx.gradle.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;

/** A session of the extension reaches the lifecycle tasks of a real build, and the configuration cache keeps it. */
@Timeout(1800)
class LifecycleSessionBuildTest {
    private static final String REUSED = "Reusing configuration cache.";
    private static final String PROBLEMS = "problems were found";

    private static FixtureProject projectWithSession() {
        FixtureProject project = FixtureProject.create("kts-basic");
        String store = project.dir().resolve(".session-store").toString().replace('\\', '/');
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts")
                        + "\napply(plugin = \"base\")\n"
                        + "ocx {\n    session {\n        put(sh.ocx.sdk.PublicEnv.OCX_HOME, \""
                        + store
                        + "\")\n    }\n}\n");
        return project;
    }

    private static String listing(Path dir) {
        try (java.util.stream.Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString()).sorted().toList().toString();
        } catch (java.io.IOException e) {
            return e.toString();
        }
    }

    /**
     * The build runs offline against a warm ambient store, so a pull that succeeds read the ambient store, and a pull
     * that reads the cold store of the session fails.
     */
    @Test
    void pullReadsTheStoreOfTheSessionAndNotTheAmbientOne() {
        FixtureProject project = projectWithSession();

        BuildResult failed = FunctionalSupport.buildAndFail(project.dir(), "ocxPull");

        assertTrue(failed.getOutput().contains("package_not_found"), failed.getOutput());
        // Linux only: on macOS and Windows ocx creates no store directory for a pull that fails
        // offline. package_not_found above proves the cold store was read.
        if (System.getProperty("os.name", "")
                .toLowerCase(java.util.Locale.ROOT)
                .contains("linux")) {
            assertTrue(
                    Files.isDirectory(project.dir().resolve(".session-store")),
                    () -> failed.getOutput() + "\nproject dir: " + listing(project.dir()));
        }
    }

    /**
     * The run restored from the configuration cache entry executes the child, because {@code ocxPull} is untracked,
     * and the call of that run carries the session value. A session lost from the entry leaves the variable unset.
     */
    @Test
    @EnabledOnOs(value = OS.LINUX, disabledReason = "RecordingOcx is a sh script")
    void theSessionOfALifecycleTaskSurvivesTheConfigurationCache(@TempDir Path recordingDir) {
        FixtureProject project = projectWithSession();
        String store = project.dir().resolve(".session-store").toString();
        RecordingOcx recording =
                RecordingOcx.create(
                        recordingDir,
                        Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY")),
                        List.of("OCX_HOME"));
        String binary = "-Psh.ocx.binary=" + recording.binary();

        BuildResult first =
                FunctionalSupport.buildAndFail(
                        project.dir(), "ocxPull", "--configuration-cache", binary);
        assertFalse(first.getOutput().contains(REUSED), first.getOutput());
        recording.clear();
        BuildResult second =
                FunctionalSupport.buildAndFail(
                        project.dir(), "ocxPull", "--configuration-cache", binary);

        assertTrue(second.getOutput().contains(REUSED), second.getOutput());
        assertFalse(second.getOutput().contains(PROBLEMS), second.getOutput());
        List<String> calls = recording.calls();
        List<String> environments = recording.environments();
        int pulls = 0;
        for (int i = 0; i < calls.size(); i++) {
            if (calls.get(i).contains("pull")) {
                pulls++;
                assertEquals("OCX_HOME=" + store, environments.get(i), calls.get(i));
                assertTrue(calls.get(i).contains("--no-consent"), calls.get(i));
            }
        }
        assertTrue(pulls > 0, "the restored run did not run pull: " + calls);
    }
}
