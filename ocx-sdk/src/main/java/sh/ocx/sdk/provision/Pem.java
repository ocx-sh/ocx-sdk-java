package sh.ocx.sdk.provision;

import javax.net.ssl.SSLContext;

/** The CA bundle of a download: a file path or inline PEM text that replaces the trust roots (design 9.2). */
final class Pem {
    private Pem() {}

    /**
     * Builds the TLS context that trusts exactly the certificates of the bundle.
     *
     * @param pathOrPem a file path read with a 4 MiB cap, or PEM text that contains {@code -----BEGIN}
     * @return the context
     * @throws OcxProvisionException kind {@code CA_BUNDLE} for an unreadable file, a bad block or zero certificates
     */
    static SSLContext context(String pathOrPem) {
        String pipeline = "P5";
        throw Provision.notImplemented(pipeline);
    }
}
