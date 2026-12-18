package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Test;

/** Asserts that the JVM running the tests is the one the Gradle leg asked for. */
class ToolchainLegTest {
    @Test
    void runsOnTheExpectedJvm() {
        String feature = System.getProperty("ocx.expected.feature");
        String vendor = System.getProperty("ocx.expected.vendor");
        // An IDE run passes no leg properties, so there is nothing to compare against.
        assumeTrue(feature != null && vendor != null, "not run through a Gradle test leg");

        assertEquals(Integer.parseInt(feature), Runtime.version().feature());
        assertEquals(vendor, System.getProperty("java.vendor"));
    }
}
