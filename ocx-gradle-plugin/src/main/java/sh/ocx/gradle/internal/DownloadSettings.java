package sh.ocx.gradle.internal;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.ProviderFactory;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.provision.Channel;
import sh.ocx.sdk.provision.ProvisionOptions;
import sh.ocx.sdk.provision.Source;

/**
 * The seven {@code sh.ocx.download.*} Gradle properties, parsed. Each is the twin of an {@code OCX_INSTALL_*} variable
 * of the installer, so it has the same effect wherever the library reads that variable: the property wins, then the
 * variable of the Gradle daemon, then the default. A blank property is unset and never reaches a setter, because the
 * library counts an empty setter value as set.
 */
public final class DownloadSettings {
    private static final String PREFIX = "sh.ocx.download.";
    private static final String VERSION = PREFIX + "version";
    private static final String CHANNEL = PREFIX + "channel";
    private static final String MIN_VERSION = PREFIX + "minVersion";
    private static final String DIST_URL = PREFIX + "distUrl";
    private static final String MIRROR_URL = PREFIX + "mirrorUrl";
    private static final String CA_BUNDLE = PREFIX + "caBundle";
    private static final String FORCE = PREFIX + "force";
    private static final List<String> KNOWN =
            List.of(VERSION, CHANNEL, MIN_VERSION, DIST_URL, MIRROR_URL, CA_BUNDLE, FORCE);
    private static final String INSTALL_CA_BUNDLE = "OCX_INSTALL_CA_BUNDLE";
    private static final DownloadSettings NONE =
            new DownloadSettings(null, null, null, null, null, null, null);

    private final @Nullable String version;
    private final @Nullable Channel channel;
    private final @Nullable String minVersion;
    private final @Nullable String distUrl;
    private final @Nullable String mirrorUrl;
    private final @Nullable String caBundle;
    private final @Nullable Boolean force;

    private DownloadSettings(
            @Nullable String version,
            @Nullable Channel channel,
            @Nullable String minVersion,
            @Nullable String distUrl,
            @Nullable String mirrorUrl,
            @Nullable String caBundle,
            @Nullable Boolean force) {
        this.version = version;
        this.channel = channel;
        this.minVersion = minVersion;
        this.distUrl = distUrl;
        this.mirrorUrl = mirrorUrl;
        this.caBundle = caBundle;
        this.force = force;
    }

    /**
     * Returns settings with nothing set: every value comes from the variable or the default.
     *
     * @return the empty settings
     */
    public static DownloadSettings none() {
        return NONE;
    }

    /**
     * Sets a map parameter to the {@code sh.ocx.download.*} properties that are set. One provider reads them all, and
     * it is read here at once: Gradle records a property read at configuration time as an input of the configuration
     * cache, but not a provider that only a build service parameter holds, so a changed property would otherwise reuse
     * the stored entry with the old value. An unset property adds no entry. A provider per name would not do: a map
     * entry from an absent provider makes the whole map absent.
     *
     * @param target the map parameter, keyed by property name
     * @param providers the provider factory of the build
     */
    public static void collect(MapProperty<String, String> target, ProviderFactory providers) {
        target.set(providers.gradlePropertiesPrefixedBy(PREFIX).get());
    }

    /**
     * The outcome of {@link #parse}: the settings, or the reason the first bad value is refused. No exception carries
     * the reason, because an exception is serializable and a value source may return only types that compare by value.
     *
     * @param settings the settings; empty when a value is refused
     * @param problem why a value is refused, naming the property and the allowed values, or null when all are valid
     */
    public record Parsed(DownloadSettings settings, @Nullable String problem) {}

    /**
     * Parses the raw values of the properties. A key under the prefix that is not one of the seven, a
     * version that is a channel word, a channel that is unknown, a force value that is not true or false and
     * a CA bundle that is neither PEM text nor an absolute path are refused.
     *
     * @param raw the values by property name; a blank or missing value is unset
     * @return the settings, or the first problem
     */
    public static Parsed parse(Map<String, String> raw) {
        for (String key : raw.keySet()) {
            if (key.startsWith(PREFIX) && !KNOWN.contains(key)) {
                return refused(
                        "'"
                                + key
                                + "' is not a download property. The allowed names are "
                                + String.join(", ", KNOWN));
            }
        }
        String version = text(raw, VERSION);
        if ("latest".equals(version) || "latest-next".equals(version)) {
            return refused(
                    VERSION
                            + " must be an exact version, but it is '"
                            + version
                            + "'. Name a channel with "
                            + CHANNEL
                            + " instead.");
        }
        String minVersion = text(raw, MIN_VERSION);
        String distUrl = text(raw, DIST_URL);
        String mirrorUrl = text(raw, MIRROR_URL);
        String channelText = text(raw, CHANNEL);
        Channel channel = null;
        if (channelText != null) {
            channel = channel(channelText);
            if (channel == null) {
                return refused(
                        CHANNEL
                                + " must be one of "
                                + Stream.of(Channel.values())
                                        .map(c -> c.name().toLowerCase(Locale.ROOT))
                                        .collect(Collectors.joining(", "))
                                + ", but it is '"
                                + channelText
                                + "'");
            }
        }
        String caBundle = text(raw, CA_BUNDLE);
        if (caBundle != null && !isPemOrAbsolute(caBundle)) {
            return refused(
                    CA_BUNDLE
                            + " must be PEM text or an absolute path, but it is '"
                            + caBundle
                            + "'. The Gradle daemon's working directory is not the project's.");
        }
        String forceText = text(raw, FORCE);
        Boolean force = null;
        if (forceText != null) {
            force = bool(forceText);
            if (force == null) {
                return refused(FORCE + " must be true or false, but it is '" + forceText + "'");
            }
        }
        return new Parsed(
                new DownloadSettings(
                        version, channel, minVersion, distUrl, mirrorUrl, caBundle, force),
                null);
    }

    private static Parsed refused(String problem) {
        return new Parsed(NONE, problem);
    }

    private static @Nullable String text(Map<String, String> raw, String name) {
        String value = raw.get(name);
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static @Nullable Channel channel(String value) {
        for (Channel known : Channel.values()) {
            if (known.name().equalsIgnoreCase(value.strip())) {
                return known;
            }
        }
        return null;
    }

    private static @Nullable Boolean bool(String value) {
        if (value.strip().equalsIgnoreCase("true")) {
            return Boolean.TRUE;
        }
        return value.strip().equalsIgnoreCase("false") ? Boolean.FALSE : null;
    }

    private static boolean isPemOrAbsolute(String value) {
        if (value.contains("-----BEGIN")) {
            return true;
        }
        try {
            return Path.of(value).isAbsolute();
        } catch (InvalidPathException unusable) {
            return false;
        }
    }

    /**
     * Applies what a discovery reads: the exact version and the minimum version filter the candidates.
     *
     * @param options the options so far
     * @return the options with the version values that are set
     */
    public ProvisionOptions forDiscovery(ProvisionOptions options) {
        ProvisionOptions result = options;
        if (version != null) {
            result = result.withVersion(version);
        }
        if (minVersion != null) {
            result = result.withMinVersion(minVersion);
        }
        return result;
    }

    /**
     * Applies every value a download reads.
     *
     * @param options the options so far
     * @return the options with every value that is set
     */
    public ProvisionOptions forDownload(ProvisionOptions options) {
        ProvisionOptions result = forDiscovery(options);
        if (channel != null) {
            result = result.withChannel(channel);
        }
        if (distUrl != null) {
            result = result.withDistUrl(distUrl);
        }
        if (mirrorUrl != null) {
            result = result.withMirrorUrl(mirrorUrl);
        }
        if (caBundle != null) {
            result = result.withCaBundle(caBundle);
        }
        if (force != null) {
            result = result.withForce(force);
        }
        return result;
    }

    /**
     * Returns the value of {@code OCX_EXTRA_CA_CERTS} that a binary from the plugin cache needs, because the download
     * that put it there trusted a CA bundle. The library hands this to the client of a downloaded binary but not to
     * one it finds again later, so the plugin applies the same rule once, here: the bundle is the property, else
     * {@code OCX_INSTALL_CA_BUNDLE}, and a daemon value of {@code OCX_EXTRA_CA_CERTS} wins.
     *
     * @param source where the accepted binary came from
     * @param variable reads a variable of the environment the library reads, by name
     * @return the value, or null when no hand-off applies
     */
    public @Nullable String handoff(Source source, Function<String, @Nullable String> variable) {
        if (source != Source.CACHE) {
            return null;
        }
        String bundle = caBundle != null ? caBundle : nonEmpty(variable.apply(INSTALL_CA_BUNDLE));
        if (bundle == null
                || nonEmpty(variable.apply(PublicEnv.OCX_EXTRA_CA_CERTS.getName())) != null) {
            return null;
        }
        if (bundle.contains("-----BEGIN")) {
            return bundle;
        }
        Path path = Path.of(bundle);
        return path.isAbsolute()
                ? bundle
                : Path.of(System.getProperty("user.dir", "")).resolve(path).toString();
    }

    private static @Nullable String nonEmpty(@Nullable String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
