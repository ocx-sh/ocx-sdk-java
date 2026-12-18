package sh.ocx.sdk.provision;

import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.UserPrincipal;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** The Windows owner, ACL and reparse-point rules as pure functions over plain values, so Linux runs every branch. */
final class WindowsTrust {
    private WindowsTrust() {}

    /**
     * Judges the owner of a directory.
     *
     * @param owner the owner the file system reports
     * @param id the process identity
     * @return the problem text, or null when the owner is acceptable
     */
    static @Nullable String ownerProblem(UserPrincipal owner, CallerIdentity id) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Judges an access control list.
     *
     * @param acl the entries of the directory
     * @param trusted the principals that may hold write access
     * @param root true for the cache root, which only {@code DELETE_CHILD}, {@code WRITE_ACL} and {@code WRITE_OWNER}
     *     refuse
     * @return the problem text, or null when no foreign principal can write
     */
    static @Nullable String aclProblem(
            List<AclEntry> acl, Set<UserPrincipal> trusted, boolean root) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Judges the DOS attributes of a directory.
     *
     * @param dosAttributes the attribute bits
     * @return the problem text, or null when the directory is no reparse point
     */
    static @Nullable String reparseProblem(int dosAttributes) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }
}
