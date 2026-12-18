package sh.ocx.gradle.run;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.internal.EnvRules;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.LocalRegistry;

/**
 * What a tool sees of the environment: only the variables the build declared, and a {@code PATH} that is appended and
 * never replaced.
 */
@Timeout(1800)
class EnvironmentTest {
    private static final String EXTRA = "FIXTURE_EXTRA_DAEMON_VARIABLE";
    private static final String PASSED = "FIXTURE_PASSED";
    private static final String SET = "FIXTURE_SET";
    private static final String DAEMON_PATH = "/usr/bin:/bin";
    private static final String ENV_TASK =
            """

            tasks.register<sh.ocx.gradle.OcxExec>("keys") {
                launcher = ocx.launcherFor("jq")
                executable = "jq"
                args("-n", "-c", "env | keys")
                environment("%s", "set-value")
                passEnvironment("%s")
                standardOutputFile = layout.buildDirectory.file("keys.json")
            }
            """
                    .formatted(SET, PASSED);

    @TempDir Path temp;

    @Test
    void toolSeesOnlyDeclaredVariables() {
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write("build.gradle.kts", project.read("build.gradle.kts") + ENV_TASK);

        FunctionalSupport.runner(
                        project.dir(),
                        Map.of(EXTRA, "daemon-only", PASSED, "passed-value"),
                        List.of("keys"))
                .build();

        String text = project.read("build/keys.json");
        Set<String> keys = new TreeSet<>();
        Matcher found = Pattern.compile("\"([^\"]+)\"").matcher(text);
        while (found.find()) {
            keys.add(found.group(1));
        }
        assertFalse(keys.isEmpty(), "no variable name in the output: " + text);
        // ocx sets these two itself; a tool must not rely on them.
        keys.remove("OCX_BINARY_PIN");
        keys.removeIf(key -> key.startsWith("__OCX_"));
        // The composed PATH of the jq package and the [env] row of the fixture ocx.toml.
        Set<String> declared = new TreeSet<>(Set.of("PATH", "FIXTURE_MARK", SET, PASSED));
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            // Windows names have no case: the tool reports them upper-case, so both sides are
            // folded. The JDK adds
            // SystemRoot to every child it starts on Windows (CI run 50357645224), so it is not a
            // leaked variable.
            EnvRules.windowsBase().forEach(name -> declared.add(name.toUpperCase(Locale.ROOT)));
            declared.add("SYSTEMROOT");
            Set<String> folded = new TreeSet<>();
            keys.forEach(key -> folded.add(key.toUpperCase(Locale.ROOT)));
            keys.clear();
            keys.addAll(folded);
        }
        assertFalse(declared.isEmpty(), "the declared set is empty");
        assertFalse(
                keys.contains(EXTRA),
                "the daemon variable " + EXTRA + " reached the tool: " + text);
        assertEquals(declared, keys, "the variables of the tool: " + text);
    }

    @Test
    @Tag("registry")
    @EnabledOnOs(value = OS.LINUX, disabledReason = "registry fixtures need docker on Linux")
    @EnabledIfEnvironmentVariable(
            named = "OCX_SDK_TEST_REGISTRY",
            matches = ".+",
            disabledReason = "registry fixtures need docker on Linux")
    void passedPathAppends() throws IOException {
        LocalRegistry registry = LocalRegistry.fromEnvironment();
        registry.seedPackage(
                Files.createDirectories(temp.resolve("seed")), "plugin-fixture-sh", "1.0.0");
        FixtureProject project = FixtureProject.create("sh-tool");
        project.write(
                "ocx.toml", project.read("ocx.toml").replace("@@REGISTRY@@", registry.address()));
        Path home = Files.createDirectories(temp.resolve("build-home"));
        Map<String, String> env =
                Map.of("OCX_HOME", home.toString(), "OCX_INSECURE_REGISTRIES", registry.address());
        String projectFile = project.path("ocx.toml").toString();
        ocx(project.dir(), env, "--project=" + projectFile, "lock");
        ocx(project.dir(), env, "--project=" + projectFile, "pull");
        Map<String, String> daemon = new HashMap<>(env);
        daemon.put("PATH", DAEMON_PATH);

        BuildResult without =
                FunctionalSupport.runner(project.dir(), daemon, List.of("shWithoutPath"))
                        .buildAndFail();
        assertTrue(
                without.getOutput().contains("command_not_found"),
                "the task without PATH did not fail on the missing sh: " + without.getOutput());

        FunctionalSupport.runner(project.dir(), daemon, List.of("shWithPath")).build();
        String childPath = project.read("build/sh-with-path.txt");
        assertTrue(
                childPath.endsWith(File.pathSeparator + DAEMON_PATH),
                "the child PATH '" + childPath + "' does not end with the daemon PATH");
        String installPath = childPath.substring(0, childPath.length() - DAEMON_PATH.length() - 1);
        assertTrue(
                installPath.startsWith(home.toRealPath().toString())
                        && installPath.endsWith(File.separator + "bin"),
                "the child PATH '"
                        + childPath
                        + "' does not put <install>/bin of the package before the daemon PATH");

        BuildResult refused =
                FunctionalSupport.runner(project.dir(), daemon, List.of("pathThroughEnvironment"))
                        .buildAndFail();
        assertTrue(refused.getOutput().contains("passEnvironment"), refused.getOutput());
    }

    private static void ocx(Path dir, Map<String, String> env, String... arguments) {
        List<String> command = new ArrayList<>();
        command.add(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
        command.addAll(List.of(arguments));
        Path log = dir.resolve("ocx-step.log");
        ProcessBuilder builder =
                new ProcessBuilder(command)
                        .directory(dir.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(log.toFile());
        builder.environment().putAll(env);
        try {
            Process process = builder.start();
            if (!process.waitFor(5, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new IllegalStateException("`ocx " + String.join(" ", arguments) + "` hung");
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException(
                        "`ocx "
                                + String.join(" ", arguments)
                                + "` exited "
                                + process.exitValue()
                                + ": "
                                + Files.readString(log, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted", e);
        }
    }
}
