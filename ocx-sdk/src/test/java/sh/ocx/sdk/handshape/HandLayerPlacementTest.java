package sh.ocx.sdk.handshape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * C-201, S-242: hand-written code lives only in the three hand packages, never in a package the generator owns, and each
 * hand package is {@code @NullMarked}. The build hands over the hand-written source root as a system property.
 */
class HandLayerPlacementTest {
    private static final List<String> GENERATED_DIRECTORIES = List.of("", "types", "json");
    private static final List<String> HAND_PACKAGES = List.of("session", "retry", "provision");

    private static Path sdkRoot() {
        String value = System.getProperty("ocx.main.java.dir");
        assertTrue(value != null && !value.isEmpty(), "ocx.main.java.dir is not set by the build");
        Path root = Path.of(value);
        assertTrue(Files.isDirectory(root), root.toAbsolutePath() + " is not a directory");
        return root.resolve("sh").resolve("ocx").resolve("sdk");
    }

    @Test
    void noHandFileInAGeneratedPackage() throws IOException {
        Path sdk = sdkRoot();
        List<String> misplaced = new ArrayList<>();
        for (String directory : GENERATED_DIRECTORIES) {
            Path generated = directory.isEmpty() ? sdk : sdk.resolve(directory);
            if (!Files.isDirectory(generated)) {
                continue;
            }
            try (Stream<Path> files = Files.list(generated)) {
                files.filter(f -> f.toString().endsWith(".java"))
                        .forEach(f -> misplaced.add(sdk.relativize(f).toString()));
            }
        }
        assertEquals(List.of(), misplaced, "hand-written files in a generated package");
        // The positive control: the scan reaches the hand packages, so an empty or moved tree is
        // not a pass.
        for (String name : HAND_PACKAGES) {
            assertTrue(Files.isDirectory(sdk.resolve(name)), "no hand package directory " + name);
        }
    }

    @Test
    void everyHandPackageIsNullMarked() throws IOException {
        Path sdk = sdkRoot();
        for (String name : HAND_PACKAGES) {
            Path info = sdk.resolve(name).resolve("package-info.java");
            assertTrue(Files.isRegularFile(info), name + " has no package-info.java");
            String text = Files.readString(info);
            assertTrue(text.contains("NullMarked"), name + " package-info.java lacks @NullMarked");
            assertFalse(
                    text.contains("@Nullable"), name + " package-info.java marks nothing nullable");
        }
    }
}
