package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.module.ModuleDescriptor;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * C-161 and C-101: the module exports every package of the generated tree and of the hand-written
 * sources, and each generated package carries a {@code package-info.java}. The build hands over the
 * two source directories as system properties; the test never falls back to a guess.
 */
class ModuleExportsTest {
    private static final Set<String> GENERATED_PACKAGES =
            Set.of("sh.ocx.sdk", "sh.ocx.sdk.types", "sh.ocx.sdk.json");
    private static final Set<String> HAND_PACKAGES =
            Set.of("sh.ocx.sdk.session", "sh.ocx.sdk.retry", "sh.ocx.sdk.provision");

    private static Path directory(String property) {
        String value = System.getProperty(property);
        assertTrue(value != null && !value.isEmpty(), property + " is not set by the build");
        Path path = Path.of(value);
        assertTrue(Files.isDirectory(path), path + " is not a directory");
        return path;
    }

    /** The packages of a source root that hold a Java file other than the module descriptor. */
    private static Set<String> packages(Path root) throws IOException {
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.getFileName().toString().equals("module-info.java"))
                    .map(f -> root.relativize(f.getParent()).toString())
                    .map(p -> p.replace(java.io.File.separatorChar, '.'))
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    private static ModuleDescriptor read() throws IOException {
        // The JDK's own descriptors answer the same resource name through the jrt scheme, so keep
        // the class path's.
        URL url =
                Collections.list(
                                ModuleExportsTest.class
                                        .getClassLoader()
                                        .getResources("module-info.class"))
                        .stream()
                        .filter(u -> !u.getProtocol().equals("jrt"))
                        .findFirst()
                        .orElseThrow(() ->
                                new AssertionError(
                                        "module-info.class is missing from the class path"));
        try (InputStream in = url.openStream()) {
            return ModuleDescriptor.read(in);
        }
    }

    @Test
    void exportsEveryGeneratedPackage() throws IOException {
        Path generated = directory("ocx.generated.dir");
        Path handWritten = directory("ocx.main.java.dir");
        Set<String> generatedPackages = packages(generated);
        Set<String> expected = new TreeSet<>(generatedPackages);
        expected.addAll(packages(handWritten));
        Set<String> exported =
                read().exports().stream()
                        .map(ModuleDescriptor.Exports::source)
                        .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(expected, exported);
        assertEquals(GENERATED_PACKAGES, generatedPackages);
        for (String name : generatedPackages) {
            Path info = generated.resolve(name.replace('.', java.io.File.separatorChar));
            assertTrue(
                    Files.isRegularFile(info.resolve("package-info.java")),
                    name + " has no package-info.java");
            assertTrue(
                    Files.readString(info.resolve("package-info.java")).contains("NullMarked"),
                    name + " package-info.java lacks @NullMarked");
        }
    }

    /**
     * C-201, S-241: the module exports the three generated and the three hand-written packages and no
     * other, and it requires the two JDK modules the provision package needs.
     */
    @Test
    void exportsEveryGeneratedAndHandPackage() throws IOException {
        ModuleDescriptor descriptor = read();
        Set<String> expected = new TreeSet<>(GENERATED_PACKAGES);
        expected.addAll(HAND_PACKAGES);
        Set<String> exported =
                descriptor.exports().stream()
                        .map(ModuleDescriptor.Exports::source)
                        .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(6, expected.size());
        assertEquals(expected, exported);
        assertTrue(
                descriptor.exports().stream().noneMatch(ModuleDescriptor.Exports::isQualified),
                "no export is qualified");
        assertEquals(Set.of(), descriptor.opens(), "the module opens nothing");
        Set<String> required =
                descriptor.requires().stream()
                        .map(ModuleDescriptor.Requires::name)
                        .collect(Collectors.toCollection(TreeSet::new));
        assertTrue(required.contains("java.net.http"), "requires java.net.http: " + required);
        assertTrue(
                required.contains("jdk.security.auth"), "requires jdk.security.auth: " + required);
        assertEquals(
                Set.of("java.base", "java.net.http", "jdk.security.auth", "org.jspecify"),
                required,
                "the module requires nothing else (C-255)");
    }
}
