package sh.ocx.sdk.provision.support;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A minimal HTTP proxy that understands {@code CONNECT} only. It records the tunnel targets and the
 * {@code Proxy-Authorization} headers it saw, and in the demanding mode it answers every request with status 407 and
 * {@code Proxy-Authenticate: Basic realm="x"}.
 */
public final class ConnectProxy implements AutoCloseable {
    private final ServerSocket socket;
    private final boolean demandBasic;
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<String> tunnels = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final AtomicInteger refusals = new AtomicInteger();
    private final Set<Socket> open = ConcurrentHashMap.newKeySet();

    private ConnectProxy(ServerSocket socket, boolean demandBasic) {
        this.socket = socket;
        this.demandBasic = demandBasic;
    }

    /**
     * Starts a proxy that tunnels.
     *
     * @return the running proxy
     */
    public static ConnectProxy start() {
        return start(false);
    }

    /**
     * Starts a proxy that answers every {@code CONNECT} with 407.
     *
     * @return the running proxy
     */
    public static ConnectProxy startDemandingBasic() {
        return start(true);
    }

    private static ConnectProxy start(boolean demandBasic) {
        try {
            ConnectProxy proxy =
                    new ConnectProxy(
                            new ServerSocket(0, 50, InetAddress.getLoopbackAddress()), demandBasic);
            proxy.executor.execute(proxy::acceptLoop);
            return proxy;
        } catch (IOException e) {
            throw new IllegalStateException("cannot start the proxy", e);
        }
    }

    /**
     * Returns the address clients connect to.
     *
     * @return the loopback address and the port
     */
    public InetSocketAddress address() {
        return new InetSocketAddress(InetAddress.getLoopbackAddress(), socket.getLocalPort());
    }

    /**
     * Returns the {@code host:port} of every {@code CONNECT} request, in order.
     *
     * @return a snapshot
     */
    public List<String> tunnels() {
        return List.copyOf(tunnels);
    }

    /**
     * Returns the value of every {@code Proxy-Authorization} header, in order.
     *
     * @return a snapshot
     */
    public List<String> authorizations() {
        return List.copyOf(authorizations);
    }

    /**
     * Returns how many requests were answered with 407.
     *
     * @return the count
     */
    public int refusals() {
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
                tunnels.add(target);
            }
            for (String line = readLine(in); line != null && !line.isEmpty(); line = readLine(in)) {
                if (line.regionMatches(true, 0, "Proxy-Authorization:", 0, 20)) {
                    authorizations.add(line.substring(20).strip());
                }
            }
            OutputStream out = client.getOutputStream();
            if (target == null) {
                return;
            }
            if (demandBasic) {
                refusals.incrementAndGet();
                String refusal =
                        String.join(
                                "\r\n",
                                "HTTP/1.1 407 Proxy Authentication Required",
                                "Proxy-Authenticate: Basic realm=\"x\"",
                                "Content-Length: 0",
                                "Connection: close",
                                "",
                                "");
                out.write(refusal.getBytes(StandardCharsets.US_ASCII));
                out.flush();
                return;
            }
            int colon = target.lastIndexOf(':');
            Socket upstream =
                    new Socket(
                            target.substring(0, colon),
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

    private static String readLine(InputStream in) throws IOException {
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
            // Closing a listening socket that is already closed.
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
