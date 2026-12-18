package sh.ocx.gradle.internal;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.gradle.api.Action;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxEnvironment;
import sh.ocx.gradle.OcxExecResult;
import sh.ocx.gradle.OcxExecSpec;
import sh.ocx.gradle.OcxLauncher;
import sh.ocx.gradle.OcxService;
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.LockArgs;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxUnsupportedException;
import sh.ocx.sdk.PullArgs;
import sh.ocx.sdk.Raw;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.OcxProvisionException;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;
import sh.ocx.sdk.provision.Rejection;
import sh.ocx.sdk.retry.RetryPolicy;
import sh.ocx.sdk.types.ErrorCategory;
import sh.ocx.sdk.types.ExitCode;

/**
 * The state of the shared service: the lazy client, the handshake and the live cancel token, built once per build on
 * first use.
 */
public final class OcxServiceState {
    private static final String DISPLAY = "ocx";
    private static final String VERIFY_TASK = ":ocxVerify";
    private static final String LOCK_TASK = ":ocxLock";
    private static final String PULL_TASK = ":ocxPull";
    private static final String PROVISION_TASK = ":ocxProvision";
    private static final String NO_OCX_FOUND =
            "No ocx found. Install ocx 0.7, set sh.ocx.binary, or set sh.ocx.download=true.";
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
            Found found;
            try {
                found = BinarySource.adopt(binary(), null, cacheDir(), environment);
            } catch (OcxProvisionException failure) {
                throw refusal(failure, taskPath);
            }
            Ocx built;
            try {
                built = BinarySource.clientFor(found);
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
     */
    @SuppressWarnings("DoNotCallSuggester")
    public Ocx client(OcxLauncherView launcher) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Runs a tool and streams its output.
     *
     * @param launcher the launcher
     * @param spec the settings of the run
     * @param taskPath the path of the calling task, or null
     * @return the result
     */
    @SuppressWarnings("DoNotCallSuggester")
    public OcxExecResult exec(
            OcxLauncher launcher, Action<? super OcxExecSpec> spec, @Nullable String taskPath) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Reads the environment report of a launcher.
     *
     * @param launcher the launcher
     * @return the report
     */
    @SuppressWarnings("DoNotCallSuggester")
    public OcxEnvironment environment(OcxLauncher launcher) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Runs {@code ocx lock --check}. Exit 88 and a missing {@code ocx.lock} become an {@link OcxCommandException}.
     *
     * @param projectFile the {@code ocx.toml}
     */
    public void lockCheck(File projectFile) {
        run(
                VERIFY_TASK,
                "ocx lock --check",
                projectFile,
                ocx -> ocx.lock(new LockArgs().withCheck(true)));
    }

    /**
     * Runs {@code ocx lock}.
     *
     * @param projectFile the {@code ocx.toml}
     */
    public void lock(File projectFile) {
        run(LOCK_TASK, "ocx lock", projectFile, ocx -> ocx.lock(new LockArgs()));
    }

    /**
     * Runs {@code ocx pull}.
     *
     * @param projectFile the {@code ocx.toml}
     * @param groups the groups to pull; empty means the default group
     */
    public void pull(File projectFile, List<String> groups) {
        run(
                PULL_TASK,
                "ocx pull",
                projectFile,
                ocx ->
                        ocx.pull(
                                new PullArgs()
                                        .withNoConsent(true)
                                        .withGroups(List.copyOf(groups))));
    }

    /**
     * Downloads {@code ocx} into the cache directory; only when {@code sh.ocx.download} is true.
     *
     * @return the path of the installed binary
     */
    public Path provision() {
        if (!download()) {
            throw setup(PROVISION_TASK, "the ocx download is off", NO_OCX_FOUND, null);
        }
        if (offline()) {
            throw setup(
                    PROVISION_TASK,
                    "Gradle is offline",
                    "ocxProvision needs the network. Run ./gradlew ocxProvision without --offline.",
                    null);
        }
        ProvisionOptions options = ProvisionOptions.defaults();
        Path cache = cacheDir();
        if (cache != null) {
            options = options.withCacheDir(cache);
        }
        try {
            return Provision.download(options).getPath();
        } catch (RuntimeException failure) {
            throw ExecRunner.classify(failure, DISPLAY, PROVISION_TASK, offline(), null);
        }
    }

    /** Cancels every running child. */
    public void cancelAll() {
        token.cancel();
    }

    private void run(
            String taskPath, String display, File projectFile, Function<Ocx, Raw> command) {
        Ocx base = baseClient(taskPath);
        Raw done;
        try {
            GlobalOptions globals =
                    new GlobalOptions()
                            .withLogLevel("warn")
                            .withColor("never")
                            .withProject(projectFile.toPath());
            if (offline()) {
                globals = globals.withOffline(true);
            }
            Ocx child =
                    base.withGlobals(globals)
                            .withCancel(token)
                            .withoutEnv("OCX_PROJECT")
                            .withoutEnv("OCX_NO_PROJECT");
            done = RetryPolicy.defaults().withCancel(token).call(() -> command.apply(child));
        } catch (RuntimeException failure) {
            throw ExecRunner.classify(failure, display, taskPath, offline(), sourceText());
        }
        if (!done.getExitCode().isSuccess()) {
            int exit = (int) done.getExitCode().getValue();
            ErrorCategory known = ExitCode.of(exit).getCategory();
            String category = known == null ? "unknown" : known.getValue();
            throw new OcxCommandException(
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
    }

    /** Maps a discovery failure; a version refusal keeps the data of the exception the library carries. */
    private RuntimeException refusal(OcxProvisionException failure, String taskPath) {
        Path cache = cacheDir();
        OcxException typed = failure.getCause() instanceof OcxException own ? own : null;
        String label = binary() != null ? "sh.ocx.binary" : "OCX_BINARY_PIN";
        if (!isRefusal(typed)) {
            typed = null;
            for (Rejection rejection : failure.getRejected()) {
                OcxException cause = rejection.getCause();
                if (isRefusal(cause)) {
                    typed = cause;
                    label =
                            cache != null && rejection.getPath().startsWith(cache)
                                    ? "the ocx cache"
                                    : "PATH";
                    break;
                }
            }
        }
        if (typed != null) {
            return ExecRunner.classify(
                    (RuntimeException) typed, DISPLAY, taskPath, offline(), label);
        }
        return switch (failure.getKind()) {
            case NOT_FOUND ->
                    setup(
                            taskPath,
                            "no ocx binary was found",
                            !download() ? NO_OCX_FOUND : offline() ? OFFLINE_NO_OCX : RUN_PROVISION,
                            failure);
            case PIN_REJECTED, INCOMPATIBLE ->
                    setup(
                            taskPath,
                            "the ocx binary from " + label + " cannot be used",
                            "Check the path "
                                    + failure.getPath()
                                    + ", or unset "
                                    + label
                                    + " to let ocx be found elsewhere.",
                            failure);
            default -> ExecRunner.classify(failure, DISPLAY, taskPath, offline(), label);
        };
    }

    private static boolean isRefusal(@Nullable OcxException cause) {
        return cause instanceof OcxContractMismatchException
                || cause instanceof OcxUnsupportedException;
    }

    private static OcxCommandException setup(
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
}
