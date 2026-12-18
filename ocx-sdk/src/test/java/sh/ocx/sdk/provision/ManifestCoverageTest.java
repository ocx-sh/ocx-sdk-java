package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;

/** C-216: a channel pointer that is not an object with a version, and release rows of the wrong shape. */
class ManifestCoverageTest {
    private static final URI SOURCE = URI.create("https://setup.example/dist.json");
    private static final Targets LINUX =
            Objects.requireNonNull(Targets.of("Linux", "amd64", path -> false));

    private static Manifest parse(String text) {
        return Manifest.parse(text.getBytes(StandardCharsets.UTF_8), SOURCE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"version\":5}", "5", "\"1.0.0\""})
    void aPointerWithoutAStringVersionIsAManifestError(String pointer) {
        Manifest manifest = parse("{\"schema\":1,\"latest\":" + pointer + ",\"releases\":[]}");
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () -> manifest.pick(null, Channel.STABLE, LINUX));
        assertEquals(Kind.MANIFEST, e.getKind());
    }

    @Test
    void aNullPointerIsNoRelease() {
        Manifest manifest = parse("{\"schema\":1,\"latest\":null,\"releases\":[]}");
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () -> manifest.pick(null, Channel.STABLE, LINUX));
        assertEquals(Kind.NO_RELEASE, e.getKind());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "5",
                "{\"target\":\"x86_64-unknown-linux-gnu\"}",
                "{\"version\":\"1.0.0\"}",
                "{\"version\":\"1.0.0\",\"target\":7}",
                "{\"version\":\"2.0.0\",\"target\":\"x86_64-unknown-linux-gnu\"}"
            })
    void aRowOfTheWrongShapeOrVersionIsNoMatch(String row) {
        Manifest manifest = parse("{\"schema\":1,\"releases\":[" + row + "]}");
        OcxProvisionException e =
                assertThrows(
                        OcxProvisionException.class,
                        () -> manifest.pick("1.0.0", Channel.STABLE, LINUX));
        assertEquals(Kind.NO_RELEASE, e.getKind());
    }
}
