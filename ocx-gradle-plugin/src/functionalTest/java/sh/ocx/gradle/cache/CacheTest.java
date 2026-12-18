package sh.ocx.gradle.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The up-to-date check and the build cache of an {@code OcxExec} task that runs {@code jq} from the guide snippets: a
 * second run is up to date, a run after {@code clean} comes from the cache, a copy of the project whose {@code ocx.lock}
 * has other line endings hits the same cache entry, and a task without {@code outputs.cacheIf} never does. A copy at
 * another path with a cold {@code OCX_HOME} hits it too, each edit of a declaration or a result setting reruns the task,
 * and a change of a transport setting leaves it up to date. The up-to-date, lock edit, build cache and relocation cases
 * run on both build script languages. The tool's output is read from the files the task writes, and the verdicts are
 * task outcomes.
 */
@Timeout(1800)
class CacheTest {

    private static final String KTS = "kts-basic";
    private static final String GROOVY = "groovy-basic";
    private static final String PRETTY = ":pretty";
    private static final String CACHE_IF = "    outputs.cacheIf { true }\n";

    @ParameterizedTest
    @ValueSource(strings = {KTS, GROOVY})
    void secondRunIsUpToDate(String fixture) {
        FixtureProject project = prettyProject(fixture);

        BuildResult first = FunctionalSupport.build(project.dir(), "pretty", "--build-cache");
        String output = project.read("build/pretty.json");
        BuildResult second = FunctionalSupport.build(project.dir(), "pretty", "--build-cache");
        BuildResult third =
                FunctionalSupport.build(project.dir(), "clean", "pretty", "--build-cache");

        FunctionalSupport.assertExecuted(first, PRETTY);
        assertTrue(
                output.indexOf("\"a\"") < output.indexOf("\"b\""),
                "jq -S sorts the keys of src/data.json: " + output);
        FunctionalSupport.assertUpToDate(second, PRETTY);
        FunctionalSupport.assertFromCache(third, PRETTY);
        assertEquals(
                output, project.read("build/pretty.json"), "the cache restores the same bytes");
    }

    @ParameterizedTest
    @ValueSource(strings = {KTS, GROOVY})
    void aLockEditReruns(String fixture) {
        FixtureProject project = prettyProject(fixture);
        FunctionalSupport.assertExecuted(
                FunctionalSupport.build(project.dir(), "pretty", "--build-cache"), PRETTY);
        FunctionalSupport.assertUpToDate(
                FunctionalSupport.build(project.dir(), "pretty", "--build-cache"), PRETTY);

        project.write("ocx.lock", project.read("ocx.lock") + "# edited\n");
        BuildResult edited = FunctionalSupport.build(project.dir(), "pretty", "--build-cache");

        FunctionalSupport.assertExecuted(edited, PRETTY);
    }

    @Test
    void lineEndingsDoNotMiss() {
        FixtureProject lf = prettyProject();
        FunctionalSupport.assertExecuted(
                FunctionalSupport.build(lf.dir(), "pretty", "--build-cache"), PRETTY);

        FixtureProject crlf = prettyProject();
        shareCache(lf, crlf);
        String lock = crlf.read("ocx.lock");
        assertFalse(lock.contains("\r"), "the fixture lock starts with LF line endings");
        crlf.write("ocx.lock", lock.replace("\n", "\r\n"));
        assertTrue(crlf.read("ocx.lock").contains("\r\n"), "the copy of the lock has CRLF");

        BuildResult result = FunctionalSupport.build(crlf.dir(), "pretty", "--build-cache");

        FunctionalSupport.assertFromCache(result, PRETTY);
    }

    @Test
    void execIsNotCacheableByDefault() {
        FixtureProject cacheable = prettyProject();
        FunctionalSupport.assertExecuted(
                FunctionalSupport.build(cacheable.dir(), "pretty", "--build-cache"), PRETTY);

        FixtureProject plain = prettyProject();
        String script = plain.read("build.gradle.kts");
        assertTrue(script.contains(CACHE_IF), "the snippet opts in with outputs.cacheIf");
        plain.write("build.gradle.kts", script.replace(CACHE_IF, ""));
        shareCache(cacheable, plain);

        BuildResult result = FunctionalSupport.build(plain.dir(), "pretty", "--build-cache");

        assertNotEquals(
                TaskOutcome.FROM_CACHE,
                FunctionalSupport.outcomeOf(result, PRETTY),
                "a task without outputs.cacheIf never loads an entry");
        FunctionalSupport.assertExecuted(result, PRETTY);
    }

    @ParameterizedTest
    @ValueSource(strings = {KTS, GROOVY})
    void relocatedCheckoutHitsCache(String fixture, @TempDir Path coldHome) {
        FixtureProject a = prettyProject(fixture);
        FunctionalSupport.assertExecuted(
                FunctionalSupport.build(a.dir(), "pretty", "--build-cache"), PRETTY);

        FixtureProject b = prettyProject(fixture);
        shareCache(a, b);
        assertNotEquals(a.dir(), b.dir(), "the two copies live at different paths");

        BuildResult result =
                FunctionalSupport.build(
                        b.dir(),
                        Map.of("OCX_HOME", coldHome.toString()),
                        "pretty",
                        "--build-cache");

        FunctionalSupport.assertFromCache(result, PRETTY);
    }

    @Test
    void declarationEditsRerun(@TempDir Path scratch) {
        FixtureProject project = prettyProject();
        Path snapshot = scratch.resolve("patches.snapshot.json");
        Map<String, String> environment = new LinkedHashMap<>();
        FunctionalSupport.assertExecuted(FunctionalSupport.build(project.dir(), "pretty"), PRETTY);

        Map<String, Runnable> edits = new LinkedHashMap<>();
        edits.put(
                "a comment line appended to ocx.lock",
                () -> project.write("ocx.lock", project.read("ocx.lock") + "# edited\n"));
        edits.put(
                "the [env] entry of ocx.toml",
                () ->
                        project.write(
                                "ocx.toml",
                                replaceOnce(
                                        project.read("ocx.toml"),
                                        "FIXTURE_MARK = \"plugin-fixture\"",
                                        "FIXTURE_MARK = \"plugin-edited\"")));
        edits.put(
                "the groups of the launcher",
                () ->
                        project.write(
                                "build.gradle.kts",
                                project.read("build.gradle.kts")
                                        + "\nocx.groups.add(\"extra\")\n"));
        edits.put(
                "the bindings of the launcher",
                () ->
                        project.write(
                                "build.gradle.kts",
                                replaceOnce(
                                        project.read("build.gradle.kts"),
                                        "launcher = ocx.launcherFor(\"jq\")\n    args(\"-S\"",
                                        "launcher = ocx.launcherFor(\"jq\", \"task\")\n"
                                                + "    executable = \"jq\"\n    args(\"-S\"")));
        edits.put(
                "OCX_PATCHES through the session",
                () ->
                        project.write(
                                "build.gradle.kts",
                                project.read("build.gradle.kts")
                                        + "\nocx.session { put(sh.ocx.sdk.PublicEnv.OCX_PATCHES, \"{\\\"registry\\\": \\\"patches.invalid/rules\\\"}\") }\n"));
        edits.put(
                "OCX_PATCH_SNAPSHOT names a file",
                () -> {
                    write(snapshot, "{\"version\":2,\"companions\":{},\"descriptors\":{}}\n");
                    environment.put("OCX_PATCH_SNAPSHOT", snapshot.toString());
                });
        edits.put(
                "the content of the snapshot file",
                () ->
                        write(
                                snapshot,
                                "{\"version\": 2, \"companions\": {}, \"descriptors\": {}}\n"));
        edits.put(
                "src/data.json",
                () -> project.write("src/data.json", "{\"b\": 1, \"a\": 2, \"c\": 3}\n"));

        for (Map.Entry<String, Runnable> edit : edits.entrySet()) {
            edit.getValue().run();
            BuildResult result = FunctionalSupport.build(project.dir(), environment, "pretty");
            assertEquals(
                    TaskOutcome.SUCCESS,
                    FunctionalSupport.outcomeOf(result, PRETTY),
                    "the task stayed up to date after this edit: " + edit.getKey());
        }
    }

    @Test
    void transportChangesStayUpToDate(@TempDir Path scratch) throws IOException {
        FixtureProject project = prettyProject();
        FunctionalSupport.assertExecuted(FunctionalSupport.build(project.dir(), "pretty"), PRETTY);
        Path binary = Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
        Path copy = scratch.resolve("other").resolve(binary.getFileName());
        Files.createDirectories(copy.getParent());
        Files.copy(binary, copy, StandardCopyOption.COPY_ATTRIBUTES);

        Map<String, BuildResult> results = new LinkedHashMap<>();
        results.put(
                "OCX_MIRRORS",
                FunctionalSupport.build(
                        project.dir(),
                        Map.of("OCX_MIRRORS", "{\"mirror.invalid\": \"mirror2.invalid\"}"),
                        "pretty"));
        results.put(
                "OCX_HOME",
                FunctionalSupport.build(
                        project.dir(),
                        Map.of("OCX_HOME", scratch.resolve("cold-home").toString()),
                        "pretty"));
        results.put(
                "sh.ocx.binary",
                FunctionalSupport.build(project.dir(), "pretty", "-Psh.ocx.binary=" + copy));

        for (Map.Entry<String, BuildResult> change : results.entrySet()) {
            assertEquals(
                    TaskOutcome.UP_TO_DATE,
                    FunctionalSupport.outcomeOf(change.getValue(), PRETTY),
                    "the task reran after a change of this transport input: " + change.getKey());
        }
    }

    private static String replaceOnce(String text, String old, String replacement) {
        assertTrue(text.contains(old), "the text no longer holds the snippet: " + old);
        return text.replace(old, replacement);
    }

    private static void write(Path file, String text) {
        try {
            Files.writeString(file, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The {@code kts-basic} fixture with the {@code base} plugin, which brings {@code clean}. */
    private static FixtureProject prettyProject() {
        return prettyProject(KTS);
    }

    /** A {@code *-basic} fixture with the {@code base} plugin, which brings {@code clean}. */
    private static FixtureProject prettyProject(String fixture) {
        boolean kotlin = KTS.equals(fixture);
        FixtureProject project = FixtureProject.create(fixture);
        String script = kotlin ? "build.gradle.kts" : "build.gradle";
        project.write(
                script,
                project.read(script)
                        + (kotlin ? "\napply(plugin = \"base\")\n" : "\napply plugin: 'base'\n"));
        return project;
    }

    /** Points the build cache of {@code to} at the one of {@code from}, so both builds share their entries. */
    private static void shareCache(FixtureProject from, FixtureProject to) {
        boolean kotlin = Files.exists(to.path("settings.gradle.kts"));
        String settingsFile = kotlin ? "settings.gradle.kts" : "settings.gradle";
        String quote = kotlin ? "\"" : "'";
        String relative = "file(" + quote + "build-cache" + quote + ")";
        String settings = to.read(settingsFile);
        assertTrue(
                settings.contains(relative), "the generated settings name the cache: " + settings);
        String absolute = from.path("build-cache").toString().replace('\\', '/');
        to.write(
                settingsFile, settings.replace(relative, "file(" + quote + absolute + quote + ")"));
        try (Stream<Path> entries = Files.list(from.path("build-cache"))) {
            assertTrue(entries.findAny().isPresent(), "the first build stored an entry");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
