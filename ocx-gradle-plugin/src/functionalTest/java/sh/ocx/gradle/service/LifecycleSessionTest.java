package sh.ocx.gradle.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.gradle.api.Project;
import org.gradle.api.logging.Logger;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxService;
import sh.ocx.gradle.internal.OcxServiceState;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * The lifecycle commands carry the session values of the extension as a tool run does, and what {@code ocx} writes to
 * stderr reaches the log. A {@code sh} stand-in records the variables it sees and then runs the real binary, so every
 * answer is real.
 */
@Timeout(600)
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "the recording stand-in is a sh script")
class LifecycleSessionTest {
    @TempDir Path tmp;

    private Path log;
    private final List<String> infos = new ArrayList<>();
    private final List<String> aboveInfo = new ArrayList<>();

    private OcxServiceState state(boolean offline) throws IOException {
        Path real = Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
        Path dir = Files.createDirectories(tmp.resolve("recording"));
        log = dir.resolve("env.log");
        Path script = dir.resolve("ocx-recording");
        Files.writeString(
                script,
                "#!/bin/sh\n"
                        + "case \"$*\" in \"--format=json version\") ;; *)\n"
                        + "printf 'home=%s jobs=%s project=%s args=%s\\n'"
                        + " \"${OCX_HOME-unset}\" \"${OCX_JOBS-unset}\" \"${OCX_PROJECT-unset}\" \"$*\" >> '"
                        + log
                        + "'\n"
                        + "echo 'a warning of the recording ocx' >&2;; esac\n"
                        + "exec '"
                        + real
                        + "' \"$@\"\n",
                StandardCharsets.UTF_8);
        assertTrue(script.toFile().setExecutable(true), "cannot make " + script + " executable");
        Files.writeString(log, "", StandardCharsets.UTF_8);
        return new OcxServiceState(
                parameters(script.toString(), offline),
                Map.of("PATH", Files.createDirectories(tmp.resolve("none")).toString()),
                recordingLogger());
    }

    private Path fixtureProject() throws IOException {
        Path source = FunctionalSupport.fixturesDir().resolve("kts-basic");
        Path project = Files.createDirectories(tmp.resolve("project-files"));
        for (String name : List.of("ocx.toml", "ocx.lock")) {
            Files.copy(
                    source.resolve(name),
                    project.resolve(name),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        return project;
    }

    private List<String> calls() throws IOException {
        return Files.readAllLines(log, StandardCharsets.UTF_8);
    }

    private Map<String, String> session() throws IOException {
        Map<String, String> session = new LinkedHashMap<>();
        session.put("OCX_HOME", Files.createDirectories(tmp.resolve("session-home")).toString());
        session.put("OCX_JOBS", "3");
        return session;
    }

    private void assertCarriesSession(String subcommand) throws IOException {
        Path home = tmp.resolve("session-home");
        List<String> calls = calls();
        assertFalse(calls.isEmpty(), "no " + subcommand + " call reached the binary");
        for (String call : calls) {
            assertTrue(call.startsWith("home=" + home + " jobs=3 "), call);
            assertTrue(call.contains("project=unset"), call);
            assertTrue(call.contains(subcommand), call);
        }
    }

    @Test
    void lockCheckCarriesTheSessionAndLogsStderrAtInfoOnly() throws IOException {
        OcxServiceState state = state(true);
        Path project = fixtureProject();

        state.lockCheck(project.resolve("ocx.toml").toFile(), session());

        assertCarriesSession("lock --check");
        assertTrue(infos.contains("a warning of the recording ocx"), infos.toString());
        // The default level of Gradle shows lifecycle and above, so a line at those levels would
        // show.
        assertEquals(List.of(), aboveInfo);
    }

    @Test
    void lockCarriesTheSession() throws IOException {
        OcxServiceState state = state(true);
        Path project = fixtureProject();

        try {
            state.lock(project.resolve("ocx.toml").toFile(), session());
        } catch (OcxCommandException offline) {
            // Gradle is offline, so the command may fail; only the child's variables count
            // here.
            assertFalse(offline.getMessage().isBlank());
        }

        assertCarriesSession("lock");
    }

    @Test
    void pullCarriesTheSession() throws IOException {
        OcxServiceState state = state(true);
        Path project = fixtureProject();

        try {
            state.pull(project.resolve("ocx.toml").toFile(), List.of(), session());
        } catch (OcxCommandException offline) {
            // The store is cold and Gradle is offline; only the child's variables count here.
            assertFalse(offline.getMessage().isBlank());
        }

        assertCarriesSession("pull");
    }

    private OcxService.Parameters parameters(String binary, boolean offline) {
        try {
            Project project =
                    ProjectBuilder.builder()
                            .withProjectDir(
                                    Files.createDirectories(tmp.resolve("gradle-project")).toFile())
                            .withGradleUserHomeDir(
                                    Files.createDirectories(tmp.resolve("gradle-home")).toFile())
                            .build();
            OcxService.Parameters parameters =
                    project.getObjects().newInstance(OcxService.Parameters.class);
            parameters.getBinary().set(binary);
            parameters.getDownload().set(false);
            parameters.getOffline().set(offline);
            parameters.getCacheDir().set(Files.createDirectories(tmp.resolve("cache")).toFile());
            return parameters;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A logger that keeps the text of every INFO line, and of every line above INFO, that has one string argument. */
    private Logger recordingLogger() {
        return (Logger)
                Proxy.newProxyInstance(
                        Logger.class.getClassLoader(),
                        new Class<?>[] {Logger.class},
                        (proxy, method, arguments) -> {
                            if (arguments != null
                                    && arguments.length == 1
                                    && arguments[0] instanceof String text) {
                                switch (method.getName()) {
                                    case "info" -> infos.add(text);
                                    case "warn", "error", "lifecycle", "quiet" ->
                                            aboveInfo.add(text);
                                    default -> {}
                                }
                            }
                            return method.getReturnType() == boolean.class ? Boolean.FALSE : null;
                        });
    }
}
