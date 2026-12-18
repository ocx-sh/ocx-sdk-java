package sh.ocx.sdk.provision;

import java.net.Authenticator;
import java.net.ProxySelector;
import java.util.List;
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

    private ProxyChoice() {}

    /**
     * Picks the proxy source.
     *
     * @param resolved the resolved options
     * @return the choice
     * @throws OcxProvisionException kind {@code PROXY} for an unusable variable or an {@code https} proxy URL
     */
    static ProxyChoice choose(Resolved resolved) {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the selector the client uses.
     *
     * @return the selector
     */
    ProxySelector selector() {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the authenticator that answers proxy challenges only.
     *
     * @return the authenticator, or null when no credentials exist
     */
    @Nullable Authenticator authenticator() {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }
}
