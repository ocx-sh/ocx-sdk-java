package sh.ocx.sdk.provision;

import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The SDK cache {@code <root>/ocx-sdk/v1}, with the layout and the trust rules of design 8. The layout is Rust's, so one
 * entry serves both SDKs.
 */
final class Cache {
    private Cache() {}

    /**
     * Opens the cache for discovery: checks only, creates nothing.
     *
     * @param root the cache root
     * @param id the process identity
     * @return the cache, or null when the cache is untrusted or the identity unknown; it never throws for trust
     */
    static @Nullable Cache openForRead(Path root, CallerIdentity id) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Opens the cache for a download: creates {@code ocx-sdk} and {@code v1} owner-only when absent, and checks them.
     *
     * @param root the cache root
     * @param id the process identity
     * @return the cache
     * @throws OcxProvisionException kind {@code CACHE} for a refused directory or an unknown identity
     */
    static Cache openForWrite(Path root, CallerIdentity id) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Resolves the root of the cache: the caller's directory, else the per-OS default of design 8.1.
     *
     * @param resolved the resolved options
     * @return the root, or null when none can be resolved
     */
    static @Nullable Path defaultRoot(Resolved resolved) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Tells whether a version may name a directory: {@code [0-9A-Za-z][0-9A-Za-z.+-]*}.
     *
     * @param version the version text
     * @return true for a plain version
     */
    static boolean plainVersion(String version) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Lists the versions that hold a usable entry for the host target, newest first.
     *
     * @return the version directory names, sorted by core version descending, then by name descending
     */
    List<String> trustedVersions() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Builds {@code <v1>/<version>/<target>/}, the one place that joins a version to a path.
     *
     * @param version the version, whatever its source
     * @param target the cache directory target
     * @return the entry path
     * @throws OcxProvisionException kind {@code CACHE} when the version is not plain
     */
    Path entry(String version, String target) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Creates {@code <v1>/.tmp-<16 hex from SecureRandom>/} owner-only and cross-checks its owner.
     *
     * @return the staging directory
     * @throws OcxProvisionException kind {@code CACHE} ("the process identity could not be confirmed") on an owner the
     *     identity does not accept
     */
    Path newStaging() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Creates {@code <v1>/<version>/} owner-only, owned like the staging directory (design 6 step 15).
     *
     * @param version the version, which must be plain
     * @return the version directory
     * @throws OcxProvisionException kind {@code CACHE}
     */
    Path createVersionDir(String version) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Runs the trust checks again right before a binary below the cache runs or is returned.
     *
     * @throws OcxProvisionException kind {@code CACHE} when the cache changed
     */
    void recheck() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /** Removes {@code .tmp-*} and {@code .trash-*} children older than one hour; every error is ignored. */
    void sweep() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Moves an entry to {@code <version dir>/.trash-<token>} and deletes it best-effort, never following a link.
     *
     * @param entry the entry directory
     */
    void moveAside(Path entry) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }
}
