package sh.ocx.sdk.provision;

/**
 * Finds or downloads an {@code ocx} binary without changing the machine outside the SDK's own cache. It holds no static
 * mutable state; every call reads its environment snapshot afresh.
 */
public final class Provision {
    private Provision() {}

    /**
     * Returns the {@code ocx} version this SDK release was tested against. A download fetches it when no version or
     * channel is named.
     *
     * @return the version, such as {@code 0.7.0}
     */
    public static String testedOcx() {
        return "0.7.0";
    }

    /**
     * Adopts an acceptable binary: the explicit binary, else {@code OCX_BINARY_PIN}, else the first {@code ocx} on {@code
     * PATH}, else the cache, newest version first. Opens no connection and writes, renames, deletes and hashes nothing.
     * Spawns only {@code ocx --format=json version}, once per candidate it checks.
     *
     * @param options the options
     * @return the accepted binary
     * @throws OcxProvisionException kind {@code PIN_REJECTED} when the explicit binary or the pin is unusable, {@code
     *     NOT_FOUND} when no candidate is acceptable, with each rejected candidate listed
     */
    public static Found discover(ProvisionOptions options) {
        return Discovery.discover(Resolved.of(options), new Smoke());
    }

    /**
     * Downloads, verifies and installs a binary into the cache, or reuses the cache entry built from the same archive
     * digest. Does not look at the explicit binary, the pin or {@code PATH}. This is the explicit call SDK-PROV-01 names.
     *
     * @param options the options
     * @return the installed binary
     * @throws OcxProvisionException every kind except {@code NOT_FOUND} and {@code PIN_REJECTED}
     */
    public static Found download(ProvisionOptions options) {
        return installer(options).download();
    }

    /**
     * Runs {@link #discover}, then {@link #download} when discovery found nothing or force is set. A rejected explicit
     * binary or pin never reaches the network.
     *
     * @param options the options
     * @return the accepted or installed binary
     * @throws OcxProvisionException when discovery is decisive and refuses, or the download fails
     */
    public static Found ensure(ProvisionOptions options) {
        Resolved resolved = Resolved.of(options);
        Installer installer = installer(resolved);
        installer.sweepIfTrusted();
        if (!resolved.force()) {
            try {
                return Discovery.discover(resolved, new Smoke());
            } catch (OcxProvisionException failure) {
                if (failure.getKind() != OcxProvisionException.Kind.NOT_FOUND) {
                    throw failure;
                }
            }
        }
        return installer.download();
    }

    /**
     * The one failure of every seam a pipeline has not filled yet. Each pipeline replaces its calls and the last
     * pipeline deletes this method.
     */
    static UnsupportedOperationException notImplemented(String pipeline) {
        return new UnsupportedOperationException("not implemented: " + pipeline);
    }

    private static Installer installer(ProvisionOptions options) {
        return installer(Resolved.of(options));
    }

    private static Installer installer(Resolved resolved) {
        return new Installer(resolved, new Smoke(), Installer.Moves.real(), Installer.Waits.real());
    }
}
