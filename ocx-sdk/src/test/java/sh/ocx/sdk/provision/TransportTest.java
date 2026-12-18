package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.sdk.provision.support.TestPki;
import sh.ocx.sdk.provision.support.TlsServer;

/** C-216: the client refuses a non-https or credentialed URL before any request, trusts the bundle, speaks HTTP/1.1. */
@Timeout(60)
class TransportTest {
    private static final Fetch.Waits NO_WAIT = delay -> {};

    private static Resolved resolved(ProvisionOptions options) {
        return Resolved.of(options.withEnvironment(Map.of()));
    }

    private static Transport transport(ProvisionOptions options) {
        return Transport.create(resolved(options), NO_WAIT);
    }

    private static HttpResponse<String> get(Transport transport, String url)
            throws IOException, InterruptedException {
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).build();
        return transport.client().send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static OcxProvisionException refused(ProvisionOptions options) {
        return assertThrows(OcxProvisionException.class, () -> transport(options));
    }

    @Test
    void anHttpDistUrlIsRefusedBeforeAnyRequest() throws Exception {
        try (TlsServer server = TlsServer.start().body("/dist.json", new byte[0])) {
            ProvisionOptions options =
                    ProvisionOptions.defaults()
                            .withDistUrl("http://localhost:" + server.port() + "/dist.json");
            assertEquals(OcxProvisionException.Kind.NOT_HTTPS, refused(options).getKind());
            assertEquals(0, server.requestCount());
        }
    }

    @Test
    void anHttpMirrorUrlIsRefused() {
        ProvisionOptions options =
                ProvisionOptions.defaults().withMirrorUrl("http://mirror.example.org/ocx");
        assertEquals(OcxProvisionException.Kind.NOT_HTTPS, refused(options).getKind());
    }

    @Test
    void aNonUrlIsRefusedWithNoCauseAndNoEcho() {
        OcxProvisionException thrown =
                refused(ProvisionOptions.defaults().withDistUrl("https://user:s3cret@ho st/x"));
        assertEquals(OcxProvisionException.Kind.NOT_HTTPS, thrown.getKind());
        assertEquals(null, thrown.getCause());
        assertFalse(String.valueOf(thrown.getMessage()).contains("s3cret"));
    }

    @Test
    void userinfoInTheDistUrlIsRefused() {
        OcxProvisionException thrown =
                refused(
                        ProvisionOptions.defaults()
                                .withDistUrl("https://user:s3cret@dl.example.org/dist.json"));
        assertEquals(OcxProvisionException.Kind.URL_CREDENTIALS, thrown.getKind());
        assertFalse(String.valueOf(thrown.getMessage()).contains("s3cret"));
        assertFalse(String.valueOf(thrown.getUrl()).contains("s3cret"));
    }

    @Test
    void userinfoInTheMirrorUrlIsRefused() {
        OcxProvisionException thrown =
                refused(
                        ProvisionOptions.defaults()
                                .withMirrorUrl("https://token@mirror.example.org/ocx"));
        assertEquals(OcxProvisionException.Kind.URL_CREDENTIALS, thrown.getKind());
    }

    @Test
    void anUppercaseSchemeIsHttps() {
        try (Transport transport =
                transport(
                        ProvisionOptions.defaults()
                                .withDistUrl("HTTPS://dl.example.org/dist.json"))) {
            assertNotNull(transport.client());
        }
    }

    @Test
    void aBundleAsAPathTrustsTheTestCa() throws Exception {
        try (TlsServer server =
                        TlsServer.start().body("/x", "ok".getBytes(StandardCharsets.UTF_8));
                Transport transport =
                        transport(
                                ProvisionOptions.defaults()
                                        .withCaBundle(TestPki.get().caPem().toString()))) {
            HttpResponse<String> response = get(transport, server.url("/x"));
            assertEquals(200, response.statusCode());
            assertEquals("ok", response.body());
            assertEquals(1, server.requestCount());
        }
    }

    @Test
    void aBundleAsPemTrustsTheTestCa() throws Exception {
        try (TlsServer server =
                        TlsServer.start().body("/x", "ok".getBytes(StandardCharsets.UTF_8));
                Transport transport =
                        transport(
                                ProvisionOptions.defaults()
                                        .withCaBundle(TestPki.get().caPemText()))) {
            assertEquals(200, get(transport, server.url("/x")).statusCode());
        }
    }

    @Test
    void theBundleComesFromTheVariableToo() throws Exception {
        Map<String, String> variables = new HashMap<>();
        variables.put("OCX_INSTALL_CA_BUNDLE", TestPki.get().caPemText());
        try (TlsServer server = TlsServer.start().body("/x", new byte[0]);
                Transport transport =
                        Transport.create(
                                Resolved.of(ProvisionOptions.defaults().withEnvironment(variables)),
                                NO_WAIT)) {
            assertEquals(200, get(transport, server.url("/x")).statusCode());
        }
    }

    @Test
    void withoutABundleTheDefaultRootsRefuseTheTestCa() throws Exception {
        try (TlsServer server = TlsServer.start().body("/x", new byte[0]);
                Transport transport = transport(ProvisionOptions.defaults())) {
            IOException thrown =
                    assertThrows(IOException.class, () -> get(transport, server.url("/x")));
            assertInstanceOf(SSLHandshakeException.class, thrown);
            assertEquals(0, server.requestCount());
        }
    }

    @Test
    void aBadBundleFailsTheCreation() {
        OcxProvisionException thrown =
                refused(
                        ProvisionOptions.defaults()
                                .withCaBundle(
                                        "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----"));
        assertEquals(OcxProvisionException.Kind.CA_BUNDLE, thrown.getKind());
    }

    @Test
    void requestsUseHttp11() throws Exception {
        String[] seen = new String[1];
        try (TlsServer server =
                        TlsServer.start()
                                .handle(
                                        "/x",
                                        exchange -> {
                                            seen[0] = exchange.getProtocol();
                                            exchange.sendResponseHeaders(200, -1);
                                        });
                Transport transport =
                        transport(
                                ProvisionOptions.defaults()
                                        .withCaBundle(TestPki.get().caPemText()))) {
            HttpResponse<String> response = get(transport, server.url("/x"));
            assertEquals(HttpClient.Version.HTTP_1_1, response.version());
            assertEquals("HTTP/1.1", seen[0]);
        }
    }

    @Test
    void theClientNeverFollowsARedirect() throws Exception {
        try (TlsServer server = TlsServer.start().redirect("/a", "/b").body("/b", new byte[0]);
                Transport transport =
                        transport(
                                ProvisionOptions.defaults()
                                        .withCaBundle(TestPki.get().caPemText()))) {
            assertEquals(HttpClient.Redirect.NEVER, transport.client().followRedirects());
            assertEquals(302, get(transport, server.url("/a")).statusCode());
            assertEquals(0, server.requestCount("/b"));
        }
    }

    @Test
    void theClientCarriesTheConnectTimeoutAndHttp11() {
        try (Transport transport = transport(ProvisionOptions.defaults())) {
            assertEquals(Duration.ofSeconds(30), transport.client().connectTimeout().orElseThrow());
            assertEquals(HttpClient.Version.HTTP_1_1, transport.client().version());
        }
    }

    @Test
    void theProxyChoiceReachesTheClient() {
        Map<String, String> variables = new HashMap<>();
        variables.put("HTTPS_PROXY", "http://user:pw@proxy.example.org:3128");
        Resolved resolved = Resolved.of(ProvisionOptions.defaults().withEnvironment(variables));
        try (Transport transport = Transport.create(resolved, NO_WAIT)) {
            assertTrue(transport.client().proxy().isPresent());
            assertTrue(transport.client().authenticator().isPresent());
        }
    }

    @Test
    void noProxyCredentialsMeansNoAuthenticator() {
        try (Transport transport = transport(ProvisionOptions.defaults())) {
            assertFalse(transport.client().authenticator().isPresent());
        }
    }

    @Test
    void waitsAndDeadlinesAreKept() {
        Fetch.Deadlines custom =
                new Fetch.Deadlines(
                        Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(3));
        try (Transport transport =
                Transport.create(resolved(ProvisionOptions.defaults()), NO_WAIT, custom)) {
            assertSame(NO_WAIT, transport.waits());
            assertSame(custom, transport.deadlines());
        }
        try (Transport transport = transport(ProvisionOptions.defaults())) {
            assertEquals(Fetch.Deadlines.defaults(), transport.deadlines());
        }
    }

    @Test
    void closeIsSafeToRepeatAndFreesTheClientWhereTheJdkCan() throws Exception {
        Transport transport = transport(ProvisionOptions.defaults());
        transport.close();
        transport.close();
        if (transport.client() instanceof AutoCloseable) {
            // JDK 21 and later: the client reports its end through isTerminated, read by reflection
            // for --release 17.
            assertTrue(
                    (Boolean)
                            HttpClient.class.getMethod("isTerminated").invoke(transport.client()));
        }
    }
}
