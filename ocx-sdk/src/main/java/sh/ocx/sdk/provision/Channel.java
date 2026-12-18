package sh.ocx.sdk.provision;

/**
 * A release channel of the dist manifest. A {@code switch} over it keeps a default branch: a later release may add a
 * constant.
 */
public enum Channel {
    /** The newest stable release. */
    STABLE,
    /** The newest release of the next channel. */
    NEXT
}
