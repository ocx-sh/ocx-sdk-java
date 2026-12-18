package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.sdk.session.Session;

/** C-204, C-205 (S-201, S-202, S-203): the names, the values and the order of a {@link Session}. */
@Timeout(120) // a hang guard only
class SessionTest {
    private static final Path BINARY = Path.of("/opt/ocx").toAbsolutePath();

    /** Every name the generated environment manifest offers, patterns filled with a segment. */
    private static List<EnvName> publicNames() throws ReflectiveOperationException {
        List<EnvName> names = new ArrayList<>();
        for (java.lang.reflect.Field field : PublicEnv.class.getFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
                continue;
            }
            Object value = field.get(null);
            if (value instanceof EnvName name) {
                names.add(name);
            } else if (value instanceof EnvPattern pattern) {
                names.add(pattern.fill("MY_REGISTRY"));
            }
        }
        return names;
    }

    private static Ocx client(String mode) {
        return new Ocx(BINARY, TestLaunchers.fake(mode));
    }

    /** The child's environment as the exact bytes of each {@code NAME=value} entry. */
    private static Map<String, byte[]> childEnvironment(Ocx ocx) {
        Raw done = ocx.callRaw("exec", List.of(), ocx.argv("exec"));
        Map<String, byte[]> seen = new HashMap<>();
        byte[] all = done.getStdout();
        int start = 0;
        for (int i = 0; i < all.length; i++) {
            if (all[i] == 0) {
                byte[] entry = java.util.Arrays.copyOfRange(all, start, i);
                int eq = indexOf(entry, (byte) '=');
                seen.put(
                        new String(entry, 0, eq, StandardCharsets.UTF_8),
                        java.util.Arrays.copyOfRange(entry, eq + 1, entry.length));
                start = i + 1;
            }
        }
        return seen;
    }

    private static int indexOf(byte[] bytes, byte wanted) {
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] == wanted) {
                return i;
            }
        }
        throw new AssertionError("no '=' in an environment entry");
    }

    private static void assertValue(Map<String, byte[]> seen, String name, String value) {
        byte[] got = seen.get(name);
        assertTrue(got != null, "the child has no " + name);
        assertEquals(
                java.util.HexFormat.of().formatHex(value.getBytes(StandardCharsets.UTF_8)),
                java.util.HexFormat.of().formatHex(got),
                "bytes of " + name);
    }

    @Test
    void sessionNamesArePublicEnvVars() throws ReflectiveOperationException {
        int writers = 0;
        for (Method method : Session.class.getMethods()) {
            if (method.getDeclaringClass() != Session.class
                    || method.getReturnType() != Session.class) {
                continue;
            }
            if (method.getParameterCount() == 0) {
                continue; // the factory
            }
            writers++;
            assertSame(EnvName.class, method.getParameterTypes()[0], method + " takes a raw name");
            assertFalse(
                    List.of(method.getParameterTypes()).contains(String.class)
                            && method.getParameterTypes()[0] == String.class,
                    method + " takes a String name");
        }
        assertEquals(2, writers, "withVar and withSecret are the writers");

        List<EnvName> names = publicNames();
        assertTrue(names.size() >= 20, "the manifest offers names: " + names.size());
        assertTrue(
                names.stream().anyMatch(name -> name.getName().contains("MY_REGISTRY")),
                "a filled pattern is among the names");
        Session session = Session.empty();
        for (EnvName name : names) {
            session = session.withVar(name, "v").withSecret(name, "s");
        }
        assertNotEquals(Session.empty().toString(), session.toString());
        assertEquals(
                names.size() * 2, session.toString().split(", ").length, "every write is kept");
        assertEquals(
                client("env").getClass(),
                session.applyTo(client("env")).getClass(),
                "the client accepts them");
    }

    @Test
    void valuesPassUnchanged() {
        String json = "{\"a\": [1, 2, \"x=y\"], \"b\": null}";
        Session session =
                Session.empty()
                        .withVar(PublicEnv.OCX_HOME, "a=b=c")
                        .withVar(PublicEnv.OCX_CONFIG, json)
                        .withSecret(PublicEnv.OCX_FROZEN, " padded value ")
                        .withVar(PublicEnv.OCX_DEFAULT_REGISTRY, "");
        Map<String, byte[]> seen = childEnvironment(session.applyTo(client("env")));
        assertValue(seen, "OCX_HOME", "a=b=c");
        assertValue(seen, "OCX_CONFIG", json);
        assertValue(seen, "OCX_FROZEN", " padded value ");
        assertValue(seen, "OCX_DEFAULT_REGISTRY", "");
    }

    @Test
    void nonAsciiValuesPassUnchanged() {
        String encoding = System.getProperty("sun.jnu.encoding", "");
        Assumptions.assumeTrue(
                encoding.toLowerCase(Locale.ROOT).replace("-", "").equals("utf8"),
                "the JVM does not run under a UTF-8 locale: " + encoding);
        String text = "gr\u00fc\u00dfe \u65e5\u672c\u8a9e = {\"k\":\"\u00e9\"}";
        Map<String, byte[]> seen =
                childEnvironment(
                        Session.empty().withVar(PublicEnv.OCX_HOME, text).applyTo(client("env")));
        assertValue(seen, "OCX_HOME", text);
    }

    @Test
    void applyKeepsOrderAndLastWins() {
        Session session =
                Session.empty()
                        .withVar(PublicEnv.OCX_HOME, "first")
                        .withVar(PublicEnv.OCX_CONFIG, "kept")
                        .withSecret(PublicEnv.OCX_HOME, "second")
                        .withVar(PublicEnv.OCX_HOME, "third");
        String before = session.toString();
        assertEquals(
                "[OCX_HOME=first, OCX_CONFIG=kept, OCX_HOME=<redacted>, OCX_HOME=third]", before);

        Ocx applied = session.applyTo(client("env"));
        assertEquals(
                "third",
                new String(childEnvironment(applied).get("OCX_HOME"), StandardCharsets.UTF_8));
        assertEquals(
                "kept",
                new String(childEnvironment(applied).get("OCX_CONFIG"), StandardCharsets.UTF_8));
        assertEquals(
                applied.toString(),
                session.applyTo(client("env")).toString(),
                "applying twice agrees");
        assertEquals(before, session.toString(), "the session is unchanged");

        Ocx reverse =
                Session.empty()
                        .withVar(PublicEnv.OCX_HOME, "third")
                        .withVar(PublicEnv.OCX_HOME, "first")
                        .applyTo(client("env"));
        assertEquals(
                "first",
                new String(childEnvironment(reverse).get("OCX_HOME"), StandardCharsets.UTF_8));

        // withVar after withSecret clears the mark of the client, as the generated client says.
        assertFalse(
                applied.toString().contains("<redacted>"),
                "the last write is a plain one: " + applied);
    }

    @Test
    void aValueTheClientRefusesThrowsItsOwnException() {
        Session session = Session.empty().withVar(PublicEnv.OCX_HOME, "nul\0inside");
        Ocx ocx = client("env");
        OcxInvalidArgumentException first =
                assertThrows(OcxInvalidArgumentException.class, () -> session.applyTo(ocx));
        OcxInvalidArgumentException direct =
                assertThrows(
                        OcxInvalidArgumentException.class,
                        () -> ocx.withEnv("OCX_HOME", "nul\0inside"));
        assertEquals(direct.getMessage(), first.getMessage());
        Session secret = Session.empty().withSecret(PublicEnv.OCX_HOME, "nul\0inside");
        assertThrows(OcxInvalidArgumentException.class, () -> secret.applyTo(ocx));
    }

    @Test
    @SuppressWarnings("NullAway") // the call passes null on purpose
    void withVarRefusesANullNameAndANullValue() {
        Session session = Session.empty();
        assertEquals(
                "name",
                assertThrows(NullPointerException.class, () -> session.withVar(null, "v"))
                        .getMessage());
        assertEquals(
                "value",
                assertThrows(
                                NullPointerException.class,
                                () -> session.withVar(PublicEnv.OCX_HOME, null))
                        .getMessage());
    }

    @Test
    @SuppressWarnings("NullAway") // the call passes null on purpose
    void withSecretRefusesANullNameAndANullValue() {
        Session session = Session.empty();
        assertEquals(
                "name",
                assertThrows(NullPointerException.class, () -> session.withSecret(null, "v"))
                        .getMessage());
        assertEquals(
                "value",
                assertThrows(
                                NullPointerException.class,
                                () -> session.withSecret(PublicEnv.OCX_HOME, null))
                        .getMessage());
    }

    @Test
    void secretNeverAppearsInToString() {
        assertTrue(PublicEnv.OCX_ANNOUNCE_GIT_TOKEN.isSecret(), "the secret name is secret");
        assertFalse(PublicEnv.OCX_HOME.isSecret(), "the ordinary name is not secret");
        Session session =
                Session.empty()
                        .withSecret(PublicEnv.OCX_HOME, "hunter2-explicit")
                        .withVar(PublicEnv.OCX_ANNOUNCE_GIT_TOKEN, "hunter2-named")
                        .withVar(PublicEnv.OCX_CONFIG, "plain-value");
        assertEquals(
                "[OCX_HOME=<redacted>, OCX_ANNOUNCE_GIT_TOKEN=<redacted>, OCX_CONFIG=plain-value]",
                session.toString());
        String applied = session.applyTo(client("env")).toString();
        assertFalse(applied.contains("hunter2"), "the applied client leaks: " + applied);
        assertTrue(applied.contains("OCX_CONFIG=plain-value"), "the plain value shows: " + applied);
        assertTrue(applied.contains("OCX_HOME=<redacted>"), "the mark shows: " + applied);
    }

    @Test
    void aSecretNameThatTheClientCannotMatchIsStillRedactedWhenApplied() {
        // fill("") gives OCX_AUTH__TOKEN, which the client's own name check does not call secret.
        EnvName name = PublicEnv.OCX_AUTH_REGISTRY_TOKEN.fill("");
        assertTrue(name.isSecret(), "the filled name carries the secret mark");
        assertFalse(PublicEnv.isSecret(name.getName()), "the client's name check misses it");
        Session session = Session.empty().withVar(name, "hunter2-filled");
        assertEquals("[OCX_AUTH__TOKEN=<redacted>]", session.toString());
        String applied = session.applyTo(client("env")).toString();
        assertFalse(applied.contains("hunter2"), "the applied client leaks: " + applied);
    }

    @Test
    void oneSessionAppliesToTwoClients() {
        Session session = Session.empty().withVar(PublicEnv.OCX_HOME, "shared");
        String before = session.toString();
        Ocx first = client("env");
        Ocx second = client("env");
        String firstBefore = first.toString();
        String secondBefore = second.toString();
        Ocx a = session.applyTo(first);
        Ocx b = session.applyTo(second);
        assertEquals(firstBefore, first.toString(), "the first client is unchanged");
        assertEquals(secondBefore, second.toString(), "the second client is unchanged");
        assertEquals(before, session.toString(), "the session is unchanged");
        assertEquals(
                "shared", new String(childEnvironment(a).get("OCX_HOME"), StandardCharsets.UTF_8));
        assertEquals(
                "shared", new String(childEnvironment(b).get("OCX_HOME"), StandardCharsets.UTF_8));
    }
}
