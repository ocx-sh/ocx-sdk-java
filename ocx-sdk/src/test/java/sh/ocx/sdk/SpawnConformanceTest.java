package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractMap.SimpleImmutableEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonArray;
import sh.ocx.sdk.json.JsonNull;
import sh.ocx.sdk.json.JsonObject;
import sh.ocx.sdk.json.JsonString;
import sh.ocx.sdk.json.JsonValue;

/**
 * C-116, S-123: every case of the shared {@code spawn/cases.json} gives the child environment the case names, as a
 * multiset with the binary pin last, under the exact and the Windows name rule. The rule is a pure function, so it runs
 * on every operating system.
 */
class SpawnConformanceTest {
    private static final int FLOOR = 14;

    @Test
    void everyCase() throws IOException {
        Path file = Path.of(System.getenv("SDKGEN_CORPUS")).resolve("spawn/cases.json");
        JsonObject root = (JsonObject) Json.parseUtf8(Files.readAllBytes(file));
        List<JsonValue> cases = ((JsonArray) member(root, "cases")).items();
        assertTrue(
                cases.size() >= FLOOR,
                "the corpus holds " + cases.size() + " spawn cases, floor " + FLOOR);
        for (JsonValue item : cases) {
            JsonObject spawn = (JsonObject) item;
            String name = ((JsonString) member(spawn, "name")).value();
            Path binary = Path.of(((JsonString) member(spawn, "binary")).value());
            List<Map.Entry<String, String>> parent = plain(pairs(member(spawn, "parent")));
            List<Map.Entry<String, @Nullable String>> caller = pairs(member(spawn, "caller"));
            // The pin is the binary path as the OS renders it; the corpus spells it with `/`.
            List<Map.Entry<String, String>> child =
                    new ArrayList<>(plain(pairs(member(spawn, "child"))));
            for (int i = 0; i < child.size(); i++) {
                if (child.get(i).getKey().equals("OCX_BINARY_PIN")) {
                    assertEquals(
                            Path.of(((JsonString) member(spawn, "binary")).value()),
                            Path.of(child.get(i).getValue()),
                            "case " + name + ": the corpus pin names the binary");
                    child.set(i, new SimpleImmutableEntry<>("OCX_BINARY_PIN", binary.toString()));
                }
            }
            List<String> expected = sorted(child);
            for (boolean windowsNames : new boolean[] {false, true}) {
                List<Map.Entry<String, String>> actual =
                        ChildEnvironment.build(
                                parent, new ArrayList<>(caller), binary, windowsNames);
                String where =
                        "case " + name + ", " + (windowsNames ? "Windows" : "exact") + " name rule";
                assertEquals(expected, sorted(actual), where);
                assertEquals(
                        "OCX_BINARY_PIN=" + binary,
                        actual.get(actual.size() - 1).getKey()
                                + "="
                                + actual.get(actual.size() - 1).getValue(),
                        where + ": the pin is last");
            }
        }
    }

    private static List<Map.Entry<String, @Nullable String>> pairs(JsonValue value) {
        List<Map.Entry<String, @Nullable String>> out = new ArrayList<>();
        for (JsonValue pair : ((JsonArray) value).items()) {
            List<JsonValue> two = ((JsonArray) pair).items();
            String key = ((JsonString) two.get(0)).value();
            @Nullable String text =
                    two.get(1) instanceof JsonNull ? null : ((JsonString) two.get(1)).value();
            out.add(new SimpleImmutableEntry<>(key, text));
        }
        return out;
    }

    private static List<Map.Entry<String, String>> plain(
            List<Map.Entry<String, @Nullable String>> pairs) {
        List<Map.Entry<String, String>> out = new ArrayList<>();
        for (Map.Entry<String, @Nullable String> pair : pairs) {
            out.add(
                    new SimpleImmutableEntry<>(
                            pair.getKey(), Objects.requireNonNull(pair.getValue())));
        }
        return out;
    }

    private static JsonValue member(JsonObject object, String key) {
        return Objects.requireNonNull(object.get(key), key);
    }

    private static List<String> sorted(List<? extends Map.Entry<String, ?>> environment) {
        return environment.stream().map(e -> e.getKey() + "=" + e.getValue()).sorted().toList();
    }
}
