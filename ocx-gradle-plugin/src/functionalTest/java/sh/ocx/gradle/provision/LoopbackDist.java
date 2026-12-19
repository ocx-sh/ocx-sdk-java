package sh.ocx.gradle.provision;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import org.jspecify.annotations.Nullable;

/**
 * An https server on the loopback address that serves a {@code dist.json} and one {@code .tar.gz} archive of the binary
 * under test. The certificate is made at run time with the JDK {@code keytool}, and its PEM is the CA bundle the build
 * trusts. The manifest can advertise a digest other than the real one.
 */
final class LoopbackDist implements AutoCloseable {
    private static final char[] PASSWORD = "changeit".toCharArray();
    private static final String TAG = "v-test";

    /**
     * The host name in every URL. It resolves nowhere, so only a proxy that maps it to the loopback address reaches the
     * server; the JDK never proxies a literal loopback address by default.
     */
    static final String HOST = "ocx-dist.test";

    private final HttpsServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Path caPem;
    private final Path archive;
    private final String archiveSha256;
    private final String version;
    private final String filename;
    private final String target;
    private final AtomicInteger manifestRequests = new AtomicInteger();
    private final AtomicInteger archiveRequests = new AtomicInteger();
    private volatile String advertised;
    private volatile @Nullable String advertisedUrl;

    private LoopbackDist(
            HttpsServer server,
            Path caPem,
            Path archive,
            String archiveSha256,
            String version,
            String target) {
        this.server = server;
        this.caPem = caPem;
        this.archive = archive;
        this.archiveSha256 = archiveSha256;
        this.advertised = archiveSha256;
        this.version = version;
        this.target = target;
        this.filename = "ocx-" + target + ".tar.gz";
    }

    /**
     * Starts the server.
     *
     * @param work an empty directory for the certificate and the archive
     * @param binary the {@code ocx} binary the archive holds
     * @param version the version the binary reports
     */
    static LoopbackDist start(Path work, Path binary, String version) {
        try {
            Path store = work.resolve("server.p12");
            Path pem = work.resolve("ca.pem");
            keytool(
                    work,
                    "-genkeypair",
                    "-alias",
                    "loopback",
                    "-keyalg",
                    "RSA",
                    "-keysize",
                    "2048",
                    "-dname",
                    "CN=127.0.0.1",
                    "-ext",
                    "san=dns:" + HOST + ",ip:127.0.0.1",
                    "-validity",
                    "2",
                    "-storetype",
                    "PKCS12",
                    "-keystore",
                    store.toString(),
                    "-storepass",
                    new String(PASSWORD));
            keytool(
                    work,
                    "-exportcert",
                    "-rfc",
                    "-alias",
                    "loopback",
                    "-keystore",
                    store.toString(),
                    "-storepass",
                    new String(PASSWORD),
                    "-file",
                    pem.toString());
            Path content = Files.createDirectories(work.resolve("content"));
            Files.copy(binary, content.resolve("ocx"));
            String target = hostTarget();
            Path archive = work.resolve("ocx-" + target + ".tar.gz");
            run(work, List.of("tar", "-czf", archive.toString(), "-C", content.toString(), "ocx"));
            HttpsServer server =
                    HttpsServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setHttpsConfigurator(new HttpsConfigurator(context(store)));
            LoopbackDist dist =
                    new LoopbackDist(server, pem, archive, sha256(archive), version, target);
            server.createContext("/dist.json", dist::manifest);
            server.createContext("/" + TAG + "/", dist::archive);
            server.setExecutor(dist.executor);
            server.start();
            return dist;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot start the loopback dist server", e);
        }
    }

    /** Returns the URL of {@code dist.json}. */
    URI distUrl() {
        return URI.create("https://" + HOST + ":" + server.getAddress().getPort() + "/dist.json");
    }

    /** Returns the file name of the archive, which a mirror serves below the tag. */
    String filename() {
        return filename;
    }

    /** Returns the PEM file of the certificate, for {@code OCX_INSTALL_CA_BUNDLE}. */
    Path caPem() {
        return caPem;
    }

    /** Returns the version the manifest lists. */
    String version() {
        return version;
    }

    /** Returns the sha256 of the archive as served. */
    String archiveSha256() {
        return archiveSha256;
    }

    /** Makes the manifest advertise this digest for the archive. */
    void advertise(String sha256) {
        this.advertised = sha256;
    }

    /** Makes the manifest name this URL for the archive, so only a mirror can serve it; null restores the real one. */
    void advertiseArchiveUrl(@Nullable String url) {
        this.advertisedUrl = url;
    }

    /** Returns the host and port part of every URL this server answers, such as {@code https://ocx-dist.test:4431}. */
    String base() {
        return "https://" + HOST + ":" + server.getAddress().getPort();
    }

    /** Returns how many times {@code dist.json} was requested. */
    int manifestRequests() {
        return manifestRequests.get();
    }

    /** Returns how many times the archive was requested. */
    int archiveRequests() {
        return archiveRequests.get();
    }

    private void manifest(HttpExchange exchange) throws IOException {
        manifestRequests.incrementAndGet();
        String named = advertisedUrl;
        String url = named != null ? named : base() + "/" + TAG + "/" + filename;
        String body =
                "{\"schema\":1,\"latest\":{\"version\":\""
                        + version
                        + "\"},\"latest_next\":null,\"releases\":[{\"version\":\""
                        + version
                        + "\",\"target\":\""
                        + target
                        + "\",\"url\":\""
                        + url
                        + "\",\"sha256\":\""
                        + advertised
                        + "\",\"tag\":\""
                        + TAG
                        + "\",\"filename\":\""
                        + filename
                        + "\"}]}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void archive(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestURI().getPath().equals("/" + TAG + "/" + filename)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        archiveRequests.incrementAndGet();
        exchange.sendResponseHeaders(200, Files.size(archive));
        try (OutputStream out = exchange.getResponseBody()) {
            Files.copy(archive, out);
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }

    private static SSLContext context(Path store) throws IOException, GeneralSecurityException {
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(store)) {
            keys.load(in, PASSWORD);
        }
        KeyManagerFactory factory =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keys, PASSWORD);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, null);
        return context;
    }

    private static String hostTarget() {
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String cpu = arch.equals("aarch64") || arch.equals("arm64") ? "aarch64" : "x86_64";
        boolean musl =
                Files.exists(Path.of("/etc/alpine-release"))
                        || Files.exists(Path.of("/lib/ld-musl-" + cpu + ".so.1"));
        return cpu + "-unknown-linux-" + (musl ? "musl" : "gnu");
    }

    private static void keytool(Path work, String... arguments) throws IOException {
        List<String> command = new java.util.ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(List.of(arguments));
        run(work, command);
    }

    private static void run(Path work, List<String> command) throws IOException {
        Path log = work.resolve("command.log");
        Process process =
                new ProcessBuilder(command)
                        .directory(work.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(log.toFile())
                        .start();
        try {
            if (!process.waitFor(300, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("timed out: " + command);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new IOException("interrupted: " + command, e);
        }
        if (process.exitValue() != 0) {
            throw new IOException(
                    command + " exited " + process.exitValue() + ": " + Files.readString(log));
        }
    }

    private static String sha256(Path file) throws IOException, GeneralSecurityException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[1 << 16];
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                digest.update(buffer, 0, n);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
