package sh.ocx.sdk.provision;

import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;

/** The streaming fetch of design 9.3 and the transport retry of design 9.4. */
final class Fetch {
    /** The digest and the length of a downloaded file. */
    record Result(String sha256, long size) {}

    /** The waits between the attempts of the transport retry, replaceable so no test sleeps. */
    interface Waits {
        /**
         * Waits for the given time.
         *
         * @param delay how long
         * @throws InterruptedException when interrupted
         */
        void sleep(Duration delay) throws InterruptedException;
    }

    /** The deadlines of one transfer. */
    record Deadlines(Duration header, Duration stall, Duration total) {
        /** The deadlines of design 9.3: 30 s for the headers, 30 s without a byte, 15 minutes in all. */
        static Deadlines defaults() {
            return new Deadlines(
                    Duration.ofSeconds(30), Duration.ofSeconds(30), Duration.ofMinutes(15));
        }
    }

    private Fetch() {}

    /**
     * Fetches a small body into memory.
     *
     * @param transport the client
     * @param uri the https URL
     * @param cap the largest body in bytes
     * @return the body
     * @throws OcxProvisionException kinds {@code TOO_LARGE}, {@code HTTP}, {@code NETWORK}, {@code PROXY_AUTH}
     */
    static byte[] toBytes(Transport transport, URI uri, long cap) {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Streams a body to a file while it computes the sha256.
     *
     * @param transport the client
     * @param uri the https URL
     * @param target the file to create; a failed fetch deletes it
     * @param cap the largest body in bytes
     * @return the digest and the length
     * @throws OcxProvisionException kinds {@code TOO_LARGE}, {@code HTTP}, {@code NETWORK}, {@code PROXY_AUTH}
     */
    static Result toFile(Transport transport, URI uri, Path target, long cap) {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }
}
