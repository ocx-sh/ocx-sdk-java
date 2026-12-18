package sh.ocx.sdk.provision;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Enumeration;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import org.jspecify.annotations.Nullable;

/** The reader of the one {@code ocx.exe} member of a {@code .zip} archive (design 7.3). */
final class ZipMember {
    static final long MEMBER_CAP = 512L << 20;
    private static final int MAX_ENTRIES = 10_000;

    private ZipMember() {}

    /**
     * Copies the single accepted regular-file member to a fixed destination. No entry name is joined to a path.
     *
     * @param archive the archive file
     * @param out the file to create with {@code CREATE_NEW}; nothing is left behind on failure
     * @param acceptedNames the member names that count
     * @throws OcxProvisionException kinds {@code ARCHIVE} and {@code TOO_LARGE}
     */
    static void extract(Path archive, Path out, Set<String> acceptedNames) {
        extract(archive, out, acceptedNames, MEMBER_CAP);
    }

    /**
     * Like {@link #extract(Path, Path, Set)} with the size cap given.
     *
     * @param archive the archive file
     * @param out the file to create with {@code CREATE_NEW}; nothing is left behind on failure
     * @param acceptedNames the member names that count
     * @param memberCap the most bytes the accepted member may hold
     * @throws OcxProvisionException kinds {@code ARCHIVE} and {@code TOO_LARGE}
     */
    static void extract(Path archive, Path out, Set<String> acceptedNames, long memberCap) {
        boolean created = false;
        boolean finished = false;
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            if (zip.size() > MAX_ENTRIES) {
                throw OcxProvisionException.tooLarge("the entry count", MAX_ENTRIES, null);
            }
            @Nullable ZipEntry match = null;
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !acceptedNames.contains(entry.getName())) {
                    continue;
                }
                if (match != null) {
                    throw OcxProvisionException.archive(
                            archive, "it holds more than one ocx file", null);
                }
                match = entry;
            }
            if (match == null) {
                throw OcxProvisionException.archive(archive, "it holds no ocx file", null);
            }
            try (InputStream in =
                            new CappedInput(
                                    zip.getInputStream(match), memberCap, "the ocx member");
                    OutputStream file =
                            Files.newOutputStream(
                                    out, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                created = true;
                in.transferTo(file);
            }
            finished = true;
        } catch (EOFException | ZipException e) {
            throw OcxProvisionException.archive(
                    archive, "it is truncated or not a valid zip archive", e);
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
}
