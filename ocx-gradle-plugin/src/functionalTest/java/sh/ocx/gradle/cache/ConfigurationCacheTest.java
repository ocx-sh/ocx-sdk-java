package sh.ocx.gradle.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static sh.ocx.gradle.support.FunctionalSupport.PLAIN_ENTRY;
import static sh.ocx.gradle.support.FunctionalSupport.PLAIN_ENTRY_BEFORE_9_5;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The configuration cache entry of a build that runs {@code pretty} survives an edit of {@code ocx.lock} and a change
 * of an ambient {@code OCX_*} variable: both reuse the entry and rerun the task. A changed auth token reuses it too and
 * leaves the task up to date and cacheable, and its value is in neither cache directory nor in the log of an
 * {@code --info} run. The search of the directories runs on an unencrypted configuration cache entry, and it must find
 * a planted value and a string the entries hold. A changed value of a variable that existed in the first run keeps the
 * entry, and the value of an unrelated variable is in no file of the entry. A change of {@code OCX_PATCH_SNAPSHOT}, the
 * one variable the plugin reads while the task graph is built, stores the entry again. The rows tagged
 * {@code configuration-cache} run the first case on both build script languages.
 */
@Tag("configuration-cache")
@Timeout(1800)
class ConfigurationCacheTest {

    private static final String PRETTY = ":pretty";
    private static final String REUSED = "Reusing configuration cache.";
    private static final String PROBLEMS = "Configuration cache problems";
    private static final String STORED = "Configuration cache entry stored.";
    private static final String UNRELATED = "FIXTURE_MARKER";
    private static final String MIRRORS = "OCX_MIRRORS";
    private static final String SNAPSHOT = "OCX_PATCH_SNAPSHOT";
    private static final String TOKEN = "OCX_AUTH_PATCHES_INVALID_TOKEN";
    private static final String FIRST = "first-secret";
    private static final String SECOND = "second-secret";
    private static final String THIRD = "third-secret";
    private static final List<String> SECRETS = List.of(FIRST, SECOND, THIRD);
    private static final String PATCHES = "{\"registry\": \"patches.invalid/rules\"}";

    @Test
    void lockAndAmbientEditsKeepTheEntryKts() {
        lockAndAmbientEditsKeepTheEntry("kts-basic");
    }

    @Test
    void lockAndAmbientEditsKeepTheEntryGroovy() {
        lockAndAmbientEditsKeepTheEntry("groovy-basic");
    }

    private static void lockAndAmbientEditsKeepTheEntry(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);
        BuildResult first = run(project, Map.of(), "first");
        BuildResult second = run(project, Map.of(), "second");
        project.write("ocx.lock", project.read("ocx.lock") + "# edited\n");
        BuildResult third = run(project, Map.of(), "third");
        BuildResult fourth = run(project, Map.of("OCX_PATCHES", PATCHES), "fourth");

        assertFalse(first.getOutput().contains(REUSED), "the first run has no entry to reuse");
        FunctionalSupport.assertExecuted(first, PRETTY);
        assertReused(second, "second run, nothing changed");
        FunctionalSupport.assertUpToDate(second, PRETTY);
        assertReused(third, "third run, after the edit of ocx.lock");
        assertReused(fourth, "fourth run, after the change of OCX_PATCHES");
        FunctionalSupport.assertExecuted(third, PRETTY);
        FunctionalSupport.assertExecuted(fourth, PRETTY);
        assertTrue(
                project.read("build/pretty.json").contains("\"a\""),
                "the rerun wrote the tool's output");
        assertEquals(
                0,
                second.getOutput().lines().filter(l -> l.contains(PROBLEMS)).count(),
                second.getOutput());
    }

    @Test
    void anAuthTokenChangeKeepsTheEntryAndTheTaskUpToDate() {
        FixtureProject project = baseProject();
        String args = "--configuration-cache";

        BuildResult first = FunctionalSupport.build(project.dir(), "pretty", args, "--build-cache");
        BuildResult second =
                FunctionalSupport.build(
                        project.dir(), Map.of(TOKEN, FIRST), "pretty", args, "--build-cache");
        BuildResult third =
                FunctionalSupport.build(
                        project.dir(),
                        Map.of(TOKEN, SECOND),
                        "clean",
                        "pretty",
                        args,
                        "--build-cache");

        FunctionalSupport.assertExecuted(first, PRETTY);
        assertReused(second, "second run, after OCX_AUTH_*_TOKEN was set");
        FunctionalSupport.assertUpToDate(second, PRETTY);
        FunctionalSupport.assertFromCache(third, PRETTY);
        for (BuildResult result : List.of(first, second, third)) {
            assertFalse(result.getOutput().contains(PROBLEMS), result.getOutput());
        }
    }

    @Test
    void anAuthTokenStaysOutOfTheCachesAndTheLog() throws IOException {
        FixtureProject project = baseProject();
        String args = "--configuration-cache";

        BuildResult first =
                FunctionalSupport.build(
                        project.dir(),
                        "pretty",
                        args,
                        PLAIN_ENTRY,
                        PLAIN_ENTRY_BEFORE_9_5,
                        "--build-cache");
        BuildResult second =
                FunctionalSupport.build(
                        project.dir(),
                        Map.of(TOKEN, FIRST),
                        "pretty",
                        args,
                        PLAIN_ENTRY,
                        PLAIN_ENTRY_BEFORE_9_5,
                        "--build-cache",
                        "--info");
        BuildResult third =
                FunctionalSupport.build(
                        project.dir(),
                        Map.of(TOKEN, SECOND),
                        "clean",
                        "pretty",
                        args,
                        PLAIN_ENTRY,
                        PLAIN_ENTRY_BEFORE_9_5,
                        "--build-cache",
                        "--info");
        BuildResult fourth =
                FunctionalSupport.build(
                        project.dir(),
                        Map.of(TOKEN, THIRD),
                        "pretty",
                        args,
                        PLAIN_ENTRY,
                        PLAIN_ENTRY_BEFORE_9_5,
                        "--build-cache",
                        "--rerun-tasks",
                        "--info");

        FunctionalSupport.assertExecuted(fourth, PRETTY);
        assertTrue(
                fourth.getOutput().contains("sh.ocx: using ocx"),
                "the run that executes the tool logs at info level: " + fourth.getOutput());
        for (BuildResult result : List.of(first, second, third, fourth)) {
            for (String secret : SECRETS) {
                assertFalse(result.getOutput().contains(secret), "the token is never printed");
            }
        }

        Path entries = project.path(".gradle/configuration-cache");
        Path outputs = project.path("build-cache");
        assertFalse(
                filesHolding(entries, "data.json").isEmpty(),
                "the control: the search reads a string the entry holds");
        assertFalse(
                filesHolding(outputs, "\"z\": null").isEmpty(),
                "the control: the search reads the output a cache entry holds");
        for (Path directory : List.of(entries, outputs)) {
            assertSearchFindsPlantedValues(directory);
            for (String secret : SECRETS) {
                assertEquals(
                        List.of(),
                        filesHolding(directory, withoutLastCharacter(secret)),
                        "files below " + directory + " hold the token " + secret);
            }
        }
    }

    /**
     * A second run changes the value of three variables the first run already had: an unrelated one, a token and a
     * transport one. The entry is reused and the task stays up to date. A third run changes a result-class value,
     * which reuses the entry and runs the task again.
     */
    @Test
    void changedValuesOfExistingVariablesKeepTheEntry() {
        FixtureProject project = baseProject();
        Map<String, String> before =
                Map.of(
                        UNRELATED,
                        "unrelated-before",
                        TOKEN,
                        FIRST,
                        MIRRORS,
                        "{\"unused.invalid\": \"one.invalid\"}",
                        "OCX_PATCHES",
                        PATCHES);
        Map<String, String> after =
                Map.of(
                        UNRELATED,
                        "unrelated-after",
                        TOKEN,
                        SECOND,
                        MIRRORS,
                        "{\"unused.invalid\": \"two.invalid\"}",
                        "OCX_PATCHES",
                        PATCHES);
        Map<String, String> patched =
                Map.of(
                        UNRELATED,
                        "unrelated-after",
                        TOKEN,
                        SECOND,
                        MIRRORS,
                        "{\"unused.invalid\": \"two.invalid\"}",
                        "OCX_PATCHES",
                        "{\"registry\": \"other.invalid/rules\"}");

        BuildResult first = run(project, before, "first");
        BuildResult second = run(project, after, "second");
        BuildResult third = run(project, patched, "third");

        FunctionalSupport.assertExecuted(first, PRETTY);
        assertReused(second, "second run, after three existing variables changed");
        FunctionalSupport.assertUpToDate(second, PRETTY);
        assertReused(third, "third run, after OCX_PATCHES changed");
        FunctionalSupport.assertExecuted(third, PRETTY);
    }

    /**
     * The value of a variable the plugin does not read is in no file of the configuration cache directory. The value of
     * an {@code OCX_*} name that the manifest does not list is in no file of the project's {@code .gradle} directory,
     * where Gradle keeps the inputs of an executed task, while a listed name's value is: the control.
     */
    @Test
    void anUnrelatedVariableStaysOutOfTheConfigurationCache() throws IOException {
        FixtureProject project = baseProject();
        String marker = "unrelated-marker-7f3a91c2";
        String unknown = "unknown-ocx-value-5d1e84b0";

        FunctionalSupport.build(
                project.dir(),
                Map.of(UNRELATED, marker, "OCX_DEPLOY_NOTE", unknown, "OCX_PATCHES", PATCHES),
                "pretty",
                "--configuration-cache",
                PLAIN_ENTRY,
                PLAIN_ENTRY_BEFORE_9_5);

        Path entries = project.path(".gradle/configuration-cache");
        assertFalse(
                filesHolding(entries, "data.json").isEmpty(),
                "the control: the search reads a string the entry holds");
        assertSearchFindsPlantedValues(entries, marker);
        assertEquals(
                List.of(),
                filesHolding(entries, withoutLastCharacter(marker)),
                "files below " + entries + " hold the value of an unrelated variable");

        Path history = project.path(".gradle");
        assertFalse(
                filesHolding(history, withoutLastCharacter(PATCHES)).isEmpty(),
                "the control: the execution history holds the value of a listed result name");
        assertSearchFindsPlantedValues(history, unknown);
        assertEquals(
                List.of(),
                filesHolding(history, withoutLastCharacter(unknown)),
                "files below " + history + " hold the value of an unknown OCX_ name");
    }

    /**
     * A change of {@code OCX_PATCH_SNAPSHOT}, the one variable the plugin reads while the task graph is built,
     * configures the build again and runs the task again. The same file with the same content keeps both.
     */
    @Test
    void aChangedPatchSnapshotStoresTheEntryAgainAndRunsTheTask(@TempDir Path scratch)
            throws IOException {
        FixtureProject project = baseProject();
        Path a = scratch.resolve("a.snapshot.json");
        Path b = scratch.resolve("b.snapshot.json");
        Files.writeString(a, "{\"version\":2,\"companions\":{},\"descriptors\":{}}\n");
        Files.writeString(b, "{\"version\": 2, \"companions\": {}, \"descriptors\": {}}\n");

        BuildResult first = run(project, Map.of(SNAPSHOT, a.toString()), "first");
        BuildResult second = run(project, Map.of(SNAPSHOT, b.toString()), "second");
        BuildResult third = run(project, Map.of(SNAPSHOT, b.toString()), "third");

        FunctionalSupport.assertExecuted(first, PRETTY);
        assertFalse(second.getOutput().contains(REUSED), second.getOutput());
        assertTrue(second.getOutput().contains(STORED), second.getOutput());
        FunctionalSupport.assertExecuted(second, PRETTY);
        assertReused(third, "third run, the same file with the same content");
        FunctionalSupport.assertUpToDate(third, PRETTY);
    }

    /** The {@code kts-basic} fixture with the {@code base} plugin, which brings {@code clean}. */
    private static FixtureProject baseProject() {
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts") + "\napply(plugin = \"base\")\n");
        return project;
    }

    /** Plants the token in a plain and a gzip file below the directory and expects the search to find both. */
    private static void assertSearchFindsPlantedValues(Path directory) throws IOException {
        assertSearchFindsPlantedValues(directory, FIRST);
    }

    private static void assertSearchFindsPlantedValues(Path directory, String value)
            throws IOException {
        Path plain = directory.resolve("planted.bin");
        Path packed = directory.resolve("planted.gz");
        Files.writeString(plain, "xx" + value + "yy", StandardCharsets.UTF_8);
        try (GZIPOutputStream out = new GZIPOutputStream(Files.newOutputStream(packed))) {
            out.write(("xx" + value + "yy").getBytes(StandardCharsets.UTF_8));
        }
        try {
            assertEquals(
                    List.of(plain, packed),
                    filesHolding(directory, withoutLastCharacter(value)),
                    "the search must find a planted value below " + directory);
        } finally {
            Files.delete(plain);
            Files.delete(packed);
        }
    }

    /** The value without its last character, because a serialized string may carry a flag in its last byte. */
    private static String withoutLastCharacter(String value) {
        return value.substring(0, value.length() - 1);
    }

    /** The files below a directory whose bytes, or whose gunzipped bytes, hold the text. */
    private static List<Path> filesHolding(Path directory, String needle) throws IOException {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile)
                    .filter(file -> holds(file, needle))
                    .sorted()
                    .toList();
        }
    }

    private static boolean holds(Path file, String needle) {
        try {
            byte[] bytes = Files.readAllBytes(file);
            if (new String(bytes, StandardCharsets.ISO_8859_1).contains(needle)) {
                return true;
            }
            try (GZIPInputStream in = new GZIPInputStream(Files.newInputStream(file))) {
                ByteArrayOutputStream unpacked = new ByteArrayOutputStream();
                in.transferTo(unpacked);
                return unpacked.toString(StandardCharsets.ISO_8859_1).contains(needle);
            } catch (IOException notGzip) {
                return false;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static BuildResult run(FixtureProject project, Map<String, String> env, String name) {
        BuildResult result =
                FunctionalSupport.build(project.dir(), env, "pretty", "--configuration-cache");
        assertFalse(result.getOutput().contains(PROBLEMS), name + " run: " + result.getOutput());
        return result;
    }

    private static void assertReused(BuildResult result, String which) {
        assertTrue(result.getOutput().contains(REUSED), which + ": " + result.getOutput());
    }
}
