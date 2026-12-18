package sh.ocx.sdk.provision;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/** The {@code source.json} of a cache entry: the archive digest, the binary digest and the display URL (design 8.2). */
final class SourceRecord {
    SourceRecord(String archiveSha256, String binarySha256, @Nullable String url) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Reads a record, tolerating unknown properties and an absent URL.
     *
     * @param file the {@code source.json} file
     * @return the record, or null when the file is absent, unreadable, malformed or holds a bad digest
     */
    static @Nullable SourceRecord read(Path file) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Writes the record with the keys in the order {@code archive_sha256}, {@code binary_sha256}, {@code url}.
     *
     * @param file the file to create
     */
    void write(Path file) {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the digest of the archive the entry was built from.
     *
     * @return lower-case hex
     */
    String archiveSha256() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the digest of the binary.
     *
     * @return lower-case hex
     */
    String binarySha256() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Returns the display URL of the archive.
     *
     * @return the URL, or null when the record has none
     */
    @Nullable String url() {
        String pipeline = "P3";
        throw Provision.notImplemented(pipeline);
    }
}
