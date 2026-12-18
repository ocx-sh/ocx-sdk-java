package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Map;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.provision.support.TestPki;

/** The client checks the server name against the certificate, even when it trusts the certificate itself. */
@Timeout(60)
class TransportHostnameTest {
    private static final char[] PASSWORD = "changeit".toCharArray();

    @TempDir Path directory;

    private record Served(HttpsServer server, String pem) {}

    private Served serve(String san) throws Exception {
        Path store = directory.resolve("server.p12");
        TestPki.keytool(
                directory,
                "-genkeypair",
                "-alias",
                "server",
                "-keyalg",
                "RSA",
                "-keysize",
                "2048",
                "-dname",
                "CN=hostname test",
                "-ext",
                "san=" + san,
                "-validity",
                "30",
                "-keystore",
                store.toString(),
                "-storetype",
                "PKCS12",
                "-storepass",
                new String(PASSWORD),
                "-keypass",
                new String(PASSWORD));
        Path pem = directory.resolve("server.pem");
        TestPki.keytool(
                directory,
                "-exportcert",
                "-rfc",
                "-alias",
                "server",
                "-file",
                pem.toString(),
                "-keystore",
                store.toString(),
                "-storetype",
                "PKCS12",
                "-storepass",
                new String(PASSWORD));
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keys.load(in, PASSWORD);
        }
        KeyManagerFactory factory =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keys, PASSWORD);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, null);
        HttpsServer server =
                HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(context));
        server.createContext(
                "/x",
                exchange -> {
                    exchange.sendResponseHeaders(200, -1);
                    exchange.close();
                });
        server.start();
        return new Served(server, Files.readString(pem));
    }

    private static HttpResponse<String> get(Served served)
            throws IOException, InterruptedException {
        ProvisionOptions options =
                ProvisionOptions.defaults().withCaBundle(served.pem()).withEnvironment(Map.of());
        try (Transport transport = Transport.create(Resolved.of(options), delay -> {})) {
            HttpRequest request =
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "https://localhost:"
                                                    + served.server().getAddress().getPort()
                                                    + "/x"))
                            .timeout(Duration.ofSeconds(30))
                            .build();
            return transport.client().send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test
    void aCertificateForTheRequestedNameIsAccepted() throws Exception {
        Served served = serve("dns:localhost");
        try {
            assertEquals(200, get(served).statusCode());
        } finally {
            served.server().stop(0);
        }
    }

    @Test
    void aTrustedCertificateForAnotherNameIsRefused() throws Exception {
        Served served = serve("dns:other.example");
        try {
            IOException thrown = assertThrows(IOException.class, () -> get(served));
            assertInstanceOf(SSLHandshakeException.class, thrown);
        } finally {
            served.server().stop(0);
        }
    }
}
