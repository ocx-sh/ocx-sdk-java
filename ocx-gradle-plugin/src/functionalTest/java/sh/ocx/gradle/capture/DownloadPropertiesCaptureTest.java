package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The {@code sh.ocx.download.*} properties at configuration time, where {@code ocx.capture} adopts a binary through its
 * own value source: the minimum version filters the explicit binary as it does in the service, and a bad value fails the
 * capture with the name of its property.
 */
@Timeout(1800)
class DownloadPropertiesCaptureTest {
    @Test
    void theMinVersionPropertyRefusesAnExplicitBinaryThatIsTooOld() {
        FixtureProject project = FixtureProject.create("kts-capture");
        project.write("out.txt", "captured\n");

        BuildResult failed =
                FunctionalSupport.buildAndFail(
                        project.dir(), "help", "-Psh.ocx.download.minVersion=99.0.0");

        assertTrue(failed.getOutput().contains("99.0.0"), failed.getOutput());
    }

    @Test
    void aBadChannelFailsTheCaptureAndNamesTheProperty() {
        FixtureProject project = FixtureProject.create("kts-capture");
        project.write("out.txt", "captured\n");

        BuildResult failed =
                FunctionalSupport.buildAndFail(
                        project.dir(), "help", "-Psh.ocx.download.channel=nightly");

        assertTrue(failed.getOutput().contains("sh.ocx.download.channel"), failed.getOutput());
        assertTrue(failed.getOutput().contains("stable, next"), failed.getOutput());
    }

    @Test
    void theEnvironmentReportReadsTheDownloadProperties() {
        FixtureProject project = FixtureProject.create("kts-basic");
        String script = project.read("build.gradle.kts");
        // Keep the header (the plugin, the extension and the launchers) and replace the tasks.
        project.write(
                "build.gradle.kts",
                script.substring(0, script.indexOf("tasks.register"))
                        + """
                        val report = ocx.environment(ocx.launcherFor("jq"))
                        println("ROWS|" + report.get().entries.size)
                        """);

        BuildResult built = FunctionalSupport.build(project.dir(), "help");
        BuildResult tooOld =
                FunctionalSupport.buildAndFail(
                        project.dir(), "help", "-Psh.ocx.download.minVersion=99.0.0");
        BuildResult badChannel =
                FunctionalSupport.buildAndFail(
                        project.dir(), "help", "-Psh.ocx.download.channel=nightly");
        BuildResult channelWord =
                FunctionalSupport.buildAndFail(
                        project.dir(), "help", "-Psh.ocx.download.version=latest");

        assertTrue(built.getOutput().contains("ROWS|"), built.getOutput());
        assertTrue(tooOld.getOutput().contains("99.0.0"), tooOld.getOutput());
        assertTrue(
                badChannel.getOutput().contains("sh.ocx.download.channel"), badChannel.getOutput());
        assertTrue(
                channelWord.getOutput().contains("sh.ocx.download.version"),
                channelWord.getOutput());
    }

    @Test
    void aMisspelledDownloadPropertyFailsTheCaptureAndNamesTheKey() {
        FixtureProject project = FixtureProject.create("kts-capture");
        project.write("out.txt", "captured\n");

        BuildResult failed =
                FunctionalSupport.buildAndFail(
                        project.dir(), "help", "-Psh.ocx.download.minversion=0.0.1");

        assertTrue(failed.getOutput().contains("sh.ocx.download.minversion"), failed.getOutput());
        assertTrue(failed.getOutput().contains("sh.ocx.download.minVersion"), failed.getOutput());
    }

    @Test
    void validPropertiesLeaveTheCaptureAlone() {
        FixtureProject project = FixtureProject.create("kts-capture");
        project.write("out.txt", "captured\n");

        BuildResult built =
                FunctionalSupport.build(
                        project.dir(),
                        "help",
                        "-Psh.ocx.download.minVersion=0.0.1",
                        "-Psh.ocx.download.channel=next");

        assertTrue(built.getOutput().contains("captured=captured"), built.getOutput());
    }
}
