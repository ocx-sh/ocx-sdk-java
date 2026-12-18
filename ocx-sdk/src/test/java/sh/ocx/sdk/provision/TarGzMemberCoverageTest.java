package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sh.ocx.sdk.provision.support.Archives;

/** C-218: the header, pax and length edges of the tar.gz reader that the main tests leave. */
@Timeout(60)
class TarGzMemberCoverageTest {
    private static final byte[] DATA = "ocx member bytes".getBytes(StandardCharsets.UTF_8);
    private static final Set<String> NAMES = Set.of("ocx");

    @TempDir Path dir;

    /** Rewrites the header at {@code block} with one byte changed and the checksum made right again. */
    private static byte[] patched(byte[] tar, int block, int offset, int value) {
        byte[] copy = tar.clone();
        int start = block * 512;
        copy[start + offset] = (byte) value;
        long sum = 0;
        for (int i = 0; i < 512; i++) {
            sum += i >= 148 && i < 156 ? ' ' : copy[start + i] & 0xff;
        }
        byte[] field = String.format(Locale.ROOT, "%06o", sum).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(field, 0, copy, start + 148, 6);
        copy[start + 154] = 0;
        copy[start + 155] = ' ';
        return copy;
    }

    private Path extract(byte[] tar) throws IOException {
        Path archive = dir.resolve("a.tar.gz");
        Files.write(archive, Archives.gzip(tar));
        Path out = dir.resolve("out");
        TarGzMember.extract(archive, out, NAMES);
        return out;
    }

    private OcxProvisionException refused(byte[] tar) throws IOException {
        Path archive = dir.resolve("a.tar.gz");
        Files.write(archive, Archives.gzip(tar));
        Path out = dir.resolve("out");
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () -> TarGzMember.extract(archive, out, NAMES));
        assertFalse(Files.exists(out), "no partial output is left");
        return e;
    }

    @Test
    void aGlobalPaxHeaderIsSkippedWithItsBody() throws IOException {
        byte[] tar = Archives.tar().pax(Map.of("comment", "x")).file("ocx", DATA).tarBytes();
        assertArrayEquals(DATA, Files.readAllBytes(extract(patched(tar, 0, 156, 'g'))));
    }

    @Test
    void aGnuLongLinkEntryIsSkippedAndDoesNotRenameTheNextMember() throws IOException {
        byte[] tar = Archives.tar().gnuLongName("elsewhere").file("ocx", DATA).tarBytes();
        assertArrayEquals(DATA, Files.readAllBytes(extract(patched(tar, 0, 156, 'K'))));
    }

    @Test
    void anOldStyleRegularFileTypeIsAMember() throws IOException {
        byte[] tar = Archives.tar().file("ocx", DATA).tarBytes();
        assertArrayEquals(DATA, Files.readAllBytes(extract(patched(tar, 0, 156, 0))));
    }

    @Test
    void aSizeFieldMayStartWithASpace() throws IOException {
        byte[] tar = Archives.tar().file("ocx", DATA).tarBytes();
        assertArrayEquals(DATA, Files.readAllBytes(extract(patched(tar, 0, 124, ' '))));
    }

    @Test
    void aSizeFieldWithAForeignByteIsRefused() throws IOException {
        byte[] tar = Archives.tar().file("ocx", DATA).tarBytes();
        OcxProvisionException e = refused(patched(tar, 0, 130, 'z'));
        assertEquals(OcxProvisionException.Kind.ARCHIVE, e.getKind());
    }

    @Test
    void aStreamThatEndsInsideAHeaderIsRefused() throws IOException {
        byte[] tar = Archives.tar().file("ocx", DATA).tarBytes();
        assertEquals(
                OcxProvisionException.Kind.ARCHIVE, refused(Arrays.copyOf(tar, 100)).getKind());
    }

    @Test
    void aStreamThatEndsInsideASkippedMemberIsRefused() throws IOException {
        byte[] tar = Archives.tar().file("other", new byte[1000]).file("ocx", DATA).tarBytes();
        assertEquals(
                OcxProvisionException.Kind.ARCHIVE,
                refused(Arrays.copyOf(tar, 512 + 100)).getKind());
    }

    @ParameterizedTest
    @ValueSource(strings = {"x", "12x\n", "0 a=b\n", "99 a=b\n", "2 a=b\n", "6 a=b!x\n", "6 abc\n"})
    void aBrokenPaxRecordIsRefused(String payload) throws IOException {
        byte[] tar = Archives.tar().rawPax(payload).file("ocx", DATA).tarBytes();
        assertEquals(OcxProvisionException.Kind.ARCHIVE, refused(tar).getKind());
    }
}
