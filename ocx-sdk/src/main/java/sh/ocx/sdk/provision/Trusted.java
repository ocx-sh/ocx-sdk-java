package sh.ocx.sdk.provision;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/** The trust checks of one cache directory and the record of {@code <root>/ocx-sdk} that {@link #recheck()} compares. */
final class Trusted {
    /** The kind of directory a check applies to. */
    enum Level {
        /** The cache root, which only needs to be safe from takeover. */
        ROOT,
        /** {@code ocx-sdk} and every directory below it, which the caller must own. */
        OWNED
    }

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    private static final int GROUP_OR_WORLD_WRITE = 0022;
    private static final int WORLD_WRITE = 0002;
    private static final int GROUP_WRITE = 0020;
    private static final int STICKY = 01000;
    private static final int PERMISSION_BITS = 07777;

    private final Path ocxSdk;
    private final CallerIdentity id;
    private final @Nullable Object fileKey;

    private Trusted(Path ocxSdk, CallerIdentity id, @Nullable Object fileKey) {
        this.ocxSdk = ocxSdk;
        this.id = id;
        this.fileKey = fileKey;
    }

    /**
     * Checks one directory against the rules of design 8.3.
     *
     * @param directory the directory
     * @param id the process identity
     * @param level which rules apply
     * @return the problem text, or null when the directory is trusted
     */
    static @Nullable String problem(Path directory, CallerIdentity id, Level level) {
        if (!id.isKnown()) {
            return "the process identity is unknown";
        }
        try {
            return WINDOWS
                    ? windowsProblem(directory, id, level)
                    : unixProblem(directory, id, level);
        } catch (IOException | RuntimeException unreadable) {
            return "cannot be read: " + unreadable;
        }
    }

    private static @Nullable String unixProblem(Path directory, CallerIdentity id, Level level)
            throws IOException {
        Map<String, Object> attributes =
                Files.readAttributes(
                        directory,
                        "unix:mode,uid,isDirectory,isSymbolicLink",
                        LinkOption.NOFOLLOW_LINKS);
        if (Boolean.TRUE.equals(attributes.get("isSymbolicLink"))) {
            return "is a link";
        }
        if (!Boolean.TRUE.equals(attributes.get("isDirectory"))) {
            return "is not a directory";
        }
        int mode = ((Number) Objects.requireNonNull(attributes.get("mode"))).intValue();
        long uid = ((Number) Objects.requireNonNull(attributes.get("uid"))).longValue();
        boolean sticky = (mode & STICKY) != 0;
        if (level == Level.OWNED) {
            if ((mode & GROUP_OR_WORLD_WRITE) != 0) {
                return "is writable by its group or by others (mode " + octal(mode) + ")";
            }
            return id.acceptsOwner(uid) ? null : "is owned by uid " + uid + ", not by this process";
        }
        if ((mode & WORLD_WRITE) != 0 && !sticky) {
            return "is writable by everyone and has no sticky bit (mode " + octal(mode) + ")";
        }
        boolean callerOwns = id.acceptsOwner(uid);
        if (!callerOwns && uid != 0) {
            return "is owned by uid " + uid + ", neither this process nor root";
        }
        if ((mode & GROUP_WRITE) != 0 && !sticky && !callerOwns) {
            return "is writable by its group and has no sticky bit (mode " + octal(mode) + ")";
        }
        return null;
    }

    private static String octal(int mode) {
        return Integer.toOctalString(mode & PERMISSION_BITS);
    }

    private static @Nullable String windowsProblem(Path directory, CallerIdentity id, Level level)
            throws IOException {
        BasicFileAttributes basic =
                Files.readAttributes(
                        directory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (basic.isSymbolicLink() || basic.isOther()) {
            return "is a link or a reparse point";
        }
        if (!basic.isDirectory()) {
            return "is not a directory";
        }
        if (level == Level.OWNED) {
            Object attributes =
                    Files.getAttribute(directory, "dos:attributes", LinkOption.NOFOLLOW_LINKS);
            String reparse = WindowsTrust.reparseProblem(((Number) attributes).intValue());
            if (reparse != null) {
                return reparse;
            }
            UserPrincipal owner = Files.getOwner(directory, LinkOption.NOFOLLOW_LINKS);
            String ownerProblem = WindowsTrust.ownerProblem(owner, id);
            if (ownerProblem != null) {
                return ownerProblem;
            }
        }
        AclFileAttributeView view =
                Files.getFileAttributeView(
                        directory, AclFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view == null) {
            return "has no access control list to check";
        }
        return WindowsTrust.aclProblem(view.getAcl(), id.trusted(), level == Level.ROOT);
    }

    /**
     * Creates a directory only the caller can use, then checks the result with the {@link Level#OWNED} rules, which
     * includes the owner.
     *
     * @param directory the directory, whose parent exists
     * @param id the process identity
     * @return the problem text when the created directory does not pass; the directory is removed then
     * @throws FileAlreadyExistsException when the name is taken
     * @throws IOException when the creation fails
     */
    static @Nullable String createOwned(Path directory, CallerIdentity id) throws IOException {
        if (WINDOWS) {
            Files.createDirectory(directory);
            UserPrincipal caller = id.trusted().iterator().next();
            AclEntry only =
                    AclEntry.newBuilder()
                            .setType(AclEntryType.ALLOW)
                            .setPrincipal(caller)
                            .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                            .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                            .build();
            AclFileAttributeView view =
                    Files.getFileAttributeView(directory, AclFileAttributeView.class);
            if (view == null) {
                Files.deleteIfExists(directory);
                return "has no access control list to set";
            }
            try {
                view.setAcl(List.of(only));
            } catch (IOException | RuntimeException failed) {
                try {
                    Files.deleteIfExists(directory);
                } catch (IOException | RuntimeException notRemoved) {
                    failed.addSuppressed(notRemoved);
                }
                throw failed;
            }
        } else {
            Files.createDirectory(
                    directory,
                    PosixFilePermissions.asFileAttribute(
                            PosixFilePermissions.fromString("rwx------")));
            Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
        }
        String problem = problem(directory, id, Level.OWNED);
        if (problem != null) {
            Files.deleteIfExists(directory);
        }
        return problem;
    }

    /**
     * Records the identity of a trusted {@code ocx-sdk} directory.
     *
     * @param ocxSdk the directory
     * @param id the process identity
     * @return the record
     * @throws OcxProvisionException kind {@code CACHE} when the directory cannot be read
     */
    static Trusted record(Path ocxSdk, CallerIdentity id) {
        try {
            Object key =
                    Files.readAttributes(
                                    ocxSdk, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                            .fileKey();
            return new Trusted(ocxSdk, id, key);
        } catch (IOException e) {
            throw OcxProvisionException.cache("cannot read the directory: " + e, ocxSdk, e);
        }
    }

    /**
     * Runs the checks again right before a binary below the directory runs or is returned, and compares the file key.
     *
     * @throws OcxProvisionException kind {@code CACHE} when the directory changed
     */
    void recheck() {
        String problem = problem(ocxSdk, id, Level.OWNED);
        if (problem != null) {
            throw OcxProvisionException.cache("the directory changed: it " + problem, ocxSdk, null);
        }
        if (fileKey != null) {
            Object now = record(ocxSdk, id).fileKey;
            if (!fileKey.equals(now)) {
                throw OcxProvisionException.cache(
                        "the directory was replaced since it was checked", ocxSdk, null);
            }
        }
    }
}
