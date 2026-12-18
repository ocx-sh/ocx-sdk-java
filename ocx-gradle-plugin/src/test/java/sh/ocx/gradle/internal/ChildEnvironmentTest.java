package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.internal.ExecArgvTest.FakeLauncher;
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.Ocx;

/** The child environment (C-311): what a tool run sets, removes and never sets. */
class ChildEnvironmentTest {
    @TempDir Path temp;

    private Ocx client;

    @BeforeEach
    void aClientOverAnyRegularFile() throws IOException {
        // The client is only inspected through toString and never run, so the file need not be a
        // binary.
        Path binary = Files.writeString(temp.resolve(binaryName()), "not run");
        client = Ocx.of(binary);
    }

    private static String binaryName() {
        return System.getProperty("os.name", "")
                        .toLowerCase(java.util.Locale.ROOT)
                        .startsWith("windows")
                ? "ocx.exe"
                : "ocx";
    }

    private Ocx child(Map<String, String> session, Map<String, String> environment) {
        FakeLauncher launcher = FakeLauncher.project(List.of("jq"), List.of()).withSession(session);
        return ExecRunner.childClient(client, launcher, environment);
    }

    @Test
    void sessionValuesReachTheChildInTheOrderTheyWereSet() {
        Map<String, String> session = new LinkedHashMap<>();
        session.put("OCX_MIRRORS", "https://mirror.example");
        session.put("OCX_AUTH_GHCR_IO_USER", "someone");

        String shown = child(session, Map.of()).toString();

        assertTrue(shown.contains("OCX_MIRRORS=https://mirror.example"), shown);
        assertTrue(shown.contains("OCX_AUTH_GHCR_IO_USER=someone"), shown);
        assertTrue(shown.indexOf("OCX_MIRRORS=") < shown.indexOf("OCX_AUTH_GHCR_IO_USER="), shown);
    }

    @Test
    void theTasksVariablesAreSetAfterTheSessionValues() {
        String shown = child(Map.of(), Map.of("MY_TOOL_FLAG", "on")).toString();

        assertTrue(shown.contains("MY_TOOL_FLAG=on"), shown);
    }

    @Test
    void theProjectVariablesAreRemovedFromTheChild() {
        String shown = child(Map.of(), Map.of()).toString();

        assertTrue(shown.contains("OCX_PROJECT=<removed>"), shown);
        assertTrue(shown.contains("OCX_NO_PROJECT=<removed>"), shown);
    }

    @Test
    void aSecretOrAnOwnedNameInTheSessionIsNeverSet() {
        Map<String, String> session = new LinkedHashMap<>();
        session.put("OCX_AUTH_GHCR_IO_TOKEN", "s3cret-token");
        session.put("OCX_SIGNING_KEY", "s3cret-key");
        session.put("OCX_BINARY_PIN", "/tmp/elsewhere");
        session.put("OCX_PROJECT", "/tmp/other/ocx.toml");
        session.put("OCX_MIRRORS", "https://mirror.example");

        String shown = child(session, Map.of()).toString();

        assertFalse(shown.contains("s3cret"), shown);
        assertFalse(shown.contains("OCX_AUTH_GHCR_IO_TOKEN"), shown);
        assertFalse(shown.contains("OCX_SIGNING_KEY"), shown);
        assertFalse(shown.contains("/tmp/elsewhere"), shown);
        assertFalse(shown.contains("/tmp/other"), shown);
        assertTrue(shown.contains("OCX_MIRRORS=https://mirror.example"), shown);
    }

    @Test
    void theLifecycleCommandsApplyTheSessionValuesAsAToolRunDoes() {
        Map<String, String> session = new LinkedHashMap<>();
        session.put("OCX_HOME", "/ci/store");
        session.put("OCX_MIRRORS", "https://mirror.example");
        session.put("OCX_AUTH_GHCR_IO_TOKEN", "s3cret-token");
        session.put("OCX_BINARY_PIN", "/tmp/elsewhere");

        String lifecycle = ExecRunner.withSession(client, session).toString();

        assertTrue(lifecycle.contains("OCX_HOME=/ci/store"), lifecycle);
        assertTrue(lifecycle.contains("OCX_MIRRORS=https://mirror.example"), lifecycle);
        // toString redacts a secret by name, so the absence of the value proves nothing: the name
        // must
        // be missing, which only the plugin's own skip of a secret name can cause.
        assertFalse(lifecycle.contains("OCX_AUTH_GHCR_IO_TOKEN"), lifecycle);
        assertFalse(lifecycle.contains("s3cret"), lifecycle);
        assertFalse(lifecycle.contains("/tmp/elsewhere"), lifecycle);
        String tool = child(session, Map.of()).toString();
        assertTrue(tool.contains("OCX_HOME=/ci/store"), tool);
    }

    @Test
    void aSessionNameOutsideTheManifestIsRefused() {
        IllegalArgumentException refused =
                assertThrows(
                        IllegalArgumentException.class,
                        () -> child(Map.of("OCX_NOT_A_SETTING", "1"), Map.of()));

        assertTrue(
                String.valueOf(refused.getMessage()).contains("OCX_NOT_A_SETTING"),
                refused.getMessage());
    }

    @Test
    void aRefusedEnvironmentNameThrows() {
        assertThrows(
                IllegalArgumentException.class, () -> child(Map.of(), Map.of("OCX_HOME", "x")));
        assertThrows(IllegalArgumentException.class, () -> child(Map.of(), Map.of("PATH", "x")));
    }

    @Test
    void theWindowsBaseSetIsPassedByNameOnWindowsOnly() {
        ExecInputs none = new ExecInputs("jq", List.of(), Map.of(), java.util.Set.of());
        FakeLauncher launcher = FakeLauncher.project(List.of("jq"), List.of());

        String windows = ExecRunner.call(launcher, none, false, true, null).render();
        String other = ExecRunner.call(launcher, none, false, false, null).render();

        for (String name : EnvRules.windowsBase()) {
            assertTrue(windows.contains("--env=" + name + " "), windows);
            assertFalse(other.contains(name), other);
        }
    }

    @Test
    void aMissingWorkingDirectoryFailsNamingTheProperty() {
        FakeLauncher launcher = FakeLauncher.project(List.of("jq"), List.of());
        DefaultExecSpec spec = new DefaultExecSpec();
        spec.setExecutable("jq");
        spec.setWorkingDir(temp.resolve("no-such-dir").toFile());

        OcxCommandException failure =
                assertThrows(
                        OcxCommandException.class,
                        () -> ExecRunner.streamed(client, launcher, spec, new CancelToken()));

        assertTrue(
                String.valueOf(failure.getMessage()).contains("set the workingDir property"),
                failure.getMessage());
    }

    @Test
    void anExistingWorkingDirectoryIsNotBlamedForASpawnFailure() {
        FakeLauncher launcher = FakeLauncher.project(List.of("jq"), List.of());
        DefaultExecSpec spec = new DefaultExecSpec();
        spec.setExecutable("jq");
        spec.setWorkingDir(temp.toFile());

        RuntimeException failure =
                assertThrows(
                        RuntimeException.class,
                        () -> ExecRunner.streamed(client, launcher, spec, new CancelToken()));

        assertFalse(
                String.valueOf(failure.getMessage()).contains("workingDir"), failure.getMessage());
    }
}
