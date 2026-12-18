package sh.ocx.sdk.provision;

import java.io.IOException;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.SocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/** The proxy of a download: JVM properties, then the snapshot variables with {@code NO_PROXY}, then the default (design 9.6). */
final class ProxyChoice {
    /**
     * The JVM properties this class reads or leaves to the JDK default selector (design 9.6 steps 1 and 3). The parity
     * test holds the knob table to these names.
     */
    static final List<String> JVM_PROPERTIES =
            List.of(
                    "https.proxyHost",
                    "https.proxyPort",
                    "http.nonProxyHosts",
                    "https.proxyUser",
                    "https.proxyPassword",
                    "java.net.useSystemProxies");

    private static final Pattern COMMA = Pattern.compile(",");

    private static final List<String> PROXY_VARIABLES =
            List.of("https_proxy", "HTTPS_PROXY", "all_proxy", "ALL_PROXY");

    private final ProxySelector selector;
    private final @Nullable Authenticator authenticator;

    private ProxyChoice(ProxySelector selector, @Nullable Authenticator authenticator) {
        this.selector = selector;
        this.authenticator = authenticator;
    }

    /**
     * Picks the proxy source.
     *
     * @param resolved the resolved options
     * @return the choice
     * @throws OcxProvisionException kind {@code PROXY} for an unusable variable or an {@code https} proxy URL
     */
    static ProxyChoice choose(Resolved resolved) {
        Map<String, String> properties = new HashMap<>();
        for (String name : JVM_PROPERTIES) {
            String value = System.getProperty(name);
            if (value != null) {
                properties.put(name, value);
            }
        }
        return choose(properties, resolved.environment());
    }

    /**
     * Picks the proxy source from explicit inputs; the system properties are never read here.
     *
     * @param properties the JVM properties of {@link #JVM_PROPERTIES} that are set
     * @param environment the snapshot of the variables
     * @return the choice
     * @throws OcxProvisionException kind {@code PROXY} for an unusable variable or an {@code https} proxy URL
     */
    static ProxyChoice choose(Map<String, String> properties, ProvisionEnvironment environment) {
        String host = properties.get("https.proxyHost");
        if (host != null && !host.isEmpty()) {
            String user = properties.get("https.proxyUser");
            String password = properties.get("https.proxyPassword");
            return new ProxyChoice(
                    ProxySelector.getDefault(),
                    user == null || user.isEmpty()
                            ? null
                            : proxyAuthenticator(user, password == null ? "" : password));
        }
        for (String name : PROXY_VARIABLES) {
            String value = environment.value(name);
            if (value != null) {
                return fromVariable(name, value, noProxy(environment));
            }
        }
        return new ProxyChoice(ProxySelector.getDefault(), null);
    }

    private static @Nullable String noProxy(ProvisionEnvironment environment) {
        String lower = environment.value("no_proxy");
        return lower != null ? lower : environment.value("NO_PROXY");
    }

    // A parse failure is thrown without its cause: the cause message echoes the whole value,
    // credentials included.
    private static ProxyChoice fromVariable(String name, String value, @Nullable String noProxy) {
        URI uri = parse(value);
        if (uri == null) {
            throw OcxProvisionException.proxy("the variable " + name + " is not a proxy URL");
        }
        String scheme = uri.getScheme();
        if (scheme != null && scheme.equalsIgnoreCase("https")) {
            throw OcxProvisionException.proxy(
                    "the variable "
                            + name
                            + " names an https proxy, but java.net.http cannot use TLS to a proxy; use an http:// proxy"
                            + " URL");
        }
        if (scheme == null || !scheme.equalsIgnoreCase("http")) {
            throw OcxProvisionException.proxy(
                    "the variable "
                            + name
                            + " must be an http:// proxy URL; no other scheme is supported");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw OcxProvisionException.proxy("the variable " + name + " is not a proxy URL");
        }
        int port = uri.getPort() < 0 ? 80 : uri.getPort();
        Authenticator authenticator = null;
        String userinfo = uri.getUserInfo();
        if (userinfo != null && !userinfo.isEmpty()) {
            int colon = userinfo.indexOf(':');
            String user = colon < 0 ? userinfo : userinfo.substring(0, colon);
            String password = colon < 0 ? "" : userinfo.substring(colon + 1);
            authenticator = proxyAuthenticator(user, password);
        }
        return new ProxyChoice(new BypassSelector(host, port, noProxy), authenticator);
    }

    private static @Nullable URI parse(String value) {
        try {
            return new URI(value);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static Authenticator proxyAuthenticator(String user, String password) {
        return new Authenticator() {
            @Override
            protected @Nullable PasswordAuthentication getPasswordAuthentication() {
                if (getRequestorType() != RequestorType.PROXY) {
                    return null;
                }
                return new PasswordAuthentication(user, password.toCharArray());
            }
        };
    }

    /**
     * Returns the selector the client uses.
     *
     * @return the selector
     */
    ProxySelector selector() {
        return selector;
    }

    /**
     * Returns the authenticator that answers proxy challenges only.
     *
     * @return the authenticator, or null when no credentials exist
     */
    @Nullable Authenticator authenticator() {
        return authenticator;
    }

    @Override
    public String toString() {
        return "ProxyChoice[" + (authenticator == null ? "no credentials" : "credentials") + "]";
    }

    /** One fixed proxy, bypassed for the hosts of {@code no_proxy}. */
    private static final class BypassSelector extends ProxySelector {
        private final Proxy proxy;
        private final List<String> bypass;

        BypassSelector(String host, int port, @Nullable String noProxy) {
            this.proxy = new Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(host, port));
            this.bypass = parse(noProxy);
        }

        private static List<String> parse(@Nullable String noProxy) {
            if (noProxy == null) {
                return List.of();
            }
            java.util.ArrayList<String> entries = new java.util.ArrayList<>();
            for (String raw : COMMA.splitAsStream(noProxy).toList()) {
                String entry = raw.trim().toLowerCase(Locale.ROOT);
                if (entry.isEmpty()) {
                    continue;
                }
                // A port after a single colon is ignored; a bare IPv6 literal has several colons
                // and stays whole.
                int close = entry.indexOf(']');
                if (entry.startsWith("[") && close > 0) {
                    entry = entry.substring(1, close);
                } else {
                    int colon = entry.lastIndexOf(':');
                    if (colon > 0 && entry.indexOf(':') == colon) {
                        entry = entry.substring(0, colon);
                    }
                }
                if (entry.startsWith("*.")) {
                    entry = entry.substring(1);
                }
                if (entry.startsWith(".")) {
                    entry = entry.substring(1);
                }
                if (!entry.isEmpty()) {
                    entries.add(entry);
                }
            }
            return List.copyOf(entries);
        }

        @Override
        public List<Proxy> select(URI uri) {
            String host = uri.getHost();
            if (host != null) {
                String lower = host.toLowerCase(Locale.ROOT);
                if (lower.startsWith("[") && lower.endsWith("]")) {
                    lower = lower.substring(1, lower.length() - 1);
                }
                for (String entry : bypass) {
                    if (entry.equals("*") || lower.equals(entry) || lower.endsWith("." + entry)) {
                        return List.of(Proxy.NO_PROXY);
                    }
                }
            }
            return List.of(proxy);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException failure) {
            // The failure reaches the caller through the client; there is no other proxy to fall
            // back on.
        }
    }
}
