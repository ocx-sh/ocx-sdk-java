package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** C-219, C-221, S-248, design 8.1, 8.2 and 8.4: the layout, {@code source.json}, the sweep and move aside. */
@Timeout(60)
class CacheTest {
    private static final String TARGET = "x86_64-unknown-linux-gnu";
    private static final String ARCHIVE = "a".repeat(64);
    private static final String BINARY = "b".repeat(64);

    @TempDir Path temp;

    private Cache cacheAt(Path root) {
        return new Cache(root.resolve("ocx-sdk").resolve("v1"));
    }

    private Path v1() throws IOException {
        Path v1 = temp.resolve("ocx-sdk").resolve("v1");
        Files.createDirectories(v1);
        return v1;
    }

    private static void age(Path path, Duration by) throws IOException {
        Files.setLastModifiedTime(path, FileTime.from(Instant.now().minus(by)));
    }

    private static String sha256(byte[] bytes) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static String json(String archive, String binary, String extra) {
        return "{\"archive_sha256\":" + archive + ",\"binary_sha256\":" + binary + extra + "}";
    }

    private static String quoted(String text) {
        return "\"" + text + "\"";
    }

    private Path source(String text) throws IOException {
        Path file = Files.createTempFile(temp, "source-", ".json");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void layoutNamesFollowTheRustCache() throws IOException {
        Path root = temp.resolve("cache-root");
        Path entry = cacheAt(root).entry("0.7.0", TARGET);
        assertEquals(root.resolve("ocx-sdk").resolve("v1").resolve("0.7.0").resolve(TARGET), entry);
        assertEquals(
                root.resolve("ocx-sdk")
                        .resolve("v1")
                        .resolve("1.2.3-rc.1+build.5")
                        .resolve("x86_64-pc-windows-msvc"),
                cacheAt(root).entry("1.2.3-rc.1+build.5", "x86_64-pc-windows-msvc"));
        assertFalse(Files.exists(root), "entry() names a path and creates nothing");
    }

    @Test
    void plainVersionAcceptsOnlyAFileNameSafeVersion() {
        Map<String, Boolean> cases = new LinkedHashMap<>();
        cases.put("0.7.0", true);
        cases.put("1.2.3-rc.1", true);
        cases.put("1.2.3+build.5", true);
        cases.put("v1", true);
        cases.put("9", true);
        cases.put("Z", true);
        cases.put("a-b.c+d", true);
        cases.put("", false);
        cases.put(".", false);
        cases.put("..", false);
        cases.put(".tmp-abc", false);
        cases.put(".trash-abc", false);
        cases.put("-1", false);
        cases.put("+1", false);
        cases.put("../x", false);
        cases.put("a/b", false);
        cases.put("a\\b", false);
        cases.put("C:\\x", false);
        cases.put("1.0 ", false);
        cases.put("1.0\n", false);
        cases.put("1.0\u0000", false);
        cases.put("\u00e91", false);
        cases.put("1\u0661", false);
        assertTrue(cases.size() >= 20, "the table holds at least 20 cases");
        for (Map.Entry<String, Boolean> expected : cases.entrySet()) {
            assertEquals(
                    expected.getValue(),
                    Cache.plainVersion(expected.getKey()),
                    "[" + expected.getKey() + "]");
        }
    }

    @Test
    void entryRefusesAVersionThatIsNotPlain() throws IOException {
        Cache cache = cacheAt(temp);
        String[] refused = {
            "../x", "C:\\x", "", ".", "..", ".tmp-x", ".hidden", "a/../b", "/abs", "a\\b"
        };
        assertTrue(refused.length >= 8);
        for (String version : refused) {
            OcxProvisionException e =
                    assertThrows(
                            OcxProvisionException.class,
                            () -> cache.entry(version, TARGET),
                            "[" + version + "]");
            assertEquals(OcxProvisionException.Kind.CACHE, e.getKind(), "[" + version + "]");
        }
        assertFalse(Files.exists(temp.resolve("ocx-sdk")), "a refused version names no directory");
    }

    @Test
    void sourceRecordRoundTripKeepsTheKeyOrder() throws IOException {
        Path file = temp.resolve("source.json");
        new SourceRecord(ARCHIVE, BINARY, "https://host.example/ocx-1.tar.xz").write(file);
        assertEquals(
                "{\"archive_sha256\":\""
                        + ARCHIVE
                        + "\",\"binary_sha256\":\""
                        + BINARY
                        + "\",\"url\":\"https://host.example/ocx-1.tar.xz\"}",
                Files.readString(file, StandardCharsets.UTF_8));
        SourceRecord back = SourceRecord.read(file);
        assertNotNull(back);
        assertEquals(ARCHIVE, back.archiveSha256());
        assertEquals(BINARY, back.binarySha256());
        assertEquals("https://host.example/ocx-1.tar.xz", back.url());
    }

    @Test
    void sourceRecordWriteRefusesAnExistingFile() throws IOException {
        Path file = temp.resolve("source.json");
        write(file, "old");
        assertThrows(
                OcxProvisionException.class,
                () -> new SourceRecord(ARCHIVE, BINARY, null).write(file));
        assertEquals("old", Files.readString(file, StandardCharsets.UTF_8));
    }

    @Test
    void sourceRecordIgnoresUnknownPropertiesAndAcceptsAnAbsentUrl() throws IOException {
        SourceRecord extra =
                SourceRecord.read(
                        source(
                                json(
                                        quoted(ARCHIVE),
                                        quoted(BINARY),
                                        ",\"added_later\":{\"x\":[1,2,3]},\"url\":\"https://h.example/a\"")));
        assertNotNull(extra);
        assertEquals("https://h.example/a", extra.url());
        SourceRecord noUrl = SourceRecord.read(source(json(quoted(ARCHIVE), quoted(BINARY), "")));
        assertNotNull(noUrl);
        assertNull(noUrl.url());
        SourceRecord nullUrl =
                SourceRecord.read(source(json(quoted(ARCHIVE), quoted(BINARY), ",\"url\":null")));
        assertNotNull(nullUrl);
        assertNull(nullUrl.url());
        Path written = temp.resolve("written.json");
        new SourceRecord(ARCHIVE, BINARY, null).write(written);
        assertEquals(
                json(quoted(ARCHIVE), quoted(BINARY), ""),
                Files.readString(written, StandardCharsets.UTF_8));
    }

    @Test
    void aDigestThatIsNot64LowerCaseHexMeansUnusable() throws IOException {
        String good = quoted(ARCHIVE);
        Map<String, String> bad = new LinkedHashMap<>();
        bad.put("short", quoted("a".repeat(63)));
        bad.put("long", quoted("a".repeat(65)));
        bad.put("empty", quoted(""));
        bad.put("upper case", quoted("A".repeat(64)));
        bad.put("not hex", quoted("g".repeat(64)));
        bad.put("with space", quoted("a".repeat(63) + " "));
        bad.put("a number", "7");
        bad.put("null", "null");
        bad.put("an array", "[]");
        assertTrue(bad.size() >= 8);
        for (Map.Entry<String, String> entry : bad.entrySet()) {
            assertNull(
                    SourceRecord.read(source(json(entry.getValue(), good, ""))),
                    "archive: " + entry.getKey());
            assertNull(
                    SourceRecord.read(source(json(good, entry.getValue(), ""))),
                    "binary: " + entry.getKey());
        }
        assertNull(
                SourceRecord.read(source("{\"binary_sha256\":" + good + "}")),
                "archive digest absent");
        assertNull(
                SourceRecord.read(source("{\"archive_sha256\":" + good + "}")),
                "binary digest absent");
        assertNotNull(
                SourceRecord.read(source(json(good, good, ""))),
                "a control: two good digests are usable");
        assertThrows(
                IllegalArgumentException.class,
                () -> new SourceRecord("A".repeat(64), BINARY, null));
        assertThrows(IllegalArgumentException.class, () -> new SourceRecord(ARCHIVE, "abc", null));
    }

    @Test
    void anUnreadableSourceFileMeansUnusable() throws IOException {
        assertNull(SourceRecord.read(temp.resolve("absent.json")), "absent");
        assertNull(SourceRecord.read(source("")), "empty");
        assertNull(SourceRecord.read(source("not json")), "malformed");
        assertNull(SourceRecord.read(source("[]")), "an array root");
        assertNull(SourceRecord.read(source("\"text\"")), "a string root");
        assertNull(
                SourceRecord.read(source("\ufeff" + json(quoted(ARCHIVE), quoted(BINARY), ""))),
                "a byte order mark");
        Path directory = temp.resolve("a-directory.json");
        Files.createDirectory(directory);
        assertNull(SourceRecord.read(directory), "a directory");
        Path huge = temp.resolve("huge.json");
        write(
                huge,
                json(quoted(ARCHIVE), quoted(BINARY), ",\"pad\":\"" + "x".repeat(200_000) + "\""));
        assertNull(SourceRecord.read(huge), "a file over the cap");
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "creating a link needs a privilege on Windows")
    void aLinkedSourceFileMeansUnusable() throws IOException {
        Path real = source(json(quoted(ARCHIVE), quoted(BINARY), ""));
        Path link = temp.resolve("linked.json");
        Files.createSymbolicLink(link, real);
        assertNotNull(SourceRecord.read(real), "a control: the target itself is usable");
        assertNull(SourceRecord.read(link));
    }

    @Test
    void adoptsARustWrittenEntry()
            throws IOException, URISyntaxException, NoSuchAlgorithmException {
        Path marker =
                Path.of(
                        CacheTest.class
                                .getClassLoader()
                                .getResource("cache/ocx-sdk/v1/0.7.0/" + TARGET + "/source.json")
                                .toURI());
        Path v1 = marker.resolve("../../..").normalize();
        Path entry = new Cache(v1).entry("0.7.0", TARGET);
        assertEquals(marker.resolve("..").normalize(), entry);
        SourceRecord record = SourceRecord.read(entry.resolve("source.json"));
        assertNotNull(record, "the Rust writer's source.json is usable");
        assertEquals(
                "https://github.com/ocx-sh/ocx/releases/download/v0.7.0/ocx-x86_64-unknown-linux-gnu.tar.xz",
                record.url());
        assertEquals(sha256(Files.readAllBytes(entry.resolve("ocx"))), record.binarySha256());
        assertEquals(
                sha256(
                        "the release archive the entry was built from"
                                .getBytes(StandardCharsets.UTF_8)),
                record.archiveSha256());
        Path copy = temp.resolve("rewritten.json");
        record.write(copy);
        assertEquals(
                new String(
                        Files.readAllBytes(entry.resolve("source.json")), StandardCharsets.UTF_8),
                Files.readString(copy, StandardCharsets.UTF_8),
                "this SDK writes the bytes the Rust SDK writes");
    }

    @Test
    void sourceJsonHoldsDisplayUrl() throws IOException {
        Path file = temp.resolve("source.json");
        new SourceRecord(
                        ARCHIVE,
                        BINARY,
                        "https://user:hunter2@host.example/dl/ocx.tar.xz?sig=SECRETTOKEN#frag")
                .write(file);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        for (String leak : new String[] {"hunter2", "user", "SECRETTOKEN", "sig=", "frag", "?"}) {
            assertFalse(text.contains(leak), leak + " in " + text);
        }
        assertTrue(text.contains("\"url\":\"https://host.example/dl/ocx.tar.xz\""), text);
        SourceRecord direct = new SourceRecord(ARCHIVE, BINARY, "https://u:p@h.example/x?token=T");
        assertEquals("https://h.example/x", direct.url());
    }

    @Test
    void tokenIs16RandomHexCharacters() {
        String first = Cache.token();
        assertTrue(first.matches("[0-9a-f]{16}"), first);
        assertNotEquals(first, Cache.token());
    }

    @Test
    void sweepRemovesOldTmpAndTrashChildrenOnly() throws IOException {
        Path v1 = v1();
        Path oldTmp =
                Files.createDirectories(v1.resolve(".tmp-0123456789abcdef").resolve("nested"));
        write(oldTmp.resolve("ocx"), "partial");
        Path oldTrash = Files.createDirectories(v1.resolve(".trash-0123456789abcdef"));
        write(oldTrash.resolve("ocx"), "old");
        Path oldTrashFile = v1.resolve(".trash-stray-file");
        write(oldTrashFile, "x");
        Path freshTmp = Files.createDirectories(v1.resolve(".tmp-fresh"));
        Path nearlyOld = Files.createDirectories(v1.resolve(".trash-nearly"));
        Path oldVersion = Files.createDirectories(v1.resolve("0.1.0").resolve(TARGET));
        Path oldOther = Files.createDirectories(v1.resolve(".other-old"));
        for (Path path :
                new Path[] {
                    oldTmp.getParent(), oldTrash, oldTrashFile, oldVersion.getParent(), oldOther
                }) {
            age(path, Duration.ofHours(2));
        }
        age(nearlyOld, Duration.ofMinutes(59));
        cacheAt(temp).sweep();
        assertFalse(Files.exists(oldTmp.getParent()), "an old staging directory goes");
        assertFalse(Files.exists(oldTrash), "an old trash directory goes");
        assertFalse(Files.exists(oldTrashFile), "an old trash file goes");
        assertTrue(Files.isDirectory(freshTmp), "a fresh staging directory stays");
        assertTrue(Files.isDirectory(nearlyOld), "a trash directory under an hour stays");
        assertTrue(
                Files.isDirectory(oldVersion), "a version directory is never swept, however old");
        assertTrue(Files.isDirectory(oldOther), "a directory with another name is never swept");
    }

    @Test
    void sweepRemovesOldTrashFilesInsideEntriesOnly() throws IOException {
        Path entry = Files.createDirectories(v1().resolve("0.7.0").resolve(TARGET));
        Path oldTrash = entry.resolve(".trash-0123456789abcdef-ocx.exe");
        Path freshTrash = entry.resolve(".trash-fedcba9876543210-ocx.exe");
        Path binary = entry.resolve("ocx.exe");
        Path record = entry.resolve("source.json");
        for (Path file : new Path[] {oldTrash, freshTrash, binary, record}) {
            write(file, "x");
        }
        for (Path file : new Path[] {oldTrash, binary, record}) {
            age(file, Duration.ofHours(3));
        }
        cacheAt(temp).sweep();
        assertFalse(Files.exists(oldTrash), "an old replaced binary goes");
        assertTrue(Files.exists(freshTrash), "a fresh one may still be running");
        assertTrue(Files.exists(binary), "the binary stays however old");
        assertTrue(Files.exists(record), "source.json stays however old");
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "creating a link needs a privilege on Windows")
    void sweepNeverFollowsALink() throws IOException {
        Path outside = Files.createDirectories(temp.resolve("outside"));
        Path precious = outside.resolve("precious");
        write(precious, "keep");
        Path v1 = v1();
        Path linkChild = v1.resolve(".tmp-linked");
        Files.createSymbolicLink(linkChild, outside);
        Path realChild = Files.createDirectories(v1.resolve(".trash-real"));
        Files.createSymbolicLink(realChild.resolve("inner-link"), outside);
        Path fileLink = v1.resolve(".trash-file-link");
        Files.createSymbolicLink(fileLink, precious);
        for (Path path : new Path[] {linkChild, fileLink}) {
            Files.getFileAttributeView(
                            path,
                            java.nio.file.attribute.BasicFileAttributeView.class,
                            LinkOption.NOFOLLOW_LINKS)
                    .setTimes(FileTime.from(Instant.now().minus(Duration.ofHours(2))), null, null);
        }
        age(realChild, Duration.ofHours(2));
        cacheAt(temp).sweep();
        assertFalse(
                Files.exists(linkChild, LinkOption.NOFOLLOW_LINKS),
                "the old link itself is removed");
        assertFalse(
                Files.exists(fileLink, LinkOption.NOFOLLOW_LINKS),
                "the old file link itself is removed");
        assertFalse(Files.exists(realChild), "the old directory is removed");
        assertTrue(Files.isDirectory(outside), "a link target is never entered");
        assertEquals("keep", Files.readString(precious, StandardCharsets.UTF_8));
    }

    @Test
    void sweepIgnoresEveryError() throws IOException {
        cacheAt(temp.resolve("no-such-root")).sweep();
        Path file = temp.resolve("file-root");
        write(file, "not a directory");
        new Cache(file).sweep();
        Path v1 = v1();
        Path oldTmp = Files.createDirectories(v1.resolve(".tmp-gone"));
        age(oldTmp, Duration.ofHours(2));
        Path locked = Files.createDirectories(v1.resolve(".tmp-locked").resolve("inner"));
        write(locked.resolve("ocx"), "x");
        age(v1.resolve(".tmp-locked"), Duration.ofHours(2));
        boolean posix = temp.getFileSystem().supportedFileAttributeViews().contains("posix");
        if (posix) {
            Files.setPosixFilePermissions(
                    v1.resolve(".tmp-locked"), PosixFilePermissions.fromString("---------"));
        }
        try {
            cacheAt(temp).sweep();
        } finally {
            if (posix && Files.exists(v1.resolve(".tmp-locked"))) {
                Files.setPosixFilePermissions(
                        v1.resolve(".tmp-locked"), PosixFilePermissions.fromString("rwx------"));
            }
        }
        assertFalse(
                Files.exists(oldTmp), "one failing child does not stop the sweep of the others");
    }

    @Test
    void moveAsideRenamesToTrashBesideTheVersionDirectoryAndDeletes() throws IOException {
        Path v1 = v1();
        Path entry = Files.createDirectories(v1.resolve("0.7.0").resolve(TARGET));
        write(entry.resolve("ocx"), "binary");
        write(entry.resolve("source.json"), "{}");
        Path sibling = Files.createDirectories(v1.resolve("0.7.0").resolve("other-target"));
        cacheAt(temp).moveAside(entry);
        assertFalse(Files.exists(entry), "the entry is gone");
        assertTrue(Files.isDirectory(sibling), "a sibling entry is untouched");
        try (Stream<Path> children = Files.list(v1)) {
            assertEquals(
                    java.util.List.of("0.7.0"),
                    children.map(p -> p.getFileName().toString()).toList(),
                    "the trash directory was deleted too");
        }
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "directory permissions are POSIX modes")
    void moveAsideIgnoresADeleteThatFails() throws IOException {
        Path v1 = v1();
        Path entry = Files.createDirectories(v1.resolve("0.7.0").resolve(TARGET));
        Path stuck = Files.createDirectories(entry.resolve("stuck"));
        write(stuck.resolve("ocx"), "binary");
        Files.setPosixFilePermissions(stuck, PosixFilePermissions.fromString("r-x------"));
        try {
            cacheAt(temp).moveAside(entry);
            assertFalse(Files.exists(entry), "the rename already freed the name");
            for (Path child : children(v1)) {
                String name = child.getFileName().toString();
                assertTrue(name.equals("0.7.0") || name.matches("\\.trash-[0-9a-f]{16}"), name);
            }
        } finally {
            try (Stream<Path> all = Files.walk(v1)) {
                for (Path path : (Iterable<Path>) all::iterator) {
                    if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
                        Files.setPosixFilePermissions(
                                path, PosixFilePermissions.fromString("rwx------"));
                    }
                }
            }
        }
    }

    private static java.util.List<Path> children(Path directory) throws IOException {
        try (Stream<Path> stream = Files.list(directory)) {
            return stream.toList();
        }
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "creating a link needs a privilege on Windows")
    void moveAsideNeverFollowsALink() throws IOException {
        Path outside = Files.createDirectories(temp.resolve("outside"));
        Path precious = outside.resolve("precious");
        write(precious, "keep");
        Path entry = Files.createDirectories(v1().resolve("0.7.0").resolve(TARGET));
        Files.createSymbolicLink(entry.resolve("link-to-dir"), outside);
        Files.createSymbolicLink(entry.resolve("link-to-file"), precious);
        cacheAt(temp).moveAside(entry);
        assertFalse(Files.exists(entry, LinkOption.NOFOLLOW_LINKS));
        assertEquals("keep", Files.readString(precious, StandardCharsets.UTF_8));
    }

    @Test
    void moveAsideOfAnEntryThatIsAlreadyGoneIsQuiet() throws IOException {
        Path entry = v1().resolve("0.7.0").resolve(TARGET);
        cacheAt(temp).moveAside(entry);
        assertFalse(Files.exists(entry));
    }

    @Test
    void moveAsideRefusesAPathThatIsNotAnEntryOfThisCache() throws IOException {
        Path v1 = v1();
        Path stranger =
                Files.createDirectories(temp.resolve("elsewhere").resolve("0.7.0").resolve(TARGET));
        write(stranger.resolve("ocx"), "x");
        OcxProvisionException e =
                assertThrows(OcxProvisionException.class, () -> new Cache(v1).moveAside(stranger));
        assertEquals(OcxProvisionException.Kind.CACHE, e.getKind());
        assertTrue(Files.exists(stranger.resolve("ocx")), "nothing outside the cache is touched");
    }
}
