package sh.ocx.gradle.diagnostics;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.UnexpectedBuildFailure;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * Reports how many Isolated Projects violations the plugin causes in a multi-project build (GRADLE-PLUG-27). The test
 * reports and never gates: it passes when the Gradle run completes, writes the output of each run to
 * {@code build/reports/isolated-projects.txt} of the module and prints the violation count of each fixture. A count
 * above zero is a finding of the plugin that the person who ran the test records.
 *
 * <p>Gradle 9 checks the violations only when {@code org.gradle.isolated-projects} is set; the diagnostics property of
 * the plan alone prints nothing. So the run sets both, and a violation fails the run after it printed its count. A
 * control build, which reads a task container of another project on purpose, must report at least one violation: it
 * proves that the count can be above zero. The test runs on the current row only, because the property names differ on
 * older Gradle lines.
 */
@Tag("deep")
@Timeout(1800)
class IsolatedProjectsDiagnostics {

    private static final String ENABLED = "Isolated Projects is an incubating feature.";
    private static final Pattern COUNT =
            Pattern.compile("^(\\d+) problems? w(?:as|ere) found", Pattern.MULTILINE);
    private static final Pattern CURRENT = Pattern.compile("\"current\"\\s*:\\s*\"([^\"]+)\"");
    private static final List<String> ISOLATED =
            List.of(
                    "help",
                    "-Dorg.gradle.isolated-projects=true",
                    "-Dorg.gradle.isolated-projects.diagnostics=true");

    @Test
    void reportsTheViolationsOfTheMultiProjectFixtures() throws IOException {
        assumeTrue(
                FunctionalSupport.gradleVersion().equals(currentRow()),
                "the diagnostics run on the current row only");
        StringBuilder report = new StringBuilder();
        report.append("Gradle ").append(FunctionalSupport.gradleVersion()).append('\n');

        Run control = control();
        report.append(control.describe("control"));
        assertTrue(
                control.count > 0,
                "the control build reads another project and must report a violation: "
                        + control.output);

        for (String fixture : List.of("kts-multi", "groovy-multi")) {
            Run run = run(FixtureProject.create(fixture));
            report.append(run.describe(fixture));
            System.out.println("isolated-projects violations of " + fixture + ": " + run.count);
        }

        Path file =
                FunctionalSupport.testkitDir().getParent().resolve("reports/isolated-projects.txt");
        Files.createDirectories(file.getParent());
        Files.writeString(file, report.toString(), StandardCharsets.UTF_8);
        System.out.println("isolated-projects report: " + file);
        assertTrue(Files.size(file) > 0, "the report is empty");
    }

    /** A copy of {@code kts-multi} whose project {@code a} reads the tasks of project {@code b}. */
    private static Run control() {
        FixtureProject project = FixtureProject.create("kts-multi");
        project.write(
                "a/build.gradle.kts",
                project.read("a/build.gradle.kts") + "\nprintln(project(\":b\").tasks.names)\n");
        return run(project);
    }

    private static Run run(FixtureProject project) {
        BuildResult result;
        try {
            result = FunctionalSupport.runner(project.dir(), Map.of(), ISOLATED).build();
        } catch (UnexpectedBuildFailure failure) {
            result = failure.getBuildResult();
        }
        String output = result.getOutput();
        // The notice proves that the mode was on; a run without it counted nothing.
        assertTrue(output.contains(ENABLED), "Isolated Projects was not enabled: " + output);
        Matcher matcher = COUNT.matcher(output);
        int count = matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
        if (count == 0) {
            assertTrue(
                    output.contains("BUILD SUCCESSFUL"),
                    "the run neither completed nor counted a violation: " + output);
        }
        return new Run(count, output);
    }

    /** Reads the current Gradle version of the matrix of the module. */
    private static String currentRow() {
        Path matrix =
                Path.of(FunctionalSupport.property("ocx.root.dir"))
                        .resolve("ocx-gradle-plugin/gradle-matrix.json");
        try {
            Matcher matcher = CURRENT.matcher(Files.readString(matrix, StandardCharsets.UTF_8));
            assertTrue(matcher.find(), matrix + " has no 'current' key");
            return matcher.group(1);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + matrix, e);
        }
    }

    private record Run(int count, String output) {
        String describe(String name) {
            return "== " + name + ": " + count + " violations\n" + output + "\n";
        }
    }
}
