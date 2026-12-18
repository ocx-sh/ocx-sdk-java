package sh.ocx.sdk.provision;

import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Why provision could not provide an {@code ocx} binary. Unchecked and serializable; it has no public constructor.
 *
 * <p>The message is built from the typed fields and names the next action; nothing in the SDK reads it. Branch on {@link
 * #getKind()}. Every URL in a message, a field or a cause appears without userinfo, query and fragment.
 */
public final class OcxProvisionException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /**
     * The reason provision failed. A {@code switch} over it keeps a default branch: a later release may add a kind.
     */
    public enum Kind {
        /** No candidate was acceptable. */
        NOT_FOUND,
        /** The explicit binary or the pin is unusable. */
        PIN_REJECTED,
        /** A binary was refused after it ran: contract, version or platform. */
        INCOMPATIBLE,
        /** A URL, redirect or manifest row is not https. */
        NOT_HTTPS,
        /** A URL carries userinfo. */
        URL_CREDENTIALS,
        /** The network failed. */
        NETWORK,
        /** The proxy setting is unusable. */
        PROXY,
        /** The proxy demands authentication the JDK does not offer. */
        PROXY_AUTH,
        /** The CA bundle is unusable. */
        CA_BUNDLE,
        /** The server answered with an error status. */
        HTTP,
        /** The dist manifest is malformed. */
        MANIFEST,
        /** The manifest holds no release for the version and platform. */
        NO_RELEASE,
        /** A digest differs from the one the manifest names. */
        CHECKSUM_MISMATCH,
        /** A size cap was hit. */
        TOO_LARGE,
        /** The platform has no release target. */
        UNSUPPORTED_PLATFORM,
        /** The archive format is not tar.gz or zip. */
        UNSUPPORTED_ARCHIVE,
        /** The archive is malformed or holds no single {@code ocx} member. */
        ARCHIVE,
        /** The cache directory is untrusted, unusable or changed under the call. */
        CACHE,
        /** Another file system failure. */
        IO
    }

    private final Kind kind;
    private final String detail;
    private final @Nullable String path;
    private final @Nullable String url;
    private final int status;
    private final List<Rejection> rejected;

    private OcxProvisionException(
            Kind kind,
            String detail,
            @Nullable Path path,
            @Nullable String url,
            int status,
            List<Rejection> rejected,
            @Nullable Throwable cause) {
        super(detail + ". " + action(kind), cause);
        this.kind = kind;
        this.detail = detail;
        this.path = path == null ? null : path.toString();
        this.url = url == null ? null : DisplayUrl.of(url);
        this.status = status;
        this.rejected = List.copyOf(rejected);
    }

    /**
     * Returns the reason.
     *
     * @return the kind
     */
    public Kind getKind() {
        return kind;
    }

    /**
     * Returns the binary, cache path or file concerned.
     *
     * @return the path, or null when none is
     */
    public @Nullable Path getPath() {
        return path == null ? null : Path.of(path);
    }

    /**
     * Returns the URL concerned in display form.
     *
     * @return the URL without userinfo, query or fragment, or null when none is
     */
    public @Nullable String getUrl() {
        return url;
    }

    /**
     * Returns the HTTP status for the kinds {@code HTTP} and {@code PROXY_AUTH}.
     *
     * @return the status, else 0
     */
    public int getStatus() {
        return status;
    }

    /**
     * Returns every candidate discovery turned down.
     *
     * @return the rejections for {@code NOT_FOUND}, else an empty list
     */
    public List<Rejection> getRejected() {
        return rejected;
    }

    /** The reason text the message was built from, apart from the next action. */
    String detail() {
        return detail;
    }

    private static String action(Kind kind) {
        return switch (kind) {
            case NOT_FOUND ->
                    "Install ocx, name a binary with ProvisionOptions.withBinary or OCX_BINARY_PIN, or call Provision.download";
            case PIN_REJECTED -> "Name an acceptable ocx binary, or remove the setting";
            case INCOMPATIBLE -> "Use an ocx release this SDK supports";
            case NOT_HTTPS -> "Use an https URL";
            case URL_CREDENTIALS -> "Remove the user name and password from the URL";
            case NETWORK -> "Check the connection, the proxy and the trust roots, then retry";
            case PROXY -> "Fix the proxy setting";
            case PROXY_AUTH ->
                    "The proxy demands Basic authentication, which the JDK disables for tunnels; start the JVM with"
                            + " -Djdk.http.auth.tunneling.disabledSchemes= (for a Gradle build, in org.gradle.jvmargs, not"
                            + " a systemProp line)";
            case CA_BUNDLE -> "Name a PEM file or PEM text with at least one certificate";
            case HTTP -> "Check the URL and the server";
            case MANIFEST -> "Check the dist URL; the manifest is not one this SDK reads";
            case NO_RELEASE -> "Name a version that has a release for this platform";
            case CHECKSUM_MISMATCH -> "The download is not what the manifest names; do not use it";
            case TOO_LARGE -> "The input is larger than the SDK accepts; do not use it";
            case UNSUPPORTED_PLATFORM -> "Name a binary with OCX_BINARY_PIN";
            case UNSUPPORTED_ARCHIVE -> "The release uses an archive format this SDK does not read";
            case ARCHIVE -> "The archive is not a release archive; do not use it";
            case CACHE -> "Name a private cache directory with ProvisionOptions.withCacheDir";
            case IO -> "Check the file system and the permissions";
        };
    }

    static OcxProvisionException notFound(List<Rejection> rejected) {
        StringBuilder text = new StringBuilder("no acceptable ocx binary was found");
        for (Rejection rejection : rejected) {
            text.append("; ").append(rejection);
        }
        return new OcxProvisionException(
                Kind.NOT_FOUND, text.toString(), null, null, 0, rejected, null);
    }

    static OcxProvisionException pinRejected(Path path, String reason, @Nullable Throwable cause) {
        return new OcxProvisionException(
                Kind.PIN_REJECTED,
                path + " is rejected: " + reason,
                path,
                null,
                0,
                List.of(),
                cause);
    }

    static OcxProvisionException incompatible(Path path, String reason, @Nullable Throwable cause) {
        return new OcxProvisionException(
                Kind.INCOMPATIBLE,
                path + " is incompatible: " + reason,
                path,
                null,
                0,
                List.of(),
                cause);
    }

    static OcxProvisionException notHttps(String url) {
        return new OcxProvisionException(
                Kind.NOT_HTTPS,
                DisplayUrl.of(url) + " is not an https URL",
                null,
                url,
                0,
                List.of(),
                null);
    }

    static OcxProvisionException urlCredentials(String url) {
        return new OcxProvisionException(
                Kind.URL_CREDENTIALS,
                DisplayUrl.of(url) + " carries a user name or a password",
                null,
                url,
                0,
                List.of(),
                null);
    }

    static OcxProvisionException network(String url, String reason, @Nullable Throwable cause) {
        return new OcxProvisionException(
                Kind.NETWORK,
                "the request to " + DisplayUrl.of(url) + " failed: " + reason,
                null,
                url,
                0,
                List.of(),
                cause);
    }

    static OcxProvisionException proxy(String reason) {
        return new OcxProvisionException(
                Kind.PROXY,
                "the proxy setting is unusable: " + reason,
                null,
                null,
                0,
                List.of(),
                null);
    }

    static OcxProvisionException proxyAuth(String url) {
        return new OcxProvisionException(
                Kind.PROXY_AUTH,
                "the proxy answered 407 for " + DisplayUrl.of(url),
                null,
                url,
                407,
                List.of(),
                null);
    }

    static OcxProvisionException caBundle(String reason, @Nullable Throwable cause) {
        return new OcxProvisionException(
                Kind.CA_BUNDLE,
                "the CA bundle is unusable: " + reason,
                null,
                null,
                0,
                List.of(),
                cause);
    }

    static OcxProvisionException http(String url, int status) {
        return new OcxProvisionException(
                Kind.HTTP,
                DisplayUrl.of(url) + " answered with status " + status,
                null,
                url,
                status,
                List.of(),
                null);
    }

    static OcxProvisionException manifest(String url, String reason) {
        return manifest(url, reason, null);
    }

    static OcxProvisionException manifest(String url, String reason, @Nullable Throwable cause) {
        return new OcxProvisionException(
                Kind.MANIFEST,
                "the manifest at " + DisplayUrl.of(url) + " is unusable: " + reason,
                null,
                url,
                0,
                List.of(),
                cause);
    }

    static OcxProvisionException noRelease(String reason) {
        return new OcxProvisionException(
                Kind.NO_RELEASE, "no release matches: " + reason, null, null, 0, List.of(), null);
    }

    static OcxProvisionException checksumMismatch(String url, String expected, String actual) {
        return new OcxProvisionException(
                Kind.CHECKSUM_MISMATCH,
                DisplayUrl.of(url)
                        + " has sha256 "
                        + actual
                        + " where "
                        + expected
                        + " was expected",
                null,
                url,
                0,
                List.of(),
                null);
    }

    static OcxProvisionException tooLarge(String what, long cap, @Nullable String url) {
        return new OcxProvisionException(
                Kind.TOO_LARGE,
                what + " exceeds the cap of " + cap + " bytes",
                null,
                url,
                0,
                List.of(),
                null);
    }

    static OcxProvisionException unsupportedPlatform(String osName, String osArch) {
        return new OcxProvisionException(
                Kind.UNSUPPORTED_PLATFORM,
                "no ocx release exists for " + osName + " on " + osArch,
                null,
                null,
                0,
                List.of(),
                null);
    }

    static OcxProvisionException unsupportedArchive(String filename) {
        return new OcxProvisionException(
                Kind.UNSUPPORTED_ARCHIVE,
                "the archive " + filename + " is neither tar.gz nor zip",
                null,
                null,
                0,
                List.of(),
                null);
    }

    static OcxProvisionException archive(
            @Nullable Path path, String reason, @Nullable Throwable cause) {
        return new OcxProvisionException(
                Kind.ARCHIVE,
                "the archive is unusable: " + reason,
                path,
                null,
                0,
                List.of(),
                cause);
    }

    static OcxProvisionException cache(
            String reason, @Nullable Path path, @Nullable Throwable cause) {
        return new OcxProvisionException(
                Kind.CACHE, "the cache is unusable: " + reason, path, null, 0, List.of(), cause);
    }

    static OcxProvisionException io(String reason, @Nullable Path path, @Nullable Throwable cause) {
        return new OcxProvisionException(
                Kind.IO, "a file operation failed: " + reason, path, null, 0, List.of(), cause);
    }
}
