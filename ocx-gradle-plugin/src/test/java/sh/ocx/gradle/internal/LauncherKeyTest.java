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
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxLauncher;

/** The key of a launcher holds what changes the tool's output and nothing that names a place (C-304). */
class LauncherKeyTest {
    private static final ProviderFactory PROVIDERS =
            ProjectBuilder.builder().build().getProviders();

    @TempDir Path temp;

    private OcxLauncher launcher(
            Path dir,
            Map<String, String> ambient,
            Map<String, String> session,
            boolean hostIndependent)
            throws IOException {
        Files.createDirectories(dir);
        Path toml = dir.resolve("ocx.toml");
        Files.writeString(toml, "[tools]\n");
        Files.writeString(dir.resolve("ocx.lock"), "lock\n");
        LauncherFactory factory = new LauncherFactory(PROVIDERS, PROVIDERS.provider(() -> ambient));
        return factory.project(
                        PROVIDERS.provider(toml::toFile),
                        PROVIDERS.provider(() -> List.of("web")),
                        List.of("jq"),
                        PROVIDERS.provider(() -> hostIndependent),
                        PROVIDERS.provider(() -> session))
                .get();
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
    private static Object keyValue(Method getter, OcxLauncher launcher)
            throws ReflectiveOperationException, IOException {
        Object value = getter.invoke(launcher);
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

    private static List<Object> key(OcxLauncher launcher)
            throws ReflectiveOperationException, IOException {
        List<Object> key = new ArrayList<>();
        for (Method getter : keyGetters()) {
            key.add(keyValue(getter, launcher));
        }
        return key;
    }

    @Test
    void thePlaceAndTheTransportDoNotEnterTheKey() throws Exception {
        OcxLauncher one =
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
        OcxLauncher two =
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
        assertNotEquals(one.getProjectFile(), two.getProjectFile());
        assertNotEquals(one.getTransportSettings(), two.getTransportSettings());
    }

    @Test
    void hostIsAnInputUnlessOptedOut() throws Exception {
        String host = System.getProperty("os.name") + "/" + System.getProperty("os.arch");
        assertEquals(host, launcher(temp.resolve("a"), Map.of(), Map.of(), false).getHost());
        assertEquals("", launcher(temp.resolve("b"), Map.of(), Map.of(), true).getHost());
    }

    @Test
    void aResultSettingChangesTheKeyAndATransportOneDoesNot() throws Exception {
        OcxLauncher plain = launcher(temp.resolve("a"), Map.of(), Map.of(), false);
        OcxLauncher patched =
                launcher(temp.resolve("b"), Map.of("OCX_PATCHES", "x"), Map.of(), false);
        OcxLauncher session =
                launcher(temp.resolve("c"), Map.of(), Map.of("OCX_PATCHES", "x"), false);
        assertEquals(Map.of(), plain.getSettings());
        assertEquals(Map.of("OCX_PATCHES", "x"), patched.getSettings());
        assertEquals(patched.getSettings(), session.getSettings());
        assertNotEquals(key(plain), key(patched));
    }

    @Test
    void theSnapshotFileIsKeyedByContentNotByPath() throws Exception {
        Path first =
                Files.writeString(
                        Files.createDirectories(temp.resolve("x")).resolve("snap.json"), "{}");
        Path second = Files.writeString(temp.resolve("y-other-name.json"), "{}");
        OcxLauncher one =
                launcher(
                        temp.resolve("a"),
                        Map.of("OCX_PATCH_SNAPSHOT", first.toString()),
                        Map.of(),
                        false);
        OcxLauncher two =
                launcher(
                        temp.resolve("b"),
                        Map.of(),
                        Map.of("OCX_PATCH_SNAPSHOT", second.toString()),
                        false);
        OcxLauncher none =
                launcher(temp.resolve("c"), Map.of("OCX_PATCH_SNAPSHOT", ""), Map.of(), false);
        assertEquals(List.of(first.toFile()), one.getPatchSnapshot());
        assertFalse(one.getSettings().containsKey("OCX_PATCH_SNAPSHOT"));
        assertEquals(key(one), key(two));
        assertEquals(List.of(), none.getPatchSnapshot());
        Files.writeString(second, "{\"changed\":true}");
        assertNotEquals(key(one), key(two));
        Method getter = OcxLauncher.class.getMethod("getPatchSnapshot");
        assertEquals(PathSensitivity.NONE, getter.getAnnotation(PathSensitive.class).value());
    }

    @Test
    void secretAndOwnedNamesNeverArrive() throws Exception {
        Map<String, String> ambient = new LinkedHashMap<>();
        ambient.put("OCX_AUTH_GHCR_IO_TOKEN", "secret");
        ambient.put("OCX_BINARY_PIN", "pin");
        ambient.put("OCX_PROJECT", "p");
        OcxLauncher launcher = launcher(temp.resolve("a"), ambient, Map.of(), false);
        assertEquals(Map.of(), launcher.getSettings());
        assertEquals(Map.of(), launcher.getTransportSettings());
    }

    @Test
    void theLauncherSurvivesSerializationAndEqualsByContent() throws Exception {
        OcxLauncher one =
                launcher(
                        temp.resolve("a"),
                        Map.of("OCX_PATCHES", "x", "OCX_HOME", "/h"),
                        Map.of(),
                        false);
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
        assertNotEquals(
                one, launcher(temp.resolve("a"), Map.of("OCX_PATCHES", "y"), Map.of(), false));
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
