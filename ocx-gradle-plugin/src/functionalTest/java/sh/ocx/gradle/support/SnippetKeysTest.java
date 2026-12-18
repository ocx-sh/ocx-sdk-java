package sh.ocx.gradle.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The snippet index, the snippet files and the fixtures built from them agree. */
class SnippetKeysTest {

    private static final Pattern VERSION_LITERAL =
            Pattern.compile("version\\s+[\"']([^\"']+)[\"']");

    /** The snippets of the design: key to the languages it has. */
    private static final Map<String, List<String>> EXPECTED =
            new TreeMap<>(
                    Map.ofEntries(
                            Map.entry("apply", List.of("groovy", "kotlin")),
                            Map.entry("binary-properties", List.of("properties")),
                            Map.entry("project-mode", List.of("groovy", "kotlin")),
                            Map.entry("project-file", List.of("groovy", "kotlin")),
                            Map.entry("launcher-project-file", List.of("groovy", "kotlin")),
                            Map.entry("adhoc", List.of("groovy", "kotlin")),
                            Map.entry("session", List.of("groovy", "kotlin")),
                            Map.entry("exec-task", List.of("groovy", "kotlin")),
                            Map.entry("host-independent", List.of("groovy", "kotlin")),
                            Map.entry("capture", List.of("groovy", "kotlin")),
                            Map.entry("environment", List.of("groovy", "kotlin")),
                            Map.entry("custom-task", List.of("groovy", "java", "kotlin")),
                            Map.entry("worker", List.of("java"))));

    private static final Pattern MARKER = Pattern.compile("^\\s*//@snippet ([a-z0-9-]+)\\s*$");

    /** A test that reads a snippet by its literal key and language. */
    private static final Pattern DIRECT_READ =
            Pattern.compile("\\.text\\(\\s*\"([a-z0-9-]+)\"\\s*,\\s*\"([a-z]+)\"\\s*\\)");

    private final SnippetLibrary library = SnippetLibrary.load();

    @Test
    void everyIndexRowNamesAFileThatExists() {
        assertFalse(library.entries().isEmpty(), "the index lists no snippet");
        for (SnippetLibrary.Entry entry : library.entries()) {
            assertTrue(
                    Files.isRegularFile(library.dir().resolve(entry.file())),
                    "snippet '"
                            + entry.key()
                            + "' ("
                            + entry.language()
                            + ") names "
                            + entry.file()
                            + ", which does not exist");
        }
    }

    @Test
    void everySnippetFileHasAnIndexRow() throws IOException {
        Set<String> indexed =
                library.entries().stream()
                        .map(SnippetLibrary.Entry::file)
                        .collect(Collectors.toSet());
        Set<String> onDisk;
        try (Stream<Path> files = Files.walk(library.dir())) {
            onDisk =
                    files.filter(Files::isRegularFile)
                            .map(file ->
                                    library.dir().relativize(file).toString().replace('\\', '/'))
                            .filter(name -> !name.equals("index.json"))
                            .collect(Collectors.toSet());
        }
        assertFalse(onDisk.isEmpty(), "no snippet file was found below " + library.dir());
        Set<String> orphans = new HashSet<>(onDisk);
        orphans.removeAll(indexed);
        assertTrue(orphans.isEmpty(), "snippet files with no key in index.json: " + orphans);
    }

    @Test
    void theIndexHoldsEachKeyAndLanguageOnce() {
        Set<String> seen = new HashSet<>();
        for (SnippetLibrary.Entry entry : library.entries()) {
            assertTrue(
                    seen.add(entry.key() + "/" + entry.language()),
                    "the index lists '" + entry.key() + "' twice in " + entry.language());
        }
    }

    @Test
    void theKeysAndLanguagesAreThoseOfTheDesign() {
        assertEquals(List.copyOf(EXPECTED.keySet()), library.keys());
        for (Map.Entry<String, List<String>> expected : EXPECTED.entrySet()) {
            assertEquals(
                    expected.getValue(),
                    library.languages(expected.getKey()),
                    "languages of '" + expected.getKey() + "'");
        }
    }

    @Test
    void everySnippetIsNonEmptyAndEndsInANewline() {
        for (SnippetLibrary.Entry entry : library.entries()) {
            String text = library.text(entry.key(), entry.language());
            assertFalse(
                    text.isBlank(),
                    "snippet '" + entry.key() + "' (" + entry.language() + ") is empty");
            assertTrue(
                    text.endsWith("\n"),
                    "snippet '"
                            + entry.key()
                            + "' ("
                            + entry.language()
                            + ") does not end in a newline");
        }
    }

    @Test
    void aVersionLiteralOfASnippetIsTheVersionOfGradleProperties() throws IOException {
        String version = projectVersion();
        int literals = 0;
        for (SnippetLibrary.Entry entry : library.entries()) {
            Matcher matcher = VERSION_LITERAL.matcher(library.text(entry.key(), entry.language()));
            while (matcher.find()) {
                literals++;
                assertEquals(
                        version,
                        matcher.group(1),
                        "version literal of snippet '"
                                + entry.key()
                                + "' ("
                                + entry.language()
                                + ")");
            }
        }
        assertTrue(
                literals >= 2,
                "expected the apply snippets of both DSLs to carry a version literal, found "
                        + literals);
    }

    @Test
    void theBasicFixturesHoldTheirSnippetsVerbatim() {
        for (String fixture : List.of("kts-basic", "groovy-basic")) {
            String language = fixture.startsWith("kts") ? "kotlin" : "groovy";
            String script = FixtureProject.render(fixture);
            for (String key : List.of("apply", "project-mode", "exec-task", "adhoc")) {
                String text = library.text(key, language);
                String body =
                        text.lines()
                                .filter(line -> !line.startsWith("import "))
                                .collect(Collectors.joining("\n", "", "\n"));
                assertTrue(
                        script.contains(body),
                        fixture + " does not hold the snippet '" + key + "' verbatim");
                text.lines()
                        .filter(line -> line.startsWith("import "))
                        .forEach(line ->
                                assertTrue(
                                        script.contains(line + "\n"),
                                        fixture + " lacks the import of '" + key + "': " + line));
            }
            assertEquals(
                    1,
                    script.lines()
                            .filter(line -> line.equals("import sh.ocx.gradle.OcxExec"))
                            .count(),
                    fixture + ": an import appears once");
        }
    }

    @Test
    void everySnippetIsBuiltByATest() throws IOException {
        Path root = Paths.get(FunctionalSupport.property("ocx.root.dir"));
        StringBuilder sources = new StringBuilder();
        try (Stream<Path> files =
                Files.walk(root.resolve("ocx-gradle-plugin/src/functionalTest/java"))) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                // This class names every key in its own text, so it proves nothing about the
                // others.
                if (!file.getFileName().toString().equals("SnippetKeysTest.java")) {
                    sources.append(Files.readString(file, StandardCharsets.UTF_8)).append('\n');
                }
            }
        }
        Set<String> built = new HashSet<>();
        Matcher direct = DIRECT_READ.matcher(sources);
        while (direct.find()) {
            built.add(direct.group(1) + "/" + direct.group(2));
        }
        try (Stream<Path> fixtures = Files.list(FunctionalSupport.fixturesDir())) {
            for (Path fixture : (Iterable<Path>) fixtures.filter(Files::isDirectory)::iterator) {
                // A fixture counts when some test names it.
                if (!sources.toString().contains("\"" + fixture.getFileName() + "\"")) {
                    continue;
                }
                try (Stream<Path> files = Files.walk(fixture)) {
                    for (Path file :
                            (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                        String language = languageOf(file);
                        if (language.isEmpty()) {
                            continue;
                        }
                        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                            Matcher marker = MARKER.matcher(line);
                            if (marker.matches()) {
                                built.add(marker.group(1) + "/" + language);
                            }
                        }
                    }
                }
            }
        }
        Set<String> unused = new TreeSet<>();
        for (SnippetLibrary.Entry entry : library.entries()) {
            String pair = entry.key() + "/" + entry.language();
            if (!built.contains(pair)) {
                unused.add(pair);
            }
        }
        assertTrue(unused.isEmpty(), "snippets that no test splices or reads: " + unused);
    }

    private static String languageOf(Path file) {
        String name = file.getFileName().toString();
        if (name.endsWith(".kts")) {
            return "kotlin";
        }
        if (name.endsWith(".gradle")) {
            return "groovy";
        }
        return name.endsWith(".java") ? "java" : "";
    }

    private static String projectVersion() throws IOException {
        Path properties =
                Paths.get(FunctionalSupport.property("ocx.root.dir")).resolve("gradle.properties");
        for (String line : Files.readAllLines(properties, StandardCharsets.UTF_8)) {
            if (line.startsWith("version=")) {
                return line.substring("version=".length()).trim();
            }
        }
        throw new IllegalStateException(properties + " has no version= line");
    }
}
