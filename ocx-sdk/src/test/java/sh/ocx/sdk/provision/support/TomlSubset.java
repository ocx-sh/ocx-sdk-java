package sh.ocx.sdk.provision.support;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A reader of the one TOML shape the knob files use: {@code [[knob]]} tables whose keys are {@code name}, {@code origin},
 * {@code class} and {@code note}, each a basic string on one line. It refuses an unknown key, a missing key, a duplicate
 * name, a line it does not understand and a file with no row, as the Rust parity test's strict deserializer does.
 */
public final class TomlSubset {
    /** One row of a knob file. */
    public record Knob(String name, String origin, String knobClass, String note) {}

    private static final Set<String> KEYS = Set.of("name", "origin", "class", "note");

    private TomlSubset() {}

    /**
     * Reads a knob file from the test class path.
     *
     * @param resource the resource path, such as {@code knobs/jvm-knobs.toml}
     * @return the rows in file order
     * @throws IllegalArgumentException when the file is missing or malformed
     */
    public static List<Knob> readResource(String resource) {
        try (InputStream in = TomlSubset.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalArgumentException("no test resource " + resource);
            }
            return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), resource);
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot read " + resource, e);
        }
    }

    /**
     * Parses the text of a knob file.
     *
     * @param text the file text
     * @param label the name used in error messages
     * @return the rows in file order
     * @throws IllegalArgumentException when the text is malformed
     */
    public static List<Knob> parse(String text, String label) {
        List<java.util.Map<String, String>> rows = new ArrayList<>();
        java.util.Map<String, String> current = null;
        int number = 0;
        for (String raw : text.split("\n", -1)) {
            number++;
            String line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.equals("[[knob]]")) {
                current = new java.util.HashMap<>();
                rows.add(current);
                continue;
            }
            int equals = line.indexOf(" = ");
            if (current == null || equals < 0) {
                throw new IllegalArgumentException(
                        label + ":" + number + ": not understood: " + line);
            }
            String key = line.substring(0, equals);
            if (!KEYS.contains(key)) {
                throw new IllegalArgumentException(label + ":" + number + ": unknown key " + key);
            }
            if (current.put(key, string(line.substring(equals + 3), label, number)) != null) {
                throw new IllegalArgumentException(label + ":" + number + ": duplicate key " + key);
            }
        }
        List<Knob> knobs = new ArrayList<>();
        Set<String> names = new HashSet<>();
        for (java.util.Map<String, String> row : rows) {
            if (!row.keySet().equals(KEYS)) {
                throw new IllegalArgumentException(
                        label + ": a row lacks one of " + KEYS + ": " + row);
            }
            Knob knob =
                    new Knob(row.get("name"), row.get("origin"), row.get("class"), row.get("note"));
            if (!names.add(knob.name())) {
                throw new IllegalArgumentException(label + ": duplicate name " + knob.name());
            }
            knobs.add(knob);
        }
        if (knobs.isEmpty()) {
            throw new IllegalArgumentException(label + " holds no row");
        }
        return knobs;
    }

    private static String string(String value, String label, int number) {
        if (value.length() < 2
                || value.charAt(0) != '"'
                || value.charAt(value.length() - 1) != '"') {
            throw new IllegalArgumentException(
                    label + ":" + number + ": not a basic string: " + value);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < value.length() - 1; i++) {
            char c = value.charAt(i);
            if (c == '\\' && i + 1 < value.length() - 1) {
                char next = value.charAt(++i);
                out.append(next == 'n' ? '\n' : next);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
