package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonArray;
import sh.ocx.sdk.json.JsonObject;
import sh.ocx.sdk.json.JsonString;
import sh.ocx.sdk.json.JsonValue;

/**
 * {@code ocx.environment} returns the rows of {@code ocx env --pinned} as the binary prints them. The test runs the
 * same command on the same project and compares the two, so the binary is the oracle.
 */
@Tag("configuration-cache")
@Timeout(1800)
class EnvironmentReportTest {
    private static final String NONE = "<none>";
    private static final String STORED = "Configuration cache entry stored.";
    private static final String REUSED = "Reusing configuration cache.";
    private static final String ROW = "ROW|";
    private static final String BINARIES = "BINARIES|";

    @TempDir Path tmp;

    @Test
    void rowsAreVerbatim() throws IOException {
        FixtureProject project = printEnvProject();

        // The report is wired into the task, so Gradle reads it at execution time.
        BuildResult built =
                FunctionalSupport.build(project.dir(), "printEnv", "--configuration-cache");

        List<String> printed = printedRows(built);
        List<String> expected = oracle(project.dir());
        assertTrue(
                expected.stream().filter(line -> line.startsWith(ROW)).count() >= 2,
                "the oracle printed too few rows: " + expected);
        assertEquals(expected, printed, built.getOutput());
        // The [env] row of ocx.toml has no package, and a package row has one.
        assertTrue(
                printed.contains(
                        ROW + "FIXTURE_MARK|plugin-fixture|constant|" + NONE + "|" + NONE));
        assertTrue(
                printed.stream()
                        .anyMatch(line ->
                                line.startsWith(ROW + "PATH|") && !line.endsWith("|" + NONE)),
                printed.toString());
        // A row has five fields and none of them is a path of its own.
        for (String line : printed) {
            if (line.startsWith(ROW)) {
                assertEquals(6, line.split("\\|", -1).length, line);
            }
        }
    }

    @Test
    void anUnchangedReportKeepsTheEntryAndAChangedOneDropsIt() throws IOException {
        FixtureProject project = printEnvProject();
        // A report that the build reads at configuration time is stored in the entry, and Gradle
        // compares it with a fresh one when it loads the entry.
        project.write("build.gradle.kts", project.read("build.gradle.kts") + READ_AT_CONFIGURATION);

        BuildResult first =
                FunctionalSupport.build(project.dir(), "printEnv", "--configuration-cache");
        assertTrue(first.getOutput().contains(STORED), first.getOutput());
        assertTrue(first.getOutput().contains("FIXTURE_MARK=plugin-fixture"), first.getOutput());
        List<String> rows = printedRows(first);
        assertEquals(oracle(project.dir()), rows, first.getOutput());

        BuildResult second =
                FunctionalSupport.build(project.dir(), "printEnv", "--configuration-cache");
        assertTrue(second.getOutput().contains(REUSED), second.getOutput());
        assertFalse(second.getOutput().contains(CONFIGURED), second.getOutput());
        assertEquals(rows, printedRows(second), second.getOutput());

        // An edit of the [env] table of ocx.toml changes one row: the entry is dropped and the
        // new row is the one the build reads.
        String edited = project.read("ocx.toml").replace("plugin-fixture", "plugin-edited");
        assertNotEquals(project.read("ocx.toml"), edited, "the edit changed nothing");
        project.write("ocx.toml", edited);
        BuildResult third =
                FunctionalSupport.build(project.dir(), "printEnv", "--configuration-cache");
        assertFalse(third.getOutput().contains(REUSED), third.getOutput());
        assertTrue(third.getOutput().contains(STORED), third.getOutput());
        assertTrue(third.getOutput().contains("FIXTURE_MARK=plugin-edited"), third.getOutput());
        List<String> changed = printedRows(third);
        assertEquals(oracle(project.dir()), changed, third.getOutput());

        BuildResult fourth =
                FunctionalSupport.build(project.dir(), "printEnv", "--configuration-cache");
        assertTrue(fourth.getOutput().contains(REUSED), fourth.getOutput());
        assertEquals(changed, printedRows(fourth), fourth.getOutput());
    }

    private static final String CONFIGURED = "CONFIGURED|";

    private static final String READ_AT_CONFIGURATION =
            """

            val configured = report.get().entries.map { it.key + "=" + it.value }
            println("CONFIGURED|" + configured)
            """;

    private static FixtureProject printEnvProject() {
        FixtureProject project = FixtureProject.create("kts-basic");
        String script = project.read("build.gradle.kts");
        // Keep the header (the plugin, the extension and the launchers) and replace the tasks.
        String header = script.substring(0, script.indexOf("tasks.register"));
        project.write("build.gradle.kts", header + PRINT_ENV);
        return project;
    }

    private static List<String> printedRows(BuildResult built) {
        List<String> printed = new ArrayList<>();
        for (String line : (Iterable<String>) built.getOutput().lines()::iterator) {
            if (line.startsWith(ROW) || line.startsWith(BINARIES)) {
                printed.add(line.stripTrailing());
            }
        }
        return printed;
    }

    private static final String PRINT_ENV =
            """
            val report = ocx.environment(ocx.launcherFor("jq"))
            tasks.register("printEnv") {
                val rows = report.map { value ->
                    value.entries.map { row ->
                        "ROW|${row.key}|${row.value}|${row.kind}|${row.separator ?: "<none>"}|${row.`package` ?: "<none>"}"
                    } + ("BINARIES|" + value.binaries.joinToString(","))
                }
                doLast { rows.get().forEach { println(it) } }
            }
            """;

    /** Runs {@code ocx --format json env --pinned} on the project and prints its rows the way the task does. */
    private List<String> oracle(Path project) throws IOException {
        Path out = tmp.resolve("oracle.json");
        ProcessBuilder builder =
                new ProcessBuilder(
                                FunctionalSupport.environment("OCX_SDK_TEST_BINARY"),
                                "--format",
                                "json",
                                "--offline",
                                "env",
                                "--pinned",
                                "--group",
                                "codegen")
                        .directory(project.toFile())
                        .redirectOutput(out.toFile())
                        .redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment()
                .put("OCX_HOME", FunctionalSupport.environment("OCX_SDK_TEST_OCX_HOME"));
        try {
            Process process = builder.start();
            if (!process.waitFor(5, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new IllegalStateException("`ocx env --pinned` did not end within 5 minutes");
            }
            assertEquals(0, process.exitValue(), "`ocx env --pinned` failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while `ocx env --pinned` ran", e);
        }
        JsonObject document =
                (JsonObject) Json.parse(Files.readString(out, StandardCharsets.UTF_8));
        List<String> lines = new ArrayList<>();
        for (JsonValue item : ((JsonArray) document.get("items")).items()) {
            JsonObject row = (JsonObject) item;
            lines.add(
                    ROW
                            + text(row, "key")
                            + "|"
                            + text(row, "value")
                            + "|"
                            + text(row, "kind")
                            + "|"
                            + text(row, "separator")
                            + "|"
                            + text(row, "package"));
        }
        List<String> binaries = new ArrayList<>();
        for (JsonValue item : ((JsonArray) document.get("binaries")).items()) {
            binaries.add(text((JsonObject) item, "name"));
        }
        lines.add(BINARIES + String.join(",", binaries));
        return lines;
    }

    private static String text(JsonObject row, String key) {
        JsonValue value = row.get(key);
        return value instanceof JsonString string ? string.value() : NONE;
    }
}
