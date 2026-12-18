package sh.ocx.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.services.BuildServiceRegistration;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import sh.ocx.gradle.internal.OcxLockTask;
import sh.ocx.gradle.internal.OcxPullTask;
import sh.ocx.gradle.internal.OcxVerifyTask;
import sh.ocx.gradle.internal.ServiceRegistration;
import sh.ocx.sdk.PublicEnv;

class OcxPluginTest {
    private static final Set<String> LIFECYCLE =
            Set.of("ocxVerify", "ocxLock", "ocxPull", "ocxProvision");

    private static Set<String> ocxTasks(Project project) {
        return project.getTasks().getNames().stream()
                .filter(name -> name.startsWith("ocx"))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @Test
    void appliesById() {
        Project project = ProjectBuilder.builder().build();

        project.getPluginManager().apply("sh.ocx");

        assertTrue(project.getPlugins().hasPlugin(OcxPlugin.class));
        assertNotNull(project.getExtensions().findByName("ocx"));
    }

    @Test
    void applyingTwiceIsSafe() {
        Project project = ProjectBuilder.builder().build();

        project.getPluginManager().apply("sh.ocx");
        project.getPluginManager().apply(OcxPlugin.class);

        assertEquals(LIFECYCLE, ocxTasks(project));
    }

    @Test
    void aSubprojectHasTheExtensionAndNoLifecycleTask() {
        Project root = ProjectBuilder.builder().build();
        Project sub = ProjectBuilder.builder().withParent(root).build();

        root.getPluginManager().apply("sh.ocx");
        sub.getPluginManager().apply("sh.ocx");

        assertNotNull(sub.getExtensions().findByName("ocx"));
        assertEquals(Set.of(), ocxTasks(sub), "lifecycle tasks of the subproject");
        assertEquals(LIFECYCLE, ocxTasks(root));
        assertEquals(
                1,
                root.getGradle().getSharedServices().getRegistrations().stream()
                        .filter(registration -> registration.getName().equals(OcxService.NAME))
                        .count());
    }

    @Test
    void theRootHasFourTasksAndApplyRealisesNone() {
        Project root = ProjectBuilder.builder().build();
        ConcurrentLinkedQueue<String> realised = new ConcurrentLinkedQueue<>();
        root.getTasks()
                .withType(DefaultTask.class)
                .configureEach(task -> realised.add(task.getName()));

        root.getPluginManager().apply("sh.ocx");

        assertEquals(LIFECYCLE, ocxTasks(root));
        assertEquals(Set.of(), Set.copyOf(realised), "tasks realised by apply");
        assertTrue(
                root.getTasks().getNames().stream()
                        .noneMatch(name -> name.startsWith("ocx") && !LIFECYCLE.contains(name)));
    }

    private static Map<String, String> sessionOf(Task task) {
        if (task instanceof OcxLockTask lock) {
            return lock.getSession().get();
        }
        if (task instanceof OcxPullTask pull) {
            return pull.getSession().get();
        }
        return ((OcxVerifyTask) task).getSession().get();
    }

    @Test
    void theFourLifecycleTasksShareOneGroupSoTasksListsThem() {
        Project root = ProjectBuilder.builder().build();

        root.getPluginManager().apply("sh.ocx");

        for (String name : LIFECYCLE) {
            Task task = root.getTasks().getByName(name);
            assertEquals("ocx", task.getGroup(), name);
            assertFalse(String.valueOf(task.getDescription()).isBlank(), name);
        }
    }

    @Test
    void theProvisionDescriptionDoesNotPromiseToAdoptAnExistingBinary() {
        Project root = ProjectBuilder.builder().build();

        root.getPluginManager().apply("sh.ocx");

        String description =
                String.valueOf(root.getTasks().getByName("ocxProvision").getDescription());
        assertTrue(description.contains("sh.ocx.download"), description);
        assertFalse(description.contains("when none is found"), description);
    }

    @Test
    void theLockPullAndVerifyTasksCarryTheSessionValuesOfTheExtension() {
        Project root = ProjectBuilder.builder().build();
        root.getPluginManager().apply("sh.ocx");
        OcxExtension ocx = root.getExtensions().getByType(OcxExtension.class);
        ocx.session(session -> {
            session.put(PublicEnv.OCX_HOME, "/ci/store");
            session.put(PublicEnv.OCX_MIRRORS, root.provider(() -> "https://mirror.example"));
        });

        for (String name : List.of("ocxLock", "ocxPull", "ocxVerify")) {
            Task task = root.getTasks().getByName(name);
            Map<String, String> values = sessionOf(task);
            assertEquals(
                    Map.of("OCX_HOME", "/ci/store", "OCX_MIRRORS", "https://mirror.example"),
                    values,
                    name);
        }
    }

    @Test
    void checkDependsOnVerifyOnlyWithLifecycleBase() {
        Project plain = ProjectBuilder.builder().build();
        plain.getPluginManager().apply("sh.ocx");
        assertFalse(plain.getTasks().getNames().contains("check"));

        Project after = ProjectBuilder.builder().build();
        after.getPluginManager().apply("sh.ocx");
        after.getPluginManager().apply("lifecycle-base");
        Project before = ProjectBuilder.builder().build();
        before.getPluginManager().apply("lifecycle-base");
        before.getPluginManager().apply("sh.ocx");

        for (Project project : new Project[] {after, before}) {
            Task check = project.getTasks().getByName("check");
            Set<String> names =
                    check.getTaskDependencies().getDependencies(check).stream()
                            .map(Task::getName)
                            .collect(Collectors.toSet());
            assertEquals(Set.of("ocxVerify"), names);
        }
    }

    @Test
    void guardAcceptsNoRegistration() {
        ServiceRegistration.guard(null);
    }

    @Test
    void guardFailsForParametersOfAnotherClassloader() {
        BuildServiceRegistration<?, ?> foreign = stub(new BuildServiceParameters() {});

        GradleException failure =
                assertThrows(GradleException.class, () -> ServiceRegistration.guard(foreign));

        String message = String.valueOf(failure.getMessage());
        assertTrue(message.contains("more than one classloader"), message);
        assertTrue(message.contains("plugins { id(\"sh.ocx\")"), message);
    }

    @Test
    void guardAcceptsParametersOfThisClassloader() {
        OcxService.Parameters own =
                (OcxService.Parameters)
                        Proxy.newProxyInstance(
                                OcxService.Parameters.class.getClassLoader(),
                                new Class<?>[] {OcxService.Parameters.class},
                                (p, m, a) -> null);

        ServiceRegistration.guard(stub(own));
    }

    private static BuildServiceRegistration<?, ?> stub(BuildServiceParameters parameters) {
        return (BuildServiceRegistration<?, ?>)
                Proxy.newProxyInstance(
                        BuildServiceRegistration.class.getClassLoader(),
                        new Class<?>[] {BuildServiceRegistration.class},
                        (p, m, a) -> {
                            if (m.getName().equals("getParameters")) {
                                return parameters;
                            }
                            if (m.getName().equals("getName")) {
                                return OcxService.NAME;
                            }
                            throw new UnsupportedOperationException(m.getName());
                        });
    }
}
