package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.io.ObjectStreamField;
import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.gradle.api.Project;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.testfixtures.ProjectBuilder;
import org.gradle.work.NormalizeLineEndings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxLauncher;

/** The key of a launcher holds what changes the tool's output and nothing that names a place (C-304). */
class LauncherKeyTest {
    private static final Project PROJECT = ProjectBuilder.builder().build();
    private static final ProviderFactory PROVIDERS = PROJECT.getProviders();
    private static final ObjectFactory OBJECTS = PROJECT.getObjects();

    @TempDir Path temp;

    /** A launcher and the process environment its ambient getters are read against. */
    private record Built(LauncherImpl launcher, Map<String, String> ambient) {
        Built {
            ambient = Map.copyOf(ambient);
        }

        Map<String, String> settings() {
            return launcher.settingsFrom(ambient);
        }

        List<File> patchSnapshot() {
            return launcher.patchSnapshotFrom(() -> ambient.get("OCX_PATCH_SNAPSHOT"));
        }
    }

    private static LauncherImpl build(
            Path dir, Map<String, String> session, boolean hostIndependent) throws IOException {
        Files.createDirectories(dir);
        Path toml = dir.resolve("ocx.toml");
        Files.writeString(toml, "[tools]\n");
        Files.writeString(dir.resolve("ocx.lock"), "lock\n");
        LauncherFactory factory = new LauncherFactory(PROVIDERS, OBJECTS);
        return (LauncherImpl)
                factory.project(
                                PROVIDERS.provider(toml::toFile),
                                PROVIDERS.provider(() -> List.of("web")),
                                List.of("jq"),
                                PROVIDERS.provider(() -> hostIndependent),
                                PROVIDERS.provider(() -> session))
                        .get();
    }

    private Built launcher(
            Path dir,
            Map<String, String> ambient,
            Map<String, String> session,
            boolean hostIndependent)
            throws IOException {
        return new Built(build(dir, session, hostIndependent), ambient);
    }

    private static List<Method> keyGetters() {
        List<Method> getters = new ArrayList<>();
        for (Method method : OcxLauncher.class.getMethods()) {
            if (method.isAnnotationPresent(Input.class)
                    || method.isAnnotationPresent(InputFiles.class)) {
                getters.add(method);
            }
        }
        return getters;
    }

    // A file input is keyed by name and content, the way NAME_ONLY and the content fingerprint see
    // it.
    @SuppressWarnings("unchecked") // the two file inputs return List<File>
    private static Object keyValue(Method getter, Built built)
            throws ReflectiveOperationException, IOException {
        Object value =
                switch (getter.getName()) {
                    case "getSettings" -> built.settings();
                    case "getPatchSnapshot" -> built.patchSnapshot();
                    default -> getter.invoke(built.launcher());
                };
        if (!getter.isAnnotationPresent(InputFiles.class)) {
            return value;
        }
        PathSensitive sensitivity = getter.getAnnotation(PathSensitive.class);
        List<Object> key = new ArrayList<>();
        for (File file : (List<File>) value) {
            String name = sensitivity.value() == PathSensitivity.NAME_ONLY ? file.getName() : "";
            key.add(name + "=" + Files.readString(file.toPath()));
        }
        return key;
    }

    private static List<Object> key(Built built) throws ReflectiveOperationException, IOException {
        List<Object> key = new ArrayList<>();
        for (Method getter : keyGetters()) {
            key.add(keyValue(getter, built));
        }
        return key;
    }

    @Test
    void thePlaceAndTheTransportDoNotEnterTheKey() throws Exception {
        Built one =
                launcher(
                        temp.resolve("one/a"),
                        Map.of(
                                "OCX_HOME",
                                "/home-a",
                                "OCX_MIRRORS",
                                "m-a",
                                "OCX_BINARY_PIN",
                                "pin-a"),
                        Map.of(),
                        false);
        Built two =
                launcher(
                        temp.resolve("two/b"),
                        Map.of(
                                "OCX_HOME",
                                "/home-b",
                                "OCX_MIRRORS",
                                "m-b",
                                "OCX_BINARY_PIN",
                                "pin-b"),
                        Map.of("OCX_JOBS", "3"),
                        false);
        assertEquals(8, keyGetters().size(), "the key has eight getters");
        assertEquals(key(one), key(two));
        assertNotEquals(one.launcher().getProjectFile(), two.launcher().getProjectFile());
    }

    @Test
    void hostIsAnInputUnlessOptedOut() throws Exception {
        String host = System.getProperty("os.name") + "/" + System.getProperty("os.arch");
        assertEquals(host, build(temp.resolve("a"), Map.of(), false).getHost());
        assertEquals("", build(temp.resolve("b"), Map.of(), true).getHost());
    }

    @Test
    void aResultSettingChangesTheKeyAndATransportOneDoesNot() throws Exception {
        Built plain = launcher(temp.resolve("a"), Map.of(), Map.of(), false);
        Built patched = launcher(temp.resolve("b"), Map.of("OCX_PATCHES", "x"), Map.of(), false);
        Built session = launcher(temp.resolve("c"), Map.of(), Map.of("OCX_PATCHES", "x"), false);
        Built both =
                launcher(
                        temp.resolve("d"),
                        Map.of("OCX_PATCHES", "ambient"),
                        Map.of("OCX_PATCHES", "x"),
                        false);
        assertEquals(Map.of(), plain.settings());
        assertEquals(Map.of("OCX_PATCHES", "x"), patched.settings());
        assertEquals(patched.settings(), session.settings());
        assertEquals(patched.settings(), both.settings(), "the session value wins");
        assertNotEquals(key(plain), key(patched));
    }

    @Test
    void theSnapshotFileIsKeyedByContentNotByPath() throws Exception {
        Path first =
                Files.writeString(
                        Files.createDirectories(temp.resolve("x")).resolve("snap.json"), "{}");
        Path second = Files.writeString(temp.resolve("y-other-name.json"), "{}");
        Built one =
                launcher(
                        temp.resolve("a"),
                        Map.of("OCX_PATCH_SNAPSHOT", first.toString()),
                        Map.of(),
                        false);
        Built two =
                launcher(
                        temp.resolve("b"),
                        Map.of(),
                        Map.of("OCX_PATCH_SNAPSHOT", second.toString()),
                        false);
        Built none = launcher(temp.resolve("c"), Map.of("OCX_PATCH_SNAPSHOT", ""), Map.of(), false);
        assertEquals(List.of(first.toFile()), one.patchSnapshot());
        assertFalse(one.settings().containsKey("OCX_PATCH_SNAPSHOT"));
        assertEquals(key(one), key(two));
        assertEquals(List.of(), none.patchSnapshot());
        Files.writeString(second, "{\"changed\":true}");
        assertNotEquals(key(one), key(two));
        Method getter = OcxLauncher.class.getMethod("getPatchSnapshot");
        assertEquals(PathSensitivity.NONE, getter.getAnnotation(PathSensitive.class).value());
    }

    /** The ambient input holds the result-class names, an unknown one included, and no other name. */
    @Test
    void theAmbientInputHoldsResultNamesOnly() throws Exception {
        Map<String, String> ambient = new LinkedHashMap<>();
        ambient.put("OCX_AUTH_GHCR_IO_TOKEN", "secret");
        ambient.put("OCX_IDENTITY_TOKEN", "secret");
        ambient.put("OCX_BINARY_PIN", "pin");
        ambient.put("OCX_PROJECT", "p");
        ambient.put("OCX_NO_PROJECT", "1");
        ambient.put("OCX_HOME", "/h");
        ambient.put("OCX_MIRRORS", "m");
        ambient.put("OCX_AUTH_GHCR_IO_USER", "u");
        ambient.put("OCX_INSTALL_DIR", "/i");
        ambient.put("OCX_PATCH_SNAPSHOT", "/snap.json");
        ambient.put("OCX_PATCHES", "x");
        ambient.put("OCX_SOMETHING_NEW", "y");
        ambient.put("PATH", "/bin");
        Built built = launcher(temp.resolve("a"), ambient, Map.of(), false);
        assertEquals(
                Map.of("OCX_PATCHES", "x", "OCX_SOMETHING_NEW", "sha256:" + sha256("y")),
                built.settings());
        assertEquals(List.of(new File("/snap.json")), built.patchSnapshot());
        assertEquals(
                built.launcher().settingsFrom(System.getenv()), built.launcher().getSettings());
    }

    /** The transport getter holds the session values of that class and reads no ambient value. */
    @Test
    void theTransportSettingsAreTheSessionValuesOnly() throws Exception {
        Map<String, String> session =
                Map.of("OCX_JOBS", "2", "OCX_PATCHES", "x", "OCX_AUTH_GHCR_IO_TYPE", "basic");
        LauncherImpl none = build(temp.resolve("a"), Map.of(), false);
        LauncherImpl some = build(temp.resolve("b"), session, false);

        // the child inherits the ambient transport values, so none of them is here, whatever the
        // JVM holds
        assertEquals(Map.of(), none.getTransportSettings());
        assertEquals(
                Map.of("OCX_JOBS", "2", "OCX_AUTH_GHCR_IO_TYPE", "basic"),
                some.getTransportSettings());
    }

    /** The patch snapshot is one name: the session value wins over the ambient one, and an empty value is no file. */
    @Test
    void thePatchSnapshotReadsOneNameAndTheSessionValueWins() throws Exception {
        LauncherImpl none = build(temp.resolve("a"), Map.of(), false);
        LauncherImpl session =
                build(temp.resolve("b"), Map.of("OCX_PATCH_SNAPSHOT", "/session.json"), false);
        LauncherImpl emptySession =
                build(temp.resolve("c"), Map.of("OCX_PATCH_SNAPSHOT", ""), false);

        assertEquals(List.of(), none.patchSnapshotFrom(() -> null));
        assertEquals(
                List.of(new File("/ambient.json")), none.patchSnapshotFrom(() -> "/ambient.json"));
        assertEquals(
                List.of(new File("/session.json")),
                session.patchSnapshotFrom(() -> "/ambient.json"));
        assertEquals(List.of(), emptySession.patchSnapshotFrom(() -> "/ambient.json"));
    }

    /** The ambient variable is read only when no session value decides, so it is no configuration input then. */
    @Test
    void theAmbientPatchSnapshotIsNotReadWhenTheSessionHoldsOne() throws Exception {
        AtomicInteger reads = new AtomicInteger();
        LauncherImpl none = build(temp.resolve("a"), Map.of(), false);
        LauncherImpl session =
                build(temp.resolve("b"), Map.of("OCX_PATCH_SNAPSHOT", "/session.json"), false);

        session.patchSnapshotFrom(() -> String.valueOf(reads.incrementAndGet()));
        assertEquals(0, reads.get());
        none.patchSnapshotFrom(() -> String.valueOf(reads.incrementAndGet()));
        assertEquals(1, reads.get());
    }

    /** An ambient name the manifest does not list is keyed by the hash of its value, never by the value. */
    @Test
    void anUnknownAmbientNameEntersTheKeyAsAHashOnly() throws Exception {
        Built one =
                launcher(temp.resolve("a"), Map.of("OCX_DEPLOY_TOKEN", "abc123"), Map.of(), false);
        Built two =
                launcher(temp.resolve("b"), Map.of("OCX_DEPLOY_TOKEN", "abc124"), Map.of(), false);

        Map<String, String> settings = one.settings();

        assertEquals(Map.of("OCX_DEPLOY_TOKEN", "sha256:" + sha256("abc123")), settings);
        assertFalse(settings.toString().contains("abc123"), settings.toString());
        assertNotEquals(settings, two.settings());
        assertNotEquals(settings.get("OCX_DEPLOY_TOKEN"), two.settings().get("OCX_DEPLOY_TOKEN"));
    }

    /** A name the manifest lists keeps its plain value, and a session value stays as it was declared. */
    @Test
    void aListedNameAndASessionValueStayPlain() throws Exception {
        Built built =
                launcher(
                        temp.resolve("a"),
                        Map.of("OCX_PATCHES", "ambient", "OCX_SOMETHING_NEW", "z"),
                        Map.of("OCX_PATCHES", "declared"),
                        false);

        assertEquals(
                Map.of("OCX_PATCHES", "declared", "OCX_SOMETHING_NEW", "sha256:" + sha256("z")),
                built.settings());
        assertEquals(
                Map.of("OCX_PATCHES", "ambient"),
                launcher(temp.resolve("b"), Map.of("OCX_PATCHES", "ambient"), Map.of(), false)
                        .settings());
    }

    private static String sha256(String value) throws NoSuchAlgorithmException {
        return HexFormat.of()
                .formatHex(
                        MessageDigest.getInstance("SHA-256")
                                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    /** On Windows a mixed-case name is the same variable, so it enters the key; elsewhere it is another variable. */
    @Test
    void anAmbientNameIsFoldedOnlyWhereTheSystemFoldsIt() throws Exception {
        Map<String, String> ambient =
                Map.of("ocx_patches", "x", "Ocx_Config", "y", "OCX_JOBS", "2");
        Built built = launcher(temp.resolve("a"), ambient, Map.of(), false);
        assertEquals(
                Map.of("OCX_PATCHES", "x", "OCX_CONFIG", "y"),
                built.launcher().settingsFrom(ambient, true));
        assertEquals(Map.of(), built.launcher().settingsFrom(ambient, false));
    }

    /** No ambient value is part of the stored launcher: its serialized fields are the declared state. */
    @Test
    void theSerializedLauncherHoldsDeclaredStateOnly() throws Exception {
        List<String> fields = new ArrayList<>();
        for (ObjectStreamField field : ObjectStreamClass.lookup(LauncherImpl.class).getFields()) {
            fields.add(field.getName());
        }
        assertEquals(
                List.of(
                        "bindings",
                        "declarationFiles",
                        "displayName",
                        "groups",
                        "host",
                        "identifier",
                        "mode",
                        "projectDir",
                        "projectFile",
                        "sessionValues"),
                fields.stream().sorted().toList());
        LauncherImpl launcher = build(temp.resolve("a"), Map.of("OCX_JOBS", "2"), false);
        assertEquals(Map.of("OCX_JOBS", "2"), launcher.getSessionValues());
    }

    @Test
    void theLauncherSurvivesSerializationAndEqualsByContent() throws Exception {
        LauncherImpl one = build(temp.resolve("a"), Map.of("OCX_PATCHES", "x"), false);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(one);
        }
        Object back;
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            back = in.readObject();
        }
        assertTrue(back instanceof LauncherImpl);
        assertEquals(one, back);
        assertEquals(one.hashCode(), back.hashCode());
        assertNotEquals(one, build(temp.resolve("a"), Map.of("OCX_PATCHES", "y"), false));
    }

    /** Gradle reads the annotations of the implementation, so they must agree with the interface. */
    @Test
    void theImplementationCarriesTheAnnotationsOfTheInterface() throws Exception {
        List<Class<? extends Annotation>> kinds =
                List.of(
                        Input.class,
                        InputFiles.class,
                        Internal.class,
                        Optional.class,
                        PathSensitive.class,
                        NormalizeLineEndings.class);
        for (Method declared : OcxLauncher.class.getDeclaredMethods()) {
            Method impl = LauncherImpl.class.getMethod(declared.getName());
            for (Class<? extends Annotation> kind : kinds) {
                assertEquals(
                        declared.getAnnotation(kind),
                        impl.getAnnotation(kind),
                        declared.getName() + " @" + kind.getSimpleName());
            }
        }
    }

    @Test
    void noInputGetterReturnsAFileOutsideTheTwoFileInputs() throws Exception {
        List<String> files = new ArrayList<>();
        for (Method method : LauncherImpl.class.getMethods()) {
            if (method.isAnnotationPresent(Input.class)
                    && (File.class.isAssignableFrom(method.getReturnType())
                            || method.getGenericReturnType().getTypeName().contains("File"))) {
                files.add(method.getName());
            }
        }
        assertEquals(List.of(), files);
        List<String> fileInputs = new ArrayList<>();
        for (Method method : keyGetters()) {
            if (method.isAnnotationPresent(InputFiles.class)) {
                fileInputs.add(method.getName());
            }
        }
        assertEquals(
                List.of("getDeclarationFiles", "getPatchSnapshot"),
                fileInputs.stream().sorted().toList());
    }
}
