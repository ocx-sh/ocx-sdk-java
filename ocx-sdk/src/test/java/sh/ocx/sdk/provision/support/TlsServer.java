package sh.ocx.sdk.provision.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An https server on {@code 127.0.0.1} with an ephemeral port, serving the certificate of {@link TestPki}. It counts
 * every request, in total and per path, and offers the handlers the download tests need.
 */
public final class TlsServer implements AutoCloseable {
    private final HttpsServer server;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final AtomicInteger total = new AtomicInteger();
    private final Map<String, AtomicInteger> perPath = new ConcurrentHashMap<>();

    private TlsServer(HttpsServer server) {
        this.server = server;
    }

    /**
     * Starts a server with no handler.
     *
     * @return the running server
     */
    public static TlsServer start() {
        try {
            HttpsServer https =
                    HttpsServer.create(
                            new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            https.setHttpsConfigurator(new HttpsConfigurator(TestPki.get().serverContext()));
            TlsServer server = new TlsServer(https);
            https.setExecutor(server.executor);
            https.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException("cannot start the https server", e);
        }
    }

    /**
     * Returns the port the server listens on.
     *
     * @return the port
     */
    public int port() {
        return server.getAddress().getPort();
    }

    /**
     * Returns an https URL of this server.
     *
     * @param path the path, starting with a slash
     * @return {@code https://localhost:<port><path>}
     */
    public String url(String path) {
        return "https://localhost:" + port() + path;
    }

    /**
     * Returns the number of requests of every path.
     *
     * @return the count
     */
    public int requestCount() {
        return total.get();
    }

    /**
     * Returns the number of requests of one path.
     *
     * @param path the path
     * @return the count
     */
    public int requestCount(String path) {
        AtomicInteger count = perPath.get(path);
        return count == null ? 0 : count.get();
    }

    /**
     * Serves a handler on a path; the request is counted before the handler runs.
     *
     * @param path the path
     * @param handler the handler
     * @return this server
     */
    public TlsServer handle(String path, HttpHandler handler) {
        server.createContext(
                path,
                exchange -> {
                    total.incrementAndGet();
                    perPath.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
                    try {
                        handler.handle(exchange);
                    } finally {
                        exchange.close();
                    }
                });
        return this;
    }

    /**
     * Serves a fixed body with status 200.
     *
     * @param path the path
     * @param body the bytes
     * @return this server
     */
    public TlsServer body(String path, byte[] body) {
        return handle(path, exchange -> send(exchange, 200, body));
    }

    /**
     * Answers with status 302 and a {@code Location} header.
     *
     * @param path the path
     * @param location the value of the header
     * @return this server
     */
    public TlsServer redirect(String path, String location) {
        return handle(
                path,
                exchange -> {
                    exchange.getResponseHeaders().add("Location", location);
                    exchange.sendResponseHeaders(302, -1);
                });
    }

    /**
     * Answers every request with one status and no body.
     *
     * @param path the path
     * @param status the status
     * @return this server
     */
    public TlsServer status(String path, int status) {
        return handle(path, exchange -> exchange.sendResponseHeaders(status, -1));
    }

    /**
     * Answers the n-th request with the n-th status; the last status repeats. A status of 200 carries the body.
     *
     * @param path the path
     * @param statuses the statuses in request order
     * @param body the body of a 200 answer
     * @return this server
     */
    public TlsServer sequence(String path, int[] statuses, byte[] body) {
        AtomicInteger next = new AtomicInteger();
        return handle(
                path,
                exchange -> {
                    int index = Math.min(next.getAndIncrement(), statuses.length - 1);
                    if (statuses[index] == 200) {
                        send(exchange, 200, body);
                    } else {
                        exchange.sendResponseHeaders(statuses[index], -1);
                    }
                });
    }

    /**
     * Serves a body in chunks with a pause after each chunk.
     *
     * @param path the path
     * @param body the bytes
     * @param chunk the chunk size in bytes
     * @param pauseMillis the pause after each chunk
     * @return this server
     */
    public TlsServer slow(String path, byte[] body, int chunk, long pauseMillis) {
        return handle(
                path,
                exchange -> {
                    exchange.sendResponseHeaders(200, body.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        for (int i = 0; i < body.length; i += chunk) {
                            out.write(body, i, Math.min(chunk, body.length - i));
                            out.flush();
                            pause(pauseMillis);
                        }
                    }
                });
    }

    /**
     * Sends the first part of a body and then holds the connection until the test releases it, so a stall is a state
     * the test controls and not a duration it waits for. The hold ends after 60 seconds as a hang guard.
     *
     * @param path the path
     * @param first the bytes sent at once
     * @param declaredLength the {@code Content-Length} the server promises
     * @param release the latch the test counts down to let the server close the connection
     * @return this server
     */
    public TlsServer stall(String path, byte[] first, long declaredLength, CountDownLatch release) {
        return handle(
                path,
                exchange -> {
                    exchange.sendResponseHeaders(200, declaredLength);
                    OutputStream out = exchange.getResponseBody();
                    out.write(first);
                    out.flush();
                    try {
                        release.await(60, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
    }

    /**
     * Promises more bytes than it sends and then drops the connection.
     *
     * @param path the path
     * @param body the bytes actually sent
     * @param declaredLength the {@code Content-Length} the server promises
     * @return this server
     */
    public TlsServer truncated(String path, byte[] body, long declaredLength) {
        return handle(
                path,
                exchange -> {
                    exchange.sendResponseHeaders(200, declaredLength);
                    OutputStream out = exchange.getResponseBody();
                    out.write(body);
                    out.flush();
                    // The caller closes the exchange with bytes owed, which drops the connection.
                });
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static void pause(long millis) throws IOException {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
