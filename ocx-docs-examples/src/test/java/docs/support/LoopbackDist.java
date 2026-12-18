package docs.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

/**
 * An https server on the loopback address for the mirror example of the library guide. It serves a {@code dist.json}
 * whose one row names an address that resolves nowhere, and the archive of the binary under test below {@code
 * /mirror/<tag>/<filename>}. A download that reaches the archive therefore went through the mirror. The certificate is
 * made at run time with the JDK {@code keytool}, and its PEM is the CA bundle the example trusts. The class is the
 * guide's own copy of the fixture of the plugin tests, which no test module of this repository shares.
 */
public final class LoopbackDist implements AutoCloseable {
    private static final char[] PASSWORD = "changeit".toCharArray();
    private static final String TAG = "v-docs";

    private final HttpsServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final Path caPem;
    private final Path archive;
    private final String archiveSha256;
    private final String version;
    private final String target;
    private final String filename;
    private final AtomicInteger manifestRequests = new AtomicInteger();
    private final AtomicInteger mirrorRequests = new AtomicInteger();

    private LoopbackDist(HttpsServer server, Path caPem, Path archive, String version, String target, String filename)
            throws IOException, GeneralSecurityException {
        this.server = server;
        this.caPem = caPem;
        this.archive = archive;
        this.archiveSha256 = sha256(archive);
        this.version = version;
        this.target = target;
        this.filename = filename;
    }

    /**
     * Starts the server.
     *
     * @param work an empty directory for the certificate and the archive
     * @param binary the {@code ocx} binary the archive holds
     * @param version the version the manifest lists
     * @return the running server
     */
    public static LoopbackDist start(Path work, Path binary, String version) {
        try {
            Files.createDirectories(work);
            Path store = work.resolve("server.p12");
            Path pem = work.resolve("ca.pem");
            keytool(work, "-genkeypair", "-alias", "loopback", "-keyalg", "RSA", "-keysize", "2048", "-dname",
                    "CN=localhost", "-ext", "san=dns:localhost,ip:127.0.0.1", "-validity", "2", "-storetype",
                    "PKCS12", "-keystore", store.toString(), "-storepass", new String(PASSWORD));
            keytool(work, "-exportcert", "-rfc", "-alias", "loopback", "-keystore", store.toString(), "-storepass",
                    new String(PASSWORD), "-file", pem.toString());
            boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
            String target = hostTarget();
            String filename = "ocx-" + target + (windows ? ".zip" : ".tar.gz");
            Path archive = work.resolve(filename);
            if (windows) {
                zip(binary, "ocx.exe", archive);
            } else {
                tarGz(binary, "ocx", archive);
            }
            HttpsServer server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setHttpsConfigurator(new HttpsConfigurator(context(store)));
            LoopbackDist dist = new LoopbackDist(server, pem, archive, version, target, filename);
            server.createContext("/dist.json", dist::manifest);
            server.createContext("/mirror/", dist::mirror);
            server.setExecutor(dist.executor);
            server.start();
            return dist;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot start the loopback dist server", e);
        }
    }

    /** Returns the URL of {@code dist.json}. */
    public String distUrl() {
        return "https://localhost:" + port() + "/dist.json";
    }

    /** Returns the mirror base URL. */
    public String mirrorUrl() {
        return "https://localhost:" + port() + "/mirror";
    }

    /** Returns the PEM file of the certificate, the CA bundle of the download. */
    public Path caPem() {
        return caPem;
    }

    /** Returns how many times {@code dist.json} was requested. */
    public int manifestRequests() {
        return manifestRequests.get();
    }

    /** Returns how many times the archive was requested below the mirror path. */
    public int mirrorRequests() {
        return mirrorRequests.get();
    }

    private int port() {
        return server.getAddress().getPort();
    }

    private void manifest(HttpExchange exchange) throws IOException {
        manifestRequests.incrementAndGet();
        String body = "{\"schema\":1,\"latest\":{\"version\":\"" + version + "\"},\"latest_next\":null,"
                + "\"releases\":[{\"version\":\"" + version + "\",\"target\":\"" + target + "\","
                + "\"url\":\"https://downloads.example.invalid/" + TAG + "/" + filename + "\","
                + "\"sha256\":\"" + archiveSha256 + "\",\"tag\":\"" + TAG + "\",\"filename\":\"" + filename + "\"}]}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void mirror(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestURI().getPath().equals("/mirror/" + TAG + "/" + filename)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        mirrorRequests.incrementAndGet();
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
        KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        factory.init(keys, PASSWORD);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(factory.getKeyManagers(), null, null);
        return context;
    }

    /** The manifest target of the host: the row the download looks for first, or its fallback on Windows. */
    private static String hostTarget() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String cpu = arch.equals("aarch64") || arch.equals("arm64") ? "aarch64" : "x86_64";
        if (os.startsWith("windows")) {
            return cpu + "-pc-windows-msvc";
        }
        if (os.startsWith("mac")) {
            return cpu + "-apple-darwin";
        }
        boolean musl = Files.exists(Path.of("/etc/alpine-release")) || Files.exists(Path.of("/lib/ld-musl-" + cpu + ".so.1"));
        return cpu + "-unknown-linux-" + (musl ? "musl" : "gnu");
    }

    /** Writes a {@code .tar.gz} with one regular file: a ustar header, the bytes, and the two empty end blocks. */
    private static void tarGz(Path binary, String member, Path out) throws IOException {
        long size = Files.size(binary);
        byte[] header = new byte[512];
        put(header, 0, member);
        put(header, 100, "0000755");
        put(header, 108, "0000000");
        put(header, 116, "0000000");
        put(header, 124, String.format("%011o", size));
        put(header, 136, "00000000000");
        header[156] = '0';
        put(header, 257, "ustar");
        put(header, 263, "00");
        for (int i = 148; i < 156; i++) {
            header[i] = ' ';
        }
        long sum = 0;
        for (byte b : header) {
            sum += b & 0xff;
        }
        put(header, 148, String.format("%06o", sum));
        header[154] = 0;
        header[155] = ' ';
        try (OutputStream file = Files.newOutputStream(out);
                GZIPOutputStream gzip = new GZIPOutputStream(file)) {
            gzip.write(header);
            Files.copy(binary, gzip);
            gzip.write(new byte[(int) ((512 - size % 512) % 512)]);
            gzip.write(new byte[1024]);
        }
    }

    private static void put(byte[] block, int at, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(bytes, 0, block, at, bytes.length);
    }

    private static void zip(Path binary, String member, Path out) throws IOException {
        try (OutputStream file = Files.newOutputStream(out);
                ZipOutputStream zip = new ZipOutputStream(file)) {
            zip.putNextEntry(new ZipEntry(member));
            Files.copy(binary, zip);
            zip.closeEntry();
        }
    }

    private static void keytool(Path work, String... arguments) throws IOException {
        List<String> command = new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
        command.addAll(List.of(arguments));
        Path log = work.resolve("command.log");
        Process process = new ProcessBuilder(command)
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
            throw new IOException(command + " exited " + process.exitValue() + ": " + Files.readString(log));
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
