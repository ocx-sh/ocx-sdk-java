package sh.ocx.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.provider.Provider;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.internal.OcxLauncherView;
import sh.ocx.sdk.EnvName;
import sh.ocx.sdk.PublicEnv;

/** The extension's conventions, its three launcher factories and the typing of the session. */
class ExtensionTest {
    private static final String HEX = "0123456789abcdef".repeat(4);
    private static final String PINNED = "ocx.sh/koalaman/shellcheck:0.10.0@sha256:" + HEX;

    @TempDir File dir;

    private static OcxLauncherView view(Provider<OcxLauncher> launcher) {
        return (OcxLauncherView) launcher.get();
    }

    private OcxExtension extension(File projectDir) {
        Project project = ProjectBuilder.builder().withProjectDir(projectDir).build();
        return project.getExtensions().create("ocx", OcxExtension.class);
    }

    @Test
    void theConventionsAreTheDesignOnes() {
        OcxExtension ocx = extension(dir);
        File file = ocx.getProjectFile().get().getAsFile();
        assertEquals("ocx.toml", file.getName());
        assertEquals(List.of(), ocx.getGroups().get());
        assertEquals(false, ocx.getHostIndependent().get());
    }

    @Test
    void theVarargsOverloadComposesTheBindingsInTheExtensionGroups() {
        OcxExtension ocx = extension(dir);
        ocx.getGroups().set(List.of("lint"));
        OcxLauncher launcher = ocx.launcherFor("jq", "yq").get();
        assertEquals("project", launcher.getMode());
        assertEquals(List.of("jq", "yq"), launcher.getBindings());
        assertEquals(List.of("lint"), launcher.getGroups());
    }

    @Test
    void theActionOverloadTakesItsOwnGroupsAndInheritsTheRest() {
        OcxExtension ocx = extension(dir);
        ocx.getGroups().set(List.of("lint"));
        ocx.getHostIndependent().set(true);
        OcxLauncher own =
                ocx.launcherFor(
                                spec -> {
                                    spec.getBindings().add("jq");
                                    spec.getGroups().set(List.of("docs"));
                                })
                        .get();
        assertEquals(List.of("jq"), own.getBindings());
        assertEquals(List.of("docs"), own.getGroups());
        assertEquals("", own.getHost());
        OcxLauncher inherited = ocx.launcherFor(spec -> spec.getBindings().add("jq")).get();
        assertEquals(List.of("lint"), inherited.getGroups());
    }

    @Test
    void aLauncherReadsItsOwnProjectFileAndInheritsTheExtensionOne() {
        OcxExtension ocx = extension(dir);
        File own = new File(dir, "tools/ocx.toml");
        OcxLauncher tools =
                ocx.launcherFor(
                                spec -> {
                                    spec.getBindings().add("task");
                                    spec.getProjectFile().set(own);
                                })
                        .get();
        OcxLauncher plain = ocx.launcherFor("jq").get();
        OcxLauncher inherited = ocx.launcherFor(spec -> spec.getBindings().add("jq")).get();

        assertEquals(own, tools.getProjectFile());
        assertEquals(
                List.of(own, new File(own.getParentFile(), "ocx.lock")),
                tools.getDeclarationFiles());
        assertEquals(ocx.getProjectFile().get().getAsFile(), plain.getProjectFile());
        assertEquals(plain.getProjectFile(), inherited.getProjectFile());
        assertEquals(plain.getDeclarationFiles(), inherited.getDeclarationFiles());
    }

    @Test
    void aLauncherWithoutBindingsFailsNamingBindings() {
        OcxExtension ocx = extension(dir);
        for (Runnable call :
                List.<Runnable>of(() -> ocx.launcherFor(), () -> ocx.launcherFor(spec -> {}))) {
            InvalidUserDataException failure =
                    assertThrows(InvalidUserDataException.class, call::run);
            String message = failure.getMessage();
            assertNotNull(message);
            assertTrue(message.contains("bindings"), message);
        }
    }

    @Test
    void launcherForPackageChecksTheShapeAndStartsNoProcess() {
        OcxExtension ocx = extension(dir);
        assertNotNull(ocx.launcherForPackage(PINNED));
        assertThrows(InvalidUserDataException.class, () -> ocx.launcherForPackage("ocx.sh/jq:1.7"));
    }

    @Test
    void everyRefusedSessionNameFailsWithTheNameInTheMessage() {
        Project project = ProjectBuilder.builder().withProjectDir(dir).build();
        OcxExtension ocx = project.getExtensions().create("ocx", OcxExtension.class);
        List<EnvName> refused = new ArrayList<>();
        refused.add(PublicEnv.OCX_BINARY_PIN);
        refused.add(PublicEnv.OCX_PROJECT);
        refused.add(PublicEnv.OCX_NO_PROJECT);
        refused.add(PublicEnv.OCX_ANNOUNCE_TOKEN);
        refused.add(PublicEnv.OCX_IDENTITY_TOKEN);
        for (EnvName name : refused.subList(3, refused.size())) {
            assertTrue(PublicEnv.isSecret(name.getName()), name.getName());
        }
        assertTrue(refused.size() == 5, "five refused names");
        for (EnvName name : refused) {
            InvalidUserDataException failure =
                    assertThrows(
                            InvalidUserDataException.class,
                            () -> ocx.session(s -> s.put(name, "x")),
                            name.getName());
            String message = failure.getMessage();
            assertNotNull(message);
            assertTrue(message.contains(name.getName()), message);
            assertThrows(
                    InvalidUserDataException.class,
                    () ->
                            ocx.session(
                                    s -> s.put(name, project.getProviders().provider(() -> "x"))));
        }
    }

    @Test
    void aProviderValueIsReadOnlyWhenTheLauncherIsRead() {
        Project project = ProjectBuilder.builder().withProjectDir(dir).build();
        OcxExtension ocx = project.getExtensions().create("ocx", OcxExtension.class);
        AtomicInteger reads = new AtomicInteger();
        Provider<String> value =
                project.getProviders()
                        .provider(() -> {
                            reads.incrementAndGet();
                            return "7";
                        });
        ocx.session(s -> s.put(PublicEnv.OCX_JOBS, value));
        Provider<OcxLauncher> launcher = ocx.launcherFor("jq");
        assertEquals(0, reads.get());
        assertEquals(Map.of("OCX_JOBS", "7"), view(launcher).getSessionValues());
        assertTrue(reads.get() > 0);
    }

    @Test
    void twoProjectsShareNoState(@TempDir File other) {
        OcxExtension a = extension(dir);
        OcxExtension b = extension(other);
        a.getGroups().set(List.of("lint"));
        a.session(s -> s.put(PublicEnv.OCX_JOBS, "3"));
        assertNotSame(a, b);
        assertEquals(List.of(), b.getGroups().get());
        assertEquals(Map.of(), view(b.launcherFor("jq")).getSessionValues());
        assertEquals(Map.of("OCX_JOBS", "3"), view(a.launcherFor("jq")).getSessionValues());
    }
}
