package sh.ocx.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;

/** The OCX Gradle plugin, id {@code sh.ocx}. The body arrives with the plugin track. */
public class OcxPlugin implements Plugin<Project> {
    /** Creates the plugin; Gradle instantiates it. */
    public OcxPlugin() {}

    @Override
    public void apply(Project project) {
        // Intentionally empty until the plugin track adds behaviour.
    }
}
