package sh.ocx.gradle.provision;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;

/**
 * A minimal HTTP proxy that tunnels {@code CONNECT} only, to the loopback address whatever host the request names. It records every tunnel target and every {@code
 * Proxy-Authorization} value. When it was started with credentials, it answers a {@code CONNECT} that does not carry
 * exactly these credentials with 407 and {@code Proxy-Authenticate: Basic}.
 */
final class ConnectProxy implements AutoCloseable {
    private final ServerSocket socket;
    private final @Nullable String expectedAuthorization;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<String> tunnels = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final AtomicInteger refusals = new AtomicInteger();
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();

    private ConnectProxy(ServerSocket socket, @Nullable String expectedAuthorization) {
        this.socket = socket;
        this.expectedAuthorization = expectedAuthorization;
    }

    /** Starts a proxy that tunnels every request. */
    static ConnectProxy start() {
        return start(null, null);
    }

    /** Starts a proxy that tunnels only requests with these Basic credentials. */
    static ConnectProxy startRequiring(String user, String password) {
        return start(user, password);
    }

    private static ConnectProxy start(@Nullable String user, @Nullable String password) {
        String expected =
                user == null
                        ? null
                        : "Basic "
                                + Base64.getEncoder()
                                        .encodeToString(
                                                (user + ":" + password)
                                                        .getBytes(StandardCharsets.UTF_8));
        try {
            ConnectProxy proxy =
                    new ConnectProxy(
                            new ServerSocket(0, 50, InetAddress.getLoopbackAddress()), expected);
            proxy.executor.execute(proxy::acceptLoop);
            return proxy;
        } catch (IOException e) {
            throw new IllegalStateException("cannot start the proxy", e);
        }
    }

    /** Returns the port the proxy listens on, on the loopback address. */
    int port() {
        return socket.getLocalPort();
    }

    /** Returns the {@code host:port} of every {@code CONNECT}, in order. */
    List<String> tunnels() {
        return List.copyOf(tunnels);
    }

    /** Returns the value of every {@code Proxy-Authorization} header, in order. */
    List<String> authorizations() {
        return List.copyOf(authorizations);
    }

    /** Returns how many requests were answered with 407. */
    int refusals() {
        return refusals.get();
    }

    private void acceptLoop() {
        while (!socket.isClosed()) {
            try {
                Socket client = socket.accept();
                open.add(client);
                executor.execute(() -> serve(client));
            } catch (IOException e) {
                return;
            }
        }
    }

    private void serve(Socket client) {
        try (client) {
            InputStream in = new BufferedInputStream(client.getInputStream());
            String requestLine = readLine(in);
            String target = null;
            if (requestLine != null && requestLine.startsWith("CONNECT ")) {
                target = requestLine.split(" ", -1)[1];
            }
            String authorization = null;
            for (String line = readLine(in); line != null && !line.isEmpty(); line = readLine(in)) {
                if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) {
                    authorization = line.substring(20).strip();
                    authorizations.add(authorization);
                }
            }
            if (target == null) {
                return;
            }
            tunnels.add(target);
            OutputStream out = client.getOutputStream();
            if (expectedAuthorization != null && !expectedAuthorization.equals(authorization)) {
                refusals.incrementAndGet();
                out.write(
                        String.join(
                                        "\r\n",
                                        "HTTP/1.1 407 Proxy Authentication Required",
                                        "Proxy-Authenticate: Basic realm=\"ocx-test\"",
                                        "Content-Length: 0",
                                        "Connection: close",
                                        "",
                                        "")
                                .getBytes(StandardCharsets.US_ASCII));
                out.flush();
                return;
            }
            int colon = target.lastIndexOf(':');
            // Every host name maps to the loopback address, as a resolver of a test network would.
            Socket upstream =
                    new Socket(
                            InetAddress.getLoopbackAddress(),
                            Integer.parseInt(target.substring(colon + 1)));
            open.add(upstream);
            try (upstream) {
                out.write(
                        "HTTP/1.1 200 Connection established\r\n\r\n"
                                .getBytes(StandardCharsets.US_ASCII));
                out.flush();
                executor.execute(() -> pipe(upstreamInput(upstream), client));
                pipe(in, upstream);
            }
        } catch (IOException e) {
            // The peer went away; a tunnel ends this way.
        } finally {
            open.remove(client);
        }
    }

    private static void pipe(InputStream in, Socket to) {
        byte[] buffer = new byte[8192];
        try {
            OutputStream out = to.getOutputStream();
            for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                out.write(buffer, 0, n);
                out.flush();
            }
            to.shutdownOutput();
        } catch (IOException e) {
            // The peer went away.
        }
    }

    private static InputStream upstreamInput(Socket upstream) {
        try {
            return upstream.getInputStream();
        } catch (IOException e) {
            return InputStream.nullInputStream();
        }
    }

    private static @Nullable String readLine(InputStream in) throws IOException {
        StringBuilder line = new StringBuilder();
        for (int c = in.read(); c >= 0; c = in.read()) {
            if (c == '\n') {
                int length = line.length();
                return length > 0 && line.charAt(length - 1) == '\r'
                        ? line.substring(0, length - 1)
                        : line.toString();
            }
            line.append((char) c);
        }
        return line.length() == 0 ? null : line.toString();
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException e) {
            // A listening socket that is already closed.
        }
        for (Socket s : open) {
            try {
                s.close();
            } catch (IOException e) {
                // Already closed.
            }
        }
        executor.shutdownNow();
    }
}
