package sh.ocx.sdk.provision;

import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** The Windows owner, ACL and reparse-point rules as pure functions over plain values, so Linux runs every branch. */
final class WindowsTrust {
    private static final int FILE_ATTRIBUTE_REPARSE_POINT = 0x400;

    /** What lets another user rename or take over a directory. */
    private static final Set<AclEntryPermission> TAKEOVER =
            EnumSet.of(
                    AclEntryPermission.DELETE_CHILD,
                    AclEntryPermission.WRITE_ACL,
                    AclEntryPermission.WRITE_OWNER);

    /** What lets another user change a directory the caller owns. */
    private static final Set<AclEntryPermission> WRITE;

    static {
        WRITE = EnumSet.copyOf(TAKEOVER);
        WRITE.add(AclEntryPermission.WRITE_DATA);
        WRITE.add(AclEntryPermission.APPEND_DATA);
        WRITE.add(AclEntryPermission.ADD_SUBDIRECTORY);
        WRITE.add(AclEntryPermission.DELETE);
    }

    private WindowsTrust() {}

    /**
     * Judges the owner of a directory.
     *
     * @param owner the owner the file system reports
     * @param id the process identity
     * @return the problem text, or null when the owner is acceptable
     */
    static @Nullable String ownerProblem(UserPrincipal owner, CallerIdentity id) {
        return id.acceptsOwner(owner)
                ? null
                : "is owned by " + owner.getName() + ", not by the user this JVM runs as";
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
        Set<AclEntryPermission> refused = root ? TAKEOVER : WRITE;
        for (AclEntry entry : acl) {
            if (entry.type() != AclEntryType.ALLOW || trusted.contains(entry.principal())) {
                continue;
            }
            for (AclEntryPermission permission : entry.permissions()) {
                if (refused.contains(permission)) {
                    return "has an entry that grants "
                            + permission
                            + " to "
                            + entry.principal().getName();
                }
            }
        }
        return null;
    }

    /**
     * Judges the DOS attributes of a directory.
     *
     * @param dosAttributes the attribute bits
     * @return the problem text, or null when the directory is no reparse point
     */
    static @Nullable String reparseProblem(int dosAttributes) {
        return (dosAttributes & FILE_ATTRIBUTE_REPARSE_POINT) != 0
                ? "is a reparse point (a link or junction)"
                : null;
    }
}
