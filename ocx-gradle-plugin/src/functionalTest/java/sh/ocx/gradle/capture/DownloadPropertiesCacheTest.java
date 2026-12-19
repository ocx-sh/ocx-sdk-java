package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * A {@code sh.ocx.download.*} property is an input of the configuration cache even in a build where only the service
 * reads it: a changed value drops the entry, and an unchanged one keeps it. {@code sh.ocx.binary} and {@code
 * sh.ocx.download} are not inputs: the stored entry is reused and the changed value is read at execution.
 */
@Tag("configuration-cache")
@Timeout(1800)
class DownloadPropertiesCacheTest {
    private static final String REUSED = "Reusing configuration cache.";

    private static BuildResult run(FixtureProject project) {
        return FunctionalSupport.build(project.dir(), "pretty", "--configuration-cache");
    }

    @Test
    void aChangedPropertyDropsTheEntryAndAnUnchangedOneKeepsIt() {
        FixtureProject project = FixtureProject.create("kts-basic");
        run(project);
        assertTrue(run(project).getOutput().contains(REUSED));

        project.write("gradle.properties", "sh.ocx.download.minVersion=0.0.1\n");
        BuildResult added = run(project);
        BuildResult kept = run(project);
        project.write("gradle.properties", "sh.ocx.download.minVersion=0.0.2\n");
        BuildResult changed = run(project);

        assertFalse(added.getOutput().contains(REUSED), added.getOutput());
        assertTrue(kept.getOutput().contains(REUSED), kept.getOutput());
        assertFalse(changed.getOutput().contains(REUSED), changed.getOutput());
    }

    /**
     * {@code sh.ocx.binary} and {@code sh.ocx.download} reach the service as lazy properties. Gradle reuses the stored
     * entry and reads the live value at execution, so the new value is the one in effect.
     */
    @Test
    void aChangedBinaryPropertyIsTheOneInEffectOnTheNextRun() {
        FixtureProject project = FixtureProject.create("kts-basic");
        FunctionalSupport.build(project.dir(), "pretty", "--rerun", "--configuration-cache");

        BuildResult changed =
                FunctionalSupport.runner(
                                project.dir(),
                                Map.of(),
                                List.of(
                                        "pretty",
                                        "--rerun",
                                        "--configuration-cache",
                                        "-Psh.ocx.binary=/nonexistent/ocx"))
                        .buildAndFail();

        assertTrue(changed.getOutput().contains("/nonexistent/ocx"), changed.getOutput());
    }

    @Test
    void aFlippedDownloadPropertyIsTheOneInEffectOnTheNextRun() {
        FixtureProject project = FixtureProject.create("kts-basic");
        BuildResult off =
                FunctionalSupport.buildAndFail(
                        project.dir(), "ocxProvision", "--configuration-cache");

        BuildResult on =
                FunctionalSupport.buildAndFail(
                        project.dir(),
                        "ocxProvision",
                        "--configuration-cache",
                        "-Psh.ocx.download=true");

        assertTrue(off.getOutput().contains("the ocx download is off"), off.getOutput());
        assertTrue(on.getOutput().contains("Gradle is offline"), on.getOutput());
    }
}
