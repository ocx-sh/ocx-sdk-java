package sh.ocx.sdk.provision;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.time.Duration;
import javax.net.ssl.SSLContext;
import org.jspecify.annotations.Nullable;

/**
 * The https client of one download call (design 9.1): redirects off, HTTP/1.1, the trust roots, the proxy choice. One per
 * call, never static, and closed when the call ends.
 */
final class Transport implements AutoCloseable {
    private static final Duration CONNECT = Duration.ofSeconds(30);

    private final HttpClient client;
    private final Fetch.Waits waits;
    private final Fetch.Deadlines deadlines;

    private Transport(HttpClient client, Fetch.Waits waits, Fetch.Deadlines deadlines) {
        this.client = client;
        this.waits = waits;
        this.deadlines = deadlines;
    }

    /**
     * Builds the client of a call with the real deadlines.
     *
     * @param resolved the resolved options
     * @param waits the waits of the transport retry
     * @return the transport
     * @throws OcxProvisionException kinds {@code CA_BUNDLE}, {@code PROXY}, {@code NOT_HTTPS}, {@code URL_CREDENTIALS}
     */
    static Transport create(Resolved resolved, Fetch.Waits waits) {
        return create(resolved, waits, Fetch.Deadlines.defaults());
    }

    /**
     * Builds the client of a call with chosen deadlines, for tests.
     *
     * @param resolved the resolved options
     * @param waits the waits of the transport retry
     * @param deadlines the header, stall and total deadlines
     * @return the transport
     */
    static Transport create(Resolved resolved, Fetch.Waits waits, Fetch.Deadlines deadlines) {
        requireHttps(resolved.distUrl());
        String mirror = resolved.mirrorUrl();
        if (mirror != null) {
            requireHttps(mirror);
        }
        ProxyChoice proxy = ProxyChoice.choose(resolved);
        String bundle = resolved.caBundle();
        HttpClient.Builder builder =
                HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .version(HttpClient.Version.HTTP_1_1)
                        .connectTimeout(CONNECT)
                        .proxy(proxy.selector());
        if (proxy.authenticator() != null) {
            builder.authenticator(proxy.authenticator());
        }
        if (bundle != null) {
            SSLContext context = Pem.context(bundle);
            builder.sslContext(context);
        }
        return new Transport(builder.build(), waits, deadlines);
    }

    /**
     * Checks that a URL is https and carries no userinfo.
     *
     * @param url the URL as given
     * @throws OcxProvisionException kinds {@code NOT_HTTPS}, {@code URL_CREDENTIALS}
     */
    static void requireHttps(String url) {
        URI uri = parse(url);
        String scheme = uri == null ? null : uri.getScheme();
        if (uri == null
                || scheme == null
                || !scheme.equalsIgnoreCase("https")
                || uri.getHost() == null) {
            throw OcxProvisionException.notHttps(url);
        }
        if (uri.getRawUserInfo() != null) {
            throw OcxProvisionException.urlCredentials(url);
        }
    }

    // No cause is kept for a bad URL: the message of the parse error quotes the URL with its
    // secrets.
    private static @Nullable URI parse(String url) {
        try {
            return new URI(url);
        } catch (URISyntaxException ignored) {
            return null;
        }
    }

    /**
     * Returns the client.
     *
     * @return the HTTP client
     */
    HttpClient client() {
        return client;
    }

    /**
     * Returns the waits of the transport retry.
     *
     * @return the waits
     */
    Fetch.Waits waits() {
        return waits;
    }

    /**
     * Returns the deadlines of one transfer.
     *
     * @return the deadlines
     */
    Fetch.Deadlines deadlines() {
        return deadlines;
    }

    /** Closes the client when the JDK offers a close, and ignores any failure. */
    @Override
    public void close() {
        // HttpClient is AutoCloseable from release 21 only, so the check goes through the class.
        if (AutoCloseable.class.isInstance(client)) {
            try {
                ((AutoCloseable) client).close();
            } catch (Exception e) {
                // A client that cannot close is left to the garbage collector; only the interrupt
                // is kept.
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}
