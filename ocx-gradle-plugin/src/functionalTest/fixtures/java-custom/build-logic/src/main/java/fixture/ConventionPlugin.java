package fixture;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import sh.ocx.gradle.OcxExtension;

/** A convention plugin that ships two custom tasks and applies sh.ocx itself. */
public class ConventionPlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        project.getPluginManager().apply("sh.ocx");
        OcxExtension ocx = project.getExtensions().getByType(OcxExtension.class);
        project.getTasks()
                .register(
                        "formatJson",
                        FormatJson.class,
                        task -> {
                            task.getTool().set(ocx.launcherFor("jq"));
                            task.getSource()
                                    .set(project.getLayout().getProjectDirectory().file("src/data.json"));
                            task.getTarget()
                                    .set(project.getLayout().getBuildDirectory().file("data.json"));
                        });
        project.getTasks()
                .register(
                        "formatJsonWorker",
                        FormatWorkerTask.class,
                        task -> {
                            task.getTool().set(ocx.launcherFor("jq"));
                            task.getSource()
                                    .set(project.getLayout().getProjectDirectory().file("src/data.json"));
                            task.getTarget()
                                    .set(project.getLayout().getBuildDirectory().file("worker.json"));
                        });
    }
}
