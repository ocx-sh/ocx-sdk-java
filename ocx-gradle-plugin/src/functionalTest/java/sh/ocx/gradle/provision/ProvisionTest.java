package sh.ocx.gradle.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * Where the plugin finds {@code ocx}, and how {@code ocxProvision} downloads it. The test needs a loopback https server,
 * a CONNECT proxy and a certificate made at run time, which is minutes of setup the basic tier does not pay. The
 * library's own provision tests cover the download mechanics.
 */
@Tag("deep")
@Tag("provision")
@Timeout(1800)
class ProvisionTest {
    private static final String USING = "sh.ocx: using ocx ";
    private static final Pattern VERSION = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");

    @BeforeAll
    static void linuxOnly() {
        assumeTrue(
                System.getProperty("os.name", "")
                        .toLowerCase(java.util.Locale.ROOT)
                        .contains("linux"),
                "the loopback https server, the CONNECT proxy and the keytool certificate are set up on Linux only");
    }

    @Test
    void binarySourceAndHash() throws IOException {
        Path work = Files.createTempDirectory(FunctionalSupport.testkitDir(), "provision-");
        Path binary = Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
        precedence(work, binary);
        nothingFound(work);
        try (LoopbackDist dist =
                LoopbackDist.start(
                        Files.createDirectories(work.resolve("dist")), binary, versionOf(binary))) {
            toolTaskNeverDownloads(work, dist);
            mismatchFailsFirst(work, dist);
            downloadsOnce(work, dist);
        }
        wrongProxyCredentials(work, binary);
    }

    /** The explicit property wins over the pin, and the pin wins over {@code PATH}. */
    private static void precedence(Path work, Path binary) throws IOException {
        Path explicit = copy(binary, work.resolve("explicit"));
        Path pin = copy(binary, work.resolve("pin"));
        Path onPath = copy(binary, work.resolve("path")).getParent();
        String path = onPath + ":/usr/bin:/bin";
        FixtureProject project = FixtureProject.create("kts-lifecycle");
        Path home = work.resolve("testkit-precedence");

        BuildResult byProperty =
                build(
                        project,
                        home,
                        true,
                        Map.of("OCX_BINARY_PIN", pin.toString(), "PATH", path),
                        "-Psh.ocx.binary=" + explicit,
                        "ocxVerify",
                        "--rerun",
                        "-i");
        BuildResult byPin =
                build(
                        project,
                        home,
                        true,
                        Map.of("OCX_BINARY_PIN", pin.toString(), "PATH", path),
                        "ocxVerify",
                        "--rerun",
                        "-i");
        BuildResult byPath =
                build(
                        project,
                        home,
                        true,
                        Map.of("OCX_BINARY_PIN", "", "PATH", path),
                        "ocxVerify",
                        "--rerun",
                        "-i");

        assertTrue(using(byProperty).endsWith(" from sh.ocx.binary"), byProperty.getOutput());
        assertTrue(using(byPin).endsWith(" from OCX_BINARY_PIN"), byPin.getOutput());
        assertTrue(using(byPath).endsWith(" from PATH"), byPath.getOutput());
    }

    /** With no binary and no download switch the first tool task fails and names both properties. */
    private static void nothingFound(Path work) {
        FixtureProject project = FixtureProject.create("kts-lifecycle");
        BuildResult failed =
                runner(
                                project,
                                work.resolve("testkit-none"),
                                true,
                                Map.of("OCX_BINARY_PIN", "", "PATH", "/usr/bin:/bin"),
                                "ocxVerify")
                        .buildAndFail();

        assertEquals(
                TaskOutcome.FAILED,
                FunctionalSupport.outcomeOf(failed, ":ocxVerify"),
                failed.getOutput());
        assertTrue(failed.getOutput().contains("sh.ocx.binary"), failed.getOutput());
        assertTrue(failed.getOutput().contains("sh.ocx.download"), failed.getOutput());
    }

    /** With the download switch on and no binary, a tool task fails with the hint and fetches nothing. */
    private static void toolTaskNeverDownloads(Path work, LoopbackDist dist) {
        int archivesBefore = dist.archiveRequests();
        try (ConnectProxy proxy = ConnectProxy.start()) {
            FixtureProject project = proxied("kts-lifecycle", proxy, null);

            BuildResult failed =
                    runner(
                                    project,
                                    work.resolve("testkit-tool-no-download"),
                                    false,
                                    downloadEnvironment(dist),
                                    "ocxVerify")
                            .buildAndFail();

            assertEquals(
                    TaskOutcome.FAILED,
                    FunctionalSupport.outcomeOf(failed, ":ocxVerify"),
                    failed.getOutput());
            assertTrue(failed.getOutput().contains("ocxProvision"), failed.getOutput());
            assertEquals(archivesBefore, dist.archiveRequests(), "a tool task fetched the archive");
            assertTrue(
                    proxy.tunnels().isEmpty(), "a tool task opened a tunnel: " + proxy.tunnels());
        }
    }

    /** A digest that differs from the archive fails {@code ocxProvision}, so the next task never runs. */
    private static void mismatchFailsFirst(Path work, LoopbackDist dist) throws IOException {
        dist.advertise("0".repeat(64));
        try (ConnectProxy proxy = ConnectProxy.start()) {
            FixtureProject project = proxied("kts-lifecycle", proxy, null);
            Path home = work.resolve("testkit-mismatch");

            BuildResult failed =
                    runner(
                                    project,
                                    home,
                                    false,
                                    downloadEnvironment(dist),
                                    "ocxProvision",
                                    "ocxVerify")
                            .buildAndFail();

            assertEquals(
                    TaskOutcome.FAILED,
                    FunctionalSupport.outcomeOf(failed, ":ocxProvision"),
                    failed.getOutput());
            assertNull(failed.task(":ocxVerify"), failed.getOutput());
            assertTrue(
                    failed.getOutput().contains("does not match its manifest sha256"),
                    failed.getOutput());
            assertEquals(1, dist.archiveRequests(), "the archive was fetched to be hashed");
            assertFalse(
                    installed(home), "a binary was installed although the digest did not match");
        } finally {
            dist.advertise(dist.archiveSha256());
        }
    }

    /** One download through the proxy, then a build that finds the cached binary and downloads nothing. */
    private static void downloadsOnce(Path work, LoopbackDist dist) throws IOException {
        int archivesBefore = dist.archiveRequests();
        try (ConnectProxy proxy = ConnectProxy.start()) {
            FixtureProject project = proxied("kts-lifecycle", proxy, null);
            Path home = work.resolve("testkit-download");
            Map<String, String> env = downloadEnvironment(dist);

            BuildResult first = runner(project, home, false, env, "ocxProvision").build();
            assertEquals(
                    TaskOutcome.SUCCESS,
                    FunctionalSupport.outcomeOf(first, ":ocxProvision"),
                    first.getOutput());
            assertEquals(archivesBefore + 1, dist.archiveRequests());
            assertTrue(installed(home), "ocxProvision installed no binary");
            assertTrue(
                    proxy.tunnels().contains(LoopbackDist.HOST + ":" + dist.distUrl().getPort()),
                    "the download did not go through the proxy: " + proxy.tunnels());

            BuildResult used =
                    runner(
                                    project,
                                    home,
                                    true,
                                    noDownloadEnvironment(),
                                    "ocxVerify",
                                    "--rerun",
                                    "-i")
                            .build();
            assertTrue(using(used).endsWith(" from the ocx cache"), used.getOutput());

            BuildResult second = runner(project, home, false, env, "ocxProvision").build();
            assertEquals(
                    TaskOutcome.SUCCESS,
                    FunctionalSupport.outcomeOf(second, ":ocxProvision"),
                    second.getOutput());
            assertEquals(
                    archivesBefore + 1,
                    dist.archiveRequests(),
                    "the second build downloaded again");
        }
    }

    /** A proxy that refuses the credentials fails the download with a hint that names the two ways out. */
    private static void wrongProxyCredentials(Path work, Path binary) throws IOException {
        try (LoopbackDist dist =
                        LoopbackDist.start(
                                Files.createDirectories(work.resolve("dist-auth")),
                                binary,
                                versionOf(binary));
                ConnectProxy proxy = ConnectProxy.startRequiring("right", "right")) {
            FixtureProject project = proxied("kts-lifecycle", proxy, "wrong");

            BuildResult failed =
                    runner(
                                    project,
                                    work.resolve("testkit-auth"),
                                    false,
                                    downloadEnvironment(dist),
                                    "ocxProvision")
                            .buildAndFail();

            assertTrue(proxy.refusals() >= 1, "the proxy never refused a request");
            assertEquals(0, dist.archiveRequests());
            assertTrue(failed.getOutput().contains("sh.ocx.binary"), failed.getOutput());
            assertTrue(failed.getOutput().contains("OCX_INSTALL_MIRROR_URL"), failed.getOutput());
        }
    }

    private static FixtureProject proxied(
            String fixture, ConnectProxy proxy, String wrongPassword) {
        FixtureProject project = FixtureProject.create(fixture);
        StringBuilder properties = new StringBuilder();
        properties.append("sh.ocx.download=true\n");
        properties.append("systemProp.https.proxyHost=127.0.0.1\n");
        properties.append("systemProp.https.proxyPort=").append(proxy.port()).append('\n');
        if (wrongPassword != null) {
            properties.append("systemProp.https.proxyUser=right\n");
            properties.append("systemProp.https.proxyPassword=").append(wrongPassword).append('\n');
        }
        project.write("gradle.properties", properties.toString());
        return project;
    }

    private static Map<String, String> downloadEnvironment(LoopbackDist dist) {
        Map<String, String> env = noDownloadEnvironment();
        env.put("OCX_INSTALL_DIST_URL", dist.distUrl().toString());
        env.put("OCX_INSTALL_CA_BUNDLE", dist.caPem().toString());
        env.put("OCX_INSTALL_VERSION", dist.version());
        return env;
    }

    private static Map<String, String> noDownloadEnvironment() {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("OCX_BINARY_PIN", "");
        env.put("PATH", "/usr/bin:/bin");
        return env;
    }

    private static BuildResult build(
            FixtureProject project,
            Path home,
            boolean offline,
            Map<String, String> env,
            String... arguments) {
        return runner(project, home, offline, env, arguments).build();
    }

    /** A runner with a Gradle user home of its own, no {@code sh.ocx.binary} and, when asked, online. */
    private static GradleRunner runner(
            FixtureProject project,
            Path home,
            boolean offline,
            Map<String, String> env,
            String... arguments) {
        GradleRunner base = FunctionalSupport.runner(project.dir(), env, List.of(arguments));
        List<String> kept =
                base.getArguments().stream()
                        .filter(argument ->
                                !argument.equals(
                                        "-Psh.ocx.binary="
                                                + FunctionalSupport.environment(
                                                        "OCX_SDK_TEST_BINARY")))
                        .filter(argument -> offline || !argument.equals("--offline"))
                        .toList();
        List<String> all = new java.util.ArrayList<>(kept);
        try {
            Files.createDirectories(home);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return base.withTestKitDir(home.toFile()).withArguments(all);
    }

    private static String using(BuildResult result) {
        for (String line : (Iterable<String>) result.getOutput().lines()::iterator) {
            int at = line.indexOf(USING);
            if (at >= 0) {
                return line.substring(at).stripTrailing();
            }
        }
        throw new AssertionError("no '" + USING + "' line in: " + result.getOutput());
    }

    private static boolean installed(Path home) throws IOException {
        Path cache = home.resolve("caches").resolve("sh.ocx");
        if (!Files.isDirectory(cache)) {
            return false;
        }
        try (Stream<Path> walk = Files.walk(cache)) {
            return walk.anyMatch(
                    p -> p.getFileName().toString().equals("ocx") && Files.isRegularFile(p));
        }
    }

    private static Path copy(Path binary, Path dir) throws IOException {
        Files.createDirectories(dir);
        Path target = dir.resolve("ocx");
        Files.copy(binary, target);
        target.toFile().setExecutable(true);
        return target;
    }

    private static String versionOf(Path binary) throws IOException {
        Process process =
                new ProcessBuilder(binary.toString(), "--format", "json", "version")
                        .redirectErrorStream(true)
                        .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("ocx version did not end");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
        Matcher found = VERSION.matcher(output);
        if (!found.find()) {
            throw new IOException("no version in: " + output);
        }
        return found.group(1);
    }
}
