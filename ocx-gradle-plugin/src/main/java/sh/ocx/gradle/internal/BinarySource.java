package sh.ocx.gradle.internal;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;
import sh.ocx.sdk.provision.Source;

/** Finds the {@code ocx} binary: {@code sh.ocx.binary}, then {@code OCX_BINARY_PIN}, then {@code PATH}, then the cache. */
public final class BinarySource {
    private static final String PIN = "OCX_BINARY_PIN";

    private BinarySource() {}

    /**
     * Adopts a binary that already exists. It uses no network, hashes nothing and needs no service, so a value source
     * can call it. The library reads {@code PATH} and its other knobs from the process environment.
     *
     * @param explicitPath the value of {@code sh.ocx.binary}, or null
     * @param pinEnv the value of {@code OCX_BINARY_PIN}, or null; a value here replaces the process environment for
     *     the call, which is enough because a pin is decisive and nothing else of the environment is read
     * @param cacheDir the cache directory an earlier {@code ocxProvision} filled, or null
     * @return the binary that passed the acceptance checks
     * @throws IllegalArgumentException when {@code explicitPath} is not absolute
     * @throws sh.ocx.sdk.provision.OcxProvisionException when the explicit binary or the pin is unusable, or when no
     *     candidate is acceptable
     */
    public static Found adopt(
            @Nullable String explicitPath, @Nullable String pinEnv, @Nullable Path cacheDir) {
        return adopt(explicitPath, pinEnv, cacheDir, null);
    }

    /**
     * Adopts a binary as {@link #adopt(String, String, Path)} does, reading the library knobs from a given snapshot.
     * The tests use it to fix {@code PATH}; the plugin passes null.
     *
     * @param explicitPath the value of {@code sh.ocx.binary}, or null
     * @param pinEnv the value of {@code OCX_BINARY_PIN}, or null; it replaces the pin of the snapshot
     * @param cacheDir the cache directory an earlier {@code ocxProvision} filled, or null
     * @param environment the variables the library reads, or null for the process environment
     * @return the binary that passed the acceptance checks
     */
    public static Found adopt(
            @Nullable String explicitPath,
            @Nullable String pinEnv,
            @Nullable Path cacheDir,
            @Nullable Map<String, String> environment) {
        return adopt(explicitPath, pinEnv, cacheDir, environment, DownloadSettings.none());
    }

    /**
     * Adopts a binary as {@link #adopt(String, String, Path, Map)} does, and lets the {@code sh.ocx.download.version}
     * and {@code sh.ocx.download.minVersion} properties filter the candidates, as {@code OCX_INSTALL_VERSION} does.
     *
     * @param explicitPath the value of {@code sh.ocx.binary}, or null
     * @param pinEnv the value of {@code OCX_BINARY_PIN}, or null; it replaces the pin of the snapshot
     * @param cacheDir the cache directory an earlier {@code ocxProvision} filled, or null
     * @param environment the variables the library reads, or null for the process environment
     * @param settings the download properties
     * @return the binary that passed the acceptance checks
     */
    public static Found adopt(
            @Nullable String explicitPath,
            @Nullable String pinEnv,
            @Nullable Path cacheDir,
            @Nullable Map<String, String> environment,
            DownloadSettings settings) {
        ProvisionOptions options = settings.forDiscovery(ProvisionOptions.defaults());
        if (explicitPath != null && !explicitPath.isBlank()) {
            Path explicit = Path.of(explicitPath);
            if (!explicit.isAbsolute()) {
                throw new IllegalArgumentException(
                        "sh.ocx.binary must be an absolute path, but it is '" + explicitPath + "'");
            }
            options = options.withBinary(explicit);
        }
        if (cacheDir != null) {
            options = options.withCacheDir(cacheDir);
        }
        Map<String, String> snapshot = snapshot(pinEnv, environment);
        if (snapshot != null) {
            options = options.withEnvironment(snapshot);
        }
        return Provision.discover(options);
    }

    private static @Nullable Map<String, String> snapshot(
            @Nullable String pinEnv, @Nullable Map<String, String> environment) {
        String pin = pinEnv == null || pinEnv.isEmpty() ? null : pinEnv;
        if (environment == null && pin == null) {
            return null;
        }
        Map<String, String> copy = new HashMap<>();
        if (environment != null) {
            copy.putAll(environment);
            copy.remove(PIN);
        }
        if (pin != null) {
            copy.put(PIN, pin);
        }
        return copy;
    }

    /**
     * Returns the client of an accepted binary, with its handshake settled. The acceptance ran the handshake, and the
     * client keeps the answer, so this spawns nothing.
     *
     * @param found the binary
     * @return the client
     */
    public static Ocx clientFor(Found found) {
        return clientFor(found, DownloadSettings.none(), name -> null);
    }

    /**
     * Returns the client of an accepted binary as {@link #clientFor(Found)} does. A binary from the plugin cache gets
     * the CA bundle configured for this build ({@code sh.ocx.download.caBundle}, else {@code OCX_INSTALL_CA_BUNDLE}) as
     * {@code OCX_EXTRA_CA_CERTS}, unless the environment names that variable. A session value applied later wins over it.
     *
     * @param found the binary
     * @param settings the download properties
     * @param variable reads a variable of the environment the library reads, by name
     * @return the client
     */
    public static Ocx clientFor(
            Found found, DownloadSettings settings, Function<String, @Nullable String> variable) {
        Ocx client = found.toOcx();
        String handoff = settings.handoff(found.getSource(), variable);
        if (handoff != null) {
            client = client.withEnv(PublicEnv.OCX_EXTRA_CA_CERTS.getName(), handoff);
        }
        client.handshake();
        return client;
    }

    /**
     * Names a source for a message or a log line, by the knob that chose it.
     *
     * @param source the source the library reported
     * @return the text
     */
    public static String describe(Source source) {
        return switch (source) {
            case EXPLICIT -> "sh.ocx.binary";
            case PIN -> PIN;
            case PATH -> "PATH";
            case CACHE -> "the ocx cache";
            case DOWNLOAD -> "the ocx download";
        };
    }
}
