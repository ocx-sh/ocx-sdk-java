package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * C-107: every class of the main output initialises. An initialiser cycle or a verifier error shows only when the
 * class runs its static initialiser, which javac does not check.
 */
class ClassInitTest {
    @Test
    void everyGeneratedClassInitialises() throws IOException, URISyntaxException {
        Path root = Path.of(Ocx.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        List<String> names;
        try (Stream<Path> files = Files.walk(root)) {
            names =
                    files.filter(f -> f.toString().endsWith(".class"))
                            .map(f ->
                                    root.relativize(f)
                                            .toString()
                                            .replace('/', '.')
                                            .replace('\\', '.'))
                            .map(n -> n.substring(0, n.length() - ".class".length()))
                            .filter(n -> !n.endsWith("module-info") && !n.endsWith("package-info"))
                            .sorted()
                            .toList();
        }
        assertFalse(names.isEmpty(), "no class under " + root);
        for (String name : names) {
            try {
                Class.forName(name, true, Ocx.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError e) {
                throw new AssertionError("class " + name + " does not initialise", e);
            }
        }
    }
}
