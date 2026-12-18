package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.BuildCancelledException;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.sdk.OcxCancelledException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.provision.OcxProvisionException;
import sh.ocx.sdk.types.ErrorDocument;

/** The argv of a tool run (C-310) as the log shows it, and the classification of a failure of the run. */
class ExecArgvTest {
    /** A launcher view the tests build by hand. */
    static final class FakeLauncher implements OcxLauncherView {
        private static final long serialVersionUID = 1L;

        private final String mode;
        private final List<String> bindings;
        private final List<String> groups;
        private final @Nullable String identifier;
        private final @Nullable File projectFile;
        private final Map<String, String> session;

        private FakeLauncher(
                String mode,
                List<String> bindings,
                List<String> groups,
                @Nullable String identifier,
                @Nullable File projectFile,
                Map<String, String> session) {
            this.mode = mode;
            this.bindings = bindings;
            this.groups = groups;
            this.identifier = identifier;
            this.projectFile = projectFile;
            this.session = session;
        }

        static FakeLauncher project(List<String> bindings, List<String> groups) {
            return new FakeLauncher("project", bindings, groups, null, PROJECT_FILE, Map.of());
        }

        static FakeLauncher adHoc(String identifier) {
            return new FakeLauncher("package", List.of(), List.of(), identifier, null, Map.of());
        }

        FakeLauncher withSession(Map<String, String> values) {
            return new FakeLauncher(mode, bindings, groups, identifier, projectFile, values);
        }

        @Override
        public String getMode() {
            return mode;
        }

        @Override
        public List<String> getBindings() {
            return bindings;
        }

        @Override
        public List<String> getGroups() {
            return groups;
        }

        @Override
        public @Nullable String getIdentifier() {
            return identifier;
        }

        @Override
        public @Nullable File getProjectFile() {
            return projectFile;
        }

        @Override
        public @Nullable String getDefaultExecutable() {
            return bindings.size() == 1 ? bindings.get(0) : null;
        }

        @Override
        public String getDisplayName() {
            return identifier != null ? identifier : String.join(",", bindings);
        }

        @Override
        public Map<String, String> getSessionValues() {
            return session;
        }
    }

    private static final File PROJECT_FILE = new File("/p/ocx.toml");

    /** The log token of the project file in the form the host gives it; the log quotes a token with a backslash. */
    private static String projectToken() {
        String token = "--project=" + PROJECT_FILE.toPath();
        return token.indexOf('\\') >= 0 ? "\"" + token.replace("\\", "\\\\") + "\"" : token;
    }

    private static final List<String> JQ_RUN = List.of(".", "x.json");

    private static ExecInputs inputs(Map<String, String> environment, Set<String> pass) {
        return new ExecInputs("jq", JQ_RUN, environment, pass);
    }

    private static String render(
            OcxLauncherView launcher,
            ExecInputs inputs,
            boolean offline,
            boolean windows,
            @Nullable String daemonPath) {
        return ExecRunner.call(launcher, inputs, offline, windows, daemonPath).render();
    }

    private static void assertTokens(List<String> expected, String rendering) {
        List<String> actual = List.of(rendering.split(" "));
        int common = Math.min(expected.size(), actual.size());
        for (int i = 0; i < common; i++) {
            assertEquals(
                    expected.get(i),
                    actual.get(i),
                    "first differing token is number " + i + " of " + actual);
        }
        assertEquals(expected.size(), actual.size(), "token count of " + actual);
    }

    @Test
    void aProjectRunPinsCleansAndRefusesConsent() {
        String rendering =
                render(
                        FakeLauncher.project(List.of("jq"), List.of()),
                        inputs(Map.of(), Set.of()),
                        false,
                        false,
                        null);

        assertTokens(
                List.of(
                        projectToken(),
                        "--log-level=warn",
                        "--color=never",
                        "exec",
                        "--clean",
                        "--lazy-mode=never",
                        "--pinned",
                        "--no-consent",
                        "jq",
                        "--",
                        "jq",
                        ".",
                        "x.json"),
                rendering);
    }

    @Test
    void aGroupRunCarriesOneGroupTokenPerGroup() {
        String rendering =
                render(
                        FakeLauncher.project(List.of("jq"), List.of("build", "docs")),
                        inputs(Map.of(), Set.of()),
                        false,
                        false,
                        null);

        assertTokens(
                List.of(
                        projectToken(),
                        "--log-level=warn",
                        "--color=never",
                        "exec",
                        "--group=build",
                        "--group=docs",
                        "--clean",
                        "--lazy-mode=never",
                        "--pinned",
                        "--no-consent",
                        "jq",
                        "--",
                        "jq",
                        ".",
                        "x.json"),
                rendering);
    }

    @Test
    void aMultiBindingRunNamesEveryBinding() {
        String rendering =
                render(
                        FakeLauncher.project(List.of("jq", "task"), List.of()),
                        inputs(Map.of(), Set.of()),
                        false,
                        false,
                        null);

        assertTokens(
                List.of(
                        projectToken(),
                        "--log-level=warn",
                        "--color=never",
                        "exec",
                        "--clean",
                        "--lazy-mode=never",
                        "--pinned",
                        "--no-consent",
                        "jq",
                        "task",
                        "--",
                        "jq",
                        ".",
                        "x.json"),
                rendering);
    }

    @Test
    void anAdHocRunUsesPackageExecWithTheIdentifierAndNoProject() {
        String rendering =
                render(
                        FakeLauncher.adHoc("ocx.sh/jq@sha256:abc"),
                        inputs(Map.of(), Set.of()),
                        false,
                        false,
                        null);

        assertTokens(
                List.of(
                        "--log-level=warn",
                        "--color=never",
                        "package",
                        "exec",
                        "--clean",
                        "--lazy-mode=never",
                        "ocx.sh/jq@sha256:abc",
                        "--",
                        "jq",
                        ".",
                        "x.json"),
                rendering);
    }

    @Test
    void offlineAddsTheGlobalFlagOnlyWhenGradleIsOffline() {
        FakeLauncher launcher = FakeLauncher.project(List.of("jq"), List.of());

        String offline = render(launcher, inputs(Map.of(), Set.of()), true, false, null);
        String online = render(launcher, inputs(Map.of(), Set.of()), false, false, null);

        assertTrue(offline.startsWith(projectToken() + " --offline --log-level=warn"), offline);
        assertFalse(online.contains("--offline"), online);
    }

    @Test
    void aPathPassComesLastAfterTheSortedNamesAndTheWindowsBase() {
        Map<String, String> environment = new LinkedHashMap<>();
        environment.put("B_VAR", "2");
        environment.put("A_VAR", "1");
        String rendering =
                render(
                        FakeLauncher.project(List.of("jq"), List.of()),
                        inputs(environment, Set.of("PATH", "HOME", "A_VAR")),
                        false,
                        true,
                        "/usr/bin:/bin");

        assertTokens(
                List.of(
                        projectToken(),
                        "--log-level=warn",
                        "--color=never",
                        "exec",
                        "--clean",
                        "--env=A_VAR",
                        "--env=B_VAR",
                        "--env=HOME",
                        "--env=ComSpec",
                        "--env=PATHEXT",
                        "--env=TEMP",
                        "--env=TMP",
                        "--env=USERPROFILE",
                        "--env=PATH:list:;=/usr/bin:/bin",
                        "--lazy-mode=never",
                        "--pinned",
                        "--no-consent",
                        "jq",
                        "--",
                        "jq",
                        ".",
                        "x.json"),
                rendering);
    }

    @Test
    void theDaemonPathIsAppendedWithThePathSeparatorOfItsSystem() {
        String posix =
                render(
                        FakeLauncher.project(List.of("jq"), List.of()),
                        inputs(Map.of(), Set.of("PATH")),
                        false,
                        false,
                        "/usr/bin:/bin");
        String windows =
                render(
                        FakeLauncher.project(List.of("jq"), List.of()),
                        inputs(Map.of(), Set.of("PATH")),
                        false,
                        true,
                        "C:/a;C:/b");

        assertTrue(posix.contains("--env=PATH:list::=/usr/bin:/bin "), posix);
        assertTrue(windows.contains("--env=PATH:list:;=C:/a;C:/b "), windows);
    }

    @Test
    void theWindowsBaseIsPassedOnlyOnWindows() {
        String rendering =
                render(
                        FakeLauncher.project(List.of("jq"), List.of()),
                        inputs(Map.of(), Set.of()),
                        false,
                        false,
                        null);

        assertFalse(rendering.contains("--env="), rendering);
    }

    @Test
    void anEnvironmentValueNeverAppearsInTheRendering() {
        String rendering =
                render(
                        FakeLauncher.project(List.of("jq"), List.of()),
                        inputs(Map.of("API_KEY", "hunter2-value"), Set.of()),
                        false,
                        false,
                        null);

        assertTrue(rendering.contains("--env=API_KEY "), rendering);
        assertFalse(rendering.contains("hunter2"), rendering);
    }

    @Test
    void aPathPassWithoutADaemonPathIsRefusedAndNotDropped() {
        IllegalStateException refused =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                render(
                                        FakeLauncher.project(List.of("jq"), List.of()),
                                        inputs(Map.of(), Set.of("PATH")),
                                        false,
                                        false,
                                        null));

        assertTrue(String.valueOf(refused.getMessage()).contains("PATH"), refused.getMessage());
    }

    @Test
    void onWindowsAMixedCasePathIsTheComposedPathAndABaseNameIsNotRepeated() {
        Map<String, String> environment = new LinkedHashMap<>();
        environment.put("temp", "x");
        String rendering =
                render(
                        FakeLauncher.project(List.of("jq"), List.of()),
                        inputs(environment, Set.of("Path")),
                        false,
                        true,
                        "C:/a;C:/b");

        assertTrue(rendering.contains("--env=PATH:list:;=C:/a;C:/b "), rendering);
        assertFalse(rendering.contains("--env=Path"), rendering);
        assertTrue(rendering.contains("--env=temp "), rendering);
        assertFalse(rendering.contains("--env=TEMP "), rendering);
    }

    @Test
    void aMixedCasePathInEnvironmentAndAMalformedNameAreRefusedOnWindows() {
        FakeLauncher launcher = FakeLauncher.project(List.of("jq"), List.of());

        assertThrows(
                IllegalArgumentException.class,
                () -> render(launcher, inputs(Map.of("Path", "x"), Set.of()), false, true, null));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        render(
                                launcher,
                                inputs(Map.of(), Set.of("PATH=C:\\x")),
                                false,
                                false,
                                "/bin"));
        assertThrows(
                IllegalArgumentException.class,
                () -> render(launcher, inputs(Map.of(), Set.of("ocx_mirrors")), false, true, null));
    }

    @Test
    void aRefusedNameFailsTheCallBeforeAnyArgvExists() {
        FakeLauncher launcher = FakeLauncher.project(List.of("jq"), List.of());

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        render(
                                launcher,
                                inputs(Map.of("OCX_HOME", "x"), Set.of()),
                                false,
                                false,
                                null));
        assertThrows(
                IllegalArgumentException.class,
                () -> render(launcher, inputs(Map.of("PATH", "x"), Set.of()), false, false, null));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        render(
                                launcher,
                                inputs(Map.of(), Set.of("OCX_MIRRORS")),
                                false,
                                false,
                                null));
    }

    @Test
    void theFirstDifferingTokenIsNamedWhenTwoTokensAreSwapped() {
        String rendering =
                render(
                        FakeLauncher.project(List.of("jq"), List.of()),
                        inputs(Map.of(), Set.of()),
                        false,
                        false,
                        null);
        List<String> swapped = new ArrayList<>(List.of(rendering.split(" ")));
        swapped.set(4, "--pinned");
        swapped.set(6, "--clean");

        org.opentest4j.AssertionFailedError failure =
                assertThrows(
                        org.opentest4j.AssertionFailedError.class,
                        () -> assertTokens(swapped, rendering));

        assertTrue(
                String.valueOf(failure.getMessage()).contains("token is number 4"),
                failure.getMessage());
    }

    private static OcxFailedException failure(
            String exitCode, String kind, @Nullable String detail) {
        String slug = detail == null ? "" : "\"detail\":\"" + detail + "\",";
        return OcxFailedException.of(
                ErrorDocument.fromJson(
                        Json.parse(
                                "{\"schema_version\":2,\"command\":\"exec\",\"exit_code\":"
                                        + exitCode
                                        + ",\"error\":{\"kind\":\""
                                        + kind
                                        + "\","
                                        + slug
                                        + "\"message\":\"the ocx text\",\"retryable\":false,\"context\":{}}}")));
    }

    @Test
    void anOcxDocumentBecomesACommandExceptionWithTheSlugHint() {
        OcxFailedException library = failure("65", "data_error", "lock_stale");

        RuntimeException mapped = ExecRunner.classify(library, "jq", ":pretty", false, null);

        OcxCommandException command = assertInstanceOf(mapped);
        assertEquals("exec", command.getCommand());
        assertEquals(65, command.getExitCode());
        assertEquals("lock_stale", command.getDetail());
        assertEquals("data_error", command.getCategory());
        assertFalse(command.isRetryable());
        assertSame(library, command.getCause());
        assertEquals(
                "Could not run ocx tool 'jq' for task ':pretty': lock_stale (ocx exit 65, data_error).\n"
                        + "ocx.toml changed since ocx.lock was written. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit the lock."
                        + "\nocx: the ocx text",
                command.getMessage());
    }

    @Test
    void anUnknownSlugFallsBackToTheCategoryHint() {
        RuntimeException mapped =
                ExecRunner.classify(
                        failure("79", "not_found", "never_heard_of_it"), "jq", ":t", false, null);

        OcxCommandException command = assertInstanceOf(mapped);
        assertTrue(
                String.valueOf(command.getMessage())
                        .contains("A package, tag or file ocx needs does not exist"),
                command.getMessage());
    }

    @Test
    void aCommandNotFoundHintNamesTheExecutableOfTheRun() {
        OcxFailedException library = failure("65", "data_error", "command_not_found");
        HintTable.Subject subject = new HintTable.Subject("jqq", List.of("jq"), List.of(), false);

        RuntimeException mapped =
                ExecRunner.classify(library, "jq", ":pretty", false, null, subject);

        String message = String.valueOf(mapped.getMessage());
        assertTrue(message.contains("'jqq' is not on the tool's PATH"), message);
        assertFalse(message.contains("<cmd>"), message);
    }

    @Test
    void aBinaryTheLibraryRefusedGetsTheSameHintOnEveryPath(@TempDir Path temp) throws IOException {
        Path notABinary = Files.writeString(temp.resolve("ocx"), "not a binary");
        OcxProvisionException refused =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                BinarySource.adopt(
                                        notABinary.toString(), null, null, Map.of("PATH", "")));
        assertEquals(OcxProvisionException.Kind.PIN_REJECTED, refused.getKind());

        RuntimeException mapped = ExecRunner.classify(refused, "jq", ":t", false, null);

        String message = String.valueOf(mapped.getMessage());
        assertTrue(message.contains("cannot be used"), message);
        assertTrue(message.contains("Check the path " + notABinary), message);
        assertFalse(message.contains("download failed"), message);
    }

    @Test
    void aDownloadedBinaryThatFailsAcceptanceIsBlamedOnTheDownloadSwitch() throws Exception {
        java.lang.reflect.Method factory =
                OcxProvisionException.class.getDeclaredMethod(
                        "incompatible", Path.class, String.class, Throwable.class);
        factory.setAccessible(true);
        OcxProvisionException refused =
                (OcxProvisionException)
                        factory.invoke(null, Path.of("/cache/ocx"), "the acceptance failed", null);
        assertEquals(OcxProvisionException.Kind.INCOMPATIBLE, refused.getKind());

        String downloaded =
                String.valueOf(
                        ExecRunner.classifyDownload(refused, "jq", ":ocxProvision", false)
                                .getMessage());
        String pinned =
                String.valueOf(ExecRunner.classify(refused, "jq", ":t", false, null).getMessage());

        assertTrue(downloaded.contains("sh.ocx.download"), downloaded);
        assertTrue(downloaded.contains("Check the path " + Path.of("/cache/ocx")), downloaded);
        assertFalse(downloaded.contains("sh.ocx.binary"), downloaded);
        assertFalse(downloaded.contains("OCX_BINARY_PIN"), downloaded);
        assertTrue(pinned.contains("sh.ocx.binary or OCX_BINARY_PIN"), pinned);
    }

    @Test
    void aMissingBinaryFromDiscoveryIsNotADownloadFailure() {
        OcxProvisionException missing =
                assertThrows(
                        OcxProvisionException.class,
                        () -> BinarySource.adopt(null, null, null, Map.of("PATH", "")));
        assertEquals(OcxProvisionException.Kind.NOT_FOUND, missing.getKind());

        RuntimeException mapped = ExecRunner.classify(missing, "jq", ":t", false, null);

        String message = String.valueOf(mapped.getMessage());
        assertTrue(message.contains("no ocx binary was found"), message);
        assertFalse(message.contains("download failed"), message);
    }

    @Test
    void aCancelledCallBecomesGradlesOwnCancellation() {
        RuntimeException mapped =
                ExecRunner.classify(OcxCancelledException.of(null), "jq", ":t", false, null);

        assertTrue(mapped instanceof BuildCancelledException, String.valueOf(mapped));
    }

    @Test
    void aFailureOfNoLibraryTypePassesThroughUnchanged() {
        IllegalStateException other = new IllegalStateException("not ours");

        assertSame(other, ExecRunner.classify(other, "jq", ":t", false, null));
    }

    private static OcxCommandException assertInstanceOf(RuntimeException mapped) {
        assertTrue(mapped instanceof OcxCommandException, String.valueOf(mapped));
        return (OcxCommandException) mapped;
    }
}
