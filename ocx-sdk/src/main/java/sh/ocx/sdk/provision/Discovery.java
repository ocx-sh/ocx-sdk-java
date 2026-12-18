package sh.ocx.sdk.provision;

/** Discovery of an acceptable {@code ocx} binary: explicit binary, pin, {@code PATH}, then the cache (design 5). */
final class Discovery {
    private Discovery() {}

    /**
     * Adopts the first acceptable candidate, read-only and offline.
     *
     * @param resolved the resolved options
     * @param smoke the acceptance of one candidate
     * @return the accepted binary
     * @throws OcxProvisionException {@code PIN_REJECTED} or {@code NOT_FOUND}
     */
    static Found discover(Resolved resolved, Smoke smoke) {
        String pipeline = "P7";
        throw Provision.notImplemented(pipeline);
    }
}
