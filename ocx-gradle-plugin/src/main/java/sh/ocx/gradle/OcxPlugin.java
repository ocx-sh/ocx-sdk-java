package sh.ocx.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;

/** Applies the ocx extension, the shared service and the lifecycle tasks. Starts no process. */
public abstract class OcxPlugin implements Plugin<Project> {
    /** Creates the plugin; Gradle instantiates it. */
    public OcxPlugin() {}

    @Override
    public void apply(Project project) {
        // Intentionally empty until the plugin track adds behaviour (P3).
    }
}
