package sh.ocx.sdk.provision;

import java.nio.file.attribute.UserPrincipal;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The identity of the process, read from the JDK module {@code jdk.security.auth}, never from the {@code user.name}
 * property (design 8.3). The factories build a value for each OS so the unit tier drives every decision on one host.
 */
final class CallerIdentity {
    private CallerIdentity() {}

    /**
     * Reads the identity of this process.
     *
     * @return the identity, or {@link #unknown()} when the JDK module or a native call fails
     */
    static CallerIdentity current() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the identity that could not be determined.
     *
     * @return the unknown identity
     */
    static CallerIdentity unknown() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the identity of a Unix user.
     *
     * @param uid the numeric user id
     * @return the identity
     */
    static CallerIdentity unix(long uid) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the identity of a Windows user.
     *
     * @param caller the principal of the caller
     * @param system the principal of {@code SYSTEM}, when it resolved
     * @param administrators the principal of the Administrators group, when it resolved
     * @param admin true when the token holds the Administrators group
     * @return the identity
     */
    static CallerIdentity windows(
            UserPrincipal caller,
            @Nullable UserPrincipal system,
            @Nullable UserPrincipal administrators,
            boolean admin) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Tells whether the identity is known.
     *
     * @return false for {@link #unknown()}
     */
    boolean isKnown() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Tells whether a Unix owner is one this identity accepts as its own.
     *
     * @param uid the owner of a directory
     * @return true when it is the caller's uid
     */
    boolean acceptsOwner(long uid) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Tells whether a Windows owner is one this identity accepts: the caller, or Administrators for an admin token.
     *
     * @param owner the owner of a directory
     * @return true when it is accepted
     */
    boolean acceptsOwner(UserPrincipal owner) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the principals that may hold write access on Windows: the caller, {@code SYSTEM} and Administrators, each
     * when it resolved.
     *
     * @return the trusted set
     */
    Set<UserPrincipal> trusted() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }
}
