package sh.ocx.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.work.DisableCachingByDefault;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The exec-style task: C-308, C-311 and C-317. */
class OcxExecTest {
    @TempDir Path dir;

    private Project project;
    private OcxExec task;

    @BeforeEach
    void setUp() {
        project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
        task = project.getTasks().register("tool", OcxExec.class).get();
    }

    private static String text(Throwable t) {
        return String.valueOf(t.getMessage());
    }

    @Test
    void conventionsAreSet() throws Exception {
        // Gradle resolves the project directory itself (macOS /var to /private/var, Windows 8.3
        // names); the
        // plugin promises the project directory, so both sides go through toRealPath to name one
        // directory.
        assertEquals(
                dir.toRealPath(), task.getWorkingDir().get().getAsFile().toPath().toRealPath());
        assertFalse(task.getIgnoreExitValue().get());
        assertFalse(task.getExecutable().isPresent(), "no launcher, no default executable");
        assertFalse(task.getExecutionResult().isPresent());
        assertTrue(task.getArgs().get().isEmpty());
    }

    @Test
    void argsConvertEveryValueToText() {
        File file = dir.resolve("a b.txt").toFile();
        task.args("--x", 7, file).args(List.of("y", 1.5, file));
        assertEquals(
                List.of("--x", "7", file.getPath(), "y", "1.5", file.getPath()),
                task.getArgs().get());
    }

    @Test
    void environmentStoresText() {
        task.environment("A", 3).passEnvironment("HOME", "PATH");
        assertEquals("3", task.getEnvironment().get().get("A"));
        assertEquals(Set.of("HOME", "PATH"), task.getPassEnvironment().get());
    }

    @Test
    void ocxNamesAreRefusedAtConfiguration() {
        IllegalArgumentException env =
                assertThrows(
                        IllegalArgumentException.class, () -> task.environment("OCX_FOO", "1"));
        assertTrue(text(env).contains("OCX_FOO"), text(env));
        IllegalArgumentException pass =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> task.passEnvironment("HOME", "OCX_HOME"));
        assertTrue(text(pass).contains("OCX_HOME"), text(pass));
    }

    @Test
    void pathInEnvironmentNamesPassEnvironment() {
        IllegalArgumentException e =
                assertThrows(
                        IllegalArgumentException.class, () -> task.environment("PATH", "/bin"));
        assertTrue(text(e).contains("passEnvironment"), text(e));
        task.passEnvironment("PATH");
        assertTrue(task.getPassEnvironment().get().contains("PATH"));
    }

    @Test
    void aNameSetThroughThePropertyIsRefusedByTheAction() {
        task.getEnvironment().put("OCX_FOO", "1");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, task::exec);
        assertTrue(text(e).contains("OCX_FOO"), text(e));
    }

    @Test
    void theActionWithoutTheServiceNamesThePlugin() {
        GradleException e = assertThrows(GradleException.class, task::exec);
        assertEquals(
                "OcxExec needs the sh.ocx plugin. Apply it with pluginManager.apply(\"sh.ocx\").",
                text(e));
    }

    @Test
    void cachingIsOptIn() throws Exception {
        DisableCachingByDefault annotation =
                OcxExec.class.getAnnotation(DisableCachingByDefault.class);
        assertNotNull(annotation);
        assertFalse(annotation.because().isBlank());
        // The specs of cacheIf live on an internal type; the lookup fails the test if it moves.
        Method specs = task.getOutputs().getClass().getMethod("getCacheIfSpecs");
        specs.setAccessible(true);
        assertTrue(((java.util.Collection<?>) specs.invoke(task.getOutputs())).isEmpty());
        task.getOutputs().cacheIf("positive control", t -> true);
        assertFalse(((java.util.Collection<?>) specs.invoke(task.getOutputs())).isEmpty());
    }

    @Test
    void aTaskWithNoDeclaredOutputIsNeverUpToDate() {
        assertTrue(task.getOutputs().getFiles().getFiles().isEmpty());
        File out = dir.resolve("out.txt").toFile();
        task.getStandardOutputFile().set(out);
        assertEquals(Set.of(out), task.getOutputs().getFiles().getFiles());
    }

    @Test
    void thePropertiesAreNamedAsDesigned() throws Exception {
        assertNotNull(OcxExec.class.getMethod("getOcxService"));
        assertThrows(NoSuchMethodException.class, () -> OcxExec.class.getMethod("getOcx"));
        Method service = OcxExec.class.getMethod("getOcxService");
        assertNotNull(service.getAnnotation(Optional.class));
        assertEquals(Property.class, service.getReturnType());
        for (String name : List.of("getStandardOutputFile", "getErrorOutputFile")) {
            assertNotNull(OcxExec.class.getMethod(name).getAnnotation(OutputFile.class), name);
        }
        assertNull(OcxExec.class.getMethod("getWorkingDir").getAnnotation(OutputFile.class));
        long actions = 0;
        for (Method m : OcxExec.class.getDeclaredMethods()) {
            if (m.getAnnotation(TaskAction.class) != null) {
                actions++;
            }
        }
        assertEquals(1, actions);
    }
}
