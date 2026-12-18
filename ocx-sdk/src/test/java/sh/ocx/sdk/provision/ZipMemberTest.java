package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.provision.support.Archives;

/** C-218, S-226, S-227: the zip reader copies the one accepted regular member to one fixed path and nothing else. */
@Timeout(120)
class ZipMemberTest {
    private static final byte[] DATA = "ocx member bytes".getBytes(StandardCharsets.UTF_8);
    private static final Set<String> NAMES =
            Set.of("ocx.exe", "ocx-x86_64-pc-windows-msvc/ocx.exe");

    @TempDir Path dir;

    private Path out() {
        return dir.resolve("staging").resolve("ocx-out");
    }

    private Path archive(byte[] zip) throws IOException {
        Path file = dir.resolve("a.zip");
        Files.write(file, zip);
        Files.createDirectories(out().getParent());
        return file;
    }

    private Path run(byte[] zip) throws IOException {
        ZipMember.extract(archive(zip), out(), NAMES);
        return out();
    }

    private void assertRefused(OcxProvisionException.Kind kind, byte[] zip) throws IOException {
        assertRefused(kind, archive(zip));
    }

    private void assertRefused(OcxProvisionException.Kind kind, Path archive) {
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () -> ZipMember.extract(archive, out(), NAMES));
        assertEquals(kind, e.getKind());
        assertFalse(Files.exists(out()), "no partial output is left");
    }

    @Test
    void flatMemberIsExtracted() throws IOException {
        assertArrayEquals(
                DATA, Files.readAllBytes(run(Archives.zip().file("ocx.exe", DATA).build())));
    }

    @Test
    void nestedMemberIsExtracted() throws IOException {
        byte[] zip =
                Archives.zip()
                        .dir("ocx-x86_64-pc-windows-msvc/")
                        .file("ocx-x86_64-pc-windows-msvc/ocx.exe", DATA)
                        .build();
        assertArrayEquals(DATA, Files.readAllBytes(run(zip)));
    }

    @Test
    void onlyTheMemberIsWritten() throws IOException {
        byte[] zip =
                Archives.zip()
                        .dir("sub/")
                        .file("../ocx.exe", "evil".getBytes(StandardCharsets.UTF_8))
                        .file("sub/other", "other".getBytes(StandardCharsets.UTF_8))
                        .file("ocx.exe", DATA)
                        .build();
        run(zip);
        try (Stream<Path> files = Files.walk(dir.resolve("staging"))) {
            assertEquals(List.of(dir.resolve("staging"), out()), files.sorted().toList());
        }
        assertFalse(Files.exists(dir.resolve("ocx.exe")), "nothing is written beside the archive");
        assertArrayEquals(DATA, Files.readAllBytes(out()));
    }

    @Test
    void parentAndRootNamesAreNeverMatched() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.zip()
                        .file("../ocx.exe", DATA)
                        .file("/ocx.exe", DATA)
                        .file("..\\ocx.exe", DATA)
                        .file("ocx-x86_64-pc-windows-msvc\\ocx.exe", DATA)
                        .file("C:\\ocx.exe", DATA)
                        .file("C:ocx.exe", DATA)
                        .build());
    }

    @Test
    void directoryNamedOcxExeIsSkipped() throws IOException {
        byte[] zip =
                Archives.zip()
                        .dir("ocx.exe")
                        .file("ocx-x86_64-pc-windows-msvc/ocx.exe", DATA)
                        .build();
        assertArrayEquals(DATA, Files.readAllBytes(run(zip)));
    }

    @Test
    void onlyADirectoryNamedOcxExeMeansNoMember() throws IOException {
        assertRefused(OcxProvisionException.Kind.ARCHIVE, Archives.zip().dir("ocx.exe").build());
    }

    @Test
    void missingMemberIsRefused() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE, Archives.zip().file("readme", DATA).build());
    }

    @Test
    void flatAndNestedTogetherAreTwoMatches() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                Archives.zip()
                        .file("ocx.exe", DATA)
                        .file("ocx-x86_64-pc-windows-msvc/ocx.exe", DATA)
                        .build());
    }

    @Test
    void repeatedCentralNameIsRefused() throws IOException {
        byte[] zip = Archives.zipWithRepeatedName("ocx.exe", DATA, DATA);
        assertRefused(OcxProvisionException.Kind.ARCHIVE, zip);
    }

    @Test
    void zipExceptionIsArchive() throws IOException {
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE,
                "not a zip at all".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void existingOutputIsNotOverwrittenNorDeleted() throws IOException {
        Path archive = archive(Archives.zip().file("ocx.exe", DATA).build());
        Files.writeString(out(), "keep");
        assertThrows(OcxProvisionException.class, () -> ZipMember.extract(archive, out(), NAMES));
        assertEquals("keep", Files.readString(out()));
    }

    @Test
    void capsEndTheRead() throws IOException {
        Path archive = dir.resolve("big.zip");
        Files.createDirectories(out().getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("ocx.exe"));
            byte[] zeros = new byte[1 << 20];
            for (int i = 0; i < 513; i++) {
                zip.write(zeros);
            }
            zip.closeEntry();
        }
        assertRefused(OcxProvisionException.Kind.TOO_LARGE, archive);

        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            for (int i = 0; i < 10_001; i++) {
                zip.putNextEntry(new ZipEntry("f" + i));
                zip.closeEntry();
            }
            zip.putNextEntry(new ZipEntry("ocx.exe"));
            zip.write(DATA);
            zip.closeEntry();
        }
        assertRefused(OcxProvisionException.Kind.TOO_LARGE, archive);
    }

    @Test
    void exactlyTheEntryCapIsAccepted() throws IOException {
        Archives.ZipBuilder many = Archives.zip();
        for (int i = 0; i < 9_999; i++) {
            many.file("f" + i, new byte[0]);
        }
        assertArrayEquals(DATA, Files.readAllBytes(run(many.file("ocx.exe", DATA).build())));
    }

    @Test
    void oneEntryOverTheCapIsTooLarge() throws IOException {
        Archives.ZipBuilder many = Archives.zip();
        for (int i = 0; i < 10_000; i++) {
            many.file("f" + i, new byte[0]);
        }
        assertRefused(OcxProvisionException.Kind.TOO_LARGE, many.file("ocx.exe", DATA).build());
    }

    @Test
    void aMemberOfExactlyTheMemberCapIsAccepted() throws IOException {
        Path archive = dir.resolve("big.zip");
        Files.createDirectories(out().getParent());
        Archives.writeZipOfZeros(archive, "ocx.exe", 512L << 20);
        ZipMember.extract(archive, out(), NAMES);
        assertEquals(512L << 20, Files.size(out()));
    }

    @Test
    void theCapHoldsWhateverSizeTheEntryDeclares() throws IOException {
        Path archive = dir.resolve("big.zip");
        Files.createDirectories(out().getParent());
        Archives.writeZipOfZeros(archive, "ocx.exe", 513L << 20);
        byte[] honest = Files.readAllBytes(archive);
        for (long declared : new long[] {0, 1024}) {
            Files.write(archive, Archives.zipWithDeclaredSize(honest, declared));
            assertRefused(OcxProvisionException.Kind.TOO_LARGE, archive);
        }
    }

    @Test
    void deflateDataCutInsideTheEntryIsArchive() throws IOException {
        byte[] data = new byte[8192];
        new Random(7).nextBytes(data);
        byte[] zip = Archives.zip().file("ocx.exe", data).build();
        assertRefused(
                OcxProvisionException.Kind.ARCHIVE, Archives.zipWithHalfTheCompressedSize(zip));
    }
}
