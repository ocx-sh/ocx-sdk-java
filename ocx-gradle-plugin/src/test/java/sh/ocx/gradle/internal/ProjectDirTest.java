package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.gradle.api.Project;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxExtension;
import sh.ocx.gradle.OcxLauncher;

/** A launcher carries the directory of its project as internal state, outside every key, and the spec has no other default. */
class ProjectDirTest {
    private static final Project PROJECT = ProjectBuilder.builder().build();
    private static final ProviderFactory PROVIDERS = PROJECT.getProviders();

    @TempDir Path temp;

    private LauncherImpl build(Path projectDir) throws Exception {
        Path toml = Files.createDirectories(temp.resolve("toml")).resolve("ocx.toml");
        Files.writeString(toml, "[tools]\n");
        return (LauncherImpl)
                new LauncherFactory(PROVIDERS, PROJECT.getObjects(), projectDir.toFile())
                        .project(
                                PROVIDERS.provider(toml::toFile),
                                PROVIDERS.provider(List::of),
                                List.of("jq"),
                                PROVIDERS.provider(() -> false),
                                PROVIDERS.provider(java.util.Map::of))
                        .get();
    }

    /** The values of every key getter, with a file keyed by its name as NAME_ONLY and NONE see it. */
    private static List<Object> key(LauncherImpl launcher) throws Exception {
        List<Object> key = new ArrayList<>();
        for (Method getter : OcxLauncher.class.getMethods()) {
            if (getter.isAnnotationPresent(Input.class)
                    || getter.isAnnotationPresent(InputFiles.class)) {
                Object value = getter.invoke(launcher);
                if (getter.isAnnotationPresent(InputFiles.class)) {
                    value = ((List<?>) value).stream().map(f -> ((File) f).getName()).toList();
                }
                key.add(getter.getName() + "=" + value);
            }
        }
        return key;
    }

    @Test
    void theDirectoryIsNoPartOfTheKey() throws Exception {
        LauncherImpl one = build(temp.resolve("one/project"));
        LauncherImpl two = build(temp.resolve("two/elsewhere"));

        assertEquals(temp.resolve("one/project").toFile(), one.getProjectDir());
        assertNotEquals(one.getProjectDir(), two.getProjectDir());
        assertEquals(key(one), key(two));
        assertFalse(key(one).toString().contains(temp.toString()), key(one).toString());
    }

    @Test
    void theGetterIsInternalOnTheImplementationAndOffThePublicInterface() throws Exception {
        Method getter = LauncherImpl.class.getMethod("getProjectDir");

        assertTrue(getter.isAnnotationPresent(Internal.class));
        assertFalse(getter.isAnnotationPresent(Input.class));
        assertFalse(getter.isAnnotationPresent(InputFiles.class));
        assertThrows(
                NoSuchMethodException.class, () -> OcxLauncher.class.getMethod("getProjectDir"));
    }

    @Test
    void theExtensionPassesItsProjectDirectoryToItsLaunchers() throws Exception {
        Path projectDir = Files.createDirectories(temp.resolve("sub"));
        Project project = ProjectBuilder.builder().withProjectDir(projectDir.toFile()).build();
        OcxExtension ocx = project.getExtensions().create("ocx", OcxExtension.class);

        // Gradle resolves the project directory itself, so both sides go through the real path.
        Path expected = projectDir.toRealPath();
        assertEquals(expected, realProjectDir(ocx.launcherFor("jq").get()));
        assertEquals(
                expected,
                realProjectDir(
                        ocx.launcherForPackage("ocx.sh/jqlang/jq:1.8.2@sha256:" + "0".repeat(64))
                                .get()));
    }

    private static Path realProjectDir(OcxLauncher launcher) throws IOException {
        File dir = ((OcxLauncherView) launcher).getProjectDir();
        return Objects.requireNonNull(dir, "projectDir").toPath().toRealPath();
    }

    @Test
    void aSpecWithoutAWorkingDirectoryNamesTheProperty() {
        DefaultExecSpec spec = new DefaultExecSpec();

        IllegalStateException failure =
                assertThrows(IllegalStateException.class, spec::getWorkingDir);

        assertTrue(
                String.valueOf(failure.getMessage()).contains("workingDir"), failure.getMessage());
        File dir = temp.toFile();
        spec.setWorkingDir(dir);
        assertEquals(dir.getAbsoluteFile(), spec.getWorkingDir());
    }
}
