package sh.ocx.gradle;

import org.gradle.api.Plugin;
import org.gradle.api.Project;

/** The OCX Gradle plugin. Its id is wired in the plugin descriptor step; the body arrives with the plugin track. */
public class OcxPlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        // Intentionally empty until the plugin track adds behaviour.
    }
}
