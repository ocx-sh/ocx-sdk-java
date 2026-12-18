package sh.ocx.sdk.provision;

import java.io.Serializable;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.OcxException;

/**
 * One candidate discovery turned down. Serializable, for Gradle worker isolation. The path is stored as text, because
 * {@link Path} is not serializable.
 */
public final class Rejection implements Serializable {
    private static final long serialVersionUID = 1L;

    private final String path;
    private final String reason;
    private final @Nullable OcxException cause;

    Rejection(Path path, String reason, @Nullable OcxException cause) {
        this.path = path.toString();
        this.reason = reason;
        this.cause = cause;
    }

    /**
     * Builds the rejection a failed acceptance of a candidate stands for.
     *
     * @param path the candidate
     * @param failure the exception the acceptance threw
     * @return the rejection, with the generated cause when the failure carries one
     */
    static Rejection of(Path path, OcxProvisionException failure) {
        Throwable cause = failure.getCause();
        return new Rejection(
                path, failure.detail(), cause instanceof OcxException ocx ? ocx : null);
    }

    /**
     * Returns the candidate.
     *
     * @return the path of the binary
     */
    public Path getPath() {
        return Path.of(path);
    }

    /**
     * Returns the reason in prose for people. The SDK never reads it back.
     *
     * @return the reason
     */
    public String getReason() {
        return reason;
    }

    /**
     * Returns the handshake failure, when there was one.
     *
     * @return a generated exception, or null
     */
    public @Nullable OcxException getCause() {
        return cause;
    }

    @Override
    public String toString() {
        return path + ": " + reason;
    }
}
