package sh.ocx.sdk.provision.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes tar, gzip and zip archives byte by byte, with the 512-byte headers, the octal fields and the checksum rule
 * done here by hand, so a test archive never depends on the reader under test. A builder can also write what a
 * well-behaved tool never writes: pax records of any shape, GNU long names, a ustar prefix, a base-256 size, links,
 * duplicates and a stream cut short.
 */
public final class Archives {
    private static final int BLOCK = 512;

    private Archives() {}

    /**
     * Starts a tar builder.
     *
     * @return an empty builder
     */
    public static TarBuilder tar() {
        return new TarBuilder();
    }

    /**
     * Compresses bytes with gzip.
     *
     * @param data the bytes
     * @return the gzip stream
     */
    public static byte[] gzip(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    /**
     * Writes a gzip-compressed tar with one regular member of the given size, made of zero bytes, without holding it
     * in memory. A 513 MiB member costs well under 1 MiB on disk.
     *
     * @param target the file to write
     * @param memberName the member name
     * @param size the member size in bytes
     * @throws IOException when the file cannot be written
     */
    public static void writeTgzOfZeros(Path target, String memberName, long size)
            throws IOException {
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(target), 1 << 16)) {
            out.write(header(memberName, "", size, false, '0', "", false, 0644));
            byte[] zeros = new byte[1 << 16];
            long left = size;
            while (left > 0) {
                int n = (int) Math.min(zeros.length, left);
                out.write(zeros, 0, n);
                left -= n;
            }
            out.write(new byte[(int) ((BLOCK - size % BLOCK) % BLOCK)]);
            out.write(new byte[2 * BLOCK]);
        }
    }

    /**
     * Writes a gzip-compressed tar of two regular members without holding the first in memory: a member of zero
     * bytes, then a member with the given content, then the end marker.
     *
     * @param target the file to write
     * @param zeroName the name of the first member
     * @param zeroSize the size of the first member in bytes
     * @param name the name of the second member
     * @param data the content of the second member
     * @throws IOException when the file cannot be written
     */
    public static void writeTgzOfZerosThenFile(
            Path target, String zeroName, long zeroSize, String name, byte[] data)
            throws IOException {
        try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(target), 1 << 16)) {
            out.write(header(zeroName, "", zeroSize, false, '0', "", false, 0644));
            byte[] zeros = new byte[1 << 16];
            for (long left = zeroSize; left > 0; ) {
                int n = (int) Math.min(zeros.length, left);
                out.write(zeros, 0, n);
                left -= n;
            }
            out.write(new byte[(int) ((BLOCK - zeroSize % BLOCK) % BLOCK)]);
            out.write(header(name, "", data.length, false, '0', "", false, 0644));
            out.write(data);
            out.write(new byte[(BLOCK - data.length % BLOCK) % BLOCK]);
            out.write(new byte[2 * BLOCK]);
        }
    }

    /**
     * Writes a zip with one entry of zero bytes, without holding the entry in memory. The entry size is not known when
     * the entry starts, so the writer records it after the data and the central directory holds the true size.
     *
     * @param target the file to write
     * @param name the entry name
     * @param size the entry size in bytes
     * @throws IOException when the file cannot be written
     */
    public static void writeZipOfZeros(Path target, String name, long size) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target))) {
            zip.putNextEntry(new ZipEntry(name));
            byte[] zeros = new byte[1 << 16];
            for (long left = size; left > 0; ) {
                int n = (int) Math.min(zeros.length, left);
                zip.write(zeros, 0, n);
                left -= n;
            }
            zip.closeEntry();
        }
    }

    /**
     * Returns a zip whose central directory and local headers state another uncompressed size than the data holds.
     *
     * @param zip a zip with one entry
     * @param declared the size to state
     * @return the zip bytes
     */
    public static byte[] zipWithDeclaredSize(byte[] zip, long declared) {
        byte[] copy = zip.clone();
        patchZipField(copy, 0x04034b50, 22, declared);
        patchZipField(copy, 0x02014b50, 24, declared);
        return copy;
    }

    /**
     * Returns a zip whose central directory states a compressed size of half the true one, so the entry data ends
     * inside the compressed stream as far as a reader that trusts the directory can tell.
     *
     * @param zip a zip with one entry
     * @return the zip bytes
     */
    public static byte[] zipWithHalfTheCompressedSize(byte[] zip) {
        byte[] copy = zip.clone();
        int header = findSignature(copy, 0x02014b50);
        long size = readLe32(copy, header + 20);
        patchZipField(copy, 0x02014b50, 20, size / 2);
        return copy;
    }

    private static void patchZipField(byte[] zip, int signature, int offset, long value) {
        int header = findSignature(zip, signature);
        for (int i = 0; i < 4; i++) {
            zip[header + offset + i] = (byte) (value >>> (8 * i));
        }
    }

    private static long readLe32(byte[] bytes, int offset) {
        long value = 0;
        for (int i = 3; i >= 0; i--) {
            value = (value << 8) | (bytes[offset + i] & 0xff);
        }
        return value;
    }

    private static int findSignature(byte[] bytes, int signature) {
        for (int i = 0; i + 4 <= bytes.length; i++) {
            if (readLe32(bytes, i) == (signature & 0xffffffffL)) {
                return i;
            }
        }
        throw new IllegalArgumentException("no zip header with that signature");
    }

    /**
     * Starts a zip builder.
     *
     * @return an empty builder
     */
    public static ZipBuilder zip() {
        return new ZipBuilder();
    }

    /** Builds a zip archive. */
    public static final class ZipBuilder {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final ZipOutputStream zip = new ZipOutputStream(bytes);

        private ZipBuilder() {}

        /**
         * Adds a regular entry.
         *
         * @param name the entry name
         * @param data the content
         * @return this builder
         */
        public ZipBuilder file(String name, byte[] data) {
            try {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(data);
                zip.closeEntry();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return this;
        }

        /**
         * Adds a directory entry.
         *
         * @param name the entry name; a trailing slash is added when missing
         * @return this builder
         */
        public ZipBuilder dir(String name) {
            try {
                zip.putNextEntry(new ZipEntry(name.endsWith("/") ? name : name + "/"));
                zip.closeEntry();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return this;
        }

        /**
         * Returns the archive.
         *
         * @return the zip bytes
         */
        public byte[] build() {
            try {
                zip.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return bytes.toByteArray();
        }
    }

    /**
     * Returns a zip whose central directory lists the same name twice. The second entry is written under a
     * same-length placeholder name that is then overwritten in the local header and the central directory.
     *
     * @param name the repeated name, at least one character long
     * @param first the content of the first entry
     * @param second the content of the second entry
     * @return the zip bytes
     */
    public static byte[] zipWithRepeatedName(String name, byte[] first, byte[] second) {
        String placeholder =
                name.substring(0, name.length() - 1) + (name.endsWith("#") ? "%" : "#");
        byte[] zip = zip().file(name, first).file(placeholder, second).build();
        byte[] from = placeholder.getBytes(StandardCharsets.UTF_8);
        byte[] to = name.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i + from.length <= zip.length; i++) {
            if (Arrays.equals(zip, i, i + from.length, from, 0, from.length)) {
                System.arraycopy(to, 0, zip, i, to.length);
            }
        }
        return zip;
    }

    /** Builds a tar archive. */
    public static final class TarBuilder {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        private TarBuilder() {}

        /**
         * Adds a regular file.
         *
         * @param name the member name, shorter than 101 bytes
         * @param data the content
         * @return this builder
         */
        public TarBuilder file(String name, byte[] data) {
            return entry(header(name, "", data.length, false, '0', "", false, 0644), data);
        }

        /**
         * Adds a regular file whose header size differs from its payload, as a pax {@code size} record overrides.
         *
         * @param name the member name
         * @param headerSize the size written in the header
         * @param data the payload that follows the header
         * @return this builder
         */
        public TarBuilder fileWithHeaderSize(String name, long headerSize, byte[] data) {
            return entry(header(name, "", headerSize, false, '0', "", false, 0644), data);
        }

        /**
         * Adds a regular file with its size in base-256 (a high bit set in the first byte of the size field).
         *
         * @param name the member name
         * @param data the content
         * @return this builder
         */
        public TarBuilder fileWithBase256Size(String name, byte[] data) {
            return entry(header(name, "", data.length, true, '0', "", false, 0644), data);
        }

        /**
         * Adds a regular file named through the ustar prefix field.
         *
         * @param prefix the directory part, up to 155 bytes
         * @param name the name part, up to 100 bytes
         * @param data the content
         * @return this builder
         */
        public TarBuilder fileWithPrefix(String prefix, String name, byte[] data) {
            return entry(header(name, prefix, data.length, false, '0', "", false, 0644), data);
        }

        /**
         * Adds a directory.
         *
         * @param name the member name, ending in a slash
         * @return this builder
         */
        public TarBuilder dir(String name) {
            return entry(header(name, "", 0, false, '5', "", false, 0755), new byte[0]);
        }

        /**
         * Adds a symbolic link.
         *
         * @param name the member name
         * @param target the link target
         * @return this builder
         */
        public TarBuilder symlink(String name, String target) {
            return entry(header(name, "", 0, false, '2', target, false, 0777), new byte[0]);
        }

        /**
         * Adds a hard link.
         *
         * @param name the member name
         * @param target the name of the member it links to
         * @return this builder
         */
        public TarBuilder hardLink(String name, String target) {
            return entry(header(name, "", 0, false, '1', target, false, 0644), new byte[0]);
        }

        /**
         * Adds a pax extended header that applies to the next member, with well-formed records.
         *
         * @param records the records, in order
         * @return this builder
         */
        public TarBuilder pax(Map<String, String> records) {
            StringBuilder text = new StringBuilder();
            for (Map.Entry<String, String> record : records.entrySet()) {
                text.append(paxRecord(record.getKey(), record.getValue()));
            }
            return rawPax(text.toString());
        }

        /**
         * Adds a pax extended header with the given text as its payload, so a test can write a record whose length is
         * not the length of the record.
         *
         * @param payload the payload text
         * @return this builder
         */
        public TarBuilder rawPax(String payload) {
            byte[] data = payload.getBytes(StandardCharsets.UTF_8);
            return entry(header("PaxHeader/x", "", data.length, false, 'x', "", false, 0644), data);
        }

        /**
         * Adds a GNU {@code L} entry that gives the name of the next member.
         *
         * @param longName the name
         * @return this builder
         */
        public TarBuilder gnuLongName(String longName) {
            byte[] data = (longName + "\0").getBytes(StandardCharsets.UTF_8);
            return entry(
                    header("././@LongLink", "", data.length, false, 'L', "", true, 0644), data);
        }

        /**
         * Returns the archive as the tar stream, with the two zero blocks that end it.
         *
         * @return the bytes
         */
        public byte[] tarBytes() {
            byte[] body = bytes.toByteArray();
            return Arrays.copyOf(body, body.length + 2 * BLOCK);
        }

        /**
         * Returns the first bytes of the archive, with no end marker, as a stream cut short.
         *
         * @param keep how many bytes to keep
         * @return the bytes
         */
        public byte[] truncated(int keep) {
            return Arrays.copyOf(bytes.toByteArray(), Math.min(keep, bytes.size()));
        }

        /**
         * Returns the archive as a gzip stream.
         *
         * @return the bytes
         */
        public byte[] tgz() {
            return gzip(tarBytes());
        }

        private TarBuilder entry(byte[] header, byte[] data) {
            bytes.writeBytes(header);
            bytes.writeBytes(data);
            bytes.writeBytes(new byte[(BLOCK - data.length % BLOCK) % BLOCK]);
            return this;
        }
    }

    /** One pax record: the decimal length of the whole record, a space, {@code key=value} and a newline. */
    public static String paxRecordForTest(String key, String value) {
        return paxRecord(key, value);
    }

    static String paxRecord(String key, String value) {
        String rest = " " + key + "=" + value + "\n";
        int length = rest.getBytes(StandardCharsets.UTF_8).length;
        int digits = Integer.toString(length).length();
        // The length counts its own digits; one more digit can be needed when the sum crosses a
        // power of ten.
        if (Integer.toString(length + digits).length() > digits) {
            digits++;
        }
        return (length + digits) + rest;
    }

    private static byte[] header(
            String name,
            String prefix,
            long size,
            boolean base256,
            char type,
            String linkName,
            boolean gnuMagic,
            int mode) {
        byte[] block = new byte[BLOCK];
        text(block, 0, 100, name);
        octal(block, 100, 8, mode);
        octal(block, 108, 8, 0);
        octal(block, 116, 8, 0);
        if (base256) {
            block[124] = (byte) 0x80;
            for (int i = 0; i < 8; i++) {
                block[135 - i] = (byte) (size >>> (8 * i));
            }
        } else {
            octal(block, 124, 12, size);
        }
        octal(block, 136, 12, 0);
        block[156] = (byte) type;
        text(block, 157, 100, linkName);
        byte[] magic =
                (gnuMagic ? "ustar  \0" : "ustar\0" + "00").getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(magic, 0, block, 257, magic.length);
        text(block, 345, 155, prefix);
        // The checksum is the sum of every header byte with the checksum field read as eight
        // spaces.
        Arrays.fill(block, 148, 156, (byte) ' ');
        long sum = 0;
        for (byte b : block) {
            sum += b & 0xff;
        }
        byte[] digits = String.format(Locale.ROOT, "%06o", sum).getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(digits, 0, block, 148, 6);
        block[154] = 0;
        block[155] = ' ';
        return block;
    }

    private static void text(byte[] block, int offset, int length, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        System.arraycopy(bytes, 0, block, offset, Math.min(bytes.length, length));
    }

    private static void octal(byte[] block, int offset, int length, long value) {
        String digits = String.format(Locale.ROOT, "%0" + (length - 1) + "o", value);
        System.arraycopy(digits.getBytes(StandardCharsets.US_ASCII), 0, block, offset, length - 1);
    }
}
