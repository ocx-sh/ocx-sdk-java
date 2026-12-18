package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.gradle.api.provider.ValueSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import sh.ocx.gradle.OcxEnvironment;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.types.EnvVars;

/** The results of a value source: Gradle compares a recomputed result with the stored one by content. */
class ValueResultEqualsTest {
    private static final String REPORT =
            """
            {
              "items": [
                {"key": "PATH", "value": "/a/bin", "kind": "path", "separator": ":", "package": "ocx.sh/jq:1"},
                {"key": "HOME_TOOL", "value": "/a", "kind": "constant", "package": "ocx.sh/jq:1"},
                {"key": "PROJECT_VAR", "value": "x", "kind": "constant"},
                {"key": "OTHER", "value": "y", "kind": "brand-new-kind"}
              ],
              "binaries": [{"name": "jq", "package": "ocx.sh/jq:1"}, {"name": "yq"}],
              "entrypoints": [{"name": "run", "package": "ocx.sh/jq:1"}],
              "integrations": [{"integration_key": "shell", "package": "ocx.sh/jq:1", "payload": {"path": "/a/integration"}}],
              "advisories": []
            }
            """;

    private static EnvVars report() {
        return EnvVars.fromJson(Json.parse(REPORT));
    }

    @Test
    void capturedBytesCompareAndHashByContent() {
        CapturedBytes first = new CapturedBytes(new byte[] {1, 2, 3});
        CapturedBytes second = new CapturedBytes(new byte[] {1, 2, 3});

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, new CapturedBytes(new byte[] {1, 2, 4}));
        assertNotEquals(first, new CapturedBytes(new byte[] {1, 2}));
        assertNotEquals(first, new byte[] {1, 2, 3});
        assertEquals(new CapturedBytes(new byte[0]), new CapturedBytes(new byte[0]));
    }

    @Test
    void capturedBytesHandOutAFreshCopyAndKeepTheirOwn() {
        byte[] source = {1, 2, 3};
        CapturedBytes value = new CapturedBytes(source);
        source[0] = 9;

        byte[] first = value.copy();
        first[1] = 9;

        assertNotSame(first, value.copy());
        assertEquals(new CapturedBytes(new byte[] {1, 2, 3}), value);
        assertEquals(List.of((byte) 1, (byte) 2, (byte) 3), toList(value.copy()));
    }

    @Test
    void capturedBytesSurviveARoundTrip() throws IOException, ClassNotFoundException {
        CapturedBytes value = new CapturedBytes(new byte[] {0, -1, 127});

        Object copy = roundTrip(value);

        assertEquals(value, copy);
        assertEquals(value.hashCode(), copy.hashCode());
    }

    @Test
    void environmentValuesCompareAndHashByContent() {
        EnvironmentValue first = EnvironmentValue.fromReport(report());
        EnvironmentValue second = EnvironmentValue.fromReport(report());

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertNotEquals(first, "env");
    }

    @Test
    void environmentValuesDifferInAnyList() {
        EnvironmentValue base = EnvironmentValue.fromReport(report());

        assertNotEquals(
                base,
                EnvironmentValue.fromReport(
                        report("\"value\": \"/a/bin\"", "\"value\": \"/b/bin\"")));
        assertNotEquals(
                base, EnvironmentValue.fromReport(report("\"name\": \"yq\"", "\"name\": \"xq\"")));
        assertNotEquals(
                base, EnvironmentValue.fromReport(report("\"name\": \"run\"", "\"name\": \"go\"")));
        assertNotEquals(
                base,
                EnvironmentValue.fromReport(
                        report("\"separator\": \":\"", "\"separator\": \";\"")));
        assertNotEquals(
                base,
                EnvironmentValue.fromReport(
                        report(
                                "\"kind\": \"constant\", \"package\": \"ocx.sh/jq:1\"",
                                "\"kind\": \"default\", \"package\": \"ocx.sh/jq:1\"")));
        assertNotEquals(
                base,
                EnvironmentValue.fromReport(
                        report(
                                "\"key\": \"PROJECT_VAR\", \"value\": \"x\", \"kind\": \"constant\"",
                                "\"key\": \"PROJECT_VAR\", \"value\": \"x\", \"kind\": \"constant\", \"package\": \"p\"")));
    }

    @Test
    void theEntriesKeepTheReportOrderAndEveryColumn() {
        List<OcxEnvironment.Entry> entries = EnvironmentValue.fromReport(report()).getEntries();

        assertEquals(
                List.of("PATH", "HOME_TOOL", "PROJECT_VAR", "OTHER"),
                entries.stream().map(OcxEnvironment.Entry::getKey).collect(Collectors.toList()),
                "the rows keep the order of the report");
        OcxEnvironment.Entry path = entries.get(0);
        assertEquals("/a/bin", path.getValue());
        assertEquals("path", path.getKind());
        assertEquals(":", path.getSeparator());
        assertEquals("ocx.sh/jq:1", path.getPackage());
        OcxEnvironment.Entry project = entries.get(2);
        assertNull(project.getSeparator());
        assertNull(project.getPackage(), "a project [env] row has no package");
        assertEquals(
                "brand-new-kind",
                entries.get(3).getKind(),
                "an unknown kind is kept as the report states it");
    }

    @Test
    void entriesCompareInOrder() {
        List<OcxEnvironment.Entry> entries = EnvironmentValue.fromReport(report()).getEntries();
        List<OcxEnvironment.Entry> again = EnvironmentValue.fromReport(report()).getEntries();
        List<OcxEnvironment.Entry> reversed = new ArrayList<>(entries);
        Collections.swap(reversed, 0, 1);

        assertEquals(again, entries);
        assertEquals(again.get(0).hashCode(), entries.get(0).hashCode());
        assertNotEquals(reversed, entries, "the order of the rows is part of the value");
        assertNotEquals(entries.get(0), entries.get(1));
    }

    @Test
    void theNamesOfBinariesAndEntrypointsAreCopied() {
        EnvironmentValue value = EnvironmentValue.fromReport(report());

        assertEquals(List.of("jq", "yq"), value.getBinaries());
        assertEquals(List.of("run"), value.getEntrypoints());
    }

    @Test
    void anEmptyReportGivesEmptyLists() {
        EnvironmentValue value =
                EnvironmentValue.fromReport(
                        EnvVars.fromJson(
                                Json.parse(
                                        "{\"items\":[],\"binaries\":[],\"entrypoints\":[],\"integrations\":[],\"advisories\":[]}")));

        assertTrue(value.getEntries().isEmpty());
        assertTrue(value.getBinaries().isEmpty());
        assertTrue(value.getEntrypoints().isEmpty());
    }

    @Test
    void theValueCarriesNoPathFieldAndNoIntegrations() {
        EnvironmentValue value = EnvironmentValue.fromReport(report());

        Set<String> fields = new TreeSet<>();
        for (Class<?> type : List.of(EnvironmentValue.class, entryClass(value))) {
            for (var field : type.getDeclaredFields()) {
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    fields.add(type.getSimpleName() + "." + field.getName());
                }
            }
        }
        assertFalse(
                fields.stream()
                        .anyMatch(name -> name.toLowerCase(java.util.Locale.ROOT).contains("path")),
                "no path field: " + fields);
        assertFalse(
                fields.stream()
                        .anyMatch(name ->
                                name.toLowerCase(java.util.Locale.ROOT).contains("integration")),
                "no integrations: " + fields);
        assertFalse(
                fields.stream().anyMatch(name -> name.endsWith("Map") || name.endsWith(".merged")),
                "no merged map: " + fields);
        assertTrue(fields.size() >= 4, "the scan saw the fields: " + fields);
    }

    @Test
    void anEnvironmentSurvivesARoundTrip() throws IOException, ClassNotFoundException {
        EnvironmentValue value = EnvironmentValue.fromReport(report());
        assertTrue(Serializable.class.isAssignableFrom(EnvironmentValue.class));
        assertTrue(Serializable.class.isAssignableFrom(OcxEnvironment.Entry.class));

        Object copy = roundTrip(value);

        assertEquals(value, copy);
        assertEquals(value.hashCode(), copy.hashCode());
        assertEquals(value.getEntries(), ((EnvironmentValue) copy).getEntries());
    }

    @Test
    void everyValueSourceResultOverridesEqualsAndHashCode() throws IOException, URISyntaxException {
        Set<Class<?>> results = new TreeSet<>(java.util.Comparator.comparing(Class::getName));
        int sources = 0;
        for (Class<?> type : internalClasses()) {
            if (!ValueSource.class.isAssignableFrom(type) || type.isInterface()) {
                continue;
            }
            sources++;
            Class<?> result = resultOf(type);
            if (result != null && !result.isInterface()) {
                results.add(result);
            }
        }
        // CaptureValueSource returns the Serializable supertype; its parts are these two classes.
        results.add(CapturedBytes.class);
        results.add(ExecResultValue.class);

        assertTrue(sources >= 2, "the scan found the value sources: " + sources);
        assertTrue(results.contains(EnvironmentValue.class), "the scan found " + results);
        for (Class<?> result : results) {
            assertOverridesEquality(result);
        }
        for (Class<?> nested : List.of(entryClass(EnvironmentValue.fromReport(report())))) {
            assertOverridesEquality(nested);
        }
    }

    private static void assertOverridesEquality(Class<?> type) {
        assertTrue(
                declares(type, "equals", Object.class), type.getName() + " must override equals");
        assertTrue(declares(type, "hashCode"), type.getName() + " must override hashCode");
    }

    private static boolean declares(Class<?> type, String name, Class<?>... parameters) {
        try {
            return type.getDeclaredMethod(name, parameters) != null;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static @Nullable Class<?> resultOf(Class<?> source) {
        for (Type type : source.getGenericInterfaces()) {
            if (type instanceof ParameterizedType parameterized
                    && parameterized.getRawType() == ValueSource.class
                    && parameterized.getActualTypeArguments()[0] instanceof Class<?> result) {
                return result;
            }
        }
        return null;
    }

    private static List<Class<?>> internalClasses() throws IOException, URISyntaxException {
        Path root =
                Path.of(
                        ExecResultValue.class
                                .getProtectionDomain()
                                .getCodeSource()
                                .getLocation()
                                .toURI());
        Path directory = root.resolve("sh/ocx/gradle/internal");
        List<Class<?>> classes = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.collect(Collectors.toList())) {
                String name = file.getFileName().toString();
                if (name.endsWith(".class")
                        && !name.contains("$")
                        && !name.equals("package-info.class")) {
                    try {
                        classes.add(
                                Class.forName(
                                        "sh.ocx.gradle.internal."
                                                + name.substring(0, name.length() - 6)));
                    } catch (ClassNotFoundException e) {
                        throw new IllegalStateException(e);
                    }
                }
            }
        }
        assertFalse(classes.isEmpty(), "the scan found the classes of " + directory);
        return classes;
    }

    private static Class<?> entryClass(EnvironmentValue value) {
        OcxEnvironment.Entry first = value.getEntries().get(0);
        assertNotNull(first);
        return first.getClass();
    }

    private static EnvVars report(String from, String to) {
        assertTrue(REPORT.contains(from), "the fixture holds " + from);
        return EnvVars.fromJson(Json.parse(REPORT.replace(from, to)));
    }

    private static List<Byte> toList(byte[] bytes) {
        List<Byte> list = new ArrayList<>();
        for (byte value : bytes) {
            list.add(value);
        }
        return list;
    }

    private static Object roundTrip(Object value) throws IOException, ClassNotFoundException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return in.readObject();
        }
    }
}
