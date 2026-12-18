package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;
import sh.ocx.sdk.provision.support.ConnectProxy;
import sh.ocx.sdk.provision.support.TestPki;
import sh.ocx.sdk.provision.support.TlsServer;

/** C-216, C-217, C-222: the streaming fetch, its caps and deadlines, the hand redirects and the transport retry. */
@Timeout(120)
class FetchTest {
    private static final byte[] BODY =
            "the body of the download".getBytes(java.nio.charset.StandardCharsets.UTF_8);
    private static final Fetch.Deadlines SHORT_STALL =
            new Fetch.Deadlines(
                    Duration.ofSeconds(30), Duration.ofSeconds(1), Duration.ofMinutes(15));

    private final List<Duration> waited = new CopyOnWriteArrayList<>();

    @TempDir Path temp;

    private Transport trusting(Map<String, String> environment, Fetch.Deadlines deadlines) {
        ProvisionOptions options =
                ProvisionOptions.defaults()
                        .withCaBundle(TestPki.get().caPem().toString())
                        .withEnvironment(environment);
        return Transport.create(Resolved.of(options), waited::add, deadlines);
    }

    private Transport trusting() {
        return trusting(Map.of(), Fetch.Deadlines.defaults());
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static OcxProvisionException failure(Runnable fetch) {
        return assertThrows(OcxProvisionException.class, fetch::run);
    }

    @Test
    void anEntryUriTheClientCannotUseIsNotHttpsAndNotAnIllegalArgument() {
        try (Transport transport = trusting()) {
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create("https:///x"), 1024));
            assertEquals(Kind.NOT_HTTPS, e.getKind());
            assertEquals(null, e.getCause());
        }
    }

    @Test
    void aBodyIsWrittenToAFileWithItsDigest() throws Exception {
        Path target = temp.resolve("ocx.download");
        try (TlsServer server = TlsServer.start().body("/a", BODY);
                Transport transport = trusting()) {
            Fetch.Result result =
                    Fetch.toFile(transport, URI.create(server.url("/a")), target, 1024);
            assertEquals(sha256(BODY), result.sha256());
            assertEquals(BODY.length, result.size());
            assertArrayEquals(BODY, Files.readAllBytes(target));
        }
    }

    @Test
    void aLargeBodyArrivesWholeAcrossManyBuffers() throws Exception {
        byte[] big = new byte[3 * 1024 * 1024 + 17];
        new java.util.Random(7).nextBytes(big);
        Path target = temp.resolve("big");
        try (TlsServer server = TlsServer.start().body("/big", big);
                Transport transport = trusting()) {
            Fetch.Result result =
                    Fetch.toFile(transport, URI.create(server.url("/big")), target, 8L << 20);
            assertEquals(sha256(big), result.sha256());
            assertEquals(big.length, result.size());
            assertEquals(big.length, Files.size(target));
        }
    }

    @Test
    void aSmallBodyComesBackAsBytes() {
        try (TlsServer server = TlsServer.start().body("/a", BODY);
                Transport transport = trusting()) {
            assertArrayEquals(BODY, Fetch.toBytes(transport, URI.create(server.url("/a")), 1024));
        }
    }

    @Test
    void aBodyOverTheCapIsTooLargeAndTheFileIsGone() {
        Path target = temp.resolve("ocx.download");
        try (TlsServer server = TlsServer.start().body("/a", BODY);
                Transport transport = trusting()) {
            OcxProvisionException e =
                    failure(() ->
                            Fetch.toFile(
                                    transport,
                                    URI.create(server.url("/a")),
                                    target,
                                    BODY.length - 1));
            assertEquals(Kind.TOO_LARGE, e.getKind());
            assertFalse(Files.exists(target));
            assertEquals(1, server.requestCount());
            assertTrue(waited.isEmpty());
        }
    }

    @Test
    void aBodyAtTheCapIsAccepted() {
        try (TlsServer server = TlsServer.start().body("/a", BODY);
                Transport transport = trusting()) {
            assertEquals(
                    BODY.length,
                    Fetch.toBytes(transport, URI.create(server.url("/a")), BODY.length).length);
        }
    }

    @Test
    void aSmallBodyOverTheCapIsTooLarge() {
        try (TlsServer server = TlsServer.start().body("/a", BODY);
                Transport transport = trusting()) {
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create(server.url("/a")), 4));
            assertEquals(Kind.TOO_LARGE, e.getKind());
            assertEquals(1, server.requestCount());
        }
    }

    @Test
    void aStalledBodyIsEndedByTheStallDeadline() {
        CountDownLatch release = new CountDownLatch(1);
        Path target = temp.resolve("ocx.download");
        try (TlsServer server = TlsServer.start().stall("/s", new byte[] {1, 2, 3}, 100, release);
                Transport transport = trusting(Map.of(), SHORT_STALL)) {
            OcxProvisionException e =
                    failure(() ->
                            Fetch.toFile(transport, URI.create(server.url("/s")), target, 1024));
            assertEquals(Kind.NETWORK, e.getKind());
            assertEquals(3, server.requestCount());
            assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), waited);
            assertFalse(Files.exists(target));
        } finally {
            release.countDown();
        }
    }

    @Test
    void aTruncatedBodyIsATransportErrorAndRetried() {
        try (TlsServer server = TlsServer.start().truncated("/t", BODY, 1000);
                Transport transport = trusting()) {
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create(server.url("/t")), 4096));
            assertEquals(Kind.NETWORK, e.getKind());
            assertEquals(3, server.requestCount());
        }
    }

    @Test
    void fiveRedirectsSucceed() {
        try (TlsServer server = TlsServer.start();
                Transport transport = trusting()) {
            for (int i = 0; i < 5; i++) {
                server.redirect("/r" + i, server.url("/r" + (i + 1)));
            }
            server.body("/r5", BODY);
            assertArrayEquals(BODY, Fetch.toBytes(transport, URI.create(server.url("/r0")), 1024));
            assertEquals(6, server.requestCount());
        }
    }

    @Test
    void aSixthRedirectIsAFinalNetworkErrorWithNoRequestForIt() {
        try (TlsServer server = TlsServer.start();
                Transport transport = trusting()) {
            for (int i = 0; i < 6; i++) {
                server.redirect("/r" + i, server.url("/r" + (i + 1)));
            }
            server.body("/r6", BODY);
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create(server.url("/r0")), 1024));
            assertEquals(Kind.NETWORK, e.getKind());
            assertEquals(6, server.requestCount());
            assertEquals(0, server.requestCount("/r6"));
            assertTrue(waited.isEmpty());
        }
    }

    @Test
    void anHttpsToHttpHopIsNotHttps() {
        try (TlsServer server = TlsServer.start();
                Transport transport = trusting()) {
            server.redirect("/r", "http://localhost:" + server.port() + "/x");
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create(server.url("/r")), 1024));
            assertEquals(Kind.NOT_HTTPS, e.getKind());
            assertEquals(1, server.requestCount());
        }
    }

    @Test
    void aHopWithUserinfoIsUrlCredentialsAndLeaksNothing() {
        try (TlsServer server = TlsServer.start();
                Transport transport = trusting()) {
            server.redirect("/r", "https://user:s3cret@localhost:" + server.port() + "/x");
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create(server.url("/r")), 1024));
            assertEquals(Kind.URL_CREDENTIALS, e.getKind());
            assertFalse(String.valueOf(e.getMessage()).contains("s3cret"));
            assertEquals(1, server.requestCount());
        }
    }

    @Test
    void a503ThenA200IsRetriedAfterOneSecond() {
        try (TlsServer server = TlsServer.start().sequence("/q", new int[] {503, 200}, BODY);
                Transport transport = trusting()) {
            assertArrayEquals(BODY, Fetch.toBytes(transport, URI.create(server.url("/q")), 1024));
            assertEquals(2, server.requestCount());
            assertEquals(List.of(Duration.ofSeconds(1)), waited);
        }
    }

    @Test
    void twoFailuresWaitOneThenTwoSeconds() {
        try (TlsServer server = TlsServer.start().sequence("/q", new int[] {500, 502, 200}, BODY);
                Transport transport = trusting()) {
            assertArrayEquals(BODY, Fetch.toBytes(transport, URI.create(server.url("/q")), 1024));
            assertEquals(3, server.requestCount());
            assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), waited);
        }
    }

    @Test
    void spentAttemptsEndInTheHttpStatus() {
        try (TlsServer server = TlsServer.start().status("/q", 503);
                Transport transport = trusting()) {
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create(server.url("/q")), 1024));
            assertEquals(Kind.HTTP, e.getKind());
            assertEquals(503, e.getStatus());
            assertEquals(3, server.requestCount());
            assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), waited);
        }
    }

    @Test
    void a408AndA429AreRetried() {
        for (int status : new int[] {408, 429}) {
            waited.clear();
            try (TlsServer server =
                            TlsServer.start().sequence("/q", new int[] {status, 200}, BODY);
                    Transport transport = trusting()) {
                assertArrayEquals(
                        BODY, Fetch.toBytes(transport, URI.create(server.url("/q")), 1024));
                assertEquals(2, server.requestCount(), "status " + status);
            }
        }
    }

    @Test
    void a404IsFinalAndLeavesNoFile() {
        Path target = temp.resolve("ocx.download");
        try (TlsServer server = TlsServer.start().status("/q", 404);
                Transport transport = trusting()) {
            OcxProvisionException e =
                    failure(() ->
                            Fetch.toFile(transport, URI.create(server.url("/q")), target, 1024));
            assertEquals(Kind.HTTP, e.getKind());
            assertEquals(404, e.getStatus());
            assertEquals(1, server.requestCount());
            assertTrue(waited.isEmpty());
            assertFalse(Files.exists(target));
        }
    }

    @Test
    void anUntrustedCertificateIsFinalAndCarriesTheHandshakeError() {
        ProvisionOptions options = ProvisionOptions.defaults().withEnvironment(Map.of());
        try (TlsServer server = TlsServer.start().body("/a", BODY);
                Transport transport = Transport.create(Resolved.of(options), waited::add)) {
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create(server.url("/a")), 1024));
            assertEquals(Kind.NETWORK, e.getKind());
            assertInstanceOf(SSLHandshakeException.class, e.getCause());
            assertTrue(waited.isEmpty());
            assertEquals(0, server.requestCount());
        }
    }

    @Test
    void aFetchThroughATunnellingProxyWorks() {
        try (TlsServer server = TlsServer.start().body("/a", BODY);
                ConnectProxy proxy = ConnectProxy.start();
                Transport transport =
                        trusting(
                                Map.of(
                                        "https_proxy",
                                        "http://127.0.0.1:" + proxy.address().getPort()),
                                Fetch.Deadlines.defaults())) {
            assertArrayEquals(BODY, Fetch.toBytes(transport, URI.create(server.url("/a")), 1024));
            assertEquals(1, proxy.tunnels().size());
        }
    }

    @Test
    void aProxyDemandingBasicIsProxyAuthWithTheTunnellingAdvice() {
        try (TlsServer server = TlsServer.start().body("/a", BODY);
                ConnectProxy proxy = ConnectProxy.startDemandingBasic();
                Transport transport =
                        trusting(
                                Map.of(
                                        "https_proxy",
                                        "http://127.0.0.1:" + proxy.address().getPort()),
                                Fetch.Deadlines.defaults())) {
            OcxProvisionException e =
                    failure(() -> Fetch.toBytes(transport, URI.create(server.url("/a")), 1024));
            assertEquals(Kind.PROXY_AUTH, e.getKind());
            assertTrue(
                    String.valueOf(e.getMessage())
                            .contains("jdk.http.auth.tunneling.disabledSchemes"));
            assertTrue(String.valueOf(e.getMessage()).contains("org.gradle.jvmargs"));
            assertEquals(0, server.requestCount());
            assertTrue(waited.isEmpty());
        }
    }

    @Test
    void theThreadsInterruptCancelsTheTransferAndKeepsTheFlag() throws Exception {
        CountDownLatch arrived = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        AtomicBoolean flag = new AtomicBoolean();
        try (TlsServer server =
                        TlsServer.start()
                                .handle(
                                        "/h",
                                        exchange -> {
                                            exchange.sendResponseHeaders(200, 100);
                                            exchange.getResponseBody().write(1);
                                            exchange.getResponseBody().flush();
                                            arrived.countDown();
                                            try {
                                                release.await(60, TimeUnit.SECONDS);
                                            } catch (InterruptedException e) {
                                                Thread.currentThread().interrupt();
                                            }
                                        });
                Transport transport = trusting()) {
            Thread worker =
                    new Thread(() -> {
                        try {
                            Fetch.toBytes(transport, URI.create(server.url("/h")), 1024);
                        } catch (OcxProvisionException e) {
                            thrown.set(e);
                            flag.set(Thread.currentThread().isInterrupted());
                        }
                    });
            worker.start();
            assertTrue(arrived.await(60, TimeUnit.SECONDS));
            worker.interrupt();
            worker.join(60_000);
            assertFalse(worker.isAlive());
            OcxProvisionException e = assertInstanceOf(OcxProvisionException.class, thrown.get());
            assertEquals(Kind.NETWORK, e.getKind());
            assertInstanceOf(InterruptedException.class, e.getCause());
            assertTrue(flag.get());
            assertTrue(waited.isEmpty());
        } finally {
            release.countDown();
        }
    }
}
