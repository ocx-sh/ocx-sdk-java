package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import sh.ocx.gradle.internal.SettingClasses.Kind;
import sh.ocx.sdk.EnvVar;
import sh.ocx.sdk.PublicEnv;

/** Every public name of the environment manifest has one class, written out here as a second copy of the table. */
class SettingClassesTest {
    private static final Set<String> OWNED =
            Set.of("OCX_BINARY_PIN", "OCX_PROJECT", "OCX_NO_PROJECT");

    private static final Set<String> TRANSPORT =
            Set.of(
                    "OCX_HOME",
                    "OCX_BLOB_DIR",
                    "OCX_BLOB_CACHE_DIR",
                    "OCX_INDEX",
                    "OCX_MIRRORS",
                    "OCX_DEFAULT_REGISTRY",
                    "OCX_INSECURE_REGISTRIES",
                    "OCX_EXTRA_CA_CERTS",
                    "OCX_SIGSTORE_TRUSTED_ROOT",
                    "OCX_NO_VERIFY",
                    "OCX_JOBS",
                    "OCX_REMOTE",
                    "OCX_OFFLINE",
                    "OCX_FROZEN",
                    "OCX_LOG_CONSOLE",
                    "OCX_LOG_LEVEL",
                    "OCX_QUIET",
                    "OCX_RECORDS_DIR",
                    "OCX_RECORDS_NAME",
                    "OCX_TELEMETRY",
                    "OCX_NO_UPDATE_CHECK",
                    "OCX_UPDATE_CHECK_INTERVAL",
                    "OCX_NO_CONSENT",
                    "OCX_CONSENT_NAMESPACES",
                    "OCX_CONSENT_PATHS",
                    "OCX_LAZY_MODE",
                    "OCX_TOOLCHAIN_PINNED",
                    "OCX_TOOLCHAIN_DIR",
                    "OCX_TOOLCHAIN_ACTIVATE",
                    "OCX_TOOLCHAIN_UPDATE",
                    "OCX_CEILING_PATH",
                    "OCX_NO_HOOK",
                    "OCX_NO_MODIFY_PATH",
                    "OCX_NO_COMPLETION",
                    "OCX_SELF_UPDATE",
                    "OCX_ANNOUNCE_GIT_USERNAME",
                    "OCX_AUTH_GHCR_IO_TYPE",
                    "OCX_AUTH_GHCR_IO_USER");

    private static final Set<String> RESULT =
            Set.of(
                    "OCX_PATCHES",
                    "OCX_CONFIG",
                    "OCX_NO_CONFIG",
                    "OCX_MANAGED_CONFIG",
                    "OCX_NO_CONFIG_REFRESH",
                    "OCX_ALLOW_YANKED",
                    "OCX_NO_CODESIGN",
                    "OCX_LAZY_REPORT",
                    "OCX_VENDOR_PATCHES");

    @Test
    void everyPublicNameHasOneClass() {
        List<String> names = new ArrayList<>();
        for (EnvVar row : PublicEnv.all()) {
            names.add(row.getName().replaceAll("\\{[^}]*}", "GHCR_IO"));
        }
        assertFalse(names.isEmpty(), "the manifest holds no row");

        Set<String> seenResult = new TreeSet<>();
        for (String name : names) {
            // The secret set is the generated one; the explicit rows must not claim a secret name.
            if (PublicEnv.isSecret(name)) {
                assertEquals(Kind.SECRET, SettingClasses.classify(name), name);
                assertEquals(
                        0, rowsClaiming(name), name + " is secret and also in an explicit row");
                continue;
            }
            Kind expected;
            if (name.equals("OCX_PATCH_SNAPSHOT")) {
                expected = Kind.RESULT_FILE;
                assertEquals(0, rowsClaiming(name), name);
            } else {
                assertEquals(1, rowsClaiming(name), name + " must be in exactly one explicit row");
                expected =
                        OWNED.contains(name)
                                ? Kind.OWNED
                                : TRANSPORT.contains(name) ? Kind.TRANSPORT : Kind.RESULT;
            }
            if (expected == Kind.RESULT) {
                seenResult.add(name);
            }
            assertEquals(expected, SettingClasses.classify(name), name);
        }
        assertEquals(
                new TreeSet<>(RESULT),
                seenResult,
                "the result list holds only its documented names");
    }

    @Test
    void filledPatternNamesAndInstallNamesClassify() {
        assertEquals(Kind.SECRET, SettingClasses.classify("OCX_AUTH_GHCR_IO_TOKEN"));
        assertEquals(Kind.TRANSPORT, SettingClasses.classify("OCX_AUTH_GHCR_IO_USER"));
        assertEquals(Kind.TRANSPORT, SettingClasses.classify("OCX_AUTH_GHCR_IO_TYPE"));
        assertEquals(Kind.TRANSPORT, SettingClasses.classify("OCX_INSTALL_VERSION"));
        assertEquals(
                Kind.RESULT,
                SettingClasses.classify("OCX_AUTH__USER"),
                "no segment: not a pattern name");
        assertEquals(
                Kind.RESULT,
                SettingClasses.classify("OCX_AUTH_USER"),
                "no segment: not a pattern name");
    }

    @Test
    void anUnknownNameIsAResultSetting() {
        assertEquals(Kind.RESULT, SettingClasses.classify("OCX_SOMETHING_NEW"));
    }

    private static int rowsClaiming(String name) {
        return (OWNED.contains(name) ? 1 : 0)
                + (TRANSPORT.contains(name) ? 1 : 0)
                + (RESULT.contains(name) ? 1 : 0);
    }

    @Test
    void aCaseInsensitiveSystemFoldsAnAmbientNameToUpperCase() {
        assertEquals("OCX_PATCHES", SettingClasses.foldCase("ocx_patches", true));
        assertEquals("OCX_CONFIG", SettingClasses.foldCase("Ocx_Config", true));
    }

    @Test
    void aCaseSensitiveSystemKeepsTheNameAsItIs() {
        assertEquals("ocx_patches", SettingClasses.foldCase("ocx_patches", false));
        assertEquals("Ocx_Config", SettingClasses.foldCase("Ocx_Config", false));
    }
}
