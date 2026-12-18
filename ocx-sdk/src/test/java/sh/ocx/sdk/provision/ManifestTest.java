package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;

/** C-216, C-217: the dist manifest, its rows and the checks of design 6 steps 7 and 8. */
class ManifestTest {
    private static final String DIGEST = "ab".repeat(32);
    private static final URI SOURCE = URI.create("https://setup.example/dist.json");
    private static final Targets LINUX = targets("Linux");
    private static final Targets WINDOWS = targets("Windows 11");

    private static Targets targets(String os) {
        return Objects.requireNonNull(Targets.of(os, "amd64", path -> false));
    }

    private static String release(String version, String target, String extra) {
        return "{\"version\":\""
                + version
                + "\",\"channel\":\"stable\",\"tag\":\"v"
                + version
                + "\",\"target\":\""
                + target
                + "\",\"filename\":\"ocx-"
                + target
                + ".tar.gz\",\"sha256\":\""
                + DIGEST
                + "\",\"url\":\"https://dl.example/v"
                + version
                + "/ocx-"
                + target
                + ".tar.gz\""
                + extra
                + "}";
    }

    private static String doc(
            @Nullable String latest, @Nullable String latestNext, String... releases) {
        StringBuilder text = new StringBuilder("{\"schema\":1");
        if (latest != null) {
            text.append(",\"latest\":").append(latest);
        }
        if (latestNext != null) {
            text.append(",\"latest_next\":").append(latestNext);
        }
        text.append(",\"releases\":[").append(String.join(",", releases)).append("]}");
        return text.toString();
    }

    private static Manifest parse(String text) {
        return Manifest.parse(text.getBytes(StandardCharsets.UTF_8), SOURCE);
    }

    private static Kind kind(Runnable action) {
        return assertThrows(OcxProvisionException.class, action::run).getKind();
    }

    private static Row pickFrom(String text) {
        return parse(text).pick("1.0.0", Channel.STABLE, LINUX);
    }

    private static String linuxRow(String extra) {
        return release("1.0.0", "x86_64-unknown-linux-gnu", extra);
    }

    @Test
    void picksTheExactVersionAndHostRow() {
        Row row =
                parse(
                                doc(
                                        null,
                                        null,
                                        release("0.9.0", "x86_64-unknown-linux-gnu", ""),
                                        linuxRow("")))
                        .pick("1.0.0", Channel.STABLE, LINUX);
        assertEquals("1.0.0", row.version());
        assertEquals("x86_64-unknown-linux-gnu", row.target());
        assertEquals(DIGEST, row.sha256());
        assertEquals("v1.0.0", row.tag());
        assertEquals("ocx-x86_64-unknown-linux-gnu.tar.gz", row.filename());
        assertEquals("https://dl.example/v1.0.0/ocx-x86_64-unknown-linux-gnu.tar.gz", row.url());
    }

    @Test
    void stableChannelFollowsLatestAndNextFollowsLatestNext() {
        String text =
                doc(
                        "{\"version\":\"1.0.0\",\"channel\":\"stable\"}",
                        "{\"version\":\"1.1.0\",\"channel\":\"next\"}",
                        linuxRow(""),
                        release("1.1.0", "x86_64-unknown-linux-gnu", ""));
        assertEquals("1.0.0", parse(text).pick(null, Channel.STABLE, LINUX).version());
        assertEquals("1.1.0", parse(text).pick(null, Channel.NEXT, LINUX).version());
        assertEquals("1.0.0", parse(text).pick("1.0.0", Channel.NEXT, LINUX).version());
    }

    @Test
    void nullLatestNextIsNoRelease() {
        String text = doc("{\"version\":\"1.0.0\"}", "null", linuxRow(""));
        assertEquals(Kind.NO_RELEASE, kind(() -> parse(text).pick(null, Channel.NEXT, LINUX)));
        assertEquals("1.0.0", parse(text).pick(null, Channel.STABLE, LINUX).version());
    }

    @Test
    void nullLatestIsNoRelease() {
        String text = doc("null", null);
        assertEquals(Kind.NO_RELEASE, kind(() -> parse(text).pick(null, Channel.STABLE, LINUX)));
    }

    @Test
    void absentLatestNextIsUnsetNotAnError() {
        String text = doc("{\"version\":\"1.0.0\"}", null, linuxRow(""));
        assertEquals("1.0.0", parse(text).pick(null, Channel.STABLE, LINUX).version());
        assertEquals(Kind.NO_RELEASE, kind(() -> parse(text).pick(null, Channel.NEXT, LINUX)));
    }

    @Test
    void unknownPropertiesAreIgnored() {
        String plain = doc("{\"version\":\"1.0.0\"}", null, linuxRow(""));
        String noisy =
                "{\"schema\":1,\"future\":{\"a\":[1,2]},\"latest\":{\"version\":\"1.0.0\",\"extra\":true},"
                        + "\"releases\":["
                        + linuxRow(",\"later\":null,\"size\":12")
                        + "]}";
        Row expected = parse(plain).pick(null, Channel.STABLE, LINUX);
        Row actual = parse(noisy).pick(null, Channel.STABLE, LINUX);
        assertEquals(expected, actual);
        assertEquals(Kind.NO_RELEASE, kind(() -> parse(noisy).pick(null, Channel.NEXT, LINUX)));
    }

    @Test
    void schemaMustBeOne() {
        for (String text :
                new String[] {
                    "{\"schema\":2,\"releases\":[]}",
                    "{\"schema\":\"1\",\"releases\":[]}",
                    "{\"releases\":[]}",
                    "{\"schema\":1.5,\"releases\":[]}",
                }) {
            assertEquals(Kind.MANIFEST, kind(() -> parse(text)), text);
        }
    }

    @Test
    void notAnObjectOrNoReleasesIsManifest() {
        for (String text :
                new String[] {
                    "[]",
                    "\"x\"",
                    "not json",
                    "",
                    "{\"schema\":1}",
                    "{\"schema\":1,\"releases\":{}}"
                }) {
            assertEquals(Kind.MANIFEST, kind(() -> parse(text)), text);
        }
    }

    @Test
    void exactVersionAbsentIsNoRelease() {
        String text = doc(null, null, linuxRow(""));
        assertEquals(Kind.NO_RELEASE, kind(() -> parse(text).pick("2.0.0", Channel.STABLE, LINUX)));
    }

    @Test
    void pointerToVersionWithoutRowIsNoRelease() {
        String text = doc("{\"version\":\"3.0.0\"}", null, linuxRow(""));
        assertEquals(Kind.NO_RELEASE, kind(() -> parse(text).pick(null, Channel.STABLE, LINUX)));
    }

    @Test
    void rowOfAnotherTargetIsNoRelease() {
        String text = doc(null, null, release("1.0.0", "aarch64-apple-darwin", ""));
        assertEquals(Kind.NO_RELEASE, kind(() -> parse(text).pick("1.0.0", Channel.STABLE, LINUX)));
    }

    @Test
    void windowsPrefersGnullvmThenFallsBackToMsvc() {
        String gnullvm = release("1.0.0", "x86_64-pc-windows-gnullvm", "");
        String msvc = release("1.0.0", "x86_64-pc-windows-msvc", "");
        assertEquals(
                "x86_64-pc-windows-gnullvm",
                parse(doc(null, null, msvc, gnullvm))
                        .pick("1.0.0", Channel.STABLE, WINDOWS)
                        .target());
        assertEquals(
                "x86_64-pc-windows-msvc",
                parse(doc(null, null, msvc)).pick("1.0.0", Channel.STABLE, WINDOWS).target());
    }

    @Test
    void httpRowUrlIsNotHttps() {
        String text =
                doc(null, null, linuxRow("").replace("https://dl.example", "http://dl.example"));
        assertEquals(Kind.NOT_HTTPS, kind(() -> pickFrom(text)));
    }

    @Test
    void credentialsInRowUrlAreRefusedAndNotEchoed() {
        String text =
                doc(
                        null,
                        null,
                        linuxRow("")
                                .replace("https://dl.example", "https://bob:s3cret@dl.example"));
        OcxProvisionException failure =
                assertThrows(OcxProvisionException.class, () -> pickFrom(text));
        assertEquals(Kind.URL_CREDENTIALS, failure.getKind());
        assertFalse(String.valueOf(failure.getMessage()).contains("s3cret"));
        assertFalse(String.valueOf(failure.getMessage()).contains("bob"));
    }

    @Test
    void digestOfWrongLengthOrAlphabetIsManifest() {
        for (String bad :
                new String[] {"ab".repeat(31) + "a", "ab".repeat(33), "zz".repeat(32), ""}) {
            String text = doc(null, null, linuxRow("").replace(DIGEST, bad));
            assertEquals(Kind.MANIFEST, kind(() -> pickFrom(text)), bad);
        }
    }

    @Test
    void upperCaseDigestIsLowerCased() {
        String text =
                doc(
                        null,
                        null,
                        linuxRow("").replace(DIGEST, DIGEST.toUpperCase(java.util.Locale.ROOT)));
        assertEquals(DIGEST, pickFrom(text).sha256());
    }

    @Test
    void tagAndFilenameMustBePlainSegments() {
        for (String bad :
                new String[] {
                    "../x", ".", "..", "a/b", "a\\b", "", "v1 0", "v1?x", "v1#x", "v1%zz", "v1%2e"
                }) {
            String tag =
                    linuxRow("")
                            .replace(
                                    "\"tag\":\"v1.0.0\"",
                                    "\"tag\":\"" + bad.replace("\\", "\\\\") + "\"");
            assertEquals(Kind.MANIFEST, kind(() -> pickFrom(doc(null, null, tag))), "tag " + bad);
            String name =
                    linuxRow("")
                            .replace(
                                    "\"filename\":\"ocx-x86_64-unknown-linux-gnu.tar.gz\"",
                                    "\"filename\":\"" + bad.replace("\\", "\\\\") + "\"");
            assertEquals(
                    Kind.MANIFEST, kind(() -> pickFrom(doc(null, null, name))), "filename " + bad);
        }
    }

    @Test
    void aRowUrlWithoutAHostIsNotHttps() {
        for (String bad : new String[] {"https:///x", "https://bad_host_/x"}) {
            String text =
                    doc(
                            null,
                            null,
                            linuxRow("")
                                    .replace(
                                            "https://dl.example/v1.0.0/ocx-x86_64-unknown-linux-gnu.tar.gz",
                                            bad));
            assertEquals(Kind.NOT_HTTPS, kind(() -> pickFrom(text)), bad);
        }
    }

    @Test
    void anUnparsableRowUrlKeepsNeitherCauseNorSecret() {
        String text =
                doc(
                        null,
                        null,
                        linuxRow("").replace("https://dl.example", "https://bob:s3cret@dl ex"));
        OcxProvisionException failure =
                assertThrows(OcxProvisionException.class, () -> pickFrom(text));
        assertEquals(null, failure.getCause());
        assertFalse(String.valueOf(failure.getMessage()).contains("s3cret"));
    }

    @Test
    void aBodyThatIsNotJsonKeepsTheParserErrorAsCause() {
        OcxProvisionException failure =
                assertThrows(
                        OcxProvisionException.class,
                        () -> Manifest.parse("{".getBytes(StandardCharsets.UTF_8), SOURCE));
        assertEquals(Kind.MANIFEST, failure.getKind());
        assertTrue(failure.getCause() instanceof sh.ocx.sdk.json.JsonException);
    }

    @Test
    void unsupportedArchiveNameIsRefused() {
        for (String bad : new String[] {"ocx.tar.xz", "ocx.tgz", "ocx.7z", "ocx"}) {
            String text =
                    doc(
                            null,
                            null,
                            linuxRow("")
                                    .replace(
                                            "ocx-x86_64-unknown-linux-gnu.tar.gz\",\"sha",
                                            bad + "\",\"sha"));
            assertEquals(Kind.UNSUPPORTED_ARCHIVE, kind(() -> pickFrom(text)), bad);
        }
        String zip = doc(null, null, linuxRow("").replace("gnu.tar.gz\",\"sha", "gnu.zip\",\"sha"));
        assertTrue(pickFrom(zip).filename().endsWith(".zip"));
    }

    @Test
    void duplicateKeyIsRefusedByTheStrictReader() {
        String text = doc(null, null, linuxRow(",\"sha256\":\"" + "cd".repeat(32) + "\""));
        assertEquals(Kind.MANIFEST, kind(() -> parse(text)));
    }

    @Test
    void rowWithoutRequiredStringIsManifest() {
        String text = doc(null, null, linuxRow("").replace("\"url\":", "\"urls\":"));
        assertEquals(Kind.MANIFEST, kind(() -> pickFrom(text)));
    }

    @Test
    void mirrorArchiveUrlIsMirrorTagFilename() {
        Row row = pickFrom(doc(null, null, linuxRow("")));
        String expected = "https://mirror.example/base/v1.0.0/ocx-x86_64-unknown-linux-gnu.tar.gz";
        assertEquals(expected, row.archiveUrl("https://mirror.example/base"));
        assertEquals(expected, row.archiveUrl("https://mirror.example/base/"));
        assertEquals(row.url(), row.archiveUrl(null));
    }

    @Test
    void snapshotNameMustMatchTheBodyDigest() throws Exception {
        byte[] body = doc(null, null).getBytes(StandardCharsets.UTF_8);
        String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        Manifest ok =
                Manifest.parse(body, URI.create("https://setup.example/snap/" + actual + ".json"));
        assertEquals(Kind.NO_RELEASE, kind(() -> ok.pick("1.0.0", Channel.STABLE, LINUX)));
        URI wrong = URI.create("https://setup.example/snap/" + "00".repeat(32) + ".json");
        OcxProvisionException failure =
                assertThrows(OcxProvisionException.class, () -> Manifest.parse(body, wrong));
        assertEquals(Kind.CHECKSUM_MISMATCH, failure.getKind());
        Manifest plain =
                Manifest.parse(
                        body, URI.create("https://setup.example/" + "00".repeat(31) + ".json"));
        assertEquals(Kind.NO_RELEASE, kind(() -> plain.pick("1.0.0", Channel.STABLE, LINUX)));
    }
}
