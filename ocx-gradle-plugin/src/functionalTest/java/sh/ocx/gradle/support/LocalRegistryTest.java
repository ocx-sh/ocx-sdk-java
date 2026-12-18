package sh.ocx.gradle.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** A package seeded into the local registry can be pulled back. */
@EnabledIfEnvironmentVariable(
        named = "OCX_SDK_TEST_REGISTRY",
        matches = ".+",
        disabledReason = "no local registry: docker was not found or --no-registry was given")
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "the seeded package holds a sh script")
@Timeout(600)
class LocalRegistryTest {

    @TempDir Path temp;

    @Test
    void aSeededPackageIsPulledBack() throws IOException, InterruptedException {
        LocalRegistry registry = LocalRegistry.fromEnvironment();
        Path seedWork = Files.createDirectories(temp.resolve("seed"));

        String identifier = registry.seedPackage(seedWork, "plugin-fixture-hello", "1.0.0");

        assertEquals(registry.address() + "/plugin-fixture-hello:1.0.0", identifier);
        Path home = Files.createDirectories(temp.resolve("pull-home"));
        ProcessBuilder pull =
                new ProcessBuilder(
                                FunctionalSupport.environment("OCX_SDK_TEST_BINARY"),
                                "package",
                                "pull",
                                "-p",
                                "any",
                                identifier)
                        .redirectErrorStream(true)
                        .redirectOutput(temp.resolve("pull.log").toFile());
        pull.environment().put("OCX_HOME", home.toString());
        pull.environment().put("OCX_INSECURE_REGISTRIES", registry.address());
        Process process = pull.start();
        assertTrue(process.waitFor(5, TimeUnit.MINUTES), "the pull did not end");
        assertEquals(0, process.exitValue(), Files.readString(temp.resolve("pull.log")));
    }
}
