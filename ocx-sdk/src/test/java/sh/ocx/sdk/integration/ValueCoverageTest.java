package sh.ocx.sdk.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.EnvArgs;
import sh.ocx.sdk.EnvName;
import sh.ocx.sdk.EnvPattern;
import sh.ocx.sdk.EnvVar;
import sh.ocx.sdk.ExecArgs;
import sh.ocx.sdk.Limits;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxDecodeException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.OcxInvalidArgumentException;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.Raw;
import sh.ocx.sdk.Secret;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonArray;
import sh.ocx.sdk.json.JsonException;
import sh.ocx.sdk.json.JsonNumber;
import sh.ocx.sdk.json.JsonString;
import sh.ocx.sdk.json.JsonValue;

/** The value types of the public API: JSON tree, limits, environment names and the argument refusals. */
class ValueCoverageTest {
    @TempDir Path dir;

    @Test
    void pointersResolveInsideObjectsAndArrays() {
        JsonValue document = Json.parse("{\"a/b\":{\"~c\":[10,20,{\"d\":null}]},\"list\":[1]}");
        assertSame(document, document.at(""));
        assertNull(document.at("a/b"), "a pointer must start with a slash");
        assertEquals("10", document.at("/a~1b/~0c/0").toString());
        assertEquals("null", document.at("/a~1b/~0c/2/d").toString());
        assertNull(document.at("/a~1b/~0c/3"), "past the end");
        assertNull(document.at("/a~1b/~0c/01"), "a leading zero");
        assertNull(document.at("/a~1b/~0c/"), "an empty token");
        assertNull(document.at("/a~1b/~0c/1234567890"), "a token of ten digits");
        assertNull(document.at("/a~1b/~0c/x"), "not a digit");
        assertNull(document.at("/a~1b/~0c/0/deeper"), "below a number");
        assertNull(document.at("/missing"));
        assertEquals("[1]", document.at("/list").toString());
        assertEquals("[]", new JsonArray(List.of()).toString());
    }

    @Test
    void numbersKeepTheirLexemeAndRefuseWhatTheyCannotHold() {
        assertThrows(JsonException.class, () -> new JsonNumber("1".repeat(2000)));
        assertThrows(JsonException.class, () -> new JsonNumber("01"));
        assertTrue(new JsonNumber("-12").isIntegral());
        assertFalse(new JsonNumber("1.5").isIntegral());
        assertEquals(-12, new JsonNumber("-12").longValueExact());
        assertThrows(JsonException.class, () -> new JsonNumber("1.5").longValueExact());
        assertThrows(
                JsonException.class, () -> new JsonNumber("99999999999999999999").longValueExact());
        assertEquals(new java.math.BigDecimal("1.5"), new JsonNumber("1.5").decimalValue());
        assertThrows(JsonException.class, () -> new JsonNumber("1e99999999999").decimalValue());
        assertEquals("7", JsonNumber.of(7).toString());
    }

    @Test
    void limitsRefuseNegativeValuesAndKeepTheOthers() {
        Limits limits = Limits.defaults();
        assertNull(limits.getTimeout());
        assertThrows(IllegalArgumentException.class, () -> limits.withMaxStdout(-1));
        assertThrows(IllegalArgumentException.class, () -> limits.withMaxStderr(-1));
        assertThrows(
                IllegalArgumentException.class,
                () -> limits.withCancelGrace(Duration.ofSeconds(-1)));
        assertThrows(
                IllegalArgumentException.class, () -> limits.withTimeout(Duration.ofSeconds(-1)));
        Limits set =
                limits.withMaxStdout(1)
                        .withMaxStderr(2)
                        .withCancelGrace(Duration.ofSeconds(3))
                        .withTimeout(Duration.ofSeconds(4));
        assertEquals(1, set.getMaxStdout());
        assertEquals(2, set.getMaxStderr());
        assertEquals(Duration.ofSeconds(3), set.getCancelGrace());
        assertEquals(Duration.ofSeconds(4), set.getTimeout());
        assertNull(set.withTimeout(null).getTimeout());
    }

    @Test
    void environmentNamesFillPatternsAndMatchSecrets() {
        EnvName fixed = PublicEnv.OCX_ALLOW_YANKED;
        assertEquals("OCX_ALLOW_YANKED", fixed.toString());
        assertFalse(fixed.isSecret());
        assertEquals(fixed, PublicEnv.OCX_ALLOW_YANKED);
        assertNotEquals(fixed, PublicEnv.OCX_ANNOUNCE_GIT_TOKEN);
        assertNotEquals(fixed, "OCX_ALLOW_YANKED");
        assertEquals(fixed.hashCode(), PublicEnv.OCX_ALLOW_YANKED.hashCode());

        EnvPattern pattern = PublicEnv.OCX_AUTH_REGISTRY_TOKEN;
        assertEquals("OCX_AUTH_{REGISTRY}_TOKEN", pattern.toString());
        assertEquals("OCX_AUTH_{REGISTRY}_TOKEN", pattern.getPattern());
        assertTrue(pattern.isSecret());
        EnvName filled = pattern.fill("GHCR");
        assertEquals("OCX_AUTH_GHCR_TOKEN", filled.getName());
        assertTrue(filled.isSecret());
        assertEquals(pattern, PublicEnv.OCX_AUTH_REGISTRY_TOKEN);
        assertNotEquals(pattern, PublicEnv.OCX_AUTH_REGISTRY_USER);
        assertNotEquals(pattern, "OCX_AUTH_{REGISTRY}_TOKEN");
        assertEquals(pattern.hashCode(), PublicEnv.OCX_AUTH_REGISTRY_TOKEN.hashCode());

        assertTrue(PublicEnv.isSecret("ocx_auth_ghcr_token"));
        assertTrue(PublicEnv.isSecret("OCX_AUTH_a.b-c_TOKEN"));
        assertFalse(PublicEnv.isSecret("OCX_AUTH_GHCR_USER"));
        assertFalse(PublicEnv.isSecret("OCX_AUTH_"));
        assertFalse(PublicEnv.isSecret("OCX_AU"));
        assertFalse(PublicEnv.isSecret("OCX_AUTH_GHCR_TOKENS"));
        assertFalse(PublicEnv.isSecret("PATH"));
        for (EnvVar variable : PublicEnv.all()) {
            assertFalse(variable.getName().isEmpty());
            assertEquals(variable.getName(), variable.toString());
            assertFalse(variable.getSummary().isEmpty());
            assertEquals(
                    variable.isSecret(),
                    PublicEnv.isSecret(variable.getName().replace("{", "x").replace("}", "")));
            assertFalse(variable.getValue().isEmpty());
        }
    }

    @Test
    void aSecretIsNeverPrinted() {
        assertEquals("<redacted>", Secret.of("hunter2").toString());
        assertEquals(
                "<redacted>",
                Secret.ofBytes("hunter2".getBytes(StandardCharsets.UTF_8)).toString());
    }

    @Test
    void argumentsThatCannotBePassedAreRefusedBeforeASpawn() throws IOException {
        Ocx ocx = ScriptBinary.in(dir).current();
        assertThrows(
                OcxInvalidArgumentException.class, () -> ocx.env(new EnvArgs().withCi("a\0b")));
        assertThrows(
                OcxInvalidArgumentException.class,
                () -> ocx.exec(new ExecArgs(List.of("tool")).withNames(List.of("-x"))));
        assertThrows(
                OcxInvalidArgumentException.class,
                () -> ocx.exec(new ExecArgs(List.of("tool")).withNames(List.of(""))));
        assertThrows(
                OcxInvalidArgumentException.class, () -> ocx.exec(new ExecArgs(List.of("a\0b"))));
        assertThrows(
                OcxInvalidArgumentException.class,
                () -> ocx.env(new EnvArgs().withShell("no-such-shell")));
        assertThrows(
                OcxInvalidArgumentException.class,
                () -> ocx.env(new EnvArgs().withGroups(List.of("a\0"))));
    }

    @Test
    void stdoutThatIsNotUtf8IsADecodeErrorOnTextAccess() throws IOException {
        Ocx ocx = ScriptBinary.in(dir).answering(new byte[] {(byte) 0xff, (byte) 0xfe}, 0);
        Raw raw = ocx.exec(new ExecArgs(List.of("tool")));
        assertThrows(OcxDecodeException.class, raw::getStdoutText);
        assertEquals(2, raw.getStdout().length);
        assertEquals("exec", raw.getCommand());
        assertEquals(0, raw.getStderr().length);
    }

    @Test
    void aStringHoldsNoLoneSurrogate() {
        assertEquals("\ud83d\ude00", new JsonString("\ud83d\ude00").value());
        assertThrows(JsonException.class, () -> new JsonString("a\ud83d"));
        assertThrows(JsonException.class, () -> new JsonString("\ud83dx"));
        assertThrows(JsonException.class, () -> new JsonString("\ude00"));
    }

    @Test
    void unknownPointersOfAnErrorDocumentAreSortedByCodePoint() throws IOException {
        String text = ScriptBinary.corpus("synthetic_unknown_error_detail/instance.json");
        OcxFailedException failed =
                assertThrows(
                        OcxFailedException.class,
                        ScriptBinary.in(dir).answering(text, "", 65)::about);
        assertEquals(
                List.of("/error/detail", "/error/kind"), failed.getDocument().unknownPointers());
    }
}
