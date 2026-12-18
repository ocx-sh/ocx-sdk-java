package sh.ocx.sdk.provision;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonArray;
import sh.ocx.sdk.json.JsonException;
import sh.ocx.sdk.json.JsonNull;
import sh.ocx.sdk.json.JsonNumber;
import sh.ocx.sdk.json.JsonObject;
import sh.ocx.sdk.json.JsonString;
import sh.ocx.sdk.json.JsonValue;

/** The dist manifest {@code dist.json}: schema 1, the channel pointers and the release rows (design 6 steps 7 and 8). */
final class Manifest {
    private static final Pattern SNAPSHOT_NAME =
            Pattern.compile("(?:.*/)?([0-9a-fA-F]{64})\\.json");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");

    private final String source;
    private final @Nullable JsonValue latest;
    private final @Nullable JsonValue latestNext;
    private final List<JsonValue> releases;

    private Manifest(
            String source,
            @Nullable JsonValue latest,
            @Nullable JsonValue latestNext,
            List<JsonValue> releases) {
        this.source = source;
        this.latest = latest;
        this.latestNext = latestNext;
        this.releases = releases;
    }

    /**
     * Parses a manifest with the strict generated JSON reader.
     *
     * @param body the bytes of the manifest
     * @param source the URL the body came from, for messages
     * @return the manifest
     * @throws OcxProvisionException kind {@code MANIFEST} for a bad document or a schema other than 1, kind {@code
     *     CHECKSUM_MISMATCH} when the URL names a digest the body does not have
     */
    // The parser message is not read: SDK-ERR-01 allows no message reads, so it is not kept as a
    // cause.
    @SuppressWarnings("UnusedException")
    static Manifest parse(byte[] body, URI source) {
        String url = source.toString();
        String path = source.getPath();
        if (path != null) {
            var name = SNAPSHOT_NAME.matcher(path);
            if (name.matches()) {
                String expected = name.group(1).toLowerCase(Locale.ROOT);
                String actual = sha256(body);
                if (!expected.equals(actual)) {
                    throw OcxProvisionException.checksumMismatch(url, expected, actual);
                }
            }
        }
        JsonValue root;
        try {
            root = Json.parseUtf8(body);
        } catch (JsonException bad) {
            throw OcxProvisionException.manifest(url, "it is not valid JSON");
        }
        if (!(root instanceof JsonObject object)) {
            throw OcxProvisionException.manifest(url, "the document is not an object");
        }
        if (!(object.get("schema") instanceof JsonNumber schema) || !"1".equals(schema.lexeme())) {
            throw OcxProvisionException.manifest(url, "the schema is not 1");
        }
        if (!(object.get("releases") instanceof JsonArray array)) {
            throw OcxProvisionException.manifest(url, "releases is not an array");
        }
        return new Manifest(url, object.get("latest"), object.get("latest_next"), array.items());
    }

    /**
     * Picks the row to download.
     *
     * @param exactVersion the exact version, or null to follow the channel pointer
     * @param channel the channel, used when no exact version is given
     * @param targets the targets of the host
     * @return the row
     * @throws OcxProvisionException kinds {@code NO_RELEASE}, {@code MANIFEST}, {@code NOT_HTTPS}, {@code
     *     URL_CREDENTIALS}, {@code UNSUPPORTED_ARCHIVE}
     */
    Row pick(@Nullable String exactVersion, Channel channel, Targets targets) {
        String version = exactVersion != null ? exactVersion : pointerVersion(channel);
        JsonObject found = find(version, targets.host());
        String fallback = targets.fallback();
        if (found == null && fallback != null) {
            found = find(version, fallback);
        }
        if (found == null) {
            throw OcxProvisionException.noRelease(
                    "version " + version + " has no row for " + targets.host());
        }
        return row(found, version);
    }

    private String pointerVersion(Channel channel) {
        JsonValue pointer = channel == Channel.NEXT ? latestNext : latest;
        String name = channel == Channel.NEXT ? "latest_next" : "latest";
        if (pointer == null || pointer instanceof JsonNull) {
            throw OcxProvisionException.noRelease("the manifest has no " + name + " release");
        }
        if (pointer instanceof JsonObject object
                && object.get("version") instanceof JsonString version) {
            return version.value();
        }
        throw OcxProvisionException.manifest(source, name + " has no version");
    }

    private @Nullable JsonObject find(String version, String target) {
        for (JsonValue release : releases) {
            if (release instanceof JsonObject object
                    && object.get("version") instanceof JsonString v
                    && v.value().equals(version)
                    && object.get("target") instanceof JsonString t
                    && t.value().equals(target)) {
                return object;
            }
        }
        return null;
    }

    // The syntax error message quotes the URL, which may hold credentials, so it is not kept as a
    // cause.
    @SuppressWarnings("UnusedException")
    private Row row(JsonObject object, String version) {
        String target = text(object, "target");
        String url = text(object, "url");
        String digest = text(object, "sha256");
        String tag = text(object, "tag");
        String filename = text(object, "filename");
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException bad) {
            throw OcxProvisionException.manifest(source, "a row url is not a URL");
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())) {
            throw OcxProvisionException.notHttps(url);
        }
        if (uri.getRawUserInfo() != null) {
            throw OcxProvisionException.urlCredentials(url);
        }
        if (!SHA256.matcher(digest).matches()) {
            throw OcxProvisionException.manifest(source, "a row sha256 is not 64 hex characters");
        }
        plainSegment(tag, "tag");
        plainSegment(filename, "filename");
        if (!filename.endsWith(".tar.gz") && !filename.endsWith(".zip")) {
            throw OcxProvisionException.unsupportedArchive(filename);
        }
        return new Row(version, target, url, digest.toLowerCase(Locale.ROOT), tag, filename);
    }

    private String text(JsonObject object, String key) {
        if (object.get(key) instanceof JsonString value) {
            return value.value();
        }
        throw OcxProvisionException.manifest(source, "a row has no string " + key);
    }

    private void plainSegment(String value, String key) {
        if (value.isEmpty()
                || value.equals(".")
                || value.equals("..")
                || value.indexOf('/') >= 0
                || value.indexOf('\\') >= 0) {
            throw OcxProvisionException.manifest(source, "a row " + key + " is not a plain name");
        }
    }

    private static String sha256(byte[] body) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }
}
