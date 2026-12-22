package sh.ocx.gradle.internal;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.gradle.api.Action;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxEnvironment;
import sh.ocx.gradle.OcxExecResult;
import sh.ocx.gradle.OcxExecSpec;
import sh.ocx.gradle.OcxLauncher;
import sh.ocx.gradle.OcxService;
import sh.ocx.gradle.OcxToolException;
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.ColorChoice;
import sh.ocx.sdk.EnvArgs;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.LazyModeChoice;
import sh.ocx.sdk.LockArgs;
import sh.ocx.sdk.LogLevelChoice;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.PackageEnvArgs;
import sh.ocx.sdk.PullArgs;
import sh.ocx.sdk.Raw;
import sh.ocx.sdk.Roots;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.OcxProvisionException;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;
import sh.ocx.sdk.retry.RetryPolicy;
import sh.ocx.sdk.types.BinaryAttribution;
import sh.ocx.sdk.types.EnvEntry;
import sh.ocx.sdk.types.EnvVars;
import sh.ocx.sdk.types.ErrorCategory;
import sh.ocx.sdk.types.ExitCode;

/**
 * The state of the shared service: the lazy client, the handshake and the live cancel token, built once per build on
 * first use.
 */
public final class OcxServiceState {
    private static final String DISPLAY = "ocx";
    private static final String EXEC_TASK = "ocx.exec";
    private static final String ENV_TASK = "ocx.environment";
    private static final String VERIFY_TASK = ":ocxVerify";
    private static final String LOCK_TASK = ":ocxLock";
    private static final String PULL_TASK = ":ocxPull";
    private static final String PROVISION_TASK = ":ocxProvision";
    private static final String NO_OCX_FOUND =
            "No ocx found. Install ocx 0.7, set sh.ocx.binary, or set sh.ocx.download=true.";
    private static final String DOWNLOAD_OFF =
            "ocxProvision downloads ocx only when sh.ocx.download=true. Set it, or install ocx and set"
                    + " sh.ocx.binary.";
    private static final String OFFLINE_NO_OCX =
            "Gradle is offline and no ocx is installed. Run ./gradlew ocxProvision online once.";
    private static final String RUN_PROVISION =
            "No ocx found. Run ./gradlew ocxProvision to download it, or install ocx and set sh.ocx.binary.";

    private final OcxService.Parameters parameters;
    private final @Nullable Map<String, String> environment;
    private final Logger logger;
    private final CancelToken token = new CancelToken();
    private final Object initLock = new Object();
    private @Nullable Ocx client;
    private @Nullable String sourceText;

    /**
     * Creates the state from the service parameters. It starts nothing.
     *
     * @param parameters the parameters the plugin set
     */
    public OcxServiceState(OcxService.Parameters parameters) {
        this(parameters, null, Logging.getLogger(OcxServiceState.class));
    }

    /**
     * Creates the state with the environment snapshot discovery reads and the logger it writes to. The functional
     * tests use it; the plugin uses the other constructor.
     *
     * @param parameters the parameters the plugin set
     * @param environment the variables the library reads, or null for the process environment
     * @param logger the logger of the {@code using ocx} line
     */
    public OcxServiceState(
            OcxService.Parameters parameters,
            @Nullable Map<String, String> environment,
            Logger logger) {
        this.parameters = parameters;
        this.environment = environment;
        this.logger = logger;
    }

    /**
     * Returns the client of the binary: adopted, handshaken and logged on the first call, the same client after it.
     * A failure is not kept, so a later call tries again.
     *
     * @param taskPath the path of the calling task, shown in a failure
     * @return the client, with no session value applied
     * @throws OcxCommandException when no usable binary is found
     */
    public Ocx baseClient(String taskPath) {
        synchronized (initLock) {
            Ocx ready = client;
            if (ready != null) {
                return ready;
            }
            DownloadSettings settings = downloadSettings(taskPath);
            Found found;
            try {
                found = BinarySource.adopt(binary(), null, cacheDir(), environment, settings);
            } catch (OcxProvisionException failure) {
                throw refusal(failure, taskPath);
            }
            Ocx built;
            try {
                built = BinarySource.clientFor(found, settings, this::variable);
            } catch (RuntimeException failure) {
                throw ExecRunner.classify(
                        failure,
                        DISPLAY,
                        taskPath,
                        offline(),
                        BinarySource.describe(found.getSource()));
            }
            sourceText = BinarySource.describe(found.getSource());
            client = built;
            logger.info("sh.ocx: using ocx " + found.getVersion() + " from " + sourceText);
            return built;
        }
    }

    /**
     * Returns where the adopted binary came from, as a message names it.
     *
     * @return the text, or null before the first client
     */
    public @Nullable String sourceText() {
        synchronized (initLock) {
            return sourceText;
        }
    }

    /**
     * Returns the token that cancels every child of this build.
     *
     * @return the token
     */
    public CancelToken cancelToken() {
        return token;
    }

    /**
     * Returns the client for a launcher: the session values applied, the owned names removed, the cancel token set.
     *
     * @param launcher the ambient-free view of the launcher
     * @return the client
     * @throws OcxCommandException when no usable binary is found
     */
    public Ocx client(OcxLauncherView launcher) {
        return ExecRunner.childClient(baseClient(EXEC_TASK), launcher, Map.of()).withCancel(token);
    }

    /**
     * Runs a tool and streams its output. The call is never retried: the tool may have run. Both streams go to the
     * streams of the spec, which default to the log of the service at QUIET and ERROR.
     *
     * @param launcher the launcher
     * @param spec the settings of the run
     * @param taskPath the path of the calling task, or null
     * @return the result
     * @throws OcxToolException when the tool exits non-zero and the spec does not ignore the exit value
     * @throws OcxCommandException when {@code ocx} fails
     */
    public OcxExecResult exec(
            OcxLauncher launcher, Action<? super OcxExecSpec> spec, @Nullable String taskPath) {
        OcxLauncherView view = viewOf(launcher);
        String path = taskPath == null ? EXEC_TASK : taskPath;
        LineLogStream out = new LineLogStream(logger, LogLevel.QUIET);
        LineLogStream err = new LineLogStream(logger, LogLevel.ERROR);
        DefaultExecSpec settings = new DefaultExecSpec();
        String executable = view.getDefaultExecutable();
        if (executable != null) {
            settings.setExecutable(executable);
        }
        File projectDir = view.getProjectDir();
        if (projectDir != null) {
            settings.setWorkingDir(projectDir);
        }
        settings.setStandardOutput(out);
        settings.setErrorOutput(err);
        spec.execute(settings);
        Ocx base = baseClient(path);
        try {
            return ExecRunner.streamed(
                    base,
                    view,
                    settings,
                    token,
                    new ExecRunner.Context(offline(), path, daemonPath(), sourceText()),
                    logger::info);
        } finally {
            out.close();
            err.close();
        }
    }

    /**
     * Reads the environment report of a launcher.
     *
     * @param launcher the launcher
     * @return the report
     * @throws OcxCommandException when {@code ocx} fails
     */
    public OcxEnvironment environment(OcxLauncher launcher) {
        OcxLauncherView view = viewOf(launcher);
        Ocx base = baseClient(ENV_TASK);
        GlobalOptions globals =
                new GlobalOptions().withLogLevel(LogLevelChoice.WARN).withColor(ColorChoice.NEVER);
        if (offline()) {
            globals = globals.withOffline(true);
        }
        Ocx child = logStderr(ExecRunner.childClient(base, view, Map.of()).withCancel(token));
        Raw done;
        try {
            if ("package".equals(view.getMode())) {
                String identifier = view.getIdentifier();
                if (identifier == null) {
                    throw new IllegalStateException("a package launcher has no identifier");
                }
                PackageEnvArgs args =
                        new PackageEnvArgs(List.of(identifier)).withLazyMode(LazyModeChoice.NEVER);
                Ocx configured = child.withGlobals(globals);
                done =
                        RetryPolicy.defaults()
                                .withCancel(token)
                                .call(() -> configured.packageEnv(args));
            } else {
                File projectFile = view.getProjectFile();
                if (projectFile == null) {
                    throw new IllegalStateException("a project launcher has no project file");
                }
                EnvArgs args =
                        new EnvArgs()
                                .withGroups(view.getGroups())
                                .withLazyMode(LazyModeChoice.NEVER)
                                .withPinned(true);
                Ocx configured = child.withGlobals(globals.withProject(projectFile.toPath()));
                done = RetryPolicy.defaults().withCancel(token).call(() -> configured.env(args));
            }
        } catch (RuntimeException failure) {
            throw ExecRunner.classify(
                    failure, view.getDisplayName(), ENV_TASK, offline(), sourceText());
        }
        if (!done.getExitCode().isSuccess()) {
            throw failure(done, view.getDisplayName(), ENV_TASK);
        }
        return EnvironmentCopy.of(done.decode(Roots.ENV_VARS));
    }

    /**
     * Logs what a command wrote to stderr at info, unfiltered. The library calls the handler whenever stderr is not
     * empty, before it looks at the exit code: so also for a failed attempt, and once per retry attempt. A failure
     * quotes the same stderr in its exception.
     */
    private Ocx logStderr(Ocx client) {
        return client.withStderrHandler((command, stderr) -> {
            String text = new String(stderr, StandardCharsets.UTF_8).strip();
            if (!text.isEmpty()) {
                logger.info(text);
            }
        });
    }

    private static OcxLauncherView viewOf(OcxLauncher launcher) {
        if (launcher instanceof OcxLauncherView view) {
            return view;
        }
        throw new IllegalArgumentException(
                "the launcher is not one the sh.ocx extension created: "
                        + launcher.getClass().getName());
    }

    /** The {@code PATH} of the Gradle daemon, or null when it has none. */
    private @Nullable String daemonPath() {
        Map<String, String> source = environment != null ? environment : System.getenv();
        for (Map.Entry<String, String> variable : source.entrySet()) {
            if (variable.getKey().equalsIgnoreCase("PATH")) {
                return variable.getValue();
            }
        }
        return null;
    }

    /**
     * Runs {@code ocx lock --check}. Exit 88 and a missing {@code ocx.lock} become an {@link OcxCommandException}.
     *
     * @param projectFile the {@code ocx.toml}
     * @param session the session values by variable name, which {@code ocx} sees as a tool run does
     */
    public void lockCheck(File projectFile, Map<String, String> session) {
        run(
                VERIFY_TASK,
                "ocx lock --check",
                projectFile,
                session,
                ocx -> ocx.lock(new LockArgs().withCheck(true)));
    }

    /**
     * Runs {@code ocx lock}.
     *
     * @param projectFile the {@code ocx.toml}
     * @param session the session values by variable name, which {@code ocx} sees as a tool run does
     */
    public void lock(File projectFile, Map<String, String> session) {
        run(LOCK_TASK, "ocx lock", projectFile, session, ocx -> ocx.lock(new LockArgs()));
    }

    /**
     * Runs {@code ocx pull}.
     *
     * @param projectFile the {@code ocx.toml}
     * @param groups the groups to pull; empty means the default group
     * @param session the session values by variable name, which {@code ocx} sees as a tool run does
     */
    public void pull(File projectFile, List<String> groups, Map<String, String> session) {
        run(
                PULL_TASK,
                "ocx pull",
                projectFile,
                session,
                ocx -> ocx.pull(new PullArgs().withConsent(false).withGroups(List.copyOf(groups))));
    }

    /**
     * Downloads {@code ocx} into the cache directory; only when {@code sh.ocx.download} is true.
     *
     * @return the path of the installed binary
     */
    public Path provision() {
        if (!download()) {
            throw setup(PROVISION_TASK, "the ocx download is off", DOWNLOAD_OFF, null);
        }
        if (offline()) {
            throw setup(
                    PROVISION_TASK,
                    "Gradle is offline",
                    "ocxProvision needs the network. Run ./gradlew ocxProvision without --offline.",
                    null);
        }
        DownloadSettings settings = downloadSettings(PROVISION_TASK);
        ProvisionOptions options = settings.forDownload(ProvisionOptions.defaults());
        Path cache = cacheDir();
        if (cache != null) {
            options = options.withCacheDir(cache);
        }
        if (environment != null) {
            options = options.withEnvironment(environment);
        }
        try {
            return Provision.download(options).getPath();
        } catch (RuntimeException failure) {
            throw ExecRunner.classifyDownload(failure, DISPLAY, PROVISION_TASK, offline());
        }
    }

    /** Cancels every running child. */
    public void cancelAll() {
        token.cancel();
    }

    private void run(
            String taskPath,
            String display,
            File projectFile,
            Map<String, String> session,
            Function<Ocx, Raw> command) {
        Ocx base = baseClient(taskPath);
        Raw done;
        try {
            GlobalOptions globals =
                    new GlobalOptions()
                            .withLogLevel(LogLevelChoice.WARN)
                            .withColor(ColorChoice.NEVER)
                            .withProject(projectFile.toPath());
            if (offline()) {
                globals = globals.withOffline(true);
            }
            Ocx child =
                    logStderr(
                            ExecRunner.withSession(base, session)
                                    .withGlobals(globals)
                                    .withCancel(token)
                                    .withoutEnv("OCX_PROJECT")
                                    .withoutEnv("OCX_NO_PROJECT"));
            done = RetryPolicy.defaults().withCancel(token).call(() -> command.apply(child));
        } catch (RuntimeException failure) {
            throw ExecRunner.classify(failure, display, taskPath, offline(), sourceText());
        }
        if (!done.getExitCode().isSuccess()) {
            throw failure(done, display, taskPath);
        }
    }

    /** The failure of a command that ended with a non-zero exit and no error document. */
    private OcxCommandException failure(Raw done, String display, String taskPath) {
        int exit = (int) done.getExitCode().getValue();
        ErrorCategory known = ExitCode.of(exit).getCategory();
        String category = known == null ? "unknown" : known.getValue();
        return new OcxCommandException(
                HintTable.message(
                        display,
                        taskPath,
                        null,
                        exit,
                        category,
                        HintTable.hint(null, exit, category, offline()),
                        new String(done.getStderr(), StandardCharsets.UTF_8).strip()),
                null,
                done.getCommand(),
                exit,
                null,
                category,
                false);
    }

    /** Maps a discovery failure; the shared mapping of {@link ExecRunner} gives a refusal of a binary its hint. */
    private RuntimeException refusal(OcxProvisionException failure, String taskPath) {
        String label = binary() != null ? "sh.ocx.binary" : "OCX_BINARY_PIN";
        RuntimeException refused =
                ExecRunner.refusal(failure, DISPLAY, taskPath, offline(), label, cacheDir());
        if (refused != null) {
            return refused;
        }
        if (failure.getKind() == OcxProvisionException.Kind.NOT_FOUND) {
            return setup(
                    taskPath,
                    "no ocx binary was found",
                    !download() ? NO_OCX_FOUND : offline() ? OFFLINE_NO_OCX : RUN_PROVISION,
                    failure);
        }
        return ExecRunner.classify(failure, DISPLAY, taskPath, offline(), label);
    }

    static OcxCommandException setup(
            String taskPath, String what, String hint, @Nullable Throwable cause) {
        return new OcxCommandException(
                "Could not run ocx tool '"
                        + DISPLAY
                        + "' for task '"
                        + taskPath
                        + "': "
                        + what
                        + ".\n"
                        + hint,
                cause,
                null,
                -1,
                null,
                null,
                false);
    }

    /** Parses the {@code sh.ocx.download.*} properties; a bad value is a setup error that names the property. */
    private DownloadSettings downloadSettings(String taskPath) {
        return downloadSettings(parameters.getDownloadSettings().getOrElse(Map.of()), taskPath);
    }

    /**
     * Parses the raw {@code sh.ocx.download.*} properties for a caller that has no service.
     *
     * @param raw the values by property name
     * @param taskPath the path of the calling task, shown in a failure
     * @return the settings
     * @throws OcxCommandException when a value is not valid
     */
    static DownloadSettings downloadSettings(Map<String, String> raw, String taskPath) {
        DownloadSettings.Parsed parsed = DownloadSettings.parse(raw);
        if (parsed.problem() != null) {
            throw setup(taskPath, "a download property is not valid", parsed.problem(), null);
        }
        return parsed.settings();
    }

    private @Nullable String variable(String name) {
        return environment != null ? environment.get(name) : System.getenv(name);
    }

    private @Nullable String binary() {
        String value = parameters.getBinary().getOrNull();
        return value == null || value.isBlank() ? null : value;
    }

    private boolean download() {
        return parameters.getDownload().getOrElse(false);
    }

    private boolean offline() {
        return parameters.getOffline().getOrElse(false);
    }

    private @Nullable Path cacheDir() {
        File dir = parameters.getCacheDir().getAsFile().getOrNull();
        return dir == null ? null : dir.toPath();
    }

    /** The serializable, content-equal copy of the report the service returns. */
    private record EnvironmentCopy(
            List<OcxEnvironment.Entry> entries, List<String> binaries, List<String> entrypoints)
            implements OcxEnvironment {
        private static final long serialVersionUID = 1L;

        static EnvironmentCopy of(EnvVars report) {
            List<OcxEnvironment.Entry> rows = new ArrayList<>();
            for (EnvEntry item : report.getItems()) {
                rows.add(
                        new Row(
                                item.getKey(),
                                item.getValue(),
                                item.getKind().getValue(),
                                item.getSeparator(),
                                item.getPackage()));
            }
            List<String> binaries = new ArrayList<>();
            for (BinaryAttribution binary : report.getBinaries()) {
                binaries.add(binary.getName());
            }
            List<String> entrypoints = new ArrayList<>();
            for (BinaryAttribution entrypoint : report.getEntrypoints()) {
                entrypoints.add(entrypoint.getName());
            }
            return new EnvironmentCopy(
                    List.copyOf(rows), List.copyOf(binaries), List.copyOf(entrypoints));
        }

        @Override
        public List<OcxEnvironment.Entry> getEntries() {
            return entries;
        }

        @Override
        public List<String> getBinaries() {
            return binaries;
        }

        @Override
        public List<String> getEntrypoints() {
            return entrypoints;
        }
    }

    private record Row(
            String key,
            String value,
            String kind,
            @Nullable String separator,
            @Nullable String packageName)
            implements OcxEnvironment.Entry {
        private static final long serialVersionUID = 1L;

        @Override
        public String getKey() {
            return key;
        }

        @Override
        public String getValue() {
            return value;
        }

        @Override
        public String getKind() {
            return kind;
        }

        @Override
        public @Nullable String getSeparator() {
            return separator;
        }

        @Override
        public @Nullable String getPackage() {
            return packageName;
        }
    }
}
