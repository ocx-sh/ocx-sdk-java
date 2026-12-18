package sh.ocx.gradle.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.gradle.api.Action;
import org.gradle.api.BuildCancelledException;
import org.gradle.api.Project;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.logging.Logger;
import org.gradle.testfixtures.ProjectBuilder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxEnvironment;
import sh.ocx.gradle.OcxExecResult;
import sh.ocx.gradle.OcxExecSpec;
import sh.ocx.gradle.OcxLauncher;
import sh.ocx.gradle.OcxService;
import sh.ocx.gradle.OcxToolException;
import sh.ocx.gradle.internal.OcxLauncherView;
import sh.ocx.gradle.internal.OcxServiceState;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;

/**
 * The service against a real {@code ocx} binary and the warm store of the run, with no Gradle build: the tool's output
 * reaches the streams of the call and nothing else does, the failures split into the tool's and {@code ocx}'s, a cold
 * store offline names {@code ocxPull}, an exec is never retried and a cancel ends a busy tool. The class captures the
 * console and asserts after every test that the service wrote nothing to it (L-13).
 */
@Timeout(600)
class ServiceRunTest {
    // No double quote in any argument: the SDK refuses one on Windows.
    private static final String BUSY_FILTER = "$r, last(range(1e12))";

    @TempDir Path tmp;

    private PrintStream savedOut;
    private PrintStream savedErr;
    private final ByteArrayOutputStream console = new ByteArrayOutputStream();
    private final ByteArrayOutputStream consoleErr = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    private final ByteArrayOutputStream stderr = new ByteArrayOutputStream();

    @BeforeEach
    void captureTheConsole() {
        savedOut = System.out;
        savedErr = System.err;
        System.setOut(new PrintStream(console, true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(consoleErr, true, StandardCharsets.UTF_8));
    }

    @AfterEach
    void theConsoleStaysEmpty() {
        System.setOut(savedOut);
        System.setErr(savedErr);
        assertEquals(
                "", console.toString(StandardCharsets.UTF_8), "the service wrote to System.out");
        assertEquals(
                "", consoleErr.toString(StandardCharsets.UTF_8), "the service wrote to System.err");
    }

    // The launchers and the files they read.

    /** A launcher the tests build by hand; it is both the public type and the view the service reads. */
    private static final class TestLauncher implements OcxLauncher, OcxLauncherView {
        private static final long serialVersionUID = 1L;

        private final String mode;
        private final @Nullable String identifier;
        private final @Nullable File projectFile;
        private final Map<String, String> session;

        private TestLauncher(
                String mode,
                @Nullable String identifier,
                @Nullable File projectFile,
                Map<String, String> session) {
            this.mode = mode;
            this.identifier = identifier;
            this.projectFile = projectFile;
            this.session = session;
        }

        static TestLauncher project(Path project, Path home) {
            return new TestLauncher(
                    "project",
                    null,
                    project.resolve("ocx.toml").toFile(),
                    Map.of("OCX_HOME", home.toString()));
        }

        static TestLauncher adHoc(String identifier, Path home) {
            return new TestLauncher(
                    "package", identifier, null, Map.of("OCX_HOME", home.toString()));
        }

        @Override
        public String getMode() {
            return mode;
        }

        @Override
        public List<String> getBindings() {
            return "project".equals(mode) ? List.of("jq") : List.of();
        }

        @Override
        public List<String> getGroups() {
            return List.of();
        }

        @Override
        public @Nullable String getIdentifier() {
            return identifier;
        }

        @Override
        public List<File> getDeclarationFiles() {
            return List.of();
        }

        @Override
        public List<File> getPatchSnapshot() {
            return List.of();
        }

        @Override
        public String getHost() {
            return "";
        }

        @Override
        public Map<String, String> getSettings() {
            return Map.of();
        }

        @Override
        public @Nullable String getDefaultExecutable() {
            return "project".equals(mode) ? "jq" : null;
        }

        // the tools of these tests read no relative path, so the directory only has to exist
        @Override
        public @Nullable File getProjectDir() {
            return new File(System.getProperty("user.dir", "."));
        }

        @Override
        public Map<String, String> getTransportSettings() {
            return Map.of();
        }

        @Override
        public @Nullable File getProjectFile() {
            return projectFile;
        }

        @Override
        public String getDisplayName() {
            return "jq (test launcher)";
        }

        @Override
        public Map<String, String> getSessionValues() {
            return session;
        }
    }

    private static Path warmStore() {
        return Path.of(FunctionalSupport.environment("OCX_SDK_TEST_OCX_HOME"));
    }

    private static Path realBinary() {
        return Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
    }

    private Path emptyDir(String name) {
        try {
            return Files.createDirectories(tmp.resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The declaration files of {@code kts-basic}: {@code jq}, pinned by digest, in a directory of their own. */
    private Path projectFiles() {
        Path source = FunctionalSupport.fixturesDir().resolve("kts-basic");
        Path project = emptyDir("project-files");
        try {
            for (String name : List.of("ocx.toml", "ocx.lock")) {
                Files.copy(
                        source.resolve(name),
                        project.resolve(name),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return project;
    }

    private TestLauncher warmJq() {
        return TestLauncher.project(projectFiles(), warmStore());
    }

    private OcxService.Parameters parameters(Path binary, boolean offline) {
        Project project =
                ProjectBuilder.builder()
                        .withProjectDir(emptyDir("gradle-project").toFile())
                        .withGradleUserHomeDir(emptyDir("gradle-home").toFile())
                        .build();
        OcxService.Parameters parameters =
                project.getObjects().newInstance(OcxService.Parameters.class);
        parameters.getBinary().set(binary.toString());
        parameters.getDownload().set(false);
        parameters.getOffline().set(offline);
        parameters.getCacheDir().set(emptyDir("cache").toFile());
        return parameters;
    }

    /** The service as Gradle builds it, over the binary and the offline flag. */
    private OcxService service(Path binary, boolean offline) {
        Project project =
                ProjectBuilder.builder()
                        .withProjectDir(emptyDir("service-project").toFile())
                        .withGradleUserHomeDir(emptyDir("service-home").toFile())
                        .build();
        return project.getGradle()
                .getSharedServices()
                .registerIfAbsent(
                        OcxService.NAME,
                        OcxService.class,
                        spec -> {
                            spec.getParameters().getBinary().set(binary.toString());
                            spec.getParameters().getDownload().set(false);
                            spec.getParameters().getOffline().set(offline);
                            spec.getParameters()
                                    .getCacheDir()
                                    .set(emptyDir("service-cache").toFile());
                        })
                .get();
    }

    /** The settings of a {@code jq} call whose streams are the ones of this test. */
    private Action<OcxExecSpec> jq(String... args) {
        return spec -> {
            spec.args((Object[]) args);
            spec.setStandardOutput(stdout);
            spec.setErrorOutput(stderr);
        };
    }

    private String out() {
        return stdout.toString(StandardCharsets.UTF_8);
    }

    private String err() {
        return stderr.toString(StandardCharsets.UTF_8);
    }

    /**
     * Fails when the error document of {@code ocx} reached a stream. The plain line {@code ocx} writes to stderr
     * is its own and may be there; the JSON document on stdout may not.
     */
    private void assertNoDocument() {
        assertEquals("", out(), "stdout of a failed ocx call");
        assertFalse(err().contains("\"exit_code\""), "the error document reached stderr: " + err());
    }

    // The run.

    @Test
    void execRunsTheToolAndForwardsItsStdout() {
        OcxService service = service(realBinary(), false);

        OcxExecResult result = service.exec(warmJq(), jq("-rn", "--arg", "v", "hello", "$v"));

        assertEquals(0, result.getExitValue());
        assertEquals("hello", out().strip());
        assertEquals("", err());
    }

    @Test
    void theEnvironmentOfTheCallReachesTheTool() {
        OcxService service = service(realBinary(), false);

        service.exec(
                warmJq(),
                spec -> {
                    spec.args("-rn", "env.SERVICE_RUN_PROBE");
                    spec.environment("SERVICE_RUN_PROBE", "probe-value");
                    spec.setStandardOutput(stdout);
                    spec.setErrorOutput(stderr);
                });

        assertEquals("probe-value", out().strip());
    }

    @Test
    void aToolThatExitsNonZeroIsAToolFailureAndTheOcxDocumentNeverReachesTheStream() {
        OcxService service = service(realBinary(), false);

        OcxToolException failed =
                assertThrows(
                        OcxToolException.class,
                        () ->
                                service.exec(
                                        warmJq(),
                                        jq(
                                                "-n",
                                                "--arg",
                                                "v",
                                                "tool said no\n",
                                                "$v | halt_error(3)")));

        assertEquals(3, failed.getExitValue());
        assertEquals("jq", failed.getExecutable());
        assertEquals("", out());
        assertEquals(
                "tool said no\n",
                err().replace("\r\n", "\n"),
                "only the tool's own words reach the stream");
    }

    @Test
    void anIgnoredExitValueIsReturnedInsteadOfThrown() {
        OcxService service = service(realBinary(), false);

        OcxExecResult result =
                service.exec(
                        warmJq(),
                        spec -> {
                            spec.args("-n", "--arg", "v", "x\n", "$v | halt_error(4)");
                            spec.setIgnoreExitValue(true);
                            spec.setStandardOutput(stdout);
                            spec.setErrorOutput(stderr);
                        });

        assertEquals(4, result.getExitValue());
        assertEquals("", out());
    }

    @Test
    void anUnknownExecutableIsAnOcxFailureWithTheSlugAndLeavesTheStreamsClean() {
        OcxService service = service(realBinary(), false);

        OcxCommandException failed =
                assertThrows(
                        OcxCommandException.class,
                        () ->
                                service.exec(
                                        warmJq(),
                                        spec -> {
                                            spec.setExecutable("no-such-tool");
                                            spec.setStandardOutput(stdout);
                                            spec.setErrorOutput(stderr);
                                        }));

        assertEquals("command_not_found", failed.getDetail());
        assertTrue(failed.getExitCode() > 0, "the exit code of ocx: " + failed.getExitCode());
        assertNoDocument();
    }

    @Test
    void aColdStoreOffLineIsExit79WithTheOcxPullHintAndAWarmStoreSucceeds() {
        OcxService service = service(realBinary(), true);
        TestLauncher cold = TestLauncher.project(projectFiles(), emptyDir("cold-store"));

        OcxCommandException refused =
                assertThrows(
                        OcxCommandException.class,
                        () -> service.exec(cold, jq("-rn", "--arg", "v", "x", "$v")));

        assertEquals(79, refused.getExitCode());
        assertTrue(refused.getMessage().contains("ocxPull"), refused.getMessage());
        assertNoDocument();
        stdout.reset();
        stderr.reset();

        OcxExecResult warm = service.exec(warmJq(), jq("-rn", "--arg", "v", "warm", "$v"));

        assertEquals(0, warm.getExitValue());
        assertEquals("warm", out().strip());
    }

    @Test
    void theArgvIsLoggedAtInfoWithoutTheValueOfAVariable() {
        List<String> infos = new ArrayList<>();
        OcxServiceState state =
                new OcxServiceState(
                        parameters(realBinary(), false), null, recorder(infos, new ArrayList<>()));

        state.exec(
                warmJq(),
                spec -> {
                    spec.args("-rn", "env.SERVICE_RUN_SECRET");
                    spec.environment("SERVICE_RUN_SECRET", "s3cr3t-value");
                    spec.setStandardOutput(stdout);
                    spec.setErrorOutput(stderr);
                },
                null);

        List<String> argv = infos.stream().filter(line -> line.contains(" exec ")).toList();
        assertEquals(1, argv.size(), "the lines logged at INFO: " + infos);
        assertTrue(argv.get(0).contains("--pinned"), argv.get(0));
        assertTrue(argv.get(0).contains("SERVICE_RUN_SECRET"), argv.get(0));
        for (String line : infos) {
            assertFalse(line.contains("s3cr3t-value"), line);
        }
    }

    @Test
    void theDefaultStreamsAreTheLogOfTheServiceAtQuietAndError() {
        // Two pump threads write the log lines, one per stream.
        List<String> levelled = Collections.synchronizedList(new ArrayList<>());
        OcxServiceState state =
                new OcxServiceState(
                        parameters(realBinary(), false),
                        null,
                        recorder(new ArrayList<>(), levelled));

        OcxExecResult result =
                state.exec(
                        warmJq(),
                        spec ->
                                spec.args(
                                        "-rn",
                                        "--arg",
                                        "a",
                                        "out one",
                                        "--arg",
                                        "b",
                                        "err one",
                                        "$a, ($b | debug | empty)"),
                        null);

        assertEquals(0, result.getExitValue());
        assertTrue(levelled.contains("QUIET:out one"), levelled.toString());
        assertTrue(
                levelled.stream()
                        .anyMatch(line -> line.startsWith("ERROR:") && line.contains("err one")),
                levelled.toString());
    }

    @Test
    void theServiceStateIsOneInstanceAndCloseCancelsItsToken() {
        OcxService service = service(realBinary(), false);

        OcxServiceState state = service.internalState();
        assertEquals(state, service.internalState());
        assertFalse(state.cancelToken().isCancelled());

        service.close();

        assertTrue(state.cancelToken().isCancelled());
    }

    @Test
    void aLauncherTheExtensionDidNotCreateIsRefused() {
        OcxService service = service(realBinary(), false);
        OcxLauncher foreign =
                (OcxLauncher)
                        Proxy.newProxyInstance(
                                OcxLauncher.class.getClassLoader(),
                                new Class<?>[] {OcxLauncher.class},
                                (p, m, a) -> null);

        assertThrows(IllegalArgumentException.class, () -> service.exec(foreign, jq()));
    }

    @Test
    void theEnvironmentReportNamesTheBindingOfTheLauncher() {
        OcxService service = service(realBinary(), false);

        OcxEnvironment report = service.environment(warmJq());

        assertTrue(report.getBinaries().contains("jq"), report.getBinaries().toString());
        assertFalse(report.getEntries().isEmpty(), "the report has rows");
    }

    // Retry and cancellation.

    @Test
    @EnabledOnOs(value = OS.LINUX, disabledReason = "RecordingOcx is a sh script")
    void execIsNeverRetried(@TempDir Path recordingDir) {
        RecordingOcx recording = RecordingOcx.create(recordingDir, realBinary());
        OcxService service = service(recording.binary(), false);
        // A registry that is not there: the failure is one the wire marks retryable, so a retry
        // would show.
        TestLauncher unreachable =
                TestLauncher.adHoc(
                        "localhost:1/ocx-service-run-probe:1@sha256:" + "0".repeat(64),
                        emptyDir("unreachable-store"));

        OcxCommandException failed =
                assertThrows(
                        OcxCommandException.class,
                        () ->
                                service.exec(
                                        unreachable,
                                        spec -> {
                                            spec.setExecutable("jq");
                                            spec.args("-rn", "--arg", "v", "x", "$v");
                                            spec.setStandardOutput(stdout);
                                            spec.setErrorOutput(stderr);
                                        }));

        assertTrue(
                failed.isRetryable(),
                "the control: the failure is retryable: " + failed.getMessage());
        long execCalls =
                recording.calls().stream().filter(call -> call.contains("package exec")).count();
        assertEquals(1, execCalls, "the calls: " + recording.calls());
    }

    @Test
    void cancellingTheTokenFromAnotherThreadEndsABusyToolAndLeavesNoProcessInTheStore()
            throws Exception {
        OcxService service = service(realBinary(), false);
        String store = warmStore().toRealPath().toString();
        Set<ProcessHandle> before = processesIn(store);
        CountDownLatch busy = new CountDownLatch(1);
        OutputStream signal =
                new OutputStream() {
                    @Override
                    public void write(int b) {
                        busy.countDown();
                    }
                };
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<OcxExecResult> run =
                    pool.submit(() ->
                            service.exec(
                                    warmJq(),
                                    spec -> {
                                        spec.args(
                                                "--unbuffered",
                                                "-n",
                                                "--arg",
                                                "r",
                                                "ready",
                                                BUSY_FILTER);
                                        spec.setStandardOutput(signal);
                                        spec.setErrorOutput(stderr);
                                    }));
            assertTrue(busy.await(300, TimeUnit.SECONDS), "the tool never printed its ready line");
            Set<ProcessHandle> started = new HashSet<>(processesIn(store));
            started.removeAll(before);
            assertFalse(started.isEmpty(), "the control: the tool runs from the store " + store);

            service.internalState().cancelToken().cancel();

            Throwable ended =
                    assertThrows(
                                    java.util.concurrent.ExecutionException.class,
                                    () -> run.get(300, TimeUnit.SECONDS))
                            .getCause();
            assertInstanceOf(BuildCancelledException.class, ended);
            for (ProcessHandle handle : started) {
                try {
                    handle.onExit().get(300, TimeUnit.SECONDS);
                } catch (TimeoutException e) {
                    throw new AssertionError(
                            "a process of the store is still alive: " + handle.pid(), e);
                }
            }
            Set<ProcessHandle> left = processesIn(store);
            left.retainAll(started);
            assertTrue(left.isEmpty(), "processes of the store after the cancel: " + left);
        } finally {
            pool.shutdownNow();
        }
    }

    /** The live processes whose executable lies below a directory. */
    private static Set<ProcessHandle> processesIn(String directory) {
        Set<ProcessHandle> found = Collections.synchronizedSet(new HashSet<>());
        ProcessHandle.allProcesses()
                .filter(handle ->
                        handle.info()
                                .command()
                                .map(command -> command.startsWith(directory))
                                .orElse(false))
                .forEach(found::add);
        return found;
    }

    /** A logger that keeps the INFO lines and every {@code log(level, text)} call as {@code LEVEL:text}. */
    private static Logger recorder(List<String> infos, List<String> levelled) {
        return (Logger)
                Proxy.newProxyInstance(
                        Logger.class.getClassLoader(),
                        new Class<?>[] {Logger.class},
                        (proxy, method, arguments) -> {
                            if (method.getName().equals("info")
                                    && arguments != null
                                    && arguments.length == 1
                                    && arguments[0] instanceof String text) {
                                infos.add(text);
                            }
                            if (method.getName().equals("log")
                                    && arguments != null
                                    && arguments.length == 2
                                    && arguments[0] instanceof LogLevel level
                                    && arguments[1] instanceof String text) {
                                levelled.add(level + ":" + text);
                            }
                            return method.getReturnType() == boolean.class ? Boolean.FALSE : null;
                        });
    }
}
