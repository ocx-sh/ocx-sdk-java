package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.List;
import java.util.Map;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import sh.ocx.gradle.OcxLauncher;

/** The factory checks the pin by shape and keeps the ambient-free view of what it returns. */
class LauncherFactoryTest {
    private static final ProviderFactory PROVIDERS =
            ProjectBuilder.builder().build().getProviders();
    private static final String HEX = "0123456789abcdef".repeat(4);
    private static final String BASE = "ocx.sh/koalaman/shellcheck:0.10.0";

    private final LauncherFactory factory =
            new LauncherFactory(
                    PROVIDERS,
                    PROVIDERS.provider(() -> Map.of("OCX_MIRRORS", "ambient", "OCX_PATCHES", "p")));

    private Provider<OcxLauncher> pinned(String identifier) {
        return factory.pinned(
                identifier,
                PROVIDERS.provider(() -> false),
                PROVIDERS.provider(() -> Map.of("OCX_JOBS", "2")));
    }

    @Test
    void aPinnedIdentifierBuildsWithNoProcessAndNoFile() {
        OcxLauncher launcher = pinned(BASE + "@sha256:" + HEX).get();
        assertEquals("package", launcher.getMode());
        assertEquals(BASE + "@sha256:" + HEX, launcher.getIdentifier());
        assertEquals(List.of(), launcher.getDeclarationFiles());
        assertNull(launcher.getProjectFile());
        assertNull(launcher.getDefaultExecutable());
        assertEquals(BASE + "@sha256:" + HEX, launcher.getDisplayName());
    }

    @Test
    void anUnpinnedIdentifierIsRefusedNamingTheIdentifierAndTheCommand() {
        for (String bad :
                List.of(
                        BASE + "@sha256:ABC",
                        BASE + "@sha256:" + HEX.substring(1),
                        BASE + "@sha256:" + HEX.toUpperCase(java.util.Locale.ROOT),
                        BASE + "@sha256:" + HEX + "0",
                        BASE,
                        "@sha256:" + HEX)) {
            InvalidUserDataException failure =
                    assertThrows(InvalidUserDataException.class, () -> pinned(bad));
            String message = failure.getMessage();
            assertNotNull(message);
            assertTrue(message.contains(bad), message);
            assertTrue(message.contains("ocx package inspect --resolve"), message);
        }
    }

    @Test
    void theViewHoldsNoAmbientValueButTheLauncherHolds() {
        Provider<OcxLauncher> launcher = pinned(BASE + "@sha256:" + HEX);
        assertEquals(Map.of("OCX_PATCHES", "p"), launcher.get().getSettings());
        assertEquals(
                Map.of("OCX_MIRRORS", "ambient", "OCX_JOBS", "2"),
                launcher.get().getTransportSettings());
        OcxLauncherView view = factory.viewOf(launcher);
        assertEquals(Map.of("OCX_JOBS", "2"), view.getSessionValues());
        assertEquals(BASE + "@sha256:" + HEX, view.getIdentifier());
    }

    @Test
    void aMappedProviderIsRefused() {
        Provider<OcxLauncher> launcher = pinned(BASE + "@sha256:" + HEX);
        IllegalArgumentException failure =
                assertThrows(
                        IllegalArgumentException.class, () -> factory.viewOf(launcher.map(l -> l)));
        assertEquals(
                "pass ocx.launcherFor(...) itself, not a mapped provider", failure.getMessage());
    }

    @Test
    void projectModeNamesTheSiblingLockAndTheDefaultExecutable() {
        File toml = new File("/nowhere/ocx.toml");
        OcxLauncher one =
                factory.project(
                                PROVIDERS.provider(() -> toml),
                                PROVIDERS.provider(() -> List.<String>of()),
                                List.of("jq"),
                                PROVIDERS.provider(() -> true),
                                PROVIDERS.provider(() -> Map.<String, String>of()))
                        .get();
        assertEquals(
                List.of(toml.getAbsoluteFile(), new File("/nowhere/ocx.lock")),
                one.getDeclarationFiles());
        assertEquals("jq", one.getDefaultExecutable());
        assertEquals("jq (ocx.toml, group default)", one.getDisplayName());
        assertEquals("", one.getHost());
    }
}
