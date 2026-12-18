package sh.ocx.gradle.support;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** One real Gradle run of the row, through the file repository: proves the support classes drive the row they were given. */
@Timeout(900)
class SupportSmokeTest {

    @Test
    void thePluginResolvesFromTheFileRepositoryAndHelpRuns() {
        FixtureProject project = FixtureProject.create("kts-smoke");

        BuildResult result = FunctionalSupport.build(project.dir(), "help");

        FunctionalSupport.assertExecuted(result, ":help");
    }

    @Test
    void anUnpublishedVersionOfThePluginIsNotFound() {
        FixtureProject project = FixtureProject.create("kts-smoke");
        project.write("build.gradle.kts", "plugins { id(\"sh.ocx\") version \"9.9.9\" }\n");

        BuildResult result = FunctionalSupport.buildAndFail(project.dir(), "help");

        assertTrue(
                result.getOutput()
                        .contains("Plugin [id: 'sh.ocx', version: '9.9.9'] was not found"),
                result.getOutput());
    }

    @Test
    void theBuildRunsTheGradleVersionOfTheRow() {
        FixtureProject project = FixtureProject.create("kts-smoke");

        BuildResult result = FunctionalSupport.build(project.dir(), "--version");

        assertTrue(
                result.getOutput()
                        .replace("\r\n", "\n")
                        .contains("Gradle " + FunctionalSupport.gradleVersion() + "\n"),
                "the Gradle of the row is "
                        + FunctionalSupport.gradleVersion()
                        + ", the build printed: "
                        + result.getOutput());
    }

    @Test
    void theBuildRunsOnTheJdkOfTheRow() {
        FixtureProject project = FixtureProject.create("kts-smoke");
        project.write(
                "build.gradle.kts",
                "tasks.register(\"jvm\") { doLast { println(\"jvm-feature=\" + JavaVersion.current().majorVersion) } }\n");

        BuildResult result = FunctionalSupport.build(project.dir(), "jvm");

        String feature = Integer.toString(Runtime.version().feature());
        assertTrue(
                result.getOutput().replace("\r\n", "\n").contains("jvm-feature=" + feature + "\n"),
                "the build JVM is the test JVM, " + feature + ": " + result.getOutput());
    }
}
