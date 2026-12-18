package sh.ocx.gradle.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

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

    /**
     * The build runs offline against a warm ambient store, so a pull that succeeds read the ambient store, and a pull
     * that reads the cold store of the session fails.
     */
    @Test
    void pullReadsTheStoreOfTheSessionAndNotTheAmbientOne() {
        FixtureProject project = projectWithSession();

        BuildResult failed = FunctionalSupport.buildAndFail(project.dir(), "ocxPull");

        assertTrue(failed.getOutput().contains("package_not_found"), failed.getOutput());
        assertTrue(Files.isDirectory(project.dir().resolve(".session-store")), failed.getOutput());
    }

    @Test
    void theSessionOfALifecycleTaskSurvivesTheConfigurationCache() {
        FixtureProject project = projectWithSession();

        BuildResult first =
                FunctionalSupport.build(project.dir(), "ocxVerify", "--configuration-cache");
        BuildResult second =
                FunctionalSupport.build(project.dir(), "ocxVerify", "--configuration-cache");

        for (BuildResult result : new BuildResult[] {first, second}) {
            assertFalse(result.getOutput().contains(PROBLEMS), result.getOutput());
        }
        assertTrue(second.getOutput().contains(REUSED), second.getOutput());
    }
}
