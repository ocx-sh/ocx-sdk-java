package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.UserPrincipal;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * C-214, C-219, S-230, design 8.3 and 14.3: the Windows attribute reads and the ACL of the directories the cache
 * creates. The Windows tests run on a Windows host only (the verify-deep leg on windows-latest); elsewhere they are
 * reported as skipped.
 */
@Timeout(60)
class CacheWindowsTest {
    private static final Set<AclEntryPermission> WRITE =
            EnumSet.of(
                    AclEntryPermission.WRITE_DATA,
                    AclEntryPermission.APPEND_DATA,
                    AclEntryPermission.ADD_SUBDIRECTORY,
                    AclEntryPermission.DELETE,
                    AclEntryPermission.DELETE_CHILD,
                    AclEntryPermission.WRITE_ACL,
                    AclEntryPermission.WRITE_OWNER);

    @TempDir Path temp;

    private static UserPrincipal lookup(String sid, String fallback) throws IOException {
        UserPrincipalLookupService service =
                FileSystems.getDefault().getUserPrincipalLookupService();
        try {
            return service.lookupPrincipalByName(sid);
        } catch (IOException | RuntimeException notResolved) {
            return service.lookupPrincipalByName(fallback);
        }
    }

    private static void assertNoForeignWriter(Path directory, CallerIdentity id)
            throws IOException {
        List<AclEntry> acl =
                Files.getFileAttributeView(directory, AclFileAttributeView.class).getAcl();
        assertFalse(acl.isEmpty(), "the ACL of " + directory + " is empty");
        UserPrincipal caller = id.trusted().iterator().next();
        assertTrue(
                acl.stream()
                        .anyMatch(e ->
                                e.type() == AclEntryType.ALLOW
                                        && e.principal().equals(caller)
                                        && e.permissions().contains(AclEntryPermission.WRITE_DATA)),
                "the caller holds no write entry on " + directory);
        for (AclEntry entry : acl) {
            if (entry.type() != AclEntryType.ALLOW || id.trusted().contains(entry.principal())) {
                continue;
            }
            for (AclEntryPermission permission : entry.permissions()) {
                assertFalse(
                        WRITE.contains(permission),
                        entry.principal() + " is granted " + permission + " on " + directory);
            }
        }
        assertTrue(
                id.acceptsOwner(Files.getOwner(directory)),
                "the owner of " + directory + " is not accepted: " + Files.getOwner(directory));
        assertNull(Trusted.problem(directory, id, Trusted.Level.OWNED));
    }

    /** Gives a directory an inherited Modify entry for Authenticated Users, as a shared parent would. */
    private static void grantAuthenticatedUsers(Path directory) throws IOException {
        AclFileAttributeView view =
                Files.getFileAttributeView(directory, AclFileAttributeView.class);
        List<AclEntry> acl = new ArrayList<>(view.getAcl());
        acl.add(
                AclEntry.newBuilder()
                        .setType(AclEntryType.ALLOW)
                        .setPrincipal(lookup("S-1-5-11", "NT AUTHORITY\\Authenticated Users"))
                        .setPermissions(
                                AclEntryPermission.READ_DATA,
                                AclEntryPermission.WRITE_DATA,
                                AclEntryPermission.APPEND_DATA,
                                AclEntryPermission.ADD_SUBDIRECTORY,
                                AclEntryPermission.DELETE,
                                AclEntryPermission.EXECUTE)
                        .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT)
                        .build());
        view.setAcl(acl);
    }

    @Test
    @EnabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "reads Windows ACLs; verify-deep runs it on windows-latest")
    void junctionAsOcxSdkIsRefused() throws Exception {
        Path real = Files.createDirectory(temp.resolve("real"));
        Path root = Files.createDirectory(temp.resolve("root"));
        Process mklink =
                new ProcessBuilder(
                                "cmd.exe",
                                "/c",
                                "mklink",
                                "/J",
                                root.resolve("ocx-sdk").toString(),
                                real.toString())
                        .redirectErrorStream(true)
                        .start();
        assertTrue(mklink.waitFor(30, TimeUnit.SECONDS), "mklink did not finish");
        assertEquals(0, mklink.exitValue(), "mklink /J failed");
        CallerIdentity id = CallerIdentity.current();

        assertNull(Cache.openForRead(root, id));
        OcxProvisionException refused =
                assertThrows(OcxProvisionException.class, () -> Cache.openForWrite(root, id));
        assertEquals(OcxProvisionException.Kind.CACHE, refused.getKind());
    }

    @Test
    @EnabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "reads Windows ACLs; verify-deep runs it on windows-latest")
    void createdDirectoryHasNoForeignWriter() throws Exception {
        CallerIdentity id = CallerIdentity.current();
        assertTrue(id.isKnown(), "the identity of the test process is unknown");
        Path directory = temp.resolve("ocx-sdk");

        assertNull(Trusted.createOwned(directory, id));

        assertNoForeignWriter(directory, id);
        Cache cache = Cache.openForWrite(temp.resolve("opened"), id);
        assertNotNull(cache);
        assertNoForeignWriter(temp.resolve("opened").resolve("ocx-sdk"), id);
        assertNoForeignWriter(temp.resolve("opened").resolve("ocx-sdk").resolve("v1"), id);
    }

    @Test
    @EnabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "reads Windows ACLs; verify-deep runs it on windows-latest")
    void stagingAndVersionDirectoriesHaveNoForeignWriter() throws Exception {
        CallerIdentity id = CallerIdentity.current();
        Cache cache = Cache.openForWrite(temp.resolve("root"), id);

        Path staging = cache.newStaging();
        Path version = cache.createVersionDir("1.2.3");

        assertTrue(staging.getFileName().toString().startsWith(".tmp-"));
        assertNoForeignWriter(staging, id);
        assertNoForeignWriter(version, id);
    }

    @Test
    @EnabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "reads Windows ACLs; verify-deep runs it on windows-latest")
    void ownerCrossCheckRefusesAnUnacceptedOwner() throws Exception {
        CallerIdentity real = CallerIdentity.current();
        Path v1 = Files.createDirectories(temp.resolve("ocx-sdk").resolve("v1"));
        UserPrincipal stranger = lookup("S-1-5-11", "NT AUTHORITY\\Authenticated Users");
        // the directory is created by this process but the identity claims another user and no
        // Administrators token
        CallerIdentity claimed = CallerIdentity.windows(stranger, null, null, false);
        assertFalse(claimed.acceptsOwner(Files.getOwner(v1)), "the owner is the claimed user");
        assertTrue(real.isKnown());
        Cache cache = new Cache(v1, claimed, null);

        OcxProvisionException refused =
                assertThrows(OcxProvisionException.class, cache::newStaging);

        assertEquals(OcxProvisionException.Kind.CACHE, refused.getKind());
        assertTrue(
                String.valueOf(refused.getMessage()).contains("could not be confirmed"),
                refused.getMessage());
        try (var children = Files.list(v1)) {
            assertEquals(0, children.count(), "the refused directory was left behind");
        }
    }

    @Test
    @EnabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "reads Windows ACLs; verify-deep runs it on windows-latest")
    void wellKnownSidsResolve() throws Exception {
        UserPrincipal system = lookup("S-1-5-18", "NT AUTHORITY\\SYSTEM");
        UserPrincipal administrators = lookup("S-1-5-32-544", "BUILTIN\\Administrators");
        CallerIdentity id = CallerIdentity.current();

        assertNotNull(system);
        assertNotNull(administrators);
        assertTrue(id.trusted().contains(system), "SYSTEM is not in the trusted set");
        assertTrue(
                id.trusted().contains(administrators), "Administrators is not in the trusted set");
    }

    @Test
    @EnabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "reads Windows ACLs; verify-deep runs it on windows-latest")
    void sharedOcxSdkIsSkippedByDiscoverAndRefusedByDownload() throws Exception {
        CallerIdentity id = CallerIdentity.current();
        Path root = temp.resolve("root");
        Cache.openForWrite(root, id);
        assertNotNull(Cache.openForRead(root, id), "the fresh cache is not trusted");

        grantAuthenticatedUsers(root.resolve("ocx-sdk"));

        assertNull(Cache.openForRead(root, id));
        OcxProvisionException refused =
                assertThrows(OcxProvisionException.class, () -> Cache.openForWrite(root, id));
        assertEquals(OcxProvisionException.Kind.CACHE, refused.getKind());
    }

    @Test
    @EnabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "reads Windows ACLs; verify-deep runs it on windows-latest")
    void localAppDataIsTheDefaultRoot() {
        Path appData = temp.resolve("AppData");
        Resolved named =
                Resolved.of(
                        ProvisionOptions.defaults()
                                .withEnvironment(Map.of("LOCALAPPDATA", appData.toString())));
        Resolved relative =
                Resolved.of(
                        ProvisionOptions.defaults()
                                .withEnvironment(Map.of("LOCALAPPDATA", "relative\\dir")));
        Resolved unset = Resolved.of(ProvisionOptions.defaults().withEnvironment(Map.of()));

        assertEquals(appData, Cache.defaultRoot(named));
        assertNull(Cache.defaultRoot(relative));
        assertNull(Cache.defaultRoot(unset));
        assertEquals(
                temp,
                Cache.defaultRoot(
                        Resolved.of(
                                ProvisionOptions.defaults()
                                        .withCacheDir(temp)
                                        .withEnvironment(
                                                Map.of("LOCALAPPDATA", appData.toString())))));
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason =
                    "checks the cache roots of Linux and macOS, which Windows does not use")
    void defaultRootFollowsTheOtherPlatforms() {
        Path home = temp.resolve("home");
        Path xdg = temp.resolve("xdg");
        ProvisionOptions linux = ProvisionOptions.defaults().withPlatform("Linux", "amd64");
        ProvisionOptions mac = ProvisionOptions.defaults().withPlatform("Mac OS X", "aarch64");
        Map<String, String> both =
                Map.of("HOME", home.toString(), "XDG_CACHE_HOME", xdg.toString());

        assertEquals(xdg, Cache.defaultRoot(Resolved.of(linux.withEnvironment(both))));
        assertEquals(
                home.resolve(".cache"),
                Cache.defaultRoot(
                        Resolved.of(linux.withEnvironment(Map.of("HOME", home.toString())))));
        assertEquals(
                home.resolve(".cache"),
                Cache.defaultRoot(
                        Resolved.of(
                                linux.withEnvironment(
                                        Map.of(
                                                "HOME",
                                                home.toString(),
                                                "XDG_CACHE_HOME",
                                                "relative/cache")))));
        assertEquals(
                home.resolve("Library").resolve("Caches"),
                Cache.defaultRoot(Resolved.of(mac.withEnvironment(both))));
        assertNull(Cache.defaultRoot(Resolved.of(linux.withEnvironment(Map.of("HOME", "rel")))));
        assertNull(Cache.defaultRoot(Resolved.of(linux.withEnvironment(Map.of()))));
    }
}
