package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The names a tool run refuses and the Windows base set. */
class EnvRulesTest {
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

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
        // Only the prefix counts, so a name that merely contains OCX_ is ordinary.
        assertDoesNotThrow(() -> EnvRules.checkEnvironmentName("MY_OCX_HOME"));
    }

    @Test
    void aLowerCaseOcxNameFollowsTheCaseRuleOfTheHost() {
        if (WINDOWS) {
            // Windows compares names without case, so ocx_home is the OCX_HOME ocx owns.
            assertThrows(
                    IllegalArgumentException.class,
                    () -> EnvRules.checkEnvironmentName("ocx_home"));
        } else {
            // Elsewhere the prefix test is case sensitive: a lower-case name is an ordinary name.
            assertDoesNotThrow(() -> EnvRules.checkEnvironmentName("ocx_home"));
        }
    }

    @Test
    void onAnOperatingSystemThatFoldsCaseThePathAndOcxChecksFoldToo() {
        IllegalArgumentException path =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> EnvRules.checkEnvironmentName("Path", true));
        IllegalArgumentException ocx =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> EnvRules.checkPassName("ocx_auth_ghcr_io_token", true));

        assertTrue(text(path).contains("environment") && text(path).contains("Path"), text(path));
        assertTrue(text(ocx).contains("ocx_auth_ghcr_io_token"), text(ocx));
        assertTrue(EnvRules.isPath("Path", true));
        assertFalse(EnvRules.isPath("Path", false));
        assertDoesNotThrow(() -> EnvRules.checkEnvironmentName("Path", false));
        assertDoesNotThrow(() -> EnvRules.checkPassName("ocx_home", false));
    }

    @Test
    void aNameThatChangesTheMeaningOfAnEnvTokenIsRefusedWithTheNameAndTheProperty() {
        for (String name : new String[] {"", "A=B", "PATH=C:\\x", "FOO:list:;", "A\0B"}) {
            IllegalArgumentException environment =
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> EnvRules.checkEnvironmentName(name),
                            "environment " + name);
            IllegalArgumentException pass =
                    assertThrows(
                            IllegalArgumentException.class,
                            () -> EnvRules.checkPassName(name),
                            "passEnvironment " + name);

            assertTrue(text(environment).startsWith("environment name '"), text(environment));
            assertTrue(text(pass).startsWith("passEnvironment name '"), text(pass));
            String shown = name.replace("\0", "\\0");
            assertTrue(text(environment).contains("'" + shown + "'"), text(environment));
            assertTrue(text(pass).contains("'" + shown + "'"), text(pass));
        }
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
