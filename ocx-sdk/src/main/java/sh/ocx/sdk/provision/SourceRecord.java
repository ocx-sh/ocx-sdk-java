package sh.ocx.sdk.provision;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonException;
import sh.ocx.sdk.json.JsonObject;
import sh.ocx.sdk.json.JsonString;
import sh.ocx.sdk.json.JsonValue;

/** The {@code source.json} of a cache entry: the archive digest, the binary digest and the display URL (design 8.2). */
final class SourceRecord {
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final long MAX_BYTES = 64 * 1024;

    private final String archiveSha256;
    private final String binarySha256;
    private final @Nullable String url;

    /**
     * Builds a record. The URL is reduced to its display form, so a record never holds a credential.
     *
     * @param archiveSha256 the archive digest, 64 lower-case hex characters
     * @param binarySha256 the binary digest, 64 lower-case hex characters
     * @param url the archive URL as given, or null
     * @throws IllegalArgumentException when a digest is not 64 lower-case hex characters
     */
    SourceRecord(String archiveSha256, String binarySha256, @Nullable String url) {
        if (!DIGEST.matcher(archiveSha256).matches() || !DIGEST.matcher(binarySha256).matches()) {
            throw new IllegalArgumentException("a digest is not 64 lower-case hex characters");
        }
        this.archiveSha256 = archiveSha256;
        this.binarySha256 = binarySha256;
        this.url = url == null ? null : DisplayUrl.of(url);
    }

    /**
     * Reads a record, tolerating unknown properties and an absent URL.
     *
     * @param file the {@code source.json} file
     * @return the record, or null when the file is absent, unreadable, malformed or holds a bad digest
     */
    static @Nullable SourceRecord read(Path file) {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(file) > MAX_BYTES) {
                return null;
            }
            if (!(Json.parseUtf8(Files.readAllBytes(file)) instanceof JsonObject root)) {
                return null;
            }
            String archive = digest(root.get("archive_sha256"));
            String binary = digest(root.get("binary_sha256"));
            if (archive == null || binary == null) {
                return null;
            }
            return new SourceRecord(
                    archive, binary, root.get("url") instanceof JsonString s ? s.value() : null);
        } catch (IOException | JsonException e) {
            return null;
        }
    }

    private static @Nullable String digest(@Nullable JsonValue value) {
        return value instanceof JsonString s && DIGEST.matcher(s.value()).matches()
                ? s.value()
                : null;
    }

    /**
     * Writes the record with the keys in the order {@code archive_sha256}, {@code binary_sha256}, {@code url}; the
     * {@code url} key is left out when the record has none. The bytes are forced to disk.
     *
     * @param file the file to create
     * @throws OcxProvisionException kind {@code IO} when the file exists or cannot be written
     */
    void write(Path file) {
        Map<String, JsonValue> members = new LinkedHashMap<>();
        members.put("archive_sha256", new JsonString(archiveSha256));
        members.put("binary_sha256", new JsonString(binarySha256));
        if (url != null) {
            members.put("url", new JsonString(url));
        }
        ByteBuffer bytes = ByteBuffer.wrap(Json.writeUtf8(new JsonObject(members)));
        try (FileChannel channel =
                FileChannel.open(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            while (bytes.hasRemaining()) {
                channel.write(bytes);
            }
            channel.force(true);
        } catch (IOException e) {
            throw OcxProvisionException.io("cannot write the source record: " + e, file, e);
        }
    }

    /**
     * Returns the digest of the archive the entry was built from.
     *
     * @return lower-case hex
     */
    String archiveSha256() {
        return archiveSha256;
    }

    /**
     * Returns the digest of the binary.
     *
     * @return lower-case hex
     */
    String binarySha256() {
        return binarySha256;
    }

    /**
     * Returns the display URL of the archive.
     *
     * @return the URL, or null when the record has none
     */
    @Nullable String url() {
        return url;
    }
}
