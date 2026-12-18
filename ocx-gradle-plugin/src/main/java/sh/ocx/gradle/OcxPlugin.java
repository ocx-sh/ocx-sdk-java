package sh.ocx.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.tasks.TaskContainer;
import org.gradle.api.tasks.TaskProvider;
import sh.ocx.gradle.internal.OcxLockTask;
import sh.ocx.gradle.internal.OcxProvisionTask;
import sh.ocx.gradle.internal.OcxPullTask;
import sh.ocx.gradle.internal.OcxVerifyTask;
import sh.ocx.gradle.internal.ServiceRegistration;

/** Applies the ocx extension, the shared service and the lifecycle tasks. Starts no process. */
public abstract class OcxPlugin implements Plugin<Project> {
    /** Creates the plugin; Gradle instantiates it. */
    public OcxPlugin() {}

    @Override
    public void apply(Project project) {
        OcxExtension extension = project.getExtensions().create("ocx", OcxExtension.class);
        ServiceRegistration.register(project);
        if (!project.getPath().equals(":")) {
            return;
        }
        TaskContainer tasks = project.getTasks();
        TaskProvider<OcxVerifyTask> verify =
                tasks.register(
                        "ocxVerify",
                        OcxVerifyTask.class,
                        task -> {
                            task.setDescription("Checks that ocx.lock matches ocx.toml.");
                            task.getProjectFile().convention(extension.getProjectFile());
                        });
        TaskProvider<OcxLockTask> lock =
                tasks.register(
                        "ocxLock",
                        OcxLockTask.class,
                        task -> {
                            task.setDescription("Resolves ocx.toml and writes ocx.lock.");
                            task.getProjectFile().convention(extension.getProjectFile());
                        });
        TaskProvider<OcxPullTask> pull =
                tasks.register(
                        "ocxPull",
                        OcxPullTask.class,
                        task -> {
                            task.setDescription("Installs the locked tools into the ocx store.");
                            task.getProjectFile().convention(extension.getProjectFile());
                            task.getGroups().convention(extension.getGroups());
                        });
        tasks.register(
                "ocxProvision",
                OcxProvisionTask.class,
                task -> {
                    task.setDescription("Installs the ocx binary when none is found.");
                    task.getProjectFile().convention(extension.getProjectFile());
                });
        tasks.withType(OcxExec.class).configureEach(task -> task.mustRunAfter(lock, pull));
        project.getPluginManager()
                .withPlugin(
                        "lifecycle-base",
                        applied ->
                                tasks.named("check").configure(check -> check.dependsOn(verify)));
    }
}
