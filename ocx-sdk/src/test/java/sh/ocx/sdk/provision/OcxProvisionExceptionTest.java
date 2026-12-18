package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Modifier;
import java.net.ConnectException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import sh.ocx.sdk.OcxCancelledException;
import sh.ocx.sdk.provision.OcxProvisionException.Kind;

/** C-224, C-216, S-238, S-248: one serializable exception with a kind, paths as text, and no URL secret anywhere. */
class OcxProvisionExceptionTest {
    private static final String URL =
            "https://user:hunter2@host.example/dist.json?token=SECRETTOKEN#fragsecret";
    private static final List<String> SECRETS =
            List.of("hunter2", "SECRETTOKEN", "fragsecret", "user:");

    private static Path somePath() {
        return Path.of(System.getProperty("java.io.tmpdir"), "ocx cache", "v1", "0.7.0", "ocx");
    }

    private static Rejection rejection(String name) {
        return new Rejection(
                Path.of(System.getProperty("java.io.tmpdir"), name),
                "no handshake",
                OcxCancelledException.of(null));
    }

    /** One instance per kind, built through the factory of that kind. */
    private static List<OcxProvisionException> oneOfEachKind() {
        List<OcxProvisionException> all = new ArrayList<>();
        all.add(OcxProvisionException.notFound(List.of(rejection("a"), rejection("b"))));
        all.add(
                OcxProvisionException.pinRejected(
                        somePath(), "does not start", OcxCancelledException.of(null)));
        all.add(
                OcxProvisionException.incompatible(
                        somePath(), "contract differs", OcxCancelledException.of(null)));
        all.add(OcxProvisionException.notHttps(URL));
        all.add(OcxProvisionException.urlCredentials(URL));
        all.add(
                OcxProvisionException.network(
                        URL, "connection reset", new ConnectException("refused")));
        all.add(OcxProvisionException.proxy("the variable https_proxy"));
        all.add(OcxProvisionException.proxyAuth(URL));
        all.add(
                OcxProvisionException.caBundle(
                        "no certificate", new SSLHandshakeException("no trust")));
        all.add(OcxProvisionException.http(URL, 503));
        all.add(OcxProvisionException.manifest(URL, "schema 2"));
        all.add(OcxProvisionException.noRelease("version 9.9.9 on this platform"));
        all.add(OcxProvisionException.checksumMismatch(URL, "a".repeat(64), "b".repeat(64)));
        all.add(OcxProvisionException.tooLarge("the archive", 256L << 20, URL));
        all.add(OcxProvisionException.unsupportedPlatform("Plan 9", "mips"));
        all.add(OcxProvisionException.unsupportedArchive("ocx.tar.xz"));
        all.add(OcxProvisionException.archive(somePath(), "holds two ocx files", null));
        all.add(
                OcxProvisionException.cache(
                        "not private", somePath(), new AccessDeniedException("x")));
        all.add(
                OcxProvisionException.io(
                        "cannot write", somePath(), new java.io.IOException("disk full")));
        return all;
    }

    private static <T> T roundTrip(T value, Class<T> type)
            throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return type.cast(in.readObject());
        }
    }

    @Test
    void everyKindHasOneInstance() {
        Set<Kind> seen = EnumSet.noneOf(Kind.class);
        for (OcxProvisionException e : oneOfEachKind()) {
            seen.add(e.getKind());
        }
        assertEquals(EnumSet.allOf(Kind.class), seen);
        assertEquals(19, Kind.values().length);
    }

    @Test
    void survivesSerialization() throws Exception {
        List<OcxProvisionException> all = oneOfEachKind();
        assertTrue(all.size() >= 19);
        for (OcxProvisionException before : all) {
            OcxProvisionException after = roundTrip(before, OcxProvisionException.class);
            assertEquals(before.getKind(), after.getKind());
            assertEquals(before.getPath(), after.getPath());
            assertEquals(before.getUrl(), after.getUrl());
            assertEquals(before.getStatus(), after.getStatus());
            assertEquals(before.getMessage(), after.getMessage());
            assertEquals(before.getRejected().size(), after.getRejected().size());
            for (int i = 0; i < before.getRejected().size(); i++) {
                Rejection b = before.getRejected().get(i);
                Rejection a = after.getRejected().get(i);
                assertEquals(b.getPath(), a.getPath());
                assertEquals(b.getReason(), a.getReason());
                assertEquals(
                        Objects.requireNonNull(b.getCause()).getClass(),
                        Objects.requireNonNull(a.getCause()).getClass());
            }
            Throwable cause = before.getCause();
            if (cause == null) {
                assertNull(after.getCause());
            } else {
                assertEquals(cause.getClass(), Objects.requireNonNull(after.getCause()).getClass());
            }
        }
        OcxProvisionException withPath = OcxProvisionException.pinRejected(somePath(), "x", null);
        assertEquals(
                somePath(),
                roundTrip(withPath, OcxProvisionException.class).getPath(),
                "a path with a space survives");
        assertEquals(2, all.get(0).getRejected().size());
        assertEquals(
                503,
                roundTrip(OcxProvisionException.http(URL, 503), OcxProvisionException.class)
                        .getStatus());
        assertEquals(
                407,
                roundTrip(OcxProvisionException.proxyAuth(URL), OcxProvisionException.class)
                        .getStatus());
        assertNull(
                roundTrip(OcxProvisionException.noRelease("x"), OcxProvisionException.class)
                        .getPath());
    }

    @Test
    void theOsPathFormsSurvive() throws Exception {
        List<Path> paths = new ArrayList<>();
        paths.add(Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().resolve("ocx"));
        paths.add(Path.of("relative", "ocx"));
        for (Path path : paths) {
            assertPathSurvives(path);
        }
    }

    @Test
    @EnabledOnOs(
            value = OS.WINDOWS,
            disabledReason =
                    "the drive letter and UNC forms exist on Windows only; verify-deep runs them")
    void theWindowsPathFormsSurvive() throws Exception {
        assertPathSurvives(Path.of("C:\\Users\\someone\\AppData\\Local\\ocx-sdk\\v1\\ocx.exe"));
        assertPathSurvives(Path.of("\\\\server\\share\\cache\\ocx.exe"));
    }

    private static void assertPathSurvives(Path path) throws Exception {
        OcxProvisionException e =
                roundTrip(
                        OcxProvisionException.cache("x", path, null), OcxProvisionException.class);
        assertEquals(path, e.getPath());
        Rejection r = roundTrip(new Rejection(path, "x", null), Rejection.class);
        assertEquals(path, r.getPath());
    }

    @Test
    void hasNoPublicConstructorAndOnlyTheNamedGetters() {
        assertEquals(0, OcxProvisionException.class.getConstructors().length);
        assertEquals(0, Rejection.class.getConstructors().length);
        assertEquals(0, Found.class.getConstructors().length);
        assertTrue(Modifier.isFinal(OcxProvisionException.class.getModifiers()));
    }

    @Test
    void theMessageNamesTheNextActionAndTheTypedFields() {
        OcxProvisionException pin =
                OcxProvisionException.pinRejected(somePath(), "does not start", null);
        String pinText = message(pin);
        assertTrue(pinText.contains(somePath().toString()), pinText);
        assertTrue(pinText.contains("does not start"), pinText);
        OcxProvisionException proxyAuth = OcxProvisionException.proxyAuth(URL);
        String authText = message(proxyAuth);
        assertTrue(authText.contains("org.gradle.jvmargs"), authText);
        assertTrue(authText.contains("jdk.http.auth.tunneling.disabledSchemes"), authText);
        OcxProvisionException notFound =
                OcxProvisionException.notFound(List.of(rejection("first"), rejection("second")));
        String notFoundText = message(notFound);
        assertTrue(notFoundText.contains("first") && notFoundText.contains("second"), notFoundText);
        assertEquals(
                "https://host.example/dist.json", OcxProvisionException.http(URL, 500).getUrl());
        assertEquals(500, OcxProvisionException.http(URL, 500).getStatus());
    }

    private static String message(Throwable e) {
        return Objects.requireNonNull(e.getMessage());
    }

    /** Collects every text a throwable shows: message, rendering, URL, and those of its causes and suppressed. */
    private static List<String> texts(Throwable root) {
        List<String> found = new ArrayList<>();
        IdentityHashMap<Throwable, Boolean> seen = new IdentityHashMap<>();
        List<Throwable> queue = new ArrayList<>(List.of(root));
        while (!queue.isEmpty()) {
            Throwable t = queue.remove(queue.size() - 1);
            if (seen.put(t, true) != null) {
                continue;
            }
            found.add(String.valueOf(t.getMessage()));
            found.add(t.toString());
            found.add(String.valueOf(t.getLocalizedMessage()));
            if (t instanceof OcxProvisionException p) {
                found.add(String.valueOf(p.getUrl()));
                found.add(String.valueOf(p.getPath()));
                for (Rejection r : p.getRejected()) {
                    found.add(r.toString());
                    found.add(r.getReason());
                }
            }
            if (t.getCause() != null) {
                queue.add(t.getCause());
            }
            queue.addAll(List.of(t.getSuppressed()));
        }
        return found;
    }

    private static void assertNoSecret(Throwable root, String label) {
        for (String text : texts(root)) {
            for (String secret : SECRETS) {
                assertFalse(text.contains(secret), label + " shows " + secret + ": " + text);
            }
        }
    }

    @Test
    void noSecretInAnyMessageOrCause() throws Exception {
        // The positive control: the walk finds a secret that a naive exception carries, in the
        // message and in a cause.
        RuntimeException naive =
                new RuntimeException("failed: " + URL, new IllegalArgumentException(URL));
        naive.addSuppressed(new IOException("also " + URL));
        long hits =
                texts(naive).stream().filter(t -> SECRETS.stream().anyMatch(t::contains)).count();
        assertTrue(hits >= 3, "the walk reaches message, cause and suppressed: " + hits);

        int checked = 0;
        for (OcxProvisionException e : oneOfEachKind()) {
            assertNoSecret(e, e.getKind() + " before serialization");
            assertNoSecret(
                    roundTrip(e, OcxProvisionException.class),
                    e.getKind() + " after serialization");
            checked++;
        }
        assertEquals(19, checked);
        // A parse failure of a URL or a proxy variable carries no cause (design 9.5).
        for (OcxProvisionException e :
                List.of(
                        OcxProvisionException.notHttps(URL),
                        OcxProvisionException.urlCredentials(URL),
                        OcxProvisionException.proxy("the variable https_proxy"),
                        OcxProvisionException.proxyAuth(URL),
                        OcxProvisionException.http(URL, 500),
                        OcxProvisionException.manifest(URL, "schema 2"))) {
            assertNull(e.getCause(), e.getKind().toString());
        }
        // A suppressed exception a caller adds is the caller's; the factories add none.
        for (OcxProvisionException e : oneOfEachKind()) {
            assertEquals(0, e.getSuppressed().length);
        }
    }
}
