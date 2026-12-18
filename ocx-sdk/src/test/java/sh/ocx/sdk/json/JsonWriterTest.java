package sh.ocx.sdk.json;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * C-110, C-171 and S-114: the compact writer against bytes {@code serde_json::to_vec} wrote. The fixture and its
 * {@code PROVENANCE} sit in {@code src/test/resources/serde}; one document per line, in the order of {@link #CASES}.
 */
class JsonWriterTest {
    private static final Path FIXTURE = Path.of("src/test/resources/serde/compact.jsonl");

    private static final List<JsonValue> CASES = cases();

    private static List<JsonValue> cases() {
        StringBuilder controls = new StringBuilder();
        for (char c = 0; c < 0x20; c++) {
            controls.append(c);
        }
        controls.append("\"\\\u007f/");
        Map<String, JsonValue> root = new LinkedHashMap<>();
        root.put(
                "a",
                new JsonArray(
                        List.of(
                                new JsonNumber("1"),
                                new JsonNumber("2.5"),
                                new JsonBoolean(true),
                                JsonNull.INSTANCE,
                                new JsonString("x"))));
        root.put("b", new JsonObject(Map.of("c", new JsonObject(Map.of()))));
        root.put("d", new JsonArray(List.of()));
        return List.of(
                new JsonObject(root),
                new JsonArray(
                        List.of(
                                new JsonNumber("1"),
                                new JsonString("two"),
                                new JsonArray(List.of(new JsonNumber("3"))),
                                new JsonObject(Map.of("four", new JsonNumber("4"))))),
                new JsonString(controls.toString()),
                new JsonString("\u00e9\u65e5\u672c\uD83D\uDE00\u2028\uFFFF"),
                new JsonNumber("-12500.0"),
                new JsonBoolean(true),
                new JsonBoolean(false),
                JsonNull.INSTANCE);
    }

    @Test
    void matchesSerdeCompactForm() throws IOException {
        StringBuilder expected = new StringBuilder();
        for (JsonValue value : CASES) {
            expected.append(value).append('\n');
        }
        assertArrayEquals(
                Files.readAllBytes(FIXTURE), expected.toString().getBytes(StandardCharsets.UTF_8));
        for (JsonValue value : CASES) {
            assertEquals(JsonWriter.write(value), String.valueOf(value));
            assertArrayEquals(
                    String.valueOf(value).getBytes(StandardCharsets.UTF_8), Json.writeUtf8(value));
        }
    }
}
