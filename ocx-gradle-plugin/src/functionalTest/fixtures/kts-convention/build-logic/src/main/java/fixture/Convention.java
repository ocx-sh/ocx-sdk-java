package fixture;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import sh.ocx.gradle.OcxExec;
import sh.ocx.gradle.OcxExtension;

/** Registers an OcxExec task and never applies the sh.ocx plugin, so the task finds no service. */
public class Convention implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        // The extension gives the task a launcher, so the only thing missing is the plugin's service.
        OcxExtension ocx = project.getExtensions().create("ocx", OcxExtension.class);
        project.getTasks()
                .register(
                        "pretty",
                        OcxExec.class,
                        task -> {
                            task.getLauncher()
                                    .set(
                                            ocx.launcherForPackage(
                                                    "ocx.sh/jqlang/jq:1.8.2@sha256:"
                                                            + "0".repeat(64)));
                            task.getExecutable().set("jq");
                            task.args("-S", ".");
                        });
    }
}
