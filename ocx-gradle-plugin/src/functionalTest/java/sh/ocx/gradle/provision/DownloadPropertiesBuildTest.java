package sh.ocx.gradle.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static sh.ocx.gradle.provision.ProvisionSupport.installed;
import static sh.ocx.gradle.provision.ProvisionSupport.noDownloadEnvironment;
import static sh.ocx.gradle.provision.ProvisionSupport.runner;
import static sh.ocx.gradle.provision.ProvisionSupport.versionOf;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;

/**
 * The {@code sh.ocx.download.*} properties in a real build, with no {@code OCX_INSTALL_*} variable: {@code ocxProvision}
 * downloads from the loopback server by properties alone, a tool task then runs the cached binary with the CA bundle of
 * that download, and the hand-off changes neither the up-to-date state of the task nor the configuration cache entry.
 * The cached binary is the recording stand-in, so the test reads what the ocx child saw.
 */
@Tag("deep")
@Tag("provision")
@Timeout(1800)
class DownloadPropertiesBuildTest {
    private static final String EXTRA_CA = "OCX_EXTRA_CA_CERTS";
    private static final String PRETTY = ":pretty";
    private static final String REUSED = "Reusing configuration cache.";

    @Test
    void propertiesDownloadAndHandTheBundleToATaskThatStaysUpToDate() throws IOException {
        assumeTrue(
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux"),
                "the loopback https server, the CONNECT proxy and the keytool certificate are set up on Linux only");
        Path work =
                Files.createTempDirectory(
                        Files.createDirectories(FunctionalSupport.testkitDir()), "download-build-");
        Path binary = Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
        RecordingOcx recording =
                RecordingOcx.create(
                        Files.createDirectories(work.resolve("recording")),
                        binary,
                        List.of(EXTRA_CA));
        Path home = work.resolve("testkit-home");
        FixtureProject project = FixtureProject.create("kts-basic");

        try (LoopbackDist dist =
                        LoopbackDist.start(
                                Files.createDirectories(work.resolve("dist")),
                                recording.binary(),
                                versionOf(binary));
                ConnectProxy proxy = ConnectProxy.start()) {
            String ca = dist.caPem().toString();
            // The baseline run uses the explicit binary, so no download property is read yet.
            BuildResult baseline = FunctionalSupport.build(project.dir(), "pretty");
            FunctionalSupport.assertExecuted(baseline, PRETTY);

            project.write(
                    "gradle.properties",
                    "sh.ocx.download=true\n"
                            + "systemProp.https.proxyHost=127.0.0.1\n"
                            + "systemProp.https.proxyPort="
                            + proxy.port()
                            + "\n"
                            + "sh.ocx.download.distUrl="
                            + dist.distUrl()
                            + "\n"
                            + "sh.ocx.download.caBundle="
                            + ca
                            + "\n"
                            + "sh.ocx.download.version="
                            + dist.version()
                            + "\n");
            BuildResult provisioned =
                    runner(project, home, false, noDownloadEnvironment(), "ocxProvision").build();
            FunctionalSupport.assertExecuted(provisioned, ":ocxProvision");
            assertEquals(1, dist.archiveRequests());
            assertTrue(installed(home), "ocxProvision installed no binary");

            recording.clear();
            BuildResult upToDate =
                    runner(project, home, true, noDownloadEnvironment(), "pretty").build();
            FunctionalSupport.assertUpToDate(upToDate, PRETTY);

            recording.clear();
            BuildResult rerun =
                    runner(project, home, true, noDownloadEnvironment(), "pretty", "--rerun")
                            .build();
            FunctionalSupport.assertExecuted(rerun, PRETTY);
            List<String> seen = recording.environments();
            assertFalse(seen.isEmpty(), "the cached binary was never called");
            assertEquals(EXTRA_CA + "=" + ca, seen.get(seen.size() - 1), seen.toString());

            BuildResult stored =
                    runner(
                                    project,
                                    home,
                                    true,
                                    noDownloadEnvironment(),
                                    "pretty",
                                    "--configuration-cache")
                            .build();
            BuildResult reused =
                    runner(
                                    project,
                                    home,
                                    true,
                                    noDownloadEnvironment(),
                                    "pretty",
                                    "--configuration-cache")
                            .build();
            assertFalse(stored.getOutput().contains(REUSED), stored.getOutput());
            assertTrue(reused.getOutput().contains(REUSED), reused.getOutput());
            FunctionalSupport.assertUpToDate(reused, PRETTY);

            // The properties are configuration inputs: a changed one drops the entry.
            project.write(
                    "gradle.properties",
                    project.read("gradle.properties") + "sh.ocx.download.minVersion=0.0.1\n");
            BuildResult changed =
                    runner(
                                    project,
                                    home,
                                    true,
                                    noDownloadEnvironment(),
                                    "pretty",
                                    "--configuration-cache")
                            .build();
            assertFalse(changed.getOutput().contains(REUSED), changed.getOutput());
        }
    }
}
