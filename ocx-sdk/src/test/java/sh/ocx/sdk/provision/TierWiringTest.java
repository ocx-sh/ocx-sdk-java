package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import sh.ocx.sdk.provision.support.Binaries;
import sh.ocx.sdk.provision.support.Bindings;

/**
 * C-250, S-245: the tag constants of the test sources are the strings the build excludes from the default test task, and
 * a tagged test runs only in the task of its tier. The build states its choice in the properties {@code
 * ocx.excluded.tags} and {@code ocx.included.tags}.
 */
class TierWiringTest {
    private static Set<String> tags(String property) {
        String value = System.getProperty(property);
        assertTrue(value != null, property + " is not set by the build");
        return value.isEmpty() ? Set.of() : new TreeSet<>(Arrays.asList(value.split(",", -1)));
    }

    @Test
    void theBuildExcludesTheTagsTheTestSourcesDefine() {
        Set<String> expected =
                new TreeSet<>(
                        Set.of(Bindings.REAL_BINARY, Bindings.PROVISION, Bindings.INTEGRATION));
        Set<String> excluded = tags("ocx.excluded.tags");
        // The default task excludes all three; a tier task excludes the other two and runs its own.
        Set<String> included = tags("ocx.included.tags");
        Set<String> accounted = new TreeSet<>(excluded);
        accounted.addAll(included);
        if (included.isEmpty()) {
            assertEquals(
                    expected, excluded, "the default and JDK-leg tasks exclude every binary tier");
        } else {
            assertEquals(
                    expected,
                    accounted,
                    "a tier task includes its own tag and excludes the others");
        }
    }

    @Test
    void theTagConstantsAreTheStringsTheBuildUses() {
        assertEquals("provision", Bindings.PROVISION);
        assertEquals("integration", Bindings.INTEGRATION);
        assertEquals("consumer", Bindings.CONSUMER);
        assertEquals("real-binary", Bindings.REAL_BINARY);
    }

    @Test
    void anUnsetBinaryVariableFailsWithTheMessageThatNamesTheTask() {
        AssertionError accept =
                assertThrows(
                        AssertionError.class,
                        () -> Binaries.copy(Binaries.ACCEPT_VARIABLE, name -> null));
        assertTrue(
                String.valueOf(accept.getMessage()).contains("task test:integration"),
                accept.getMessage());
        AssertionError refused =
                assertThrows(
                        AssertionError.class,
                        () -> Binaries.copy(Binaries.REFUSED_VARIABLE, name -> null));
        assertTrue(
                String.valueOf(refused.getMessage()).contains("task test:integration"),
                refused.getMessage());
    }

    // The two probes run only in their own tier task. In `test` or a JDK leg the tag is excluded,
    // so a leak of the tag
    // into the default task shows as a failure of the probe there, and the extension turns an unset
    // variable into the
    // message of the task.
    @Test
    @Tag("provision")
    @ExtendWith(Bindings.RequireBinary.class)
    void theProvisionTagRunsOnlyInProvisionTest() {
        assertEquals(Set.of("provision"), tags("ocx.included.tags"));
    }

    @Test
    @Tag("integration")
    @ExtendWith(Bindings.RequireBinary.class)
    void theIntegrationTagRunsOnlyInIntegrationTest() {
        assertEquals(Set.of("integration"), tags("ocx.included.tags"));
    }
}
