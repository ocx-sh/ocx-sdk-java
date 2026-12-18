package sh.ocx.sdk.provision;

import java.nio.file.Path;
import java.util.Map;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;

/**
 * What discovery and provision read besides the environment snapshot. Immutable; every setter returns a copy. Each value
 * resolves as the setter, then its variable in the snapshot, then the default; an empty variable is unset. {@code toString}
 * lists the names of the snapshot only and shows URLs without userinfo, query or fragment.
 */
public final class ProvisionOptions {
    private static final ProvisionOptions DEFAULTS =
            new ProvisionOptions(
                    null, null, null, null, null, null, null, null, null, null, null, null);

    private final @Nullable Path binary;
    private final @Nullable String version;
    private final @Nullable Channel channel;
    private final @Nullable String distUrl;
    private final @Nullable String mirrorUrl;
    private final @Nullable String caBundle;
    private final @Nullable String minVersion;
    private final @Nullable Path cacheDir;
    private final @Nullable Boolean force;
    private final @Nullable Map<String, String> environment;
    private final @Nullable String osName;
    private final @Nullable String osArch;

    private ProvisionOptions(
            @Nullable Path binary,
            @Nullable String version,
            @Nullable Channel channel,
            @Nullable String distUrl,
            @Nullable String mirrorUrl,
            @Nullable String caBundle,
            @Nullable String minVersion,
            @Nullable Path cacheDir,
            @Nullable Boolean force,
            @Nullable Map<String, String> environment,
            @Nullable String osName,
            @Nullable String osArch) {
        this.binary = binary;
        this.version = version;
        this.channel = channel;
        this.distUrl = distUrl;
        this.mirrorUrl = mirrorUrl;
        this.caBundle = caBundle;
        this.minVersion = minVersion;
        this.cacheDir = cacheDir;
        this.force = force;
        this.environment = environment;
        this.osName = osName;
        this.osArch = osArch;
    }

    /**
     * Returns options with nothing set: every value comes from the environment or its default.
     *
     * @return the default options
     */
    public static ProvisionOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Names a binary to use; it is decisive like {@code OCX_BINARY_PIN} and checked before it. No variable names it. A
     * relative path is made absolute against {@code user.dir} when the call runs, so a Gradle caller passes an absolute
     * path: a daemon's {@code user.dir} is not the project directory.
     *
     * @param binary the path of an {@code ocx} binary
     * @return new options
     */
    public ProvisionOptions withBinary(Path binary) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                mirrorUrl,
                caBundle,
                minVersion,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Names the exact version to accept and to download ({@code OCX_INSTALL_VERSION}). The texts {@code latest} and {@code
     * latest-next} name channels.
     *
     * @param version the version
     * @return new options
     */
    public ProvisionOptions withVersion(String version) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                mirrorUrl,
                caBundle,
                minVersion,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Downloads the newest row of a channel when no exact version is set. No variable names it.
     *
     * @param channel the channel
     * @return new options
     */
    public ProvisionOptions withChannel(Channel channel) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                mirrorUrl,
                caBundle,
                minVersion,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Sets the dist manifest URL ({@code OCX_INSTALL_DIST_URL}); the default is {@code https://setup.ocx.sh/dist.json}.
     *
     * @param url an https URL
     * @return new options
     */
    public ProvisionOptions withDistUrl(String url) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                url,
                mirrorUrl,
                caBundle,
                minVersion,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Names a mirror that serves archives as {@code <mirror>/<tag>/<filename>} ({@code OCX_INSTALL_MIRROR_URL}).
     *
     * @param url an https URL
     * @return new options
     */
    public ProvisionOptions withMirrorUrl(String url) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                url,
                caBundle,
                minVersion,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Names a PEM file path or inline PEM text that replaces the trust roots for downloads ({@code
     * OCX_INSTALL_CA_BUNDLE}).
     *
     * @param pathOrPem a file path, or PEM text that contains {@code -----BEGIN}
     * @return new options
     */
    public ProvisionOptions withCaBundle(String pathOrPem) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                mirrorUrl,
                pathOrPem,
                minVersion,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Sets the lowest acceptable core version {@code X.Y.Z}. No variable names it.
     *
     * @param version the minimum version
     * @return new options
     */
    public ProvisionOptions withMinVersion(String version) {
        return new ProvisionOptions(
                binary,
                this.version,
                channel,
                distUrl,
                mirrorUrl,
                caBundle,
                version,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Sets the cache root instead of the per-OS cache directory. No variable names it. A relative path is made absolute
     * against {@code user.dir} when the call runs, so a Gradle caller passes an absolute path.
     *
     * @param root the cache root
     * @return new options
     */
    public ProvisionOptions withCacheDir(Path root) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                mirrorUrl,
                caBundle,
                minVersion,
                root,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Installs a fresh binary even when an acceptable one exists ({@code OCX_INSTALL_FORCE}).
     *
     * @param force true to install a fresh binary
     * @return new options
     */
    public ProvisionOptions withForce(boolean force) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                mirrorUrl,
                caBundle,
                minVersion,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    /**
     * Sets the snapshot every variable is read from, instead of the process environment taken at call time. The map is
     * copied. On Windows a lookup in it ignores letter case.
     *
     * @param environment the variables
     * @return new options
     */
    public ProvisionOptions withEnvironment(Map<String, String> environment) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                mirrorUrl,
                caBundle,
                minVersion,
                cacheDir,
                force,
                Map.copyOf(environment),
                osName,
                osArch);
    }

    /** Names another platform than the running JVM's, so the unit tier can drive every OS decision on one host. */
    ProvisionOptions withPlatform(String osName, String osArch) {
        return new ProvisionOptions(
                binary,
                version,
                channel,
                distUrl,
                mirrorUrl,
                caBundle,
                minVersion,
                cacheDir,
                force,
                environment,
                osName,
                osArch);
    }

    @Nullable Path binary() {
        return binary;
    }

    @Nullable String version() {
        return version;
    }

    @Nullable Channel channel() {
        return channel;
    }

    @Nullable String distUrl() {
        return distUrl;
    }

    @Nullable String mirrorUrl() {
        return mirrorUrl;
    }

    @Nullable String caBundle() {
        return caBundle;
    }

    @Nullable String minVersion() {
        return minVersion;
    }

    @Nullable Path cacheDir() {
        return cacheDir;
    }

    @Nullable Boolean force() {
        return force;
    }

    @Nullable Map<String, String> environment() {
        return environment;
    }

    /** The platform name: the seam of {@link #withPlatform}, else the property {@code os.name}. */
    String osName() {
        return osName != null ? osName : System.getProperty("os.name", "");
    }

    /** The architecture name: the seam of {@link #withPlatform}, else the property {@code os.arch}. */
    String osArch() {
        return osArch != null ? osArch : System.getProperty("os.arch", "");
    }

    /**
     * Renders the options without a secret: the names of the snapshot, never its values, and URLs without userinfo, query
     * or fragment.
     *
     * @return the rendering
     */
    @Override
    public String toString() {
        StringBuilder text = new StringBuilder("ProvisionOptions{");
        append(text, "binary", binary);
        append(text, "version", version);
        append(text, "channel", channel);
        append(text, "distUrl", distUrl == null ? null : DisplayUrl.of(distUrl));
        append(text, "mirrorUrl", mirrorUrl == null ? null : DisplayUrl.of(mirrorUrl));
        append(text, "caBundle", caBundle == null ? null : "set");
        append(text, "minVersion", minVersion);
        append(text, "cacheDir", cacheDir);
        append(text, "force", force);
        append(
                text,
                "environment",
                environment == null ? null : new TreeSet<>(environment.keySet()));
        if (text.charAt(text.length() - 1) == ' ') {
            text.setLength(text.length() - 2);
        }
        return text.append('}').toString();
    }

    private static void append(StringBuilder text, String name, @Nullable Object value) {
        if (value != null) {
            text.append(name).append('=').append(value).append(", ");
        }
    }
}
