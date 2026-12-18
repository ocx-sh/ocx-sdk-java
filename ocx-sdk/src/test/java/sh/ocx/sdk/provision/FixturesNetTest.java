package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.sdk.provision.support.ConnectProxy;
import sh.ocx.sdk.provision.support.TestPki;
import sh.ocx.sdk.provision.support.TlsServer;

/** C-252: the network fixtures serve what the download tests rely on. The timeout is a hang guard only. */
@Timeout(60)
class FixturesNetTest {
    private static final byte[] BODY = "hello over tls".getBytes(StandardCharsets.UTF_8);

    private static HttpClient client(
            @Nullable SSLContext context,
            @Nullable ProxySelector proxy,
            HttpClient.Redirect redirect) {
        HttpClient.Builder builder =
                HttpClient.newBuilder()
                        .followRedirects(redirect)
                        .connectTimeout(Duration.ofSeconds(30));
        if (context != null) {
            builder.sslContext(context);
        }
        if (proxy != null) {
            builder.proxy(proxy);
        }
        return builder.build();
    }

    private static HttpClient trusting() {
        return client(TestPki.get().clientTrusting(), null, HttpClient.Redirect.NEVER);
    }

    private static HttpResponse<byte[]> get(HttpClient client, String url)
            throws IOException, InterruptedException {
        return client.send(
                HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void aClientThatTrustsTheCaReadsABodyOverTls() throws Exception {
        try (TlsServer server = TlsServer.start().body("/body", BODY)) {
            HttpResponse<byte[]> response = get(trusting(), server.url("/body"));
            assertEquals(200, response.statusCode());
            assertArrayEquals(BODY, response.body());
            assertEquals(1, server.requestCount("/body"));
            assertEquals(1, server.requestCount());
        }
    }

    @Test
    void aClientWithTheDefaultTrustStoreRefusesTheCertificate() throws Exception {
        try (TlsServer server = TlsServer.start().body("/body", BODY)) {
            HttpClient plain = client(null, null, HttpClient.Redirect.NEVER);
            IOException refused =
                    assertThrows(IOException.class, () -> get(plain, server.url("/body")));
            Throwable cause = refused;
            boolean tls = false;
            while (cause != null) {
                tls |= cause instanceof SSLException;
                cause = cause.getCause();
            }
            assertTrue(tls, "the failure is a TLS failure: " + refused);
            assertEquals(0, server.requestCount(), "no request got past the handshake");
        }
    }

    @Test
    void thePemFilesAreValidCertificates() throws Exception {
        TestPki pki = TestPki.get();
        String ca = pki.caPemText();
        assertTrue(ca.startsWith("-----BEGIN CERTIFICATE-----"), ca);
        String chain = java.nio.file.Files.readString(pki.chainPem());
        assertEquals(
                2,
                chain.split("-----BEGIN CERTIFICATE-----", -1).length - 1,
                "the chain holds the leaf and the CA");
        try (TlsServer server = TlsServer.start().body("/body", BODY)) {
            HttpClient fromPem =
                    client(TestPki.clientTrustingPem(ca), null, HttpClient.Redirect.NEVER);
            assertEquals(200, get(fromPem, server.url("/body")).statusCode());
            HttpClient fromChain =
                    client(TestPki.clientTrustingPem(chain), null, HttpClient.Redirect.NEVER);
            assertEquals(
                    200,
                    get(fromChain, "https://127.0.0.1:" + server.port() + "/body").statusCode());
        }
    }

    @Test
    void aRedirectIsServedAndCounted() throws Exception {
        try (TlsServer server = TlsServer.start().body("/body", BODY)) {
            server.redirect("/go", server.url("/body"));
            HttpResponse<byte[]> manual = get(trusting(), server.url("/go"));
            assertEquals(302, manual.statusCode());
            assertEquals(server.url("/body"), manual.headers().firstValue("Location").orElse(""));
            HttpClient following =
                    client(TestPki.get().clientTrusting(), null, HttpClient.Redirect.NORMAL);
            HttpResponse<byte[]> followed = get(following, server.url("/go"));
            assertEquals(200, followed.statusCode());
            assertArrayEquals(BODY, followed.body());
            assertEquals(2, server.requestCount("/go"));
            assertEquals(1, server.requestCount("/body"));
        }
    }

    @Test
    void aStatusSequenceAnswersInOrderAndRepeatsTheLast() throws Exception {
        try (TlsServer server =
                TlsServer.start()
                        .sequence("/flaky", new int[] {503, 200}, BODY)
                        .status("/gone", 404)) {
            HttpClient client = trusting();
            assertEquals(503, get(client, server.url("/flaky")).statusCode());
            HttpResponse<byte[]> second = get(client, server.url("/flaky"));
            assertEquals(200, second.statusCode());
            assertArrayEquals(BODY, second.body());
            assertEquals(200, get(client, server.url("/flaky")).statusCode());
            assertEquals(404, get(client, server.url("/gone")).statusCode());
            assertEquals(3, server.requestCount("/flaky"));
        }
    }

    @Test
    void aTruncatedBodyIsAReadFailure() throws Exception {
        try (TlsServer server = TlsServer.start().truncated("/cut", BODY, BODY.length + 100L)) {
            assertThrows(IOException.class, () -> get(trusting(), server.url("/cut")));
            assertEquals(1, server.requestCount("/cut"));
        }
    }

    @Test
    void aStalledBodyHoldsUntilTheTestReleasesIt() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        try (TlsServer server =
                TlsServer.start()
                        .stall("/stall", "AB".getBytes(StandardCharsets.US_ASCII), 4, release)) {
            HttpResponse<InputStream> response =
                    trusting()
                            .send(
                                    HttpRequest.newBuilder(URI.create(server.url("/stall")))
                                            .build(),
                                    HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                byte[] first = body.readNBytes(2);
                assertEquals("AB", new String(first, StandardCharsets.US_ASCII));
                release.countDown();
                // The server promised 4 bytes and sent 2, so the read now ends in a failure and not
                // in a hang.
                assertThrows(IOException.class, () -> body.readNBytes(2));
            }
        } finally {
            release.countDown();
        }
    }

    @Test
    void aSlowBodyArrivesWhole() throws Exception {
        byte[] data = "0123456789".getBytes(StandardCharsets.US_ASCII);
        try (TlsServer server = TlsServer.start().slow("/slow", data, 2, 5)) {
            assertArrayEquals(data, get(trusting(), server.url("/slow")).body());
        }
    }

    @Test
    void theProxyRecordsTheTunnelHost() throws Exception {
        try (TlsServer server = TlsServer.start().body("/body", BODY);
                ConnectProxy proxy = ConnectProxy.start()) {
            HttpClient viaProxy =
                    client(
                            TestPki.get().clientTrusting(),
                            ProxySelector.of(proxy.address()),
                            HttpClient.Redirect.NEVER);
            HttpResponse<byte[]> response = get(viaProxy, server.url("/body"));
            assertEquals(200, response.statusCode());
            assertArrayEquals(BODY, response.body());
            assertEquals(java.util.List.of("localhost:" + server.port()), proxy.tunnels());
            assertEquals(0, proxy.refusals());
        }
    }

    @Test
    void theDemandingProxyAnswers407AndNothingReachesTheServer() throws Exception {
        try (TlsServer server = TlsServer.start().body("/body", BODY);
                ConnectProxy proxy = ConnectProxy.startDemandingBasic()) {
            HttpClient viaProxy =
                    client(
                            TestPki.get().clientTrusting(),
                            ProxySelector.of(proxy.address()),
                            HttpClient.Redirect.NEVER);
            boolean gotBody;
            try {
                gotBody = get(viaProxy, server.url("/body")).statusCode() == 200;
            } catch (IOException e) {
                gotBody = false; // the JDK may report a refused CONNECT as an exception
            }
            assertFalse(gotBody);
            assertEquals(1, proxy.refusals());
            assertEquals(java.util.List.of("localhost:" + server.port()), proxy.tunnels());
            assertEquals(0, server.requestCount());
        }
    }
}
