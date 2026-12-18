package sh.ocx.gradle.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A fixture project: a template of {@code src/functionalTest/fixtures} copied below the TestKit directory, its build
 * scripts spliced with snippets, and a generated settings file that points at the file repository of the plugin.
 */
public final class FixtureProject {

    private static final Pattern MARKER = Pattern.compile("^//@snippet ([a-z0-9-]+)[ \\t]*$");
    private static final String PLACEHOLDER_DIGEST = "<64 hex>";
    private static final String ZERO_DIGEST = "0".repeat(64);
    private static final String JQ_TOKEN = "@@JQ_DIGEST@@";

    private final Path dir;

    private FixtureProject(Path dir) {
        this.dir = dir;
    }

    /** Copies a template to a new directory and prepares it to build. */
    public static FixtureProject create(String fixture) {
        Path template = FunctionalSupport.fixturesDir().resolve(fixture);
        if (!Files.isDirectory(template)) {
            throw new IllegalStateException(
                    "no fixture '" + fixture + "' below " + FunctionalSupport.fixturesDir());
        }
        try {
            Path projects =
                    Files.createDirectories(FunctionalSupport.testkitDir().resolve("projects"));
            Path target = Files.createTempDirectory(projects, fixture + "-");
            copy(template, target);
            SnippetLibrary library = SnippetLibrary.load();
            String jqDigest = jqDigest(target);
            for (Path script : buildScripts(target)) {
                String text = Files.readString(script, StandardCharsets.UTF_8);
                String spliced =
                        splice(text, languageOf(script), library)
                                .replace(PLACEHOLDER_DIGEST, ZERO_DIGEST);
                if (spliced.contains(JQ_TOKEN)) {
                    spliced = spliced.replace(JQ_TOKEN, jqDigest.substring("sha256:".length()));
                }
                Files.writeString(script, spliced, StandardCharsets.UTF_8);
            }
            writeSettings(target, fixture);
            return new FixtureProject(target);
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "cannot create the fixture project '" + fixture + "'", e);
        }
    }

    /**
     * Returns the root build script of a template with its snippets spliced and nothing else changed, so a test can
     * look for each snippet verbatim.
     */
    public static String render(String fixture) {
        Path template = FunctionalSupport.fixturesDir().resolve(fixture);
        Path script = buildScript(template);
        try {
            return splice(
                    Files.readString(script, StandardCharsets.UTF_8),
                    languageOf(script),
                    SnippetLibrary.load());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + script, e);
        }
    }

    /**
     * Replaces each {@code //@snippet <key>} line by the snippet of the language and moves every {@code import} line of
     * the snippets to the top, once.
     *
     * @param template the text of a build script
     * @param language {@code kotlin} or {@code groovy}
     * @param library the snippets
     * @return the spliced text
     */
    public static String splice(String template, String language, SnippetLibrary library) {
        Set<String> imports = new LinkedHashSet<>();
        StringBuilder body = new StringBuilder();
        for (String line : lines(template)) {
            Matcher marker = MARKER.matcher(line);
            if (!marker.matches()) {
                body.append(line).append('\n');
                continue;
            }
            for (String snippetLine : lines(library.text(marker.group(1), language))) {
                if (snippetLine.startsWith("import ")) {
                    imports.add(snippetLine);
                } else {
                    body.append(snippetLine).append('\n');
                }
            }
        }
        if (imports.isEmpty()) {
            return body.toString();
        }
        return String.join("\n", imports) + "\n\n" + body;
    }

    /** Splits a text into its lines; a final line break ends the last line and does not start another. */
    private static List<String> lines(String text) {
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        if (text.endsWith("\n")) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }

    /** Returns the project directory. */
    public Path dir() {
        return dir;
    }

    /** Returns a file or directory of the project. */
    public Path path(String relative) {
        return dir.resolve(relative);
    }

    /** Writes a file of the project, creating its directory. */
    public void write(String relative, String text) {
        Path file = dir.resolve(relative);
        try {
            Files.createDirectories(
                    Objects.requireNonNull(file.getParent(), "a file path always has a parent"));
            Files.writeString(file, text, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write " + file, e);
        }
    }

    /** Reads a file of the project. */
    public String read(String relative) {
        Path file = dir.resolve(relative);
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + file, e);
        }
    }

    private static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path source : (Iterable<Path>) walk::iterator) {
                Path target = to.resolve(from.relativize(source).toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(source, target);
                }
            }
        }
    }

    private static Path buildScript(Path root) {
        for (String name : List.of("build.gradle.kts", "build.gradle")) {
            if (Files.isRegularFile(root.resolve(name))) {
                return root.resolve(name);
            }
        }
        throw new IllegalStateException(root + " has no build.gradle.kts or build.gradle");
    }

    private static List<Path> buildScripts(Path root) throws IOException {
        List<Path> scripts = new ArrayList<>();
        scripts.add(buildScript(root));
        scripts.addAll(subprojectScripts(root));
        return scripts;
    }

    private static List<Path> subprojectScripts(Path root) throws IOException {
        List<Path> scripts = new ArrayList<>();
        try (Stream<Path> children = Files.list(root)) {
            for (Path child :
                    (Iterable<Path>) children.sorted(Comparator.naturalOrder())::iterator) {
                for (String name : List.of("build.gradle.kts", "build.gradle")) {
                    if (Files.isDirectory(child) && Files.isRegularFile(child.resolve(name))) {
                        scripts.add(child.resolve(name));
                    }
                }
            }
        }
        return scripts;
    }

    private static String languageOf(Path script) {
        return script.getFileName().toString().endsWith(".kts") ? "kotlin" : "groovy";
    }

    private static void writeSettings(Path root, String fixture) throws IOException {
        boolean kotlin = buildScript(root).getFileName().toString().endsWith(".kts");
        URI repository = FunctionalSupport.pluginRepository();
        List<String> includes = new ArrayList<>();
        for (Path script : subprojectScripts(root)) {
            includes.add(root.relativize(script).getName(0).toString());
        }
        String quote = kotlin ? "\"" : "'";
        StringBuilder settings = new StringBuilder();
        settings.append("pluginManagement {\n    repositories {\n        maven { url = uri(")
                .append(quote)
                .append(repository)
                .append(quote)
                .append(") }\n    }\n}\n");
        settings.append("rootProject.name = ")
                .append(quote)
                .append(fixture)
                .append(quote)
                .append('\n');
        settings.append("buildCache {\n    local { directory = file(")
                .append(quote)
                .append("build-cache")
                .append(quote)
                .append(") }\n}\n");
        for (String include : includes) {
            settings.append("include(").append(quote).append(include).append(quote).append(")\n");
        }
        Files.writeString(
                root.resolve(kotlin ? "settings.gradle.kts" : "settings.gradle"),
                settings.toString(),
                StandardCharsets.UTF_8);
    }

    /** Returns the {@code sha256:<hex>} of the default-group {@code jq} for this host, read from the fixture lock; empty text when there is no lock. */
    private static String jqDigest(Path root) throws IOException {
        Path lock = root.resolve("ocx.lock");
        if (!Files.isRegularFile(lock)) {
            return "sha256:" + ZERO_DIGEST;
        }
        String platform = hostPlatform();
        boolean inJq = false;
        boolean inDefault = false;
        Pattern row =
                Pattern.compile(
                        "^\"" + Pattern.quote(platform) + "\" = \"(sha256:[0-9a-f]{64})\"$");
        for (String line : Files.readAllLines(lock, StandardCharsets.UTF_8)) {
            if (line.equals("[[tool]]")) {
                inJq = false;
                inDefault = false;
            } else if (line.equals("name = \"jq\"")) {
                inJq = true;
            } else if (line.equals("group = \"default\"")) {
                inDefault = true;
            } else if (inJq && inDefault) {
                Matcher found = row.matcher(line);
                if (found.matches()) {
                    return found.group(1);
                }
            }
        }
        throw new IllegalStateException(lock + " has no default-group jq digest for " + platform);
    }

    private static String hostPlatform() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String name = os.contains("win") ? "windows" : os.contains("mac") ? "darwin" : "linux";
        String cpu = arch.equals("aarch64") || arch.equals("arm64") ? "arm64" : "amd64";
        return name + "/" + cpu;
    }
}
