package sh.ocx.sdk.handshape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * C-203, C-255, S-240: the hand packages call only what the family contract allows. Comments and string literals are
 * stripped before every scan, so prose and messages never decide a verdict.
 */
public class HandSourceScanTest {
    /**
     * Reads the hand-written sources of the three hand packages and strips comments and string literals, so a scan reads
     * code and not prose. The build hands over the source root as the system property {@code ocx.main.java.dir}.
     */
    public static final class HandSources {
        /** One source file: its simple class name and the text in three forms. */
        public record Source(String name, String raw, String withStrings, String code) {}

        private static final List<String> PACKAGES = List.of("session", "retry", "provision");

        private HandSources() {}

        /**
         * Reads every {@code .java} file of the hand packages.
         *
         * @return the files, never empty
         */
        public static List<Source> read() {
            String root = System.getProperty("ocx.main.java.dir");
            if (root == null || root.isEmpty()) {
                throw new AssertionError("ocx.main.java.dir is not set by the build");
            }
            Path sdk = Path.of(root).resolve("sh").resolve("ocx").resolve("sdk");
            List<Source> sources = new ArrayList<>();
            for (String name : PACKAGES) {
                try (Stream<Path> files = Files.list(sdk.resolve(name))) {
                    for (Path file : files.sorted().toList()) {
                        String fileName = file.getFileName().toString();
                        if (fileName.endsWith(".java")) {
                            String raw = Files.readString(file);
                            sources.add(
                                    new Source(
                                            name
                                                    + "/"
                                                    + fileName.substring(0, fileName.length() - 5),
                                            raw,
                                            strip(raw, true),
                                            strip(raw, false)));
                        }
                    }
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
            if (sources.size() < 30) {
                throw new AssertionError(
                        "the scan reaches fewer than 30 hand sources: " + sources.size());
            }
            return sources;
        }

        /**
         * Removes comments, and the contents of string, character and text-block literals unless asked to keep them.
         *
         * @param text Java source text
         * @param keepStrings true to keep the literals as written
         * @return the text with the comments blanked, and the literals emptied when {@code keepStrings} is false
         */
        public static String strip(String text, boolean keepStrings) {
            StringBuilder out = new StringBuilder(text.length());
            int i = 0;
            int n = text.length();
            while (i < n) {
                char c = text.charAt(i);
                if (text.startsWith("//", i)) {
                    while (i < n && text.charAt(i) != '\n') {
                        i++;
                    }
                } else if (text.startsWith("/*", i)) {
                    int end = text.indexOf("*/", i + 2);
                    i = end < 0 ? n : end + 2;
                    out.append(' ');
                } else if (text.startsWith("\"\"\"", i)) {
                    int end = text.indexOf("\"\"\"", i + 3);
                    int stop = end < 0 ? n : end + 3;
                    out.append(keepStrings ? text.substring(i, stop) : "\"\"");
                    i = stop;
                } else if (c == '"' || c == '\'') {
                    int j = i + 1;
                    while (j < n && text.charAt(j) != c) {
                        j += text.charAt(j) == '\\' ? 2 : 1;
                    }
                    int stop = Math.min(j + 1, n);
                    out.append(keepStrings ? text.substring(i, stop) : "" + c + c);
                    i = stop;
                } else {
                    out.append(c);
                    i++;
                }
            }
            return out.toString();
        }
    }

    private static final Pattern GETENV = Pattern.compile("\\bSystem\\s*\\.\\s*getenv\\b");
    private static final List<Pattern> NEVER =
            List.of(
                    Pattern.compile("\\bSystem\\s*\\.\\s*(out|err)\\b"),
                    Pattern.compile("\\bprintStackTrace\\b"),
                    Pattern.compile("\\bSystem\\s*\\.\\s*exit\\b"),
                    Pattern.compile(
                            "\\bget(?:Localized)?Message\\s*\\(|::\\s*get(?:Localized)?Message\\b"),
                    Pattern.compile("\\bnew\\s+ProcessBuilder\\b"));
    private static final List<String> ALLOWED_IMPORTS =
            List.of(
                    "java.",
                    "javax.net.ssl.",
                    "javax.security.",
                    "com.sun.security.auth.module.",
                    "org.jspecify.annotations.",
                    "sh.ocx.sdk.");
    private static final Pattern IMPORT =
            Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?([\\w.]+?)(?:\\.\\*)?\\s*;");
    private static final Pattern QUALIFIED =
            Pattern.compile("(?<![\\w.])((?:com|org|net|io|sun|jdk|javax)\\.[a-z][\\w.]*)");

    /** The findings of one stripped source; {@code mayReadEnvironment} is true for the one class that does. */
    static List<String> findings(String code, boolean mayReadEnvironment) {
        List<String> found = new ArrayList<>();
        if (!mayReadEnvironment && GETENV.matcher(code).find()) {
            found.add("System.getenv outside ProvisionEnvironment");
        }
        for (Pattern pattern : NEVER) {
            if (pattern.matcher(code).find()) {
                found.add(pattern.pattern());
            }
        }
        Matcher imports = IMPORT.matcher(code);
        while (imports.find()) {
            String name = imports.group(1);
            if (!allowed(name)) {
                found.add("import " + name);
            }
        }
        Matcher qualified = QUALIFIED.matcher(code);
        while (qualified.find()) {
            String name = qualified.group(1);
            if (!allowed(name) && !importLine(code, name)) {
                found.add("qualified " + name);
            }
        }
        return found;
    }

    private static boolean importLine(String code, String name) {
        // A name that is the argument of an import statement is judged by the import rule, not
        // twice.
        return Pattern.compile("(?m)^\\s*import\\s+(?:static\\s+)?" + Pattern.quote(name))
                .matcher(code)
                .find();
    }

    private static boolean allowed(String name) {
        return ALLOWED_IMPORTS.stream()
                .anyMatch(prefix -> name.startsWith(prefix) || (name + ".").startsWith(prefix));
    }

    @Test
    void theScanCanFail() {
        String bad =
                "import java.util.List;\nimport org.apache.Foo;\nclass X { void f() { System.getenv(); System.out.println();"
                        + " e.printStackTrace(); System.exit(1); e.getMessage(); new ProcessBuilder(); com.google.Z z; } }";
        List<String> found = findings(HandSources.strip(bad, false), false);
        assertEquals(8, found.size(), found.toString());
        assertTrue(found.stream().anyMatch(f -> f.contains("org.apache.Foo")), found.toString());
        assertTrue(found.stream().anyMatch(f -> f.contains("com.google.Z")), found.toString());
        assertEquals(
                List.of(),
                findings(HandSources.strip(bad, false), true).stream()
                        .filter(f -> f.contains("getenv"))
                        .toList());
        // A method reference reads the message too, and a longer name does not.
        assertEquals(
                1,
                findings("class X { Object f = Throwable::getLocalizedMessage; }", false).size());
        assertEquals(List.of(), findings("class X { Object f = X::getMessageId; }", false));
        // Prose and literals do not count.
        String quiet =
                "class X { /* System.exit(1) */ String s = \"System.getenv org.apache.Foo getMessage()\"; // new ProcessBuilder()\n}";
        assertEquals(List.of(), findings(HandSources.strip(quiet, false), false));
    }

    @Test
    void handSourcesUseOnlyAllowedCalls() {
        List<String> problems = new ArrayList<>();
        boolean readsEnvironment = false;
        List<HandSources.Source> sources = HandSources.read();
        for (HandSources.Source source : sources) {
            boolean owner = source.name().equals("provision/ProvisionEnvironment");
            readsEnvironment |= owner && GETENV.matcher(source.code()).find();
            for (String finding : findings(source.code(), owner)) {
                if (!finding.startsWith("import ") && !finding.startsWith("qualified ")) {
                    problems.add(source.name() + ": " + finding);
                }
            }
        }
        assertTrue(
                readsEnvironment,
                "ProvisionEnvironment reads the environment: the scan is not blind");
        assertEquals(List.of(), problems);
    }

    @Test
    void handImportsStayInTheAllowlist() {
        List<String> problems = new ArrayList<>();
        int imports = 0;
        for (HandSources.Source source : HandSources.read()) {
            Matcher matcher = IMPORT.matcher(source.code());
            while (matcher.find()) {
                imports++;
            }
            for (String finding : findings(source.code(), true)) {
                if (finding.startsWith("import ") || finding.startsWith("qualified ")) {
                    problems.add(source.name() + ": " + finding);
                }
            }
        }
        assertTrue(imports >= 60, "the scan reaches the import lines: " + imports);
        assertEquals(List.of(), problems);
    }
}
