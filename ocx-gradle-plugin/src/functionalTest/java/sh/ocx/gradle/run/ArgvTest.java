package sh.ocx.gradle.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;

/**
 * The argv the plugin hands to {@code ocx}, read from a recording stand-in that runs the real binary. The tokens of a
 * project run, an ad-hoc run and a run that passes {@code PATH} equal the contract, and no value of the
 * {@code environment} map reaches argv or the INFO line.
 */
@Timeout(1800)
@EnabledOnOs(value = OS.LINUX, disabledReason = "RecordingOcx is a sh script")
class ArgvTest {
    private static final Pattern JQ_IDENTIFIER =
            Pattern.compile("ocx\\.sh/jqlang/jq:1\\.8\\.2@sha256:[0-9a-f]{64}");
    private static final String SECRET = "argv-secret-value-7f3a";
    // No space and no colon-free surprise: the recorder joins argv with spaces, so PATH may not
    // hold one.
    private static final String DAEMON_PATH = "/usr/bin:/bin";
    private static final String PASS_PATH_TASK =
            """

            tasks.register<sh.ocx.gradle.OcxExec>("passPath") {
                launcher = ocx.launcherFor("jq")
                executable = "sh"
                args("-c", "true")
                environment("FIXTURE_SECRET", "%s")
                passEnvironment("PATH", "HOME")
            }
            """
                    .formatted(SECRET);

    @TempDir Path recordingDir;

    private RecordingOcx recording;

    private FixtureProject project() {
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write("build.gradle.kts", project.read("build.gradle.kts") + PASS_PATH_TASK);
        recording =
                RecordingOcx.create(
                        recordingDir,
                        Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY")));
        return project;
    }

    private BuildResult run(FixtureProject project, String... arguments) {
        List<String> all = new ArrayList<>();
        // The later -P wins over the one the support class adds.
        all.add("-Psh.ocx.binary=" + recording.binary());
        all.addAll(Arrays.asList(arguments));
        GradleRunner runner =
                FunctionalSupport.runner(project.dir(), Map.of("PATH", DAEMON_PATH), all);
        return runner.build();
    }

    /** The calls of the exec and package exec commands, as token lists; handshake and report calls are skipped. */
    private List<List<String>> execCalls() {
        List<List<String>> calls = new ArrayList<>();
        for (String line : recording.calls()) {
            List<String> tokens = List.of(line.split(" "));
            int command = 0;
            while (command < tokens.size() && tokens.get(command).startsWith("--")) {
                command++;
            }
            boolean exec =
                    command < tokens.size()
                            && (tokens.get(command).equals("exec")
                                    || (tokens.get(command).equals("package")
                                            && command + 1 < tokens.size()
                                            && tokens.get(command + 1).equals("exec")));
            if (exec) {
                calls.add(tokens);
            }
        }
        return calls;
    }

    private static String firstDifference(List<String> expected, List<String> actual) {
        int common = Math.min(expected.size(), actual.size());
        for (int i = 0; i < common; i++) {
            if (!expected.get(i).equals(actual.get(i))) {
                return "token "
                        + i
                        + ": expected '"
                        + expected.get(i)
                        + "', found '"
                        + actual.get(i)
                        + "'";
            }
        }
        return expected.size() == actual.size()
                ? ""
                : "token "
                        + common
                        + ": expected "
                        + (common < expected.size() ? "'" + expected.get(common) + "'" : "the end")
                        + ", found "
                        + (common < actual.size() ? "'" + actual.get(common) + "'" : "the end");
    }

    private static void assertArgv(List<String> expected, List<String> actual) {
        assertTrue(
                expected.equals(actual),
                "argv differs at "
                        + firstDifference(expected, actual)
                        + "\nexpected: "
                        + String.join(" ", expected)
                        + "\nfound:    "
                        + String.join(" ", actual));
    }

    private static List<String> tokens(String... groups) {
        return Arrays.stream(groups)
                .flatMap(group -> Arrays.stream(group.split(" ")))
                .collect(Collectors.toList());
    }

    private static List<String> globals(FixtureProject project, boolean projectMode) {
        List<String> tokens = new ArrayList<>(List.of("--format=json"));
        if (projectMode) {
            tokens.add("--project=" + project.path("ocx.toml"));
        }
        tokens.addAll(List.of("--offline", "--log-level=warn", "--color=never"));
        return tokens;
    }

    @Test
    void projectAndPackageArgv() {
        FixtureProject project = project();

        run(project, "pretty", "prettyAdHoc", "passPath");

        List<List<String>> calls = execCalls();
        assertEquals(3, calls.size(), "the exec calls: " + calls);
        Matcher digest = JQ_IDENTIFIER.matcher(project.read("build.gradle.kts"));
        assertTrue(digest.find(), "the fixture names the jq package");
        String identifier = digest.group();
        List<String> global = globals(project, true);
        List<String> adHocGlobal = globals(project, false);

        assertArgv(
                tokens(
                        String.join(" ", global),
                        "exec --group=codegen --clean --lazy-mode=never --pinned --no-consent jq -- jq -S ."),
                calls.get(0));
        assertArgv(
                tokens(
                        String.join(" ", adHocGlobal),
                        "package exec --clean --lazy-mode=never " + identifier + " -- jq -S ."),
                calls.get(1));
        assertArgv(
                tokens(
                        String.join(" ", global),
                        "exec --group=codegen --clean --env=FIXTURE_SECRET --env=HOME --env=PATH:list::="
                                + DAEMON_PATH
                                + " --lazy-mode=never --pinned --no-consent jq -- sh -c true"),
                calls.get(2));
        for (List<String> call : calls) {
            assertFalse(
                    String.join(" ", call).contains(SECRET),
                    "an environment value is in argv: " + call);
        }
    }

    @Test
    void theInfoLineShowsTheArgvWithoutAnEnvironmentValue() {
        FixtureProject project = project();

        BuildResult result = run(project, "passPath", "--info");

        List<String> lines =
                result.getOutput()
                        .lines()
                        .filter(line -> line.contains("--lazy-mode=never"))
                        .collect(Collectors.toList());
        assertEquals(1, lines.size(), "the INFO lines that show the argv: " + lines);
        assertTrue(lines.get(0).contains("--env=FIXTURE_SECRET"), lines.get(0));
        assertFalse(result.getOutput().contains(SECRET), "an environment value reached the output");
    }
}
