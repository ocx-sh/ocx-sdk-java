package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import sh.ocx.sdk.provision.support.Archives;
import sh.ocx.sdk.provision.support.Binaries;
import sh.ocx.sdk.provision.support.Bindings;

/** C-252: the archive and binary fixtures write what the archive tests need, proved against the JDK and {@code tar}. */
@Timeout(120)
class FixturesArchiveTest {
    private static final byte[] DATA = "member bytes".getBytes(StandardCharsets.UTF_8);

    /** Reads the block headers of a tar stream with the checksum rule, and returns "type name" per header. */
    private static List<String> headers(byte[] tar) {
        List<String> found = new ArrayList<>();
        int offset = 0;
        while (offset + 512 <= tar.length) {
            if (isZero(tar, offset)) {
                break;
            }
            long sum = 0;
            for (int i = 0; i < 512; i++) {
                sum += (i >= 148 && i < 156) ? ' ' : (tar[offset + i] & 0xff);
            }
            String stored = field(tar, offset + 148, 6);
            assertEquals(
                    Long.parseLong(stored.strip(), 8), sum, "checksum of the header at " + offset);
            String name = field(tar, offset, 100);
            String prefix = field(tar, offset + 345, 155);
            char type = (char) tar[offset + 156];
            found.add(type + " " + (prefix.isEmpty() ? name : prefix + "/" + name));
            long size = size(tar, offset + 124);
            offset += 512 + (int) ((size + 511) / 512 * 512);
        }
        return found;
    }

    private static boolean isZero(byte[] bytes, int offset) {
        for (int i = 0; i < 512; i++) {
            if (bytes[offset + i] != 0) {
                return false;
            }
        }
        return true;
    }

    private static String field(byte[] bytes, int offset, int length) {
        int end = offset;
        while (end < offset + length && bytes[end] != 0) {
            end++;
        }
        return new String(bytes, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static long size(byte[] bytes, int offset) {
        if ((bytes[offset] & 0x80) != 0) {
            long value = 0;
            for (int i = 1; i < 12; i++) {
                value = (value << 8) | (bytes[offset + i] & 0xff);
            }
            return value;
        }
        return Long.parseLong(field(bytes, offset, 12).strip(), 8);
    }

    private static byte[] gunzip(byte[] gzip) throws IOException {
        try (InputStream in = new GZIPInputStream(new ByteArrayInputStream(gzip))) {
            return in.readAllBytes();
        }
    }

    private static List<String> tarList(byte[] tgz) throws Exception {
        Path file = Files.createTempFile("ocx-fixture", ".tar.gz");
        try {
            Files.write(file, tgz);
            Process process =
                    new ProcessBuilder("tar", "-tzf", file.toString())
                            .redirectErrorStream(true)
                            .start();
            String output =
                    new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "tar did not finish");
            assertEquals(0, process.exitValue(), "tar -tzf failed: " + output);
            return output.isBlank() ? List.of() : List.of(output.strip().split("\n", -1));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void headersCarryTheRightChecksumsAndTypes() throws Exception {
        byte[] tar =
                Archives.tar()
                        .file("ocx", DATA)
                        .dir("sub/")
                        .symlink("link", "ocx")
                        .hardLink("hard", "ocx")
                        .file("sub/ocx", DATA)
                        .tarBytes();
        assertEquals(List.of("0 ocx", "5 sub/", "2 link", "1 hard", "0 sub/ocx"), headers(tar));
        assertEquals(0, tar.length % 512);
        // The gzip layer returns the tar stream unchanged.
        assertArrayEquals(tar, gunzip(Archives.gzip(tar)));
    }

    @Test
    void theNamingFormsWriteWhatTheyPromise() {
        byte[] long100 = ("d".repeat(60) + "/" + "f".repeat(60)).getBytes(StandardCharsets.UTF_8);
        String longName = new String(long100, StandardCharsets.UTF_8);
        byte[] tar =
                Archives.tar()
                        .fileWithPrefix("ocx-x86_64-unknown-linux-gnu", "ocx", DATA)
                        .pax(Map.of("path", "renamed/ocx"))
                        .file("placeholder", DATA)
                        .gnuLongName(longName)
                        .file("short", DATA)
                        .tarBytes();
        List<String> found = headers(tar);
        assertEquals("0 ocx-x86_64-unknown-linux-gnu/ocx", found.get(0));
        assertEquals("x PaxHeader/x", found.get(1));
        assertEquals("0 placeholder", found.get(2));
        assertEquals("L ././@LongLink", found.get(3));
        assertEquals("0 short", found.get(4));
        String text = new String(tar, StandardCharsets.UTF_8);
        assertTrue(text.contains("renamed/ocx"));
        assertTrue(text.contains(longName));
    }

    @Test
    void aPaxRecordCountsItsOwnLength() {
        // "12 path=a/b\n" is 12 bytes including the two digits of the length.
        assertEquals("12 path=a/b\n", Archives.paxRecordForTest("path", "a/b"));
        String nine = Archives.paxRecordForTest("k", "x".repeat(4));
        assertEquals(nine.length(), Integer.parseInt(nine.substring(0, nine.indexOf(' '))));
        // A record whose length crosses a power of ten: 100 or more bytes.
        String big = Archives.paxRecordForTest("path", "y".repeat(100));
        assertEquals(big.length(), Integer.parseInt(big.substring(0, big.indexOf(' '))));
        assertEquals(3, big.indexOf(' '), "a three-digit length");
    }

    @Test
    void aBase256SizeAndAHeaderSizeThatDiffersAreWrittenAsSpecified() {
        byte[] tar =
                Archives.tar()
                        .fileWithBase256Size("ocx", DATA)
                        .pax(new LinkedHashMap<>(Map.of("size", "12")))
                        .fileWithHeaderSize("ocx", 0, DATA)
                        .rawPax("999999 path=oops\n")
                        .file("next", DATA)
                        .tarBytes();
        assertEquals((byte) 0x80, tar[124], "the size field starts with the base-256 marker");
        assertEquals(DATA.length, size(tar, 124));
        assertEquals(0, size(tar, 2048 + 124), "a header whose size field says 0 is read as 0");
        String text = new String(tar, StandardCharsets.UTF_8);
        assertTrue(text.contains("size=12"));
        assertTrue(text.contains("999999 path=oops"), "a record whose length is not its length");
        // The reader walks sizes, so it stops after the header whose size says 0: its payload is
        // what pax overrides.
        assertEquals(
                List.of("0 ocx", "x PaxHeader/x", "0 ocx"),
                headers(java.util.Arrays.copyOf(tar, 2048 + 512)));
    }

    @Test
    void aTruncatedStreamIsCutInsideTheMember() {
        byte[] full =
                Archives.tar()
                        .file("ocx", "x".repeat(2000).getBytes(StandardCharsets.UTF_8))
                        .tarBytes();
        byte[] cut =
                Archives.tar()
                        .file("ocx", "x".repeat(2000).getBytes(StandardCharsets.UTF_8))
                        .truncated(512 + 700);
        assertEquals(512 + 700, cut.length);
        assertTrue(full.length > cut.length);
        assertEquals(List.of("0 ocx"), headers(Archives.tar().file("ocx", DATA).truncated(512)));
        byte[] tgz = Archives.gzip(cut);
        assertArrayEquals(cut, assertDoesNotThrow(() -> gunzip(tgz)));
    }

    private static byte[] assertDoesNotThrow(ThrowingSupplier supplier) {
        try {
            return supplier.get();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private interface ThrowingSupplier {
        byte[] get() throws IOException;
    }

    @Test
    void aHugeMemberCostsLittleOnDisk() throws Exception {
        Path file = Files.createTempFile("ocx-zeros", ".tar.gz");
        try {
            long size = 513L << 20;
            Archives.writeTgzOfZeros(file, "ocx", size);
            assertTrue(Files.size(file) < (1 << 20), "compressed size " + Files.size(file));
            long total = 0;
            byte[] buffer = new byte[1 << 16];
            try (InputStream in = new GZIPInputStream(Files.newInputStream(file))) {
                for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                    total += n;
                }
            }
            assertEquals(512 + size + ((512 - size % 512) % 512) + 1024, total);
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    void aZipReadsBackAndRepeatsANameInItsCentralDirectory() throws Exception {
        byte[] zip =
                Archives.zip().dir("d").file("d/ocx.exe", DATA).file("other", new byte[0]).build();
        Path file = Files.createTempFile("ocx-fixture", ".zip");
        try {
            Files.write(file, zip);
            try (ZipFile read = new ZipFile(file.toFile())) {
                List<String> names =
                        Collections.list(read.entries()).stream().map(e -> e.getName()).toList();
                assertEquals(List.of("d/", "d/ocx.exe", "other"), names);
                try (InputStream in = read.getInputStream(read.getEntry("d/ocx.exe"))) {
                    assertArrayEquals(DATA, in.readAllBytes());
                }
            }
            byte[] repeated =
                    Archives.zipWithRepeatedName(
                            "ocx", DATA, "second".getBytes(StandardCharsets.UTF_8));
            Files.write(file, repeated);
            int centralHeaders = 0;
            for (int i = 0; i + 4 < repeated.length; i++) {
                if (repeated[i] == 'P'
                        && repeated[i + 1] == 'K'
                        && repeated[i + 2] == 1
                        && repeated[i + 3] == 2) {
                    String name = new String(repeated, i + 46, 3, StandardCharsets.UTF_8);
                    assertEquals("ocx", name);
                    centralHeaders++;
                }
            }
            assertEquals(2, centralHeaders, "the central directory lists the name twice");
        } finally {
            Files.deleteIfExists(file);
        }
    }

    @Test
    @EnabledOnOs(
            value = OS.LINUX,
            disabledReason =
                    "lists the archives with the system tar, which only the Linux leg of verify-deep has")
    void tarListsTheSameMembersAsTheFixtureWroteForWellFormedArchives() throws Exception {
        Map<String, List<String>> cases = new LinkedHashMap<>();
        Map<String, byte[]> archives = new LinkedHashMap<>();
        archives.put("flat", Archives.tar().file("ocx", DATA).tgz());
        cases.put("flat", List.of("ocx"));
        archives.put("nested", Archives.tar().dir("ocx-x/").file("ocx-x/ocx", DATA).tgz());
        cases.put("nested", List.of("ocx-x/", "ocx-x/ocx"));
        archives.put("dot", Archives.tar().file("./ocx", DATA).tgz());
        cases.put("dot", List.of("./ocx"));
        archives.put("prefix", Archives.tar().fileWithPrefix("ocx-x", "ocx", DATA).tgz());
        cases.put("prefix", List.of("ocx-x/ocx"));
        archives.put(
                "pax",
                Archives.tar().pax(Map.of("path", "renamed/ocx")).file("placeholder", DATA).tgz());
        cases.put("pax", List.of("renamed/ocx"));
        String longName = "d".repeat(70) + "/" + "f".repeat(70);
        archives.put("gnu", Archives.tar().gnuLongName(longName).file("short", DATA).tgz());
        cases.put("gnu", List.of(longName));
        archives.put("base256", Archives.tar().fileWithBase256Size("ocx", DATA).tgz());
        cases.put("base256", List.of("ocx"));
        archives.put(
                "links",
                Archives.tar().file("ocx", DATA).symlink("s", "ocx").hardLink("h", "ocx").tgz());
        cases.put("links", List.of("ocx", "s", "h"));
        archives.put("duplicate", Archives.tar().file("ocx", DATA).file("ocx", DATA).tgz());
        cases.put("duplicate", List.of("ocx", "ocx"));
        assertTrue(cases.size() >= 9);
        for (Map.Entry<String, byte[]> archive : archives.entrySet()) {
            assertEquals(
                    cases.get(archive.getKey()), tarList(archive.getValue()), archive.getKey());
        }
    }

    @Test
    void theBinariesNameTheTaskWhenAVariableIsMissing() {
        AssertionError missing =
                assertThrows(
                        AssertionError.class,
                        () -> Binaries.copy(Binaries.ACCEPT_VARIABLE, name -> null));
        assertTrue(
                String.valueOf(missing.getMessage()).contains("task test:integration"),
                missing.getMessage());
        AssertionError empty =
                assertThrows(
                        AssertionError.class,
                        () -> Binaries.copy(Binaries.REFUSED_VARIABLE, name -> ""));
        assertTrue(
                String.valueOf(empty.getMessage()).contains("task test:integration"),
                empty.getMessage());
        AssertionError noFile =
                assertThrows(
                        AssertionError.class,
                        () -> Binaries.copy(Binaries.ACCEPT_VARIABLE, name -> "/no/such/file"));
        assertTrue(
                String.valueOf(noFile.getMessage()).contains("task test:integration"),
                noFile.getMessage());
        AssertionError tagged =
                assertThrows(
                        AssertionError.class,
                        () -> Bindings.require(java.util.Set.of(Bindings.PROVISION), name -> null));
        assertTrue(
                String.valueOf(tagged.getMessage()).contains("task test:integration"),
                tagged.getMessage());
        Bindings.require(
                java.util.Set.of("unit"), name -> null); // an untagged test needs no binary
    }

    @Test
    void theGarbageBinaryIsExecutableAndNotAProgram() throws Exception {
        Path garbage = Binaries.garbage();
        assertTrue(Files.isExecutable(garbage));
        assertEquals(Binaries.binaryName(), garbage.getFileName().toString());
        byte[] bytes = Files.readAllBytes(garbage);
        assertEquals(4096, bytes.length);
        String head =
                new String(
                        bytes,
                        0,
                        Binaries.GARBAGE_INTERPRETER.length() + 2,
                        StandardCharsets.US_ASCII);
        assertEquals("#!" + Binaries.GARBAGE_INTERPRETER, head, "the interpreter line");
        assertFalse(
                Files.exists(Path.of(Binaries.GARBAGE_INTERPRETER)),
                "the interpreter must not exist");
        assertFalse(Binaries.standIn().length == 0);
        Path again = Binaries.garbage();
        assertNotEquals(garbage, again, "each call writes into its own directory");
    }
}
