package sh.ocx.sdk.provision;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;
import org.jspecify.annotations.Nullable;

/** The reader of the one {@code ocx} member of a {@code .tar.gz} archive (design 7.2). */
final class TarGzMember {
    private static final int BLOCK = 512;
    static final long STREAM_CAP = 576L << 20;
    static final long MEMBER_CAP = 512L << 20;
    private static final int MAX_ENTRIES = 10_000;
    private static final int PAX_CAP = 1 << 20;
    private static final int LONG_NAME_CAP = 64 << 10;

    private TarGzMember() {}

    /**
     * Copies the single accepted regular-file member to a fixed destination. No entry name is joined to a path.
     *
     * @param archive the archive file
     * @param out the file to create with {@code CREATE_NEW}; nothing is left behind on failure
     * @param acceptedNames the member names that count, after the leading {@code ./} is stripped
     * @throws OcxProvisionException kinds {@code ARCHIVE} and {@code TOO_LARGE}
     */
    static void extract(Path archive, Path out, Set<String> acceptedNames) {
        extract(archive, out, acceptedNames, STREAM_CAP, MEMBER_CAP);
    }

    /**
     * Like {@link #extract(Path, Path, Set)} with the two size caps given.
     *
     * @param archive the archive file
     * @param out the file to create with {@code CREATE_NEW}; nothing is left behind on failure
     * @param acceptedNames the member names that count, after the leading {@code ./} is stripped
     * @param streamCap the most bytes the decompressed archive may hold
     * @param memberCap the most bytes the accepted member may hold
     * @throws OcxProvisionException kinds {@code ARCHIVE} and {@code TOO_LARGE}
     */
    static void extract(
            Path archive, Path out, Set<String> acceptedNames, long streamCap, long memberCap) {
        boolean created = false;
        boolean finished = false;
        try {
            try (InputStream raw = Files.newInputStream(archive);
                    InputStream in =
                            new CappedInput(
                                    new GZIPInputStream(new BufferedInputStream(raw)),
                                    streamCap,
                                    "the decompressed archive")) {
                byte[] buffer = new byte[1 << 16];
                byte[] block = new byte[BLOCK];
                boolean matched = false;
                @Nullable String pendingName = null;
                for (int entries = 0; ; entries++) {
                    readFully(in, block, BLOCK);
                    if (isZero(block)) {
                        break;
                    }
                    if (entries >= MAX_ENTRIES) {
                        throw OcxProvisionException.tooLarge("the entry count", MAX_ENTRIES, null);
                    }
                    verifyChecksum(block);
                    long size = size(block);
                    String name = name(block);
                    char type = (char) (block[156] & 0xff);
                    if (type == 'x' || type == 'g' || type == 'L' || type == 'K') {
                        if (type == 'g') {
                            skip(in, size, buffer);
                        } else {
                            byte[] body =
                                    readBody(
                                            in,
                                            size,
                                            type == 'x' ? PAX_CAP : LONG_NAME_CAP,
                                            type == 'x' ? "a pax header" : "a long name");
                            if (type == 'x') {
                                String path = paxPath(body);
                                pendingName = path != null ? path : pendingName;
                            } else if (type == 'L') {
                                pendingName = cString(body, 0, body.length);
                            }
                        }
                        skip(in, (BLOCK - size % BLOCK) % BLOCK, buffer);
                        continue;
                    }
                    if (pendingName != null) {
                        name = pendingName;
                        pendingName = null;
                    }
                    if ((type == '0' || type == '\0') && accepted(name, acceptedNames)) {
                        if (matched) {
                            throw OcxProvisionException.archive(
                                    archive, "it holds more than one ocx file", null);
                        }
                        matched = true;
                        if (size > memberCap) {
                            throw OcxProvisionException.tooLarge("the ocx member", memberCap, null);
                        }
                        try (OutputStream file =
                                Files.newOutputStream(
                                        out,
                                        StandardOpenOption.CREATE_NEW,
                                        StandardOpenOption.WRITE)) {
                            created = true;
                            copy(
                                    new CappedInput(in, memberCap, "the ocx member"),
                                    file,
                                    size,
                                    buffer);
                        }
                    } else {
                        skip(in, size, buffer);
                    }
                    skip(in, (BLOCK - size % BLOCK) % BLOCK, buffer);
                }
                if (!matched) {
                    throw OcxProvisionException.archive(archive, "it holds no ocx file", null);
                }
            }
            if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(out, PosixFilePermissions.fromString("rwxr-xr-x"));
            }
            finished = true;
        } catch (EOFException | ZipException e) {
            throw OcxProvisionException.archive(archive, "it is truncated or not gzip data", e);
        } catch (IOException e) {
            throw OcxProvisionException.io("the archive could not be extracted", archive, e);
        } finally {
            if (!finished) {
                cleanup(out, created);
            }
        }
    }

    private static void cleanup(Path out, boolean created) {
        if (created) {
            try {
                Files.deleteIfExists(out);
            } catch (IOException ignored) {
                // the original failure is the one to report
            }
        }
    }

    private static void readFully(InputStream in, byte[] buffer, int length) throws IOException {
        int done = 0;
        while (done < length) {
            int n = in.read(buffer, done, length - done);
            if (n < 0) {
                throw new EOFException("tar stream ends inside a block");
            }
            done += n;
        }
    }

    private static void skip(InputStream in, long count, byte[] buffer) throws IOException {
        for (long left = count; left > 0; ) {
            int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
            if (n < 0) {
                throw new EOFException("tar stream ends inside a member");
            }
            left -= n;
        }
    }

    private static byte[] readBody(InputStream in, long size, int cap, String what)
            throws IOException {
        if (size > cap) {
            throw OcxProvisionException.tooLarge(what, cap, null);
        }
        byte[] body = new byte[(int) size];
        readFully(in, body, body.length);
        return body;
    }

    /**
     * Reads the records {@code <len> <key>=<value>\n} by their declared length. Returns the {@code path} value, or
     * null. A {@code size} or {@code GNU.sparse.*} key is refused; every other key is skipped unparsed.
     */
    private static @Nullable String paxPath(byte[] body) {
        @Nullable String path = null;
        int pos = 0;
        while (pos < body.length) {
            int i = pos;
            long length = 0;
            while (i < body.length && body[i] >= '0' && body[i] <= '9' && i - pos < 8) {
                length = length * 10 + (body[i] - '0');
                i++;
            }
            if (i == pos || i >= body.length || body[i] != ' ' || length == 0) {
                throw OcxProvisionException.archive(null, "bad pax record length", null);
            }
            long end = pos + length;
            if (end > body.length || end < i + 2 || body[(int) end - 1] != '\n') {
                throw OcxProvisionException.archive(null, "bad pax record length", null);
            }
            int eq = i + 1;
            while (eq < end - 1 && body[eq] != '=') {
                eq++;
            }
            if (eq >= end - 1) {
                throw OcxProvisionException.archive(null, "pax record has no key", null);
            }
            String key = new String(body, i + 1, eq - i - 1, StandardCharsets.UTF_8);
            if (key.equals("size") || key.startsWith("GNU.sparse.")) {
                throw OcxProvisionException.archive(
                        null, "pax size records are not supported", null);
            }
            if (key.equals("path")) {
                path = new String(body, eq + 1, (int) end - 1 - eq - 1, StandardCharsets.UTF_8);
            }
            pos = (int) end;
        }
        return path;
    }

    private static void copy(InputStream in, OutputStream file, long size, byte[] buffer)
            throws IOException {
        for (long left = size; left > 0; ) {
            int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
            if (n < 0) {
                throw new EOFException("tar stream ends inside a member");
            }
            file.write(buffer, 0, n);
            left -= n;
        }
    }

    private static boolean isZero(byte[] block) {
        for (byte b : block) {
            if (b != 0) {
                return false;
            }
        }
        return true;
    }

    private static void verifyChecksum(byte[] block) {
        long sum = 0;
        for (int i = 0; i < BLOCK; i++) {
            sum += i >= 148 && i < 156 ? ' ' : block[i] & 0xff;
        }
        if (sum != octal(block, 148, 8, "checksum")) {
            throw OcxProvisionException.archive(null, "it is not a tar archive", null);
        }
    }

    private static long size(byte[] block) {
        if ((block[124] & 0x80) != 0) {
            throw OcxProvisionException.archive(null, "unsupported size encoding", null);
        }
        return octal(block, 124, 12, "size");
    }

    private static long octal(byte[] block, int offset, int length, String field) {
        long value = 0;
        int i = offset;
        int end = offset + length;
        while (i < end && block[i] == ' ') {
            i++;
        }
        for (; i < end && block[i] >= '0' && block[i] <= '7'; i++) {
            value = (value << 3) | (block[i] - '0');
        }
        for (; i < end; i++) {
            if (block[i] != 0 && block[i] != ' ') {
                throw OcxProvisionException.archive(null, "bad tar " + field + " field", null);
            }
        }
        return value;
    }

    /** The name field alone, plus the prefix only for POSIX ustar ({@code ustar\0} {@code 00}). */
    private static String name(byte[] block) {
        String name = cString(block, 0, 100);
        boolean posix =
                "ustar".equals(cString(block, 257, 6)) && block[263] == '0' && block[264] == '0';
        String prefix = posix ? cString(block, 345, 155) : "";
        return prefix.isEmpty() ? name : prefix + "/" + name;
    }

    private static String cString(byte[] block, int offset, int length) {
        int end = offset;
        while (end < offset + length && block[end] != 0) {
            end++;
        }
        return new String(block, offset, end - offset, StandardCharsets.UTF_8);
    }

    private static boolean accepted(String name, Set<String> acceptedNames) {
        String stripped = name;
        while (stripped.startsWith("./")) {
            stripped = stripped.substring(2);
        }
        return acceptedNames.contains(stripped);
    }
}
