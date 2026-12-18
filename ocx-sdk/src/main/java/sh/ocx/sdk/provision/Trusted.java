package sh.ocx.sdk.provision;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/** The trust checks of one cache directory and the record of {@code <root>/ocx-sdk} that {@link #recheck()} compares. */
final class Trusted {
    /** The kind of directory a check applies to. */
    enum Level {
        /** The cache root, which only needs to be safe from takeover. */
        ROOT,
        /** {@code ocx-sdk} and every directory below it, which the caller must own. */
        OWNED
    }

    private Trusted() {}

    /**
     * Checks one directory against the rules of design 8.3.
     *
     * @param directory the directory
     * @param id the process identity
     * @param level which rules apply
     * @return the problem text, or null when the directory is trusted
     */
    static @Nullable String problem(Path directory, CallerIdentity id, Level level) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Records the identity of a trusted {@code ocx-sdk} directory.
     *
     * @param ocxSdk the directory
     * @param id the process identity
     * @return the record
     */
    static Trusted record(Path ocxSdk, CallerIdentity id) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Runs the checks again right before a binary below the directory runs or is returned, and compares the file key.
     *
     * @throws OcxProvisionException kind {@code CACHE} when the directory changed
     */
    void recheck() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }
}
