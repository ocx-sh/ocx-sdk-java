package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.module.ModuleDescriptor;
import java.net.URL;
import java.util.Collections;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Reads the compiled descriptor from the main output. The tests run on the class path, where {@code
 * getModule().getDescriptor()} is null, so the class file is read as a resource.
 */
class ModuleDescriptorTest {
    private static ModuleDescriptor read() throws IOException {
        // The JDK's own descriptors answer the same resource name through the jrt scheme, so keep
        // the class path's.
        URL url =
                Collections.list(
                                ModuleDescriptorTest.class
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
    void namesTheModule() throws IOException {
        assertEquals("sh.ocx.sdk", read().name());
    }

    @Test
    void exportsOnlyTheSdkPackage() throws IOException {
        Set<String> exported =
                read().exports().stream()
                        .map(ModuleDescriptor.Exports::source)
                        .collect(Collectors.toSet());
        assertEquals(Set.of("sh.ocx.sdk"), exported);
    }

    @Test
    void requiresJspecifyOnlyAtCompileTime() throws IOException {
        ModuleDescriptor.Requires jspecify =
                read().requires().stream()
                        .filter(r -> r.name().equals("org.jspecify"))
                        .findFirst()
                        .orElseThrow();
        assertTrue(jspecify.modifiers().contains(ModuleDescriptor.Requires.Modifier.STATIC));
    }
}
