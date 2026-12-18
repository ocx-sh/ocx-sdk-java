package sh.ocx.sdk.provision;

import java.net.URI;
import org.jspecify.annotations.Nullable;

/** The dist manifest {@code dist.json}: schema 1, the channel pointers and the release rows (design 6 steps 7 and 8). */
final class Manifest {
    private Manifest() {}

    /**
     * Parses a manifest with the strict generated JSON reader.
     *
     * @param body the bytes of the manifest
     * @param source the URL the body came from, for messages
     * @return the manifest
     * @throws OcxProvisionException kind {@code MANIFEST} for a bad document or a schema other than 1
     */
    static Manifest parse(byte[] body, URI source) {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Picks the row to download.
     *
     * @param exactVersion the exact version, or null to follow the channel pointer
     * @param channel the channel, used when no exact version is given
     * @param targets the targets of the host
     * @return the row
     * @throws OcxProvisionException kinds {@code NO_RELEASE}, {@code MANIFEST}, {@code NOT_HTTPS}, {@code
     *     URL_CREDENTIALS}, {@code UNSUPPORTED_ARCHIVE}
     */
    Row pick(@Nullable String exactVersion, Channel channel, Targets targets) {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }
}
