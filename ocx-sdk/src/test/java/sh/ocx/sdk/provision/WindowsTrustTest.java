package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** C-214, C-219, S-253, S-254, design 8.3: the Windows owner, ACL and reparse rules, on every OS. */
class WindowsTrustTest {
    /** A principal that compares by the text of its SID, as the Windows principals of OpenJDK do. */
    private record Sid(String name) implements UserPrincipal {
        @Override
        public String getName() {
            return name;
        }
    }

    private static final UserPrincipal CALLER = new Sid("S-1-5-21-1-2-3-1001");
    private static final UserPrincipal SYSTEM = new Sid("S-1-5-18");
    private static final UserPrincipal ADMINS = new Sid("S-1-5-32-544");
    private static final UserPrincipal AUTHENTICATED = new Sid("S-1-5-11");
    private static final UserPrincipal OTHER = new Sid("S-1-5-21-1-2-3-1002");

    private static final Set<AclEntryPermission> MODIFY =
            EnumSet.of(
                    AclEntryPermission.READ_DATA,
                    AclEntryPermission.WRITE_DATA,
                    AclEntryPermission.APPEND_DATA,
                    AclEntryPermission.DELETE,
                    AclEntryPermission.EXECUTE);

    private static final List<AclEntryPermission> OWNED_REFUSED =
            List.of(
                    AclEntryPermission.WRITE_DATA,
                    AclEntryPermission.APPEND_DATA,
                    AclEntryPermission.ADD_SUBDIRECTORY,
                    AclEntryPermission.DELETE,
                    AclEntryPermission.DELETE_CHILD,
                    AclEntryPermission.WRITE_ACL,
                    AclEntryPermission.WRITE_OWNER);

    private static final List<AclEntryPermission> ROOT_REFUSED =
            List.of(
                    AclEntryPermission.DELETE_CHILD,
                    AclEntryPermission.WRITE_ACL,
                    AclEntryPermission.WRITE_OWNER);

    private static final Set<UserPrincipal> TRUSTED = Set.of(CALLER, SYSTEM, ADMINS);

    private static AclEntry entry(
            AclEntryType type, UserPrincipal who, Set<AclEntryPermission> permissions) {
        return AclEntry.newBuilder()
                .setType(type)
                .setPrincipal(who)
                .setPermissions(permissions)
                .build();
    }

    private static AclEntry allow(UserPrincipal who, AclEntryPermission... permissions) {
        Set<AclEntryPermission> set = EnumSet.noneOf(AclEntryPermission.class);
        set.addAll(List.of(permissions));
        return entry(AclEntryType.ALLOW, who, set);
    }

    private static CallerIdentity windows(boolean admin) {
        return CallerIdentity.windows(CALLER, SYSTEM, ADMINS, admin);
    }

    @Test
    void foreignWriteEntryIsRefused() {
        List<AclEntry> acl = List.of(entry(AclEntryType.ALLOW, AUTHENTICATED, MODIFY));
        assertNotNull(WindowsTrust.aclProblem(acl, TRUSTED, false));
        assertNull(
                WindowsTrust.aclProblem(acl, TRUSTED, true), "Modify holds no takeover permission");
    }

    @Test
    void everyWritePermissionOfAForeignPrincipalIsRefused() {
        for (AclEntryPermission permission : OWNED_REFUSED) {
            List<AclEntry> acl = List.of(allow(OTHER, AclEntryPermission.READ_DATA, permission));
            assertNotNull(WindowsTrust.aclProblem(acl, TRUSTED, false), permission.name());
        }
    }

    @Test
    void trustedPrincipalsMayWrite() {
        EnumSet<AclEntryPermission> all = EnumSet.allOf(AclEntryPermission.class);
        for (UserPrincipal who : List.of(CALLER, SYSTEM, ADMINS)) {
            List<AclEntry> acl = List.of(entry(AclEntryType.ALLOW, who, all));
            assertNull(WindowsTrust.aclProblem(acl, TRUSTED, false), who.getName());
            assertNull(WindowsTrust.aclProblem(acl, TRUSTED, true), who.getName());
        }
    }

    @Test
    void foreignReadOnlyEntryIsAccepted() {
        List<AclEntry> acl =
                List.of(
                        allow(
                                AUTHENTICATED,
                                AclEntryPermission.READ_DATA,
                                AclEntryPermission.READ_ATTRIBUTES,
                                AclEntryPermission.READ_ACL,
                                AclEntryPermission.EXECUTE,
                                AclEntryPermission.SYNCHRONIZE));
        assertNull(WindowsTrust.aclProblem(acl, TRUSTED, false));
    }

    @Test
    void denyEntryIsAccepted() {
        List<AclEntry> acl =
                List.of(entry(AclEntryType.DENY, OTHER, EnumSet.allOf(AclEntryPermission.class)));
        assertNull(WindowsTrust.aclProblem(acl, TRUSTED, false));
    }

    @Test
    void emptyAclIsAccepted() {
        assertNull(WindowsTrust.aclProblem(List.of(), TRUSTED, false));
    }

    @Test
    void oneForeignEntryAmongTrustedOnesIsFound() {
        List<AclEntry> acl =
                List.of(
                        allow(CALLER, AclEntryPermission.WRITE_DATA),
                        allow(SYSTEM, AclEntryPermission.WRITE_DATA),
                        allow(OTHER, AclEntryPermission.DELETE),
                        allow(ADMINS, AclEntryPermission.WRITE_DATA));
        String problem = WindowsTrust.aclProblem(acl, TRUSTED, false);
        assertNotNull(problem);
        assertTrue(problem.contains(OTHER.getName()), problem);
        assertTrue(problem.startsWith("has an entry that grants "), problem);
    }

    @Test
    void rootRuleRefusesOnlyTheTakeoverPermissions() {
        for (AclEntryPermission permission : ROOT_REFUSED) {
            List<AclEntry> acl = List.of(allow(OTHER, permission));
            assertNotNull(WindowsTrust.aclProblem(acl, TRUSTED, true), permission.name());
        }
        for (AclEntryPermission permission : OWNED_REFUSED) {
            if (ROOT_REFUSED.contains(permission)) {
                continue;
            }
            List<AclEntry> acl = List.of(allow(OTHER, permission));
            assertNull(WindowsTrust.aclProblem(acl, TRUSTED, true), permission.name());
        }
    }

    @Test
    void administratorsOwnerAcceptedOnlyForAnAdmin() {
        assertNull(WindowsTrust.ownerProblem(ADMINS, windows(true)));
        assertNotNull(WindowsTrust.ownerProblem(ADMINS, windows(false)));
    }

    @Test
    void callerIsAnAcceptedOwnerAndAnotherUserIsNot() {
        assertNull(WindowsTrust.ownerProblem(CALLER, windows(false)));
        assertNull(WindowsTrust.ownerProblem(CALLER, windows(true)));
        assertNotNull(WindowsTrust.ownerProblem(OTHER, windows(true)));
        assertNotNull(WindowsTrust.ownerProblem(SYSTEM, windows(false)));
    }

    @Test
    void ownerProblemNamesTheOwner() {
        String problem = WindowsTrust.ownerProblem(OTHER, windows(false));
        assertNotNull(problem);
        assertTrue(problem.contains(OTHER.getName()), problem);
        assertTrue(problem.startsWith("is owned by "), problem);
    }

    @Test
    void reparseProblemOnBit0x400() {
        assertNotNull(WindowsTrust.reparseProblem(0x400));
        assertNotNull(WindowsTrust.reparseProblem(0x10 | 0x400 | 0x2));
        assertNull(WindowsTrust.reparseProblem(0x10));
        assertNull(WindowsTrust.reparseProblem(0));
        assertNull(WindowsTrust.reparseProblem(~0x400));
    }

    @Test
    void unresolvedWellKnownPrincipalsLeaveOnlyTheCallerTrusted() {
        CallerIdentity id = CallerIdentity.windows(CALLER, null, null, false);
        assertEquals(Set.of(CALLER), id.trusted());
        List<AclEntry> acl = List.of(allow(SYSTEM, AclEntryPermission.WRITE_DATA));
        assertNotNull(WindowsTrust.aclProblem(acl, id.trusted(), false));
        assertNotNull(
                WindowsTrust.ownerProblem(
                        ADMINS, CallerIdentity.windows(CALLER, null, null, true)));
    }

    @Test
    void resolvedWellKnownPrincipalsJoinTheCaller() {
        assertEquals(Set.of(CALLER, SYSTEM, ADMINS), windows(false).trusted());
        assertEquals(
                Set.of(CALLER, ADMINS),
                CallerIdentity.windows(CALLER, null, ADMINS, false).trusted());
    }

    @Test
    void unknownIdentityIsKnownToBeUnknownAndTrustsNobody() {
        CallerIdentity id = CallerIdentity.unknown();
        assertFalse(id.isKnown());
        assertTrue(id.trusted().isEmpty());
        assertFalse(id.acceptsOwner(0L));
        assertFalse(id.acceptsOwner(CALLER));
        assertTrue(windows(false).isKnown());
        assertTrue(CallerIdentity.unix(1000L).isKnown());
    }

    @Test
    void unixIdentityAcceptsOnlyItsUid() {
        CallerIdentity id = CallerIdentity.unix(1000L);
        assertTrue(id.acceptsOwner(1000L));
        assertFalse(id.acceptsOwner(0L));
        assertFalse(id.acceptsOwner(1001L));
        assertFalse(id.acceptsOwner(CALLER));
        assertTrue(id.trusted().isEmpty());
    }

    @Test
    void windowsIdentityAcceptsNoUnixUid() {
        assertFalse(windows(true).acceptsOwner(0L));
    }

    @Test
    void currentIdentityOnUnixIsTheUidOfAFileThisProcessCreates() throws Exception {
        Assumptions.assumeTrue(
                !System.getProperty("os.name", "").startsWith("Windows"),
                "the unix identity is read on a Unix host only");
        Path file = Files.createTempFile("ocx-sdk-identity", ".tmp");
        try {
            long uid = ((Number) Files.getAttribute(file, "unix:uid")).longValue();
            CallerIdentity id = CallerIdentity.current();
            assertTrue(id.isKnown());
            assertTrue(id.acceptsOwner(uid));
            assertFalse(id.acceptsOwner(uid + 1));
        } finally {
            try {
                Files.delete(file);
            } catch (NoSuchFileException gone) {
                // already removed
            }
        }
    }

    @Test
    void currentIdentityIgnoresTheUserNameProperty() throws Exception {
        Assumptions.assumeTrue(
                !System.getProperty("os.name", "").startsWith("Windows"),
                "the unix identity is read on a Unix host only");
        String before = System.getProperty("user.name");
        try {
            System.setProperty("user.name", "someone-else-entirely");
            Path file = Files.createTempFile("ocx-sdk-identity", ".tmp");
            try {
                long uid = ((Number) Files.getAttribute(file, "unix:uid")).longValue();
                assertTrue(CallerIdentity.current().acceptsOwner(uid));
            } finally {
                Files.deleteIfExists(file);
            }
        } finally {
            if (before == null) {
                System.clearProperty("user.name");
            } else {
                System.setProperty("user.name", before);
            }
        }
    }
}
