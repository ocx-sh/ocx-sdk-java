package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxExtension;
import sh.ocx.gradle.OcxLauncher;

/** The factory checks the pin by shape and builds launchers from declared providers only. */
class LauncherFactoryTest {
    private static final Project PROJECT = ProjectBuilder.builder().build();
    private static final ProviderFactory PROVIDERS = PROJECT.getProviders();
    private static final String HEX = "0123456789abcdef".repeat(4);
    private static final String BASE = "ocx.sh/koalaman/shellcheck:0.10.0";

    @TempDir Path temp;

    private final LauncherFactory factory = new LauncherFactory(PROVIDERS, PROJECT.getObjects());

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
    void theViewIsTheLauncherAndHoldsTheSessionValues() {
        Provider<OcxLauncher> launcher = pinned(BASE + "@sha256:" + HEX);
        OcxLauncherView view = factory.viewOf(launcher);
        assertSame(launcher.get().getClass(), view.getClass());
        assertEquals(Map.of("OCX_JOBS", "2"), view.getSessionValues());
        assertEquals(BASE + "@sha256:" + HEX, view.getIdentifier());
        assertEquals(launcher.get(), factory.viewOf(launcher.map(l -> l)));
    }

    @Test
    void aLauncherTheExtensionDidNotCreateIsRefused() {
        OcxLauncher foreign =
                (OcxLauncher)
                        Proxy.newProxyInstance(
                                OcxLauncher.class.getClassLoader(),
                                new Class<?>[] {OcxLauncher.class},
                                (proxy, method, args) -> null);
        IllegalArgumentException failure =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> factory.viewOf(PROVIDERS.provider(() -> foreign)));
        assertEquals("pass a launcher of ocx.launcherFor(...)", failure.getMessage());
    }

    @Test
    void theExtensionRegistersItsFactoryWithItsServices() {
        OcxExtension ocx = PROJECT.getExtensions().create("ocx", OcxExtension.class);
        LauncherFactory registered = LauncherFactory.of(ocx);
        assertSame(PROJECT.getProviders(), registered.providers());
        assertSame(PROJECT.getObjects(), registered.objects());
    }

    /** The registry keeps a factory only weakly, so it never keeps a project reachable through its services. */
    @Test
    void theRegistryHoldsNoFactoryStrongly() throws ReflectiveOperationException {
        OcxExtension ocx = PROJECT.getExtensions().create("ocxWeak", OcxExtension.class);
        Field field = LauncherFactory.class.getDeclaredField("FACTORIES");
        field.setAccessible(true);
        Map<?, ?> registry = (Map<?, ?>) field.get(null);
        Object entry;
        synchronized (registry) {
            entry = registry.get(ocx);
        }
        assertTrue(entry instanceof WeakReference, "the registry value is " + entry);
        assertSame(LauncherFactory.of(ocx), ((WeakReference<?>) entry).get());
    }

    @Test
    void projectModeNamesTheSiblingLockAndTheDefaultExecutable() {
        File toml = new File(temp.toFile(), "ocx.toml");
        OcxLauncher one =
                factory.project(
                                PROVIDERS.provider(() -> toml),
                                PROVIDERS.provider(() -> List.<String>of()),
                                List.of("jq"),
                                PROVIDERS.provider(() -> true),
                                PROVIDERS.provider(() -> Map.<String, String>of()))
                        .get();
        assertEquals(
                List.of(
                        toml.getAbsoluteFile(),
                        new File(toml.getAbsoluteFile().getParentFile(), "ocx.lock")),
                one.getDeclarationFiles());
        assertEquals("jq", one.getDefaultExecutable());
        assertEquals("jq (ocx.toml, group default)", one.getDisplayName());
        assertEquals("", one.getHost());
    }
}
