package sh.ocx.gradle.support;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** The rows tagged {@code configuration-cache} run builds with the cache on, so the plugin never breaks it. */
@Tag("configuration-cache")
@Timeout(900)
class ConfigurationCacheSmokeTest {

    @Test
    void theSecondRunReusesTheConfigurationCache() {
        FixtureProject project = FixtureProject.create("kts-smoke");

        BuildResult first = FunctionalSupport.build(project.dir(), "help", "--configuration-cache");
        BuildResult second =
                FunctionalSupport.build(project.dir(), "help", "--configuration-cache");

        assertTrue(
                first.getOutput().contains("Configuration cache entry stored."), first.getOutput());
        assertFalse(first.getOutput().contains("Reusing configuration cache."), first.getOutput());
        assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
    }
}
