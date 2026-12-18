package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.provision.support.Archives;

/** C-218, S-225: the tar.gz reader copies the one accepted regular member to one fixed path and nothing else. */
@Timeout(60)
class TarGzMemberTest {
    private static final byte[] DATA = "ocx member bytes".getBytes(StandardCharsets.UTF_8);
    private static final Set<String> NAMES = Set.of("ocx", "ocx-x86_64-unknown-linux-gnu/ocx");

    @TempDir Path dir;

    private Path archive(byte[] tgz) throws IOException {
        Path file = dir.resolve("a.tar.gz");
        Files.write(file, tgz);
        return file;
    }

    private Path out() {
        return dir.resolve("staging").resolve("ocx-out");
    }

    private Path run(byte[] tgz) throws IOException {
        Path archive = archive(tgz);
        Files.createDirectories(out().getParent());
        TarGzMember.extract(archive, out(), NAMES);
        return out();
    }

    private void assertRefused(OcxProvisionException.Kind kind, byte[] tgz) throws IOException {
        Path archive = archive(tgz);
        Files.createDirectories(out().getParent());
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () -> TarGzMember.extract(archive, out(), NAMES));
        assertEquals(kind, e.getKind());
        assertFalse(Files.exists(out()), "no partial output is left");
    }

    @Test
    void flatMemberIsExtracted() throws IOException {
        assertArrayEquals(DATA, Files.readAllBytes(run(Archives.tar().file("ocx", DATA).tgz())));
    }

    @Test
    void nestedMemberIsExtracted() throws IOException {
        byte[] tgz =
                Archives.tar()
                        .dir("ocx-x86_64-unknown-linux-gnu/")
                        .file("ocx-x86_64-unknown-linux-gnu/ocx", DATA)
                        .tgz();
        assertArrayEquals(DATA, Files.readAllBytes(run(tgz)));
    }

    @Test
    void leadingDotSlashIsStripped() throws IOException {
        assertArrayEquals(DATA, Files.readAllBytes(run(Archives.tar().file("./ocx", DATA).tgz())));
    }

    @Test
    void onlyTheMemberIsWritten() throws IOException {
        byte[] tgz =
                Archives.tar()
                        .dir("sub/")
                        .symlink("link", "/etc/passwd")
                        .hardLink("hard", "ocx")
                        .file("../ocx", "evil".getBytes(StandardCharsets.UTF_8))
                        .file("sub/other", "other".getBytes(StandardCharsets.UTF_8))
                        .file("ocx", DATA)
                        .tgz();
        run(tgz);
        try (Stream<Path> files = Files.walk(dir.resolve("staging"))) {
            assertEquals(
                    List.of(dir.resolve("staging"), out()),
                    files.sorted().toList(),
                    "the staging directory holds the one fixed file");
        }
        assertFalse(Files.exists(dir.resolve("ocx")), "nothing is written beside the archive");
        assertArrayEquals(DATA, Files.readAllBytes(out()));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    void extractedMemberIsExecutableOnUnix() throws IOException {
        Path file = run(Archives.tar().file("ocx", DATA).tgz());
        assertEquals(
                "rwxr-xr-x", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void extractedMemberIsARegularFileOnWindows() throws IOException {
        assertTrue(Files.isRegularFile(run(Archives.tar().file("ocx", DATA).tgz())));
    }

    @Test
    void symlinkHardLinkAndDirectoryNamedOcxAreSkipped() throws IOException {
        byte[] tgz =
                Archives.tar()
                        .symlink("ocx", "elsewhere")
                        .hardLink("ocx-x86_64-unknown-linux-gnu/ocx", "ocx")
                        .dir("ocx")
                        .file("./ocx", DATA)
                        .tgz();
        assertArrayEquals(DATA, Files.readAllBytes(run(tgz)));
    }

    @Test
    void onlyLinksAndDirectoriesNamedOcxMeanNoMember() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar().symlink("ocx", "x").hardLink("ocx", "y").dir("ocx").tgz());
    }

    @Test
    void duplicateMemberIsRefused() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar().file("ocx", DATA).file("./ocx", DATA).tgz());
    }

    @Test
    void flatAndNestedTogetherAreTwoMatches() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar()
                        .file("ocx", DATA)
                        .file("ocx-x86_64-unknown-linux-gnu/ocx", DATA)
                        .tgz());
    }

    @Test
    void missingMemberIsRefused() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE, Archives.tar().file("readme", DATA).tgz());
    }

    @Test
    void parentAndRootNamesAreNeverMatched() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar().file("../ocx", DATA).file("/ocx", DATA).tgz());
    }

    @Test
    void truncatedStreamIsRefused() throws IOException {
        byte[] tar = Archives.tar().file("ocx", new byte[2000]).truncated(700);
        assertRefused(OcxProvisionException.Kind.ARCHIVE, Archives.gzip(tar));
    }

    @Test
    void truncatedMemberLeavesNoOutput() throws IOException {
        byte[] tar = Archives.tar().file("ocx", new byte[2000]).truncated(1200);
        assertRefused(OcxProvisionException.Kind.ARCHIVE, Archives.gzip(tar));
    }

    @Test
    void badHeaderChecksumIsRefused() throws IOException {
        byte[] tar = Archives.tar().file("ocx", DATA).tarBytes();
        tar[0] ^= 1;
        assertRefused(OcxProvisionException.Kind.ARCHIVE, Archives.gzip(tar));
    }

    @Test
    void notGzipIsRefused() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                "plain text, no gzip".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void gnuHeaderPrefixAreaIsNotAPrefix() throws IOException {
        // gnuLongName writes a GNU-magic header; build a GNU-magic regular header by hand.
        byte[] tar = Archives.tar().file("ocx", DATA).tarBytes();
        Arrays.fill(tar, 345, 345 + 155, (byte) 'z');
        System.arraycopy("ustar  \0".getBytes(StandardCharsets.US_ASCII), 0, tar, 257, 8);
        refreshChecksum(tar);
        assertArrayEquals(DATA, Files.readAllBytes(run(Archives.gzip(tar))));
    }

    @Test
    void posixPrefixIsJoinedToTheName() throws IOException {
        byte[] tgz =
                Archives.tar().fileWithPrefix("ocx-x86_64-unknown-linux-gnu", "ocx", DATA).tgz();
        assertArrayEquals(DATA, Files.readAllBytes(run(tgz)));
    }

    @Test
    void existingOutputIsNotOverwrittenNorDeleted() throws IOException {
        Path archive = archive(Archives.tar().file("ocx", DATA).tgz());
        Files.createDirectories(out().getParent());
        Files.writeString(out(), "keep");
        assertThrows(OcxProvisionException.class, () -> TarGzMember.extract(archive, out(), NAMES));
        assertEquals("keep", Files.readString(out()));
    }

    @Test
    void paxSizeIsRefused() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar()
                        .pax(Map.of("size", "16"))
                        .fileWithHeaderSize("ocx", 0, new byte[0])
                        .tgz());
    }

    @Test
    void gnuSparseSizeIsRefused() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar().pax(Map.of("GNU.sparse.size", "16")).file("ocx", DATA).tgz());
    }

    @Test
    void paxPathRenamesAnEntryOntoOcx() throws IOException {
        byte[] tgz = Archives.tar().pax(Map.of("path", "ocx")).file("decoy", DATA).tgz();
        assertArrayEquals(DATA, Files.readAllBytes(run(tgz)));
    }

    @Test
    void paxPathRenamesAnEntryAwayFromOcx() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar().pax(Map.of("path", "other")).file("ocx", DATA).tgz());
    }

    @Test
    void paxAppliesToTheNextEntryOnly() throws IOException {
        byte[] tgz =
                Archives.tar()
                        .pax(Map.of("path", "other"))
                        .file("first", DATA)
                        .file("ocx", DATA)
                        .tgz();
        assertArrayEquals(DATA, Files.readAllBytes(run(tgz)));
    }

    @Test
    void gnuLongNameRenamesOntoAndAwayFromOcx() throws IOException {
        assertArrayEquals(
                DATA,
                Files.readAllBytes(
                        run(Archives.tar().gnuLongName("ocx").file("decoy", DATA).tgz())));
        Files.delete(out());
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar().gnuLongName("other").file("ocx", DATA).tgz());
    }

    @Test
    void malformedPaxRecordLengthsAreRefused() throws IOException {
        for (String payload :
                List.of(
                        "x5 path=ocx\n",
                        "0 path=ocx\n",
                        "99999999999999999999 path=ocx\n",
                        "999 path=ocx\n",
                        "13path=ocx\n",
                        "11 path=ocx\n",
                        "10 pathocx\n")) {
            assertRefused(
                    OcxProvisionException.Kind.ARCHIVE,
                    Archives.tar().rawPax(payload).file("ocx", DATA).tgz());
        }
    }

    @Test
    void base256SizeIsRefused() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.tar().fileWithBase256Size("ocx", DATA).tgz());
    }

    @Test
    void otherPaxKeysAreSkippedUnparsed() throws IOException {
        Map<String, String> records = new LinkedHashMap<>();
        records.put("mtime", "not-a-number");
        records.put("atime", "1.5.5");
        records.put("linkpath", "elsewhere");
        records.put("uid", "x");
        records.put("uname", "root");
        records.put("charset", "BINARY");
        byte[] tgz = Archives.tar().pax(records).file("ocx", DATA).tgz();
        assertArrayEquals(DATA, Files.readAllBytes(run(tgz)));
    }

    @Test
    void globalHeaderIsSkipped() throws IOException {
        byte[] tar = Archives.tar().rawPax("20 comment=x\n").file("ocx", DATA).tarBytes();
        tar[156] = 'g';
        refreshChecksum(tar);
        assertArrayEquals(DATA, Files.readAllBytes(run(Archives.gzip(tar))));
    }

    @Test
    void paxBodyOverOneMiBIsTooLarge() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.TOO_LARGE,
                Archives.tar().rawPax("a".repeat((1 << 20) + 1)).file("ocx", DATA).tgz());
    }

    @Test
    void gnuLongNameOver64KiBIsTooLarge() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.TOO_LARGE,
                Archives.tar().gnuLongName("a".repeat((64 << 10) + 1)).file("ocx", DATA).tgz());
    }

    @Test
    void capsEndTheRead() throws IOException {
        Path archive = dir.resolve("big.tar.gz");
        Files.createDirectories(out().getParent());
        Archives.writeTgzOfZeros(archive, "ocx", (512L << 20) + 1);
        assertTooLarge(archive);
        Archives.writeTgzOfZeros(archive, "other", 577L << 20);
        assertTooLarge(archive);
        Archives.TarBuilder many = Archives.tar();
        for (int i = 0; i < 10_001; i++) {
            many.file("f" + i, new byte[0]);
        }
        Files.write(archive, many.file("ocx", DATA).tgz());
        assertTooLarge(archive);
    }

    private void assertTooLarge(Path archive) {
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () -> TarGzMember.extract(archive, out(), NAMES));
        assertEquals(OcxProvisionException.Kind.TOO_LARGE, e.getKind());
        assertFalse(Files.exists(out()), "no partial output is left");
    }

    private static void refreshChecksum(byte[] tar) {
        Arrays.fill(tar, 148, 156, (byte) ' ');
        long sum = 0;
        for (int i = 0; i < 512; i++) {
            sum += tar[i] & 0xff;
        }
        byte[] digits = String.format(Locale.ROOT, "%06o", sum).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(digits, 0, tar, 148, 6);
        tar[154] = 0;
        tar[155] = ' ';
    }
}
