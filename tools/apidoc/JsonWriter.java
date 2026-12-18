package apidoc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Writes the data model as the committed bytes of design section 3.8. The model holds maps in key order, lists, strings,
 * numbers, booleans and {@link Token}s; one writer decides every byte, so a run over the same sources gives the same files.
 */
final class JsonWriter {
    private JsonWriter() {}

    /** A type in a signature: a page link ({@code r}) or a link outside the site ({@code u}). It is written on one line. */
    record Token(String text, String key, String target) {}

    /** A map of the given keys and values, in that order, with every null, empty list and empty map left out. */
    static Map<String, Object> obj(Object... keyValues) {
        var map = new LinkedHashMap<String, Object>();
        for (int i = 0; i < keyValues.length; i += 2) {
            var value = keyValues[i + 1];
            boolean empty = value == null
                    || value instanceof Collection<?> c && c.isEmpty()
                    || value instanceof Map<?, ?> m && m.isEmpty();
            if (!empty) map.put((String) keyValues[i], value);
        }
        return map;
    }

    static String write(Object value) {
        return write(value, 0) + "\n";
    }

    private static String write(Object value, int depth) {
        if (isLeaf(value)) return compact(value);
        var pad = "  ".repeat(depth);
        if (value instanceof List<?> list) {
            if (isFlat(list)) return compact(list);
            var items = new ArrayList<String>();
            for (var item : list) items.add(pad + "  " + write(item, depth + 1));
            return "[\n" + String.join(",\n", items) + "\n" + pad + "]";
        }
        var items = new ArrayList<String>();
        for (var entry : ((Map<?, ?>) value).entrySet()) {
            items.add(pad + "  " + string((String) entry.getKey()) + ": " + write(entry.getValue(), depth + 1));
        }
        return "{\n" + String.join(",\n", items) + "\n" + pad + "}";
    }

    private static boolean isLeaf(Object v) {
        return v instanceof String || v instanceof Number || v instanceof Boolean || v instanceof Token;
    }

    /** A list of leaves is one line when it holds a token or its one-line text is at most 80 UTF-16 units. */
    private static boolean isFlat(List<?> list) {
        return list.stream().allMatch(JsonWriter::isLeaf)
                && (list.stream().anyMatch(Token.class::isInstance) || compact(list).length() <= 80);
    }

    private static String compact(Object v) {
        if (v instanceof List<?> list) return list.stream().map(JsonWriter::compact).collect(Collectors.joining(", ", "[", "]"));
        if (v instanceof Token t) return "{\"t\": " + string(t.text()) + ", \"" + t.key() + "\": " + string(t.target()) + "}";
        return v instanceof String s ? string(s) : String.valueOf(v);
    }

    /** Escapes {@code "} and backslash, the three named controls, and every other control below U+0020 as {@code \\u00xx}. */
    private static String string(String s) {
        var b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.append('"').toString();
    }
}
