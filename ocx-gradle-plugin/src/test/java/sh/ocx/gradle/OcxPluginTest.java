package sh.ocx.gradle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

class OcxPluginTest {
    @Test
    void appliesById() {
        Project project = ProjectBuilder.builder().build();

        project.getPluginManager().apply("sh.ocx");

        assertTrue(project.getPlugins().hasPlugin(OcxPlugin.class));
    }
}
