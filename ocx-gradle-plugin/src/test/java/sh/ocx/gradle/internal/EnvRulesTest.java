package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

/** The names a tool run refuses and the Windows base set. */
class EnvRulesTest {
    @Test
    void anOcxNameIsRefusedInEnvironmentAndInPassEnvironment() {
        IllegalArgumentException environment =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> EnvRules.checkEnvironmentName("OCX_HOME"));
        IllegalArgumentException pass =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> EnvRules.checkPassName("OCX_MIRRORS"));

        assertTrue(text(environment).contains("OCX_HOME"), text(environment));
        assertTrue(text(pass).contains("OCX_MIRRORS"), text(pass));
    }

    @Test
    void pathInEnvironmentIsRefusedAndTheMessageNamesPassEnvironment() {
        IllegalArgumentException refused =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> EnvRules.checkEnvironmentName("PATH"));

        assertTrue(text(refused).contains("passEnvironment"), text(refused));
    }

    @Test
    void pathIsAllowedInPassEnvironment() {
        assertDoesNotThrow(() -> EnvRules.checkPassName("PATH"));
    }

    @Test
    void ordinaryNamesPassBothChecks() {
        assertDoesNotThrow(() -> EnvRules.checkEnvironmentName("HOME"));
        assertDoesNotThrow(() -> EnvRules.checkPassName("HOME"));
        // The prefix test is case sensitive: a lower-case name is an ordinary name.
        assertDoesNotThrow(() -> EnvRules.checkEnvironmentName("ocx_home"));
        // Only the prefix counts, so a name that merely contains OCX_ is ordinary.
        assertDoesNotThrow(() -> EnvRules.checkEnvironmentName("MY_OCX_HOME"));
    }

    @Test
    void theWindowsBaseSetIsTheFiveNamesTheCleanEnvironmentDrops() {
        assertEquals(
                Set.of("TEMP", "TMP", "PATHEXT", "USERPROFILE", "ComSpec"), EnvRules.windowsBase());
    }

    private static String text(Throwable failure) {
        return String.valueOf(failure.getMessage());
    }
}
