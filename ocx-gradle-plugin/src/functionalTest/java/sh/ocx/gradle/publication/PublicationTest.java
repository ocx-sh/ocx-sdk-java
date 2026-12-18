package sh.ocx.gradle.publication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import groovy.json.JsonSlurper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The files {@code publishPluginToTestRepo} wrote: the module metadata, the POMs and the plugin marker. The test reads
 * the file repository only; it starts no daemon and runs no binary.
 */
@Tag("publication")
class PublicationTest {
    private static final String GROUP = "sh.ocx";
    private static final String PLUGIN = "ocx-gradle-plugin";
    private static final String SDK = "ocx-sdk";
    private static final String MARKER = "sh.ocx.gradle.plugin";
    private static final List<String> VARIANTS = List.of("apiElements", "runtimeElements");
    private static final Pattern DEPENDENCY =
            Pattern.compile("<dependency>(.*?)</dependency>", Pattern.DOTALL);

    /** Returns the version of the plugin, read from {@code gradle.properties} and found in the repository. */
    private static String version() throws IOException {
        Path properties =
                Paths.get(FunctionalSupport.property("ocx.root.dir")).resolve("gradle.properties");
        for (String line : Files.readAllLines(properties, StandardCharsets.UTF_8)) {
            if (line.startsWith("version=")) {
                String version = line.substring("version=".length()).trim();
                assertTrue(
                        Files.isDirectory(module(PLUGIN, version)),
                        "the plugin repository holds no " + PLUGIN + " " + version);
                return version;
            }
        }
        throw new IllegalStateException(properties + " has no version= line");
    }

    private static Path module(String artifact, String version) {
        Path dir =
                Paths.get(FunctionalSupport.pluginRepository())
                        .resolve("sh")
                        .resolve("ocx")
                        .resolve(artifact);
        return version == null ? dir : dir.resolve(version);
    }

    private static String read(Path file) throws IOException {
        assertTrue(Files.isRegularFile(file), "the published file is missing: " + file);
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> variants(String artifact, String version)
            throws IOException {
        Object parsed =
                new JsonSlurper()
                        .parseText(
                                read(
                                        module(artifact, version)
                                                .resolve(artifact + "-" + version + ".module")));
        List<Map<String, Object>> all =
                (List<Map<String, Object>>) ((Map<String, Object>) parsed).get("variants");
        List<Map<String, Object>> picked = new ArrayList<>();
        for (Map<String, Object> variant : all) {
            if (VARIANTS.contains(variant.get("name"))) {
                picked.add(variant);
            }
        }
        assertEquals(
                VARIANTS.size(),
                picked.size(),
                artifact + ": the module metadata lacks apiElements or runtimeElements");
        return picked;
    }

    @SuppressWarnings("unchecked")
    private static void assertJava17(String artifact, String version) throws IOException {
        for (Map<String, Object> variant : variants(artifact, version)) {
            Map<String, Object> attributes = (Map<String, Object>) variant.get("attributes");
            assertEquals(
                    "17",
                    String.valueOf(attributes.get("org.gradle.jvm.version")),
                    artifact
                            + " "
                            + variant.get("name")
                            + ": the attribute org.gradle.jvm.version");
        }
    }

    @Test
    void bothModulesTargetJava17() throws IOException {
        String version = version();
        assertJava17(PLUGIN, version);
        assertJava17(SDK, version);
    }

    @Test
    @SuppressWarnings("unchecked")
    void pluginMetadataListsTheLibraryOnly() throws IOException {
        String version = version();
        for (Map<String, Object> variant : variants(PLUGIN, version)) {
            List<Map<String, Object>> dependencies =
                    (List<Map<String, Object>>) variant.get("dependencies");
            assertEquals(
                    1,
                    dependencies == null ? 0 : dependencies.size(),
                    PLUGIN + " " + variant.get("name") + ": dependencies " + dependencies);
            Map<String, Object> dependency = dependencies.get(0);
            assertEquals(GROUP, dependency.get("group"), PLUGIN + " " + variant.get("name"));
            assertEquals(SDK, dependency.get("module"), PLUGIN + " " + variant.get("name"));
            assertEquals(
                    version,
                    ((Map<String, Object>) dependency.get("version")).get("requires"),
                    PLUGIN + " " + variant.get("name"));
        }
    }

    @Test
    void pluginPomListsTheLibraryInCompileScopeOnly() throws IOException {
        String version = version();
        List<String> dependencies =
                dependencies(module(PLUGIN, version).resolve(PLUGIN + "-" + version + ".pom"));
        assertEquals(
                List.of(GROUP + ":" + SDK + ":" + version + ":compile"),
                dependencies,
                PLUGIN + " POM");
    }

    @Test
    void markerDependsOnThePlugin() throws IOException {
        String version = version();
        List<String> dependencies =
                dependencies(module(MARKER, version).resolve(MARKER + "-" + version + ".pom"));
        assertEquals(
                List.of(GROUP + ":" + PLUGIN + ":" + version + ":compile"),
                dependencies,
                "marker POM");
    }

    @Test
    @SuppressWarnings("unchecked")
    void libraryPublicationNamesNoPluginType() throws IOException {
        String version = version();
        String pom = read(module(SDK, version).resolve(SDK + "-" + version + ".pom"));
        assertFalse(pom.contains(PLUGIN), SDK + " POM names the plugin module");
        for (Map<String, Object> variant : variants(SDK, version)) {
            List<Map<String, Object>> dependencies =
                    (List<Map<String, Object>>) variant.get("dependencies");
            if (dependencies == null) {
                continue;
            }
            for (Map<String, Object> dependency : dependencies) {
                assertFalse(
                        PLUGIN.equals(dependency.get("module")),
                        SDK + " " + variant.get("name") + " depends on the plugin module");
            }
        }
    }

    /** Returns the dependencies of a POM as {@code group:artifact:version:scope}; a missing scope reads as compile. */
    private static List<String> dependencies(Path pom) throws IOException {
        Matcher matcher = DEPENDENCY.matcher(read(pom));
        List<String> found = new ArrayList<>();
        while (matcher.find()) {
            String block = matcher.group(1);
            String scope = tag(block, "scope");
            found.add(
                    tag(block, "groupId")
                            + ":"
                            + tag(block, "artifactId")
                            + ":"
                            + tag(block, "version")
                            + ":"
                            + (scope.isEmpty() ? "compile" : scope));
        }
        return found;
    }

    private static String tag(String block, String name) {
        Matcher m = Pattern.compile("<" + name + ">(.*?)</" + name + ">").matcher(block);
        return m.find() ? m.group(1).trim() : "";
    }
}
