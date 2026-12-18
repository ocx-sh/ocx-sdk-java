package sh.ocx.sdk.provision;

import java.net.http.HttpClient;

/**
 * The https client of one download call (design 9.1): redirects off, HTTP/1.1, the trust roots, the proxy choice. One per
 * call, never static, and closed when the call ends.
 */
final class Transport implements AutoCloseable {
    private Transport() {}

    /**
     * Builds the client of a call with the real deadlines.
     *
     * @param resolved the resolved options
     * @param waits the waits of the transport retry
     * @return the transport
     * @throws OcxProvisionException kinds {@code CA_BUNDLE}, {@code PROXY}, {@code NOT_HTTPS}, {@code URL_CREDENTIALS}
     */
    static Transport create(Resolved resolved, Fetch.Waits waits) {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Builds the client of a call with chosen deadlines, for tests.
     *
     * @param resolved the resolved options
     * @param waits the waits of the transport retry
     * @param deadlines the header, stall and total deadlines
     * @return the transport
     */
    static Transport create(Resolved resolved, Fetch.Waits waits, Fetch.Deadlines deadlines) {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the client.
     *
     * @return the HTTP client
     */
    HttpClient client() {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the waits of the transport retry.
     *
     * @return the waits
     */
    Fetch.Waits waits() {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the deadlines of one transfer.
     *
     * @return the deadlines
     */
    Fetch.Deadlines deadlines() {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }

    /** Closes the client when the JDK offers a close, and ignores any failure. */
    @Override
    public void close() {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }
}
