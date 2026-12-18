package sh.ocx.gradle.internal;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.provision.Found;

/** Finds the {@code ocx} binary: {@code sh.ocx.binary}, then {@code OCX_BINARY_PIN}, then {@code PATH}, then the cache. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class BinarySource {
    private BinarySource() {}

    /**
     * Adopts a binary that already exists. It uses no network, hashes nothing and needs no service, so a value source
     * can call it. It reads {@code PATH} itself through the library.
     *
     * @param explicitPath the value of {@code sh.ocx.binary}, or null
     * @param pinEnv the value of {@code OCX_BINARY_PIN}, or null
     * @param cacheDir the cache directory an earlier {@code ocxProvision} filled, or null
     * @return the binary that passed the acceptance checks
     */
    public static Found adopt(
            @Nullable String explicitPath, @Nullable String pinEnv, @Nullable Path cacheDir) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Returns the client of an accepted binary.
     *
     * @param found the binary
     * @return the client
     */
    public static Ocx clientFor(Found found) {
        throw new UnsupportedOperationException("not implemented: P2");
    }
}
