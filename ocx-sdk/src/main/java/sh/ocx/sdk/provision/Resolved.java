package sh.ocx.sdk.provision;

import java.nio.file.Path;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The options after setter, variable and default have resolved. A value resolves as the setter, then its variable in the
 * snapshot, then the default; an empty variable is unset. Paths from {@code withBinary} and {@code withCacheDir} are made
 * absolute against {@code user.dir} when this object is built.
 */
final class Resolved {
    /** The default dist manifest. */
    static final String DEFAULT_DIST_URL = "https://setup.ocx.sh/dist.json";

    private static final Set<String> TRUTHY =
            Set.of("1", "true", "yes", "TRUE", "YES", "True", "Yes");

    private final ProvisionOptions options;
    private final ProvisionEnvironment environment;

    private Resolved(ProvisionOptions options, ProvisionEnvironment environment) {
        this.options = options;
        this.environment = environment;
    }

    /**
     * Resolves the options against a fresh snapshot of the environment.
     *
     * @param options the options a caller built
     * @return the resolved options
     */
    static Resolved of(ProvisionOptions options) {
        return new Resolved(options, ProvisionEnvironment.snapshot(options));
    }

    /**
     * Returns the options this object resolved, for the platform seam.
     *
     * @return the options
     */
    ProvisionOptions options() {
        return options;
    }

    /**
     * Returns the snapshot every variable was read from.
     *
     * @return the snapshot
     */
    ProvisionEnvironment environment() {
        return environment;
    }

    /**
     * Returns the explicit binary, absolute.
     *
     * @return the path, or null when none was set
     */
    @Nullable Path binary() {
        return absolute(options.binary());
    }

    /**
     * Returns the text of {@code OCX_BINARY_PIN}.
     *
     * @return the text as the variable holds it, or null when it is unset or empty
     */
    @Nullable String pin() {
        return environment.value("OCX_BINARY_PIN");
    }

    /**
     * Returns the wanted exact version, which may be one of the channel sentinels.
     *
     * @return the setter, else {@code OCX_INSTALL_VERSION}, or null
     */
    @Nullable String version() {
        String setter = options.version();
        return setter != null ? setter : environment.value("OCX_INSTALL_VERSION");
    }

    /**
     * Returns the wanted channel, for a download with no exact version.
     *
     * @return the channel, or null when none was set
     */
    @Nullable Channel channel() {
        return options.channel();
    }

    /**
     * Returns the dist manifest URL.
     *
     * @return the setter, else {@code OCX_INSTALL_DIST_URL}, else the default
     */
    String distUrl() {
        String setter = options.distUrl();
        if (setter != null) {
            return setter;
        }
        String variable = environment.value("OCX_INSTALL_DIST_URL");
        return variable != null ? variable : DEFAULT_DIST_URL;
    }

    /**
     * Returns the mirror URL.
     *
     * @return the setter, else {@code OCX_INSTALL_MIRROR_URL}, or null
     */
    @Nullable String mirrorUrl() {
        String setter = options.mirrorUrl();
        return setter != null ? setter : environment.value("OCX_INSTALL_MIRROR_URL");
    }

    /**
     * Returns the CA bundle as supplied: a file path or inline PEM text.
     *
     * @return the setter, else {@code OCX_INSTALL_CA_BUNDLE}, or null
     */
    @Nullable String caBundle() {
        String setter = options.caBundle();
        return setter != null ? setter : environment.value("OCX_INSTALL_CA_BUNDLE");
    }

    /**
     * Returns the lowest acceptable core version.
     *
     * @return the minimum, or null
     */
    @Nullable String minVersion() {
        return options.minVersion();
    }

    /**
     * Returns the cache root a caller named, absolute.
     *
     * @return the root, or null when none was set
     */
    @Nullable Path cacheDir() {
        return absolute(options.cacheDir());
    }

    /**
     * Tells whether a fresh install is forced.
     *
     * @return the setter, else true for one of the values {@code 1 true yes TRUE YES True Yes} of {@code
     *     OCX_INSTALL_FORCE}, else false
     */
    boolean force() {
        Boolean setter = options.force();
        if (setter != null) {
            return setter;
        }
        String variable = environment.get("OCX_INSTALL_FORCE");
        return variable != null && TRUTHY.contains(variable);
    }

    /**
     * Returns the value a client carries as {@code OCX_EXTRA_CA_CERTS} after a download that trusted a bundle.
     *
     * @return the bundle as supplied, a path made absolute, or null when no bundle was used or the snapshot names the
     *     variable itself
     */
    @Nullable String caHandoff() {
        String bundle = caBundle();
        if (bundle == null || environment.value("OCX_EXTRA_CA_CERTS") != null) {
            return null;
        }
        if (bundle.contains("-----BEGIN")) {
            return bundle;
        }
        Path absolute = absolute(Path.of(bundle));
        return absolute == null ? null : absolute.toString();
    }

    private static @Nullable Path absolute(@Nullable Path path) {
        if (path == null || path.isAbsolute()) {
            return path;
        }
        return Path.of(System.getProperty("user.dir", "")).resolve(path);
    }
}
