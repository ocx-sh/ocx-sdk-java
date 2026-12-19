package sh.ocx.gradle.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static sh.ocx.gradle.provision.ProvisionSupport.versionOf;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.gradle.api.Project;
import org.gradle.api.logging.Logger;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxService;
import sh.ocx.gradle.internal.OcxServiceState;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;

/**
 * The {@code sh.ocx.download.*} properties against a loopback https server that serves a manifest and an archive of the
 * binary under test, with no Gradle build. Each test builds its own service state, so the daemon environment of the test
 * is a map and a property can be set against its variable. It is basic-tier on purpose: it is fast and the only basic
 * coverage of the CA hand-off. The loopback host resolves nowhere, so the downloads go
 * through a CONNECT proxy named by {@code HTTPS_PROXY}.
 */
@Timeout(1200)
class DownloadPropertiesTest {
    private static final String EXTRA_CA = "OCX_EXTRA_CA_CERTS";

    @TempDir Path tmp;

    private static Path work;
    private static LoopbackDist dist;
    private static ConnectProxy proxy;
    private static Path binary;

    @BeforeAll
    static void startServer() throws IOException {
        assumeTrue(
                System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux"),
                "the loopback https server and the tar archive are set up on Linux only");
        binary = Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
        work =
                Files.createTempDirectory(
                        Files.createDirectories(FunctionalSupport.testkitDir()),
                        "download-properties-");
        dist =
                LoopbackDist.start(
                        Files.createDirectories(work.resolve("dist")), binary, versionOf(binary));
        proxy = ConnectProxy.start();
    }

    @AfterAll
    static void stopServer() {
        if (proxy != null) {
            proxy.close();
        }
        if (dist != null) {
            dist.close();
        }
    }

    // ---- the properties reach the download ------------------------------------------------------

    @Test
    void theDistUrlTheCaBundleAndTheVersionReachTheDownload() throws IOException {
        Path cache = dir("cache");
        int before = dist.archiveRequests();

        Path installed = state(cache, properties(), Map.of()).provision();

        assertTrue(Files.isRegularFile(installed), installed.toString());
        assertTrue(installed.startsWith(cache), installed + " is not below " + cache);
        assertEquals(before + 1, dist.archiveRequests());
    }

    @Test
    void theMirrorUrlServesTheArchiveTheManifestDoesNotName() throws IOException {
        dist.advertiseArchiveUrl(dist.base() + "/not-served/" + dist.filename());
        try {
            Map<String, String> withMirror = properties();
            withMirror.put("sh.ocx.download.mirrorUrl", dist.base());
            int before = dist.archiveRequests();

            Path installed = state(dir("cache-mirror"), withMirror, Map.of()).provision();

            assertTrue(Files.isRegularFile(installed), installed.toString());
            assertEquals(before + 1, dist.archiveRequests());
            assertThrows(
                    OcxCommandException.class,
                    () -> state(dir("cache-no-mirror"), properties(), Map.of()).provision(),
                    "without the mirror the archive of the manifest is not served");
        } finally {
            dist.advertiseArchiveUrl(null);
        }
    }

    @Test
    void aPropertyBeatsItsVariable() {
        Map<String, String> daemon = new HashMap<>();
        daemon.put("OCX_INSTALL_DIST_URL", "https://ocx-dist.test:1/dist.json");
        daemon.put("OCX_INSTALL_VERSION", "9.9.9");
        daemon.put("OCX_INSTALL_CA_BUNDLE", tmp.resolve("missing.pem").toString());
        daemon.put("OCX_INSTALL_MIRROR_URL", "https://ocx-dist.test:1");

        Map<String, String> props = properties();
        props.put("sh.ocx.download.mirrorUrl", dist.base());

        Path installed = state(dir("cache-beats"), props, daemon).provision();

        assertTrue(Files.isRegularFile(installed), installed.toString());
    }

    @Test
    void aBlankPropertyFallsBackToItsVariable() {
        Map<String, String> blank = new LinkedHashMap<>();
        for (String name : List.of("version", "distUrl", "mirrorUrl", "caBundle", "channel")) {
            blank.put("sh.ocx.download." + name, "");
        }
        Map<String, String> daemon = new HashMap<>();
        daemon.put("OCX_INSTALL_DIST_URL", dist.distUrl().toString());
        daemon.put("OCX_INSTALL_VERSION", dist.version());
        daemon.put("OCX_INSTALL_CA_BUNDLE", dist.caPem().toString());

        Path installed = state(dir("cache-blank"), blank, daemon).provision();

        assertTrue(Files.isRegularFile(installed), installed.toString());
    }

    @Test
    void theVersionPropertyNamesTheVersionTheDownloadWants() {
        Map<String, String> wrong = properties();
        wrong.put("sh.ocx.download.version", "0.0.1");

        OcxCommandException failed =
                assertThrows(
                        OcxCommandException.class,
                        () -> state(dir("cache-version"), wrong, Map.of()).provision());

        assertTrue(failed.getMessage().contains("no_release"), failed.getMessage());
    }

    @Test
    void theChannelPropertyChoosesTheRowTheManifestPointsAt() {
        Map<String, String> stable = properties();
        stable.remove("sh.ocx.download.version");
        stable.put("sh.ocx.download.channel", "Stable");
        Map<String, String> next = new HashMap<>(stable);
        next.put("sh.ocx.download.channel", "next");

        Path installed = state(dir("cache-stable"), stable, Map.of()).provision();

        assertTrue(Files.isRegularFile(installed), installed.toString());
        assertThrows(
                OcxCommandException.class,
                () -> state(dir("cache-next"), next, Map.of()).provision(),
                "the manifest of the server has no release on the next channel");
    }

    @Test
    void theForcePropertyInstallsAgainAnEntryTheDigestAlreadyBuilt() {
        Path cache = dir("cache-force");
        state(cache, properties(), Map.of()).provision();
        int afterFirst = dist.archiveRequests();

        state(cache, properties(), Map.of()).provision();
        int afterReuse = dist.archiveRequests();
        Map<String, String> forced = properties();
        forced.put("sh.ocx.download.force", "true");
        state(cache, forced, Map.of()).provision();

        assertEquals(afterFirst, afterReuse, "the same digest is reused");
        assertEquals(afterReuse + 1, dist.archiveRequests(), "force fetches the archive again");
    }

    // ---- a bad value is a setup error
    // ------------------------------------------------------------

    @Test
    void aBadChannelACaBundlePathAndAForceValueFailWithTheirOwnMessage() {
        record Bad(String property, String value, String mentions) {}
        for (Bad bad :
                List.of(
                        new Bad("channel", "nightly", "stable, next"),
                        new Bad("version", "latest-next", "sh.ocx.download.channel"),
                        new Bad("minversion", "0.0.1", "sh.ocx.download.minVersion"),
                        new Bad("caBundle", "certs/ca.pem", "absolute"),
                        new Bad("force", "yes", "true or false"))) {
            Map<String, String> props = properties();
            props.put("sh.ocx.download." + bad.property(), bad.value());

            OcxCommandException provision =
                    assertThrows(
                            OcxCommandException.class,
                            () -> state(dir("cache-bad"), props, Map.of()).provision());
            OcxCommandException toolTask =
                    assertThrows(
                            OcxCommandException.class,
                            () ->
                                    state(dir("cache-bad"), props, Map.of())
                                            .baseClient(":ocxVerify"));

            for (OcxCommandException failed : List.of(provision, toolTask)) {
                assertTrue(
                        failed.getMessage().contains("sh.ocx.download." + bad.property()),
                        failed.getMessage());
                assertTrue(failed.getMessage().contains(bad.mentions()), failed.getMessage());
            }
        }
    }

    // ---- discovery reads the version values like the variable
    // ------------------------------------

    @Test
    void theVersionAndMinVersionPropertiesFilterTheCachedBinaryLikeTheVariable() {
        Path cache = dir("cache-filter");
        state(cache, properties(), Map.of()).provision();

        assertEquals("the ocx cache", sourceOf(cache, Map.of(), Map.of()));

        Map<String, String> tooNew = Map.of("sh.ocx.download.minVersion", "99.0.0");
        Map<String, String> otherVersion = Map.of("sh.ocx.download.version", "0.0.1");
        for (Map<String, String> props : List.of(tooNew, otherVersion)) {
            assertThrows(
                    OcxCommandException.class,
                    () -> state(cache, props, Map.of()).baseClient(":ocxVerify"));
        }
        assertThrows(
                OcxCommandException.class,
                () ->
                        state(cache, Map.of(), Map.of("OCX_INSTALL_VERSION", "0.0.1"))
                                .baseClient(":ocxVerify"),
                "the variable filters the same way");
        Map<String, String> beatsVariable = Map.of("sh.ocx.download.version", dist.version());
        assertEquals(
                "the ocx cache",
                sourceOf(cache, beatsVariable, Map.of("OCX_INSTALL_VERSION", "0.0.1")));
    }

    // ---- the CA hand-off
    // -------------------------------------------------------------------------

    @Test
    void aBinaryFromThePluginCacheRunsWithTheCaBundleOfItsDownload() throws IOException {
        Handoff handoff = handoff();
        String ca = dist.caPem().toString();

        String byProperty =
                recorded(handoff, Map.of("sh.ocx.download.caBundle", ca), Map.of(), Map.of());
        String byVariable =
                recorded(handoff, Map.of(), Map.of("OCX_INSTALL_CA_BUNDLE", ca), Map.of());

        assertEquals(EXTRA_CA + "=" + ca, byProperty);
        assertEquals(EXTRA_CA + "=" + ca, byVariable);
    }

    @Test
    void aSessionValueAndADaemonValueOfExtraCaCertsBeatTheHandoff() throws IOException {
        Handoff handoff = handoff();
        String ca = dist.caPem().toString();
        Path other = tmp.resolve("session.pem");
        Files.copy(dist.caPem(), other, StandardCopyOption.REPLACE_EXISTING);
        Map<String, String> props = Map.of("sh.ocx.download.caBundle", ca);

        String session = recorded(handoff, props, Map.of(), Map.of(EXTRA_CA, other.toString()));
        String daemon = recorded(handoff, props, Map.of(EXTRA_CA, other.toString()), Map.of());

        assertEquals(EXTRA_CA + "=" + other, session);
        assertEquals(
                EXTRA_CA + "=unset",
                daemon,
                "the daemon environment is only a map here, so the child sees nothing and the hand-off adds none");
    }

    @Test
    void anExplicitBinaryGetsNoHandoff() throws IOException {
        RecordingOcx recording = RecordingOcx.create(dir("explicit"), binary, List.of(EXTRA_CA));
        Map<String, String> props = new LinkedHashMap<>();
        props.put("sh.ocx.download.caBundle", dist.caPem().toString());
        OcxServiceState state =
                state(dir("cache-explicit"), props, Map.of(), recording.binary().toString());

        lockCheck(state, Map.of());

        assertEquals(EXTRA_CA + "=unset", last(recording.environments()));
    }

    // ---- support
    // ---------------------------------------------------------------------------------

    /** A cache that holds the recording binary, installed by a download that trusted the CA bundle. */
    private record Handoff(Path cache, RecordingOcx recording) {}

    private Handoff handoff() throws IOException {
        RecordingOcx recording = RecordingOcx.create(dir("recording"), binary, List.of(EXTRA_CA));
        Path cache = dir("cache-handoff");
        try (LoopbackDist recordingDist =
                LoopbackDist.start(dir("dist-recording"), recording.binary(), versionOf(binary))) {
            state(cache, properties(recordingDist), Map.of()).provision();
        }
        return new Handoff(cache, recording);
    }

    /** What the cached binary saw of {@code OCX_EXTRA_CA_CERTS} on its last call, after a lock check. */
    private String recorded(
            Handoff handoff,
            Map<String, String> props,
            Map<String, String> daemon,
            Map<String, String> session) {
        handoff.recording().clear();
        lockCheck(state(handoff.cache(), props, daemon), session);
        return last(handoff.recording().environments());
    }

    private static String last(List<String> lines) {
        assertFalse(lines.isEmpty(), "the binary was never called");
        return lines.get(lines.size() - 1).trim();
    }

    private Path dir(String name) {
        try {
            return Files.createDirectories(tmp.resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> properties() {
        return properties(dist);
    }

    private static Map<String, String> properties(LoopbackDist server) {
        Map<String, String> props = new LinkedHashMap<>();
        props.put("sh.ocx.download.distUrl", server.distUrl().toString());
        props.put("sh.ocx.download.caBundle", server.caPem().toString());
        props.put("sh.ocx.download.version", server.version());
        return props;
    }

    private String sourceOf(Path cache, Map<String, String> props, Map<String, String> daemon) {
        OcxServiceState state = state(cache, props, daemon);
        state.baseClient(":ocxVerify");
        return state.sourceText();
    }

    private OcxServiceState state(
            Path cache, Map<String, String> props, Map<String, String> daemon) {
        return state(cache, props, daemon, null);
    }

    /** A state that sees no binary on {@code PATH} and reaches the server through the proxy. */
    private OcxServiceState state(
            Path cache, Map<String, String> props, Map<String, String> daemon, String explicit) {
        Map<String, String> environment = new HashMap<>(daemon);
        environment.put("PATH", dir("empty-path").toString());
        environment.put("HTTPS_PROXY", "http://127.0.0.1:" + proxy.port());
        return new OcxServiceState(parameters(cache, props, explicit), environment, silentLogger());
    }

    private OcxService.Parameters parameters(
            Path cache, Map<String, String> props, String explicit) {
        Project project =
                ProjectBuilder.builder()
                        .withProjectDir(dir("gradle-project").toFile())
                        .withGradleUserHomeDir(dir("gradle-home").toFile())
                        .build();
        OcxService.Parameters parameters =
                project.getObjects().newInstance(OcxService.Parameters.class);
        if (explicit != null) {
            parameters.getBinary().set(explicit);
        }
        parameters.getDownload().set(true);
        parameters.getOffline().set(false);
        parameters.getCacheDir().set(cache.toFile());
        parameters.getDownloadSettings().set(props);
        return parameters;
    }

    private void lockCheck(OcxServiceState state, Map<String, String> session) {
        Path project = dir("lock-project");
        Path source = FunctionalSupport.fixturesDir().resolve("kts-basic");
        try {
            for (String name : List.of("ocx.toml", "ocx.lock")) {
                Files.copy(
                        source.resolve(name),
                        project.resolve(name),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Map<String, String> values = new LinkedHashMap<>(session);
        values.put("OCX_HOME", dir("ocx-home").toString());
        state.lockCheck(project.resolve("ocx.toml").toFile(), values);
    }

    private static Logger silentLogger() {
        return (Logger)
                Proxy.newProxyInstance(
                        Logger.class.getClassLoader(),
                        new Class<?>[] {Logger.class},
                        (proxy, method, arguments) ->
                                method.getReturnType() == boolean.class ? Boolean.FALSE : null);
    }
}
