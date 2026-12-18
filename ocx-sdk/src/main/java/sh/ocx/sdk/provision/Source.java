package sh.ocx.sdk.provision;

/**
 * Where an accepted binary came from. A {@code switch} over it keeps a default branch: a later release may add a
 * constant.
 */
public enum Source {
    /** The binary named with {@code ProvisionOptions.withBinary}. */
    EXPLICIT,
    /** The path in {@code OCX_BINARY_PIN}. */
    PIN,
    /** The first {@code ocx} on {@code PATH}. */
    PATH,
    /** An entry of the SDK cache that an earlier download wrote. */
    CACHE,
    /** A binary this call downloaded. */
    DOWNLOAD
}
