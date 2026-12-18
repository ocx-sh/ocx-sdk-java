package sh.ocx.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.UntrackedTask;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.work.NormalizeLineEndings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.internal.OcxLockTask;
import sh.ocx.gradle.internal.OcxProvisionTask;
import sh.ocx.gradle.internal.OcxPullTask;
import sh.ocx.gradle.internal.OcxVerifyTask;

/** The lifecycle tasks: C-320 and C-321. */
class LifecycleTasksTest {
    private static final Set<String> UNTRACKED = Set.of("ocxLock", "ocxPull", "ocxProvision");

    @TempDir Path dir;

    @Test
    void threeTasksAreUntracked() {
        for (Class<?> type :
                List.of(OcxLockTask.class, OcxPullTask.class, OcxProvisionTask.class)) {
            assertNotNull(
                    type.getAnnotation(UntrackedTask.class),
                    type.getSimpleName() + " needs @UntrackedTask");
        }
        assertTrue(
                OcxVerifyTask.class.getAnnotation(UntrackedTask.class) == null,
                "ocxVerify is tracked");
        assertNotNull(OcxVerifyTask.class.getAnnotation(DisableCachingByDefault.class));
    }

    @Test
    void theSessionOfEachCommandTaskIsNotAnInput() throws Exception {
        for (Class<?> type : List.of(OcxLockTask.class, OcxPullTask.class, OcxVerifyTask.class)) {
            Method session = type.getMethod("getSession");
            assertNotNull(session.getAnnotation(Internal.class), type.getSimpleName());
        }
    }

    @Test
    void verifyDeclaresItsInputsAndMarker() throws Exception {
        Method declarations = OcxVerifyTask.class.getMethod("getDeclarations");
        assertNotNull(declarations.getAnnotation(InputFiles.class));
        assertNotNull(declarations.getAnnotation(SkipWhenEmpty.class));
        assertNotNull(declarations.getAnnotation(NormalizeLineEndings.class));
        assertEquals(
                PathSensitivity.NAME_ONLY, declarations.getAnnotation(PathSensitive.class).value());
        assertNotNull(OcxVerifyTask.class.getMethod("getMarker").getAnnotation(OutputFile.class));
    }

    @Test
    void verifyInputsFollowTheFilesOnDisk() throws IOException {
        Project project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
        OcxVerifyTask task = project.getTasks().register("ocxVerify", OcxVerifyTask.class).get();
        File toml = dir.resolve("ocx.toml").toFile();
        task.getProjectFile().set(toml);

        assertEquals(Set.of(), names(task), "no ocx.toml");

        Files.writeString(toml.toPath(), "[tools]\n");
        assertEquals(Set.of("ocx.toml"), names(task), "no ocx.lock");

        Files.writeString(dir.resolve("ocx.lock"), "x\n");
        assertEquals(Set.of("ocx.toml", "ocx.lock"), names(task), "both files");

        Path marker = task.getMarker().get().getAsFile().toPath();
        assertTrue(marker.endsWith(Path.of("build", "ocx", "verify.ok")), marker.toString());
    }

    @Test
    void nothingDependsOnTheLifecycleTasksThatWriteState() {
        Project project = ProjectBuilder.builder().build();
        project.getPluginManager().apply("sh.ocx");
        project.getPluginManager().apply("lifecycle-base");

        Set<Task> all = project.getTasks().stream().collect(Collectors.toSet());
        assertTrue(all.size() >= 5, "tasks seen: " + all.size());
        for (Task task : all) {
            Set<String> depends =
                    task.getTaskDependencies().getDependencies(task).stream()
                            .map(Task::getName)
                            .collect(Collectors.toCollection(TreeSet::new));
            for (String name : UNTRACKED) {
                assertTrue(
                        !depends.contains(name),
                        task.getName() + " must not depend on " + name + ": " + depends);
            }
        }
    }

    private static Set<String> names(OcxVerifyTask task) {
        return task.getDeclarations().getFiles().stream()
                .map(File::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
