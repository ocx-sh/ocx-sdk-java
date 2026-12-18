package docs;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * The one support class of the guide examples (C-405). {@link #run} wraps an example so that a failure names the key
 * and the page that cites it (DOC-EX-07); {@link #capture} runs the {@code main} of an example class and returns what
 * it printed.
 */
public final class DocExample {

    /** A body that may throw. */
    @FunctionalInterface
    public interface ThrowingRunnable {
        /** Runs the body. */
        void run() throws Exception;
    }

    private DocExample() {}

    /**
     * Runs a body and, when it fails, rethrows with the key and the page path.
     *
     * @param key the binding key of the example, such as {@code start-library-java}
     * @param body the example
     */
    public static void run(String key, ThrowingRunnable body) {
        try {
            body.run();
        } catch (Exception | AssertionError e) {
            throw new AssertionError(
                    "doc example '" + key + "' failed (" + pageOf(key, docsDir()) + "): " + e, e);
        }
    }

    /**
     * Finds the page that cites a key as the first body line of a fence, {@code // doc: <key>}.
     *
     * @param key the binding key
     * @param docs the directory of the pages
     * @return the path of the page below the repository root, or a sentence saying that no page cites the key
     */
    static String pageOf(String key, Path docs) {
        String line = "// doc: " + key;
        try (Stream<Path> files = Files.walk(docs)) {
            for (Path file : (Iterable<Path>) files.sorted()::iterator) {
                String name = file.getFileName().toString();
                if (!(name.endsWith(".md") || name.endsWith(".mdx"))) {
                    continue;
                }
                for (String text : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    if (text.stripTrailing().equals(line)) {
                        return docs.getFileName() + "/" + docs.relativize(file).toString().replace('\\', '/');
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the pages below " + docs, e);
        }
        return "no page cites this key";
    }

    /**
     * Runs {@code public static void main(String[])} of a class of one language's example classes and returns the
     * standard output. The classes load in a class loader of their own, because the three languages hold examples of
     * the same names.
     *
     * @param language {@code java}, {@code kotlin} or {@code groovy}
     * @param className the binary name of the class, such as {@code StartLibrary} or {@code StartLibraryKt}
     * @return the text the example printed
     * @throws Exception what the example threw
     */
    public static String capture(String language, String className) throws Exception {
        String dirs = System.getProperty("ocx.docs.classes." + language);
        if (dirs == null || dirs.isBlank()) {
            throw new IllegalStateException(
                    "the system property 'ocx.docs.classes." + language + "' is not set; run the example through docsTest");
        }
        List<URL> urls = new java.util.ArrayList<>();
        for (String dir : dirs.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
            urls.add(Path.of(dir).toUri().toURL());
        }
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(URL[]::new), DocExample.class.getClassLoader())) {
            Class<?> example = Class.forName(className, true, loader);
            System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
            example.getMethod("main", String[].class).invoke(null, (Object) new String[0]);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            throw cause instanceof Exception exception ? exception : e;
        } finally {
            System.setOut(original);
        }
        return buffer.toString(StandardCharsets.UTF_8);
    }

    private static Path docsDir() {
        String dir = System.getProperty("ocx.docs.dir");
        if (dir == null || dir.isBlank()) {
            throw new IllegalStateException("the system property 'ocx.docs.dir' is not set; run through Gradle");
        }
        return Path.of(dir);
    }
}
