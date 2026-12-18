package sh.ocx.gradle.support;

import groovy.json.JsonSlurper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** The guide snippets of {@code src/functionalTest/snippets}: an index of keys over files that hold the snippet text only. */
public final class SnippetLibrary {

    /** One row of {@code index.json}. */
    public record Entry(String key, String language, String file) {}

    private final Path dir;
    private final List<Entry> entries;

    private SnippetLibrary(Path dir, List<Entry> entries) {
        this.dir = dir;
        this.entries = List.copyOf(entries);
    }

    /** Reads the library the driver points at. */
    public static SnippetLibrary load() {
        return load(FunctionalSupport.snippetsDir());
    }

    /** Reads the library in a directory. */
    public static SnippetLibrary load(Path dir) {
        Path index = dir.resolve("index.json");
        Object parsed;
        try {
            parsed = new JsonSlurper().parseText(Files.readString(index, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + index, e);
        }
        if (!(parsed instanceof Map<?, ?> root)
                || !(root.get("snippets") instanceof List<?> rows)) {
            throw new IllegalStateException(index + " has no 'snippets' list");
        }
        List<Entry> read = new ArrayList<>();
        for (Object row : rows) {
            if (!(row instanceof Map<?, ?> fields)) {
                throw new IllegalStateException(
                        index + " holds a snippet row that is not an object: " + row);
            }
            read.add(
                    new Entry(
                            field(fields, "key"),
                            field(fields, "language"),
                            field(fields, "file")));
        }
        return new SnippetLibrary(dir, read);
    }

    private static String field(Map<?, ?> fields, String name) {
        Object value = fields.get(name);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException("a snippet row has no '" + name + "': " + fields);
        }
        return text;
    }

    /** Returns the directory of the library. */
    public Path dir() {
        return dir;
    }

    /** Returns every row of the index, in file order. */
    public List<Entry> entries() {
        return entries;
    }

    /** Returns the distinct keys, sorted. */
    public List<String> keys() {
        TreeSet<String> keys = new TreeSet<>();
        for (Entry entry : entries) {
            keys.add(entry.key());
        }
        return List.copyOf(keys);
    }

    /** Returns the languages a key has, sorted. */
    public List<String> languages(String key) {
        TreeSet<String> languages = new TreeSet<>();
        for (Entry entry : entries) {
            if (entry.key().equals(key)) {
                languages.add(entry.language());
            }
        }
        return List.copyOf(languages);
    }

    /** Returns the text of a snippet exactly as the file holds it, or fails naming the key and the language. */
    public String text(String key, String language) {
        for (Entry entry : entries) {
            if (entry.key().equals(key) && entry.language().equals(language)) {
                Path file = dir.resolve(entry.file());
                try {
                    return Files.readString(file, StandardCharsets.UTF_8);
                } catch (IOException e) {
                    throw new UncheckedIOException(
                            "snippet '"
                                    + key
                                    + "' ("
                                    + language
                                    + ") names "
                                    + file
                                    + ", which cannot be read",
                            e);
                }
            }
        }
        throw new IllegalStateException(
                "no snippet '" + key + "' in language '" + language + "'; the index has " + keys());
    }
}
