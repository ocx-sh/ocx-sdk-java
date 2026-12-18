package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpHandler;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;
import sh.ocx.sdk.provision.support.TestPki;
import sh.ocx.sdk.provision.support.TlsServer;

/** C-216: every redirect status the fetch follows by hand, and a redirect without a location. */
@Timeout(120)
class FetchCoverageTest {
    private static final byte[] BODY = "the body".getBytes(StandardCharsets.UTF_8);

    private final List<Duration> waited = new CopyOnWriteArrayList<>();

    private Transport trusting() {
        ProvisionOptions options =
                ProvisionOptions.defaults()
                        .withCaBundle(TestPki.get().caPem().toString())
                        .withEnvironment(Map.of());
        return Transport.create(Resolved.of(options), waited::add, Fetch.Deadlines.defaults());
    }

    private static HttpHandler redirecting(int status, String location) {
        return exchange -> {
            exchange.getResponseHeaders().add("Location", location);
            exchange.sendResponseHeaders(status, -1);
        };
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 303, 307, 308})
    void everyRedirectStatusIsFollowed(int status) {
        try (TlsServer server = TlsServer.start();
                Transport transport = trusting()) {
            server.handle("/from", redirecting(status, server.url("/to")));
            server.body("/to", BODY);
            assertArrayEquals(
                    BODY, Fetch.toBytes(transport, URI.create(server.url("/from")), 1024));
            assertEquals(2, server.requestCount());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 308})
    void aRedirectWithoutALocationIsTheHttpStatus(int status) {
        try (TlsServer server = TlsServer.start();
                Transport transport = trusting()) {
            server.status("/from", status);
            OcxProvisionException e =
                    assertThrows(
                            OcxProvisionException.class,
                            () -> Fetch.toBytes(transport, URI.create(server.url("/from")), 1024));
            assertEquals(Kind.HTTP, e.getKind());
            assertEquals(1, server.requestCount());
        }
    }
}
