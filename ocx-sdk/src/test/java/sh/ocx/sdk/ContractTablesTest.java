package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonArray;
import sh.ocx.sdk.json.JsonBoolean;
import sh.ocx.sdk.json.JsonObject;
import sh.ocx.sdk.json.JsonString;
import sh.ocx.sdk.json.JsonValue;

/**
 * C-123, C-135, S-148: the contract tables of the compiled classes against the vendored contract documents, which the
 * test reads through the class path.
 */
class ContractTablesTest {
    private static byte[] resource(String path) throws IOException {
        try (InputStream in = ContractTablesTest.class.getResourceAsStream(path)) {
            assertTrue(in != null, "no class path resource " + path);
            return in.readAllBytes();
        }
    }

    private static JsonValue field(JsonObject object, String key) {
        JsonValue value = object.get(key);
        assertTrue(value != null, "no member " + key);
        return java.util.Objects.requireNonNull(value);
    }

    private static JsonObject document(String path) throws IOException {
        return (JsonObject) Json.parseUtf8(resource(path));
    }

    /** Every command node of {@code cli.json} that carries a version, keyed by its words. */
    private static Map<String, JsonObject> commands(JsonObject node, Map<String, JsonObject> into) {
        JsonArray path = (JsonArray) field(node, "path");
        List<String> words = new ArrayList<>();
        for (JsonValue word : path.items()) {
            words.add(((JsonString) word).value());
        }
        if (!words.isEmpty() && !((JsonArray) field(node, "output")).items().isEmpty()) {
            into.put(String.join(" ", words), node);
        }
        JsonValue children = node.get("commands");
        if (children instanceof JsonArray array) {
            for (JsonValue child : array.items()) {
                commands((JsonObject) child, into);
            }
        }
        return into;
    }

    private static Map<String, JsonObject> cliCommands() throws IOException {
        return commands(
                (JsonObject) field(document("/contract/cli.json"), "root"), new TreeMap<>());
    }

    private static List<String> lines(String path) throws IOException {
        return new String(resource(path), StandardCharsets.UTF_8)
                .lines()
                .filter(l -> !l.isBlank())
                .toList();
    }

    @Test
    void publicEnvListsTheSortedNamesWithTheirSecretFlags() throws IOException {
        Map<String, Boolean> expected = new TreeMap<>();
        for (JsonValue entry : ((JsonArray) field(document("/contract/cli.json"), "env")).items()) {
            JsonObject variable = (JsonObject) entry;
            if ("public".equals(((JsonString) field(variable, "visibility")).value())) {
                expected.put(
                        ((JsonString) field(variable, "name")).value(),
                        ((JsonBoolean) field(variable, "secret")).value());
            }
        }
        assertEquals(57, expected.size());
        Map<String, Boolean> actual = new java.util.LinkedHashMap<>();
        for (EnvVar variable : PublicEnv.all()) {
            actual.put(variable.getName(), variable.isSecret());
        }
        assertEquals(expected, actual);
        assertEquals(
                new ArrayList<>(expected.keySet()),
                new ArrayList<>(actual.keySet()),
                "not in sorted order");
    }

    @Test
    void envNamesHaveNoPublicConstructor() {
        assertEquals(0, EnvName.class.getConstructors().length);
        assertEquals(0, EnvPattern.class.getConstructors().length);
        assertEquals("OCX_AUTH_a.b_TOKEN", PublicEnv.OCX_AUTH_REGISTRY_TOKEN.fill("a.b").getName());
    }

    @Test
    void everyCommandPathIsKnownAndAnInventedOneIsNot() throws IOException {
        SortedSet<String> expected = new TreeSet<>(cliCommands().keySet());
        assertEquals(78, expected.size());
        assertEquals(expected, Contract.commands());
        for (String command : expected) {
            assertTrue(Contract.isKnownCommand(command), command);
        }
        assertFalse(Contract.isKnownCommand("no such command"));
        assertFalse(Contract.isKnownCommand("package"));
    }

    @Test
    void passthroughIsTheCommandsWhoseOutputIsPassthrough() throws IOException {
        SortedSet<String> expected = new TreeSet<>();
        cliCommands()
                .forEach((command, node) -> {
                    for (JsonValue mode : ((JsonArray) field(node, "output")).items()) {
                        if ("passthrough"
                                .equals(((JsonString) field((JsonObject) mode, "type")).value())) {
                            expected.add(command);
                        }
                    }
                });
        assertFalse(expected.isEmpty());
        SortedSet<String> actual = new TreeSet<>();
        for (String command : Contract.commands()) {
            if (Contract.isPassthrough(command)) {
                actual.add(command);
            }
        }
        assertEquals(expected, actual);
        assertFalse(Contract.isPassthrough("no such command"));
    }

    @Test
    void mutatingIsTheVendoredTable() throws IOException {
        List<String> listed = lines("/tables/mutating.txt");
        assertFalse(listed.isEmpty());
        for (String command : listed) {
            assertTrue(Contract.isKnownCommand(command), "not a known command: " + command);
        }
        SortedSet<String> actual = new TreeSet<>();
        for (String command : Contract.commands()) {
            if (Contract.isMutating(command)) {
                actual.add(command);
            }
        }
        assertEquals(new TreeSet<>(listed), actual);
        assertFalse(Contract.isMutating("no such command"));
    }

    @Test
    void reportsMatchRootsWithoutErrorDocument() throws IOException, IllegalAccessException {
        SortedSet<String> expected = new TreeSet<>();
        for (String name :
                ((JsonObject) field(document("/contract/reports.json"), "reports"))
                        .members()
                        .keySet()) {
            expected.add(name);
        }
        assertEquals(62, expected.size());

        SortedSet<String> handles = new TreeSet<>();
        for (Field field : Roots.class.getFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == Root.class) {
                handles.add(((Root<?>) field.get(null)).getName());
            }
        }
        assertEquals(63, handles.size());
        assertTrue(handles.remove("ErrorDocument"));
        assertEquals(expected, handles);

        SortedSet<String> reports = Contract.reports();
        assertEquals(expected, reports);
        assertEquals(new ArrayList<>(expected), new ArrayList<>(reports), "not in natural order");
        assertFalse(reports.contains("ErrorDocument"));
        assertThrows(UnsupportedOperationException.class, () -> reports.add("Zzz"));
        assertThrows(UnsupportedOperationException.class, () -> reports.remove("About"));
        for (String name : reports) {
            assertTrue(Contract.reportVersion(name) > 0, name);
        }
    }
}
