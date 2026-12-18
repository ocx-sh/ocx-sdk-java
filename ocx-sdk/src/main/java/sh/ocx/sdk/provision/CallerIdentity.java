package sh.ocx.sdk.provision;

import com.sun.security.auth.module.NTSystem;
import com.sun.security.auth.module.UnixSystem;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * The identity of the process, read from the JDK module {@code jdk.security.auth}, never from the {@code user.name}
 * property (design 8.3). The factories build a value for each OS so the unit tier drives every decision on one host.
 */
final class CallerIdentity {
    private static final String ADMINISTRATORS_SID = "S-1-5-32-544";
    private static final String SYSTEM_SID = "S-1-5-18";

    private enum Kind {
        UNKNOWN,
        UNIX,
        WINDOWS
    }

    private final Kind kind;
    private final long uid;
    private final @Nullable UserPrincipal caller;
    private final @Nullable UserPrincipal system;
    private final @Nullable UserPrincipal administrators;
    private final boolean admin;

    private CallerIdentity(
            Kind kind,
            long uid,
            @Nullable UserPrincipal caller,
            @Nullable UserPrincipal system,
            @Nullable UserPrincipal administrators,
            boolean admin) {
        this.kind = kind;
        this.uid = uid;
        this.caller = caller;
        this.system = system;
        this.administrators = administrators;
        this.admin = admin;
    }

    /**
     * Reads the identity of this process.
     *
     * @return the identity, or {@link #unknown()} when the JDK module or a native call fails
     */
    static CallerIdentity current() {
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            return os.startsWith("windows") ? readWindows() : unix(new UnixSystem().getUid());
        } catch (LinkageError | RuntimeException | IOException failed) {
            return unknown();
        }
    }

    private static CallerIdentity readWindows() throws IOException {
        NTSystem nt = new NTSystem();
        UserPrincipalLookupService lookup =
                FileSystems.getDefault().getUserPrincipalLookupService();
        String sid = nt.getUserSID();
        if (sid == null) {
            return unknown();
        }
        UserPrincipal caller = lookupOrNull(lookup, sid, null);
        if (caller == null) {
            caller = lookupOrNull(lookup, nt.getDomain() + "\\" + nt.getName(), null);
        }
        if (caller == null) {
            return unknown();
        }
        String[] groups = nt.getGroupIDs();
        boolean admin = false;
        if (groups != null) {
            for (String group : groups) {
                admin |= ADMINISTRATORS_SID.equals(group);
            }
        }
        return windows(
                caller,
                lookupOrNull(lookup, SYSTEM_SID, "NT AUTHORITY\\SYSTEM"),
                lookupOrNull(lookup, ADMINISTRATORS_SID, "BUILTIN\\Administrators"),
                admin);
    }

    private static @Nullable UserPrincipal lookupOrNull(
            UserPrincipalLookupService lookup, String name, @Nullable String fallback) {
        try {
            return lookup.lookupPrincipalByName(name);
        } catch (IOException | RuntimeException notResolved) {
            return fallback == null ? null : lookupOrNull(lookup, fallback, null);
        }
    }

    /**
     * Returns the identity that could not be determined.
     *
     * @return the unknown identity
     */
    static CallerIdentity unknown() {
        return new CallerIdentity(Kind.UNKNOWN, -1, null, null, null, false);
    }

    /**
     * Returns the identity of a Unix user.
     *
     * @param uid the numeric user id
     * @return the identity
     */
    static CallerIdentity unix(long uid) {
        return new CallerIdentity(Kind.UNIX, uid, null, null, null, false);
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
        return new CallerIdentity(Kind.WINDOWS, -1, caller, system, administrators, admin);
    }

    /**
     * Tells whether the identity is known.
     *
     * @return false for {@link #unknown()}
     */
    boolean isKnown() {
        return kind != Kind.UNKNOWN;
    }

    /**
     * Tells whether a Unix owner is one this identity accepts as its own.
     *
     * @param uid the owner of a directory
     * @return true when it is the caller's uid
     */
    boolean acceptsOwner(long uid) {
        return kind == Kind.UNIX && this.uid == uid;
    }

    /**
     * Tells whether a Windows owner is one this identity accepts: the caller, or Administrators for an admin token.
     *
     * @param owner the owner of a directory
     * @return true when it is accepted
     */
    boolean acceptsOwner(UserPrincipal owner) {
        if (kind != Kind.WINDOWS) {
            return false;
        }
        return owner.equals(caller) || (admin && owner.equals(administrators));
    }

    /**
     * Returns the principals that may hold write access on Windows: the caller, {@code SYSTEM} and Administrators, each
     * when it resolved.
     *
     * @return the trusted set
     */
    Set<UserPrincipal> trusted() {
        Set<UserPrincipal> set = new LinkedHashSet<>();
        for (UserPrincipal principal : new UserPrincipal[] {caller, system, administrators}) {
            if (principal != null) {
                set.add(principal);
            }
        }
        return set;
    }
}
