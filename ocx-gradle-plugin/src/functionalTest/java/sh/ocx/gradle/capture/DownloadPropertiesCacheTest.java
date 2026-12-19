package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * A {@code sh.ocx.download.*} property is an input of the configuration cache even in a build where only the service
 * reads it: a changed value drops the entry, and an unchanged one keeps it.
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
}
